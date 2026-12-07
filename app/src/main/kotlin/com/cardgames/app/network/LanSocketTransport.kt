package com.cardgames.app.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey

/**
 * Pure-JVM E2E framing helper for [LanSocketTransport] using ephemeral ECDH P-256 + AES-256-GCM.
 * Ensures passive Wi-Fi observers on the same LAN cannot inspect or forge TableMessage payloads.
 */
internal object LanFrameCrypto {
    private val AAD_LAN = "MCG-LAN-TCP-V1".toByteArray(Charsets.UTF_8)

    fun seal(sharedKey: SecretKey, rawMessageBytes: ByteArray): ByteArray =
        PeerChannelCrypto.encrypt(sharedKey, rawMessageBytes, AAD_LAN)

    fun open(sharedKey: SecretKey, encryptedFrame: ByteArray): ByteArray =
        PeerChannelCrypto.decrypt(sharedKey, encryptedFrame, AAD_LAN)
}

/**
 * Local Wi-Fi P2P Transport using Android NSD (mDNS) + E2E-encrypted length-prefixed TCP sockets.
 * Scales cleanly to 24-32+ peers on the same Wi-Fi without requiring Google Play Services.
 */
class LanSocketTransport(
    context: Context,
    override val localPeerId: String,
    private val displayName: String,
    private val localPrivateKeyHex: String? = null
) : PeerTransport {

    companion object {
        const val SERVICE_TYPE = "_cardgames._tcp."
        const val DEFAULT_LAN_PORT = 41928
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val MAX_PEERS = 32
        private val RECONNECT_BACKOFF_MS = longArrayOf(1_000L, 2_000L, 4_000L)

        fun resolveLocalIpv4Address(): String? = runCatching {
            val ifaces = java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is java.net.Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (LocalWebHostServer.isStrictLocalIpOrLoopback(host)) {
                            return@runCatching host
                        }
                    }
                }
            }
            null
        }.getOrNull()
    }

    private val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val ioExecutor = ThreadPoolExecutor(
        0,
        48,
        30L,
        TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue(),
        ThreadPoolExecutor.AbortPolicy()
    )
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val reconnectScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val localKeyPair = PeerChannelCrypto.generateEphemeralKeyPair()
    private val localPubKeyEncoded = PeerChannelCrypto.encodePublicKey(localKeyPair)

    private val peerSockets = ConcurrentHashMap<String, Socket>()
    private val peerOutputs = ConcurrentHashMap<String, DataOutputStream>()
    private val peerKeys = ConcurrentHashMap<String, SecretKey>()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var running = false
    @Volatile private var isHostMode = false
    @Volatile private var lastHostAddress: String? = null
    @Volatile private var lastHostPort: Int = -1
    @Volatile private var lastConnectErrorCallback: ((String) -> Unit)? = null
    private val reconnectAttempt = AtomicInteger(0)
    private val hostStartGeneration = AtomicInteger(0)

    val localBoundPort: Int
        get() = serverSocket?.localPort ?: 0

    @Volatile private var msgListener: ((String, TableMessage) -> Unit)? = null
    @Volatile private var disconnectListener: ((String) -> Unit)? = null
    @Volatile private var reconnectListener: (() -> Unit)? = null

    @Volatile private var registrationListener: NsdManager.RegistrationListener? = null
    @Volatile private var discoveryListener: NsdManager.DiscoveryListener? = null

    data class DiscoveredLanLobby(val serviceName: String, val host: InetAddress, val port: Int)

    fun startHosting(
        serviceLabel: String? = null,
        onStarted: (port: Int) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val gen = hostStartGeneration.incrementAndGet()
        running = true
        isHostMode = true
        try {
            ioExecutor.execute {
                var ss: ServerSocket? = null
                try {
                    if (!running || hostStartGeneration.get() != gen) return@execute
                    ss = ServerSocket(0)
                    if (!running || hostStartGeneration.get() != gen) {
                        runCatching { ss.close() }
                        return@execute
                    }
                    serverSocket = ss
                    val boundPort = ss.localPort
                    registerNsdService(
                        port = boundPort,
                        serviceLabel = serviceLabel,
                        onRegistered = {
                            if (running && hostStartGeneration.get() == gen) {
                                onStarted(boundPort)
                            }
                        },
                        onRegistrationError = { err ->
                            if (running && hostStartGeneration.get() == gen) {
                                onError(err)
                            }
                        }
                    )
                    while (running && hostStartGeneration.get() == gen && !ss.isClosed) {
                        val accepted = ss.accept()
                        if (peerSockets.size >= MAX_PEERS) {
                            runCatching { accepted.close() }
                            continue
                        }
                        handleAcceptedSocket(accepted, isReconnect = false)
                    }
                } catch (e: Exception) {
                    runCatching { ss?.close() }
                    if (running && hostStartGeneration.get() == gen) onError(e.message ?: "LAN host failed")
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            onError("LAN worker pool saturated")
        }
    }

    fun startDiscovery(
        onLobbyFound: (DiscoveredLanLobby) -> Unit,
        onLobbyLost: (serviceName: String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        stopDiscovery()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType == SERVICE_TYPE) {
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val host = info.host ?: return
                            val hostAddr = host.hostAddress ?: return
                            if (info.port !in 1..65535 || !LocalWebHostServer.isStrictLocalIpOrLoopback(hostAddr)) {
                                return
                            }
                            onLobbyFound(DiscoveredLanLobby(info.serviceName, host, info.port))
                        }
                    })
                }
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                onLobbyLost(serviceInfo.serviceName)
            }
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = onError("NSD discovery failed ($errorCode)")
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        discoveryListener = listener
        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopDiscovery() {
        val current = discoveryListener ?: return
        discoveryListener = null
        runCatching { nsdManager.stopServiceDiscovery(current) }
    }

    fun connectToHost(
        host: String,
        port: Int,
        onConnected: (hostPeerId: String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cleanHost = host.trim()
        if (port !in 1..65535 || !LocalWebHostServer.isStrictLocalIpOrLoopback(cleanHost)) {
            onError("Refusing non-local LAN host or invalid port")
            return
        }
        running = true
        isHostMode = false
        lastHostAddress = cleanHost
        lastHostPort = port
        lastConnectErrorCallback = onError
        reconnectAttempt.set(0)
        dialHost(cleanHost, port, isReconnect = false, onConnected = onConnected, onError = onError)
    }

    private fun dialHost(
        host: String,
        port: Int,
        isReconnect: Boolean,
        onConnected: (hostPeerId: String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (port !in 1..65535 || !LocalWebHostServer.isStrictLocalIpOrLoopback(host)) {
            if (!isReconnect) onError("Refusing non-local LAN host or invalid port")
            return
        }
        try {
            ioExecutor.execute {
                val socket = Socket()
                try {
                    socket.connect(java.net.InetSocketAddress(host, port), HANDSHAKE_TIMEOUT_MS)
                    handleAcceptedSocket(
                        socket = socket,
                        isReconnect = isReconnect,
                        onHandshakeSucceeded = onConnected,
                        onHandshakeFailed = { reason ->
                            if (!isReconnect) onError(reason)
                        }
                    )
                } catch (e: Exception) {
                    runCatching { socket.close() }
                    if (isReconnect) {
                        scheduleClientReconnect()
                    } else {
                        onError(e.message ?: "LAN connect failed")
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            if (!isReconnect) onError("LAN worker pool saturated")
        }
    }

    private fun scheduleClientReconnect() {
        val host = lastHostAddress ?: return
        val port = lastHostPort
        if (!running || isHostMode || port <= 0) return
        val attempt = reconnectAttempt.getAndIncrement()
        if (attempt >= RECONNECT_BACKOFF_MS.size) {
            lastConnectErrorCallback?.invoke("Lost connection to LAN host after ${RECONNECT_BACKOFF_MS.size} reconnect attempts")
            return
        }
        val delayMs = RECONNECT_BACKOFF_MS[attempt]
        runCatching {
            reconnectScheduler.schedule(
                {
                    if (running && !isHostMode) {
                        dialHost(host, port, isReconnect = true)
                    }
                },
                delayMs,
                TimeUnit.MILLISECONDS
            )
        }
    }

    private fun registerNsdService(
        port: Int,
        serviceLabel: String? = null,
        onRegistered: () -> Unit = {},
        onRegistrationError: (String) -> Unit = {}
    ) {
        val rawLabel = serviceLabel?.takeIf { it.isNotBlank() } ?: "MCG-$displayName"
        val safeServiceName = LobbyBeaconCodec.truncateUtf8Bytes(rawLabel, LobbyBeaconCodec.MAX_DNS_SD_BYTES)
            .ifBlank { "MCG-Host" }
        val info = NsdServiceInfo().apply {
            serviceName = safeServiceName
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                onRegistered()
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                onRegistrationError("LAN service registration failed ($errorCode)")
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        runCatching {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            onRegistrationError(err.message ?: "LAN service registration failed")
        }
    }

    private val peerRegisterLock = Any()

    private fun handleAcceptedSocket(
        socket: Socket,
        isReconnect: Boolean,
        onHandshakeSucceeded: (String) -> Unit = {},
        onHandshakeFailed: (String) -> Unit = {}
    ) {
        try {
            ioExecutor.execute {
                var remotePeerId: String? = null
                var registeredOutput: DataOutputStream? = null
                var registeredKey: SecretKey? = null
                var handshakeDone = false
                try {
                    // Enforce handshake timeout so slowloris LAN connections cannot hold threads open indefinitely
                    socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                    val input = DataInputStream(socket.getInputStream())
                    val output = DataOutputStream(socket.getOutputStream())
                    // 1. Exchange Ed25519 peerId greeting + Ed25519-authenticated ephemeral ECDH P-256 public key
                    val lanSig = localPrivateKeyHex?.let { priv ->
                        PeerChannelCrypto.signKeyExchange(
                            roomCode = "LAN",
                            senderPeerId = localPeerId,
                            targetPeerId = "LAN",
                            senderEphemeralPubEncoded = localPubKeyEncoded,
                            senderPrivateKeyHex = priv
                        )
                    }
                    val pubWire = if (!lanSig.isNullOrBlank()) "$localPubKeyEncoded|$lanSig" else localPubKeyEncoded
                    val idBytes = localPeerId.toByteArray(Charsets.UTF_8)
                    val pubBytes = pubWire.toByteArray(Charsets.UTF_8)
                    output.writeInt(idBytes.size)
                    output.write(idBytes)
                    output.writeInt(pubBytes.size)
                    output.write(pubBytes)
                    output.flush()

                    val remoteIdLen = input.readInt()
                    if (remoteIdLen !in 1..512) return@execute
                    val remoteIdBytes = ByteArray(remoteIdLen)
                    input.readFully(remoteIdBytes)
                    val peerId = remoteIdBytes.toString(Charsets.UTF_8).trim()
                    if (peerId.isEmpty() || peerId == localPeerId || peerId.any { it.isISOControl() }) return@execute

                    val remotePubLen = input.readInt()
                    if (remotePubLen !in 1..1024) return@execute
                    val remotePubBytes = ByteArray(remotePubLen)
                    input.readFully(remotePubBytes)
                    val remotePubWire = remotePubBytes.toString(Charsets.UTF_8)
                    val pipeIdx = remotePubWire.indexOf('|')
                    val remotePubEncoded = if (pipeIdx > 0) remotePubWire.substring(0, pipeIdx) else remotePubWire
                    val remoteSigHex = if (pipeIdx > 0) remotePubWire.substring(pipeIdx + 1).trim() else ""
                    if (remotePubEncoded.isBlank() || remotePubEncoded == localPubKeyEncoded) return@execute

                    val requireAuth = !localPrivateKeyHex.isNullOrBlank() && PeerChannelCrypto.isValidEd25519Hex(peerId)
                    if (remoteSigHex.isNotBlank() || requireAuth) {
                        val ok = PeerChannelCrypto.verifyKeyExchange(
                            roomCode = "LAN",
                            senderPeerId = peerId,
                            targetPeerId = "LAN",
                            senderEphemeralPubEncoded = remotePubEncoded,
                            signatureHex = remoteSigHex
                        )
                        if (!ok) return@execute
                    }

                    val sharedKey = PeerChannelCrypto.deriveSharedAesKey(
                        localPrivateKey = localKeyPair.private,
                        remotePublicKeyEncoded = remotePubEncoded,
                        peerIdA = localPeerId,
                        peerIdB = peerId
                    )

                    // Atomically enforce max peers ceiling and prevent hijacking an already-connected live peerId
                    val registered = synchronized(peerRegisterLock) {
                        val existing = peerSockets[peerId]
                        if (existing != null && !existing.isClosed) {
                            false
                        } else if (existing == null && peerSockets.size >= MAX_PEERS) {
                            false
                        } else {
                            peerSockets[peerId] = socket
                            peerOutputs[peerId] = output
                            peerKeys[peerId] = sharedKey
                            true
                        }
                    }
                    if (!registered) return@execute

                    // Clear handshake timeout once authenticated peer loop starts
                    socket.soTimeout = 0
                    remotePeerId = peerId
                    registeredOutput = output
                    registeredKey = sharedKey
                    handshakeDone = true

                    if (!isHostMode) {
                        reconnectAttempt.set(0)
                        if (isReconnect) {
                            reconnectListener?.invoke()
                        } else {
                            onHandshakeSucceeded(peerId)
                        }
                    }

                    while (running && !socket.isClosed) {
                        val len = input.readInt()
                        if (len <= 0 || len > MAX_FRAME_BYTES) break
                        val encryptedPayload = ByteArray(len)
                        input.readFully(encryptedPayload)
                        val plaintext = runCatching { LanFrameCrypto.open(sharedKey, encryptedPayload) }.getOrNull()
                            ?: continue
                        val msg = runCatching { WireCodec.decode(plaintext) }.getOrNull() ?: continue
                        msgListener?.invoke(peerId, msg)
                    }
                } catch (_: Exception) {
                    // Socket closed or handshake failed
                } finally {
                    val droppedPeer = remotePeerId
                    if (droppedPeer != null && peerSockets.remove(droppedPeer, socket)) {
                        registeredOutput?.let { peerOutputs.remove(droppedPeer, it) }
                        registeredKey?.let { peerKeys.remove(droppedPeer, it) }
                        if (running) {
                            disconnectListener?.invoke(droppedPeer)
                        }
                    }
                    runCatching { socket.close() }
                    if (!handshakeDone && !isHostMode && !isReconnect && running) {
                        onHandshakeFailed("LAN handshake failed")
                    } else if (running && !isHostMode && handshakeDone) {
                        scheduleClientReconnect()
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            runCatching { socket.close() }
            if (!isHostMode && !isReconnect) {
                onHandshakeFailed("LAN worker pool saturated")
            }
        }
    }

    private fun enqueuePeerWrite(peerId: String, out: DataOutputStream, sealed: ByteArray) {
        if (!running) return
        runCatching {
            sendExecutor.execute {
                if (!running) return@execute
                val ok = runCatching {
                    synchronized(out) {
                        out.writeInt(sealed.size)
                        out.write(sealed)
                        out.flush()
                    }
                }.isSuccess
                if (!ok) {
                    // Treat write failure as a connection failure so peers never silently diverge.
                    peerSockets[peerId]?.let { sock -> runCatching { sock.close() } }
                }
            }
        }
    }

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        val out = peerOutputs[targetPeerId] ?: return
        val key = peerKeys[targetPeerId] ?: return
        val sealed = LanFrameCrypto.seal(key, WireCodec.encode(message))
        enqueuePeerWrite(targetPeerId, out, sealed)
    }

    override fun broadcast(message: TableMessage) {
        val raw = WireCodec.encode(message)
        for ((peerId, out) in peerOutputs.entries) {
            val key = peerKeys[peerId] ?: continue
            val sealed = LanFrameCrypto.seal(key, raw)
            enqueuePeerWrite(peerId, out, sealed)
        }
    }

    override fun setMessageListener(listener: (String, TableMessage) -> Unit) {
        msgListener = listener
    }

    override fun setConnectionLifecycleListener(
        onPeerDisconnected: (peerId: String) -> Unit,
        onReconnected: () -> Unit
    ) {
        disconnectListener = onPeerDisconnected
        reconnectListener = onReconnected
    }

    override fun connectedPeerIds(): Set<String> = peerSockets.keys.toSet()

    fun stopAll() {
        hostStartGeneration.incrementAndGet()
        running = false
        lastHostAddress = null
        lastHostPort = -1
        lastConnectErrorCallback = null
        registrationListener?.let { runCatching { nsdManager.unregisterService(it) } }
        registrationListener = null
        stopDiscovery()
        runCatching { serverSocket?.close() }
        serverSocket = null
        peerSockets.values.forEach { runCatching { it.close() } }
        peerSockets.clear()
        peerOutputs.clear()
        peerKeys.clear()
        runCatching { reconnectScheduler.shutdownNow() }
        runCatching { sendExecutor.shutdownNow() }
    }
}
