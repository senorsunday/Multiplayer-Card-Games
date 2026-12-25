package com.cardgames.core

import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test

class AdventurousHouseRulesReviewFixesTest {
    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun deckCopiesThatCannotSupplyTheTableAreExcluded() {
        // Nine-seat Omaha: 36 hole cards, five on the board and the burns fit one pack of 52 but not one of 36.
        val omaha = registry.getPreset("omaha")!!
        val short = omaha.defaultRuleset.copy(deckSystemId = DeckSystemIds.STRIPPED_36)
        val nineSeats = AdventurousHouseRules.allowedDeckCopies(omaha, 9, short)
        assertFalse(1 in nineSeats)
        assertTrue(null in nineSeats)
        assertTrue(2 in nineSeats)
        assertTrue(1 in AdventurousHouseRules.allowedDeckCopies(omaha, 2, short))
    }

    @Test
    fun deckSwapsKeepTheNativeDeckAndScoringSuits() {
        val holdem = registry.getPreset("texas-holdem")!!
        assertEquals(DeckSystemIds.FRENCH_52, AdventurousHouseRules.compatibleDeckSwaps(holdem).first().deckSystemId)
        // Games that play their own rules are dealt from their own pack, whatever a saved ruleset asks for.
        for (id in listOf("french-tarot", "swiss-jass", "hearts")) {
            val preset = registry.getPreset(id)!!
            assertTrue(id, AdventurousHouseRules.compatibleDeckSwaps(preset).isEmpty())
            val seats = preset.recommendedPlayers.first()
            assertEquals(id, com.cardgames.core.engine.TableMatchController.dealDeckSize(registry, preset.defaultRuleset, seats),
                com.cardgames.core.engine.TableMatchController.dealDeckSize(registry, preset.defaultRuleset.copy(deckSystemId = DeckSystemIds.LATIN_48), seats))
        }
    }

    @Test
    fun heartsCustomSuitsKeepHeartsAndSpades() {
        val hearts = familyEngineRules(registry.getPreset("hearts")!!)
        val withLatin = AdventurousHouseRules.toggleSuitGroup(hearts, AdventurousHouseRules.LATIN_SUIT_IDS)
        val withoutFrench = AdventurousHouseRules.toggleSuitGroup(withLatin, AdventurousHouseRules.FRENCH_SUIT_IDS)
        val suits = AdventurousHouseRules.effectiveSuits(withoutFrench)
        assertTrue(suits.containsAll(listOf("HEARTS", "SPADES")))
        assertTrue(suits.containsAll(AdventurousHouseRules.LATIN_SUIT_IDS))
    }

    @Test
    fun doppelkopfDoesNotOfferReverseRankOrder() {
        assertFalse(AdventurousHouseRules.supportsReverseRankOrder(registry.getPreset("doppelkopf")!!))
        assertTrue(AdventurousHouseRules.supportsReverseRankOrder(registry.getPreset("egyptian-ratscrew")!!))
    }
}
