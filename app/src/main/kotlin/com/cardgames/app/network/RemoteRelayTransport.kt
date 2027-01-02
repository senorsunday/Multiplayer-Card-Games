package com.cardgames.app.network

import com.cardgames.core.crypto.RelayPlaceProof
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.SecretKey

data class NetworkSettings(
    val signalingServerUrl: String = "wss://multiplayer-card-games-signaling.fly.dev/ws",
    val stunUrls: List<String> = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302"
    ),
    val turnUrl: String = "",
    val turnUsername: String = "",
    val turnCredential: String = "",
    val autoScanWifiAndBluetooth: Boolean = false,
    val autoRefreshOnlineRooms: Boolean = false
) {
    /** Derives the HTTP `/ice-servers` endpoint from [signalingServerUrl]. */
    fun iceServersEndpointUrl(): String =
        signalingServerUrl
            .replaceFirst("wss://", "https://")
            .replaceFirst("ws://", "http://")
            .replace(Regex("/ws/?$"), "/ice-servers")

    /** Derives the HTTP `/rooms` public directory endpoint from [signalingServerUrl]. */
    fun publicRoomsEndpointUrl(): String =
        signalingServerUrl
            .replaceFirst("wss://", "https://")
            .replaceFirst("ws://", "http://")
            .replace(Regex("/ws/?$"), "/rooms")

    companion object {
        /**
         * Returns true if [url] uses unencrypted `ws://` or `http://` targeting a non-loopback host
         * (or contains embedded userinfo credentials / unparseable host).
         * Matches Android's `network_security_config.xml` which blocks cleartext for all hosts except
         * loopback (`localhost` / `127.0.0.1` / `::1`).
         */
        fun isInsecureRemoteRelayUrl(url: String): Boolean {
            val trimmed = url.trim()
            val lower = trimmed.lowercase()
            if (!lower.startsWith("ws://") && !lower.startsWith("http://")) return false
            val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return true
            if (uri.userInfo != null) return true
            val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return true
            return host != "localhost" && host != "127.0.0.1" && host != "::1"
        }
    }
}

/** How a device's own connection to the relay is doing. */
enum class RelayLinkState {
    UP,
    /** Down, and being opened again. */
    RETRYING,
    /** Down for good: the room is gone, or the relay stayed out of reach. */
    LOST
}

/**
 * Pure-Kotlin Remote Internet Transport replacing `io.getstream:stream-webrtc-android`
 * (Issue #25 — eliminates ~43 MB of native Chromium media stack).
 *
 * Supports BOTH:
 *  1. 1-step 6-char Room Codes via the stateless 32-peer Go WebSocket signaling/relay server
 *     in either "mesh" (2-10 Private Shuffling) or "star" (Real-Time / >10 Host-Dealt) topology,
 *     with Ed25519-authenticated ephemeral ECDH P-256 + AES-256-GCM encryption and transparent payload chunking.
 *  2. Zero-server manual MCG2 invite/reply code exchange via [DirectPeerLink] (STUN + UDP
 *     hole-punching + direct TCP fallback, E2E encrypted).
 */
