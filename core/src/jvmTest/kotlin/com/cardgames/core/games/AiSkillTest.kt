package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.CribbageSubEngine
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** An AI Player's skill level has to show at the table: it wins more often, and nobody ever waits for its move. */
class AiSkillTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(id: String, levels: List<Int>, seed: Long): TableMatchController {
        val p = requireNotNull(registry.getPreset(id)) { "no preset $id" }
        return TableMatchController("t", p, p.defaultRuleset, PlayMode.SOLO_AI,
            levels.mapIndexed { i, level -> Seat(i, "p$i", "P${i + 1}", isAi = true, aiDifficultyTier = level, playChips = 1000L) },
            explicitInitialSeed = seed)
    }

    private fun playOut(t: TableMatchController, what: String) {
        var steps = 0
        while (!t.isDealComplete()) {
            assertTrue("$what stuck after $steps moves: ${t.currentActionHistory().takeLast(5)}", t.stepAiTurnIfNeeded())
            assertTrue("$what never ends", ++steps < 8000)
        }
    }

    /** The share of rivals at [low] that one AI at [high] beats in a Deal; 0.5 is no better than they are. */
    private fun edge(id: String, seats: Int, high: Int, low: Int, deals: Int): Double =
        (1L..deals).toList().parallelStream().mapToDouble { seed ->
            val me = (seed % seats).toInt()
            val t = table(id, List(seats) { if (it == me) high else low }, seed * 104_729)
            playOut(t, "$id seed $seed")
            val rows = t.snapshot().lastDealSummary!!.rows
            val mine = rows.first { it.seatIndex == me }.dealDelta
            val sign = if (t.isLowerScoreBetter) -1 else 1
            rows.filter { it.seatIndex != me }.map { (mine.compareTo(it.dealDelta) * sign + 1) / 2.0 }.average()
        }.average().orElseThrow()

    @Test
    fun aHigherLevelWinsMoreOften() {
        // One of each kind of game, and several where every play has the same id: there the level once made no difference.
        for ((id, seats) in listOf("hearts" to 4, "gin-rummy" to 2, "crazy-eights" to 3, "president" to 4, "big-two" to 4,
            "yaniv" to 3, "cribbage" to 2, "cheat" to 4, "scopa" to 2, "go-fish" to 3, "briscola" to 2)) {
            val hardOverEasy = edge(id, seats, 10, 1, 240)
            assertTrue("$id: level 10 beats level 1 in only $hardOverEasy", hardOverEasy > 0.55)
        }
    }

    @Test
    fun levelsInBetweenAreInBetween() {
        for ((id, seats) in listOf("hearts" to 4, "crazy-eights" to 4, "gin-rummy" to 2)) {
            val easy = edge(id, seats, 5, 1, 200)
            val hard = edge(id, seats, 10, 5, 200)
            assertTrue("$id: level 5 beats level 1 in only $easy", easy > 0.5)
            assertTrue("$id: level 10 beats level 5 in only $hard", hard > 0.5)
        }
    }

    @Test
    fun slipsGrowRarerWithTheLevelAndStopAtTheTop() {
        val rates = AiSkill.LEVELS.map { level -> Random(level).let { r -> (1..20_000).count { AiSkill.slips(level, r) } } }
        assertEquals(rates.sortedDescending().distinct(), rates)
        assertEquals(0, rates.last())
        assertTrue("the easiest AI still thinks now and then", rates.first() in 12_000..18_000)
    }

    /** Moves an attentive AI hardly ever makes used to leave these tables waiting for ever. */
    @Test
    fun beginnersNeverGetATableStuck() {
        for (id in listOf("mau-mau", "macau-polish", "switch-last-card", "one-card-korean", "cabo-cambio", "authors-literature")) {
            val p = registry.getPreset(id)!!
            (1L..90L).toList().parallelStream().forEach { seed ->
                val seats = p.minPlayers + (seed % (minOf(p.maxPlayers, 8) - p.minPlayers + 1)).toInt()
                playOut(table(id, List(seats) { 1 }, seed * 7919), "$id@$seats seed $seed")
            }
        }
    }

    @Test
    fun cribbageAiKeepsTheBestFourCards() {
        val t = CribbageSubEngine.createDeal(registry.getPreset("cribbage")!!.defaultRuleset, 2, deck("5C 5D 5H JS 2D 9C 3C 4C 6D 7D 8H QH KS 2S 4H"), dealerSeat = 0)
        var state = t.copy(activeSeatIndex = 0)
        val away = List(2) {
            CribbageSubEngine.chooseAiCard(state, 0)!!.also { state = CribbageSubEngine.playOrDiscardCard(state, 0, it) }
        }
        assertEquals(setOf("2D", "9C"), away.map { short(it) }.toSet())
    }

    private fun short(c: Card) = mapOf(14 to "A", 13 to "K", 12 to "Q", 11 to "J", 10 to "T").getOrDefault(c.rank, "${c.rank}") + c.suit.first()

    /** The named cards on top of a full pack, in this order. */
    private fun deck(top: String): List<Card> {
        val pack = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val first = top.split(' ').map { name -> pack.first { short(it) == name } }
        return first + (pack - first.toSet())
    }
}
