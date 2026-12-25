package com.cardgames.core.games

import com.cardgames.core.deck.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

/** Machiavelli lets a Player rebuild the whole table, which rests on [MeldRules.split]. */
class MeldSplitTest {
    private val rules = MeldRules(distinctSuits = true, wild = { false })
    private val deck = deal("machiavelli-rummy", 2, 1).s.deck
    private fun cards(vararg codes: String): List<Card> {
        val from = deck.toMutableList()
        return codes.map { code -> from.first { it.code == code }.also { from.remove(it) } }
    }

    @Test
    fun rearrangesMeldsToMakeRoomForACard() {
        // 4-5-6-7 of Hearts and three Sevens: the Seven of Hearts can move over and let another run form.
        val pool = cards("H4", "H5", "H6", "H7", "S7", "D7", "C7", "S5", "D5")
        assertNull("the Fives need the one Hearts already uses", rules.split(pool, STEPS))
        assertNotNull(rules.split(pool + cards("C5"), STEPS))
        assertNull("a lone card has nowhere to go", rules.split(pool + cards("C5", "SK"), STEPS))
    }

    @Test
    fun findsASplitWheneverTheCardsWereMadeFromMelds() {
        for (seed in 1..200) {
            val rng = Random(seed)
            val rest = deck.shuffled(rng).toMutableList()
            val pool = mutableListOf<Card>()
            // As many melds as the game ever rearranges at once.
            repeat(9) {
                val m = rules.meldsWith(rest[rng.nextInt(rest.size)], rest, emptyList()).filter { it.size <= 6 }.randomOrNull(rng) ?: return@repeat
                pool += m
                rest.removeAll(m)
            }
            val split = rules.split(pool.shuffled(rng), STEPS)
            assertNotNull("seed $seed ${pool.map { it.code }}", split)
            assertEquals("every card is used once", pool.map { it.id }.sorted(), split!!.flatten().map { it.id }.sorted())
            for (m in split) assertNotNull("${m.map { it.code }}", rules.meld(m))
        }
    }

    private companion object {
        /** The budget the game searches with. */
        const val STEPS = 300
    }
}
