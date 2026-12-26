package com.cardgames.app.network

import android.content.Context
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.crypto.hexToBytes
import com.cardgames.core.crypto.toHex
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Offline Proximity P2P Transport backed by Google Nearby Connections (Bluetooth + Wi-Fi Direct).
 * Works with zero internet or Wi-Fi router.
 *
 * Uses [Strategy.P2P_CLUSTER] uniformly for both advertising and discovery so Star/Host-Dealt and
 * Mesh/Private-Shuffling rooms are always mutually discoverable, and binds each Nearby endpoint to
 * its claimed Ed25519 profile ID only after verifying a signature over the UKEY2 session auth token.
 */
class NearbyConnectionsTransport(
    context: Context,
    override val localPeerId: String,
    private val displayName: String,
    @Suppress("UNUSED_PARAMETER") private val useStarStrategy: Boolean = false,
    private val localPrivateKeyHex: String? = null
) : PeerTransport {

    companion object {
        const val SERVICE_ID = "com.cardgames.app.NEARBY_P2P"
        private const val AUTH_FRAME_PREFIX = "MCG-NB-AUTH:"
        private const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024
        private const val MAX_PEERS = 32
        /** How long a connected endpoint may take to deliver a valid identity proof (keyed mode). */
        private const val IDENTITY_PROOF_TIMEOUT_MS = 15_000L

        private val proofTimeoutScheduler: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "nearby-proof-timeout").apply { isDaemon = true }
            }
    }

    private val client: ConnectionsClient = Nearby.getConnectionsClient(context.applicationContext)
    private val pendingEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    /** Hex of each endpoint's raw UKEY2 authentication token (not the 4-digit display code). */
    private val endpointAuthTokens = ConcurrentHashMap<String, String>()
    private val proofDeadlines = ConcurrentHashMap<String, ScheduledFuture<*>>()
    private val endpointToPeerId = ConcurrentHashMap<String, String>()
    private val peerIdToEndpoint = ConcurrentHashMap<String, String>()
    private val pendingConnectCallbacks = ConcurrentHashMap<String, Pair<(String) -> Unit, (String) -> Unit>>()

    @Volatile private var msgListener: ((String, TableMessage) -> Unit)? = null
    @Volatile private var discoveryListener: ((endpointId: String, name: String) -> Unit)? = null
    @Volatile private var disconnectListener: ((String) -> Unit)? = null

    // Always use P2P_CLUSTER so both Host-Dealt and Private-Shuffling tables are discoverable
    // by standard discovery without Strategy mismatch rejections.
    private val strategy: Strategy = Strategy.P2P_CLUSTER

    private val requiresVerifiedIdentity: Boolean get() = !localPrivateKeyHex.isNullOrBlank()

    private fun buildAuthSignPayload(peerId: String, authToken: String): ByteArray =
        "MCG-NEARBY-AUTH-V2:$SERVICE_ID:$peerId:$authToken".toByteArray(Charsets.UTF_8)

    private val proofLock = Any()

    private fun cancelProofDeadline(endpointId: String) {
        proofDeadlines.remove(endpointId)?.cancel(false)
    }

    /** Drops a connected endpoint that never proved its identity, releasing its connection slot. */
    private fun scheduleProofDeadline(endpointId: String) {
        cancelProofDeadline(endpointId)
        val future = runCatching {
            proofTimeoutScheduler.schedule({
                proofDeadlines.remove(endpointId)
                // Timeout and a successful proof compete under one lock: whichever comes first wins.
                val timedOut = synchronized(proofLock) {
                    endpointToPeerId[endpointId] == null && connectedEndpoints.remove(endpointId)
                }
                if (!timedOut) return@schedule
                endpointAuthTokens.remove(endpointId)
                runCatching { client.disconnectFromEndpoint(endpointId) }
                pendingConnectCallbacks.remove(endpointId)?.second?.invoke("Nearby peer did not verify its identity")
            }, IDENTITY_PROOF_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrNull() ?: return
        proofDeadlines[endpointId] = future
    }

    private fun sendIdentityProof(endpointId: String) {
        val privHex = localPrivateKeyHex?.takeIf { it.isNotBlank() } ?: return
        val authToken = endpointAuthTokens[endpointId] ?: return
        val sigHex = runCatching {
            val seed = privHex.hexToBytes()
            try {
                Ed25519.sign(buildAuthSignPayload(localPeerId, authToken), seed).toHex()
            } finally {
                seed.fill(0)
            }
        }.getOrNull() ?: return
        val frame = "$AUTH_FRAME_PREFIX$localPeerId|$sigHex".toByteArray(Charsets.UTF_8)
        client.sendPayload(endpointId, Payload.fromBytes(frame))
    }

    private fun bindVerifiedEndpointPeerId(endpointId: String, claimedPeerId: String, signatureHex: String): Boolean {
        // Only the canonical form binds, so the ID this returns is exactly the one stored.
        val clean = claimedPeerId
        if (clean != clean.trim() || clean.isBlank() || clean == localPeerId || !PeerChannelCrypto.isValidEd25519Hex(clean)) return false
        val authToken = endpointAuthTokens[endpointId] ?: return false
        val verified = runCatching {
            Ed25519.verify(
                buildAuthSignPayload(clean, authToken),
                signatureHex.trim().hexToBytes(),
                clean.hexToBytes()
            )
        }.getOrDefault(false)
        if (!verified) return false
        return synchronized(proofLock) { bindLocked(endpointId, clean) }
    }

    /** Binds a verified ID, unless the proof deadline already dropped this connection. */
    private fun bindLocked(endpointId: String, clean: String): Boolean {
        if (endpointId !in connectedEndpoints) return false
        val alreadyBound = endpointToPeerId[endpointId]
        if (alreadyBound != null) return alreadyBound == clean
        val existingOwner = peerIdToEndpoint.putIfAbsent(clean, endpointId)
        if (existingOwner != null && existingOwner != endpointId) return false
        val prev = endpointToPeerId.putIfAbsent(endpointId, clean)
        if (prev != null && prev != clean) {
            peerIdToEndpoint.remove(clean, endpointId)
            return false
        }
        return true
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            if (bytes.isEmpty() || bytes.size > MAX_PAYLOAD_BYTES) return

            // Intercept Ed25519 identity proof frame before decoding TableMessage frames.
            if (bytes.size <= 512) {
                val prefixBytes = AUTH_FRAME_PREFIX.toByteArray(Charsets.UTF_8)
                if (bytes.size > prefixBytes.size &&
                    bytes.copyOfRange(0, prefixBytes.size).contentEquals(prefixBytes)
                ) {
                    val body = String(bytes, prefixBytes.size, bytes.size - prefixBytes.size, Charsets.UTF_8)
                    val sep = body.indexOf('|')
                    if (sep > 0) {
                        val claimedPeerId = body.substring(0, sep)
                        val sigHex = body.substring(sep + 1)
                        if (bindVerifiedEndpointPeerId(endpointId, claimedPeerId, sigHex)) {
                            cancelProofDeadline(endpointId)
                            pendingConnectCallbacks.remove(endpointId)?.first?.invoke(claimedPeerId)
                        }
                    }
                    return
                }
            }

            // Require verified identity binding whenever localPrivateKeyHex is configured so an
            // unauthenticated Nearby endpoint can never spoof another player's profile ID.
            val verifiedPeerId = endpointToPeerId[endpointId]
            if (verifiedPeerId == null && !localPrivateKeyHex.isNullOrBlank()) {
                return
            }
            val message = runCatching { WireCodec.decode(bytes) }.getOrNull() ?: return
            val senderId = verifiedPeerId ?: endpointId
            msgListener?.invoke(senderId, message)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (connectedEndpoints.size + pendingEndpoints.size >= MAX_PEERS &&
                !connectedEndpoints.contains(endpointId) && !pendingEndpoints.contains(endpointId)
            ) {
                client.rejectConnection(endpointId)
                return
            }
            pendingEndpoints.add(endpointId)
            // Bind identity proofs to the full UKEY2 token: the 4-digit code can repeat across sessions.
            val rawToken: ByteArray? = info.rawAuthenticationToken
            endpointAuthTokens[endpointId] = rawToken?.takeIf { it.isNotEmpty() }?.toHex() ?: info.authenticationDigits
            client.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pendingEndpoints.remove(endpointId)
            if (result.status.isSuccess) {
                connectedEndpoints.add(endpointId)
                sendIdentityProof(endpointId)
                // If running without Ed25519 key (as in tests), complete callback immediately;
                // otherwise callback completes as soon as peer's identity proof verifies, or fails
                // (and the endpoint is released) if no valid proof arrives in time.
                if (!requiresVerifiedIdentity) {
                    pendingConnectCallbacks.remove(endpointId)?.first?.invoke(endpointId)
                } else if (endpointToPeerId[endpointId] == null) {
                    scheduleProofDeadline(endpointId)
                }
            } else {
                cancelProofDeadline(endpointId)
                connectedEndpoints.remove(endpointId)
                endpointAuthTokens.remove(endpointId)
                val peerId = endpointToPeerId.remove(endpointId)
                if (peerId != null) {
                    peerIdToEndpoint.remove(peerId, endpointId)
                }
                pendingConnectCallbacks.remove(endpointId)?.second?.invoke(
                    "Nearby connection failed (${result.status.statusCode})"
                )
            }
        }

        override fun onDisconnected(endpointId: String) {
            cancelProofDeadline(endpointId)
            pendingEndpoints.remove(endpointId)
            connectedEndpoints.remove(endpointId)
            endpointAuthTokens.remove(endpointId)
            pendingConnectCallbacks.remove(endpointId)?.second?.invoke("Nearby peer disconnected")
            val peerId = endpointToPeerId.remove(endpointId)
            if (peerId != null) {
                peerIdToEndpoint.remove(peerId, endpointId)
                disconnectListener?.invoke(peerId)
            } else {
                disconnectListener?.invoke(endpointId)
            }
        }
    }

    fun startAdvertising(
        endpointLabel: String? = null,
        onStarted: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val options = AdvertisingOptions.Builder().setStrategy(strategy).build()
        val label = endpointLabel?.takeIf { it.isNotBlank() } ?: displayName
        client.startAdvertising(label, SERVICE_ID, lifecycleCallback, options)
            .addOnSuccessListener { onStarted() }
            .addOnFailureListener { onError(it.message ?: "Nearby advertising failed") }
    }

    fun startDiscovery(
        onEndpointFound: (String, String) -> Unit,
        onEndpointLost: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        discoveryListener = onEndpointFound
        // Capture the lambda under a distinct name: inside the callback object an unqualified
        // `onEndpointLost(...)` resolves to the override itself and would recurse.
        val endpointLostListener = onEndpointLost
        val options = DiscoveryOptions.Builder().setStrategy(strategy).build()
        client.startDiscovery(
            SERVICE_ID,
            object : EndpointDiscoveryCallback() {
                override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
                    discoveryListener?.invoke(endpointId, info.endpointName)
                }
                override fun onEndpointLost(endpointId: String) {
                    endpointLostListener(endpointId)
                }
            },
            options
        ).addOnFailureListener { onError(it.message ?: "Nearby discovery failed") }
    }

    fun stopDiscovery() {
        client.stopDiscovery()
    }

    /**
     * Stops a discovery-only scanner without `stopAllEndpoints()`, which would forget the discovered
     * endpoints a lobby join is about to request. A scanner never connects or advertises.
     */
    fun stopScanning() {
        discoveryListener = null
        client.stopDiscovery()
    }

    fun requestConnection(
        endpointId: String,
        onConnected: (hostPeerId: String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        pendingConnectCallbacks[endpointId] = onConnected to onError
        client.requestConnection(displayName, endpointId, lifecycleCallback)
            .addOnFailureListener {
                pendingConnectCallbacks.remove(endpointId)
                onError(it.message ?: "Nearby connect failed")
            }
    }

    fun stopAll() {
        proofDeadlines.values.forEach { it.cancel(false) }
        proofDeadlines.clear()
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        pendingEndpoints.clear()
        connectedEndpoints.clear()
        endpointAuthTokens.clear()
        endpointToPeerId.clear()
        peerIdToEndpoint.clear()
        pendingConnectCallbacks.clear()
    }

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        // In keyed mode only verified bindings receive table data; raw endpoint IDs are unverified.
        val endpoint = peerIdToEndpoint[targetPeerId]
            ?: targetPeerId.takeIf { !requiresVerifiedIdentity && it in connectedEndpoints }
            ?: return
        client.sendPayload(endpoint, Payload.fromBytes(WireCodec.encode(message)))
    }

    override fun broadcast(message: TableMessage) {
        val endpoints = if (requiresVerifiedIdentity) {
            peerIdToEndpoint.values.filter { it in connectedEndpoints }.distinct()
        } else {
            (connectedEndpoints + peerIdToEndpoint.values).distinct()
        }
        if (endpoints.isEmpty()) return
        client.sendPayload(endpoints, Payload.fromBytes(WireCodec.encode(message)))
    }

    override fun setMessageListener(listener: (String, TableMessage) -> Unit) {
        msgListener = listener
    }

    override fun setConnectionLifecycleListener(
        onPeerDisconnected: (peerId: String) -> Unit,
        onReconnected: () -> Unit
    ) {
        disconnectListener = onPeerDisconnected
    }

    override val guestsReachOnlyHost: Boolean get() = true

    override fun connectedPeerIds(): Set<String> = peerIdToEndpoint.keys.toSet()
}
