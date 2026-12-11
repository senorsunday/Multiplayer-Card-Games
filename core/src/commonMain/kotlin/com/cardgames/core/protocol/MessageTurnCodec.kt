package com.cardgames.core.protocol

import com.cardgames.core.platform.CRC32
import com.cardgames.core.platform.Base64Url
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.crypto.hexToBytes
import com.cardgames.core.crypto.toHex
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.model.RulesetCodec
import com.cardgames.core.platform.Base45
import com.cardgames.core.platform.PureDeflate

/**
 * Compact Protobuf + lossless compression + CRC-32 + optional Ed25519-signed turn-by-turn
 * synchronization codec (`MCGT2:` / `mcg://turn?data=MCGT2:...`).
 *
 * Powers asynchronous multiplayer across ALL turn-by-turn transports:
 *  - SMS / MMS / RCS / any messaging app (copy-paste or share sheet)
 *  - QR Code turn display & camera scan
 *  - NFC phone-to-phone HCE tap or writable NFC tags
 *  - UHF / Audible / Narrowband Phone-Call acoustic modem bursts
 *
 * Every packet carries a complete deterministic [TableMessage.ResyncState] so recipients can
 * import turns cleanly even if they join mid-match, switch devices, or change sync methods!
 *
 * Wire format `MCGT2:`: the packet's protobuf with player keys and the signature as raw bytes
 * in a de-duplicated key table instead of hex, and the ruleset as its plain canonical text
 * instead of a Base64 share code. DEFLATE runs with a preset dictionary made of the game's
 * default ruleset and the move vocabulary, which both sides already know. Decoding rebuilds the
 * exact strings the sender signed, so signatures verify unchanged. [qrPayload] turns a code into
 * `MCGT2Q:` + Base45, which QR codes store in their denser alphanumeric mode.
 */
object MessageTurnCodec {

    const val PREFIX = "MCGT2:"
    /** QR form of an `MCGT2` code: Base45 text, which fits QR alphanumeric mode. */
    const val QR_PREFIX = "MCGT2Q:"
    const val DEEP_LINK_PREFIX = "mcg://turn?data="
    const val MAX_COMPRESSED_BYTES = 260 * 1024
    const val MAX_ENCODED_CHARS = 360_000
    /** Largest protobuf turn packet [decodeCompressedBytes] will decompress. */
    const val MAX_DECOMPRESSED_BYTES = 256 * 1024
    private val TOKEN_REGEX = Regex("""MCGT2:[A-Za-z0-9_-]{8,}""")
    private val QR_TOKEN_REGEX = Regex("""MCGT2Q:[0-9A-Z $%*+\-./:]{8,}""")
    private val LINK_TOKEN_REGEX = Regex("""mcg://turn\?data=(MCGT2:[A-Za-z0-9_-]{8,})""")
    private const val COMPACT_MAGIC: Byte = 0x5C
    private const val FLAG_DEFLATE = 1
    private const val FLAG_DICTIONARY = 2
    private const val KEY_REF = '\u0001'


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

    /** Finds a turn code (`MCGT2:` or the QR form `MCGT2Q:`) in pasted text, a link or a scan. */
    fun extractCode(raw: String): String? {
        if (raw.length > MAX_ENCODED_CHARS) return null
        // A share message's explicit link wins over code-like text elsewhere (a player's name, say).
        LINK_TOKEN_REGEX.find(raw)?.let { return it.groupValues[1] }
        QR_TOKEN_REGEX.find(raw)?.let { m -> qrTokenAtFrameBoundary(m.value)?.let { return it } }
        TOKEN_REGEX.find(raw)?.let { return it.value }
        return QR_TOKEN_REGEX.find(raw)?.value
    }

    /**
     * Base45 can contain spaces, so pasted text after a QR code can look like more payload, and
     * some of it (" 00", say) even decodes. Find where the frame really ends: the shortest prefix,
     * cut at a space or not at all, that decodes to a whole turn whose checksum matches. A shorter
     * cut inside the real frame fails that checksum, so the first one that passes is the frame.
     */
    private fun qrTokenAtFrameBoundary(token: String): String? {
        val payload = token.removePrefix(QR_PREFIX)
        fun isWholeFrame(p: String): Boolean {
            val bytes = runCatching { Base45.decode(p) }.getOrNull() ?: return false
            if (bytes.isEmpty() || bytes[0] != COMPACT_MAGIC) return false
            return runCatching { decodeCompressedBytes(bytes) }.isSuccess
        }
        val cuts = payload.indices.filter { it >= 8 && payload[it] == ' ' } + payload.length
        return cuts.firstOrNull { isWholeFrame(payload.substring(0, it)) }?.let { QR_PREFIX + payload.substring(0, it) }
    }

