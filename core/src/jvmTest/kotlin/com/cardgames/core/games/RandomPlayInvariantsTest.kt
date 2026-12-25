package com.cardgames.core.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Plays every game with random legal moves, which reaches positions no AI Player would, and checks what has to hold
 * in all of them. [OwnRulesPlaythroughTest] covers sensible play.
 */
class RandomPlayInvariantsTest {
    @Test
    fun randomLegalMovesNeverBreakAGame() {
        val problems = GameRegistry.presetIds.toList().parallelStream().flatMap { id ->
            val sizes = tableSizes(id).toList()
            // Different table sizes from one seed to the next, always including the smallest and the largest.
            listOf(sizes.first(), sizes.last(), sizes[sizes.size / 2]).mapIndexedNotNull { seed, n ->
                runCatching { play(id, n, seed + 1) }.exceptionOrNull()?.let { "$id@$n seed ${seed + 1}: $it ${it.stackTrace.firstOrNull { f -> "core.games" in f.className && "Test" !in f.className } ?: ""}" }
            }.stream()
        }.toList()
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun play(id: String, n: Int, seed: Int) {
        val g = deal(id, n, seed)
        val rng = Random(seed)
        var moves = 0
        while (!g.over) {
            val seat = g.turn
            val menu = g.options(seat)
            assertTrue("no move for the Seat whose turn it is", menu.isNotEmpty())
            assertEquals("two options can't be told apart", menu.size, menu.distinctBy { o -> o.id to o.cards.map { it.id } }.size)
            val held = g.hands.flatten().map { it.id }
            if (id !in SAME_CARDS) assertEquals("a card is in two hands", held.size, held.toSet().size)
            // Random moves alone may never finish a race or a swapping game, so an AI Player takes over.
            check(++moves < 5000) { "the Deal never ends" }
            val opt = if (moves <= RANDOM_MOVES) menu[rng.nextInt(menu.size)] else g.choose(seat, 10, rng)
            if (opt.cards.isNotEmpty()) assertTrue("selecting the cards of ${opt.id} doesn't offer it", g.match(seat, opt.cards).any { it.id == opt.id })
            g.apply(seat, opt)
            for (viewer in 0 until n) { g.handView(viewer); g.table(viewer); g.rows(viewer); g.status(viewer) }
        }
        g.teams?.forEach { team -> assertEquals("partners score the same", 1, team.map { g.points[it] }.toSet().size) }
        if (GameRegistry.spec(id)!!.chips) for (x in 0 until n) assertTrue("Seat $x lost more Play-Chips than it had", g.points[x] >= -g.s.stacks[x])
    }

    private companion object {
        const val RANDOM_MOVES = 300
        /** Everybody lays the same called cards into a square of their own. */
        val SAME_CARDS = setOf("poker-squares", "cribbage-squares")
    }
}
