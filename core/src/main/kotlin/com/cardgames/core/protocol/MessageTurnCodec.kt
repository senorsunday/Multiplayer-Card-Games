package com.cardgames.core.protocol

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.crypto.hexToBytes
import com.cardgames.core.crypto.toHex
import com.cardgames.core.model.PlayerProfile
import java.util.Base64
import java.util.zip.CRC32

/**
 * Compact Protobuf + lossless compression + CRC-32 + optional Ed25519-signed turn-by-turn
 * synchronization codec (`MCGT1:` / `mcg://turn?data=MCGT1:...`).
 *
 * Powers asynchronous multiplayer across ALL turn-by-turn transports:
 *  - SMS / MMS / RCS / any messaging app (copy-paste or share sheet)
 *  - QR Code turn display & camera scan
 *  - NFC phone-to-phone HCE tap or writable NFC tags
 *  - UHF / Audible / Narrowband Phone-Call acoustic modem bursts
 *
 * Every packet carries a complete deterministic [TableMessage.ResyncState] so recipients can
 * import turns cleanly even if they join mid-match, switch devices, or change sync methods!
 */
object MessageTurnCodec {

    const val PREFIX = "MCGT1:"
    const val DEEP_LINK_PREFIX = "mcg://turn?data="
    const val MAX_COMPRESSED_BYTES = 260 * 1024
    const val MAX_ENCODED_CHARS = 360_000
    /** Largest protobuf turn packet [decodeCompressedBytes] will decompress. */
    const val MAX_DECOMPRESSED_BYTES = 256 * 1024
    private val TOKEN_REGEX = Regex("""MCGT1:[A-Za-z0-9_-]{8,}""")
    private const val CRC_FRAMED_MAGIC: Byte = 0x5B

    data class TurnPacket(
        val resyncState: TableMessage.ResyncState,
        val senderPeerId: String,
        val senderName: String,
        val turnSequence: Int,
        val lastActionSummary: String = "",
        val signatureHex: String = ""
    ) {
        fun verifySignature(): Boolean {
            if (signatureHex.isBlank() || senderPeerId.isBlank()) return false
            return runCatching {
                val canonical = canonicalUnsignedBytes(
                    resyncState = resyncState,
                    senderPeerId = senderPeerId,
                    senderName = senderName,
                    turnSequence = turnSequence,
                    lastActionSummary = lastActionSummary
                )
                Ed25519.verify(canonical, signatureHex.hexToBytes(), senderPeerId.hexToBytes())
            }.getOrDefault(false)
        }
    }

    fun buildDeepLink(code: String): String = "$DEEP_LINK_PREFIX${code.trim()}"

    fun extractCode(raw: String): String? {
        if (raw.length > MAX_ENCODED_CHARS) return null
        return TOKEN_REGEX.find(raw)?.value
    }

    /**
     * Builds a turn packet signed with [profile]'s Ed25519 seed.
     *
     * Throws [IllegalArgumentException] when the history exceeds what a receiver can import, and
     * [IllegalStateException] when the profile has an Ed25519 public key but its seed cannot produce a
     * signature that verifies (recipients would reject such a packet), so callers never offer it.
     */
    fun createSignedPacket(
        resyncState: TableMessage.ResyncState,
        profile: PlayerProfile,
        turnSequence: Int,
        lastActionSummary: String = ""
    ): TurnPacket {
        require(resyncState.actionHistory.size <= TableMessageProtobufCodec.MAX_PROTO_ACTIONS) {
            "Turn history (${resyncState.actionHistory.size} actions) exceeds the ${TableMessageProtobufCodec.MAX_PROTO_ACTIONS}-action import limit"
        }
        val canonical = canonicalUnsignedBytes(
            resyncState = resyncState,
            senderPeerId = profile.publicKeyHex,
            senderName = profile.displayName,
            turnSequence = turnSequence,
            lastActionSummary = lastActionSummary
        )
        val sig = runCatching {
            val seed = profile.privateKeyHex.hexToBytes()
            try {
                Ed25519.sign(canonical, seed).toHex()
            } finally {
                seed.fill(0)
            }
        }.getOrDefault("")
        val packet = TurnPacket(
            resyncState = resyncState,
            senderPeerId = profile.publicKeyHex,
            senderName = profile.displayName,
            turnSequence = turnSequence,
            lastActionSummary = lastActionSummary,
            signatureHex = sig
        )
        // A 32-byte public key makes receivers demand a valid signature; refuse to build one they would reject.
        val hasEd25519Key = profile.publicKeyHex.length == 64 && profile.publicKeyHex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        check(!hasEd25519Key || packet.verifySignature()) {
            "Cannot sign turn: the stored identity key is unusable"
        }
        return packet
    }

    fun encodeProtoBytes(packet: TurnPacket): ByteArray {
        val w = ProtoWriter()
        w.writeBytes(1, TableMessageProtobufCodec.encode(packet.resyncState), writeDefault = true)
        w.writeString(2, packet.senderPeerId)
        w.writeString(3, packet.senderName)
        w.writeInt32(4, packet.turnSequence)
        w.writeString(5, packet.lastActionSummary)
        w.writeString(6, packet.signatureHex)
        return w.toByteArray()
    }

