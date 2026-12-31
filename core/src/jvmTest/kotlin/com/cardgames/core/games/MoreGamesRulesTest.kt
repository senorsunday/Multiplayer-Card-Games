package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Referees the games of `MoreGamesPresets` against their rules, written out a second time here. */
class MoreGamesRulesTest {
    private val registry = DefaultFamilyRegistry.create()
    private val pack = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)

    /** Cards from short names such as `S14 H5`. */
    private fun cards(names: String): List<Card> = names.split(" ").map { name ->
        val suit = mapOf('S' to "SPADES", 'H' to "HEARTS", 'D' to "DIAMONDS", 'C' to "CLUBS").getValue(name[0])
        pack.first { it.suit == suit && it.rank == name.drop(1).toInt() }
    }

    private fun table(id: String, players: Int, seed: Int, rules: Map<String, String> = emptyMap()): TableMatchController {
        val preset = requireNotNull(registry.getPreset(id)) { id }
        val ruleset = preset.defaultRuleset.copy(houseRules = preset.defaultRuleset.houseRules + rules)
        return TableMatchController("more-$id", preset, ruleset, PlayMode.SOLO_AI, (0 until players).map { Seat(it, "p$it", "P$it", isAi = true) }, Random(seed))
    }

    private val TableMatchController.dealt: TableGame
        get() = TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }.get(this) as TableGame

    /** Plays the Deal out with random moves and returns how many tricks each Seat won. */
    private fun TableGame.playOut(seed: Int, watch: (Int, Opt) -> Unit = { _, _ -> }): List<Int> {
        val won = IntArray(n)
        val rng = Random(seed * 17)
        var moves = 0
        while (!over) {
            check(moves++ < 5000) { "The Deal never ends" }
            val seat = if (mayAct(turn)) turn else (0 until n).first { mayAct(it) }
            val opt = options(seat).random(rng)
            watch(seat, opt)
            val before = finishedTricks
            apply(seat, opt)
            if (finishedTricks > before) finishedTrickWinner?.let { won[it]++ }
        }
        return won.toList()
    }

    @Test
    fun cribbageHandsAreWorthWhatThePlayersKnowByHeart() {
        assertEquals("the best hand of all", 29, cribbageShow(cards("H5 S5 D5 C11"), cards("C5").single()))
        assertEquals("a double run with two fifteens", 12, cribbageShow(cards("C7 D8 H8 S9"), cards("C14").single()))
        assertEquals("a flush of five", 5, cribbageShow(cards("H2 H4 H6 H10"), cards("H13").single()))
        assertEquals("nothing at all", 0, cribbageShow(cards("S2 D4 H6 C8"), cards("S12").single()))
    }

    @Test
    fun threeCardHandsFollowTheOrderOfTheirCountry() {
        fun brag(names: String) = threeRank(cards(names), RunTop.ACE_THREE)
        val best = listOf("S3 H3 D3", "S14 H14 D14", "S14 S2 S3", "S14 S13 S12", "S14 H2 S3", "S14 H13 S12", "S14 S10 S2", "S14 H14 S2", "S14 H13 S11")
        assertEquals("Stop the Bus", best, best.sortedByDescending { brag(it) })
        fun kitti(names: String) = threeRank(cards(names), RunTop.ACE_KING)
        val order = listOf("S14 H14 D14", "S3 H3 D3", "S14 S13 S12", "S14 S2 S3", "S13 S12 S11", "S14 H13 S12", "S14 H2 S3", "S13 H12 S11")
        assertEquals("Kitti", order, order.sortedByDescending { kitti(it) })
    }

    @Test
    fun keinStichChargesFiveATrickAndRewardsTheMarch() {
        for (seed in 1..40) {
            val g = table("kein-stich", 4, seed).dealt
            var played = 0
            var led = ""
            val tricks = g.playOut(seed) { seat, opt ->
                val card = opt.cards.single()
                if (played++ % 4 == 0) led = card.suit
                else if (g.hands[seat].any { it.suit == led }) assertEquals("seed $seed follows suit", led, card.suit)
            }
            assertEquals("every trick is won", 8, tricks.sum())
            val march = tricks.indexOf(8)
            val expected = if (march >= 0) (0..3).map { if (it == march) 50 else -30 } else tricks.map { -5 * it }
            assertEquals("seed $seed $tricks", expected, g.points.toList())
        }
    }

    @Test
    fun fortyOneScoresEveryPlayerAloneAndDoublesHighBids() {
        var thrownIn = 0
        for (seed in 1..80) {
            val g = table("forty-one", 4, seed).dealt
            val bids = IntArray(4)
            var bidding = 0
            val tricks = g.playOut(seed) { seat, opt -> if (opt.id.startsWith("BID:")) { bids[seat] = opt.id.drop(4).toInt(); bidding++ } }
            assertEquals("everybody bids once", 4, bidding)
            if (bids.sum() < 11) { thrownIn++; assertEquals(listOf(0, 0, 0, 0), g.points.toList()); continue }
            assertEquals("seed $seed", (0..3).map { x ->
                val worth = if (bids[x] >= 7) bids[x] * 2 else bids[x]
                if (tricks[x] >= bids[x]) worth else -worth
            }, g.points.toList())
        }
        assertTrue("most deals are played", thrownIn < 40)
    }

    @Test
    fun everybodyFillsASquareWithTheSameCards() {
        for ((id, cells) in listOf("poker-squares" to 25, "cribbage-squares" to 16)) {
            val g = table(id, 3, 5).dealt
            val placed = List(3) { mutableListOf<Card>() }
            g.playOut(5) { seat, _ -> placed[seat] += g.table(seat).single() }
            assertEquals("$id calls the same cards for everybody", 1, placed.toSet().size)
            assertEquals(cells, placed[0].distinct().size)
            assertEquals("$id shows them in their grid", placed[0].toSet(), g.reveal(0).first.toSet())
            assertNotNull("$id lies in a grid", GameRegistry.handColumns(id, table(id, 3, 5).ruleset))
        }
    }

    @Test
    fun noddyEndsTheMomentSomebodyPegsThirtyOne() {
        for (seed in 1..20) {
            val hub = table("noddy", 2, seed)
            var deals = 0
            while (hub.snapshot().matchWinnerHeadline == null) {
                check(deals++ < 60) { "The Match never ends" }
                while (!hub.isDealComplete()) check(hub.stepAiTurnIfNeeded())
                if (hub.snapshot().matchWinnerHeadline == null) hub.triggerAction(0, "NEXT_DEAL")
            }
            assertEquals("seed $seed ${hub.cumulativeScores}", 1, hub.cumulativeScores.values.count { it >= 31 })
        }
    }

    @Test
    fun rajaMantriAlwaysSharesOutTheSamePoints() {
        for ((players, total) in listOf(4 to 2300, 5 to 3200, 6 to 3500)) for (seed in 1..20) {
            val g = table("raja-mantri", players, seed).dealt
            g.playOut(seed)
            assertEquals("$players players", total, g.points.sum())
            assertTrue("only the Chor or the Sipahi goes without", g.points.count { it == 0 } == 1)
        }
    }

    @Test
    fun theFourthEqualCardInARowWinsAPorrazoMatch() {
        for (seed in 1..10) {
            val g = table("porrazo", 2, seed).dealt
            val rank = (5..13).first { r -> r !in 8..10 && g.table(0).none { it.rank == r } }
            val (a, b, c, d) = listOf("S", "H", "D", "C").map { cards("$it$rank").single() }
            val first = g.turn
            // Only these four cards matter; the leftover keeps the Deal from ending early.
            g.hands[first].let { it.clear(); it += listOf(a, c) }
            g.hands[1 - first].let { it.clear(); it += listOf(b, d) }
            for (card in listOf(a, b, c, d)) {
                assertEquals("seed $seed is not decided before the fourth card", null, g.champion)
                val seat = g.turn
                g.apply(seat, g.options(seat).first { card in it.cards })
            }
            assertEquals("seed $seed", 1 - first, g.champion)
        }
    }
}
