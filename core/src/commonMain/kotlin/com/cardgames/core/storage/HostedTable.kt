package com.cardgames.core.storage

import com.cardgames.core.multiplayer.ConnectionKind

/**
 * What a saved Match keeps of a table with Players on other devices, so that its Hub can take the
 * table up again after its page reloads and give each Player their own Seat back.
 */
data class HostedTable(
    /** Every human Seat, the Hub's own included. */
    val seats: List<HostedSeat>,
    /** The relay room the Hub opened, and the token that proves the room is its own; empty without one. */
    val roomCode: String = "",
    val hostToken: String = ""
)

data class HostedSeat(
    val seatIndex: Int,
    val connection: ConnectionKind,
    /** Identity key of the Player the Seat belongs to; empty while it is anyone's. */
    val playerKey: String = "",
    /** False when nothing proved the Player holds [playerKey], as with a direct invite. */
    val isKeyProven: Boolean = true,
    /** False while a Seat with a Live Connection still waits for its first Player. */
    val hasJoined: Boolean = true,
    val isAiHolding: Boolean = false
)
