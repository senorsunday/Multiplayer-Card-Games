package com.cardgames.web.net

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.crypto.hexToBytes
import com.cardgames.core.crypto.toHex
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.platform.Base64Url
import com.cardgames.core.platform.Digests
import com.cardgames.core.protocol.HostHandoffAuth
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import com.cardgames.web.Browser

/**
 * Room-code play through the Ephemeral Relay (the Go signaling server), speaking the same
 * protocol as the Android `RemoteRelayTransport`: Ed25519-signed ephemeral ECDH P-256 key
 * exchange, AES-256-GCM frames bound to sender, recipient and message id, 24 KiB fragments.
 * The browser Hub always opens a "star" room, so guests talk only to the Hub (docs/adr/0001).
 */
class RelayLink(
    private val url: String,
    private val profile: PlayerProfile,
    private val listener: LinkListener
) : PeerLink {
    override val kind = ConnectionKind.RELAY_ROOM_CODE
    override val linkId = "relay"

    private val localPeerId = profile.publicKeyHex
    private var socketId: String? = null
    private var keyPairId = ""
    private var localPub = ""
    private var supportsRelayType = false
    private var closed = false

    var roomCode: String = ""
        private set
    var hostPeerId: String = ""
        private set
    private var topology = "star"
    /** How many times the room has changed Host, as far as this guest knows. */
    private var hostTerm = 0
    /** Everyone else in the room, whether or not a secure channel to them is ready. */
    private val members = HashSet<String>()
    /** Set once the Host sends a table: from then on the Match waits for its Hub. */
    private var matchStarted = false

    private val peerKeys = HashMap<String, String>()
    private val peerPubs = HashMap<String, String>()
    private val sentKx = HashSet<String>()
    private val connected = LinkedHashSet<String>()
    private val pendingOutbound = HashMap<String, MutableList<ByteArray>>()
    private val sendQueues = HashMap<String, ArrayDeque<ByteArray>>()
    private val sendBusy = HashSet<String>()
    private val recvQueues = HashMap<String, ArrayDeque<Pair<Int, String>>>()
    private val recvBusy = HashSet<String>()
    private val seenIds = HashMap<String, MutableSet<Int>>()
    private val highestId = HashMap<String, Int>()
    /** Fragments of messages still arriving, by "peer:msgId", with when they started and their size so far. */
    /** Bumped when the socket drops, or (per peer) when a peer leaves: a key derived before then is stale. */
    private var socketEpoch = 0
    private val peerEpoch = HashMap<String, Int>()

    private class Pending(val from: String, val parts: Array<String?>, val startedMs: Double) { var bytes = 0 }
    private val chunkBuffers = HashMap<String, Pending>()
    /**
     * Peers whose signed key exchange checked out and whose key is still being derived, with the data
     * that arrived before the key: a few frames, kept briefly, then replayed. Only the latest
     * derivation for a peer settles it, so a stale one finishing after a rejoin drops nothing.
     */
    private val deriving = com.cardgames.core.protocol.PendingKeyDerivations<String>(MAX_EARLY_FRAMES, EARLY_DATA_TTL_MS)
    /** Whether the relay admitted us to a room (created or joined), as opposed to just asking. */
    private var admitted = false
    private val safetyCodes = HashMap<String, String>()
    private var nextMsgId = 1

    /** What this browser needs to take back a room it opened, after its connection drops. */
    class RoomClaim(val roomCode: String, val token: String)

    /** Set once this link has opened a room (or taken one back). */
    var claim: RoomClaim? = null
        private set

    val isOpen: Boolean get() = socketId != null && !closed

    fun safetyCodeFor(peerId: String): String? = safetyCodes[peerId]

    override fun connectedPeers(): Set<String> = connected.toSet()

    /**
     * Opens a new star room; [onRoom] gets the 6-character code. With [reclaim], takes back the room this
     * browser opened before its connection dropped instead, so everyone in it stays; that fails if the
     * relay has closed the room ([isRoomGone]).
     */
    fun host(maxPeers: Int, onRoom: (String) -> Unit, onError: (String) -> Unit, reclaim: RoomClaim? = null) {
        admitted = false
        claim = reclaim
        open(onError) {
            if (reclaim != null) {
                roomCode = reclaim.roomCode
                send(JsonText.obj("type" to "join_room", "room" to reclaim.roomCode, "peerId" to localPeerId, "hostToken" to reclaim.token))
            } else {
                send(JsonText.obj("type" to "create_room", "peerId" to localPeerId, "topology" to "star", "maxPeers" to maxPeers.coerceIn(2, 32)))
            }
        }
        roomReady = { code -> onRoom(code) }
    }

    fun join(code: String, onJoined: (String) -> Unit, onError: (String) -> Unit) {
        roomCode = code.trim().uppercase()
        admitted = false
        open(onError) {
            send(JsonText.obj("type" to "join_room", "room" to roomCode, "peerId" to localPeerId))
        }
        roomReady = { c -> onJoined(c) }
    }

    private var roomReady: (String) -> Unit = {}

    private fun open(onError: (String) -> Unit, onOpen: () -> Unit) {
        if (!url.startsWith("wss://") && !url.startsWith("ws://localhost") && !url.startsWith("ws://127.0.0.1")) {
            onError("The relay address must start with wss://")
            return
        }
        newKeyPair { id, pub ->
            // Closed while the key was being made: release it and don't open a socket.
            if (closed) {
                if (id.isNotEmpty()) forgetKey(id)
                return@newKeyPair
            }
            if (id.isEmpty()) {
                onError("This browser can't create encryption keys (WebCrypto unavailable)")
                return@newKeyPair
            }
            keyPairId = id
            localPub = pub
            socketId = socketOpen(
                url,
                { onOpen() },
                { text -> onText(text, onError) },
                { code -> onSocketClosed(code, onError) }
            )
        }
    }

    private fun send(json: String): Boolean = socketId?.let { socketSend(it, json) } ?: false

    private fun onSocketClosed(code: Int, onError: (String) -> Unit) {
        socketId = null
        val lost = connected.toList()
        connected.clear()
        socketEpoch++
        peerKeys.values.forEach { forgetKey(it) }
        peerKeys.clear()
        peerPubs.clear(); sentKx.clear()
        // The link's own key pair belonged to that socket's session; a new one is made on reopening.
        if (keyPairId.isNotEmpty()) forgetKey(keyPairId)
        keyPairId = ""
        chunkBuffers.clear()
        members.clear()
        for (p in lost) if (speaksForTable(p)) listener.onPeerDisconnected(this, p)
        if (!closed) {
            onError(if (code == 0) "Couldn't reach the relay" else "Relay connection closed ($code)")
            listener.onStatus(this, "Relay disconnected")
        }
    }

    private fun onText(text: String, onError: (String) -> Unit) {
        when (JsonText.string(text, "type")) {
            "room_created", "room_joined" -> {
                admitted = true
                supportsRelayType = "relay" in JsonText.strings(text, "capabilities")
                roomCode = JsonText.string(text, "room").orEmpty()
                hostPeerId = JsonText.string(text, "hostId") ?: localPeerId
                topology = JsonText.string(text, "topology") ?: "mesh"
                JsonText.string(text, "hostToken")?.takeIf { it.isNotBlank() }?.let { claim = RoomClaim(roomCode, it) }
                val peers = JsonText.strings(text, "peers")
                members += peers - localPeerId
                roomReady(roomCode)
                listener.onStatus(this, "Room $roomCode open")
                val targets = if (topology == "star") listOf(hostPeerId) else peers
                for (p in targets) if (p.isNotBlank() && p != localPeerId) initiateKeyExchange(p)
            }
            "peer_joined" -> {
                val joined = JsonText.string(text, "peerId").orEmpty()
                if (joined.isNotBlank() && joined != localPeerId) members += joined
                if (joined.isNotBlank() && joined != localPeerId &&
                    (topology != "star" || localPeerId == hostPeerId || joined == hostPeerId)
                ) initiateKeyExchange(joined)
            }
            // The relay moved a star room's host seat: guests can reach only the new Host now.
            "host_changed" -> {
                val host = JsonText.string(text, "hostId").orEmpty()
                members += JsonText.strings(text, "peers") - localPeerId
                if (topology == "star" && host.isNotBlank() && host != localPeerId) {
                    // During a Match the relay's word isn't enough: open the channel, then wait for the Hub's signed handoff.
                    if (!matchStarted) followHost(host, hostTerm) else if (host !in connected) initiateKeyExchange(host)
                }
            }
            "peer_left" -> {
                val left = JsonText.string(text, "peerId").orEmpty()
                members -= left
                peerEpoch[left] = (peerEpoch[left] ?: 0) + 1
                peerKeys.remove(left)?.let { forgetKey(it) }; peerPubs.remove(left); sentKx.remove(left)
                dropFragmentsFrom(left)
                seenIds.remove(left); highestId.remove(left); safetyCodes.remove(left)
                recvQueues.remove(left); recvBusy -= left
                deriving.forget(left)
                if (connected.remove(left) && speaksForTable(left)) listener.onPeerDisconnected(this, left)
            }
            "relay", "ice" -> {
                val from = JsonText.string(text, "peerId").orEmpty()
                if (from.isBlank() || from == localPeerId) return
                val payload = JsonText.objectAt(text, "payload") ?: return
                if (!JsonText.bool(payload, "mcg_relay")) return
                when (JsonText.string(payload, "k")) {
                    "kx" -> onKeyExchange(from, payload)
                    "d" -> onData(from, payload)
                }
            }
            "error" -> {
                val message = JsonText.string(text, "error") ?: "Relay error"
                // Before the relay admits us, an error (room not found, full) ends the attempt: close the
                // socket and keys, so a later timeout can't replace this error. Once in, errors are recoverable.
                if (!admitted) close()
                onError(message)
            }
        }
    }

    private fun transcript(sender: String, target: String, pub: String): ByteArray =
        "MCG-KX-V1|$roomCode|$sender|$target|$pub".encodeToByteArray()

    private fun initiateKeyExchange(remote: String) {
        sentKx += remote
        val sig = runCatching { Ed25519.sign(transcript(localPeerId, remote, localPub), profile.privateKeyHex.hexToBytes()).toHex() }.getOrNull()
        val payload = JsonText.obj("mcg_relay" to true, "k" to "kx", "pub" to localPub, "sig" to sig)
        sendEnvelope(remote, payload)
    }

    private fun sendEnvelope(target: String, payloadJson: String): Boolean =
        send(JsonText.obj("type" to if (supportsRelayType) "relay" else "ice", "target" to target, "payload" to JsonText.raw(payloadJson)))

    private fun onKeyExchange(from: String, payload: String) {
        val remotePub = JsonText.string(payload, "pub")?.trim().orEmpty()
        if (remotePub.isBlank() || remotePub.length > 512 || remotePub == localPub) return
        val sig = JsonText.string(payload, "sig")?.trim().orEmpty()
        // Peer ids are Ed25519 public keys, so every key exchange must be signed by its sender.
        val verified = from.length == 64 && sig.length == 128 && runCatching {
            Ed25519.verify(transcript(from, localPeerId, remotePub), sig.hexToBytes(), from.hexToBytes())
        }.getOrDefault(false)
        if (!verified) return
        if (peerPubs[from] == remotePub && peerKeys[from] != null) {
            if (from !in sentKx) initiateKeyExchange(from)
            return
        }
        val epoch = socketEpoch
        val peerAt = peerEpoch[from]
        val generation = deriving.start(from)
        derive(keyPairId, remotePub, localPeerId, from) { keyId ->
            // Null: a newer derivation for this peer started (it left and came back); that one settles.
            val held = deriving.finish(from, generation, Browser.nowMs().toDouble())
            if (keyId.isEmpty()) return@derive
            // Superseded, closed, the socket dropped, or the peer left while deriving: this key is no longer wanted.
            if (held == null || closed || epoch != socketEpoch || peerAt != peerEpoch[from]) {
                forgetKey(keyId)
                return@derive
            }
            // Operations already running hold the old key themselves, so it can go now.
            peerKeys.put(from, keyId)?.takeIf { it != keyId }?.let { forgetKey(it) }
            peerPubs[from] = remotePub
            seenIds.remove(from); highestId.remove(from)
            safetyCodes[from] = safetyCode(localPeerId, localPub, from, remotePub)
            if (from !in sentKx) initiateKeyExchange(from)
            if (connected.add(from) && speaksForTable(from)) listener.onPeerConnected(this, from)
            pendingOutbound.remove(from)?.forEach { enqueueSend(from, it) }
            // Frames that beat the key here (the peer finished deriving first) are authenticated now.
            held.forEach { onData(from, it) }
        }
    }

    private fun onData(from: String, payload: String) {
        if (peerKeys[from] == null) {
            // Its greeting may arrive before our key is ready: hold a few frames, only for a peer whose
            // signed exchange already verified, and drop them if the key never comes or the peer leaves.
            if (payload.length <= 64 * 1024) deriving.hold(from, payload, Browser.nowMs().toDouble())
            return
        }
        val msgId = JsonText.int(payload, "id") ?: return
        val idx = JsonText.int(payload, "i") ?: 0
        val total = JsonText.int(payload, "n") ?: 1
        val b = JsonText.string(payload, "b") ?: return
        if (msgId < 0 || total !in 1..MAX_FRAGMENTS || idx !in 0 until total || b.length > 48 * 1024) return
        if (isReplay(from, msgId)) return
        val full = if (total == 1) b else {
            val key = "$from:$msgId"
            expireFragments()
            val pending = chunkBuffers[key] ?: run {
                // Bound what a peer can leave half-sent: a few messages each, and a total for the link.
                if (chunkBuffers.values.count { it.from == from } >= MAX_PENDING_PER_PEER) return
                // Expiry also runs on a timer, so a message nobody finishes doesn't wait for more traffic.
                later(FRAGMENT_TTL_MS.toInt() + 1_000) { if (!closed) expireFragments() }
                Pending(from, arrayOfNulls(total), Browser.nowMs().toDouble()).also { chunkBuffers[key] = it }
            }
            val parts = pending.parts
            if (parts.size != total || parts[idx] != null) return
            if (chunkBuffers.values.sumOf { it.bytes } + b.length > MAX_PENDING_BYTES) {
                chunkBuffers.remove(key)
                return
            }
            parts[idx] = b
            pending.bytes += b.length
            if (parts.any { it == null }) return
            chunkBuffers.remove(key)
            // A part that isn't valid Base64 drops the whole message instead of throwing from the callback.
            val bytes = runCatching { parts.fold(ByteArray(0)) { acc, part -> acc + Base64Url.decode(part!!) } }.getOrNull() ?: return
            Base64Url.encode(bytes)
        }
        recvQueues.getOrPut(from) { ArrayDeque() }.addLast(msgId to full)
        pumpReceive(from)
    }

    private fun pumpReceive(from: String) {
        if (from in recvBusy) return
        val next = recvQueues[from]?.removeFirstOrNull() ?: return
        val keyId = peerKeys[from] ?: return
        val (msgId, b64url) = next
        // A malformed packet is dropped; it must not leave this peer marked busy forever.
        val packetStd = runCatching { toStd(Base64Url.decode(b64url)) }.getOrElse {
            pumpReceive(from)
            return
        }
        recvBusy += from
        val epoch = socketEpoch
        val peerAt = peerEpoch[from]
        decrypt(keyId, packetStd, "MCG-WS-RELAY-V1:$from:$localPeerId:$msgId") { plainStd ->
            // The link closed, the socket dropped, or the peer left while decrypting: drop the result,
            // so it can't refill the replay window or reach the table after the peer is gone.
            if (closed || epoch != socketEpoch || peerAt != peerEpoch[from]) return@decrypt
            recvBusy -= from
            if (plainStd.isNotEmpty() && recordId(from, msgId)) {
                val bytes = kotlin.io.encoding.Base64.Default.decode(plainStd)
                runCatching { TableMessageProtobufCodec.decode(bytes) }.getOrNull()?.let { onTableMessage(from, it) }
            }
            pumpReceive(from)
        }
    }

    override fun send(peerId: String, message: TableMessage) {
        val raw = TableMessageProtobufCodec.encode(message)
        if (peerKeys[peerId] == null) {
            val q = pendingOutbound.getOrPut(peerId) { mutableListOf() }
            if (q.size < 64) q += raw
            return
        }
        enqueueSend(peerId, raw)
    }

    private fun enqueueSend(peerId: String, raw: ByteArray) {
        sendQueues.getOrPut(peerId) { ArrayDeque() }.addLast(raw)
        pumpSend(peerId)
    }

    /** Encrypts strictly in order per peer, so the Hub's sequence numbers arrive in order. */
    private fun pumpSend(peerId: String) {
        if (peerId in sendBusy) return
        val raw = sendQueues[peerId]?.removeFirstOrNull() ?: return
        val keyId = peerKeys[peerId] ?: return
        sendBusy += peerId
        val msgId = nextMsgId++
        encrypt(keyId, kotlin.io.encoding.Base64.Default.encode(raw), "MCG-WS-RELAY-V1:$localPeerId:$peerId:$msgId") { cipherStd ->
            sendBusy -= peerId
            if (cipherStd.isNotEmpty()) {
                val cipher = kotlin.io.encoding.Base64.Default.decode(cipherStd)
                val total = ((cipher.size + CHUNK - 1) / CHUNK).coerceAtLeast(1)
                for (i in 0 until total) {
                    val slice = cipher.copyOfRange(i * CHUNK, minOf(cipher.size, (i + 1) * CHUNK))
                    val payload = JsonText.obj("mcg_relay" to true, "k" to "d", "id" to msgId, "i" to i, "n" to total, "b" to Base64Url.encode(slice))
                    if (!sendEnvelope(peerId, payload)) break
                }
            }
            pumpSend(peerId)
        }
    }

    private fun isReplay(from: String, msgId: Int): Boolean {
        val high = highestId[from] ?: return false
        return msgId <= high - REPLAY_WINDOW || seenIds[from]?.contains(msgId) == true
    }

    private fun recordId(from: String, msgId: Int): Boolean {
        if (isReplay(from, msgId)) return false
        val seen = seenIds.getOrPut(from) { HashSet() }
        seen += msgId
        if (msgId > (highestId[from] ?: Int.MIN_VALUE)) {
            highestId[from] = msgId
            seen.removeAll { it <= msgId - REPLAY_WINDOW }
        }
        return true
    }

    override fun close() {
        closed = true
        socketId?.let { socketClose(it) }
        socketId = null
        connected.clear()
        peerKeys.values.forEach { forgetKey(it) }
        peerKeys.clear()
        if (keyPairId.isNotEmpty()) forgetKey(keyPairId)
        keyPairId = ""
        chunkBuffers.clear()
        deriving.clear()
    }

    private fun dropFragmentsFrom(peer: String) {
        chunkBuffers.entries.removeAll { it.value.from == peer }
    }

    private fun expireFragments() {
        val now = Browser.nowMs().toDouble()
        chunkBuffers.entries.removeAll { now - it.value.startedMs > FRAGMENT_TTL_MS }
    }

    /**
     * A guest takes the table only from the host, whatever the room's topology: the relay lets mesh-room
     * members reach each other, but no other member speaks for the table.
     */
    private fun speaksForTable(peer: String): Boolean =
        hostPeerId.isBlank() || localPeerId == hostPeerId || peer == hostPeerId

    private fun onTableMessage(from: String, message: TableMessage) {
        if (message is TableMessage.HostMigration && localPeerId != hostPeerId) {
            if (acceptsHost(from, message)) followHost(message.newHostPeerId, message.term)
            return
        }
        if (!speaksForTable(from)) return
        if (message is TableMessage.SeatView) matchStarted = true
        listener.onMessage(this, from, message)
    }

    /** The Host's own word, its signed handoff, or (once the Host has left) whoever the others elected. */
    private fun acceptsHost(from: String, message: TableMessage.HostMigration): Boolean {
        if (message.newHostPeerId == localPeerId || message.newHostPeerId !in members) return false
        if (message.term <= hostTerm || message.term > hostTerm.toLong() + MAX_HOST_TERM_JUMP) return false
        if (message.grantedByPeerId == hostPeerId && HostHandoffAuth.verify(message, roomCode)) return true
        // Once a Match has started, only its Hub's signed handoff moves the table.
        return !matchStarted && (from == hostPeerId ||
            (from == message.newHostPeerId && hostPeerId !in members))
    }

    private fun followHost(host: String, term: Int) {
        hostTerm = term
        if (host == hostPeerId) return
        hostPeerId = host
        if (host in connected) listener.onPeerConnected(this, host) else initiateKeyExchange(host)
    }

    private fun toStd(bytes: ByteArray): String = kotlin.io.encoding.Base64.Default.encode(bytes)

    companion object {
        const val DEFAULT_URL = "wss://multiplayer-card-games-signaling.fly.dev/ws"

        /** True when [error] from the relay means the room no longer exists, so trying again can't help. */
        fun isRoomGone(error: String): Boolean =
            error.startsWith("room not found") || error.startsWith("room expired") || error.contains("hostToken")

        private const val CHUNK = 24 * 1024
        private const val MAX_FRAGMENTS = (2 * 1024 * 1024 + 4096 + CHUNK - 1) / CHUNK
        private const val REPLAY_WINDOW = 4096
        private const val MAX_HOST_TERM_JUMP = 1024
        private const val MAX_PENDING_PER_PEER = 4
        private const val MAX_PENDING_BYTES = 6 * 1024 * 1024
        private const val FRAGMENT_TTL_MS = 30_000.0
        private const val MAX_EARLY_FRAMES = 8
        private const val EARLY_DATA_TTL_MS = 10_000.0

        /** Same 6-digit Short Authentication String as the Android app, for comparing out loud. */
        fun safetyCode(idA: String, pubA: String, idB: String, pubB: String): String {
            val (fId, fPub, sId, sPub) = if (idA <= idB) listOf(idA, pubA, idB, pubB) else listOf(idB, pubB, idA, pubA)
            val material = "MCG-SAS-V1:".encodeToByteArray() + fId.encodeToByteArray() + byteArrayOf(0) +
                fPub.encodeToByteArray() + byteArrayOf(0) + sId.encodeToByteArray() + byteArrayOf(0) + sPub.encodeToByteArray()
            val h = Digests.sha256(material)
            val num = (((h[0].toInt() and 0x7F) shl 24) or ((h[1].toInt() and 0xFF) shl 16) or
                ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)) % 1_000_000
            val padded = num.toString().padStart(6, '0')
            return "${padded.substring(0, 3)}-${padded.substring(3, 6)}"
        }
    }
}

