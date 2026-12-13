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
}
