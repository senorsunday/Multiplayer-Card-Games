package com.cardgames.core.navigation

/**
 * The browser history entries the web app has made, in the order the browser holds them, so a move
 * through the history can be counted in screens.
 *
 * Each entry carries a number that is never used again. After Back, a new entry replaces the ones
 * ahead of it, so numbers next to each other in the history can be far apart: count places, never
 * the difference between two numbers. Start each page load at a different [firstNumber], so an entry
 * left by an earlier load isn't taken for one of this load's.
 */
class HistoryEntries(firstNumber: Int = 0) {
    private val numbers = mutableListOf(firstNumber)
    private var position = 0
    private var lastNumber = firstNumber

    /** The entry the app's own Back may not go past, because the one before it isn't this app's. */
    private var base = 0

    /** The number of the entry the browser is on. */
    val current: Int get() = numbers[position]

    /** True when the browser's Forward button has somewhere to go. */
    val hasForward: Boolean get() = position < numbers.lastIndex

    /** True when going back in the browser's history stays inside the app. */
    val canGoBack: Boolean get() = position > base

    /** Adds an entry after the current one, dropping any ahead of it, and returns its number. */
    fun push(): Int {
        while (hasForward) numbers.removeAt(numbers.lastIndex)
        numbers += ++lastNumber
        position++
        return lastNumber
    }

    /** Makes the current entry the first one the app's own Back stops at. */
    fun startHere() {
        base = position
    }

    /**
     * The browser moved to the entry numbered [number]. Returns how many screens that is: negative
     * for Back, positive for Forward. Null when the entry isn't from this page load.
     */
    fun moveTo(number: Int): Int? {
        val target = numbers.indexOf(number)
        if (target < 0) return null
        val steps = target - position
        position = target
        return steps
    }

    /** Starts over at an entry from an earlier page load, and returns the number to give it. */
    fun adopt(): Int {
        numbers.clear()
        numbers += ++lastNumber
        position = 0
        base = 0
        return lastNumber
    }
}
