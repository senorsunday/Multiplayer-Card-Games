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

        // 5. A fresh honest deal resets the sticky flag and passes audit; a matching late grant keeps pass,
        //    whereas a post-audit conflicting grant immediately invalidates lastAuditPassed.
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
        // Matching late grant leaves passing verdict intact
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPrivateHandGrant("deal-4", guestProfile.publicKeyHex, mapOf(0 to 0))
        )
        assertEquals("Matching post-audit grant must preserve pass verdict", true, guest.lastAuditPassed)
        // Conflicting late grant flips lastAuditPassed to false immediately
        transport.deliver(
            hostProfile.publicKeyHex,
            TableMessage.HostPrivateHandGrant("deal-4", guestProfile.publicKeyHex, mapOf(0 to 3))
        )
        assertEquals("Conflicting post-audit grant must invalidate pass verdict", false, guest.lastAuditPassed)

        // 6. Commitment arriving before LobbySync populates expectedDeckSize on identical retry after LobbySync
        val lateSyncTransport = RecordingTransport(guestProfile.publicKeyHex)
        val lateSyncGuest = CardTableSession(guestProfile, lateSyncTransport, rng = rng, deckSizeFor = { _, _ -> 4 })
        val (commitment5, auditReveal5) = HostDealtAudit.createCommitment(hostProfile, "deal-5", deckOrder, rng)
        lateSyncTransport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment5))
        lateSyncTransport.deliver(hostProfile.publicKeyHex, sync)
        lateSyncTransport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment5))
        lateSyncTransport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal5))
        assertEquals(
            "Identical commitment retry after LobbySync must populate expectedDeckSize and pass audit",
            true,
            lateSyncGuest.lastAuditPassed
        )

        // 7. After a pass, a first observation of a slot the guest hadn't seen must match the audited deck.
        val (commitment6, auditReveal6) = HostDealtAudit.createCommitment(hostProfile, "deal-6", deckOrder, rng)
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment6))
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal6))
        assertEquals(true, guest.lastAuditPassed)
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostPublicCardReveal("deal-6", 2, 2))
        assertEquals("A late reveal that matches the audited deck keeps the pass", true, guest.lastAuditPassed)
        transport.deliver(hostProfile.publicKeyHex, TableMessage.HostPublicCardReveal("deal-6", 3, 1))
        assertEquals("A late first reveal that contradicts the audited deck fails the deal", false, guest.lastAuditPassed)

        // 8. A conflict seen before the deck size is known stays a failure when the audit arrives.
        val noSizeTransport = RecordingTransport(guestProfile.publicKeyHex)
        val noSizeGuest = CardTableSession(guestProfile, noSizeTransport, rng = rng, deckSizeFor = { _, _ -> 4 })
        val (commitment7, auditReveal7) = HostDealtAudit.createCommitment(hostProfile, "deal-7", deckOrder, rng)
        noSizeTransport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment7))
        noSizeTransport.deliver(hostProfile.publicKeyHex, TableMessage.HostPublicCardReveal("deal-7", 0, 0))
        noSizeTransport.deliver(hostProfile.publicKeyHex, TableMessage.HostPublicCardReveal("deal-7", 0, 1))
        noSizeTransport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal7))
        assertEquals("A known conflict fails the deal even with no deck size yet", false, noSizeGuest.lastAuditPassed)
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
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            repeat(40) { idx ->
                val dealId = "race-deal-$idx"
                val (commitment, auditReveal) = HostDealtAudit.createCommitment(hostProfile, dealId, deckOrder, rng)
                transport.deliver(hostProfile.publicKeyHex, TableMessage.HostCommitBroadcast(commitment))

                val barrier = java.util.concurrent.CyclicBarrier(2)
                val f1 = pool.submit {
                    barrier.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    transport.deliver(
                        hostProfile.publicKeyHex,
                        TableMessage.HostPrivateHandGrant(dealId, guestProfile.publicKeyHex, mapOf(0 to 1))
                    )
                }
                val f2 = pool.submit {
                    barrier.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    transport.deliver(
                        hostProfile.publicKeyHex,
                        TableMessage.HostPrivateHandGrant(dealId, guestProfile.publicKeyHex, mapOf(0 to 0))
                    )
                }
                // Require both deliveries to finish without timeout or exception before auditing.
                f1.get(5, java.util.concurrent.TimeUnit.SECONDS)
                f2.get(5, java.util.concurrent.TimeUnit.SECONDS)

                transport.deliver(hostProfile.publicKeyHex, TableMessage.HostAuditBroadcast(auditReveal))
                assertEquals(
                    "Concurrent conflicting grants on $dealId must never pass audit",
                    false,
                    guest.lastAuditPassed
                )
            }
        } finally {
            pool.shutdownNow()
            pool.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)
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
        val matchId = "m-hr-auth"
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.LobbySync(
                matchId = matchId,
                hostPeerId = hostProf.publicKeyHex,
                rulesetCode = RulesetCodec.toShareCode(rs),
                playTempo = PlayTempo.REAL_TIME_REFLEX,
                fairPlayMode = FairPlayMode.HOST_DEALT,
                seats = seats,
                spectators = emptyList()
            )
        )

        // 1. Host cannot forge an unsigned Guest1 proposal or replay one signed for another match
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal("forged-1", "slapSandwiches", "false", g1Prof.publicKeyHex, signatureHex = "", matchId = matchId)
        )
        val wrongMatchSig = HouseRuleAuth.signProposal(g1Prof, "replayed-other-match", "slapSandwiches", "false", matchId = "other-match")
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal("replayed-other-match", "slapSandwiches", "false", g1Prof.publicKeyHex, signatureHex = wrongMatchSig, matchId = "other-match")
        )
        transport.deliver(hostProf.publicKeyHex, signedVote(hostProf, matchId, g1Prof.publicKeyHex, "forged-1", "slapSandwiches", "false"))
        g2Session.voteOnHouseRule("forged-1", approve = true)
        assertNull(
            "Unsigned or cross-match host-relayed guest proposal must not take effect",
            g2Session.ruleset?.houseRules?.get("slapSandwiches")
        )

        // 2. Signed host-relayed Guest 1 proposal is accepted (Guest 1 auto-votes approve; Host + G2 complete unanimity)
        val signedPropId = "signed-1"
        val validPropSig = HouseRuleAuth.signProposal(g1Prof, signedPropId, "slapSandwiches", "false", matchId = matchId)
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal(signedPropId, "slapSandwiches", "false", g1Prof.publicKeyHex, signatureHex = validPropSig, matchId = matchId)
        )
        transport.deliver(hostProf.publicKeyHex, signedVote(hostProf, matchId, g1Prof.publicKeyHex, signedPropId, "slapSandwiches", "false"))
        g2Session.voteOnHouseRule(signedPropId, approve = true)
        assertEquals(
            "Validly signed host-relayed guest proposal must apply once unanimous",
            "false",
            g2Session.ruleset?.houseRules?.get("slapSandwiches")
        )

        // 3. (Negative ballots are checked one at a time after step 5.)
        val votePropId = "host-prop-2"
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal(votePropId, "burnOnFalseSlap", "false", hostProf.publicKeyHex, signatureHex = HouseRuleAuth.signProposal(hostProf, votePropId, "burnOnFalseSlap", "false", matchId = matchId), matchId = matchId)
        )
        val actualDigest = HouseRuleAuth.proposalDigestHex(matchId, hostProf.publicKeyHex, votePropId, "burnOnFalseSlap", "false")
        // 4. Vote revision rollback protection: Guest 1 votes approve (rev=1) then changes to reject (rev=2);
        //    replaying rev=1 approve MUST NOT overwrite rev=2 reject!
        val rev1ApproveSig = HouseRuleAuth.signVote(g1Prof, votePropId, approve = true, actualDigest, revision = 1)
        val rev2RejectSig = HouseRuleAuth.signVote(g1Prof, votePropId, approve = false, actualDigest, revision = 2)
        val rev1Approve = TableMessage.HouseRuleVote(votePropId, g1Prof.publicKeyHex, approve = true, signatureHex = rev1ApproveSig, proposalDigestHex = actualDigest, revision = 1)
        val rev2Reject = TableMessage.HouseRuleVote(votePropId, g1Prof.publicKeyHex, approve = false, signatureHex = rev2RejectSig, proposalDigestHex = actualDigest, revision = 2)
        transport.deliver(hostProf.publicKeyHex, rev1Approve)
        transport.deliver(hostProf.publicKeyHex, rev2Reject)
        // Replay older rev=1 approve -> must be ignored!
        transport.deliver(hostProf.publicKeyHex, rev1Approve)
        // Now G2 votes approve: because G1's latest revision is rev=2 (false), proposal completes as REJECTED!
        g2Session.voteOnHouseRule(votePropId, approve = true)
        assertNull(
            "Replayed older vote revision must not overwrite newer reject decision",
            g2Session.ruleset?.houseRules?.get("burnOnFalseSlap")
        )

        // 5. Fresh proposal with valid rev=1 approve reaches unanimous approval
        val votePropId3 = "host-prop-3"
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal(votePropId3, "burnOnFalseSlap", "false", hostProf.publicKeyHex, signatureHex = HouseRuleAuth.signProposal(hostProf, votePropId3, "burnOnFalseSlap", "false", matchId = matchId), matchId = matchId)
        )
        val digest3 = HouseRuleAuth.proposalDigestHex(matchId, hostProf.publicKeyHex, votePropId3, "burnOnFalseSlap", "false")
        val validVoteSig3 = HouseRuleAuth.signVote(g1Prof, votePropId3, approve = true, digest3, revision = 1)
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleVote(votePropId3, g1Prof.publicKeyHex, approve = true, signatureHex = validVoteSig3, proposalDigestHex = digest3, revision = 1)
        )
        g2Session.voteOnHouseRule(votePropId3, approve = true)
        assertEquals(
            "Validly signed host-relayed guest vote matching proposal digest must apply house rule",
            "false",
            g2Session.ruleset?.houseRules?.get("burnOnFalseSlap")
        )

        // 6. Each bad approval, on its own fresh proposal with every other approval already in, must not
        //    complete the ballot; the matching signed vote afterwards does.
        fun badApprovalIsRefused(propId: String, value: String, badVote: (digest: String) -> TableMessage.HouseRuleVote) {
            transport.deliver(
                hostProf.publicKeyHex,
                TableMessage.HouseRuleProposal(propId, "slapSandwiches", value, hostProf.publicKeyHex, signatureHex = HouseRuleAuth.signProposal(hostProf, propId, "slapSandwiches", value, matchId = matchId), matchId = matchId)
            )
            val digest = HouseRuleAuth.proposalDigestHex(matchId, hostProf.publicKeyHex, propId, "slapSandwiches", value)
            g2Session.voteOnHouseRule(propId, approve = true)
            val before = g2Session.ruleset?.houseRules?.get("slapSandwiches")
            transport.deliver(hostProf.publicKeyHex, badVote(digest))
            assertEquals("A bad approval ($propId) must leave the rule unchanged", before, g2Session.ruleset?.houseRules?.get("slapSandwiches"))
            val goodSig = HouseRuleAuth.signVote(g1Prof, propId, approve = true, digest, revision = 1)
            transport.deliver(
                hostProf.publicKeyHex,
                TableMessage.HouseRuleVote(propId, g1Prof.publicKeyHex, approve = true, signatureHex = goodSig, proposalDigestHex = digest, revision = 1)
            )
            assertEquals("The matching signed vote ($propId) must apply the rule", value, g2Session.ruleset?.houseRules?.get("slapSandwiches"))
        }
        badApprovalIsRefused("host-prop-forged", "true") { digest ->
            TableMessage.HouseRuleVote("host-prop-forged", g1Prof.publicKeyHex, approve = true, signatureHex = "00".repeat(64), proposalDigestHex = digest, revision = 1)
        }
        badApprovalIsRefused("host-prop-other-digest", "false") { _ ->
            val otherDigest = HouseRuleAuth.proposalDigestHex(matchId, hostProf.publicKeyHex, "host-prop-other-digest", "slapSandwiches", "true")
            val sig = HouseRuleAuth.signVote(g1Prof, "host-prop-other-digest", approve = true, otherDigest, revision = 1)
            TableMessage.HouseRuleVote("host-prop-other-digest", g1Prof.publicKeyHex, approve = true, signatureHex = sig, proposalDigestHex = otherDigest, revision = 1)
        }

        // 7. Early votes compete only within one digest: a higher revision for another digest, arriving
        //    before the proposal, can't displace the voter's vote for the real one.
        val earlyId = "host-prop-early"
        val realDigest = HouseRuleAuth.proposalDigestHex(matchId, hostProf.publicKeyHex, earlyId, "burnOnFalseSlap", "true")
        val fakeDigest = HouseRuleAuth.proposalDigestHex(matchId, hostProf.publicKeyHex, earlyId, "burnOnFalseSlap", "false")
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleVote(
                earlyId, g1Prof.publicKeyHex, approve = true,
                signatureHex = HouseRuleAuth.signVote(g1Prof, earlyId, approve = true, fakeDigest, revision = 2),
                proposalDigestHex = fakeDigest, revision = 2
            )
        )
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleVote(
                earlyId, g1Prof.publicKeyHex, approve = true,
                signatureHex = HouseRuleAuth.signVote(g1Prof, earlyId, approve = true, realDigest, revision = 1),
                proposalDigestHex = realDigest, revision = 1
            )
        )
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal(earlyId, "burnOnFalseSlap", "true", hostProf.publicKeyHex, signatureHex = HouseRuleAuth.signProposal(hostProf, earlyId, "burnOnFalseSlap", "true", matchId = matchId), matchId = matchId)
        )
        g2Session.voteOnHouseRule(earlyId, approve = true)
        assertEquals("The early vote for the real digest must still count", "true", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))

        // 8. A ballot left open when a new Match starts can't change the new Match's rules.
        val carryId = "host-prop-carry"
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleProposal(carryId, "burnOnFalseSlap", "false", hostProf.publicKeyHex, signatureHex = HouseRuleAuth.signProposal(hostProf, carryId, "burnOnFalseSlap", "false", matchId = matchId), matchId = matchId)
        )
        val carryDigest = HouseRuleAuth.proposalDigestHex(matchId, hostProf.publicKeyHex, carryId, "burnOnFalseSlap", "false")
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.HouseRuleVote(
                carryId, g1Prof.publicKeyHex, approve = true,
                signatureHex = HouseRuleAuth.signVote(g1Prof, carryId, approve = true, carryDigest, revision = 1),
                proposalDigestHex = carryDigest, revision = 1
            )
        )
        val nextRules = g2Session.ruleset!!
        transport.deliver(
            hostProf.publicKeyHex,
            TableMessage.LobbySync(
                matchId = "m-hr-auth-next",
                hostPeerId = hostProf.publicKeyHex,
                rulesetCode = RulesetCodec.toShareCode(nextRules),
                playTempo = PlayTempo.REAL_TIME_REFLEX,
                fairPlayMode = FairPlayMode.HOST_DEALT,
                seats = seats,
                spectators = emptyList()
            )
        )
        g2Session.voteOnHouseRule(carryId, approve = true)
        assertEquals("The old Match's ballot must not change the new Match's rules", "true", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))

        fun hostProposal(id: String, key: String, value: String, mid: String) = TableMessage.HouseRuleProposal(
            id, key, value, hostProf.publicKeyHex,
            signatureHex = HouseRuleAuth.signProposal(hostProf, id, key, value, matchId = mid), matchId = mid
        )
        fun sync(mid: String) = TableMessage.LobbySync(
            matchId = mid,
            hostPeerId = hostProf.publicKeyHex,
            rulesetCode = RulesetCodec.toShareCode(g2Session.ruleset!!),
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            fairPlayMode = FairPlayMode.HOST_DEALT,
            seats = seats,
            spectators = emptyList()
        )
        val nextMatch = "m-hr-auth-next"

        // 9. A decided ballot is final: replaying it after a later decision on the same rule can't reopen it.
        transport.deliver(hostProf.publicKeyHex, hostProposal("final-1", "burnOnFalseSlap", "false", nextMatch))
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, nextMatch, hostProf.publicKeyHex, "final-1", "burnOnFalseSlap", "false"))
        g2Session.voteOnHouseRule("final-1", approve = true)
        assertEquals("false", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))
        transport.deliver(hostProf.publicKeyHex, hostProposal("final-2", "burnOnFalseSlap", "true", nextMatch))
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, nextMatch, hostProf.publicKeyHex, "final-2", "burnOnFalseSlap", "true"))
        g2Session.voteOnHouseRule("final-2", approve = true)
        assertEquals("true", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))
        transport.deliver(hostProf.publicKeyHex, hostProposal("final-1", "burnOnFalseSlap", "false", nextMatch))
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, nextMatch, hostProf.publicKeyHex, "final-1", "burnOnFalseSlap", "false"))
        g2Session.voteOnHouseRule("final-1", approve = true)
        assertEquals("A replayed decided ballot must not reopen", "true", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))

        // 10. A vote for the next Match that arrives before that Match's sync is still held for its proposal.
        val thirdMatch = "m-hr-auth-third"
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, thirdMatch, hostProf.publicKeyHex, "early-third", "slapSandwiches", "true"))
        transport.deliver(hostProf.publicKeyHex, sync(thirdMatch))
        transport.deliver(hostProf.publicKeyHex, hostProposal("early-third", "slapSandwiches", "true", thirdMatch))
        g2Session.voteOnHouseRule("early-third", approve = true)
        assertEquals("The early vote must survive the Match change", "true", g2Session.ruleset?.houseRules?.get("slapSandwiches"))

        // 11. A blank-digest vote names no Match, so a new Match's proposal with the same ID can't count it.
        val fourthMatch = "m-hr-auth-fourth"
        g2Session.voteOnHouseRule("blank-id", approve = true)
        transport.deliver(hostProf.publicKeyHex, sync(fourthMatch))
        transport.deliver(hostProf.publicKeyHex, hostProposal("blank-id", "slapSandwiches", "false", fourthMatch))
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, fourthMatch, hostProf.publicKeyHex, "blank-id", "slapSandwiches", "false"))
        assertEquals("A blank-digest vote from the last Match must not count", "true", g2Session.ruleset?.houseRules?.get("slapSandwiches"))
        g2Session.voteOnHouseRule("blank-id", approve = true)
        assertEquals("false", g2Session.ruleset?.houseRules?.get("slapSandwiches"))

        // 12. A new Match may reuse an ID that an earlier Match decided.
        transport.deliver(hostProf.publicKeyHex, hostProposal("final-1", "burnOnFalseSlap", "false", fourthMatch))
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, fourthMatch, hostProf.publicKeyHex, "final-1", "burnOnFalseSlap", "false"))
        g2Session.voteOnHouseRule("final-1", approve = true)
        assertEquals("A decided ID from an earlier Match must be usable again", "false", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))

        // 13. Proposals that never arrive can't fill the early-vote buffer and block a real one.
        repeat(80) { i ->
            transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, fourthMatch, hostProf.publicKeyHex, "orphan-$i", "slapSandwiches", "true"))
        }
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, fourthMatch, hostProf.publicKeyHex, "after-orphans", "burnOnFalseSlap", "true"))
        transport.deliver(hostProf.publicKeyHex, hostProposal("after-orphans", "burnOnFalseSlap", "true", fourthMatch))
        g2Session.voteOnHouseRule("after-orphans", approve = true)
        assertEquals("An early vote after many orphans must still count", "true", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))

        // 14. A next-Match vote that reuses a decided ID and arrives before that Match's sync is still held.
        val fifthMatch = "m-hr-auth-fifth"
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, fifthMatch, hostProf.publicKeyHex, "after-orphans", "slapSandwiches", "true"))
        transport.deliver(hostProf.publicKeyHex, sync(fifthMatch))
        transport.deliver(hostProf.publicKeyHex, hostProposal("after-orphans", "slapSandwiches", "true", fifthMatch))
        g2Session.voteOnHouseRule("after-orphans", approve = true)
        assertEquals("A reused ID's early vote must survive", "true", g2Session.ruleset?.houseRules?.get("slapSandwiches"))

        // 15. When the buffer is full, the signer holding the most votes loses theirs first, so one
        //     signer's flood can't push out another Player's held vote.
        transport.deliver(hostProf.publicKeyHex, signedVote(g1Prof, fifthMatch, hostProf.publicKeyHex, "before-flood", "burnOnFalseSlap", "false"))
        repeat(80) { i ->
            transport.deliver(hostProf.publicKeyHex, signedVote(hostProf, fifthMatch, hostProf.publicKeyHex, "flood-$i", "slapSandwiches", "true"))
        }
        transport.deliver(hostProf.publicKeyHex, hostProposal("before-flood", "burnOnFalseSlap", "false", fifthMatch))
        g2Session.voteOnHouseRule("before-flood", approve = true)
        assertEquals("Another signer's flood must not evict this Player's held vote", "false", g2Session.ruleset?.houseRules?.get("burnOnFalseSlap"))
    }
}