@JsFun("(ms, cb) => { setTimeout(() => cb(), ms); }")
private external fun later(ms: Int, cb: () -> Unit)

@JsFun("(id) => window.mcgE2E.forget(id)")
internal external fun forgetKey(id: String)

@JsFun("(cb) => window.mcgE2E.newKeyPair((id, pub) => cb(id, pub))")
internal external fun newKeyPair(cb: (String, String) -> Unit)

@JsFun("(kp, pub, a, b, cb) => window.mcgE2E.derive(kp, pub, a, b, (id) => cb(id))")
internal external fun derive(keyPairId: String, remotePub: String, peerA: String, peerB: String, cb: (String) -> Unit)

@JsFun("(k, p, aad, cb) => window.mcgE2E.encrypt(k, p, aad, (c) => cb(c))")
internal external fun encrypt(keyId: String, plainB64: String, aad: String, cb: (String) -> Unit)

@JsFun("(k, c, aad, cb) => window.mcgE2E.decrypt(k, c, aad, (p) => cb(p))")
internal external fun decrypt(keyId: String, packetB64: String, aad: String, cb: (String) -> Unit)

@JsFun("(url, onOpen, onMessage, onClose) => window.mcgSocket.open(url, () => onOpen(), (t) => onMessage(t), (c) => onClose(c))")
internal external fun socketOpen(url: String, onOpen: () -> Unit, onMessage: (String) -> Unit, onClose: (Int) -> Unit): String

@JsFun("(id, text) => window.mcgSocket.send(id, text)")
internal external fun socketSend(id: String, text: String): Boolean

@JsFun("(id) => window.mcgSocket.close(id)")
internal external fun socketClose(id: String)
