package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who may go out in the canasta games, and what is charged for the cards left over. */
class CanastaClosingTest {
    @Test
    fun aBlackThreeLeftInHandCostsAHundredInBolivia() {
        val g = deal("bolivia-canasta", 4, 1)
        for (x in 0..3) g.hands[x].clear()
        @Suppress("UNCHECKED_CAST") (g.field("redThrees").get(g) as Any).let { t -> if (t is Array<*>) t.forEach { (it as MutableList<Card>).clear() } else (t as List<MutableList<Card>>).forEach { it.clear() } }
        g.holds(0, "S3 C3 H13")
        g.call("settle")
        assertEquals("two black Threes and a King", -210, g.points[0])
        assertEquals("the partner shares the score", -210, g.points[2])
        assertEquals("nothing left, nothing to pay", 0, g.points[1])
    }

    @Test
    fun handAndFootWaitsForBothPartnersToPickUpTheirFeet() {
        val g = deal("hand-and-foot", 4, 1)
        @Suppress("UNCHECKED_CAST") val feet = g.field("second").get(g) as List<MutableList<Card>>
        g.turn = 0
        g.field("drawn").setBoolean(g, true)
        g.holds(0, "S9 H9 D9 C9 S9 H9 D9 S8 H8 D8 C8 S8 H2 D2 S13 S12")
        for (rank in listOf(9, 8)) {
            val meld = g.hands[0].filter { it.rank == rank || rank == 8 && it.rank == 2 }
            g.apply(0, g.match(0, meld).first { it.id == "MELD" })
        }
        feet[0].clear()
        assertFalse("the partner's Foot is still on the table", g.call("mayGoOut", 0) as Boolean)
        feet[2].clear()
        assertTrue("both Feet are up and there is a clean and a dirty book", g.call("mayGoOut", 0) as Boolean)
    }

    @Test
    fun aDirtyCanastraIsEnoughToGoOut() {
        for ((id, players) in mapOf("buraco" to 2, "tranca-brazil" to 4, "biriba-greek" to 4)) {
            val g = deal(id, players, 1)
            g.turn = 0
            g.field("drawn").setBoolean(g, true)
            g.holds(0, "S9 H9 D9 C9 S9 H9 D2 S13 S12")
            assertFalse("$id: nothing is finished yet", g.call("mayGoOut", 0) as Boolean)
            g.apply(0, g.match(0, g.hands[0].filter { it.rank == 9 || it.rank == 2 }).first { it.id == "MELD" })
            assertFalse("$id: the reserve has not been picked up", g.call("mayGoOut", 0) as Boolean)
            (g.field("tookPot").get(g) as BooleanArray)[0] = true
            assertTrue("$id: seven Nines with a Two are a finished canastra", g.call("mayGoOut", 0) as Boolean)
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
