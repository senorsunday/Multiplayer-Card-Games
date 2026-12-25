package com.cardgames.core.navigation

/** The three things a page can do to its own history in a browser. [go] answers later, through [ScreenHistory.onMoved]. */
interface BrowserHistory {
    fun push(entry: Int)
    fun replace(entry: Int)
    fun go(steps: Int)
}

/**
 * The screens behind and ahead of the one on show, kept one to one with the browser's own history
 * entries, so the browser's Back and Forward always land on the screen their entry was made for.
 *
 * Each entry carries a number that is never used again. Start each page load at a different
 * [firstEntry], so an entry left by an earlier load isn't taken for one of this load's.
 *
 * @param mayLeave asked before Back or Forward takes the player off a screen. Answering false keeps
 * that screen: it gets a new entry, because the browser has already moved.
 * @param onShow told of the screen Back or Forward landed on.
 */
class ScreenHistory<S : Any>(
    private val home: S,
    private val browser: BrowserHistory,
    firstEntry: Int = 0,
    private val mayLeave: (from: S, to: S) -> Boolean = { _, _ -> true },
    private val onShow: (from: S, to: S) -> Unit = { _, _ -> }
) {
    private class Slot<S>(val entry: Int, var screen: S) {
        /** A screen that can't be shown again, such as a closed table. Back and Forward pass over it. */
        var gone = false
    }

    private var lastEntry = firstEntry
    private val slots = mutableListOf(Slot(firstEntry, home))
    /** Where the browser is, which is ahead of [shown] while it passes over entries. */
    private var at = 0
    private var shown = slots[0]
    /** An entry the browser made itself, for a link opened in this tab, that has no screen yet. */
    private var unfilled: Slot<S>? = null

    val current: S get() = shown.screen

    /** Numbers the page's first entry; call once at start. */
    fun start() = browser.replace(slots[at].entry)

    /** Opens [screen] after the current one. */
    fun push(screen: S) {
        val waiting = unfilled?.takeIf { it === slots[at] }
        unfilled = null
        if (waiting != null) {
            waiting.screen = screen
            shown = waiting
        } else {
            add(screen)
        }
    }

    /** Puts [screen] in the current one's place. */
    fun replace(screen: S) {
        // Replacing an entry leaves the browser's Forward entries, which led on from the old screen.
        if (at < slots.lastIndex) return push(screen)
        unfilled = null
        slots[at].screen = screen
        slots[at].gone = false
        shown = slots[at]
    }

    /** Goes back to the nearest [screen] behind the current one, without asking. False if there is none. */
    fun returnTo(screen: S): Boolean {
        val target = (at - 1 downTo 0).firstOrNull { slots[it].screen == screen && !slots[it].gone } ?: return false
        unfilled = null
        val steps = target - at
        at = target
        shown = slots[at]
        browser.go(steps)
        return true
    }

    /** Back and Forward pass over these screens from now on. */
    fun forget(which: (S) -> Boolean) {
        slots.forEach { if (which(it.screen)) it.gone = true }
    }

    /** One step back from inside the app. The browser moves, and [onMoved] shows the screen. */
    fun goBack() {
        if (at > 0) return browser.go(-1)
        // The entry before this one isn't the app's, so the app's Back ends at home.
        val from = shown.screen
        if (from == home || !mayLeave(from, home)) return
        slots[0].screen = home
        slots[0].gone = false
        shown = slots[0]
        onShow(from, home)
    }

    /** The browser moved to the entry numbered [entry], or to one with no number (null). */
    fun onMoved(entry: Int?) {
        if (entry == null) {
            dropAhead()
            val made = Slot(++lastEntry, shown.screen)
            slots += made
            at = slots.lastIndex
            shown = made
            unfilled = made
            browser.replace(made.entry)
            return
        }
        val target = slots.indexOfFirst { it.entry == entry }
        if (target < 0) {
            // Left over from before a reload: the screens around it are gone, so carry on from here.
            slots.clear()
            slots += Slot(++lastEntry, shown.screen)
            at = 0
            shown = slots[0]
            unfilled = null
            browser.replace(shown.entry)
            return
        }
        if (target == at) return
        val direction = if (target < at) -1 else 1
        val from = at
        at = target
        val slot = slots[target]
        if (slot === shown) return
        if (slot === unfilled || slot.gone || slot.screen == shown.screen) {
            val next = generateSequence(target + direction) { it + direction }
                .takeWhile { it in slots.indices }
                .firstOrNull { !slots[it].gone && slots[it] !== unfilled && slots[it].screen != shown.screen }
            when {
                next != null -> return browser.go(next - target)
                // Nothing that way: Forward stays put, and Back from the first screen ends at home.
                direction > 0 -> return browser.go(from - target)
                shown.screen == home -> return
                else -> {
                    slot.screen = home
                    slot.gone = false
                }
            }
        }
        val leaving = shown.screen
        if (!mayLeave(leaving, slot.screen)) return add(leaving)
        if (unfilled !== slot) unfilled = null
        shown = slot
        onShow(leaving, slot.screen)
    }

    private fun dropAhead() {
        while (slots.lastIndex > at) slots.removeAt(slots.lastIndex)
    }

    private fun add(screen: S) {
        dropAhead()
        slots += Slot(++lastEntry, screen)
        at = slots.lastIndex
        shown = slots[at]
        browser.push(shown.entry)
    }
}
