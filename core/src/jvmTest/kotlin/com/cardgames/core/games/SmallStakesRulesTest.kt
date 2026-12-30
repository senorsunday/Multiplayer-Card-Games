package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import org.junit.Assert.assertEquals
import org.junit.Test

/** Card values, passing and stakes that the rules of these games spell out. */
class SmallStakesRulesTest {
    @Test
    fun aBlackKingIsTheDearestCardInCambio() {
        val g = deal("cabo-cambio", 3, 1)
        fun worth(name: String) = g.call("worth", cards(name).single()) as Int
        assertEquals("black Kings", listOf(13, 13), listOf(worth("S13"), worth("C13")))
        assertEquals("red Kings", listOf(-1, -1), listOf(worth("H13"), worth("D13")))
        assertEquals("Jack, Queen, Ace and Joker", listOf(10, 10, 1, -2), listOf(worth("S11"), worth("S12"), worth("S14"), worth("X")))
    }

    @Test
    fun csacsiPassesToTheRightAndPigToTheLeft() {
        for ((id, step) in mapOf("csapd-le-csacsi" to 3, "pig-race" to 1)) {
            val g = deal(id, 4, 3)
            val gone = (0..3).associateWith { g.hands[it][0] }
            for (x in 0..3) g.apply(x, g.options(x).first { it.id.startsWith("PASS") })
            for ((x, c) in gone) assertEquals("$id: the card of Seat $x", (x + step) % 4, (0..3).first { c in g.hands[it] })
        }
    }

    @Test
    fun aShorterHandPaysOneMoreIntoPlayOrPay() {
        val g = deal("play-or-pay", 5, 1)
        assertEquals("three Players were dealt ten cards instead of eleven", g.hands.map { if (it.size == 10) -2 else -1 }, g.points.toList())
        assertEquals("the pot holds what they paid", 8, g.field("pot").getInt(g))
        assertEquals("four hands of thirteen", listOf(-1, -1, -1, -1), deal("play-or-pay", 4, 1).points.toList())
        assertEquals("Snip Snap Snorem asks everybody for one", List(5) { -1 }, deal("snip-snap-snorem", 5, 1).points.toList())
    }

    @Test
    fun clearingTheTableIsWorthAPointInCasino() {
        assertEquals("1", deal("casino", 2, 1).rules.houseRules["scopaSweepBonus"])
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
