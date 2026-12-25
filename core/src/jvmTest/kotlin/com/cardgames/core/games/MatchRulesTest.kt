package com.cardgames.core.games

import com.cardgames.core.catalog.GameTimeEstimator
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.HouseRuleAdvisor
import com.cardgames.core.model.HouseRuleFormatter
import com.cardgames.core.model.HouseRuleGrouper
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Ruleset
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The house rules about the whole Match, and the ones single games gained with them. */
class MatchRulesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun ruleset(id: String, rules: Map<String, String>): Ruleset =
        registry.getPreset(id)!!.defaultRuleset.let { it.copy(houseRules = it.houseRules + rules) }

    private fun table(id: String, players: Int, seed: Long, vararg rules: Pair<String, Any>): TableMatchController =
        TableMatchController(
            "match-$id", registry.getPreset(id)!!, ruleset(id, rules.associate { it.first to it.second.toString() }), PlayMode.SOLO_AI,
            (0 until players).map { Seat(it, "p$it", "P$it", isAi = true) }, Random(seed), autoStartFirstDeal = true, explicitInitialSeed = seed
        )

    private val TableMatchController.dealt: TableGame
        get() = TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }.get(this) as TableGame

    private fun TableMatchController.finishDeal() {
        var moves = 0
        while (!isDealComplete()) check(stepAiTurnIfNeeded() && moves++ < 5000) { "The Deal never ends" }
    }

    /** Plays the Match out and returns how many Deals it took. */
    private fun TableMatchController.finishMatch(most: Int = 80): Int {
        for (deal in 1..most) {
            finishDeal()
            if (snapshot().matchWinnerHeadline != null) return deal
            triggerAction(0, "NEXT_DEAL")
        }
        error("The Match never ends")
    }

    private fun rules(vararg set: Pair<String, Any>) = ruleset("hearts", set.associate { it.first to it.second.toString() })

    @Test
    fun everyGameThatOffersMatchRulesExistsAndKeepsScore() {
        for (id in MatchRules.presetIds) {
            val spec = assertNotNull(id, GameRegistry.spec(id)).let { GameRegistry.spec(id)!! }
            assertFalse("$id pays in chips, so it has no total to double", spec.chips)
            assertEquals("$id offers a rule twice", spec.houseRules.size, spec.houseRules.map { it.key }.distinct().size)
            assertTrue(id, spec.houseRules.any { it.key == MatchRules.DEAL_LIMIT })
        }
    }

    @Test
    fun goldenDealsCountDouble() {
        val golden = rules(MatchRules.GOLDEN_DEAL to 3)
        assertEquals(listOf(5, 0, -2), MatchRules.settle(golden, 2, listOf(0, 0, 0), listOf(5, 0, -2), lowerWins = false))
        assertEquals(listOf(10, 0, -4), MatchRules.settle(golden, 3, listOf(0, 0, 0), listOf(5, 0, -2), lowerWins = false))
        assertEquals("off by default", listOf(5, 0, -2), MatchRules.settle(rules(), 3, listOf(0, 0, 0), listOf(5, 0, -2), lowerWins = false))
    }

    @Test
    fun catchUpHelpsOnlyTheLastPlaces() {
        val help = rules(MatchRules.CATCH_UP to true)
        assertEquals("half as much again, rounded up", listOf(7, 11), MatchRules.settle(help, 2, listOf(30, 10), listOf(7, 7), lowerWins = false))
        assertEquals("half the penalty, rounded up", listOf(4, 7), MatchRules.settle(help, 2, listOf(30, 10), listOf(7, 7), lowerWins = true))
        assertEquals("nobody is behind at the start", listOf(7, 7), MatchRules.settle(help, 1, listOf(0, 0), listOf(7, 7), lowerWins = false))
        assertEquals("a loss is never made worse", listOf(7, -7), MatchRules.settle(help, 2, listOf(30, 10), listOf(7, -7), lowerWins = false))
        assertEquals("both partners share the help", listOf(4, 6, 4, 6), MatchRules.settle(help, 2, listOf(9, 3, 9, 3), listOf(4, 4, 4, 4), lowerWins = false))
    }

    @Test
    fun aMatchEndsAtItsLimitOrByMercy() {
        val limit = rules(MatchRules.DEAL_LIMIT to 4)
        assertNull(MatchRules.ending(limit, 3, listOf(9, 5), false, 50, null))
        assertEquals(0, MatchRules.ending(limit, 4, listOf(9, 5), false, 50, null)!!.winner)
        assertEquals("the low total leads", 1, MatchRules.ending(limit, 4, listOf(9, 5), true, 50, null)!!.winner)
        assertNull("a tie plays on", MatchRules.ending(limit, 4, listOf(9, 9, 1), false, 50, null))
        assertEquals("partners are not a tie", 1, MatchRules.ending(limit, 4, listOf(5, 9, 5, 9), false, 50, listOf(listOf(0, 2), listOf(1, 3)))!!.winner)

        val mercy = rules(MatchRules.MERCY to 50)
        assertNull(MatchRules.ending(mercy, 2, listOf(30, 6), false, 50, null))
        assertTrue(MatchRules.ending(mercy, 2, listOf(31, 6), false, 50, null)!!.byMercy)
        assertNull("no target, no mercy", MatchRules.ending(mercy, 2, listOf(300, 6), false, null, null))
    }

    @Test
    fun theTableStopsAtTheDealLimit() {
        // A tie for first place may add a Deal, so the limit is a minimum here and a cap on ties.
        for ((id, players) in listOf("spades" to 4, "hearts" to 4, "german-whist" to 2, "skat" to 3)) {
            val t = table(id, players, 11, MatchRules.DEAL_LIMIT to 4)
            val deals = t.finishMatch(12)
            assertTrue("$id took $deals Deals", deals <= 8)
        }
    }

    @Test
    fun theTableDoublesAGoldenDealAndKeepsPartnersLevel() {
        val t = table("spades", 4, 5, MatchRules.GOLDEN_DEAL to 3, MatchRules.CATCH_UP to true)
        var before = List(4) { 0 }
        for (deal in 1..3) {
            t.finishDeal()
            val now = (0 until 4).map { t.cumulativeScores[it] ?: 0 }
            assertEquals("Deal $deal", MatchRules.settle(t.ruleset, deal, before, t.dealt.points.toList(), false), now.zip(before) { a, b -> a - b })
            assertEquals(now[0], now[2])
            assertEquals(now[1], now[3])
            before = now
            if (deal < 3) t.triggerAction(0, "NEXT_DEAL")
        }
    }

    @Test
    fun gamesPlayTheirOwnNewRules() {
        assertEquals("no Nines leaves ten cards each", 10, table("doppelkopf", 4, 3, "withoutNines" to true).dealt.hands[0].size)
        assertEquals("the usual twelve", 12, table("doppelkopf", 4, 3).dealt.hands[0].size)
        assertEquals(9, table("matatu-uganda", 2, 3, "initialHandSize" to 9).dealt.hands[1].size)
        assertEquals("Canadian Salad played through once", 6, table("canadian-salad", 4, 3).finishMatch())
        val jokers = table("old-maid-babanuki", 4, 3, "mysteryOddCard" to true).dealt
        assertTrue("no Joker gives the odd card away", jokers.hands.none { hand -> hand.any { it.suit == "JOKER" } })
    }

    @Test
    fun theLobbyExplainsMatchRules() {
        val spades = registry.getPreset("spades")!!
        val group = HouseRuleGrouper.group(spades.houseRuleSpecs).single { it.id == "match-rules" }
        assertTrue(group.specs.map { it.key }.containsAll(listOf(MatchRules.DEAL_LIMIT, MatchRules.GOLDEN_DEAL, MatchRules.CATCH_UP, MatchRules.MERCY)))

        fun label(key: String, value: String, language: String) = HouseRuleFormatter.formatOptionLabel(group.specs.first { it.key == key }, value, language)
        assertEquals(listOf("Off", "4", "50%"), listOf(label(MatchRules.DEAL_LIMIT, "0", "en"), label(MatchRules.DEAL_LIMIT, "4", "en"), label(MatchRules.MERCY, "50", "en")))
        assertEquals("Aus", label(MatchRules.MERCY, "0", "de"))

        assertEquals(emptyList<String>(), HouseRuleAdvisor.review(spades, spades.defaultRuleset, 4).map { it.id })
        val tilted = ruleset("spades", mapOf(MatchRules.GOLDEN_DEAL to "3", MatchRules.CATCH_UP to "true", MatchRules.DEAL_LIMIT to "4"))
        assertEquals(setOf("goldenDeal", "catchUp", "shortMatch"), HouseRuleAdvisor.review(spades, tilted, 4).map { it.id }.toSet())

        fun minutes(id: String, vararg set: Pair<String, String>) = registry.getPreset(id)!!.let { p ->
            GameTimeEstimator.estimate(p, ruleset(id, set.toMap()), 4).adjustedMaxMinutes
        }
        assertTrue(minutes("spades", MatchRules.DEAL_LIMIT to "4") < minutes("spades"))
        assertTrue("lighter penalties keep Hearts going", minutes("hearts", MatchRules.CATCH_UP to "true") > minutes("hearts"))
    }
}
