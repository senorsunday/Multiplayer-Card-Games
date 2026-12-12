package com.cardgames.core.multiplayer

import com.cardgames.core.model.PlayTempo

/** One line of the Match log that every Player sees when a Seat's connection changes. */
data class ConnectionLogEntry(
    val atMs: Long,
    val seatIndex: Int,
    val from: ConnectionKind?,
    val to: ConnectionKind?,
    val note: String
)

/** What the table must do after a connection event. */
sealed class ConnectionEvent {
    /** The switch waits for the Seat's next Safe Point. */
    data class SwitchQueued(val seatIndex: Int, val to: ConnectionKind) : ConnectionEvent()

    /**
     * The switch took effect. A Live Connection is held until its new link reports in; a Local or
     * turn-code Seat plays at once. [matchResumed] is true when this switch ended a pause.
     */
    data class SwitchApplied(
        val seatIndex: Int,
        val from: ConnectionKind,
        val to: ConnectionKind,
        val needsPrivacyHandoff: Boolean,
        val matchResumed: Boolean = false,
        /** The switch left no human Player connected (the last one moved to a link that hasn't joined yet). */
        val matchPaused: Boolean = false
    ) : ConnectionEvent()

    data class SwitchRefused(val seatIndex: Int, val reason: ConnectionRefusal) : ConnectionEvent()

    data class SeatHeld(val seatIndex: Int) : ConnectionEvent()

    data class SeatResumed(val seatIndex: Int) : ConnectionEvent()

    /** The grace period ran out; the existing AI takeover now plays for the Seat. */
    data class HoldExpired(val seatIndex: Int) : ConnectionEvent()

    /** No human Player is connected, so the whole Match pauses (it never continues AI-only). */
    data object MatchPaused : ConnectionEvent()

    data object MatchResumed : ConnectionEvent()
}

/**
 * Applies the fairness rules for mixed, per-seat connections (docs/adr/0001):
 *
 * - A Connection Switch takes effect only at the Seat's next Safe Point: when it is not that
 *   Seat's turn (turn-based), or between Deals (Real-Time and Simultaneous).
 * - While switching or reconnecting, the Seat is held: the Turn Timer is paused and no AI Player
 *   moves for it until [holdGraceMs] passes, after which the existing AI takeover applies.
 * - Switching into a Local connection always goes through the privacy handoff screen.
 * - Connections that can't keep up with the game's tempo are refused.
 * - If no human Player is connected the Match pauses instead of continuing with AI Players alone.
 * - Every change is written to [log].
 */
