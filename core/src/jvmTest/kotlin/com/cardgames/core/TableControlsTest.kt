package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.table.TableControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #25: the table only offers controls that mean something in the game being played. */
class TableControlsTest {
    private val registry = DefaultFamilyRegistry.create()
    private fun controls(id: String) = TableControls.forGame(requireNotNull(registry.getPreset(id)) { id })
    private fun card(id: Int, rank: Int, suit: String) = Card(id, "french-52", 0, suit, rank, "$rank$suit", "$rank $suit")

    private val sevenClubs = card(1, 7, "CLUBS")
    private val sevenHearts = card(2, 7, "HEARTS")
    private val nineSpades = card(3, 9, "SPADES")
    private val hand = listOf(sevenClubs, nineSpades, sevenHearts)

    @Test
    fun goFishHasNoScoringHandsAndPlaysByRank() {
        assertFalse(controls("go-fish").showsScoringHands)
        assertTrue(controls("go-fish").playsByRank)
    }

    @Test
    fun otherGamesKeepTheirControls() {
        for (id in listOf("texas-holdem", "gin-rummy", "cheat")) assertEquals(id, TableControls(), controls(id))
    }

    @Test
    fun goFishSelectsOneWholeRankAtATime() {
        val c = controls("go-fish")
        val sevens = c.toggleSelection(emptySet(), sevenClubs, hand)
        assertEquals(setOf(1, 2), sevens)
        assertEquals("another rank replaces the first", setOf(3), c.toggleSelection(sevens, nineSpades, hand))
        assertEquals("tapping again clears it", emptySet<Int>(), c.toggleSelection(sevens, sevenHearts, hand))
    }

    @Test
    fun otherGamesStillSelectCardByCard() {
        val c = controls("gin-rummy")
        val two = c.toggleSelection(setOf(1), nineSpades, hand)
        assertEquals(setOf(1, 3), two)
        assertEquals(setOf(3), c.toggleSelection(two, sevenClubs, hand))
    }
}