class RemoteRelayTransport(
    override val localPeerId: String,
    private val settings: NetworkSettings = NetworkSettings(),
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val localPrivateKeyHex: String? = null
) : PeerTransport, SafetyCodeSource {

    companion object {
        private const val HOST_TRANSFER_TIMEOUT_MS = 5_000L
        /** At a table, the quick retries are followed by one every [PATIENT_RETRY_MS], for about ten minutes. */
        private const val PATIENT_RETRY_MS = 15_000L
        private const val PATIENT_ATTEMPTS = 40
        private const val MAX_RETIRED_KEYS_PER_PEER = 64
        private const val RELAY_CHUNK_RAW_BYTES = 24 * 1024
        private const val MAX_RELAY_CIPHERTEXT_BYTES = 2 * 1024 * 1024 + 4096
        /** Fragment cap shared by sender and receiver, derived from the ciphertext cap so they always agree. */
        private const val MAX_RELAY_FRAGMENTS = (MAX_RELAY_CIPHERTEXT_BYTES + RELAY_CHUNK_RAW_BYTES - 1) / RELAY_CHUNK_RAW_BYTES
        /** IDs this far below a peer's highest authenticated relay message ID are rejected as replays. */
        private const val RELAY_REPLAY_WINDOW = 4096
        private const val MAX_PUBLIC_ROOMS_BODY_BYTES = 512 * 1024
        private const val MAX_PUBLIC_ROOMS_PARSED = 200

        internal fun relayDataAad(fromPeerId: String, toPeerId: String, msgId: Int): ByteArray =
            "MCG-WS-RELAY-V1:$fromPeerId:$toPeerId:$msgId".toByteArray(Charsets.UTF_8)

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()

        fun fetchPublicRooms(
            settings: NetworkSettings,
            httpClient: OkHttpClient = defaultHttpClient(),
            onResult: (List<DiscoveredLobby>) -> Unit,
            onError: (String) -> Unit = {}
        ) {
            val url = settings.publicRoomsEndpointUrl().trim()
            if (url.isEmpty()) {
                onResult(emptyList())
                return
            }
            if (NetworkSettings.isInsecureRemoteRelayUrl(url)) {
                onError("Refusing unencrypted remote signaling URL (use wss://)")
                return
            }
            val request = try {
                Request.Builder().url(url).get().build()
            } catch (e: Exception) {
                onError(e.message ?: "Invalid signaling server URL")
                return
            }
            httpClient.newCall(request).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    onError(e.message ?: "Unable to reach signaling server")
                }

                override fun onResponse(call: okhttp3.Call, response: Response) {
                    response.use { res ->
                        if (!res.isSuccessful) {
                            onError("Signaling directory HTTP ${res.code}")
                            return
                        }
                        val bodyBytes = runCatching {
                            val stream = res.body?.byteStream() ?: return@runCatching ByteArray(0)
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            var total = 0
                            while (total < MAX_PUBLIC_ROOMS_BODY_BYTES) {
                                val n = stream.read(buf, 0, minOf(buf.size, MAX_PUBLIC_ROOMS_BODY_BYTES - total))
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                total += n
                            }
                            out.toByteArray()
                        }.getOrElse {
                            // A failed read isn't an empty directory: keep the rooms already shown.
                            onError("Couldn't read the room list: ${it.message ?: "connection dropped"}")
                            return
                        }
                        val rooms = parsePublicRoomsJson(String(bodyBytes, Charsets.UTF_8))
                        onResult(rooms)
                    }
                }
            })
        }

        fun parsePublicRoomsJson(rawJson: String): List<DiscoveredLobby> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
            val arr = root.optJSONArray("rooms") ?: return emptyList()
            val out = mutableListOf<DiscoveredLobby>()
            val limit = minOf(arr.length(), MAX_PUBLIC_ROOMS_PARSED)
            for (i in 0 until limit) {
                val obj = arr.optJSONObject(i) ?: continue
                val code = obj.optString("room", "").trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(16)
                if (code.isEmpty()) continue
                val hostName = obj.optString("hostName", "")
                    .filter { !it.isISOControl() }
                    .trim()
                    .take(36)
                    .ifBlank { "Online Host" }
                val presetId = obj.optString("presetId", "")
                    .filter { !it.isISOControl() }
                    .trim()
                    .take(48)
                    .ifBlank { null }
                val players = obj.optInt("players", 1).coerceIn(1, 32)
                val maxPeers = obj.optInt("maxPeers", 0).takeIf { it in 2..32 }
                val topology = obj.optString("topology", "").trim().takeIf { it == "mesh" || it == "star" }
                out += DiscoveredLobby(
                    id = "internet:$code",
                    channel = TransportChannelKind.INTERNET_WEBRTC,
                    hostName = hostName,
                    presetId = presetId,
                    roomCode = code,
                    currentPlayers = players,
                    maxPlayers = maxPeers,
                    topology = topology
                )
            }
            return out
        }
    }

    private data class EphemeralKeyState(
        val keyPair: java.security.KeyPair,
        val pubEncoded: String
    )

    private fun newEphemeralKeyState(): EphemeralKeyState {
        val kp = PeerChannelCrypto.generateEphemeralKeyPair()
        return EphemeralKeyState(kp, PeerChannelCrypto.encodePublicKey(kp))
    }

    @Volatile private var relayKeyState: EphemeralKeyState = newEphemeralKeyState()
    internal val currentLocalPubKeyEncoded: String get() = relayKeyState.pubEncoded
    private val directLinkKeyPair = PeerChannelCrypto.generateEphemeralKeyPair()

    private val peerChannelLocks = ConcurrentHashMap<String, Any>()
    private fun peerLock(peerId: String): Any = peerChannelLocks.computeIfAbsent(peerId) { Any() }

    private val relayPeerKeys = ConcurrentHashMap<String, SecretKey>()
    private val relayPeerPubKeys = ConcurrentHashMap<String, String>()
    /**
     * Keys each peer has replaced, kept for as long as this device keeps the relay session, so a relay
     * that saved an older signed key exchange can't put a retired key (and its replay window) back.
     */
    private val retiredRelayPubKeys = ConcurrentHashMap<String, MutableSet<String>>()

    /** Records [old] as retired for [peerId]. Must be called with that peer's lock held. */
    private fun retireRelayPubKey(peerId: String, old: String) {
        val retired = retiredRelayPubKeys.computeIfAbsent(peerId) { ConcurrentHashMap.newKeySet() }
        if (retired.size < MAX_RETIRED_KEYS_PER_PEER) retired += old
    }

    /**
     * A peer whose retired-key list is full can't be checked against further replays, so it fails
     * closed: no new key is accepted from it for the rest of this relay session.
     */
    private fun retiredKeysFull(peerId: String): Boolean =
        (retiredRelayPubKeys[peerId]?.size ?: 0) >= MAX_RETIRED_KEYS_PER_PEER
    private val authenticatedRelayPeers = ConcurrentHashMap.newKeySet<String>()
    /** Per-key replay window: a high-water mark plus the IDs seen inside the window below it. */
    private class RelayReplayWindow {
        var highest = Int.MIN_VALUE
        val seen = HashSet<Int>()

        fun isReplay(msgId: Int): Boolean =
            (highest != Int.MIN_VALUE && msgId.toLong() <= highest.toLong() - RELAY_REPLAY_WINDOW) || msgId in seen
    }

    private val seenRelayMsgIds = ConcurrentHashMap<String, RelayReplayWindow>()
    private val peerSafetyCodes = ConcurrentHashMap<String, String>()
    private val relayConnectedPeers = ConcurrentHashMap.newKeySet<String>()
    private val sentKxToPeers = ConcurrentHashMap.newKeySet<String>()
    private val pendingOutbound = ConcurrentHashMap<String, ConcurrentLinkedQueue<ByteArray>>()
    private val inboundChunkBuffers = ConcurrentHashMap<String, ConcurrentHashMap<Int, ByteArray>>()
    private val nextMsgId = AtomicInteger(1)
    private val reconnectScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val reconnectAttempt = AtomicInteger(0)
    private val reconnectBackoffMs = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L)
    @Volatile private var linkListener: ((RelayLinkState) -> Unit)? = null
    @Volatile private var refusalListener: ((String) -> Unit)? = null
    /** Set once the relay has let this device into the room: only then is the room worth waiting for. */
    @Volatile private var wasInRoom = false

    @Volatile private var relaySocket: WebSocket? = null
    /** Generation of [relaySocket]; callbacks and sends from any other generation are stale. */
    @Volatile private var relaySocketGen: Int = 0
    private val relayGeneration = AtomicInteger(0)
    private val relayLock = Any()
    /** Peers dropped by a local relay outage; departures are only reported once membership is confirmed. */
    private val peersLostInOutage = ConcurrentHashMap.newKeySet<String>()
    /** Guards deferred post-reconnect departure notifications and reconnect notification state. */
    private val reconnectDepartureLock = Any()
    /** Serializes deferred departure listener delivery against peer_joined membership updates. */
    private val disconnectDeliveryLock = Any()
    /** Peers currently reported present in the signaling room (excluding [localPeerId]). */
    private val currentRoomMembers = ConcurrentHashMap.newKeySet<String>()
    /** Confirmed departures waiting for surviving peer channels to complete key exchange before firing. */
    private val pendingDepartedAfterReconnect = ConcurrentHashMap.newKeySet<String>()

    /**
     * Departures a flush has taken from [pendingDepartedAfterReconnect] but not yet delivered, each with
     * the connection generation that took it. A connection retired meanwhile carries them into the next
     * reconciliation, so none is lost, and a stale flush only ever settles its own generation's entry.
     * Guarded by [reconnectDepartureLock].
     */
    private val departuresInFlight = HashMap<String, Int>()

    /**
     * Peers lost in an outage and listed again on reconnect, whose key exchange hasn't completed. Kept
     * apart from [pendingDepartedAfterReconnect], which gates reconnect readiness, so a slow relisted
     * peer doesn't hold that up; if one leaves before its key exchange, its departure moves to pending
     * and is still reported. Guarded by [reconnectDepartureLock].
     */
    private val relistedAwaitingKx = HashSet<String>()
    /** Surviving peers whose key exchange is awaited before firing deferred departures. */
    private val reconnectAwaitPeers = ConcurrentHashMap.newKeySet<String>()
    /** Bounded fallback wait before flushing deferred departures if a surviving peer never responds. */
    internal var reconnectDepartureTimeoutMs: Long = 2_000L
    /** Scheduler hook for deferred departure fallback timeout; tests swap in a controllable clock. */
    internal var scheduleDeferredFlush: (delayMs: Long, task: () -> Unit) -> Unit = { delayMs, task ->
        runCatching { reconnectScheduler.schedule(task, delayMs, TimeUnit.MILLISECONDS) }
    }
    /** While a reconnect notification is pending, the peer whose key exchange must finish first (the host). */
    @Volatile private var reconnectNotifyPeerId: String? = null
    @Volatile private var activeTopology: String = "mesh"
    internal val isStarTopology: Boolean get() = activeTopology == "star"
    override val guestsReachOnlyHost: Boolean get() = isStarTopology
    /** Set while this device's own relay link is down, when nobody's membership is known. Guarded by [reconnectDepartureLock]. */
    private var linkDown = false
    private class HostTransfer(val targetPeerId: String, val onResult: (Boolean) -> Unit)
    private val pendingHostTransfer = AtomicReference<HostTransfer?>(null)
    @Volatile private var activeHostId: String = ""
    @Volatile private var hostReconnectToken: String = ""
    @Volatile private var lastRoomCode: String? = null
    @Volatile private var lastWasHost: Boolean = false
    @Volatile private var lastStarTopology: Boolean = false
    @Volatile private var lastMaxPeers: Int = 32
    @Volatile private var lastIsPublic: Boolean = false
    @Volatile private var lastPresetId: String? = null
    @Volatile private var lastHostName: String? = null
    @Volatile private var lastErrorCallback: ((String) -> Unit)? = null
    @Volatile private var pendingReconnectNotify: Boolean = false
    @Volatile private var msgListener: ((String, TableMessage) -> Unit)? = null
    @Volatile private var connListener: ((String, Boolean) -> Unit)? = null
    @Volatile private var safetyCodesListener: () -> Unit = {}
    @Volatile private var peerDisconnectListener: ((String) -> Unit)? = null
    @Volatile private var reconnectedListener: (() -> Unit)? = null
    private val closed = AtomicBoolean(false)

    private val directLink = DirectPeerLink(
        localPeerId = localPeerId,
        localKeyPair = directLinkKeyPair,
        stunUrls = settings.stunUrls,
        onPeerConnected = { remotePeerId -> connListener?.invoke(remotePeerId, true) },
        onPeerDisconnected = { remotePeerId ->
            connListener?.invoke(remotePeerId, false)
            peerDisconnectListener?.invoke(remotePeerId)
        },
        onMessage = { remotePeerId, msg -> msgListener?.invoke(remotePeerId, msg) }
    )

    override fun roomMemberIds(): Set<String> = connectedPeerIds() + currentRoomMembers

    /**
     * The receiving half of a departure: the report is delivered with no lock held, so the peer may have
     * come back, or this device's link may have dropped, since it was decided. A peer that is back is
     * watched until its key exchange completes, so leaving again before that is still reported. While the
     * link is down the departure waits for the next member list.
     */
    override fun confirmDeparture(peerId: String): Boolean = synchronized(reconnectDepartureLock) {
        when {
            closed.get() -> false
            linkDown -> {
                peersLostInOutage.add(peerId)
                false
            }
            peerId in relayConnectedPeers -> false
            peerId in currentRoomMembers -> {
                relistedAwaitingKx.add(peerId)
                false
            }
            else -> true
        }
    }

    /**
     * Asks the relay to make [targetPeerId] the room's host, so it can be listed, reclaimed and (in a
     * Star room) routed through them. [onResult] gets false if the relay refuses or doesn't answer; a
     * late answer still reports true.
     */
    internal fun requestHostTransfer(targetPeerId: String, targetName: String, onResult: (Boolean) -> Unit) {
        val request = HostTransfer(targetPeerId, onResult)
        pendingHostTransfer.set(request)
        val command = JSONObject().apply {
            put("type", "transfer_host")
            put("target", targetPeerId)
            put("hostName", targetName)
        }
        val sent = relayCommandSenderForTests?.invoke(command) ?: (relaySocket?.send(command.toString()) == true)
        if (!sent) {
            if (pendingHostTransfer.compareAndSet(request, null)) onResult(false)
            return
        }
        runCatching {
            reconnectScheduler.schedule({
                if (pendingHostTransfer.get() === request) onResult(false)
            }, HOST_TRANSFER_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun completeHostTransfer(hostId: String) {
        val request = pendingHostTransfer.get()?.takeIf { it.targetPeerId == hostId } ?: return
        if (pendingHostTransfer.compareAndSet(request, null)) request.onResult(true)
    }

    /** The relay moved the room's host seat to [hostId]; [token] is set only on the new host's own copy. */
    internal fun handleHostChanged(hostId: String, token: String, members: List<String>, gen: Int = relayGeneration.get()) {
        if (hostId.isBlank()) return
        val toDrop: List<String>
        val toReach: List<String>
        synchronized(reconnectDepartureLock) {
            if (closed.get() || relayGeneration.get() != gen) return
            activeHostId = hostId
            lastWasHost = hostId == localPeerId
            hostReconnectToken = if (lastWasHost) token else ""
            currentRoomMembers.addAll(members.filter { it.isNotBlank() && it != localPeerId })
            // In a Star room guests reach only the host, so channels to anyone else go quiet here. Nobody
            // left: their keys stay, for when one of the two hosts again on this same connection.
            toDrop = if (isStarTopology && !lastWasHost) relayConnectedPeers.filter { it != hostId } else emptyList()
            relayConnectedPeers.removeAll(toDrop.toSet())
            toReach = when {
                !isStarTopology -> emptyList()
                lastWasHost -> currentRoomMembers.filter { it !in relayConnectedPeers }
                hostId in relayConnectedPeers -> emptyList()
                else -> listOf(hostId)
            }
        }
        for (peer in toDrop) {
            sentKxToPeers.remove(peer) // so an exchange they start later is answered
            connListener?.invoke(peer, false)
        }
        for (peer in toReach) {
            synchronized(relayGenerationLock) {
                if (closed.get() || relayGeneration.get() != gen) return
                val resumed = synchronized(peerLock(peer)) { relayPeerKeys.containsKey(peer) && relayConnectedPeers.add(peer) }
                if (resumed) connListener?.invoke(peer, true)
            }
            // Even for a kept channel, in case the other side has lost its key.
            initiateKeyExchange(peer)
        }
        completeHostTransfer(hostId)
    }

    /** Clears [peerId]'s channel keys and queues. Must be called with that peer's lock held. */
    private fun forgetPeerChannel(peerId: String) {
        relayPeerKeys.remove(peerId)
        // A peer that rejoins makes a fresh key; its old one stays retired.
        relayPeerPubKeys.remove(peerId)?.let { old -> retireRelayPubKey(peerId, old) }
        authenticatedRelayPeers.remove(peerId)
        seenRelayMsgIds.remove(peerId)
        peerSafetyCodes.remove(peerId)
        sentKxToPeers.remove(peerId)
        pendingOutbound.remove(peerId)
        inboundChunkBuffers.keys.removeIf { it.startsWith("$peerId:") }
    }

    fun iceServersEndpointUrl(): String = settings.iceServersEndpointUrl()

    fun safetyCodeForPeer(peerId: String): String? = peerSafetyCodes[peerId]

    /** The relay key currently installed for [peerId], for tests. */
    internal fun installedRelayKeyForPeer(peerId: String): String? = relayPeerPubKeys[peerId]

    override fun safetyCodes(): Map<String, String> = peerSafetyCodes.toMap()

    override fun setSafetyCodesListener(listener: () -> Unit) {
        safetyCodesListener = listener
    }

    fun setConnectionListener(listener: (String, Boolean) -> Unit) {
        connListener = listener
    }

    override fun setConnectionLifecycleListener(
        onPeerDisconnected: (peerId: String) -> Unit,
        onReconnected: () -> Unit
    ) {
        peerDisconnectListener = onPeerDisconnected
        reconnectedListener = onReconnected
    }

    /**
     * Tells [listener] how this device's own link to the relay is doing. With a listener, somebody sits at a
     * table on this link, so it keeps trying for several minutes instead of giving up after a few seconds.
     */
    fun setLinkListener(listener: (RelayLinkState) -> Unit) {
        linkListener = listener
    }

    /** Tells [listener] why the relay refused a message from this device while it is in a room. */
    fun setRefusalListener(listener: (String) -> Unit) {
        refusalListener = listener
    }

    private fun tellLink(link: RelayLinkState) {
        // Players on a direct link play on without the relay.
        linkListener?.invoke(if (connectedPeerIds().isEmpty()) link else RelayLinkState.UP)
    }

    // ---- Mode 1: 1-Step 6-Char Room Codes via Go WebSocket Signaling/Relay Server ----

    fun createRoomViaSignaling(
        starTopology: Boolean,
        maxPeers: Int = 32,
        isPublic: Boolean = false,
        presetId: String? = null,
        hostName: String? = null,
        onRoomCreated: (roomCode: String) -> Unit,
        onError: (String) -> Unit
    ) {
        lastWasHost = true
        peersLostInOutage.clear()
        lastStarTopology = starTopology
        lastMaxPeers = maxPeers.coerceIn(2, 32)
        lastIsPublic = isPublic
        lastPresetId = presetId
        lastHostName = hostName
        hostReconnectToken = ""
        lastErrorCallback = onError
        reconnectAttempt.set(0)
        connectRelay(
            isReconnect = false,
            onOpen = { ws ->
                ws.send(JSONObject().apply {
                    put("type", "create_room")
                    put("peerId", localPeerId)
                    put("topology", if (starTopology) "star" else "mesh")
                    put("maxPeers", maxPeers.coerceIn(2, 32))
                    if (isPublic) {
                        put("public", true)
                        if (!presetId.isNullOrBlank()) put("presetId", presetId)
                        if (!hostName.isNullOrBlank()) put("hostName", hostName)
                    }
                }.toString())
            },
            onRoomReady = { code, _, _, _, _ ->
                lastRoomCode = code
                onRoomCreated(code)
            },
            onError = onError
        )
    }

    fun joinRoomViaSignaling(
        roomCode: String,
        onJoined: (roomCode: String, hostId: String, peers: List<String>) -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanCode = roomCode.trim().uppercase()
        lastWasHost = false
        peersLostInOutage.clear()
        hostReconnectToken = ""
        lastRoomCode = cleanCode
        lastErrorCallback = onError
        reconnectAttempt.set(0)
        connectRelay(
            isReconnect = false,
            onOpen = { ws ->
                ws.send(JSONObject().apply {
                    put("type", "join_room")
                    put("room", cleanCode)
                    put("peerId", localPeerId)
                    put("proof", RelayPlaceProof.create(cleanCode, localPeerId, localPrivateKeyHex))
                }.toString())
            },
            onRoomReady = { code, hostId, topology, peers, _ ->
                lastRoomCode = code
                onJoined(code, hostId, peers)
                val targets = if (topology == "star") listOf(hostId) else peers
                for (remotePeer in targets) {
                    if (remotePeer.isNotBlank() && remotePeer != localPeerId) {
                        initiateKeyExchange(remotePeer)
                    }
                }
            },
            onError = onError
        )
    }

    /** True if the relay's [error] says that this device can't get back into its room. */
    private fun isRoomGoneFor(error: String): Boolean =
        listOf("not found", "expired", "hostToken", "room full").any { error.contains(it, ignoreCase = true) }

    private fun scheduleRelayReconnect() {
        if (closed.get()) return
        val code = lastRoomCode ?: run {
            tellLink(RelayLinkState.LOST)
            return
        }
        val attempt = reconnectAttempt.getAndIncrement()
        val attempts = reconnectBackoffMs.size + if (linkListener != null && wasInRoom) PATIENT_ATTEMPTS else 0
        if (attempt >= attempts) {
            tellLink(RelayLinkState.LOST)
            lastErrorCallback?.invoke("Lost connection to signaling relay after $attempts attempts")
            return
        }
        tellLink(RelayLinkState.RETRYING)
        val delayMs = reconnectBackoffMs.getOrElse(attempt) { PATIENT_RETRY_MS }
        runCatching {
            reconnectScheduler.schedule(
                {
                    if (closed.get()) return@schedule
                    connectRelay(
                        isReconnect = true,
                        onOpen = { ws ->
                            ws.send(JSONObject().apply {
                                put("type", "join_room")
                                put("room", code)
                                put("peerId", localPeerId)
                                put("proof", RelayPlaceProof.create(code, localPeerId, localPrivateKeyHex))
                                if (lastWasHost && hostReconnectToken.isNotBlank()) {
                                    put("hostToken", hostReconnectToken)
                                }
                            }.toString())
                        },
                        onRoomReady = { _, hostId, topology, peers, socketGen ->
                            // The socket's own generation: a callback from a socket retired meanwhile
                            // must not reconcile state for its replacement.
                            handleReconnectRoomReady(hostId, topology, peers, socketGen)
                        },
                        onError = { err ->
                            // Anything else is tried again, and the link state says so.
                            if (isRoomGoneFor(err)) {
                                lastRoomCode = null
                                tellLink(RelayLinkState.LOST)
                                lastErrorCallback?.invoke("Relay reconnect failed: $err")
                            }
                        }
                    )
                },
                delayMs,
                TimeUnit.MILLISECONDS
            )
        }
    }

    /**
     * Reconciles post-reconnect room membership against [peersLostInOutage].
     *
     * Whoever isn't in [peers] has left, an absent Host too (the relay names it as [hostId] all the same,
     * and keeps its place). Departure notifications are deferred until surviving peer channels complete
     * key exchange (with a bounded timeout fallback) so any triggered `HostMigration` broadcast is
     * delivered over established encrypted channels.
     */
    internal fun handleReconnectRoomReady(
        hostId: String,
        topology: String,
        peers: List<String>,
        gen: Int = relayGeneration.get()
    ) {
        val members = peers.toSet()
        val presentPeers = peers.filter { it.isNotBlank() && it != localPeerId }
        val targets = presentPeers.filter { topology != "star" || it == hostId }
        // Outage history moves into pending state in the same critical section that checks the
        // generation, so a retirement sees each lost peer either before the move (in the outage set)
        // or after it (in the pending set, which the retirement carries forward).
        var departed: List<String> = emptyList()
        synchronized(reconnectDepartureLock) {
            if (closed.get() || relayGeneration.get() != gen) return
            // Set only for the current socket, so a stale callback can't change the room's Hub or topology.
            activeHostId = hostId
            activeTopology = topology
            linkDown = false
            val lost = peersLostInOutage.filter { it.isNotBlank() && it != localPeerId }
            peersLostInOutage.clear()
            departed = lost.filter { it !in members }
            currentRoomMembers.clear()
            currentRoomMembers.addAll(presentPeers)
            pendingDepartedAfterReconnect.clear()
            relistedAwaitingKx.clear()
            if (targets.isNotEmpty()) {
                pendingDepartedAfterReconnect.addAll(departed)
                // A lost peer that is listed again is tracked until its key exchange completes: if it
                // leaves first, its departure is still reported.
                relistedAwaitingKx.addAll(lost.filter { it in members })
            }
        }
        tellLink(RelayLinkState.UP)
        // The link may have dropped after the relay moved the host seat but before it said so.
        completeHostTransfer(hostId)
        if (targets.isEmpty()) {
            synchronized(reconnectDepartureLock) {
                reconnectAwaitPeers.clear()
                pendingReconnectNotify = false
                reconnectNotifyPeerId = null
            }
            for (peer in departed) {
                peerDisconnectListener?.invoke(peer)
            }
            reconnectedListener?.invoke()
            return
        }
        synchronized(reconnectDepartureLock) {
            reconnectAwaitPeers.clear()
            reconnectAwaitPeers.addAll(targets)
            // Wait until the E2E key exchange with the host completes (or with surviving peers
            // when the host is not among the targets) before firing reconnectedListener, so
            // ResyncRequest / HostMigration travel over established encrypted channels.
            reconnectNotifyPeerId = hostId.takeIf { it in targets }
            pendingReconnectNotify = true
        }
        for (remotePeer in targets) {
            initiateKeyExchange(remotePeer)
        }
        if (departed.isNotEmpty()) {
            scheduleDeferredFlush(reconnectDepartureTimeoutMs) {
                if (!closed.get() && relayGeneration.get() == gen) {
                    flushDeferredReconnectDepartures(force = true, gen = gen)
                }
            }
        }
    }

    private fun flushDeferredReconnectDepartures(
        completedPeerId: String? = null,
        departedAwaitPeerId: String? = null,
        force: Boolean = false,
        gen: Int = relayGeneration.get()
    ) {
        var toNotifyDeparted: List<String> = emptyList()
        var notifyReconnectedNow = false
        synchronized(reconnectDepartureLock) {
            if (closed.get() || relayGeneration.get() != gen) return
            if (completedPeerId != null) {
                currentRoomMembers.add(completedPeerId)
                reconnectAwaitPeers.remove(completedPeerId)
                // Peer returned and completed key exchange before deferred departure fired.
                pendingDepartedAfterReconnect.remove(completedPeerId)
                relistedAwaitingKx.remove(completedPeerId)
            }
            if (departedAwaitPeerId != null && !reconnectAwaitPeers.remove(departedAwaitPeerId)) {
                return
            }
            val allSurvivingReady = force || reconnectAwaitPeers.isEmpty()
            if (allSurvivingReady && pendingDepartedAfterReconnect.isNotEmpty()) {
                val readyToNotify = pendingDepartedAfterReconnect.filter { peer ->
                    peer !in currentRoomMembers && peer !in relayConnectedPeers
                }
                toNotifyDeparted = readyToNotify
                pendingDepartedAfterReconnect.removeAll(readyToNotify.toSet())
                for (peer in readyToNotify) departuresInFlight[peer] = gen
                reconnectAwaitPeers.clear()
            } else if (force) {
                reconnectAwaitPeers.clear()
            }
            val notifyAfter = reconnectNotifyPeerId
            if (pendingReconnectNotify) {
                val hostReady = notifyAfter != null && completedPeerId == notifyAfter
                val meshNoHostReady = notifyAfter == null &&
                    (allSurvivingReady || (completedPeerId != null && pendingDepartedAfterReconnect.isEmpty()))
                if (hostReady || meshNoHostReady) {
                    pendingReconnectNotify = false
                    reconnectNotifyPeerId = null
                    notifyReconnectedNow = true
                }
            }
        }
        if (toNotifyDeparted.isNotEmpty()) {
            synchronized(disconnectDeliveryLock) {
                for (peer in toNotifyDeparted) {
                    val stillAbsent = synchronized(reconnectDepartureLock) {
                        // Not this flush's any more: the retirement that changed the generation already
                        // carried it into the next reconciliation, or a later connection now owns it.
                        if (departuresInFlight[peer] != gen) {
                            false
                        } else if (closed.get() || relayGeneration.get() != gen) {
                            // Retired, but before the retirement's snapshot: carry it forward here.
                            departuresInFlight.remove(peer)
                            if (!closed.get()) peersLostInOutage.add(peer)
                            false
                        } else if (departuresInFlight.remove(peer) != null &&
                            peer !in currentRoomMembers && peer !in relayConnectedPeers
                        ) {
                            true
                        } else {
                            if (peer !in relayConnectedPeers) {
                                pendingDepartedAfterReconnect.add(peer)
                            }
                            false
                        }
                    }
                    if (stillAbsent) {
                        peerDisconnectListener?.invoke(peer)
                    }
                }
            }
        }
        if (notifyReconnectedNow && !closed.get() && relayGeneration.get() == gen) {
            reconnectedListener?.invoke()
        }
    }

    internal fun handlePeerJoined(joinedPeer: String, gen: Int = relayGeneration.get()) {
        if (joinedPeer.isBlank() || joinedPeer == localPeerId) return
        val accepted = synchronized(disconnectDeliveryLock) {
            synchronized(reconnectDepartureLock) {
                if (closed.get() || relayGeneration.get() != gen) {
                    false
                } else {
                    // Keep joinedPeer in pendingDepartedAfterReconnect until key exchange completes so a
                    // brief rejoin followed by peer_left before kx finishes still reports its departure.
                    currentRoomMembers.add(joinedPeer)
                    true
                }
            }
        }
        if (!accepted) return
        if (activeTopology != "star" || localPeerId == activeHostId || joinedPeer == activeHostId) {
            initiateKeyExchange(joinedPeer)
        }
    }

    internal fun handlePeerLeft(leftPeer: String, gen: Int = relayGeneration.get()) {
        if (leftPeer.isBlank()) return
        if (closed.get() || relayGeneration.get() != gen) return
        synchronized(peerLock(leftPeer)) {
            if (closed.get() || relayGeneration.get() != gen) return
            forgetPeerChannel(leftPeer)
        }
        safetyCodesListener()
        var wasConnected = false
        var notifyDeferredNow = false
        var relistedLeft = false
        synchronized(disconnectDeliveryLock) {
            synchronized(reconnectDepartureLock) {
                // Taken off the connected set under the same lock as the outage snapshot, so a
                // retirement either sees this peer (and carries it forward) or this sees the retirement.
                if (closed.get() || relayGeneration.get() != gen) return
                wasConnected = relayConnectedPeers.remove(leftPeer)
                currentRoomMembers.remove(leftPeer)
                if (!wasConnected && relistedAwaitingKx.remove(leftPeer)) {
                    // Relisted after an outage but gone before its key exchange: a real departure,
                    // deferred like the others until surviving channels are ready.
                    pendingDepartedAfterReconnect.add(leftPeer)
                    relistedLeft = true
                }
                if (!wasConnected && leftPeer in pendingDepartedAfterReconnect && reconnectAwaitPeers.isEmpty()) {
                    pendingDepartedAfterReconnect.remove(leftPeer)
                    notifyDeferredNow = true
                }
            }
        }
        if (wasConnected) {
            connListener?.invoke(leftPeer, false)
            peerDisconnectListener?.invoke(leftPeer)
        } else if (notifyDeferredNow) {
            peerDisconnectListener?.invoke(leftPeer)
        }
        if (relistedLeft) {
            scheduleDeferredFlush(reconnectDepartureTimeoutMs) {
                if (!closed.get() && relayGeneration.get() == gen) {
                    flushDeferredReconnectDepartures(force = true, gen = gen)
                }
            }
        }
        flushDeferredReconnectDepartures(departedAwaitPeerId = leftPeer, gen = gen)
    }

    internal fun rotateRelayKey() {
        relayKeyState = newEphemeralKeyState()
    }

    private fun connectRelay(
        isReconnect: Boolean,
        onOpen: (WebSocket) -> Unit,
        onRoomReady: (code: String, hostId: String, topology: String, peers: List<String>, gen: Int) -> Unit,
        onError: (String) -> Unit
    ) {
        val url = settings.signalingServerUrl.trim()
        if (url.isEmpty()) {
            onError("Signaling server URL is empty")
            return
        }
        if (NetworkSettings.isInsecureRemoteRelayUrl(url)) {
            onError("Refusing unencrypted remote signaling URL (use wss://)")
            return
        }
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: Exception) {
            onError(e.message ?: "Invalid signaling server URL")
            return
        }

        // Rotate ephemeral ECDH keypair on every new relay session/reconnect so cleared replay
        // windows can never be paired with a previously derived AES-GCM key.
        if (isReconnect || relaySocket != null) rotateRelayKey()

        val previousSocket = relaySocket
        val gen = relayGeneration.incrementAndGet()

        val listener = object : WebSocketListener() {
            /** Whether the relay has let this socket into the room. */
            @Volatile private var admitted = false

            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (closed.get() || relayGeneration.get() != gen) {
                    webSocket.close(1000, "closed")
                    return
                }
                onOpen(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (closed.get() || relayGeneration.get() != gen) return
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (json.optString("type")) {
                    "room_created", "room_joined" -> {
                        admitted = true
                        reconnectAttempt.set(0)
                        wasInRoom = true
                        val code = json.getString("room")
                        val hostId = json.optString("hostId", localPeerId)
                        val topology = json.optString("topology", "mesh")
                        val token = json.optString("hostToken", "").trim()
                        if (token.isNotBlank()) {
                            hostReconnectToken = token
                        }
                        val arr = json.optJSONArray("peers")
                        val peers = buildList {
                            if (arr != null) {
                                for (i in 0 until arr.length()) add(arr.getString(i))
                            }
                        }
                        // A reconnect sets the room's Hub and topology in its generation-checked
                        // reconciliation. A first join sets them here, under the same lock and check, so a
                        // callback from a socket retired meanwhile can't overwrite the current room.
                        if (!isReconnect) {
                            synchronized(reconnectDepartureLock) {
                                if (closed.get() || relayGeneration.get() != gen) return
                                activeHostId = hostId
                                activeTopology = topology
                                linkDown = false
                                currentRoomMembers.clear()
                                currentRoomMembers.addAll(peers.filter { it.isNotBlank() && it != localPeerId })
                            }
                        }
                        onRoomReady(code, hostId, topology, peers, gen)
                    }

                    "peer_joined" -> {
                        handlePeerJoined(json.optString("peerId"), gen)
                    }

                    "peer_left" -> {
                        handlePeerLeft(json.optString("peerId"), gen)
                    }

                    "host_changed" -> {
                        val arr = json.optJSONArray("peers")
                        handleHostChanged(
                            hostId = json.optString("hostId"),
                            token = json.optString("hostToken", "").trim(),
                            members = (0 until (arr?.length() ?: 0)).map { arr!!.optString(it) },
                            gen = gen
                        )
                    }

                    "relay" -> {
                        val from = json.optString("peerId")
                        if (from.isBlank() || from == localPeerId) return
                        if (activeTopology == "star" && activeHostId.isNotBlank() &&
                            localPeerId != activeHostId && from != activeHostId
                        ) return
                        val payload = json.optJSONObject("payload") ?: return
                        if (!payload.optBoolean("mcg_relay", false)) return
                        handleRelayPayload(from, payload, gen)
                    }

                    "error" -> {
                        val error = json.optString("error", "Signaling error")
                        val refused = if (error.startsWith("host transfer")) pendingHostTransfer.getAndSet(null) else null
                        when {
                            refused != null -> refused.onResult(false)
                            // In the room, a refusal is about one message: the room and the link are fine.
                            admitted && !isRoomGoneFor(error) -> refusalListener?.invoke(error)
                            else -> onError(error)
                        }
                        if (isReconnect && !admitted) {
                            // The relay keeps a refused socket for a while. Try again without waiting for that.
                            webSocket.close(1000, null)
                            if (retireRelayGeneration(gen) && !closed.get() && lastRoomCode != null) scheduleRelayReconnect()
                        }
                    }
                }
            }

            // The relay is closing the connection. Without an answer the socket would stay half open, and
            // nothing would say that the link is gone.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                // Callbacks from a superseded socket must not tear down or reconnect its replacement.
                if (!retireRelayGeneration(gen)) return
                if (!closed.get()) scheduleRelayReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!retireRelayGeneration(gen)) return
                if (!closed.get()) {
                    // Once in the room, a lost connection is opened again, and the link state says so.
                    if (!isReconnect && !admitted) {
                        onError(t.message ?: "Relay connection failed (use zero-server invite fallback)")
                    }
                    scheduleRelayReconnect()
                }
            }
        }
        synchronized(relayLock) {
            relaySocket = httpClient.newWebSocket(request, listener)
            relaySocketGen = gen
        }
        previousSocket?.close(1000, "reconnecting")
    }

    /**
     * Retires relay connection [gen] exactly once (later callbacks or failed sends from it become
     * no-ops) and drops its peer channels as a local outage. Returns false if [gen] is not current.
     */
    private fun retireRelayGeneration(gen: Int): Boolean = synchronized(relayGenerationLock) {
        if (!relayGeneration.compareAndSet(gen, gen + 1)) return false
        disconnectAllRelayPeers()
        true
    }

    /**
     * Held while a connection generation is retired and while a peer key is published and announced,
     * so a retirement can't clear peer state between a publication's generation check and its key.
     * Lock order: this lock, then a peer's lock.
     */
    private val relayGenerationLock = Any()

    private fun initiateKeyExchange(remotePeerId: String) {
        val ks = relayKeyState
        sentKxToPeers.add(remotePeerId)
        val roomCode = lastRoomCode.orEmpty()
        val sigHex = localPrivateKeyHex?.let { privHex ->
            PeerChannelCrypto.signKeyExchange(
                roomCode = roomCode,
                senderPeerId = localPeerId,
                targetPeerId = remotePeerId,
                senderEphemeralPubEncoded = ks.pubEncoded,
                senderPrivateKeyHex = privHex
            )
        }
        val payload = JSONObject().apply {
            put("mcg_relay", true)
            put("k", "kx")
            put("pub", ks.pubEncoded)
            if (!sigHex.isNullOrBlank()) {
                put("sig", sigHex)
            }
        }
        sendEnvelope(targetPeerId = remotePeerId, payload = payload)
    }

    private fun isRelayMsgIdSeen(fromPeerId: String, msgId: Int): Boolean {
        val window = seenRelayMsgIds[fromPeerId] ?: return false
        return synchronized(window) { window.isReplay(msgId) }
    }

    /**
     * Records an authenticated relay message ID. Rejects IDs already seen and IDs older than the replay
     * window below the peer's high-water mark, so forgotten IDs can never be accepted again.
     */
    private fun recordRelayMsgIdIfNew(fromPeerId: String, msgId: Int): Boolean {
        val window = seenRelayMsgIds.computeIfAbsent(fromPeerId) { RelayReplayWindow() }
        return synchronized(window) {
            if (window.isReplay(msgId)) {
                false
            } else {
                window.seen.add(msgId)
                if (msgId > window.highest) {
                    window.highest = msgId
                    val floor = msgId.toLong() - RELAY_REPLAY_WINDOW
                    window.seen.removeIf { it.toLong() <= floor }
                }
                true
            }
        }
    }

    /** [gen] is the relay connection that received [payload]; a key is only kept while it is current. */
    internal fun handleRelayPayload(fromPeerId: String, payload: JSONObject, gen: Int = relayGeneration.get()) {
        when (payload.optString("k")) {
            "kx" -> {
                if (!relayPeerKeys.containsKey(fromPeerId) && relayPeerKeys.size >= 32) return
                val ks = relayKeyState
                val remotePub = payload.optString("pub").trim()
                if (remotePub.isBlank() || remotePub.length > 512 || remotePub == ks.pubEncoded) return
                val remoteSig = payload.optString("sig", "").trim()
                val roomCode = lastRoomCode.orEmpty()
                val requireAuth = (!localPrivateKeyHex.isNullOrBlank() && PeerChannelCrypto.isValidEd25519Hex(fromPeerId)) ||
                    (fromPeerId in authenticatedRelayPeers)
                var sigVerified = false
                if (remoteSig.isNotBlank() || requireAuth) {
                    val verified = PeerChannelCrypto.verifyKeyExchange(
                        roomCode = roomCode,
                        senderPeerId = fromPeerId,
                        targetPeerId = localPeerId,
                        senderEphemeralPubEncoded = remotePub,
                        signatureHex = remoteSig
                    )
                    if (!verified) {
                        // Reject unauthenticated or tampered key exchange (potential relay MITM or downgrade)
                        return
                    }
                    sigVerified = true
                }

                if (retiredRelayPubKeys[fromPeerId]?.contains(remotePub) == true) return
                val existingPub = relayPeerPubKeys[fromPeerId]
                if (existingPub != remotePub && retiredKeysFull(fromPeerId)) return
                if (existingPub != null) {
                    if (existingPub == remotePub) {
                        // Duplicate identical kx (e.g., simultaneous handshake); keep existing key & replay window.
                        if (sigVerified) authenticatedRelayPeers.add(fromPeerId)
                        if (sentKxToPeers.add(fromPeerId)) {
                            initiateKeyExchange(fromPeerId)
                        }
                        return
                    }
                    // Block unsolicited unauthenticated key replacement on an already-established peer channel.
                    if (!sigVerified) return
                }

                val sharedKey = runCatching {
                    PeerChannelCrypto.deriveSharedAesKey(
                        localPrivateKey = ks.keyPair.private,
                        remotePublicKeyEncoded = remotePub,
                        peerIdA = localPeerId,
                        peerIdB = fromPeerId
                    )
                }.getOrNull() ?: return

                if (closed.get() || relayGeneration.get() != gen) return
                if (sentKxToPeers.add(fromPeerId)) {
                    initiateKeyExchange(fromPeerId)
                }

                var queuedToFlush: List<ByteArray> = emptyList()
                var becameConnected = false
                synchronized(relayGenerationLock) {
                synchronized(peerLock(fromPeerId)) {
                    // The receiving connection was retired while the key was derived: its peers were
                    // already dropped, so don't bring this one back on the next connection.
                    if (closed.get() || relayGeneration.get() != gen) return
                    // Re-checked under the lock: a concurrent key exchange may have filled the list.
                    if (relayPeerPubKeys[fromPeerId] != remotePub && retiredKeysFull(fromPeerId)) return
                    relayPeerKeys[fromPeerId] = sharedKey
                    relayPeerPubKeys.put(fromPeerId, remotePub)?.let { old ->
                        if (old != remotePub) retireRelayPubKey(fromPeerId, old)
                    }
                    if (sigVerified) authenticatedRelayPeers.add(fromPeerId)
                    seenRelayMsgIds.remove(fromPeerId)
                    inboundChunkBuffers.keys.removeIf { it.startsWith("$fromPeerId:") }
                    peerSafetyCodes[fromPeerId] = PeerChannelCrypto.computeSafetyCode(
                        peerIdA = localPeerId,
                        pubKeyA = ks.pubEncoded,
                        peerIdB = fromPeerId,
                        pubKeyB = remotePub
                    )
                    becameConnected = relayConnectedPeers.add(fromPeerId)
                    val q = pendingOutbound.remove(fromPeerId)
                    if (q != null) {
                        val drained = mutableListOf<ByteArray>()
                        while (true) {
                            drained += q.poll() ?: break
                        }
                        queuedToFlush = drained
                    }
                }
                    // Announced under the generation lock, so a retirement's "lost" can't come first.
                    if (becameConnected) connListener?.invoke(fromPeerId, true)
                }
                safetyCodesListener()
                for (raw in queuedToFlush) {
                    sendEncryptedRelayBytes(fromPeerId, sharedKey, raw)
                }
                flushDeferredReconnectDepartures(completedPeerId = fromPeerId, gen = gen)
            }

            "d" -> {
                val sharedKey = relayPeerKeys[fromPeerId] ?: return
                val msgId = payload.optInt("id", -1)
                val idx = payload.optInt("i", 0)
                val total = payload.optInt("n", 1)
                val dataB64 = payload.optString("b")
                if (msgId < 0 || total <= 0 || total > MAX_RELAY_FRAGMENTS || idx < 0 || idx >= total ||
                    dataB64.isBlank() || dataB64.length > 48 * 1024
                ) return
                if (isRelayMsgIdSeen(fromPeerId, msgId)) return

                val chunkBytes = runCatching { Base64.getUrlDecoder().decode(dataB64) }.getOrNull() ?: return
                val fullCiphertext = if (total == 1) {
                    if (chunkBytes.size > MAX_RELAY_CIPHERTEXT_BYTES) return
                    chunkBytes
                } else {
                    val bufKey = "$fromPeerId:$msgId"
                    if (!inboundChunkBuffers.containsKey(bufKey) && inboundChunkBuffers.size >= 32) {
                        // Drop stale incomplete buffer to bound heap usage against chunk-flood DoS
                        inboundChunkBuffers.keys.firstOrNull()?.let { inboundChunkBuffers.remove(it) }
                    }
                    val parts = inboundChunkBuffers.computeIfAbsent(bufKey) { ConcurrentHashMap() }
                    parts[idx] = chunkBytes
                    if (parts.size < total) return
                    inboundChunkBuffers.remove(bufKey)
                    val out = ByteArrayOutputStream()
                    var totalBytes = 0
                    for (i in 0 until total) {
                        val part = parts[i] ?: return
                        totalBytes += part.size
                        if (totalBytes > MAX_RELAY_CIPHERTEXT_BYTES) return
                        out.write(part)
                    }
                    out.toByteArray()
                }

                val aad = relayDataAad(fromPeerId = fromPeerId, toPeerId = localPeerId, msgId = msgId)
                val plaintext = runCatching {
                    PeerChannelCrypto.decrypt(sharedKey, fullCiphertext, aad)
                }.getOrNull() ?: return
                // Record msgId only AFTER AES-GCM authentication succeeds (with msgId bound in AAD)
                // so neither forged frames nor relay-rewritten msgIds can bypass replay protection.
                if (!recordRelayMsgIdIfNew(fromPeerId, msgId)) return
                val msg = runCatching { WireCodec.decode(plaintext) }.getOrNull() ?: return
                msgListener?.invoke(fromPeerId, msg)
            }
        }
    }

    private fun sendEncryptedRelayBytes(targetPeerId: String, key: SecretKey, rawWireBytes: ByteArray) {
        val msgId = nextMsgId.getAndIncrement()
        val aad = relayDataAad(fromPeerId = localPeerId, toPeerId = targetPeerId, msgId = msgId)
        val ciphertext = PeerChannelCrypto.encrypt(key, rawWireBytes, aad)
        if (ciphertext.size > MAX_RELAY_CIPHERTEXT_BYTES) {
            // The receiver would drop it; refuse before emitting any fragment.
            return
        }
        val totalChunks = ((ciphertext.size + RELAY_CHUNK_RAW_BYTES - 1) / RELAY_CHUNK_RAW_BYTES).coerceAtLeast(1)

        for (i in 0 until totalChunks) {
            val start = i * RELAY_CHUNK_RAW_BYTES
            val end = minOf(ciphertext.size, start + RELAY_CHUNK_RAW_BYTES)
            val slice = ciphertext.copyOfRange(start, end)
            val payload = JSONObject().apply {
                put("mcg_relay", true)
                put("k", "d")
                put("id", msgId)
                put("i", i)
                put("n", totalChunks)
                put("b", Base64.getUrlEncoder().withoutPadding().encodeToString(slice))
            }
            // Stop after the first rejected fragment: the link is being torn down and reconnected.
            if (!sendEnvelope(targetPeerId = targetPeerId, payload = payload)) return
        }
    }

    /** Optional envelope loopback hook for unit tests without a live WebSocket server. */
    internal var relayEnvelopeSenderForTests: ((targetPeerId: String, payload: JSONObject) -> Boolean)? = null

    /** The same for commands to the relay itself. */
    internal var relayCommandSenderForTests: ((command: JSONObject) -> Boolean)? = null

    private fun sendEnvelope(targetPeerId: String, payload: JSONObject): Boolean {
        relayEnvelopeSenderForTests?.let { return it(targetPeerId, payload) }
        val (ws, gen) = synchronized(relayLock) { relaySocket to relaySocketGen }
        if (ws == null) return false
        val sent = ws.send(JSONObject().apply {
            put("type", "relay")
            put("target", targetPeerId)
            put("payload", payload)
        }.toString())
        if (!sent) {
            // OkHttp rejects a send when its outgoing buffer is full (and starts a graceful close) or the
            // socket is closing: treat it as a failed link and go through reconnect + resync.
            if (retireRelayGeneration(gen)) {
                runCatching { ws.cancel() }
                if (!closed.get()) scheduleRelayReconnect()
            }
        }
        return sent
    }

    /**
     * Drops every relay peer channel after a LOCAL link loss. This is not a membership change, so
     * peers are not reported as departed (a dropped host must not trigger host election); the server's
     * `peer_left` events, or the member list after rejoining, report real departures.
     */
    internal fun disconnectAllRelayPeers() {
        val peers: List<String>
        synchronized(reconnectDepartureLock) {
            linkDown = true
            peers = relayConnectedPeers.toList()
            relayConnectedPeers.clear()
            peersLostInOutage.addAll(peers)
            peersLostInOutage.addAll(pendingDepartedAfterReconnect)
            peersLostInOutage.addAll(relistedAwaitingKx)
            relistedAwaitingKx.clear()
            peersLostInOutage.addAll(departuresInFlight.keys)
            departuresInFlight.clear()
            currentRoomMembers.clear()
            pendingDepartedAfterReconnect.clear()
            reconnectAwaitPeers.clear()
            pendingReconnectNotify = false
            reconnectNotifyPeerId = null
        }
        relayPeerKeys.clear()
        relayPeerPubKeys.clear()
        // Retired keys outlive a connection outage: a captured key exchange must not be replayable
        // on the next connection. They are cleared only when the relay session closes.
        authenticatedRelayPeers.clear()
        seenRelayMsgIds.clear()
        peerSafetyCodes.clear()
        sentKxToPeers.clear()
        pendingOutbound.clear()
        inboundChunkBuffers.clear()
        safetyCodesListener()
        for (peer in peers) {
            connListener?.invoke(peer, false)
        }
    }

    // ---- Mode 2: Zero-Server Manual Invite/Reply Token (MCG2: STUN + UDP/TCP Direct Link) ----

    fun createZeroServerOfferToken(
        remotePeerPlaceholderId: String,
        onTokenReady: (inviteToken: String) -> Unit
    ) {
        directLink.createOfferToken(remotePeerPlaceholderId, onTokenReady)
    }

    fun acceptZeroServerOfferAndCreateAnswerToken(
        inviteToken: String,
        onAnswerTokenReady: (answerToken: String, remotePeerId: String) -> Unit
    ) {
        directLink.acceptOfferAndCreateAnswerToken(inviteToken, onAnswerTokenReady)
    }

    fun completeZeroServerHandshake(remotePeerPlaceholderId: String, answerToken: String) {
        directLink.completeHandshake(remotePeerPlaceholderId, answerToken)
    }

    // ---- PeerTransport Implementation ----

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        if (closed.get()) return
        val raw = WireCodec.encode(message)
        if (directLink.sendToPeer(targetPeerId, raw)) return

        val readyKey: SecretKey? = synchronized(peerLock(targetPeerId)) {
            val key = relayPeerKeys[targetPeerId]
            if (key != null) {
                key
            } else {
                if (relaySocket != null && (pendingOutbound.containsKey(targetPeerId) || pendingOutbound.size < 32)) {
                    val queue = pendingOutbound.computeIfAbsent(targetPeerId) { ConcurrentLinkedQueue() }
                    while (queue.size >= 64) {
                        queue.poll() ?: break
                    }
                    queue.add(raw)
                }
                null
            }
        }
        if (readyKey != null) {
            sendEncryptedRelayBytes(targetPeerId, readyKey, raw)
        }
    }

    override fun broadcast(message: TableMessage) {
        if (closed.get()) return
        val raw = WireCodec.encode(message)
        val directPeers = directLink.connectedPeerIds()
        for (peerId in directPeers) {
            directLink.sendToPeer(peerId, raw)
        }
        for (peerId in relayConnectedPeers) {
            if (peerId !in directPeers) {
                val key = relayPeerKeys[peerId] ?: continue
                sendEncryptedRelayBytes(peerId, key, raw)
            }
        }
    }

    override fun setMessageListener(listener: (String, TableMessage) -> Unit) {
        msgListener = listener
    }

    override fun connectedPeerIds(): Set<String> =
        relayConnectedPeers + directLink.connectedPeerIds()

    fun closeAll() {
        if (!closed.compareAndSet(false, true)) return
        lastRoomCode = null
        runCatching { reconnectScheduler.shutdownNow() }
        relaySocket?.close(1000, "closed")
        relaySocket = null
        synchronized(reconnectDepartureLock) {
            currentRoomMembers.clear()
            pendingDepartedAfterReconnect.clear()
            relistedAwaitingKx.clear()
            reconnectAwaitPeers.clear()
            pendingReconnectNotify = false
            reconnectNotifyPeerId = null
        }
        peersLostInOutage.clear()
        relayConnectedPeers.clear()
        relayPeerKeys.clear()
        relayPeerPubKeys.clear()
        retiredRelayPubKeys.clear()
        authenticatedRelayPeers.clear()
        seenRelayMsgIds.clear()
        peerSafetyCodes.clear()
        sentKxToPeers.clear()
        pendingOutbound.clear()
        inboundChunkBuffers.clear()
        directLink.closeAll()
    }
}