    /**
     * What to put in a QR code for [text]: an `MCGT2` code (bare or inside a link or message)
     * becomes `MCGT2Q:` + Base45, about 23% denser in a QR code. Anything else is returned as is.
     */
    fun qrPayload(text: String): String {
        val code = TOKEN_REGEX.find(text)?.value ?: return text
        val bytes = runCatching { Base64Url.decode(code.removePrefix(PREFIX)) }.getOrNull() ?: return text
        return QR_PREFIX + Base45.encode(bytes)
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

    /** Encodes [packet] into compact binary bytes (ideal for UHF acoustic & NFC). */
    fun encodeCompressedBytes(packet: TurnPacket): ByteArray = encodeCompactFrame(packet)

    /** Decodes binary bytes produced by [encodeCompressedBytes]. */
    fun decodeCompressedBytes(framed: ByteArray): TurnPacket {
        require(framed.isNotEmpty() && framed[0] == COMPACT_MAGIC) { "Malformed or unsupported turn packet frame" }
        return decodeCompactFrame(framed)
    }

    /** Throws [IllegalArgumentException] when the code would exceed the limits [decode] enforces. */
    fun encode(packet: TurnPacket): String {
        val framed = encodeCompressedBytes(packet)
        val code = PREFIX + Base64Url.encode(framed)
        require(code.length <= MAX_ENCODED_CHARS) { "Turn code exceeds $MAX_ENCODED_CHARS characters" }
        return code
    }

    fun decode(rawInput: String): TurnPacket {
        require(rawInput.length <= MAX_ENCODED_CHARS) { "Turn packet input exceeds maximum allowed length" }
        val token = extractCode(rawInput.trim())
            ?: throw IllegalArgumentException("Missing $PREFIX turn code")
        val framed = when {
            token.startsWith(QR_PREFIX) -> Base45.decode(token.removePrefix(QR_PREFIX))
            else -> Base64Url.decode(token.removePrefix(PREFIX))
        }
        return decodeCompressedBytes(framed)
    }

    /**
     * Formats a clean, human-readable SMS / MMS / RCS / messenger turn handoff message
     * containing both a deep link (`mcg://turn?data=MCGT2:...`) and summary context.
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

    // ---------------------------------------------------------------- MCGT2 compact frame

    /**
     * Words every turn packet is made of. Back-references into this text cost a few bits, so
     * the first move, Player name or field name in a packet is nearly free.
     */
    private const val DICTIONARY_VOCABULARY =
        "PLAY:0:PLAY:1:PLAY:2:PLAY:3:ACT:0:ACT:1:ACT:2:ACT:3:NEXT_DEAL:PASS,CALL,CHECK,RAISE,FOLD,BET,DRAW,KNOCK,STAND,HIT," +
            "Your turn: Player played seat-1seat-2seat-3turn-seat-mcg-"

    private const val RULESET_SHARE_PREFIX = "MCG1:"

    private val registry by lazy { DefaultFamilyRegistry.create() }
    private val dictionaryCache = HashMap<String, ByteArray>()

    /**
     * Frames carry a short fingerprint of their preset dictionary. The dictionaries come from each
     * game's default ruleset, so two different builds can disagree; the receiver then reports a
     * version mismatch instead of garbled moves.
     */
    private fun dictionaryFingerprint(dict: ByteArray): Int = computeCrc32(dict) and 0xFFFF

    /** Preset dictionary for [presetId]: the move vocabulary plus that game's default ruleset text. */
    private fun dictionaryFor(presetId: String): ByteArray? {
        dictionaryCache[presetId]?.let { return it }
        val preset = registry.getPreset(presetId) ?: return null
        val dict = (DICTIONARY_VOCABULARY + RulesetCodec.encodeCanonical(preset.defaultRuleset)).encodeToByteArray()
        val trimmed = if (dict.size > PureDeflate.MAX_DICTIONARY_BYTES) {
            dict.copyOfRange(dict.size - PureDeflate.MAX_DICTIONARY_BYTES, dict.size)
        } else dict
        dictionaryCache[presetId] = trimmed
        return trimmed
    }

    private fun isKeyHex(s: String, bytes: Int): Boolean =
        s.length == bytes * 2 && s.all { it in '0'..'9' || it in 'a'..'f' }

    private fun encodeCompactFrame(packet: TurnPacket): ByteArray {
        val r = packet.resyncState
        val presetBytes = r.presetId.encodeToByteArray()
        require(presetBytes.size in 1..255) { "Preset id out of range for the compact frame" }

        val keys = ArrayList<String>()
        fun ref(id: String): String {
            if (!isKeyHex(id, 32)) {
                require(!id.startsWith(KEY_REF)) { "Peer id collides with the key-reference marker" }
                return id
            }
            var idx = keys.indexOf(id)
            if (idx < 0) {
                keys += id
                idx = keys.size - 1
            }
            return "$KEY_REF$idx"
        }
        val stripped = r.copy(
            presetId = "",
            rulesetCode = "",
            seats = r.seats.map { it.copy(peerId = ref(it.peerId), aiRunnerPeerId = it.aiRunnerPeerId?.let(::ref)) },
            spectators = r.spectators.map { it.copy(peerId = ref(it.peerId)) }
        )
        val senderRef = ref(packet.senderPeerId)

        val w = ProtoWriter()
        w.writeBytes(1, TableMessageProtobufCodec.encode(stripped), writeDefault = true)
        w.writeString(2, senderRef)
        w.writeString(3, packet.senderName)
        w.writeInt32(4, packet.turnSequence)
        w.writeString(5, packet.lastActionSummary)
        if (isKeyHex(packet.signatureHex, 64)) {
            w.writeBytes(6, packet.signatureHex.hexToBytes(), writeDefault = true)
        } else {
            w.writeString(16, packet.signatureHex)
        }
        for (k in keys) w.writeBytes(7, k.hexToBytes(), writeDefault = true)
        val ruleText = r.rulesetCode.takeIf { it.startsWith(RULESET_SHARE_PREFIX) }
            ?.let { runCatching { Base64Url.decode(it.removePrefix(RULESET_SHARE_PREFIX)).decodeToString() }.getOrNull() }
            ?.takeIf { RULESET_SHARE_PREFIX + Base64Url.encode(it.encodeToByteArray()) == r.rulesetCode }
        if (ruleText != null) w.writeString(8, ruleText, writeDefault = true) else w.writeString(9, r.rulesetCode, writeDefault = true)
        val body = w.toByteArray()
        require(body.size <= MAX_DECOMPRESSED_BYTES) {
            "Turn packet (${body.size} bytes) exceeds the $MAX_DECOMPRESSED_BYTES-byte receive limit"
        }

        val dict = dictionaryFor(r.presetId)
        val deflated = PureDeflate.deflate(body, dict ?: ByteArray(0))
        val useDeflate = deflated.size < body.size
        val flags = (if (useDeflate) FLAG_DEFLATE else 0) or (if (useDeflate && dict != null) FLAG_DICTIONARY else 0)
        val payload = if (useDeflate) deflated else body
        val crc = computeCrc32(body)
        // A dictionary-compressed frame names its dictionary, so a receiver whose game catalog differs
        // says so plainly instead of failing the checksum.
        val fingerprint = if (flags and FLAG_DICTIONARY != 0) dictionaryFingerprint(dict!!) else null
        val header = 3 + presetBytes.size + (if (fingerprint != null) 2 else 0)
        val out = ByteArray(header + 4 + payload.size)
        out[0] = COMPACT_MAGIC
        out[1] = flags.toByte()
        out[2] = presetBytes.size.toByte()
        presetBytes.copyInto(out, 3)
        if (fingerprint != null) {
            out[3 + presetBytes.size] = (fingerprint ushr 8).toByte()
            out[4 + presetBytes.size] = fingerprint.toByte()
        }
        out[header] = (crc ushr 24).toByte()
        out[header + 1] = (crc ushr 16).toByte()
        out[header + 2] = (crc ushr 8).toByte()
        out[header + 3] = crc.toByte()
        payload.copyInto(out, header + 4)
        require(out.size <= MAX_COMPRESSED_BYTES) { "Compressed turn packet exceeds $MAX_COMPRESSED_BYTES bytes" }

        // Only ship the compact form if it rebuilds the exact bytes the sender signed.
        val back = decodeCompactFrame(out)
        check(encodeProtoBytes(back).contentEquals(encodeProtoBytes(packet))) { "Compact turn frame did not round-trip" }
        return out
    }

    private fun decodeCompactFrame(framed: ByteArray): TurnPacket {
        require(framed.size in 8..MAX_COMPRESSED_BYTES) { "Malformed or oversized compact turn packet frame" }
        val flags = framed[1].toInt() and 0xFF
        require(flags and (FLAG_DEFLATE or FLAG_DICTIONARY).inv() == 0) { "Unsupported compact turn frame flags" }
        val presetLen = framed[2].toInt() and 0xFF
        require(presetLen >= 1 && framed.size >= 3 + presetLen + 4) { "Malformed compact turn packet frame" }
        val presetId = framed.copyOfRange(3, 3 + presetLen).decodeToString()
        val usesDictionary = flags and FLAG_DEFLATE != 0 && flags and FLAG_DICTIONARY != 0
        require(!usesDictionary || framed.size >= 3 + presetLen + 2 + 4) { "Malformed compact turn packet frame" }
        val sentFingerprint = if (usesDictionary) {
            ((framed[3 + presetLen].toInt() and 0xFF) shl 8) or (framed[4 + presetLen].toInt() and 0xFF)
        } else null
        val o = 3 + presetLen + (if (usesDictionary) 2 else 0)
        val expectedCrc = ((framed[o].toInt() and 0xFF) shl 24) or ((framed[o + 1].toInt() and 0xFF) shl 16) or
            ((framed[o + 2].toInt() and 0xFF) shl 8) or (framed[o + 3].toInt() and 0xFF)
        val payload = framed.copyOfRange(o + 4, framed.size)
        val body = when {
            flags and FLAG_DEFLATE == 0 -> payload.also {
                require(it.size <= MAX_DECOMPRESSED_BYTES) { "Turn packet exceeds the receive limit" }
            }
            usesDictionary -> {
                val dict = dictionaryFor(presetId)
                    ?: throw IllegalArgumentException("This turn is for a game this version doesn't know ($presetId)")
                require(dictionaryFingerprint(dict) == sentFingerprint) {
                    "This turn was made with a different version of the app. Update the app on both devices."
                }
                PureDeflate.inflate(payload, MAX_DECOMPRESSED_BYTES, dict)
            }
            else -> PureDeflate.inflate(payload, MAX_DECOMPRESSED_BYTES)
        }
        require(computeCrc32(body) == expectedCrc) { "Corrupted turn packet (checksum mismatch)" }

        val r = ProtoReader(body)
        var resyncBytes = ByteArray(0)
        var senderRef = ""
        var senderName = ""
        var turnSeq = 0
        var summary = ""
        var signatureHex = ""
        val keys = ArrayList<String>()
        var ruleText: String? = null
        var rulesetCode: String? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            if (tag == 0) break
            when (tag ushr 3) {
                1 -> resyncBytes = r.readBytes()
                2 -> senderRef = r.readString()
                3 -> senderName = r.readString()
                4 -> turnSeq = r.readInt32()
                5 -> summary = r.readString()
                6 -> signatureHex = r.readBytes().also { require(it.size == 64) { "Bad signature length" } }.toHex()
                16 -> signatureHex = r.readString()
                7 -> {
                    require(keys.size < 256) { "Too many keys in turn packet" }
                    keys += r.readBytes().also { require(it.size == 32) { "Bad key length" } }.toHex()
                }
                8 -> ruleText = r.readString()
                9 -> rulesetCode = r.readString()
                else -> r.skipField(tag and 0x7)
            }
        }
        fun deref(id: String): String {
            if (!id.startsWith(KEY_REF)) return id
            val idx = id.substring(1).toIntOrNull() ?: throw IllegalArgumentException("Bad key reference")
            return keys.getOrNull(idx) ?: throw IllegalArgumentException("Bad key reference")
        }
        val msg = TableMessageProtobufCodec.decode(resyncBytes)
        require(msg is TableMessage.ResyncState) { "Turn packet missing valid ResyncState payload" }
        val code = rulesetCode
            ?: ruleText?.let { RULESET_SHARE_PREFIX + Base64Url.encode(it.encodeToByteArray()) }
            ?: throw IllegalArgumentException("Turn packet missing its ruleset")
        val resync = msg.copy(
            presetId = presetId,
            rulesetCode = code,
            seats = msg.seats.map { it.copy(peerId = deref(it.peerId), aiRunnerPeerId = it.aiRunnerPeerId?.let(::deref)) },
            spectators = msg.spectators.map { it.copy(peerId = deref(it.peerId)) }
        )
        return TurnPacket(
            resyncState = resync,
            senderPeerId = deref(senderRef),
            senderName = senderName,
            turnSequence = turnSeq,
            lastActionSummary = summary,
            signatureHex = signatureHex
        )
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
