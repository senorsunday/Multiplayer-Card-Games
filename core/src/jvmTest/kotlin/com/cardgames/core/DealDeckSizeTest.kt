package com.cardgames.core

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.*
import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

/** A Guest sizes a Host-Dealt deck from the synced rules itself, the way the app wires it. */
class DealDeckSizeTest {
    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun aFourSeatHeartsDealUsesOneFrenchPack() {
        val rules = registry.getPreset("hearts")!!.defaultRuleset
        assertEquals(52, TableMatchController.dealDeckSize(registry, rules, 4))
    }

    @Test
    fun anUnknownPresetLeavesTheSizeUnknown() {
        val rules = registry.getPreset("hearts")!!.defaultRuleset.copy(presetId = "no-such-game")
        assertNull(TableMatchController.dealDeckSize(registry, rules, 4))
    }

    @Test
    fun aGuestAuditsAHostDealtDealAgainstTheSizeItWorkedOut() {
        val rng = SecureRandom.getInstance("SHA1PRNG").apply { setSeed(7L) }
        val profiles = (0 until 12).map { Ed25519.createProfile("Seat $it", random = rng) }
        val hub = InMemoryTransportHub(starHostPeerId = profiles[0].publicKeyHex)
        val sizeFromRules: (Ruleset, List<Seat>) -> Int? = { r, s -> TableMatchController.dealDeckSize(registry, r, s.size) }
        val sessions = profiles.map { p ->
            CardTableSession(p, hub.createTransport(p.publicKeyHex), rng = rng, deckSizeFor = sizeFromRules)
        }
        val seats = profiles.mapIndexed { i, p -> Seat(i, p.publicKeyHex, p.displayName) }
        val rules = registry.getPreset("egyptian-ratscrew")!!.defaultRuleset
        val size = TableMatchController.dealDeckSize(registry, rules, seats.size)!!
        sessions[0].hostSetupLobby("match-size", rules, PlayTempo.TURN_BASED, seats, emptyList())
        sessions.forEach { assertEquals(FairPlayMode.HOST_DEALT, it.fairPlayMode) }

        sessions[0].hostStartDeal(dealId = "deal-1", totalCards = size, cardsPerSeat = 2, publicPoolCount = 2)
        sessions[0].hostPublishPostDealAudit()
        sessions.drop(1).forEach { assertEquals(true, it.lastAuditPassed) }

        // A Host that deals from a short deck fails every Guest's audit.
        sessions[0].hostStartDeal(dealId = "deal-2", totalCards = size - 1, cardsPerSeat = 2, publicPoolCount = 2)
        sessions[0].hostPublishPostDealAudit()
        sessions.drop(1).forEach { assertEquals(false, it.lastAuditPassed) }
    }

    @Test
    fun aHostsOversizedDeckRulesAreRefusedBeforeAnyCardIsMade() {
        val cheat = registry.getPreset("cheat")!!.defaultRuleset
        val start = System.nanoTime()
        // A million packs, or a hand of a hundred million cards, would build billions of cards.
        assertNull(TableMatchController.dealDeckSize(registry, cheat.copy(houseRules = cheat.houseRules + ("deckCopies" to "1000000")), 4))
        val poker = registry.getPreset("texas-holdem")!!.defaultRuleset
        assertNull(TableMatchController.dealDeckSize(registry, poker.copy(houseRules = poker.houseRules + ("holeCardsPerSeat" to "100000000")), 4))
        assertNull(TableMatchController.dealDeckSize(registry, poker.copy(houseRules = poker.houseRules + ("holeCardsPerSeat" to Int.MAX_VALUE.toString())), 12))
        // A game with its own rules deals its own pack whatever the message says.
        val hearts = registry.getPreset("hearts")!!.defaultRuleset
        assertEquals(52, TableMatchController.dealDeckSize(registry, hearts.copy(houseRules = hearts.houseRules + ("deckCopies" to "1000000")), 4))
        assertTrue("refused without building the decks", System.nanoTime() - start < 2_000_000_000L)
        // The most packs allowed still deal.
        val most = com.cardgames.core.deck.DeckScaler.MAX_DECK_COPIES
        assertEquals(52 * most, TableMatchController.dealDeckSize(registry, cheat.copy(houseRules = cheat.houseRules + ("deckCopies" to "$most")), 4))
    }

    @Test
    fun everyGameStillSizesItsDeckAtItsLargestTable() {
        val unfit = registry.allPresets().filter { p ->
            TableMatchController.dealDeckSize(registry, p.defaultRuleset, p.maxPlayers) == null
        }.map { "${it.id}@${it.maxPlayers}" }
        assertEquals(emptyList<String>(), unfit)
    }
}
