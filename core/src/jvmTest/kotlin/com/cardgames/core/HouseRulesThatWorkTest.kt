package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.RealTimeReflexEngine
import com.cardgames.core.model.HouseRuleAdvisor
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A house rule that a game offers changes something in that game. */
class HouseRulesThatWorkTest {
    private val registry = DefaultFamilyRegistry.create()
    private fun preset(id: String) = registry.getPreset(id)!!
    private fun offered(id: String) = HouseRuleAdvisor.visibleSpecs(preset(id)).map { it.key }.toSet()

    private fun table(id: String, seed: Long, vararg rules: Pair<String, String>): TableMatchController {
        val p = preset(id)
        val ruleset = rules.fold(p.defaultRuleset) { r, (key, value) -> r.withHouseRule(key, value) }
        val seats = (0 until p.recommendedPlayers.max()).map { Seat(it, "p$it", "P$it", isAi = true, playChips = p.defaultRuleset.startingPlayChips) }
        return TableMatchController("rules", p, ruleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed * 7919)
    }

    private fun TableMatchController.cardsInHands(): List<Card> = seats.flatMap { snapshot(it.seatIndex, forceViewerSeat = true).handCards }

    @Test
    fun wildJokersAreInThePack() {
        val poker = registry.allPresets().filter { "jokersWild" in HouseRuleAdvisor.visibleSpecs(it).map { s -> s.key } && it.familyId == "poker-vying" }
        assertTrue("${poker.map { it.id }}", poker.map { it.id }.containsAll(listOf("texas-holdem", "omaha", "five-card-draw", "seven-card-stud")))
        for (p in poker) {
            fun jokers(vararg rules: Pair<String, String>) = (1L..60L).sumOf { seed -> table(p.id, seed, *rules).cardsInHands().count { it.suit == "JOKER" } }
            assertTrue("${p.id} deals Jokers when they are wild", jokers("jokersWild" to "true") > 0)
            assertEquals("${p.id} deals none otherwise", 0, jokers())
        }
    }

    @Test
    fun dealsWithWildJokersPlayToTheEnd() {
        for (id in listOf("texas-holdem", "omaha-hi-lo", "five-card-draw", "five-card-stud", "seven-card-stud-hi-lo")) for (seed in 1L..25L) {
            val t = table(id, seed, "jokersWild" to "true")
            var steps = 0
            while (!t.isDealComplete() && steps++ < 600) assertTrue("$id seed $seed", t.stepAiTurnIfNeeded())
            assertTrue("$id seed $seed", t.isDealComplete())
        }
    }

    @Test
    fun pokerGamesOfferOnlyRulesThatApplyToThem() {
        // Lowball and Badugi hands have no use for a wild card, stud has no blinds, and only a shared board can be run twice.
        for (id in listOf("razz", "badugi", "deuce-to-seven-triple-draw")) {
            assertTrue(id, offered(id).none { it.endsWith("Wild") })
            assertFalse(id, "runItTwice" in offered(id))
        }
        for (id in listOf("razz", "five-card-stud", "seven-card-stud", "seven-card-stud-hi-lo")) assertFalse(id, "straddleEnabled" in offered(id))
        assertEquals(setOf("oneEyedJacksWild"), offered("short-deck-6-plus").filter { it.endsWith("Wild") }.toSet())
        assertTrue(offered("texas-holdem").containsAll(listOf("straddleEnabled", "runItTwice", "deucesWild", "jokersWild", "oneEyedJacksWild", "bettingLimit")))
    }

    @Test
    fun slapjackCanAlsoSlapWhatItsHouseRulesAdd() {
        val rules = preset("slapjack").defaultRuleset
        fun card(rank: Int, suit: String = "SPADES") = Card(rank * 10 + suit.length, DeckSystemIds.FRENCH_52, 0, suit, rank, "", "")
        val double = listOf(card(3), card(7), card(7, "HEARTS"))
        val marriage = listOf(card(3), card(12), card(13))
        for (pile in listOf(double, marriage)) assertFalse(RealTimeReflexEngine.isSlappable(pile, rules))
        assertTrue(RealTimeReflexEngine.isSlappable(listOf(card(3), card(11)), rules))
        assertTrue(RealTimeReflexEngine.isSlappable(double, rules.withHouseRule("slapDoubles", "true")))
        assertTrue(RealTimeReflexEngine.isSlappable(marriage, rules.withHouseRule("slapMarriage", "true")))
        assertFalse(RealTimeReflexEngine.isSlappable(marriage, rules.withHouseRule("slapDoubles", "true")))
        assertTrue(RealTimeReflexEngine.isSlappable(listOf(card(3), card(11)), rules.withHouseRule("slapDoubles", "true")))
    }
}
