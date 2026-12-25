package com.cardgames.core.model

import com.cardgames.core.platform.CRC32
import com.cardgames.core.platform.Base64Url
import com.cardgames.core.protocol.CompactCompression
import com.cardgames.core.protocol.ProtoReader
import com.cardgames.core.protocol.ProtoWriter

/**
 * Compact Protobuf-encoded universal multi-channel join invite (`MCGJ2:` + `mcg://join?data=MCGJ2:...`).
 *
 * Designed to fit inside a single NFC NDEF tag / HCE tap, a QR code, an SMS/messenger link, or a
 * short ultrasonic acoustic burst, covering EVERY join channel in Multiplayer Card Games:
 *  - Internet P2P Relay Room Code (6-char); a `manualSdp` field is carried but not yet joinable
 *  - Same Wi-Fi LAN direct IP + port
 *  - Direct USB Cable IP + port
 *  - Local Wi-Fi Browser Host HTTP URL
 *  - Offline Nearby Proximity
 *  - Bluetooth
 *  - Async SMS/MMS/RCS turn exchange
 *  - Ultrasonic / Audible / Phone-Call Acoustic Modem
 *  - QR Code / NFC Tap handoff
 */
object JoinInviteCodec {

    const val PREFIX = "MCGJ2:"
    const val DEEP_LINK_PREFIX = "mcg://join?data="
    const val MAX_COMPRESSED_BYTES = 68 * 1024
    const val MAX_ENCODED_CHARS = 96_000
    /** Largest protobuf payload [decode] will decompress. */
    const val MAX_DECOMPRESSED_BYTES = 64 * 1024
    private val TOKEN_REGEX = Regex("""MCGJ2:[A-Za-z0-9_-]{6,}""")
    private const val CRC_FRAMED_MAGIC: Byte = 0x5A

    enum class JoinChannel {
        INTERNET_WEBRTC,
        LOCAL_LAN,
        OFFLINE_NEARBY,
        USB_DIRECT,
        LOCAL_WEB_HOST,
        SMS_MMS_RCS,
        ULTRASONIC_AUDIO,
        QR_CODE,
        NFC_TAP,
        BLUETOOTH
    }

    data class JoinInvite(
        val channel: JoinChannel,
        val hostName: String = "",
        val roomCode: String = "",
        val webUrl: String = "",
        val lanHost: String = "",
        val lanPort: Int = 0,
        val presetId: String = "",
        val rulesetCode: String = "",
        val turnCode: String = "",
        val audioBandOrdinal: Int = 0,
        val matchId: String = "",
        val manualSdp: String = ""
    )

    fun buildDeepLink(code: String): String = "$DEEP_LINK_PREFIX${code.trim()}"

    fun extractCode(raw: String): String? {
        if (raw.length > MAX_ENCODED_CHARS) return null
        return TOKEN_REGEX.find(raw)?.value
    }

    fun encodeBytes(invite: JoinInvite): ByteArray {
        val w = ProtoWriter()
        w.writeInt32(1, invite.channel.ordinal, writeDefault = true)
        w.writeString(2, invite.hostName)
        w.writeString(3, invite.roomCode)
        w.writeString(4, invite.webUrl)
        w.writeString(5, invite.lanHost)
        w.writeInt32(6, invite.lanPort)
        w.writeString(7, invite.presetId)
        w.writeString(8, invite.rulesetCode)
        w.writeString(9, invite.turnCode)
        w.writeInt32(10, invite.audioBandOrdinal)
        w.writeString(11, invite.matchId)
        w.writeString(12, invite.manualSdp)
        return w.toByteArray()
    }

