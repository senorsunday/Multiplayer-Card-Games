package com.cardgames.web.net

import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.protocol.TableMessage

/** Callbacks a link reports to the table session. */
interface LinkListener {
    fun onPeerConnected(link: PeerLink, peerId: String)
    fun onPeerDisconnected(link: PeerLink, peerId: String)
    fun onMessage(link: PeerLink, peerId: String, message: TableMessage)
    fun onStatus(link: PeerLink, status: String) {}
}

/** One live transport this browser holds (the relay socket, a WebRTC data channel, or a Bluetooth connection). */
interface PeerLink {
    val kind: ConnectionKind
    val linkId: String

    /** What a guest reads when the host can't be reached any more. */
    val lostNotice: String
        get() = "Lost the connection to the host. Your Seat is held for a minute; rejoin with the same invite."

    /** What leaving the table means for a guest. */
    val leavingNotice: String
        get() = "The game goes on without you. You'd need a new invite from the host to come back."
    fun connectedPeers(): Set<String>
    fun send(peerId: String, message: TableMessage)
    fun close()
}

/** Tiny JSON helpers: messages are small, so parsing each lookup in JS is fine. */
internal object JsonText {
    fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    fun obj(vararg pairs: Pair<String, Any?>): String = pairs.filter { it.second != null }.joinToString(",", "{", "}") { (k, v) ->
        quote(k) + ":" + when (v) {
            is String -> if (v.startsWith(RAW)) v.removePrefix(RAW) else quote(v)
            is Number, is Boolean -> v.toString()
            else -> quote(v.toString())
        }
    }

    /** Marks a value that is already JSON (an embedded object). */
    fun raw(json: String): String = RAW + json

    private const val RAW = "\u0000raw:"

    fun string(json: String, path: String): String? = jsonGetString(json, path)

    fun int(json: String, path: String): Int? = jsonGetString(json, path)?.toDoubleOrNull()?.toInt()

    fun bool(json: String, path: String): Boolean = jsonGetString(json, path) == "true"

    fun strings(json: String, path: String): List<String> =
        jsonGetArray(json, path)?.split('\u0001')?.filter { it.isNotEmpty() } ?: emptyList()

    /** Re-serialises the object at [path] (for forwarding a nested payload). */
    fun objectAt(json: String, path: String): String? = jsonGetObject(json, path)
}

@JsFun(
    """(text, path) => {
        try { let v = JSON.parse(text); for (const k of path.split('.')) { if (v == null) return null; v = v[k]; }
              return v == null ? null : (typeof v === 'object' ? JSON.stringify(v) : String(v)); } catch (e) { return null; }
    }"""
)
private external fun jsonGetString(text: String, path: String): String?

@JsFun(
    """(text, path) => {
        try { let v = JSON.parse(text); for (const k of path.split('.')) { if (v == null) return null; v = v[k]; }
              return Array.isArray(v) ? v.map(String).join('\u0001') : null; } catch (e) { return null; }
    }"""
)
private external fun jsonGetArray(text: String, path: String): String?

@JsFun(
    """(text, path) => {
        try { let v = JSON.parse(text); for (const k of path.split('.')) { if (v == null) return null; v = v[k]; }
              return (v && typeof v === 'object') ? JSON.stringify(v) : null; } catch (e) { return null; }
    }"""
)
private external fun jsonGetObject(text: String, path: String): String?
