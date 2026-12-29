package com.cardgames.core.multiplayer

import com.cardgames.core.catalog.CodedText
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.model.PlayMode
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.SeatViewCodec
import com.cardgames.core.protocol.TableMessage

/**
 * How a Hub shares a table with its Guests: each Guest gets a Seat View of its own Seat (a
 * Spectator gets one of no Seat), never the deal seed or move history, and builds its table with
 * [guestTable] / [TableMatchController.applySeatView].
 */
object SeatViews {
    /** Seat index of a Spectator's view. */
    const val SPECTATOR = -1

    /** Log lines a turn code's Seat View keeps, so the code still fits a QR code. */
    const val TURN_CODE_LOG_LINES = 4

    /** Times [forSeat] builds a view again when moves keep landing while it builds one. */
    private const val CAPTURE_ATTEMPTS = 8

    /**
     * The Seat View the Hub sends the Guest at [seatIndex] ([SPECTATOR] for a Spectator). With
     * [ownerKey], that Seat shows the Guest's key (and no other Seat does), so the Guest finds its
     * Seat by its own key, as on a Hub that keeps Guests' keys in its Seats. Without [shareKeys]
     * no Seat shows a key (for turn codes, where every byte counts). Its texts are codes that the
     * Guest's device writes out in the Guest's language.
     */
    fun forSeat(
        controller: TableMatchController,
        seatIndex: Int,
        ownerKey: String? = null,
        logLines: Int = 60,
        shareKeys: Boolean = true
    ): TableMessage.SeatView {
        check(!controller.isSeatViewMirror) { "Only the Hub's table has views to share" }
        val spectator = seatIndex !in controller.seats.indices
        fun capture() = controller.snapshot(
            defaultViewerSeat = if (spectator) 0 else seatIndex,
            localeTag = CodedText.LOCALE,
            isSpectator = spectator,
            forceViewerSeat = true
        ).let { snap ->
            // A snapshot leaves its viewing Seat out of the cards Seats have shown; a Spectator
            // views from Seat 0, so add what Seat 0 has shown from another Seat's angle.
            if (!spectator || controller.seats.size < 2) snap else {
                val seatZero = controller.snapshot(defaultViewerSeat = 1, localeTag = CodedText.LOCALE, isSpectator = true, forceViewerSeat = true)
                    .visibleSeatCards.filter { it.seatIndex == 0 }
                snap.copy(visibleSeatCards = (seatZero + snap.visibleSeatCards.filter { it.seatIndex != 0 }).sortedBy { it.seatIndex })
            }
        }.let { snap -> snap.copy(recentLog = snap.recentLog.takeLast(logLines)) }.let { snap ->
            if (ownerKey == null || spectator) snap else snap.copy(seats = snap.seats.map { s ->
                when {
                    s.seatIndex == seatIndex -> s.copy(peerId = ownerKey)
                    s.peerId == ownerKey -> s.copy(peerId = "seat-${s.seatIndex}")
                    else -> s
                }
            })
        }.let { snap ->
            // A turn code leaves Players' keys out to stay small: the Guest knows its Seat by number.
            if (shareKeys) snap else snap.copy(seats = snap.seats.map { s ->
                if (s.peerId.length == 64) s.copy(peerId = "seat-${s.seatIndex}") else s
            })
        }
        // Another thread can apply a move while this one builds the view. Label the view with the
        // Deal and position it was built at, and build it again if a move landed meanwhile, so a
        // Guest never gets an older table under a newer position.
        var deal = controller.dealNumber
        var position = controller.currentActionCount()
        var snapshot = capture()
        for (attempt in 0 until CAPTURE_ATTEMPTS) {
            val dealAfter = controller.dealNumber
            val positionAfter = controller.currentActionCount()
            if (dealAfter == deal && positionAfter == position) break
            deal = dealAfter
            position = positionAfter
            snapshot = capture()
        }
        return TableMessage.SeatView(
            matchId = controller.matchId,
            seatIndex = if (spectator) SPECTATOR else seatIndex,
            dealNumber = deal,
            position = position,
            view = SeatViewCodec.encode(snapshot)
        )
    }

