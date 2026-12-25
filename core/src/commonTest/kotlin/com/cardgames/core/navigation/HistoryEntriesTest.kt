package com.cardgames.core.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryEntriesTest {
    @Test
    fun backFromTheSecondGameIsOneStep() {
        val entries = HistoryEntries()
        val browse = entries.current
        entries.push()
        assertEquals(-1, entries.moveTo(browse))
        // The second game's entry is numbered two after Browse, but it's still the next one.
        entries.push()
        assertEquals(-1, entries.moveTo(browse))
        entries.push()
        assertEquals(-1, entries.moveTo(browse))
    }

    @Test
    fun leavingATableAfterTheQuestionIsOneStep() {
        val entries = HistoryEntries()
        val lobby = entries.push()
        entries.push()
        // Back at the table asks first, which puts the table on a new entry after the lobby's.
        assertEquals(-1, entries.moveTo(lobby))
        entries.push()
        assertEquals(-1, entries.moveTo(lobby))
    }

    @Test
    fun jumpsAndForwardCountEveryScreen() {
        val entries = HistoryEntries(100)
        entries.push()
        entries.push()
        val last = entries.push()
        assertEquals(-3, entries.moveTo(100))
        assertTrue(entries.hasForward)
        assertEquals(3, entries.moveTo(last))
        assertFalse(entries.hasForward)
        assertEquals(0, entries.moveTo(last))
    }

    @Test
    fun aNewEntryDropsTheOnesAhead() {
        val entries = HistoryEntries()
        val dropped = entries.push()
        entries.moveTo(0)
        entries.push()
        assertNull(entries.moveTo(dropped))
    }

    @Test
    fun backStopsAtTheBase() {
        val entries = HistoryEntries()
        assertFalse(entries.canGoBack)
        entries.push()
        assertTrue(entries.canGoBack)
        entries.startHere()
        assertFalse(entries.canGoBack)
    }

    @Test
    fun anEntryFromAnEarlierLoadStartsOver() {
        val entries = HistoryEntries(5000)
        entries.push()
        assertNull(entries.moveTo(17))
        val adopted = entries.adopt()
        assertEquals(adopted, entries.current)
        assertFalse(entries.canGoBack)
        entries.push()
        assertEquals(-1, entries.moveTo(adopted))
    }
}
