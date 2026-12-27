package com.cardgames.core.table

/**
 * Everything a Player can call out at a table. Devices send each other the [number] and nothing else, so
 * no connection can carry a message somebody typed. Never change or reuse a number.
 */
enum class QuickCallout(val number: Int, val label: String) {
    NICE_PLAY(1, "Nice Play!"),
    THINKING(2, "Thinking..."),
    NICE_HAND(3, "Nice Hand!"),
    GOOD_GAME(4, "Good Game!"),
    KOI_KOI(5, "Koi-Koi!"),
    GO(6, "Go!"),
    STOP(7, "Stop!"),
    GIN(8, "Gin!"),
    TRUCO(9, "Truco!"),
    ENVIDO(10, "Envido!"),
    SCOPA(11, "Scopa!"),
    LAST_CARD(12, "Last Card!"),
    I_DOUBT_IT(13, "I Doubt It!"),
    YANIV(14, "Yaniv!");

    /** How it reads on every screen when the Player called [name] says it. */
    fun saidBy(name: String): String = "$name: \"$label\""

    companion object {
        /** The callout with this [number], or null for one from a newer version. */
        fun of(number: Int): QuickCallout? = entries.firstOrNull { it.number == number }
    }
}

/** A callout on show at a table. A later one always has a higher [id]. */
data class ShownCallout(val id: Long, val seatIndex: Int, val callout: QuickCallout)

/**
 * The latest callouts at one table: at most one for each Seat, and [MAX_SHOWN] in all, newest last. The
 * screen takes each one away again after a few seconds.
 */
data class TableCallouts(
    private val matchId: String = "",
    private val shown: List<ShownCallout> = emptyList(),
    private val lastMs: Map<Int, Long> = emptyMap()
) {
    /** The callouts to show at the table [matchId]; none if they were made at another one. */
    fun at(matchId: String): List<ShownCallout> = if (matchId == this.matchId) shown else emptyList()

    /** Adds a callout from [seatIndex], or answers null if that Seat's last one was less than [gapMs] ago. */
    fun plus(matchId: String, seatIndex: Int, callout: QuickCallout, nowMs: Long, gapMs: Long = OWN_GAP_MS): TableCallouts? {
        val before = if (matchId == this.matchId) this else TableCallouts(matchId)
        val last = before.lastMs[seatIndex]
        // A clock set back must not silence a Seat until it catches up.
        if (last != null && nowMs - last in 0 until gapMs) return null
        val id = maxOf(nowMs, (shown.lastOrNull()?.id ?: 0L) + 1)
        return TableCallouts(
            matchId,
            (before.shown.filter { it.seatIndex != seatIndex } + ShownCallout(id, seatIndex, callout)).takeLast(MAX_SHOWN),
            before.lastMs + (seatIndex to nowMs)
        )
    }

    companion object {
        const val MAX_SHOWN = 3
        /** How long a Player waits between two callouts of their own. */
        const val OWN_GAP_MS = 2_000L
        /**
         * The same wait as the Hub enforces it for Players on other devices. It is shorter, because one
         * callout can take longer to arrive than the next.
         */
        const val HUB_GAP_MS = 1_500L
    }
}
