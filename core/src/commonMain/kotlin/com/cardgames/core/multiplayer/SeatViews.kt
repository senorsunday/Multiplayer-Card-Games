package com.cardgames.core.multiplayer

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.PlayMode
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

    /** The Seat View the Hub sends the Guest at [seatIndex] ([SPECTATOR] for a Spectator). */
    fun forSeat(controller: TableMatchController, seatIndex: Int, localeTag: String = controller.localeTag): TableMessage.SeatView {
        check(!controller.isSeatViewMirror) { "Only the Hub's table has views to share" }
        val spectator = seatIndex !in controller.seats.indices
        val snapshot = controller.snapshot(
            defaultViewerSeat = if (spectator) 0 else seatIndex,
            localeTag = localeTag,
            isSpectator = spectator,
            forceViewerSeat = true
        )
        return TableMessage.SeatView(
            matchId = controller.matchId,
            seatIndex = if (spectator) SPECTATOR else seatIndex,
            dealNumber = controller.dealNumber,
            position = controller.currentActionHistory().size,
            view = SeatViewCodec.encode(snapshot)
        )
    }

    /**
     * Shows [message] on [current], or builds a new Guest table for it when there's none yet or it
     * belongs to another Match or set of Seats. Returns the table to show.
     */
    fun guestTable(current: TableMatchController?, message: TableMessage.SeatView, playMode: PlayMode): TableMatchController {
        val view = SeatViewCodec.decode(message.view)
        require(view.matchId == message.matchId) { "Seat View for another Match" }
        if (current != null && current.isSeatViewMirror && current.applySeatView(view, message.position)) return current
        return TableMatchController.mirrorOf(view, message.position, playMode).also { table ->
            current?.let { table.localeTag = it.localeTag }
        }
    }
}
