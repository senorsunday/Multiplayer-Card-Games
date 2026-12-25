package com.cardgames.core.protocol

import com.cardgames.core.catalog.GameplayLocalization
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
 * Compact Protobuf + lossless compression + CRC-32 + Ed25519-signed turn codes
 * (`MCGT3:` / `mcg://turn?data=MCGT3:...`), for asynchronous play over any turn-by-turn transport:
 *  - SMS / MMS / RCS / any messaging app (copy-paste or share sheet)
 *  - QR Code turn display & camera scan
 *  - NFC phone-to-phone HCE tap or writable NFC tags
 *  - Ultrasonic / Audible / Narrowband Phone-Call acoustic modem bursts
 *
 * Turn codes always go between the Hub and one Guest. The Hub's code carries a Seat View of the
 * Guest's Seat ([TurnPacket.view]): their hand and what's face up, never the deal seed or other
 * hands. The Guest's reply carries only the moves they made ([TurnPacket.actions]) from the
 * position that view showed; the Hub checks and plays them.
 *
 * Wire format: a small header (preset id, dictionary fingerprint, CRC-32) and the packet's protobuf,
 * DEFLATE-compressed with a preset dictionary made of the game's default ruleset and the words
 * views and moves are made of, which both sides already know. The sender's key and signature are
 * raw bytes. [qrPayload] turns a code into `MCGT3Q:` + Base45, which QR codes store in their denser
 * alphanumeric mode.
 *
 * The Hub's codes are `MCGT3`: their view has message numbers instead of the Hub's sentences
 * ([SeatViewCodec]), which `MCGT2` apps can't show. Replies have no text and stay `MCGT2`, so a Hub
 * of either version can read them. Codes of both kinds are read.
 */
object MessageTurnCodec {

    /** A Hub's turn code. */
    const val PREFIX = "MCGT3:"
    /** A Guest's reply, and turn codes from Hubs older than `MCGT3`. */
    const val REPLY_PREFIX = "MCGT2:"
    /** QR form of an `MCGT3` code: Base45 text, which fits QR alphanumeric mode. */
    const val QR_PREFIX = "MCGT3Q:"
    const val REPLY_QR_PREFIX = "MCGT2Q:"
    const val DEEP_LINK_PREFIX = "mcg://turn?data="
    const val MAX_COMPRESSED_BYTES = 260 * 1024
    const val MAX_ENCODED_CHARS = 360_000
    /** Largest protobuf turn packet [decodeCompressedBytes] will decompress. */
    const val MAX_DECOMPRESSED_BYTES = 256 * 1024
    private val TOKEN_REGEX = Regex("""MCGT[23]:[A-Za-z0-9_-]{8,}""")
    private val QR_TOKEN_REGEX = Regex("""MCGT[23]Q:[0-9A-Z $%*+\-./:]{8,}""")
    private val LINK_TOKEN_REGEX = Regex("""mcg://turn\?data=(MCGT[23]:[A-Za-z0-9_-]{8,})""")
    /** First byte of an `MCGT3` frame. */
    private const val COMPACT_MAGIC: Byte = 0x5D
    /** First byte of an `MCGT2` frame, compressed with [OLD_DICTIONARY_VOCABULARY]. */
    private const val OLD_COMPACT_MAGIC: Byte = 0x5C
    private const val FLAG_DEFLATE = 1
    private const val FLAG_DICTIONARY = 2

