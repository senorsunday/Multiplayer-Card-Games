package com.cardgames.core.multiplayer

import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo

/**
 * Where a human Player physically is relative to the Hub (see GLOSSARY.md, "Connection Bucket").
 */
enum class ConnectionBucket(val label: String) {
    LOCAL("Local"),
    SAME_ROOM("Same-room"),
    REMOTE("Remote")
}

/** How a Seat Connection carries play. */
enum class ConnectionCadence {
    /** Several Players share the Hub's screen and take turns behind a privacy handoff. */
    SHARED_SCREEN_TURNS,

    /** Several Players share the Hub's screen at once, each with their own region. */
    SHARED_SCREEN_LIVE,

    /** Moves travel as they happen (a Live Connection). */
    LIVE,

    /** One turn at a time as a code (a Turn-by-Turn Connection). */
    TURN_BY_TURN
}

/** Which clients can offer a connection kind. */
enum class ClientPlatform { ANDROID, BROWSER }

/**
 * Every way one human Player's Seat can reach the Hub. Each kind sits in exactly one
 * [ConnectionBucket]. QR and NFC also help Players *join* in other buckets, but they count
 * as a connection only in Same-room.
 */
enum class ConnectionKind(
    val label: String,
    val bucket: ConnectionBucket,
    val cadence: ConnectionCadence,
    val platforms: Set<ClientPlatform>
) {
    PASS_AND_PLAY("Pass-and-Play", ConnectionBucket.LOCAL, ConnectionCadence.SHARED_SCREEN_TURNS, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER)),
    SPLIT_TABLE("Split Table", ConnectionBucket.LOCAL, ConnectionCadence.SHARED_SCREEN_LIVE, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER)),

    SAME_WIFI("Same Wi-Fi (LAN)", ConnectionBucket.SAME_ROOM, ConnectionCadence.LIVE, setOf(ClientPlatform.ANDROID)),
    WIFI_BROWSER_HOST("Wi-Fi Browser Host", ConnectionBucket.SAME_ROOM, ConnectionCadence.LIVE, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER)),
    NEARBY("Nearby", ConnectionBucket.SAME_ROOM, ConnectionCadence.LIVE, setOf(ClientPlatform.ANDROID)),
    BLUETOOTH("Bluetooth", ConnectionBucket.SAME_ROOM, ConnectionCadence.LIVE, setOf(ClientPlatform.ANDROID)),
    USB_CABLE("USB cable", ConnectionBucket.SAME_ROOM, ConnectionCadence.LIVE, setOf(ClientPlatform.ANDROID)),
    NFC_TAP("NFC tap", ConnectionBucket.SAME_ROOM, ConnectionCadence.TURN_BY_TURN, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER)),
    QR_SCAN("QR scan", ConnectionBucket.SAME_ROOM, ConnectionCadence.TURN_BY_TURN, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER)),
    AUDIO_MODEM("Audio modem", ConnectionBucket.SAME_ROOM, ConnectionCadence.TURN_BY_TURN, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER)),

    RELAY_ROOM_CODE("Relay room code", ConnectionBucket.REMOTE, ConnectionCadence.LIVE, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER)),
    DIRECT_INVITE("Direct invite (no server)", ConnectionBucket.REMOTE, ConnectionCadence.LIVE, setOf(ClientPlatform.ANDROID)),
    BROWSER_DIRECT_INVITE("Browser direct invite (WebRTC)", ConnectionBucket.REMOTE, ConnectionCadence.LIVE, setOf(ClientPlatform.BROWSER)),
    MESSENGER_TURN_CODES("Messenger turn codes", ConnectionBucket.REMOTE, ConnectionCadence.TURN_BY_TURN, setOf(ClientPlatform.ANDROID, ClientPlatform.BROWSER));

    val isLocal: Boolean get() = bucket == ConnectionBucket.LOCAL

    /** Real-Time and Simultaneous games need moves as they happen, on screen or over a Live Connection. */
    val supportsRealTime: Boolean
        get() = cadence == ConnectionCadence.LIVE || cadence == ConnectionCadence.SHARED_SCREEN_LIVE

    fun isAllowedFor(tempo: PlayTempo): Boolean = tempo == PlayTempo.TURN_BASED || supportsRealTime

    /** Remote seats in reflex games race slaps over the network; the table shows a badge for it. */
    fun isLatencySensitiveIn(tempo: PlayTempo): Boolean =
        tempo == PlayTempo.REAL_TIME_REFLEX && bucket == ConnectionBucket.REMOTE

    companion object {
        /** How a Player on the Hub's own screen plays at [tempo] until they choose otherwise. */
        fun localDefaultFor(tempo: PlayTempo): ConnectionKind = if (PASS_AND_PLAY.isAllowedFor(tempo)) PASS_AND_PLAY else SPLIT_TABLE

        fun inBucket(bucket: ConnectionBucket): List<ConnectionKind> = entries.filter { it.bucket == bucket }

        fun availableOn(platform: ClientPlatform, tempo: PlayTempo): List<ConnectionKind> =
            entries.filter { platform in it.platforms && it.isAllowedFor(tempo) }

        /** The connection a legacy table-wide [PlayMode] implies for every human Seat. */
        fun fromLegacyPlayMode(mode: PlayMode): ConnectionKind? = when (mode) {
            PlayMode.SOLO_AI -> null
            PlayMode.PASS_AND_PLAY -> PASS_AND_PLAY
            PlayMode.SPLIT_TABLE -> SPLIT_TABLE
            PlayMode.NEARBY_P2P -> NEARBY
            PlayMode.LAN_TCP_P2P -> SAME_WIFI
            PlayMode.WEBRTC_P2P -> RELAY_ROOM_CODE
            PlayMode.USB_DIRECT_P2P -> USB_CABLE
            PlayMode.BLUETOOTH_P2P -> BLUETOOTH
            PlayMode.LOCAL_WEB_HOST -> WIFI_BROWSER_HOST
            PlayMode.SMS_MMS_RCS -> MESSENGER_TURN_CODES
            PlayMode.ULTRASONIC_AUDIO -> AUDIO_MODEM
        }
    }
}

