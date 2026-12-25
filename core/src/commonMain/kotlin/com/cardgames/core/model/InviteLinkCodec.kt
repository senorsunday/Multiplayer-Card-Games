package com.cardgames.core.model

import com.cardgames.core.platform.Base64Url
import com.cardgames.core.protocol.InviteLinkProtobufCodec

/**
 * Structured representation of a shareable deep-link invite (Issues #16, #26):
 * - Compact Protobuf: `mcg://join?pb=<base64url>`
 * - Readable query string: `mcg://join?room=A7K9P2&preset=spades&rules=MCG1:...`
 */
data class InviteLinkPayload(
    val roomCode: String,
    val presetId: String? = null,
    val rulesetCode: String? = null,
    val manualSdp: String? = null
)

/**
 * Pure-Kotlin encoder/decoder for `mcg://join?...` deep links & QR payloads (Issues #16, #26).
 */
object InviteLinkCodec {
    const val SCHEME = "mcg"
    const val HOST = "join"
    private val ROOM_CODE_REGEX = Regex("^[A-Z0-9]{6}$")

    /** Longest preset id / ruleset code [decode] keeps; longer values could not round-trip. */
    const val MAX_PRESET_ID_LENGTH = 64
    const val MAX_RULESET_CODE_LENGTH = 2048

    /** Rejects fields [decode] would alter (control characters, over-length values). */
    private fun requireRoundTrippable(payload: InviteLinkPayload) {
        payload.presetId?.trim()?.let {
            require(it.length <= MAX_PRESET_ID_LENGTH && it.none(Char::isISOControl)) {
                "Preset id must be at most $MAX_PRESET_ID_LENGTH printable characters"
            }
        }
        payload.rulesetCode?.trim()?.let {
            require(it.length <= MAX_RULESET_CODE_LENGTH && it.none(Char::isISOControl)) {
                "Ruleset code must be at most $MAX_RULESET_CODE_LENGTH printable characters"
            }
        }
    }

    private fun requireDecodableLength(uri: String): String {
        require(uri.length <= MAX_URI_LENGTH) { "Invite link exceeds $MAX_URI_LENGTH characters" }
        return uri
    }

