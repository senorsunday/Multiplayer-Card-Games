package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Last cards, attacks and card values in shedding games. */
class SheddingPowersTest {
    @Test
    fun jhyapCountsCourtCardsElevenTwelveAndThirteen() {
        fun total(id: String): Int { val g = deal(id, 3, 1); g.holds(0, "S11 H12 D13 C10 S14"); return g.call("total", 0) as Int }
        assertEquals("11, 12, 13, 10 and 1", 47, total("dhumbal-jhyap"))
        assertEquals("in Yaniv court cards count ten", 41, total("yaniv"))
    }

    /** Puts [top] on the pile and [hand] in the hand of the Seat to play, with [pending] cards to pick up. */
    private fun table(id: String, top: String, hand: String, pending: Int = 0): TableGame {
        val g = deal(id, 3, 1)
        g.holds(g.turn, hand)
        val c = cards(top).single()
        @Suppress("UNCHECKED_CAST") (g.field("pile").get(g) as MutableList<Card>).add(c)
        g.field("suit").set(g, c.suit)
        g.field("pending").setInt(g, pending)
        return g
    }

    @Test
    fun aCardThatPlaysAgainIsNeverTheLastOne() {
        for ((id, last) in mapOf("agonia-greek" to "H8", "one-card-korean" to "H13")) {
            val g = table(id, "H5", last)
            val seat = g.turn
            g.apply(seat, g.options(seat).first { it.id == "PLAY" })
            assertFalse("$id goes on", g.over)
            assertEquals("$id: the same Player has to go on", seat, g.turn)
            g.apply(seat, g.options(seat).first { it.id == "DRAW" })
            assertEquals("$id: they draw a card", 1, g.hands[seat].size)
            val plain = table(id, "H5", "H6")
            plain.apply(plain.turn, plain.options(plain.turn).first { it.id == "PLAY" })
            assertTrue("$id: any other card ends the Deal", plain.over)
        }
    }

    @Test
    fun aOneCardAttackIsAnsweredByOneAtLeastAsStrong() {
        fun answers(top: String, pending: Int) = table("one-card-korean", top, "S2 H14 S14 S3 S6 H2 X", pending).let { g -> g.options(g.turn).filter { it.id == "PLAY" }.map { it.cards.single().let { c -> if (c.suit == "JOKER") "X" else c.suit.take(1) + c.rank } }.toSet() }
        assertEquals("a Two takes any Two, a Spade attack, its Three or a Joker", setOf("S2", "H2", "S14", "S3", "X"), answers("S2", 2))
        assertEquals("the Ace of Spades is five: no Two and no other Ace is enough", setOf("S14", "S3", "X"), answers("S14", 5))
    }

    @Test
    fun theThreeOfDiamondsOpensZhengShangyou() {
        for (seed in 1..10) for (players in 3..4) {
            val g = deal("zheng-shangyou", players, seed)
            assertTrue("seed $seed", g.hands[g.turn].any { it.suit == "DIAMONDS" && it.rank == 3 })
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