    fun decodeProtoBytes(bytes: ByteArray): TurnPacket {
        val r = ProtoReader(bytes)
        var resyncBytes = ByteArray(0)
        var senderPeerId = ""
        var senderName = ""
        var turnSeq = 0
        var lastActionSummary = ""
        var signatureHex = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            if (tag == 0) break
            val field = tag ushr 3
            val wire = tag and 0x7
            when (field) {
                1 -> resyncBytes = r.readBytes()
                2 -> senderPeerId = r.readString()
                3 -> senderName = r.readString()
                4 -> turnSeq = r.readInt32()
                5 -> lastActionSummary = r.readString()
                6 -> signatureHex = r.readString()
                else -> r.skipField(wire)
            }
        }
        val msg = TableMessageProtobufCodec.decode(resyncBytes)
        require(msg is TableMessage.ResyncState) { "Turn packet missing valid ResyncState payload" }
        return TurnPacket(
            resyncState = msg,
            senderPeerId = senderPeerId,
            senderName = senderName,
            turnSequence = turnSeq,
            lastActionSummary = lastActionSummary,
            signatureHex = signatureHex
        )
    }

    /** Encodes [packet] into compact CRC-32 + compressed binary bytes (ideal for UHF acoustic & NFC). */
    fun encodeCompressedBytes(packet: TurnPacket): ByteArray {
        val raw = encodeProtoBytes(packet)
        require(raw.size <= MAX_DECOMPRESSED_BYTES) {
            "Turn packet (${raw.size} bytes) exceeds the $MAX_DECOMPRESSED_BYTES-byte receive limit"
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
        require(framed.size <= MAX_COMPRESSED_BYTES) { "Compressed turn packet exceeds $MAX_COMPRESSED_BYTES bytes" }
        return framed
    }

    /** Decodes compact CRC-32 + compressed binary bytes produced by [encodeCompressedBytes]. */
    fun decodeCompressedBytes(framed: ByteArray): TurnPacket {
        require(framed.size in 6..MAX_COMPRESSED_BYTES && framed[0] == CRC_FRAMED_MAGIC) {
            "Malformed or oversized compressed turn packet frame"
        }
        val expectedCrc = ((framed[1].toInt() and 0xFF) shl 24) or
            ((framed[2].toInt() and 0xFF) shl 16) or
            ((framed[3].toInt() and 0xFF) shl 8) or
            (framed[4].toInt() and 0xFF)
        val decompressed = CompactCompression.decompress(framed.copyOfRange(5, framed.size), maxOutputBytes = MAX_DECOMPRESSED_BYTES)
        val actualCrc = computeCrc32(decompressed)
        require(actualCrc == expectedCrc) { "Corrupted turn packet (checksum mismatch)" }
        return decodeProtoBytes(decompressed)
    }

    /** Throws [IllegalArgumentException] when the code would exceed the limits [decode] enforces. */
    fun encode(packet: TurnPacket): String {
        val framed = encodeCompressedBytes(packet)
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(framed)
        val code = "$PREFIX$b64"
        require(code.length <= MAX_ENCODED_CHARS) { "Turn code exceeds $MAX_ENCODED_CHARS characters" }
        return code
    }

    fun decode(rawInput: String): TurnPacket {
        require(rawInput.length <= MAX_ENCODED_CHARS) { "Turn packet input exceeds maximum allowed length" }
        val token = extractCode(rawInput.trim())
            ?: throw IllegalArgumentException("Missing $PREFIX turn code")
        val framed = Base64.getUrlDecoder().decode(token.removePrefix(PREFIX))
        return decodeCompressedBytes(framed)
    }

    /**
     * Formats a clean, human-readable SMS / MMS / RCS / messenger turn handoff message
     * containing both a deep link (`mcg://turn?data=MCGT1:...`) and summary context.
     */
    fun formatShareMessage(
        gameName: String,
        packet: TurnPacket,
        nextPlayerName: String? = null
    ): String {
        val code = encode(packet)
        val link = buildDeepLink(code)
        val summary = packet.lastActionSummary.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
        val nextLine = nextPlayerName?.takeIf { it.isNotBlank() }?.let { "Up next: $it\n" }.orEmpty()
        return buildString {
            append("🃏 $gameName • Deal #${packet.resyncState.dealNumber}$summary\n")
            append(nextLine)
            append("Tap to play your turn: $link")
        }
    }

    private fun canonicalUnsignedBytes(
        resyncState: TableMessage.ResyncState,
        senderPeerId: String,
        senderName: String,
        turnSequence: Int,
        lastActionSummary: String
    ): ByteArray {
        val w = ProtoWriter()
        w.writeBytes(1, TableMessageProtobufCodec.encode(resyncState), writeDefault = true)
        w.writeString(2, senderPeerId)
        w.writeString(3, senderName)
        w.writeInt32(4, turnSequence)
        w.writeString(5, lastActionSummary)
        return w.toByteArray()
    }

    private fun computeCrc32(data: ByteArray): Int {
        val crc = CRC32()
        crc.update(data)
        return crc.value.toInt()
    }
}