class ConnectionSwitchCoordinator(
    initial: Map<Int, ConnectionKind>,
    private val tempo: PlayTempo,
    private val holdGraceMs: Long = DEFAULT_HOLD_GRACE_MS
) {
    private val connections = initial.toMutableMap()
    private val pending = linkedMapOf<Int, ConnectionKind>()
    private val heldSince = linkedMapOf<Int, Long>()
    private val expired = mutableSetOf<Int>()
    /** Live Seats whose link has reported in since the Seat got its current connection. */
    private val liveJoined = mutableSetOf<Int>()
    private val _log = mutableListOf<ConnectionLogEntry>()

    var isPaused: Boolean = false
        private set

    val log: List<ConnectionLogEntry> get() = _log.toList()

    fun connectionOf(seatIndex: Int): ConnectionKind? = connections[seatIndex]

    fun currentConnections(): Map<Int, ConnectionKind> = connections.toMap()

    fun pendingSwitchFor(seatIndex: Int): ConnectionKind? = pending[seatIndex]

    fun isHeld(seatIndex: Int): Boolean = seatIndex in heldSince && seatIndex !in expired

    /** True while the Turn Timer must stand still for this Seat (held and still inside its grace period). */
    fun isTimerPaused(seatIndex: Int): Boolean = isPaused || isHeld(seatIndex)

    /** True when no AI Player may act for this Seat yet. */
    fun blocksAiTakeover(seatIndex: Int): Boolean = isHeld(seatIndex)

    /**
     * A Player asks to move their Seat to [to]. [atSafePoint] is the caller's view of whether this
     * Seat is at a Safe Point right now (see [isSafePoint]).
     */
    fun requestSwitch(seatIndex: Int, to: ConnectionKind, atSafePoint: Boolean, nowMs: Long): ConnectionEvent {
        val from = connections[seatIndex] ?: return refuse(seatIndex, ConnectionRefusal.UNKNOWN_SEAT)
        if (from == to) return refuse(seatIndex, ConnectionRefusal.SAME_CONNECTION)
        if (!to.isAllowedFor(tempo)) return refuse(seatIndex, ConnectionRefusal.NOT_ALLOWED_FOR_TEMPO)
        // Count queued Split switches too, so two requests can't both take the last place.
        if (to == ConnectionKind.SPLIT_TABLE && splitSeatsCounting(pendingToo = true, except = seatIndex) >= SeatConnectionPolicy.MAX_SPLIT_TABLE_SEATS) {
            return refuse(seatIndex, ConnectionRefusal.SPLIT_TABLE_FULL)
        }
        if (to.isLocal && SeatConnectionPolicy.mixesLocalModes(connections + (seatIndex to to))) {
            return refuse(seatIndex, ConnectionRefusal.MIXED_LOCAL_MODES)
        }
        pending[seatIndex] = to
        // Pause recovery: with every human away, nothing can move the active turn on, so a Seat whose
        // link is gone may come to this screen now. The turn stays where it is, and the privacy
        // handoff still hides the hand until its Player confirms.
        val recoversPause = isPaused && to.isLocal && !isConnected(seatIndex)
        return if (atSafePoint || recoversPause) {
            applyPending(seatIndex, nowMs)!!
        } else {
            _log += ConnectionLogEntry(nowMs, seatIndex, from, to, "Switch requested; applies at this Seat's next Safe Point")
            ConnectionEvent.SwitchQueued(seatIndex, to)
        }
    }

    /** Drops [seatIndex]'s queued switch, if any, without applying it. Returns the connection it was for. */
    fun cancelPending(seatIndex: Int, nowMs: Long): ConnectionKind? {
        val to = pending.remove(seatIndex) ?: return null
        _log += ConnectionLogEntry(nowMs, seatIndex, connections.getValue(seatIndex), to, "Queued switch cancelled")
        return to
    }

    /** Call when [seatIndex] reaches a Safe Point; applies its queued switch, if any. */
    fun onSafePoint(seatIndex: Int, nowMs: Long): ConnectionEvent? = applyPending(seatIndex, nowMs)

    /** Call between Deals; every queued switch is at its Safe Point. */
    fun onDealBoundary(nowMs: Long): List<ConnectionEvent> = pending.keys.toList().mapNotNull { applyPending(it, nowMs) }

    private fun applyPending(seatIndex: Int, nowMs: Long): ConnectionEvent? {
        val to = pending.remove(seatIndex) ?: return null
        val from = connections.getValue(seatIndex)
        // Re-check Split capacity: another switch may have taken the last place since this one queued.
        if (to == ConnectionKind.SPLIT_TABLE && splitSeatsCounting(pendingToo = false, except = seatIndex) >= SeatConnectionPolicy.MAX_SPLIT_TABLE_SEATS) {
            _log += ConnectionLogEntry(nowMs, seatIndex, from, to, "Switch dropped; the Split Table is full")
            return refuse(seatIndex, ConnectionRefusal.SPLIT_TABLE_FULL)
        }
        // Re-check the screen's local mode: another switch may have changed it since this one queued.
        if (to.isLocal && SeatConnectionPolicy.mixesLocalModes(connections + (seatIndex to to))) {
            _log += ConnectionLogEntry(nowMs, seatIndex, from, to, "Switch dropped; this screen uses another local mode")
            return refuse(seatIndex, ConnectionRefusal.MIXED_LOCAL_MODES)
        }
        connections[seatIndex] = to
        // A new live connection has to report in before its Seat counts as connected.
        liveJoined -= seatIndex
        val handoff = to.isLocal
        _log += ConnectionLogEntry(nowMs, seatIndex, from, to, if (handoff) "Switched; privacy handoff before play" else "Switched")
        if (to.isLocal || to.cadence == ConnectionCadence.TURN_BY_TURN) {
            // Local Seats are on the Hub already, and a turn-code Seat has no live link to wait for.
            release(seatIndex)
        } else {
            // A new Live Connection gets a fresh hold, even if the old link's hold had already expired.
            release(seatIndex)
            hold(seatIndex, nowMs)
        }
        val resumed = isPaused && anyHumanConnected()
        if (resumed) {
            isPaused = false
            _log += ConnectionLogEntry(nowMs, seatIndex, null, null, "Match resumed")
        }
        // Pause now, not at the next tick, so no AI move slips in while every human is away.
        val paused = checkPause(nowMs).isNotEmpty()
        return ConnectionEvent.SwitchApplied(seatIndex, from, to, needsPrivacyHandoff = handoff, matchResumed = resumed, matchPaused = paused)
    }

    private fun splitSeatsCounting(pendingToo: Boolean, except: Int): Int =
        connections.count { it.key != except && it.value == ConnectionKind.SPLIT_TABLE } +
            (if (pendingToo) pending.count { it.key != except && it.value == ConnectionKind.SPLIT_TABLE && connections[it.key] != ConnectionKind.SPLIT_TABLE } else 0)

    /** A Same-room or Remote Seat's link reported in (first connect, reconnect, or after a switch). */
    fun onConnected(seatIndex: Int, nowMs: Long): List<ConnectionEvent> {
        if (seatIndex !in connections) return emptyList()
        val events = mutableListOf<ConnectionEvent>()
        liveJoined += seatIndex
        if (release(seatIndex)) {
            _log += ConnectionLogEntry(nowMs, seatIndex, null, connections[seatIndex], "Connected")
            events += ConnectionEvent.SeatResumed(seatIndex)
        }
        if (isPaused && anyHumanConnected()) {
            isPaused = false
            _log += ConnectionLogEntry(nowMs, seatIndex, null, null, "Match resumed")
            events += ConnectionEvent.MatchResumed
        }
        return events
    }

    /** A Same-room or Remote Seat's link dropped. */
    fun onDisconnected(seatIndex: Int, nowMs: Long): List<ConnectionEvent> {
        val kind = connections[seatIndex] ?: return emptyList()
        if (kind.isLocal || kind.cadence == ConnectionCadence.TURN_BY_TURN) return emptyList()
        val events = mutableListOf<ConnectionEvent>()
        if (hold(seatIndex, nowMs)) {
            _log += ConnectionLogEntry(nowMs, seatIndex, kind, null, "Disconnected; Seat held")
            events += ConnectionEvent.SeatHeld(seatIndex)
        }
        events += checkPause(nowMs)
        return events
    }

    /** Advance time: Seats held past their grace period hand over to the AI takeover. */
    fun tick(nowMs: Long): List<ConnectionEvent> {
        val events = mutableListOf<ConnectionEvent>()
        for ((seat, since) in heldSince) {
            if (seat !in expired && nowMs - since >= holdGraceMs) {
                expired += seat
                _log += ConnectionLogEntry(nowMs, seat, connections[seat], null, "Grace period over; AI holds the Seat")
                events += ConnectionEvent.HoldExpired(seat)
            }
        }
        events += checkPause(nowMs)
        return events
    }

    private fun hold(seatIndex: Int, nowMs: Long): Boolean {
        if (seatIndex in heldSince) return false
        heldSince[seatIndex] = nowMs
        expired -= seatIndex
        return true
    }

    private fun release(seatIndex: Int): Boolean {
        expired -= seatIndex
        return heldSince.remove(seatIndex) != null
    }

    /**
     * Local and turn-code Seats need no live link. A live Seat counts once its link has reported in
     * ([onConnected]) and while it isn't held, so a Seat nobody has joined yet doesn't keep the
     * Match running for an AI.
     */
    private fun isConnected(seatIndex: Int): Boolean {
        val kind = connections[seatIndex] ?: return false
        if (kind.isLocal || kind.cadence == ConnectionCadence.TURN_BY_TURN) return true
        return seatIndex in liveJoined && seatIndex !in heldSince
    }

    private fun anyHumanConnected(): Boolean = connections.keys.any { isConnected(it) }

    private fun checkPause(nowMs: Long): List<ConnectionEvent> {
        if (!isPaused && !anyHumanConnected()) {
            isPaused = true
            _log += ConnectionLogEntry(nowMs, -1, null, null, "No human Player connected; Match paused")
            return listOf(ConnectionEvent.MatchPaused)
        }
        return emptyList()
    }

    private fun refuse(seatIndex: Int, reason: ConnectionRefusal): ConnectionEvent =
        ConnectionEvent.SwitchRefused(seatIndex, reason)

    companion object {
        const val DEFAULT_HOLD_GRACE_MS = 60_000L

        /**
         * Safe Point rule: turn-based games allow a switch whenever it isn't that Seat's turn;
         * Real-Time and Simultaneous games only between Deals.
         */
        fun isSafePoint(tempo: PlayTempo, seatIndex: Int, activeSeatIndex: Int, dealComplete: Boolean): Boolean =
            dealComplete || (tempo == PlayTempo.TURN_BASED && seatIndex != activeSeatIndex)
    }
}
