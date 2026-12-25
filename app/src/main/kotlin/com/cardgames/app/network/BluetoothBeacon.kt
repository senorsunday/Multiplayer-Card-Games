package com.cardgames.app.network

import java.security.MessageDigest
import java.util.UUID

/**
 * What a hosting phone announces over Bluetooth LE. An announcement has room for 31 bytes, and so has
 * the answer to a scan; a 128-bit service id leaves 10 bytes in the first and 13 in the second:
 *
 * - announcement: version (1), channel number (2), room code (up to 6)
 * - scan answer: game fingerprint (3), host name (up to 10)
 */
internal object BluetoothBeacon {
    val TABLE_UUID: UUID = UUID.fromString("6d636774-0001-4b1e-9c5a-2f0d7a51c3e8")
    val DETAILS_UUID: UUID = UUID.fromString("6d636774-0002-4b1e-9c5a-2f0d7a51c3e8")

    const val MAX_TABLE_BYTES = 10
    const val MAX_DETAILS_BYTES = 13
    private const val VERSION: Byte = 1
    private const val FINGERPRINT_BYTES = 3
    private const val MAX_CODE_CHARS = 6

    data class Table(val channel: Int, val roomCode: String)
    data class Details(val hostName: String, val presetId: String?)

    fun cleanRoomCode(raw: String): String = raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    /** Null when the room code or channel number doesn't fit an announcement. */
    fun encodeTable(channel: Int, roomCode: String): ByteArray? {
        val code = cleanRoomCode(roomCode)
        if (channel !in 1..0xFFFF || code.length !in 1..MAX_CODE_CHARS) return null
        return byteArrayOf(VERSION, (channel shr 8).toByte(), channel.toByte()) + code.toByteArray(Charsets.US_ASCII)
    }

    fun decodeTable(data: ByteArray?): Table? {
        if (data == null || data.size !in 4..MAX_TABLE_BYTES || data[0] != VERSION) return null
        val channel = ((data[1].toInt() and 0xFF) shl 8) or (data[2].toInt() and 0xFF)
        val code = String(data, 3, data.size - 3, Charsets.US_ASCII)
        if (channel == 0 || code.length > MAX_CODE_CHARS || code != cleanRoomCode(code)) return null
        return Table(channel, code)
    }

    fun encodeDetails(hostName: String, presetId: String?): ByteArray {
        val name = LobbyBeaconCodec.truncateUtf8Bytes(
            hostName.filter { !it.isISOControl() }.trim().ifBlank { "Host" },
            MAX_DETAILS_BYTES - FINGERPRINT_BYTES
        )
        return fingerprint(presetId.orEmpty()) + name.toByteArray(Charsets.UTF_8)
    }

    /** Names the game by looking its fingerprint up among [presetIds]; an unknown one leaves it out. */
    fun decodeDetails(data: ByteArray?, presetIds: Collection<String>): Details {
        if (data == null || data.size < FINGERPRINT_BYTES) return Details("Host", null)
        val mark = data.copyOf(FINGERPRINT_BYTES)
        val name = String(data, FINGERPRINT_BYTES, data.size - FINGERPRINT_BYTES, Charsets.UTF_8)
            .filter { !it.isISOControl() }.trim().ifBlank { "Host" }
        return Details(name, presetIds.firstOrNull { fingerprint(it).contentEquals(mark) })
    }

    fun fingerprint(presetId: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(presetId.toByteArray(Charsets.UTF_8)).copyOf(FINGERPRINT_BYTES)
}
