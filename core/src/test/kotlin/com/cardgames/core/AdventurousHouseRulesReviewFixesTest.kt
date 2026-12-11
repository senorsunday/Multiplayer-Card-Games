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
        val indian = registry.getPreset("indian-rummy")!!
        val fourSeats = AdventurousHouseRules.allowedDeckCopies(indian, 4)
        assertFalse(1 in fourSeats)
        assertTrue(null in fourSeats)
        assertTrue(2 in fourSeats)
        assertTrue(1 in AdventurousHouseRules.allowedDeckCopies(indian, 2))
    }

    @Test
    fun deckSwapsKeepTheNativeDeckAndScoringSuits() {
        val tarot = registry.getPreset("french-tarot")!!
        assertEquals(listOf(DeckSystemIds.TAROT_78), AdventurousHouseRules.compatibleDeckSwaps(tarot).map { it.deckSystemId })

        val jass = registry.getPreset("swiss-jass")!!
        assertEquals(DeckSystemIds.SWISS_36, AdventurousHouseRules.compatibleDeckSwaps(jass).first().deckSystemId)

        val hearts = registry.getPreset("hearts")!!
        val heartsDecks = AdventurousHouseRules.compatibleDeckSwaps(hearts).map { it.deckSystemId }
        assertFalse(DeckSystemIds.LATIN_40 in heartsDecks)
        assertTrue(DeckSystemIds.FRENCH_52 in heartsDecks)
    }

    @Test
    fun heartsCustomSuitsKeepHeartsAndSpades() {
        val hearts = registry.getPreset("hearts")!!.defaultRuleset
        val withLatin = AdventurousHouseRules.toggleSuitGroup(hearts, AdventurousHouseRules.LATIN_SUIT_IDS)
        val withoutFrench = AdventurousHouseRules.toggleSuitGroup(withLatin, AdventurousHouseRules.FRENCH_SUIT_IDS)
        val suits = AdventurousHouseRules.effectiveSuits(withoutFrench)
        assertTrue(suits.containsAll(listOf("HEARTS", "SPADES")))
        assertTrue(suits.containsAll(AdventurousHouseRules.LATIN_SUIT_IDS))
    }

    @Test
    fun doppelkopfDoesNotOfferReverseRankOrder() {
        assertFalse(AdventurousHouseRules.supportsReverseRankOrder(registry.getPreset("doppelkopf")!!))
        assertTrue(AdventurousHouseRules.supportsReverseRankOrder(registry.getPreset("spades")!!))
    }
}
