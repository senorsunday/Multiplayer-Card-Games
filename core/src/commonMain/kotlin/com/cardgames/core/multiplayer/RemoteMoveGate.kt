package com.cardgames.core.multiplayer

import com.cardgames.core.engine.TableMatchController

/**
 * The Hub's check on a move a guest sends for its own Seat, before it is applied. A move carries the
 * table position it was made from ([sequenceOf]); one from an older position gets a resync instead,
 * except in games where everybody plays at once ([TableMatchController.acceptsLateMove]).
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

    /** The largest move position a Deal may have; anything past it is refused, not allocated. */
    const val MAX_POSITION = DEAL_STRIDE - 1

    /**
     * A move as the engine will read it: `KIND:seat:payload`. Only the canonical form parses (a plain
     * Seat number, no sign or leading zeros), so every check sees the same Seat and action the engine
     * runs, and no spelling of "next deal" can slip past them.
     */
    class ParsedMove(val kind: String, val seat: Int, val payload: String) {
        val isNextDeal: Boolean get() = kind == "ACT" && (payload == "NEXT_DEAL" || payload.startsWith("NEXT_DEAL:"))

        /** What the Hub runs: the move itself, or for the next Deal a shuffle the Hub chose ([hubSeed]). */
        fun forHub(hubSeed: Long): String = if (isNextDeal) "ACT:$seat:NEXT_DEAL:$hubSeed" else "$kind:$seat:$payload"
    }

    fun parse(encoded: String): ParsedMove? {
        val parts = encoded.split(":", limit = 3)
        if (parts.size < 3 || parts[0] !in setOf("PLAY", "ACT")) return null
        val seatToken = parts[1]
        if (!SEAT_TOKEN.matches(seatToken)) return null
        return ParsedMove(parts[0], seatToken.toInt(), parts[2])
    }

    private val SEAT_TOKEN = Regex("0|[1-9][0-9]{0,2}")

    fun check(controller: TableMatchController, seatIndex: Int, encodedAction: String, sequenceNumber: Int): Verdict {
        val move = parse(encodedAction) ?: return Verdict.IGNORE
        if (move.seat != seatIndex) return Verdict.IGNORE
        // While an AI holds the Seat it plays for it: the Player's link, still connected or not,
        // takes the Seat back only when the Hub gives it back.
        if (seatIndex in controller.botHeldSeats) return Verdict.IGNORE
        if (move.isNextDeal && !controller.isDealComplete()) return Verdict.IGNORE
        val expected = sequenceOf(controller.dealNumber, controller.currentActionCount())
        if (sequenceNumber == expected) return Verdict.APPLY
        // In a race the others keep moving while this one travels, so most moves come from a position or two ago.
        val late = !move.isNextDeal && sequenceNumber / DEAL_STRIDE == controller.dealNumber &&
            controller.acceptsLateMove(seatIndex, sequenceNumber % DEAL_STRIDE, playsCards = move.kind == "PLAY")
        return if (late) Verdict.APPLY else Verdict.RESYNC
    }
}