/** The Seat Connection one human Player currently uses. */
data class SeatConnection(
    val seatIndex: Int,
    val kind: ConnectionKind,
    /** Transport-level peer id for non-Local seats (relay peer id, WebRTC id, ...). */
    val peerId: String? = null
)

/** Why a table layout or Connection Switch was refused. */
enum class ConnectionRefusal(val message: String) {
    NO_HUMAN_PLAYER("A table needs at least one human Player."),
    AI_SEAT_HAS_CONNECTION("AI Players don't have a Seat Connection."),
    HUMAN_SEAT_WITHOUT_CONNECTION("Every human Player needs a Seat Connection."),
    NOT_ALLOWED_FOR_TEMPO("This connection can't keep up with a Real-Time or Simultaneous game."),
    UNKNOWN_SEAT("That Seat isn't at this table."),
    SAME_CONNECTION("That Seat already uses this connection."),
    MATCH_PAUSED("The Match is paused until a human Player reconnects."),
    SPLIT_TABLE_FULL("Split Table fits at most four Players on one screen."),
    MIXED_LOCAL_MODES("Local Seats on one screen must all use Pass-and-Play or all use Split Table.")
}

/** Validates a whole table's per-seat connections before a Match starts. */
object SeatConnectionPolicy {
    const val MAX_SPLIT_TABLE_SEATS = 4

    fun validate(
        humanSeats: Set<Int>,
        aiSeats: Set<Int>,
        connections: Map<Int, ConnectionKind>,
        tempo: PlayTempo
    ): List<ConnectionRefusal> {
        val problems = linkedSetOf<ConnectionRefusal>()
        if (humanSeats.isEmpty()) problems += ConnectionRefusal.NO_HUMAN_PLAYER
        if (aiSeats.any { it in connections }) problems += ConnectionRefusal.AI_SEAT_HAS_CONNECTION
        if (humanSeats.any { it !in connections }) problems += ConnectionRefusal.HUMAN_SEAT_WITHOUT_CONNECTION
        if (connections.any { (seat, kind) -> seat in humanSeats && !kind.isAllowedFor(tempo) }) {
            problems += ConnectionRefusal.NOT_ALLOWED_FOR_TEMPO
        }
        if (connections.count { it.value == ConnectionKind.SPLIT_TABLE } > MAX_SPLIT_TABLE_SEATS) {
            problems += ConnectionRefusal.SPLIT_TABLE_FULL
        }
        if (mixesLocalModes(connections)) problems += ConnectionRefusal.MIXED_LOCAL_MODES
        return problems.toList()
    }

    /** One screen plays either Pass-and-Play or Split Table, never both at once. */
    fun mixesLocalModes(connections: Map<Int, ConnectionKind>): Boolean =
        connections.values.filter { it.isLocal }.toSet().size > 1
}
