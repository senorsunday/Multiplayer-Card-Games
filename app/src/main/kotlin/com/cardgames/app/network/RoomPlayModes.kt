package com.cardgames.app.network

import com.cardgames.core.model.PlayMode

/** The play mode that seats the people in a room on this channel. */
val TransportChannelKind.playMode: PlayMode
    get() = when (this) {
        TransportChannelKind.INTERNET_WEBRTC -> PlayMode.WEBRTC_P2P
        TransportChannelKind.LOCAL_LAN -> PlayMode.LAN_TCP_P2P
        TransportChannelKind.OFFLINE_NEARBY -> PlayMode.NEARBY_P2P
        TransportChannelKind.USB_DIRECT -> PlayMode.USB_DIRECT_P2P
        TransportChannelKind.BLUETOOTH -> PlayMode.BLUETOOTH_P2P
        TransportChannelKind.LOCAL_WEB_HOST -> PlayMode.LOCAL_WEB_HOST
        TransportChannelKind.SMS_MMS_RCS -> PlayMode.SMS_MMS_RCS
        TransportChannelKind.ULTRASONIC_AUDIO -> PlayMode.ULTRASONIC_AUDIO
    }

/**
 * The play modes a lobby offers out of [offered]. While a room is open the table is for the people
 * in it, so only the room's own mode is left (plus browser guests, whom a Host can seat beside
 * them): starting a solo or pass-and-play game would leave everyone in the room waiting.
 */
fun lobbyPlayModes(room: MultiplayerRoomState, offered: List<PlayMode>): List<PlayMode> {
    if (!room.isActive) return offered
    val roomMode = room.transportKind.playMode
    return listOf(roomMode) + offered.filter { room.isHost && it == PlayMode.LOCAL_WEB_HOST && it != roomMode }
}
