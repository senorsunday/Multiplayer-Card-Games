package com.cardgames.app.network

import android.content.Context
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline Proximity P2P Transport backed by Google Nearby Connections (Bluetooth + Wi-Fi Direct).
 * Works with zero internet or Wi-Fi router.
 */
class NearbyConnectionsTransport(
    context: Context,
    override val localPeerId: String,
    private val displayName: String,
    private val useStarStrategy: Boolean = false
) : PeerTransport {

    companion object {
        const val SERVICE_ID = "com.cardgames.app.NEARBY_P2P"
        private const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024
        private const val MAX_PEERS = 32
    }

    private val client: ConnectionsClient = Nearby.getConnectionsClient(context.applicationContext)
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val endpointToPeerId = ConcurrentHashMap<String, String>()
    private val peerIdToEndpoint = ConcurrentHashMap<String, String>()

    @Volatile private var msgListener: ((String, TableMessage) -> Unit)? = null
    @Volatile private var discoveryListener: ((endpointId: String, name: String) -> Unit)? = null
    @Volatile private var disconnectListener: ((String) -> Unit)? = null

    private val strategy: Strategy
        get() = if (useStarStrategy) Strategy.P2P_STAR else Strategy.P2P_CLUSTER

    private fun bindEndpointPeerId(endpointId: String, claimedPeerId: String): Boolean {
        val clean = claimedPeerId.trim()
        if (clean.isBlank() || clean == localPeerId) return false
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
            val message = runCatching { WireCodec.decode(bytes) }.getOrNull() ?: return
            when (message) {
                is TableMessage.PeerHello -> {
                    if (!bindEndpointPeerId(endpointId, message.peerId)) return
                }
                is TableMessage.LobbySync -> {
                    if (message.hostPeerId.isNotBlank() && !bindEndpointPeerId(endpointId, message.hostPeerId)) return
                }
                else -> Unit
            }
            val peerId = endpointToPeerId[endpointId] ?: endpointId
            msgListener?.invoke(peerId, message)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (connectedEndpoints.size >= MAX_PEERS && !connectedEndpoints.contains(endpointId)) {
                client.rejectConnection(endpointId)
                return
            }
            connectedEndpoints.add(endpointId)
            client.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (!result.status.isSuccess) {
                connectedEndpoints.remove(endpointId)
                val peerId = endpointToPeerId.remove(endpointId)
                if (peerId != null) {
                    peerIdToEndpoint.remove(peerId, endpointId)
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            connectedEndpoints.remove(endpointId)
            val peerId = endpointToPeerId.remove(endpointId)
            if (peerId != null) {
                peerIdToEndpoint.remove(peerId, endpointId)
                disconnectListener?.invoke(peerId)
            } else {
                disconnectListener?.invoke(endpointId)
            }
        }
    }

    fun startAdvertising(endpointLabel: String? = null, onError: (String) -> Unit = {}) {
        val options = AdvertisingOptions.Builder().setStrategy(strategy).build()
        val label = endpointLabel?.takeIf { it.isNotBlank() } ?: displayName
        client.startAdvertising(label, SERVICE_ID, lifecycleCallback, options)
            .addOnFailureListener { onError(it.message ?: "Nearby advertising failed") }
    }

    fun startDiscovery(
        onEndpointFound: (String, String) -> Unit,
        onEndpointLost: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        discoveryListener = onEndpointFound
        val options = DiscoveryOptions.Builder().setStrategy(strategy).build()
        client.startDiscovery(
            SERVICE_ID,
            object : EndpointDiscoveryCallback() {
                override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
                    discoveryListener?.invoke(endpointId, info.endpointName)
                }
                override fun onEndpointLost(endpointId: String) {
                    onEndpointLost(endpointId)
                }
            },
            options
        ).addOnFailureListener { onError(it.message ?: "Nearby discovery failed") }
    }

    fun requestConnection(endpointId: String, onError: (String) -> Unit = {}) {
        client.requestConnection(displayName, endpointId, lifecycleCallback)
            .addOnFailureListener { onError(it.message ?: "Nearby connect failed") }
    }

    fun stopAll() {
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        connectedEndpoints.clear()
        endpointToPeerId.clear()
        peerIdToEndpoint.clear()
    }

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        val endpoint = peerIdToEndpoint[targetPeerId] ?: targetPeerId.takeIf { it in connectedEndpoints } ?: return
        client.sendPayload(endpoint, Payload.fromBytes(WireCodec.encode(message)))
    }

    override fun broadcast(message: TableMessage) {
        val endpoints = (connectedEndpoints + peerIdToEndpoint.values).distinct()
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

    override fun connectedPeerIds(): Set<String> = peerIdToEndpoint.keys.toSet()
}