    /**
     * One turn code. From the Hub, [view] is the Seat View of [seatIndex] at [position] moves into
     * Deal [dealNumber]. From a Guest, [actions] are the moves [seatIndex] made from that position.
     */
    class TurnPacket(
        val matchId: String,
        val presetId: String,
        val dealNumber: Int,
        val position: Int,
        val seatIndex: Int,
        val view: ByteArray? = null,
        val actions: List<String> = emptyList(),
        val senderPeerId: String,
        val senderName: String,
        val turnSequence: Int,
        val lastActionSummary: String = "",
        val signatureHex: String = ""
    ) {
        /** A Guest's reply (moves for the Hub), as opposed to the Hub's view for a Guest. */
        val isReply: Boolean get() = view == null

        /** The Seat View this code carries, as a [TableMessage.SeatView]. */
        fun seatView(): TableMessage.SeatView? =
            view?.let { TableMessage.SeatView(matchId, seatIndex, dealNumber, position, it) }

        fun verifySignature(): Boolean {
            if (signatureHex.isBlank() || senderPeerId.isBlank()) return false
            return runCatching {
                Ed25519.verify(canonicalUnsignedBytes(this), signatureHex.hexToBytes(), senderPeerId.hexToBytes())
            }.getOrDefault(false)
        }

        fun copy(
            matchId: String = this.matchId,
            presetId: String = this.presetId,
            dealNumber: Int = this.dealNumber,
            position: Int = this.position,
            seatIndex: Int = this.seatIndex,
            view: ByteArray? = this.view,
            actions: List<String> = this.actions,
            senderPeerId: String = this.senderPeerId,
            senderName: String = this.senderName,
            turnSequence: Int = this.turnSequence,
            lastActionSummary: String = this.lastActionSummary,
            signatureHex: String = this.signatureHex
        ): TurnPacket = TurnPacket(
            matchId, presetId, dealNumber, position, seatIndex, view, actions,
            senderPeerId, senderName, turnSequence, lastActionSummary, signatureHex
        )

        override fun equals(other: Any?): Boolean {
            if (other !is TurnPacket) return false
            val sameView = if (view == null) other.view == null else other.view != null && view.contentEquals(other.view)
            return sameView && matchId == other.matchId && presetId == other.presetId &&
                dealNumber == other.dealNumber && position == other.position && seatIndex == other.seatIndex &&
                actions == other.actions && senderPeerId == other.senderPeerId && senderName == other.senderName &&
                turnSequence == other.turnSequence && lastActionSummary == other.lastActionSummary &&
                signatureHex == other.signatureHex
        }

        override fun hashCode(): Int = ((matchId.hashCode() * 31 + dealNumber) * 31 + position) * 31 + seatIndex

        override fun toString(): String = "TurnPacket(match=$matchId, deal=$dealNumber, position=$position, seat=$seatIndex, " +
            (if (view != null) "view of ${view.size} bytes" else "actions=$actions") + ", from=$senderName)"
    }

    fun buildDeepLink(code: String): String = "$DEEP_LINK_PREFIX${code.trim()}"

    /** Whether [text] has something that looks like a turn code in it, of any version read here. */
    fun mentionsCode(text: String): Boolean =
        listOf(PREFIX, REPLY_PREFIX, QR_PREFIX, REPLY_QR_PREFIX).any { it in text }

    /** The text form of a [frame] made by [encodeCompressedBytes], such as one received by sound. */
    fun codeOf(frame: ByteArray): String =
        (if (frame.firstOrNull() == OLD_COMPACT_MAGIC) REPLY_PREFIX else PREFIX) + Base64Url.encode(frame)

