package com.cardgames.core.multiplayer

/**
 * The Hub's move router for mixed tables (docs/adr/0001). Each non-Local Seat reaches the Hub
 * over its own link; the Hub accepts a move only from the link bound to that Seat, stamps it with
 * the next table sequence number, and forwards it to every other linked Seat. Peers drop any
 * sequence number they've already applied, so a move that also arrives over a mesh is applied once.
 */
class HubRelay {
    data class RelayedMove(val sequence: Int, val seatIndex: Int, val encodedAction: String)

    sealed class Outcome {
        data class Accepted(val move: RelayedMove, val forwardTo: Set<String>) : Outcome()
        data class Rejected(val reason: String) : Outcome()
    }

    private val seatByLink = linkedMapOf<String, Int>()
    private var nextSequence = 1

    val lastSequence: Int get() = nextSequence - 1

    fun bind(linkId: String, seatIndex: Int) {
        seatByLink.entries.removeAll { it.value == seatIndex }
        seatByLink[linkId] = seatIndex
    }

    fun unbind(linkId: String) {
        seatByLink.remove(linkId)
    }

    fun seatFor(linkId: String): Int? = seatByLink[linkId]

    fun linkFor(seatIndex: Int): String? = seatByLink.entries.firstOrNull { it.value == seatIndex }?.key

    fun linkedSeats(): Map<String, Int> = seatByLink.toMap()

    /** A move from a remote link. Only the Seat bound to [fromLinkId] may move. */
    fun acceptFromLink(fromLinkId: String, seatIndex: Int, encodedAction: String): Outcome {
        val bound = seatByLink[fromLinkId] ?: return Outcome.Rejected("Unknown link")
        if (bound != seatIndex) return Outcome.Rejected("Link $fromLinkId may only move for Seat $bound")
        return stamp(seatIndex, encodedAction, exclude = fromLinkId)
    }

    /** A move made on the Hub itself (a Local Seat or an AI Player the Hub runs). */
    fun acceptLocal(seatIndex: Int, encodedAction: String): Outcome = stamp(seatIndex, encodedAction, exclude = null)

    private fun stamp(seatIndex: Int, encodedAction: String, exclude: String?): Outcome {
        val move = RelayedMove(nextSequence++, seatIndex, encodedAction)
        return Outcome.Accepted(move, seatByLink.keys.filter { it != exclude }.toSet())
    }

    /** Peer-side de-duplication by table sequence number. */
    class Receiver {
        var applied: Int = 0
            private set

        /** True when [sequence] is the next move to apply; false for duplicates. Throws on a gap. */
        fun shouldApply(sequence: Int): Boolean {
            if (sequence <= applied) return false
            check(sequence == applied + 1) { "Missing moves ${applied + 1}..${sequence - 1}; request a resync" }
            applied = sequence
            return true
        }

        fun resetTo(sequence: Int) {
            applied = sequence
        }
    }
}
