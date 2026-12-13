package com.cardgames.core

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.crypto.HostDealtAudit
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.*
import com.cardgames.core.protocol.*
import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

class Pr1bProtocolAndAuditFixesTest {

    private class RecordingTransport(override val localPeerId: String) : PeerTransport {
        val sent = mutableListOf<Pair<String, TableMessage>>()
        val broadcasts = mutableListOf<TableMessage>()
        private var listener: ((String, TableMessage) -> Unit)? = null
        override fun sendToPeer(targetPeerId: String, message: TableMessage) { sent += targetPeerId to message }
        override fun broadcast(message: TableMessage) { broadcasts += message }
        override fun setMessageListener(listener: (String, TableMessage) -> Unit) { this.listener = listener }
        override fun connectedPeerIds(): Set<String> = emptySet()
        fun deliver(fromPeerId: String, msg: TableMessage) { listener?.invoke(fromPeerId, msg) }
    }

    @Test
    fun singleHumanPrivateShufflingCompletesLocalSlotLocking() {
        val rng = SecureRandom.getInstance("SHA1PRNG").apply { setSeed(7L) }
        val hostProfile = Ed25519.createProfile("SoloHost", random = rng)
        val transport = RecordingTransport(hostProfile.publicKeyHex)
        val session = CardTableSession(hostProfile, transport, rng = rng)
        val rs = Ruleset(
            id = "rs-spades",
            familyId = "trick-taking",
            presetId = "spades",
            displayName = "Spades",
            deckSystemId = DeckSystemIds.FRENCH_52
        )
        val seats = listOf(
            Seat(0, hostProfile.publicKeyHex, "SoloHost", isAi = false),
            Seat(1, "ai-1", "🤖 Nova", isAi = true)
        )
        session.hostSetupLobby(
            matchId = "m-solo",
            ruleset = rs,
            playTempo = PlayTempo.TURN_BASED,
            seats = seats
        )
        assertEquals(FairPlayMode.PRIVATE_SHUFFLING, session.fairPlayMode)
        session.hostStartDeal("deal-1", totalCards = 12, cardsPerSeat = 4)

        assertTrue(
            "Single-human private shuffle must broadcast LockSlotsPass locally",
            transport.broadcasts.any { it is TableMessage.LockSlotsPass && it.dealId == "deal-1" && it.stepIndex == 1 }
        )
        // Host now has locked slots + per-slot keys and can draw privately without public revelation.
        session.releaseSlotPrivatelyTo(1, hostProfile.publicKeyHex)
        assertNotNull("Single-human host must decrypt its own private slot", session.myPrivateHandSlotToCard[1])
        assertNull("Private draw must not reveal the slot publicly", session.publicRevealedSlotToCard[1])

        // Host can also reveal another slot publicly without throwing.
        session.revealSlotPublicly(0)
        assertNotNull(session.publicRevealedSlotToCard[0])
    }