    /** Finds a turn code (`MCGT3:`, a reply's `MCGT2:`, or the QR form of either) in pasted text, a link or a scan. */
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
        val prefix = token.substringBefore(':') + ":"
        val payload = token.removePrefix(prefix)
        // Base45 decodes in independent 3-character groups, so decode the payload once and take each
        // candidate's bytes as a prefix of that. Every candidate shares the first byte, so a payload
        // without the frame's magic byte is rejected at once, and the full decodes are capped: a
        // real code has a few dozen spaces at most, and text built to have thousands can't stall us.
        val groups = ArrayList<Byte>(payload.length / 3 * 2 + 1)
        var whole = 0
        while (whole + 3 <= payload.length) {
            val pair = runCatching { Base45.decode(payload.substring(whole, whole + 3)) }.getOrNull() ?: break
            pair.forEach { groups += it }
            whole += 3
        }
        fun bytesFor(cut: Int): ByteArray? {
            if (cut % 3 == 1 || cut > whole + 2) return null
            val full = (cut / 3) * 2
            if (cut % 3 == 0) return if (cut <= whole) ByteArray(full) { groups[it] } else null
            if (cut - 2 > whole) return null
            val last = runCatching { Base45.decode(payload.substring(cut - 2, cut)) }.getOrNull() ?: return null
            return ByteArray(full + 1) { if (it < full) groups[it] else last[0] }
        }
        if (groups.isEmpty() || groups[0] != COMPACT_MAGIC && groups[0] != OLD_COMPACT_MAGIC) return null
        val cuts = payload.indices.filter { it >= 8 && payload[it] == ' ' } + payload.length
        var budget = MAX_FRAME_BOUNDARY_WORK_BYTES
        for (cut in cuts) {
            val bytes = bytesFor(cut) ?: continue
            budget -= bytes.size
            if (budget < 0) return null
            if (runCatching { decodeCompressedBytes(bytes) }.isSuccess) return prefix + payload.substring(0, cut)
        }
        return null
    }

    /**
     * Total candidate bytes [qrTokenAtFrameBoundary] decodes before giving up. A whole QR code holds
     * under 3 KB, so this covers one with thousands of spaces, while text built to have many more
     * spaces in a huge paste still can't stall the decoder.
     */
    private const val MAX_FRAME_BOUNDARY_WORK_BYTES = 16 * 1024 * 1024

    /**
     * What to put in a QR code for [text]: a turn code (bare or inside a link or message)
     * becomes `MCGT3Q:` or `MCGT2Q:` + Base45, about 23% denser in a QR code. Anything else is returned as is.
     */
    fun qrPayload(text: String): String {
        // Same link-first choice as [extractCode], so a code-like player name can't take the QR's place.
        val code = LINK_TOKEN_REGEX.find(text)?.groupValues?.get(1)
            ?: TOKEN_REGEX.find(text)?.value
            ?: return text
        val bytes = runCatching { Base64Url.decode(code.substringAfter(':')) }.getOrNull() ?: return text
        return (if (code.startsWith(REPLY_PREFIX)) REPLY_QR_PREFIX else QR_PREFIX) + Base45.encode(bytes)
    }

    /** The Hub's turn code for a Guest: [view] of their Seat, signed with [profile]'s key. */
    fun createViewPacket(
        view: TableMessage.SeatView,
        presetId: String,
        profile: PlayerProfile,
        turnSequence: Int,
        lastActionSummary: String = ""
    ): TurnPacket = sign(
        TurnPacket(
            matchId = view.matchId,
            presetId = presetId,
            dealNumber = view.dealNumber,
            position = view.position,
            seatIndex = view.seatIndex,
            view = view.view,
            senderPeerId = profile.publicKeyHex,
            senderName = profile.displayName,
            turnSequence = turnSequence,
            lastActionSummary = lastActionSummary
        ),
        profile
    )

    /** A Guest's reply: the [actions] [seatIndex] made from [position] moves into Deal [dealNumber]. */
    fun createReplyPacket(
        matchId: String,
        presetId: String,
        dealNumber: Int,
        position: Int,
        seatIndex: Int,
        actions: List<String>,
        profile: PlayerProfile,
        turnSequence: Int,
        lastActionSummary: String = ""
    ): TurnPacket {
        require(actions.isNotEmpty()) { "A reply needs at least one move" }
        require(actions.size <= TableMessageProtobufCodec.MAX_PROTO_ACTIONS) { "Too many moves in one turn" }
        return sign(
            TurnPacket(
                matchId = matchId,
                presetId = presetId,
                dealNumber = dealNumber,
                position = position,
                seatIndex = seatIndex,
                actions = actions,
                senderPeerId = profile.publicKeyHex,
                senderName = profile.displayName,
                turnSequence = turnSequence,
                lastActionSummary = lastActionSummary
            ),
            profile
        )
    }

    /**
     * Signs [unsigned] with [profile]'s Ed25519 seed. Throws [IllegalStateException] when the profile
     * has an Ed25519 public key but its seed can't produce a signature that verifies (receivers would
     * reject the packet), so callers never offer one.
     */
    private fun sign(unsigned: TurnPacket, profile: PlayerProfile): TurnPacket {
        val sig = runCatching {
            val seed = profile.privateKeyHex.hexToBytes()
            try {
                Ed25519.sign(canonicalUnsignedBytes(unsigned), seed).toHex()
            } finally {
                seed.fill(0)
            }
        }.getOrDefault("")
        val packet = unsigned.copy(signatureHex = sig)
        val hasEd25519Key = isKeyHex(profile.publicKeyHex.lowercase(), 32)
        check(!hasEd25519Key || packet.verifySignature()) {
            "Cannot sign turn: the stored identity key is unusable"
        }
        return packet
    }

    /** Encodes [packet] into compact binary bytes (ideal for ultrasonic acoustic & NFC). */
    fun encodeCompressedBytes(packet: TurnPacket): ByteArray = encodeCompactFrame(packet, old = packet.isReply)

    /** [packet] as apps from before `MCGT3` sent it, to test that it can still be read. */
    internal fun encodeOldCompressedBytes(packet: TurnPacket): ByteArray = encodeCompactFrame(packet, old = true)

    /** Decodes binary bytes produced by [encodeCompressedBytes]. */
    fun decodeCompressedBytes(framed: ByteArray): TurnPacket {
        require(framed.isNotEmpty() && (framed[0] == COMPACT_MAGIC || framed[0] == OLD_COMPACT_MAGIC)) { "Malformed or unsupported turn packet frame" }
        return decodeCompactFrame(framed)
    }

    /** Throws [IllegalArgumentException] when the code would exceed the limits [decode] enforces. */
    fun encode(packet: TurnPacket): String {
        val code = codeOf(encodeCompressedBytes(packet))
        require(code.length <= MAX_ENCODED_CHARS) { "Turn code exceeds $MAX_ENCODED_CHARS characters" }
        return code
    }

    fun decode(rawInput: String): TurnPacket {
        require(rawInput.length <= MAX_ENCODED_CHARS) { "Turn packet input exceeds maximum allowed length" }
        val token = extractCode(rawInput.trim())
            ?: throw IllegalArgumentException("Missing $PREFIX turn code")
        val payload = token.substringAfter(':')
        val framed = if (token.substringBefore(':').endsWith("Q")) Base45.decode(payload) else Base64Url.decode(payload)
        return decodeCompressedBytes(framed)
    }

    /**
     * Formats a clean, human-readable SMS / MMS / RCS / messenger turn handoff message
     * containing both a deep link (`mcg://turn?data=MCGT3:...`) and summary context, in the sender's language [localeTag].
     */
    fun formatShareMessage(
        gameName: String,
        packet: TurnPacket,
        nextPlayerName: String? = null,
        localeTag: String = "en"
    ): String {
        val code = encode(packet)
        val link = buildDeepLink(code)
        val summary = packet.lastActionSummary.takeIf { it.isNotBlank() }?.let { " • ${GameplayLocalization.status(it, localeTag)}" }.orEmpty()
        val nextLine = nextPlayerName?.takeIf { it.isNotBlank() }
            ?.let { "${GameplayLocalization.app("upNextFormat", localeTag, it)}\n" }.orEmpty()
        return buildString {
            append("🃏 ${GameplayLocalization.app("dealFormat", localeTag, gameName, packet.dealNumber)}$summary\n")
            append(nextLine)
            append(GameplayLocalization.app("tapToPlayFormat", localeTag, link))
        }
    }

    // ---------------------------------------------------------------- compact frame

    /**
     * Words every turn packet is made of. Back-references into this text cost a few bits, so
     * the first move, Player name or field name in a packet is nearly free.
     */
    private const val DICTIONARY_VOCABULARY =
        "PLAY:0:PLAY:1:PLAY:2:PLAY:3:ACT:0:ACT:1:ACT:2:ACT:3:NEXT_DEAL:PASS,CALL,CHECK,RAISE,FOLD,BET,DRAW,KNOCK,STAND,HIT," +
            "HEARTSDIAMONDSCLUBSSPADES played Finish your choice: Your turn: Player Bot seat-0seat-1seat-2seat-3mcg-french-52"

    /** What `MCGT2` codes use. It must stay as it is, or those codes can't be read. */
    private const val OLD_DICTIONARY_VOCABULARY =
        "PLAY:0:PLAY:1:PLAY:2:PLAY:3:ACT:0:ACT:1:ACT:2:ACT:3:NEXT_DEAL:PASS,CALL,CHECK,RAISE,FOLD,BET,DRAW,KNOCK,STAND,HIT," +
            "Your turn: Player played seat-1seat-2seat-3turn-seat-mcg-" +
            "french-52HEARTSDIAMONDSCLUBSSPADES of Hearts of Diamonds of Clubs of Spades" +
            "Ace King Queen Jack 10 9 8 7 6 5 4 3 2 Deal # started  played  won the trick Bot "

    private val registry by lazy { DefaultFamilyRegistry.create() }
    private val dictionaryCache = HashMap<Pair<String, Boolean>, ByteArray>()

    /**
     * Frames carry a short fingerprint of their preset dictionary. The dictionaries come from each
     * game's default ruleset, so two different builds can disagree; the receiver then reports a
     * version mismatch instead of garbled moves.
     */
    private fun dictionaryFingerprint(dict: ByteArray): Int = computeCrc32(dict) and 0xFFFF

    /** Preset dictionary for [presetId]: the move vocabulary plus that game's default ruleset text. */
    private fun dictionaryFor(presetId: String, old: Boolean): ByteArray? {
        dictionaryCache[presetId to old]?.let { return it }
        val preset = registry.getPreset(presetId) ?: return null
        val words = if (old) OLD_DICTIONARY_VOCABULARY else DICTIONARY_VOCABULARY
        val dict = (words + RulesetCodec.encodeCanonical(preset.defaultRuleset)).encodeToByteArray()
        val trimmed = if (dict.size > PureDeflate.MAX_DICTIONARY_BYTES) {
            dict.copyOfRange(dict.size - PureDeflate.MAX_DICTIONARY_BYTES, dict.size)
        } else dict
        dictionaryCache[presetId to old] = trimmed
        return trimmed
    }

    private fun isKeyHex(s: String, bytes: Int): Boolean =
        s.length == bytes * 2 && s.all { it in '0'..'9' || it in 'a'..'f' }

    /** The packet's fields without its signature. [senderKey] writes the sender's key. */
    private fun ProtoWriter.writeUnsigned(p: TurnPacket, senderKey: ProtoWriter.() -> Unit) {
        writeString(1, p.matchId, writeDefault = true)
        writeInt32(2, p.dealNumber)
        writeInt32(3, p.position)
        writeSInt32(4, p.seatIndex, writeDefault = true)
        p.view?.let { writeBytes(5, it, writeDefault = true) }
        for (a in p.actions) writeString(6, a, writeDefault = true)
        senderKey()
        writeString(11, p.senderName)
        writeInt32(12, p.turnSequence)
        writeString(13, p.lastActionSummary)
    }

    /** What the sender signs: every field but the signature, the preset id included. */
    private fun canonicalUnsignedBytes(p: TurnPacket): ByteArray = ProtoWriter().apply {
        writeString(15, p.presetId, writeDefault = true)
        writeUnsigned(p) { writeString(10, p.senderPeerId) }
    }.toByteArray()

    private fun encodeCompactFrame(packet: TurnPacket, old: Boolean): ByteArray {
        val presetBytes = packet.presetId.encodeToByteArray()
        require(presetBytes.size in 1..255) { "Preset id out of range for the compact frame" }
        val w = ProtoWriter()
        w.writeUnsigned(packet) {
            if (isKeyHex(packet.senderPeerId, 32)) writeBytes(14, packet.senderPeerId.hexToBytes(), writeDefault = true)
            else writeString(10, packet.senderPeerId)
        }
        if (isKeyHex(packet.signatureHex, 64)) {
            w.writeBytes(16, packet.signatureHex.hexToBytes(), writeDefault = true)
        } else {
            w.writeString(17, packet.signatureHex)
        }
        val body = w.toByteArray()
        require(body.size <= MAX_DECOMPRESSED_BYTES) {
            "Turn packet (${body.size} bytes) exceeds the $MAX_DECOMPRESSED_BYTES-byte receive limit"
        }

        val dict = dictionaryFor(packet.presetId, old)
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
        out[0] = if (old) OLD_COMPACT_MAGIC else COMPACT_MAGIC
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
        // Only ship the compact form if it rebuilds the exact packet the sender signed.
        check(decodeCompactFrame(out) == packet) { "Compact turn frame did not round-trip" }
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
                val dict = dictionaryFor(presetId, old = framed[0] == OLD_COMPACT_MAGIC)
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
        var matchId = ""
        var deal = 0
        var position = 0
        var seat = 0
        var view: ByteArray? = null
        val actions = ArrayList<String>()
        var sender = ""
        var senderName = ""
        var turnSeq = 0
        var summary = ""
        var signatureHex = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            if (tag == 0) break
            when (tag ushr 3) {
                1 -> matchId = r.readString()
                2 -> deal = r.readInt32()
                3 -> position = r.readInt32()
                4 -> seat = r.readSInt32()
                5 -> view = r.readBytes()
                6 -> {
                    require(actions.size < TableMessageProtobufCodec.MAX_PROTO_ACTIONS) { "Too many moves in one turn" }
                    actions += r.readString()
                }
                10 -> sender = r.readString()
                14 -> sender = r.readBytes().also { require(it.size == 32) { "Bad key length" } }.toHex()
                11 -> senderName = r.readString()
                12 -> turnSeq = r.readInt32()
                13 -> summary = r.readString()
                16 -> signatureHex = r.readBytes().also { require(it.size == 64) { "Bad signature length" } }.toHex()
                17 -> signatureHex = r.readString()
                else -> r.skipField(tag and 0x7)
            }
        }
        require(matchId.isNotEmpty()) { "Turn packet names no Match" }
        require((view == null) != actions.isEmpty()) { "Turn packet must carry either a view or moves" }
        return TurnPacket(
            matchId = matchId,
            presetId = presetId,
            dealNumber = deal,
            position = position,
            seatIndex = seat,
            view = view,
            actions = actions,
            senderPeerId = sender,
            senderName = senderName,
            turnSequence = turnSeq,
            lastActionSummary = summary,
            signatureHex = signatureHex
        )
    }

    private fun computeCrc32(data: ByteArray): Int {
        val crc = CRC32()
        crc.update(data)
        return crc.value.toInt()
    }
}