    fun decodeBytes(bytes: ByteArray): JoinInvite {
        val r = ProtoReader(bytes)
        var channel = JoinChannel.INTERNET_WEBRTC
        var hostName = ""
        var roomCode = ""
        var webUrl = ""
        var lanHost = ""
        var lanPort = 0
        var presetId = ""
        var rulesetCode = ""
        var turnCode = ""
        var audioBandOrdinal = 0
        var matchId = ""
        var manualSdp = ""

        while (r.hasMore()) {
            val tag = r.readTag()
            // Bytes remain, so a zero tag is malformed protobuf, not the end of the invite.
            require(tag != 0) { "Malformed invite: zero tag" }
            val field = tag ushr 3
            val wire = tag and 0x7
            // Known fields must carry their declared wire type (0 = varint, 2 = length-delimited).
            val expectedWire = when (field) {
                1, 6, 10 -> 0
                in 2..12 -> 2
                else -> null
            }
            require(expectedWire == null || wire == expectedWire) { "Malformed invite: field $field has wire type $wire" }
            when (field) {
                1 -> {
                    val ordinal = r.readInt32()
                    channel = JoinChannel.entries.getOrNull(ordinal)
                        ?: throw IllegalArgumentException("Unsupported join channel $ordinal")
                }
                2 -> hostName = r.readString()
                3 -> roomCode = r.readString()
                4 -> webUrl = r.readString()
                5 -> lanHost = r.readString()
                6 -> lanPort = r.readInt32()
                7 -> presetId = r.readString()
                8 -> rulesetCode = r.readString()
                9 -> turnCode = r.readString()
                10 -> audioBandOrdinal = r.readInt32()
                11 -> matchId = r.readString()
                12 -> manualSdp = r.readString()
                else -> r.skipField(wire)
            }
        }
        return JoinInvite(
            channel = channel,
            hostName = hostName,
            roomCode = roomCode,
            webUrl = webUrl,
            lanHost = lanHost,
            lanPort = lanPort,
            presetId = presetId,
            rulesetCode = rulesetCode,
            turnCode = turnCode,
            audioBandOrdinal = audioBandOrdinal,
            matchId = matchId,
            manualSdp = manualSdp
        )
    }

    /**
     * Encodes [invite] as an `MCGJ2:` token. Throws [IllegalArgumentException] when the invite exceeds the
     * limits [decode] enforces (e.g. an oversized inline turn), so callers can fall back to a smaller invite.
     */
    fun encode(invite: JoinInvite): String {
        val raw = encodeBytes(invite)
        require(raw.size <= MAX_DECOMPRESSED_BYTES) {
            "Join invite payload (${raw.size} bytes) exceeds the $MAX_DECOMPRESSED_BYTES-byte receive limit"
        }
        val compressed = CompactCompression.compressSmallest(raw)
        val crc = computeCrc32(raw)
        val framed = ByteArray(1 + 4 + compressed.size)
        framed[0] = CRC_FRAMED_MAGIC
        framed[1] = ((crc ushr 24) and 0xFF).toByte()
        framed[2] = ((crc ushr 16) and 0xFF).toByte()
        framed[3] = ((crc ushr 8) and 0xFF).toByte()
        framed[4] = (crc and 0xFF).toByte()
        compressed.copyInto(framed, 5)
        require(framed.size <= MAX_COMPRESSED_BYTES) { "Compressed join invite exceeds $MAX_COMPRESSED_BYTES bytes" }
        val encoded = Base64Url.encode(framed)
        val token = "$PREFIX$encoded"
        require(token.length <= MAX_ENCODED_CHARS) { "Join invite exceeds $MAX_ENCODED_CHARS characters" }
        return token
    }

    fun decode(rawInput: String): JoinInvite {
        require(rawInput.length <= MAX_ENCODED_CHARS) { "Join invite exceeds maximum allowed length" }
        val token = extractCode(rawInput.trim())
            ?: throw IllegalArgumentException("Missing $PREFIX join invite code")
        val payload = Base64Url.decode(token.removePrefix(PREFIX))
        require(payload.size in 6..MAX_COMPRESSED_BYTES && payload[0] == CRC_FRAMED_MAGIC) {
            "Malformed or oversized join invite frame"
        }
        val expectedCrc = ((payload[1].toInt() and 0xFF) shl 24) or
            ((payload[2].toInt() and 0xFF) shl 16) or
            ((payload[3].toInt() and 0xFF) shl 8) or
            (payload[4].toInt() and 0xFF)
        val decompressed = CompactCompression.decompress(payload.copyOfRange(5, payload.size), maxOutputBytes = MAX_DECOMPRESSED_BYTES)
        val actualCrc = computeCrc32(decompressed)
        require(actualCrc == expectedCrc) { "Corrupted join invite (checksum mismatch)" }
        return decodeBytes(decompressed)
    }

    private fun computeCrc32(data: ByteArray): Int {
        val crc = CRC32()
        crc.update(data)
        return crc.value.toInt()
    }
}
