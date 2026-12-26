package com.cardgames.app.network

/** A transport that can work out a safety code for each device it has a secure channel to. */
interface SafetyCodeSource {
    /** The code for each connected device, by peer ID. */
    fun safetyCodes(): Map<String, String>

    /** [listener] runs after any of [safetyCodes] may have changed. */
    fun setSafetyCodesListener(listener: () -> Unit)
}

/** A safety code to compare with [name], or with the Host when [name] is null. */
data class SafetyCodeToCompare(val name: String?, val code: String)

/**
 * The codes to show in this room. The Host gets one for each person connected to them, and everyone else
 * gets the one they share with the Host, who deals the cards.
 */
fun safetyCodesToCompare(room: MultiplayerRoomState, codes: Map<String, String>): List<SafetyCodeToCompare> {
    if (!room.isActive) return emptyList()
    if (!room.isHost) return listOfNotNull(codes[room.hostPeerId]?.let { SafetyCodeToCompare(null, it) })
    val people = room.connectedPeers + room.spectators.associate { it.peerId to it.displayName }
    return people.mapNotNull { (peerId, name) -> codes[peerId]?.let { SafetyCodeToCompare(name, it) } }
}
