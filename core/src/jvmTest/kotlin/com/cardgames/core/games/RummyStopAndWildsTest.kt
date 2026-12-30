package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Calling a stop in Hoola, where Kalooki lets wild cards go, and the Joker in Arlington. */
class RummyStopAndWildsTest {
    @Test
    fun aHoolaStopThatSomebodyTiesFails() {
        fun stop(rival: String): List<Int> {
            val g = deal("hoola-korean", 3, 1)
            val x = g.turn
            g.holds(x, "S2 H3")
            g.holds((x + 1) % 3, rival)
            g.holds((x + 2) % 3, "S13 H12 D9")
            g.field("turnsTaken").setInt(g, 3)
            g.apply(x, g.options(x).first { it.id == "STOP" })
            return listOf(g.points[x], g.points[(x + 1) % 3], g.points[(x + 2) % 3])
        }
        assertEquals("a tie: the caller pays the rival for the whole table", listOf(-34, 34, 0), stop("S14 H4"))
        assertTrue("the lowest hand alone wins", stop("S14 H5").let { (caller, rival, last) -> caller > 0 && rival < 0 && last < 0 })
    }

    @Test
    fun kalookiKeepsWildCardsApartAndInTheMinority() {
        val g = deal("kalooki", 3, 1)
        g.turn = 0
        g.field("drawn").setBoolean(g, true)
        (g.field("open").get(g) as BooleanArray)[0] = true
        fun may(names: String): Boolean { g.holds(0, "$names S13 D9"); return g.match(0, g.hands[0].dropLast(2)).any { it.id == "MELD" } }
        assertTrue("5 6 7 Joker", may("H5 H6 H7 X"))
        assertTrue("5 Joker 7 8 Joker", may("H5 X H7 H8 X"))
        assertTrue("9 9 Joker", may("H9 S9 X"))
        assertEquals("5 Joker Joker 8 9 has two Jokers side by side", false, may("H5 X X H8 H9"))
        assertEquals("two Jokers and two real cards", false, may("H5 X H7 X"))
        assertEquals("two Nines and two Jokers", false, may("H9 S9 X X"))
    }

    @Test
    fun kalookiNeverLaysAContractItsOwnRulesForbid() {
        for (seed in 1..40) {
            val g = deal("kalooki", 3, seed)
            g.playOut(seed, { o, r -> o.firstOrNull { it.id == "DOWN" || it.id == "MELD" } ?: o.random(r) })
            for (row in g.rows(0)) if (row.cards.isNotEmpty()) {
                val wild = row.cards.map { it.suit == "JOKER" }
                assertTrue("seed $seed ${row.cards.map { it.code }}", wild.count { it } * 2 < wild.size)
                val run = row.cards.filter { it.suit != "JOKER" }.map { it.rank }.distinct().size > 1
                if (run) assertTrue("seed $seed ${row.cards.map { it.code }}", wild.zipWithNext().none { (a, b) -> a && b })
            }
        }
    }

    @Test
    fun arlingtonHasTwoPacksAndASingleJoker() {
        for (players in 2..4) {
            val g = deal("arlington-rummy", players, players)
            @Suppress("UNCHECKED_CAST") val all = g.hands.flatten() + g.field("stock").get(g) as List<Card>
            assertEquals("$players Players", 105, all.size)
            assertEquals(1, all.count { it.suit == "JOKER" })
        }
    }

    // ---- Setting up a table ----

    private val packs = (0..2).map { DeckSystems.get(DeckSystemIds.FRENCH_54_JOKERS).buildSinglePack(it, 5000 + it * 100) }

    /** Cards from short names such as `S14 H5`; the same name again is the card from the next pack. X is a Joker. */
    private fun cards(names: String): MutableList<Card> {
        val suits = mapOf('S' to "SPADES", 'H' to "HEARTS", 'D' to "DIAMONDS", 'C' to "CLUBS", 'X' to "JOKER")
        val out = mutableListOf<Card>()
        for (name in names.split(" ").filter { it.isNotEmpty() })
            out += packs.flatten().first { it !in out && it.suit == suits.getValue(name[0]) && (name == "X" || it.rank == name.drop(1).toInt()) }
        return out
    }
    private fun TableGame.holds(seat: Int, names: String) { hands[seat].clear(); hands[seat] += cards(names) }

    private fun members(of: Any) = generateSequence<Class<*>>(of.javaClass) { it.superclass }
    private fun Any.field(name: String) = members(this).firstNotNullOf { k -> k.declaredFields.firstOrNull { it.name == name } }.apply { isAccessible = true }
    private fun Any.call(name: String, vararg args: Any?): Any? =
        members(this).firstNotNullOf { k -> k.declaredMethods.firstOrNull { it.name == name && it.parameterCount == args.size } }.apply { isAccessible = true }.invoke(this, *args)
}
