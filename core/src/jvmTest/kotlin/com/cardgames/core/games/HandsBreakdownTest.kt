package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.ScoringHandInspector
import com.cardgames.core.families.DefaultFamilyRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Hands button explains a hand by the rules of the game on the table, not by those of a rummy like it. */
class HandsBreakdownTest {
    private val registry = DefaultFamilyRegistry.create()
    private val pack = DeckSystems.get(DeckSystemIds.FRENCH_54_JOKERS).buildSinglePack(0, 5000)

    /** Cards from short names such as `S14 H5`; X is a Joker. */
    private fun cards(names: String): List<Card> {
        val suits = mapOf('S' to "SPADES", 'H' to "HEARTS", 'D' to "DIAMONDS", 'C' to "CLUBS", 'X' to "JOKER")
        return names.split(" ").map { name -> pack.first { it.suit == suits.getValue(name[0]) && (name == "X" || it.rank == name.drop(1).toInt()) } }
    }

    private fun explain(id: String, hand: List<Card>) =
        requireNotNull(registry.getPreset(id)).let { ScoringHandInspector.inspect("", hand, emptyList(), it, it.defaultRuleset) }.entries

    private fun check(id: String, hand: String, melds: Int, left: Int) {
        val entries = explain(id, cards(hand))
        assertEquals("$id: melds in $hand: ${entries.map { it.title }}", melds, entries.size - 1)
        assertEquals("$id: what is left of $hand", "$left pts", entries.last().pointsLabel)
    }

    @Test
    fun cardsLeftOverCostWhatTheGameCharges() {
        check("canasta", "S13 H13 D13 S9 S14 X", melds = 1, left = 80)
        check("buraco", "S5 S6 S7 H14 D8", melds = 1, left = 25)
        check("scala-40", "H14 D10 X", melds = 0, left = 46)
        check("kalooki", "H14 S13 X", melds = 0, left = 61)
        check("contract-rummy", "H14 S5 S13", melds = 0, left = 30)
        check("remigio-spanish", "H14 S5", melds = 0, left = 16)
        check("gin-rummy", "H14 S5", melds = 0, left = 6)
    }

    @Test
    fun onlyMeldsOfTheGameAreShown() {
        check("canasta", "H5 H6 H7", melds = 0, left = 15)
        check("samba-canasta", "H5 H6 H7", melds = 1, left = 0)
        check("gin-rummy", "S12 S13 S14", melds = 0, left = 21)
        check("queen-city-rum", "S12 S13 S14", melds = 1, left = 0)
        check("arlington-rummy", "S13 H13 D2", melds = 1, left = 0)
        check("contract-rummy", "H5 H6 H7", melds = 0, left = 15)
        check("hoola-korean", "S7 H4", melds = 1, left = 4)
        assertTrue("Kowah collects threes of a kind", explain("kowah", cards("H5 H6 H7")).none { it.highlighted })
    }

    @Test
    fun aMarriageInTheEightyCardPackCountsInOnes() {
        assertEquals("2/4 pts", explain("double-deck-pinochle", cards("S12 S13")).first().pointsLabel)
        assertEquals("20/40 pts", explain("pinochle", cards("S12 S13")).first().pointsLabel)
    }

    @Test
    fun capturedFlowersAreCountedAsTheGameCountsThem() {
        for (id in listOf("go-stop-hwatu", "hanafuda-koi-koi")) for (seed in 1..60) {
            val g = deal(id, 2, seed)
            g.playOut(seed)
            val score = g.javaClass.getDeclaredMethod("score", Int::class.java).apply { isAccessible = true }
            for (x in 0..1) {
                val shown = explain(id, g.reveal(x).first).mapNotNull { it.pointsLabel?.filter(Char::isDigit)?.toIntOrNull() }.sum()
                assertEquals("$id, seed $seed, Seat $x", score.invoke(g, x), shown)
            }
        }
    }
}
