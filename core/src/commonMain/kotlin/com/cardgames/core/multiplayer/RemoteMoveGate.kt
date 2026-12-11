package com.cardgames.core.multiplayer

import com.cardgames.core.engine.TableMatchController

/**
 * The Hub's check on a move a guest sends for its own Seat, before it is applied. A move carries the
 * table position it was made from ([sequenceOf]); one from an older position gets a resync instead.
 * Starting the next Deal is a move too, but only once the current Deal is over, and only from the
 * position where it ended, so a stale request can't skip a later Deal.
 */
object RemoteMoveGate {
    const val DEAL_STRIDE = 1_000_000

    fun sequenceOf(deal: Int, index: Int) = deal * DEAL_STRIDE + index

    enum class Verdict {
        /** Apply it. */
        APPLY,
        /** Drop it quietly: it isn't a move this Seat may make now. */
        IGNORE,
        /** The guest is behind: send it the table again. */
        RESYNC
    }

    fun check(controller: TableMatchController, seatIndex: Int, encodedAction: String, sequenceNumber: Int): Verdict {
        val entrySeat = encodedAction.split(":").getOrNull(1)?.toIntOrNull()
        if (entrySeat != seatIndex) return Verdict.IGNORE
        val isNextDeal = encodedAction.startsWith("ACT:$seatIndex:NEXT_DEAL")
        if (isNextDeal && !controller.isDealComplete()) return Verdict.IGNORE
        val expected = sequenceOf(controller.dealNumber, controller.currentActionHistory().size)
        return if (sequenceNumber == expected) Verdict.APPLY else Verdict.RESYNC
    }
}
