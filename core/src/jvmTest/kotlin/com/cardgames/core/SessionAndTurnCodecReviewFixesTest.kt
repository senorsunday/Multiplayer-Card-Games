package com.cardgames.core

import com.cardgames.core.crypto.*
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.*
import com.cardgames.core.protocol.*
import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

class SessionAndTurnCodecReviewFixesTest {

    private fun seededRandom(seed: Long): SecureRandom =
        SecureRandom.getInstance("SHA1PRNG").apply { setSeed(seed) }

    private val dropIn = Ruleset(
        id = "rs-dropin",
        familyId = "real-time-reflex",
        presetId = "egyptian-ratscrew",
        displayName = "ERS",
        deckSystemId = DeckSystemIds.FRENCH_52,
        matchMode = MatchMode.DROP_IN,
        ruleLockEnabled = false
    )

    @Test
    fun votesArrivingBeforeTheirProposalAreKept() {
        val rng = seededRandom(7L)
        val pHost = Ed25519.createProfile("Host", random = rng)
        val pGuest = Ed25519.createProfile("Guest", random = rng)
        val pEve = Ed25519.createProfile("Eve", random = rng)
        // Full mesh: Eve's vote reaches both peers directly, ahead of the proposal it answers.
        val hub = InMemoryTransportHub()
        val host = CardTableSession(pHost, hub.createTransport(pHost.publicKeyHex), rng = rng)
        val guest = CardTableSession(pGuest, hub.createTransport(pGuest.publicKeyHex), rng = rng)
        val eveTransport = hub.createTransport(pEve.publicKeyHex)
        val seats = listOf(
            Seat(0, pHost.publicKeyHex, "Host"),
            Seat(1, pGuest.publicKeyHex, "Guest"),
            Seat(2, pEve.publicKeyHex, "Eve")
        )
        host.hostSetupLobby("m-early", dropIn, PlayTempo.REAL_TIME_REFLEX, seats)

        // Eve's approval overtakes the proposal it answers.
        eveTransport.broadcast(TableMessage.HouseRuleVote("p-early", pEve.publicKeyHex, true))
        assertTrue(host.proposeBetweenDealHouseRule("p-early", "slapTens", "true"))
        guest.voteOnHouseRule("p-early", approve = true)
        assertEquals("true", host.ruleset?.houseRules?.get("slapTens"))
        assertEquals("true", guest.ruleset?.houseRules?.get("slapTens"))
    }

    @Test
    fun onlyOneProposalPerRuleMayBePending() {
        val rng = seededRandom(8L)
        val pHost = Ed25519.createProfile("Host", random = rng)
        val pGuest = Ed25519.createProfile("Guest", random = rng)
        val hub = InMemoryTransportHub(starHostPeerId = pHost.publicKeyHex)
        val host = CardTableSession(pHost, hub.createTransport(pHost.publicKeyHex), rng = rng)
        val guest = CardTableSession(pGuest, hub.createTransport(pGuest.publicKeyHex), rng = rng)
        val seats = listOf(Seat(0, pHost.publicKeyHex, "Host"), Seat(1, pGuest.publicKeyHex, "Guest"))
        host.hostSetupLobby("m-conc", dropIn, PlayTempo.REAL_TIME_REFLEX, seats)

        assertTrue(host.proposeBetweenDealHouseRule("p-a", "slapTens", "true"))
        assertFalse(guest.proposeBetweenDealHouseRule("p-b", "slapTens", "false"))
        guest.voteOnHouseRule("p-a", approve = true)
        assertEquals("true", host.ruleset?.houseRules?.get("slapTens"))
        assertEquals("true", guest.ruleset?.houseRules?.get("slapTens"))
    }

    @Test
    fun hostRejectsADealThatCannotBeFullyAllocated() {
        val rng = seededRandom(9L)
        val pHost = Ed25519.createProfile("Host", random = rng)
        val pGuest = Ed25519.createProfile("Guest", random = rng)
        val hub = InMemoryTransportHub(starHostPeerId = pHost.publicKeyHex)
        val host = CardTableSession(pHost, hub.createTransport(pHost.publicKeyHex), rng = rng)
        val seats = listOf(Seat(0, pHost.publicKeyHex, "Host"), Seat(1, pGuest.publicKeyHex, "Guest"))
        host.hostSetupLobby("m-alloc", dropIn, PlayTempo.REAL_TIME_REFLEX, seats)
        assertThrows(IllegalArgumentException::class.java) {
            host.hostStartDeal("deal-big", totalCards = 10, cardsPerSeat = 5, publicPoolCount = 1)
        }
        host.hostStartDeal("deal-fit", totalCards = 10, cardsPerSeat = 5)
    }

    @Test
    fun turnPacketsRefuseUnusableKeysAndOverlongHistories() {
        val rng = seededRandom(10L)
        val alice = Ed25519.createProfile("Alice", random = rng)
        val resync = TableMessage.ResyncState(
            matchId = "m-turn",
            presetId = "egyptian-ratscrew",
            rulesetCode = RulesetCodec.toShareCode(dropIn),
            dealNumber = 1,
            dealSeed = 1L,
            actionHistory = listOf("ACT:0:DRAW"),
            cumulativeScores = emptyMap(),
            seats = listOf(Seat(0, alice.publicKeyHex, "Alice")),
            spectators = emptyList()
        )
        assertTrue(MessageTurnCodec.createSignedPacket(resync, alice, 1).verifySignature())

        val broken = alice.copy(privateKeyHex = "00")
        assertThrows(IllegalStateException::class.java) { MessageTurnCodec.createSignedPacket(resync, broken, 1) }

        val tooLong = resync.copy(actionHistory = List(TableMessageProtobufCodec.MAX_PROTO_ACTIONS + 1) { "ACT:0:DRAW" })
        assertThrows(IllegalArgumentException::class.java) { MessageTurnCodec.createSignedPacket(tooLong, alice, 1) }
    }
}