    /**
     * Shows [message] on [current], or builds a new Guest table for it when there's none yet or it
     * belongs to another Match or set of Seats. Returns the table to show.
     */
    fun guestTable(current: TableMatchController?, message: TableMessage.SeatView, playMode: PlayMode): TableMatchController {
        require(message.position in 0..RemoteMoveGate.MAX_POSITION) { "Seat View position out of range" }
        val view = SeatViewCodec.decodeCoded(message.view)
        require(view.matchId == message.matchId) { "Seat View for another Match" }
        // An older view of the same Match (published late, from another thread) mustn't roll the
        // table back or drop moves waiting for an answer. The same position again is a refresh.
        if (current != null && isOlder(current, view, message.position)) return current
        if (current != null && current.isSeatViewMirror && current.applySeatView(view, message.position)) return current
        return TableMatchController.mirrorOf(view, message.position, playMode).also { table ->
            current?.let { table.localeTag = it.localeTag }
        }
    }

    /**
     * Whether [view], [position] moves into its Deal, is from before what a Guest's [table] shows. A
     * rematch at the same table counts its Deals from 1 again, so the Match comes before the Deal.
     */
    fun isOlder(table: TableMatchController, view: TableUiSnapshot, position: Int): Boolean {
        val shownAt = table.seatViewPosition ?: return false
        if (table.matchId != view.matchId) return false
        if (view.matchRound != table.matchRound) return view.matchRound < table.matchRound
        if (view.dealNumber != table.dealNumber) return view.dealNumber < table.dealNumber
        return position < shownAt
    }

    /** The moves made on a Guest's [table] that the Hub hasn't answered yet. */
    fun pendingMoves(table: TableMatchController): List<String> = table.pendingMirrorMoves()

    /** What the Hub made of a Guest's turn-code reply. */
    class ReplyResult(
        val controller: TableMatchController,
        val error: String?,
        /** True when the reply opened a follow-up choice for the same Seat and needs another turn-code exchange. */
        val awaitingChoice: Boolean = false,
        /** True when the reply succeeded and passed the turn or ended the deal. */
        val turnCompleted: Boolean = error == null && !awaitingChoice
    )

    /**
     * Plays a Guest's turn-code [reply] for [seatIndex] on the Hub's [controller], all or nothing.
     * The reply must answer this exact Deal and position and hold only that Seat's moves.
     */
    fun applyReply(controller: TableMatchController, reply: MessageTurnCodec.TurnPacket, seatIndex: Int): ReplyResult {
        fun fail(why: String) = ReplyResult(controller, why, awaitingChoice = false, turnCompleted = false)
        if (reply.view != null) return fail("That's a turn code for a Guest, not a reply.")
        if (reply.matchId != controller.matchId) return fail("That turn code is for a different Match.")
        if (reply.dealNumber != controller.dealNumber) return fail("That turn code is for a different Deal.")
        if (reply.position != controller.currentActionCount()) {
            return fail("That reply doesn't continue this table's moves. Send the latest turn again.")
        }
        if (reply.seatIndex != seatIndex) return fail("That reply is for another Seat.")
        if (controller.isStaleTurnReply(seatIndex, reply.turnSequence)) {
            return fail("That reply is from an older turn view. Send the latest turn again.")
        }
        // Parsed the way the engine reads them: a reply never starts a Deal (the Hub shuffles).
        val parsed = reply.actions.map { RemoteMoveGate.parse(it) }
        if (parsed.any { it == null || it.seat != seatIndex }) return fail("That reply contains moves for other Seats.")
        if (parsed.any { it!!.isNextDeal }) return fail("A reply can't start the next Deal.")
        val positionBefore = controller.currentActionCount()
        val result = TableMatchController.applyAllOrNothing(controller, reply.actions)
        if (!result.applied) return ReplyResult(result.controller, "A move in that reply isn't legal here.", awaitingChoice = false, turnCompleted = false)
        result.controller.recordAcceptedTurnReply(seatIndex, positionBefore, reply.turnSequence)
        val awaitingChoice = result.controller.pendingChoiceSeatIndex() == seatIndex
        val turnCompleted = !awaitingChoice &&
            (result.controller.isDealComplete() || result.controller.snapshot().activeSeatIndex != seatIndex)
        return ReplyResult(result.controller, error = null, awaitingChoice = awaitingChoice, turnCompleted = turnCompleted)
    }
}