    @Test
    fun duplicateHostCommitBroadcastPreservesPriorObservationsAndAuditFailsOnEquivocation() {
        val rng = SecureRandom.getInstance("SHA1PRNG").apply { setSeed(11L) }
        val hostProfile = Ed25519.createProfile("Host", random = rng)
        val guestProfile = Ed25519.createProfile("Guest", random = rng)
        val transport = RecordingTransport(guestProfile.publicKeyHex)
        // The guest learns the deck size from the rules; these test decks hold 4 cards.
        val guest = CardTableSession(guestProfile, transport, rng = rng, deckSizeFor = { _, _ -> 4 })
        val rs = Ruleset(
            id = "rs-spades",
            familyId = "trick-taking",
            presetId = "spades",
            displayName = "Spades",
            deckSystemId = DeckSystemIds.FRENCH_52
        )
        val seats = listOf(
            Seat(0, hostProfile.publicKeyHex, "Host"),
            Seat(1, guestProfile.publicKeyHex, "Guest")
        )
        val sync = TableMessage.LobbySync(
            matchId = "m-audit",
            hostPeerId = hostProfile.publicKeyHex,
            rulesetCode = RulesetCodec.toShareCode(rs),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            fairPlayMode = FairPlayMode.HOST_DEALT,
            seats = seats,
            spectators = emptyList()
        )
        transport.deliver(hostProfile.publicKeyHex, sync)

        val deckOrder = listOf(0, 1, 2, 3)
        val (commitment, auditReveal) = HostDealtAudit.createCommitment(hostProfile, "deal-1", deckOrder, rng)

        // 1. First verified commitment + private observation of a forged card (99 != deckOrder[0])
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment))
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPrivateHandGrant("deal-1", guestProfile.publicKeyHex, mapOf(0 to 99))
        )
        // 2. Retransmitted HostCommitBroadcast must NOT wipe the recorded observation
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment))
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal))
        assertEquals(
            "Retransmitted commitment must not erase forged card observation",
            false,
            guest.lastAuditPassed
        )

        // 3. On a new deal, equivocation (private slot 0 = 0, public slot 0 = 1) must remain sticky
        // even if the host later overwrites the public reveal back to 0 and retransmits the commitment.
        val (commitment2, auditReveal2) = HostDealtAudit.createCommitment(hostProfile, "deal-2", deckOrder, rng)
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment2))
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPrivateHandGrant("deal-2", guestProfile.publicKeyHex, mapOf(0 to 0))
        )
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPublicCardReveal("deal-2", 0, 1)
        )
        // Attempt to cover up the conflicting reveal with the honest card and a retransmitted commitment
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPublicCardReveal("deal-2", 0, 0)
        )
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment2))
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal2))
        assertEquals(
            "Sticky conflict must fail audit even after host overwrites reveal with honest card",
            false,
            guest.lastAuditPassed
        )

        // 4. Conflicting private re-grant (forged then honest) must also fail audit
        val (commitment3, auditReveal3) = HostDealtAudit.createCommitment(hostProfile, "deal-3", deckOrder, rng)
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment3))
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPrivateHandGrant("deal-3", guestProfile.publicKeyHex, mapOf(0 to 2))
        )
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPrivateHandGrant("deal-3", guestProfile.publicKeyHex, mapOf(0 to 0))
        )
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal3))
        assertEquals(
            "Conflicting private hand re-grant must fail audit",
            false,
            guest.lastAuditPassed
        )

        // 5. A fresh honest deal resets the sticky flag and passes audit
        val (commitment4, auditReveal4) = HostDealtAudit.createCommitment(hostProfile, "deal-4", deckOrder, rng)
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment4))
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPrivateHandGrant("deal-4", guestProfile.publicKeyHex, mapOf(0 to 0))
        )
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPublicCardReveal("deal-4", 0, 0)
        )
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal4))
        assertEquals(
            "Fresh honest deal must reset sticky conflict flag and pass audit",
            true,
            guest.lastAuditPassed
        )
    }

    @Test
    fun concurrentConflictingHostGrantsAndRevealsAlwaysFailAudit() {
        val rng = SecureRandom.getInstance("SHA1PRNG").apply { setSeed(23L) }
        val hostProfile = Ed25519.createProfile("Host", random = rng)
        val guestProfile = Ed25519.createProfile("Guest", random = rng)
        val transport = RecordingTransport(guestProfile.publicKeyHex)
        val guest = CardTableSession(guestProfile, transport, rng = rng, deckSizeFor = { _, _ -> 4 })
        val rs = Ruleset(
            id = "rs-spades",
            familyId = "trick-taking",
            presetId = "spades",
            displayName = "Spades",
            deckSystemId = DeckSystemIds.FRENCH_52
        )
        val seats = listOf(
            Seat(0, hostProfile.publicKeyHex, "Host"),
            Seat(1, guestProfile.publicKeyHex, "Guest")
        )
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.LobbySync(
                matchId = "m-race",
                hostPeerId = hostProfile.publicKeyHex,
                rulesetCode = RulesetCodec.toShareCode(rs),
                playTempo = PlayTempo.REAL_TIME_REFLEX,
                fairPlayMode = FairPlayMode.HOST_DEALT,
                seats = seats,
                spectators = emptyList()
            )
        )

        val deckOrder = listOf(0, 1, 2, 3)
        repeat(40) { idx ->
            val dealId = "race-deal-$idx"
            val (commitment, auditReveal) = HostDealtAudit.createCommitment(hostProfile, dealId, deckOrder, rng)
            transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment))

            val barrier = java.util.concurrent.CyclicBarrier(2)
            val t1 = Thread {
                barrier.await()
                transport.deliver(
                    hostProfile.publicKeyHex,
                    TableMessage.HostPrivateHandGrant(dealId, guestProfile.publicKeyHex, mapOf(0 to 1))
                )
            }
            val t2 = Thread {
                barrier.await()
                transport.deliver(
                    hostProfile.publicKeyHex,
                    TableMessage.HostPrivateHandGrant(dealId, guestProfile.publicKeyHex, mapOf(0 to 0))
                )
            }
            t1.start()
            t2.start()
            t1.join(5_000)
            t2.join(5_000)

            transport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal))
            assertEquals(
                "Concurrent conflicting grants on $dealId must never pass audit",
                false,
                guest.lastAuditPassed
            )
        }
    }

    @Test
    fun hostRelayedHouseRulesRequireValidEd25519Signatures() {
        val rng = SecureRandom.getInstance("SHA1PRNG").apply { setSeed(31L) }
        val hostProf = Ed25519.createProfile("Host", random = rng)
        val g1Prof = Ed25519.createProfile("Guest1", random = rng)
        val g2Prof = Ed25519.createProfile("Guest2", random = rng)
        val transport = RecordingTransport(g2Prof.publicKeyHex)
        val g2Session = CardTableSession(g2Prof, transport, rng = rng)
        val rs = Ruleset(
            id = "rs-er",
            familyId = "shedding-speed",
            presetId = "egyptian-ratscrew",
            displayName = "ERS",
            deckSystemId = DeckSystemIds.FRENCH_52,
            matchMode = MatchMode.DROP_IN,
            ruleLockEnabled = false
        )
        val seats = listOf(
            Seat(0, hostProf.publicKeyHex, "Host"),
            Seat(1, g1Prof.publicKeyHex, "Guest1"),
            Seat(2, g2Prof.publicKeyHex, "Guest2")
        )
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.LobbySync(
                matchId = "m-hr-auth",
                hostPeerId = hostProf.publicKeyHex,
                rulesetCode = RulesetCodec.toShareCode(rs),
                playTempo = PlayTempo.REAL_TIME_REFLEX,
                fairPlayMode = FairPlayMode.HOST_DEALT,
                seats = seats,
                spectators = emptyList()
            )
        )

        // 1. Host cannot forge an unsigned Guest1 proposal (voting on it must never update ruleset)
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal("forged-1", "slapSandwiches", "false", g1Prof.publicKeyHex, signatureHex = "")
        )
        transport.deliver(hostProf.publicKeyHex, TableMessage.HouseRuleVote("forged-1", hostProf.publicKeyHex, approve = true))
        g2Session.voteOnHouseRule("forged-1", approve = true)
        assertNull(
            "Unsigned host-relayed guest proposal must not take effect",
            g2Session.ruleset?.houseRules?.get("slapSandwiches")
        )

        // 2. Signed host-relayed Guest 1 proposal is accepted (Guest 1 auto-votes approve; Host + G2 complete unanimity)
        val signedPropId = "signed-1"
        val validPropSig = HouseRuleAuth.signProposal(g1Prof, signedPropId, "slapSandwiches", "false")
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal(signedPropId, "slapSandwiches", "false", g1Prof.publicKeyHex, signatureHex = validPropSig)
        )
        transport.deliver(hostProf.publicKeyHex, TableMessage.HouseRuleVote(signedPropId, hostProf.publicKeyHex, approve = true))
        g2Session.voteOnHouseRule(signedPropId, approve = true)
        assertEquals(
            "Validly signed host-relayed guest proposal must apply once unanimous",
            "false",
            g2Session.ruleset?.houseRules?.get("slapSandwiches")
        )

        // 3. On a Host-originated proposal, a forged/tampered host-relayed Guest 1 vote must be rejected
        val votePropId = "host-prop-2"
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal(votePropId, "burnOnFalseSlap", "false", hostProf.publicKeyHex)
        )
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleVote(votePropId, g1Prof.publicKeyHex, approve = true, signatureHex = "00".repeat(64))
        )
        g2Session.voteOnHouseRule(votePropId, approve = true)
        assertNull(
            "Forged host-relayed guest vote must not reach unanimous approval",
            g2Session.ruleset?.houseRules?.get("burnOnFalseSlap")
        )

        // Now deliver Guest 1's real Ed25519-signed vote via Host -> reaches unanimous approval!
        val validVoteSig = HouseRuleAuth.signVote(g1Prof, votePropId, approve = true)
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleVote(votePropId, g1Prof.publicKeyHex, approve = true, signatureHex = validVoteSig)
        )
        assertEquals(
            "Validly signed host-relayed guest vote must apply house rule",
            "false",
            g2Session.ruleset?.houseRules?.get("burnOnFalseSlap")
        )
    }
}
