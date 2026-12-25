package com.cardgames.core.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenHistoryTest {
    /** A browser tab: an entry from before the app, then the app's. Moves are answered after the call, as in a browser. */
    private class Tab : BrowserHistory {
        val entries = mutableListOf<Int?>(7, 0)
        var at = 1
        lateinit var app: ScreenHistory<String>
        private val moves = ArrayDeque<Int>()

        override fun push(entry: Int) {
            while (entries.lastIndex > at) entries.removeAt(entries.lastIndex)
            entries += entry
            at++
        }

        override fun replace(entry: Int) {
            entries[at] = entry
        }

        override fun go(steps: Int) {
            moves += steps
        }

        fun settle() {
            while (moves.isNotEmpty()) {
                val to = at + moves.removeFirst()
                if (to !in entries.indices) continue
                at = to
                app.onMoved(entries[at])
            }
        }

        /** The browser's own Back (or Forward) button, or a jump from its history menu. */
        fun press(steps: Int) {
            settle()
            go(steps)
            settle()
        }

        /** A link opened in this tab: the browser adds an entry the app hasn't numbered. */
        fun openLink() {
            while (entries.lastIndex > at) entries.removeAt(entries.lastIndex)
            entries += null
            at++
            app.onMoved(null)
            entries[at] = entries[at] ?: error("The app must number the entry")
        }
    }

    private val tab = Tab()
    private var asks = false
    private var askedFor: String? = null
    private val seen = mutableListOf<String>()
    private val screens = ScreenHistory(
        home = "play",
        browser = tab,
        firstEntry = 1000,
        mayLeave = { from, _ -> (!asks || from != "table").also { if (!it) askedFor = from } },
        onShow = { _, to -> seen += to }
    ).also { tab.app = it; it.start() }

    @Test
    fun backFromATabGoesToPlay() {
        screens.push("browse")
        tab.press(-1)
        assertEquals("play", screens.current)
        assertEquals(1, tab.at)
        tab.press(1)
        assertEquals("browse", screens.current)
    }

    @Test
    fun switchingTabsAddsNoEntries() {
        screens.push("browse")
        screens.replace("settings")
        tab.press(-1)
        assertEquals("play", screens.current)
        assertEquals(1, tab.at)
    }

    @Test
    fun aNewTabDropsWhatForwardLedTo() {
        screens.push("browse")
        screens.push("lobby")
        tab.press(-1)
        screens.replace("settings")
        tab.press(1)
        assertEquals("settings", screens.current)
        tab.press(-1)
        assertEquals("browse", screens.current)
        tab.press(-1)
        assertEquals("play", screens.current)
    }

    @Test
    fun goingHomeFromDeepInLeavesNothingBehindIt() {
        screens.push("browse")
        screens.push("lobby")
        assertTrue(screens.returnTo("play"))
        assertEquals("play", screens.current)
        tab.settle()
        assertEquals(1, tab.at)
        assertTrue(seen.isEmpty())
        // The screens it left are still ahead, as in any browser.
        tab.press(2)
        assertEquals("lobby", screens.current)
        assertFalse(screens.returnTo("party"))
    }

    @Test
    fun aTableAsksFirstAndStays() {
        screens.push("lobby")
        screens.push("table")
        asks = true
        tab.press(-1)
        assertEquals("table", askedFor)
        assertEquals("table", screens.current)
        asks = false
        screens.goBack()
        tab.settle()
        assertEquals("lobby", screens.current)
        tab.press(-1)
        assertEquals("play", screens.current)
    }

    @Test
    fun aJumpPastATableAsksAndThenLandsWhereItWasGoing() {
        screens.push("lobby")
        screens.push("table")
        asks = true
        tab.press(-2)
        assertEquals("table", screens.current)
        asks = false
        screens.goBack()
        tab.settle()
        assertEquals("play", screens.current)
    }

    @Test
    fun aClosedTableIsPassedOver() {
        screens.push("lobby")
        screens.push("table")
        tab.press(-1)
        screens.forget { it == "table" }
        tab.press(1)
        assertEquals("lobby", screens.current)
        tab.press(-1)
        assertEquals("play", screens.current)
        tab.press(1)
        screens.push("table 2")
        tab.press(-1)
        assertEquals("lobby", screens.current)
    }

    @Test
    fun aTableThatReplacesAnotherLeadsBackToTheFirstLobby() {
        screens.push("lobby")
        screens.push("table")
        screens.push("next lobby")
        screens.forget { it == "table" }
        screens.replace("next table")
        tab.press(-1)
        assertEquals("lobby", screens.current)
        tab.press(1)
        assertEquals("next table", screens.current)
    }

    @Test
    fun aLinkOpenedInThisTabUsesTheEntryTheBrowserMade() {
        screens.push("browse")
        tab.openLink()
        assertEquals("browse", screens.current)
        screens.push("join")
        tab.press(-1)
        assertEquals("browse", screens.current)
        tab.press(-1)
        assertEquals("play", screens.current)
    }

    @Test
    fun aLinkThatOpensNothingIsPassedOver() {
        screens.push("browse")
        tab.openLink()
        tab.press(-1)
        assertEquals("play", screens.current)
        assertEquals(1, tab.at)
    }

    @Test
    fun anEntryFromBeforeAReloadKeepsTheScreen() {
        screens.push("browse")
        tab.press(-2)
        assertEquals("browse", screens.current)
        // Nothing of the app's is behind it now, so its own Back ends at home.
        screens.goBack()
        tab.settle()
        assertEquals("play", screens.current)
        screens.push("settings")
        tab.press(-1)
        assertEquals("play", screens.current)
    }

    @Test
    fun backAtHomeInsideTheAppStaysPut() {
        screens.goBack()
        tab.settle()
        assertEquals("play", screens.current)
        assertEquals(1, tab.at)
    }
}
