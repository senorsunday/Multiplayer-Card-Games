package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.RummyMeldingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RummyCandidateSearchTest {

    private val registry = DefaultFamilyRegistry.create()
    private var nextId = 1

    private fun card(suit: String, rank: Int) =
        Card(nextId++, DeckSystemIds.FRENCH_54_JOKERS, 0, suit, rank, "$suit$rank", "$rank of $suit")

    private fun joker() = card("JOKER", 0)

    @Test
    fun indianRummyFindsLongerWildAssistedRun() {
        val rules = registry.getPreset("indian-rummy")!!.defaultRuleset
        val hand = listOf(
            card("HEARTS", 4), card("HEARTS", 5), card("HEARTS", 7), joker(),
            card("SPADES", 3), card("SPADES", 4), card("SPADES", 5),
            card("CLUBS", 8), card("CLUBS", 9), card("CLUBS", 10),
            card("SPADES", 13), card("HEARTS", 13), card("DIAMONDS", 13)
        )
        assertNotNull(RummyMeldingEngine.findValidIndianRummyDeclaration(hand, rules))
    }

    @Test
    fun indianRummyKeepsDuplicateCopiesForTwoIdenticalRuns() {
        val rules = registry.getPreset("indian-rummy")!!.defaultRuleset
        val hand = listOf(
            card("HEARTS", 14), card("HEARTS", 2), card("HEARTS", 3),
            card("HEARTS", 14), card("HEARTS", 2), card("HEARTS", 3),
            card("SPADES", 13), card("HEARTS", 13), card("DIAMONDS", 13), card("CLUBS", 13),
            card("SPADES", 12), card("HEARTS", 12), card("DIAMONDS", 12)
        )
        assertNotNull(RummyMeldingEngine.findValidIndianRummyDeclaration(hand, rules))
    }

    @Test
    fun indianRummyUsesTwoJokersInOneSet() {
        val rules = registry.getPreset("indian-rummy")!!.defaultRuleset
        val hand = listOf(
            card("CLUBS", 13), joker(), joker(),
            card("HEARTS", 3), card("HEARTS", 4), card("HEARTS", 5),
            card("DIAMONDS", 6), card("DIAMONDS", 7), card("DIAMONDS", 8),
            card("SPADES", 9), card("SPADES", 10), card("SPADES", 11), card("SPADES", 12)
        )
        assertNotNull(RummyMeldingEngine.findValidIndianRummyDeclaration(hand, rules))
    }

    @Test
    fun indianRummyRejectsADeclarationThatLeavesAJokerUnmelded() {
        val base = registry.getPreset("indian-rummy")!!.defaultRuleset
        val rules = base.copy(houseRules = base.houseRules + ("jokersWild" to "false"))
        val hand = listOf(
            card("HEARTS", 3), card("HEARTS", 4), card("HEARTS", 5),
            card("SPADES", 3), card("SPADES", 4), card("SPADES", 5),
            card("CLUBS", 8), card("CLUBS", 9), card("CLUBS", 10),
            card("DIAMONDS", 8), card("DIAMONDS", 9), card("DIAMONDS", 10),
            joker()
        )
        assertNull(RummyMeldingEngine.findValidIndianRummyDeclaration(hand, rules, maxDeadwood = 10))
    }

    @Test
    fun ginFindsFourCardSetsCompletedByAWildDeuce() {
        val base = registry.getPreset("gin-rummy")!!.defaultRuleset
        val rules = base.copy(houseRules = base.houseRules + ("deucesWild" to "true"))
        val hand = listOf(
            card("SPADES", 5), card("HEARTS", 5), card("DIAMONDS", 5),
            card("SPADES", 9), card("HEARTS", 9), card("DIAMONDS", 9),
            card("SPADES", 13), card("HEARTS", 13), card("DIAMONDS", 13),
            card("SPADES", 2)
        )
        assertEquals(0, RummyMeldingEngine.extractOptimalMelds(hand, rules).second)
    }

    @Test
    fun exitLayDownFindsTheJokerRunThatCoversTheHand() {
        val rules = registry.getPreset("classic-rummy-500")!!.defaultRuleset
        val hand = listOf(card("SPADES", 3), card("SPADES", 4), card("SPADES", 5), joker())
        val cover = RummyMeldingEngine.fullCoverMelds(hand, rules)
        assertNotNull(cover)
        assertEquals(hand.map { it.id }.toSet(), cover!!.flatMap { it.cards }.map { it.id }.toSet())
        // A Joker nothing can use leaves no cover, so it stays in the hand.
        assertNull(RummyMeldingEngine.fullCoverMelds(listOf(card("SPADES", 3), card("HEARTS", 9), joker()), rules))
    }
}