    /**
     * Encodes a readable invite link. Throws [IllegalArgumentException] when a field or the whole link
     * exceeds what [decode] accepts, so an invite never silently loses data.
     */
    fun encode(payload: InviteLinkPayload): String {
        val cleanRoom = payload.roomCode.trim().uppercase()
        require(ROOM_CODE_REGEX.matches(cleanRoom)) { "Room code must be 6 alphanumeric characters" }
        requireRoundTrippable(payload)
        val params = mutableListOf("room=$cleanRoom")
        payload.presetId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params += "preset=${percentEncode(it)}"
        }
        payload.rulesetCode?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params += "rules=${percentEncode(it)}"
        }
        payload.manualSdp?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params += "sdp=${percentEncode(it)}"
        }
        return requireDecodableLength("$SCHEME://$HOST?${params.joinToString("&")}")
    }

    /**
     * Encodes [payload] as a compact Protobuf v3 binary payload wrapped in Base64URL (`mcg://join?pb=...`)
     * for smaller QR codes and invite links (Issue #26).
     */
    fun encodeCompact(payload: InviteLinkPayload): String {
        val cleanRoom = payload.roomCode.trim().uppercase()
        require(ROOM_CODE_REGEX.matches(cleanRoom)) { "Room code must be 6 alphanumeric characters" }
        requireRoundTrippable(payload)
        val normalized = payload.copy(
            roomCode = cleanRoom,
            presetId = payload.presetId?.trim()?.takeIf { it.isNotEmpty() },
            rulesetCode = payload.rulesetCode?.trim()?.takeIf { it.isNotEmpty() },
            manualSdp = payload.manualSdp?.trim()?.takeIf { it.isNotEmpty() }
        )
        val protoBytes = InviteLinkProtobufCodec.encode(normalized)
        val b64 = Base64Url.encode(protoBytes)
        return requireDecodableLength("$SCHEME://$HOST?pb=$b64")
    }

    private const val MAX_URI_LENGTH = 16 * 1024
    private const val MAX_QUERY_PARAMS = 16

    fun decode(uri: String): InviteLinkPayload? {
        val trimmed = uri.trim()
        if (trimmed.length > MAX_URI_LENGTH) return null
        val prefix = "$SCHEME://$HOST?"
        if (!trimmed.startsWith(prefix, ignoreCase = true)) return null
        val query = trimmed.substring(prefix.length)
        if (query.isBlank()) return null
        val params = linkedMapOf<String, String>()
        var count = 0
        for (pair in query.split('&')) {
            if (count >= MAX_QUERY_PARAMS) break
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = pair.substring(0, eq).lowercase()
            val v = percentDecode(pair.substring(eq + 1))
            params[k] = v
            count++
        }
        params["pb"]?.takeIf { it.isNotBlank() }?.let { pbB64 ->
            val decoded = runCatching {
                val raw = Base64Url.decode(pbB64)
                InviteLinkProtobufCodec.decode(raw)
            }.getOrNull() ?: return null
            val cleanRoom = decoded.roomCode.trim().uppercase()
            if (!ROOM_CODE_REGEX.matches(cleanRoom)) return null
            return decoded.copy(
                roomCode = cleanRoom,
                presetId = decoded.presetId?.filter { !it.isISOControl() }?.trim()?.take(MAX_PRESET_ID_LENGTH)?.ifBlank { null },
                rulesetCode = decoded.rulesetCode?.filter { !it.isISOControl() }?.trim()?.take(MAX_RULESET_CODE_LENGTH)?.ifBlank { null }
            )
        }
        val room = params["room"]?.trim()?.uppercase() ?: return null
        if (!ROOM_CODE_REGEX.matches(room)) return null
        return InviteLinkPayload(
            roomCode = room,
            presetId = params["preset"]?.filter { !it.isISOControl() }?.trim()?.take(MAX_PRESET_ID_LENGTH)?.ifBlank { null },
            rulesetCode = params["rules"]?.filter { !it.isISOControl() }?.trim()?.take(MAX_RULESET_CODE_LENGTH)?.ifBlank { null },
            manualSdp = params["sdp"]?.takeIf { it.isNotBlank() }
        )
    }

    /** The code in a browser invite (`…/#join=CODE`, `#party=`, `#tv=` or `…/join/#CODE`). */
    private val WEB_LINK_CODE_REGEX = Regex("(?:#(?:join|party|tv)=|/join/?(?:#|\\?c=))([A-Za-z0-9]{4,8})(?![A-Za-z0-9])")

    /** The code in a browser link that joins a table, leaving out the party and TV links only a browser can open. */
    private val WEB_JOIN_REGEX = Regex("(?:#join=|/join/?(?:#|\\?c=))([A-Za-z0-9]{4,8})(?![A-Za-z0-9])")

    /** The browser version's link to room [roomCode], for the site at [siteUrl]. */
    fun webJoinLink(siteUrl: String, roomCode: String): String = "${siteUrl.trimEnd('/')}/#join=${roomCode.trim().uppercase()}"

    /** The room code in a browser link to a table (`…/#join=CODE` or `…/join/#CODE`) in [text], or null. */
    fun roomCodeFromWebLink(text: String): String? =
        if (text.length > MAX_URI_LENGTH) null else WEB_JOIN_REGEX.find(text)?.groupValues?.get(1)?.uppercase()

    /**
     * The room code in an invite either app shares, wherever it stands in [text]: a browser link, or
     * the Android app's `mcg://join` link. Null when there is none, or when the Android invite is for
     * a same-room connection, which has no room anyone can join by code.
     */
    fun roomCodeFromInvite(text: String): String? {
        roomCodeFromWebLink(text)?.let { return it }
        if (JoinInviteCodec.extractCode(text) != null) {
            val invite = runCatching { JoinInviteCodec.decode(text) }.getOrNull() ?: return null
            return invite.roomCode.trim().uppercase()
                .takeIf { invite.channel == JoinInviteCodec.JoinChannel.INTERNET_WEBRTC && ROOM_CODE_REGEX.matches(it) }
        }
        return decode(text)?.roomCode
    }

    /**
     * What a room code field should hold after [typed] was typed or pasted into it: the code out of an
     * invite link, since the app's Copy button copies the link, or else the letters and digits typed.
     */
    fun roomCodeFromInput(typed: String): String {
        if (typed.length <= MAX_URI_LENGTH) {
            WEB_LINK_CODE_REGEX.find(typed)?.let { return it.groupValues[1].uppercase() }
            roomCodeFromInvite(typed)?.let { return it }
            // An Android invite without a room code: its letters aren't one either.
            if (JoinInviteCodec.extractCode(typed) != null) return ""
        }
        return typed.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(MAX_ROOM_CODE_INPUT)
    }

    private const val MAX_ROOM_CODE_INPUT = 8

    private fun percentEncode(value: String): String = buildString(value.length + 8) {
        for (b in value.encodeToByteArray()) {
            val ch = b.toInt() and 0xFF
            val safe = (ch in 'A'.code..'Z'.code) ||
                (ch in 'a'.code..'z'.code) ||
                (ch in '0'.code..'9'.code) ||
                ch == '-'.code || ch == '_'.code || ch == '.'.code || ch == '~'.code
            if (safe) append(ch.toChar())
            else append('%').append(ch.toString(16).uppercase().padStart(2, '0'))
        }
    }

    private fun percentDecode(value: String): String {
        val out = ArrayList<Byte>(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    out += hex.toByte()
                    i += 3
                    continue
                }
            }
            if (c == '+') {
                out += ' '.code.toByte()
            } else if (c.code <= 0x7F) {
                out += c.code.toByte()
            } else if (c.isHighSurrogate() && i + 1 < value.length && value[i + 1].isLowSurrogate()) {
                // Encode a surrogate pair as one code point so literal emoji survive.
                for (b in value.substring(i, i + 2).encodeToByteArray()) out += b
                i += 2
                continue
            } else {
                for (b in c.toString().encodeToByteArray()) out += b
            }
            i++
        }
        return out.toByteArray().decodeToString()
    }
}
