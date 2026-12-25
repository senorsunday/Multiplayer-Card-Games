package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Issue #25: the table limits how many cards can be picked, and those limits never rule out a move the game accepts. */
class PickLimitsTest {
    private val registry = DefaultFamilyRegistry.create()
    private val gameField = TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }

    private fun table(id: String, seats: Int, seed: Long): TableMatchController {
        val p = requireNotNull(registry.getPreset(id)) { id }
        return TableMatchController("t", p, p.defaultRuleset, PlayMode.SOLO_AI,
            (0 until seats).map { Seat(it, "p$it", "P${it + 1}", isAi = true, aiDifficultyTier = 1 + it % 10) },
            Random(seed), explicitInitialSeed = seed)
    }

    /** Selections a Player might try: what the game lists, one rank, one suit in a row, and random handfuls. */
    private fun selections(cards: List<Card>, listed: List<Opt>, rng: Random): Set<List<Card>> = buildSet {
        listed.forEach { if (it.cards.isNotEmpty()) add(it.cards) }
        for (same in cards.groupBy { it.rank }.values) for (n in 1..same.size) add(same.take(n))
        for (suit in cards.groupBy { it.suit }.values) {
            val run = suit.sortedBy { it.rank }
            for (n in 2..minOf(6, run.size)) add(run.take(n))
        }
        if (cards.isNotEmpty()) repeat(20) { add(cards.shuffled(rng).take(1 + rng.nextInt(minOf(8, cards.size)))) }
    }

    @Test
    fun everyAcceptedSelectionCanBePicked() {
        val problems = GameRegistry.presetIds.toList().parallelStream().map { id ->
            val p = registry.getPreset(id)!!
            val rng = Random(id.hashCode())
            for (seats in setOf(p.recommendedPlayers.min().coerceAtLeast(2), p.maxPlayers)) for (seed in 1L..2L) {
                val t = table(id, seats, seed)
                repeat(150) {
                    val g = gameField.get(t) as TableGame? ?: return@repeat
                    if (t.isDealComplete()) return@repeat
                    for (seat in 0 until seats) if (g.mayAct(seat)) {
                        val listed = g.options(seat)
                        val ids = g.selectable(seat)
                        val pick = t.snapshot(defaultViewerSeat = seat, forceViewerSeat = true).cardPick
                        // Here one card names the set to ask for, so more cards of that set add nothing.
                        if (g is AskCardGame) continue
                        for (cards in selections(g.handView(seat).filter { it.id in ids }, listed, rng)) {
                            if (g.match(seat, cards).isEmpty()) continue
                            val what = "$id@$seats takes ${cards.map { it.code }} at '${g.status(seat).key}'"
                            if (!pick.allows(cards.size)) return@map "$what but only ${pick.sizes} can be picked"
                            if (pick.oneRank && cards.distinctBy { it.rank }.size > 1) return@map "$what but only one rank can be picked"
                        }
                    }
                    t.stepAiTurnIfNeeded()
                }
            }
            ""
        }.toList().filter { it.isNotEmpty() }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun trickGamesTakeOneCard() {
        for (id in listOf("whist", "spades", "euchre")) {
            val t = table(id, 4, 3)
            while (t.snapshot().phase != com.cardgames.core.engine.TablePhase.PLAYING) t.stepAiTurnIfNeeded()
            val turn = t.snapshot().activeSeatIndex
            assertEquals(id, setOf(1), t.snapshot(defaultViewerSeat = turn, forceViewerSeat = true).cardPick.sizes)
        }
    }
}
