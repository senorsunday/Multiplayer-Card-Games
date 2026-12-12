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

    /**
     * Seals one frame of a connection, binding it to its sender and per-direction sequence number so a
     * frame cannot be replayed, reordered, or reflected back on the same connection.
     */
    fun sealFrame(sharedKey: SecretKey, senderPeerId: String, seq: Long, rawMessageBytes: ByteArray): ByteArray =
        PeerChannelCrypto.encrypt(sharedKey, rawMessageBytes, frameAad(senderPeerId, seq))

    fun openFrame(sharedKey: SecretKey, senderPeerId: String, seq: Long, encryptedFrame: ByteArray): ByteArray =
        PeerChannelCrypto.decrypt(sharedKey, encryptedFrame, frameAad(senderPeerId, seq))

    private fun frameAad(senderPeerId: String, seq: Long): ByteArray =
        "MCG-LAN-TCP-V2|$senderPeerId|$seq".toByteArray(Charsets.UTF_8)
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
        /** Closes LAN sockets whose whole handshake runs past its deadline. Shared, daemon. */
        private val handshakeWatchdog: java.util.concurrent.ScheduledExecutorService by lazy {
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "lan-handshake-watchdog").apply { isDaemon = true }
            }
        }
        const val SERVICE_TYPE = "_cardgames._tcp."
        const val DEFAULT_LAN_PORT = 41928
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val MAX_PEERS = 32
        private const val MAX_QUEUED_FRAMES_PER_PEER = 256
        private val LAN_KEY_CONFIRM = "MCG-LAN-KEY-CONFIRM-V1".toByteArray(Charsets.UTF_8)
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
    private val reconnectScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    /**
     * One authenticated TCP connection. Its frames are sealed and written in order by its own bounded
     * writer, so a peer that stops reading only stalls (and eventually loses) its own connection.
     */
    private class LanConnection(
        val peerId: String,
        val socket: Socket,
        val output: DataOutputStream,
        val key: SecretKey
    ) {
        /** Next outbound frame sequence (0 is the key confirmation); only touched by [writer]. */
        var nextSendSeq = 1L
        val writer = ThreadPoolExecutor(
            1,
            1,
            30L,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(MAX_QUEUED_FRAMES_PER_PEER),
            ThreadPoolExecutor.AbortPolicy()
        ).apply { allowCoreThreadTimeOut(true) }
    }

    private val peerConnections = ConcurrentHashMap<String, LanConnection>()
    /** Sockets still in the handshake, so [stopAll] can close them too. */
    private val pendingSockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    /** Bumped by [stopAll]; handshakes that started in an older lifecycle never register. */
    private val lifecycleGeneration = AtomicInteger(0)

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
    @Volatile private var discoveryPendingResolves: MutableSet<String>? = null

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
                    val server = ServerSocket(0)
                    ss = server
                    if (!running || hostStartGeneration.get() != gen) {
                        runCatching { server.close() }
                        return@execute
                    }
                    // Publish under the same lock stopAll() takes, so a Stop either comes first (and this
                    // worker gives up) or sees this socket and closes it.
                    val owned = synchronized(peerRegisterLock) {
                        (running && hostStartGeneration.get() == gen).also { if (it) serverSocket = server }
                    }
                    if (!owned) {
                        runCatching { server.close() }
                        return@execute
                    }
                    val boundPort = server.localPort
                    val registration = registerNsdService(
                        port = boundPort,
                        serviceLabel = serviceLabel,
                        onRegistered = {
                            if (running && hostStartGeneration.get() == gen) {
                                onStarted(boundPort)
                            }
                        },
                        onRegistrationError = { err ->
                            if (running && hostStartGeneration.get() == gen) {
                                // Do not leave an unadvertised listener (and its accept loop) running.
                                stopAll()
                                onError(err)
                            }
                        }
                    )
                    if (!running || hostStartGeneration.get() != gen) {
                        // A Stop ran while this registered: withdraw this worker's own advertisement and socket.
                        runCatching { nsdManager.unregisterService(registration) }
                        if (registrationListener === registration) registrationListener = null
                        runCatching { server.close() }
                        return@execute
                    }
                    while (running && hostStartGeneration.get() == gen && !server.isClosed) {
                        val accepted = server.accept()
                        if (peerConnections.size >= MAX_PEERS) {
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
        // Service names with a resolve in flight; cleared on loss and when this scan stops.
        val pendingResolves: MutableSet<String> = ConcurrentHashMap.newKeySet()
        discoveryPendingResolves = pendingResolves
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType == SERVICE_TYPE) {
                    val serviceName = serviceInfo.serviceName
                    pendingResolves.add(serviceName)
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            pendingResolves.remove(serviceName)
                        }
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            // Drop resolutions for services already reported lost, or from a stopped scan.
                            if (!pendingResolves.remove(serviceName)) return
                            @Suppress("DEPRECATION")
                            val host = info.host ?: return
                            // hostAddress keeps any IPv6 %scope; the locality check validates the literal itself.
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
                pendingResolves.remove(serviceInfo.serviceName)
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
        discoveryPendingResolves?.clear()
        discoveryPendingResolves = null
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
            if (isReconnect) scheduleClientReconnect() else onError("LAN worker pool saturated")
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
    ): NsdManager.RegistrationListener {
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
        return listener
    }

    private val peerRegisterLock = Any()

    private fun handleAcceptedSocket(
        socket: Socket,
        isReconnect: Boolean,
        onHandshakeSucceeded: (String) -> Unit = {},
        onHandshakeFailed: (String) -> Unit = {}
    ) {
        val startGeneration = lifecycleGeneration.get()
        pendingSockets.add(socket)
        try {
            ioExecutor.execute {
                var registeredConnection: LanConnection? = null
                var handshakeDone = false
                // One deadline for the whole handshake: a peer that keeps trickling bytes in can't hold
                // this worker past it, since each read's own timeout restarts on every byte.
                val handshakeFinished = java.util.concurrent.atomic.AtomicBoolean(false)
                val deadline = handshakeWatchdog.schedule({
                    if (!handshakeFinished.get()) runCatching { socket.close() }
                }, HANDSHAKE_TIMEOUT_MS.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
                try {
                    // Enforce handshake timeout so slowloris LAN connections cannot hold threads open indefinitely
                    socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                    val input = DataInputStream(socket.getInputStream())
                    val output = DataOutputStream(socket.getOutputStream())
                    // Fresh ephemeral ECDH key per connection, so every connection derives a new frame key.
                    val connKeyPair = PeerChannelCrypto.generateEphemeralKeyPair()
                    val connPubEncoded = PeerChannelCrypto.encodePublicKey(connKeyPair)
                    // 1. Exchange Ed25519 peerId greeting + Ed25519-authenticated ephemeral ECDH P-256 public key
                    val lanSig = localPrivateKeyHex?.let { priv ->
                        PeerChannelCrypto.signKeyExchange(
                            roomCode = "LAN",
                            senderPeerId = localPeerId,
                            targetPeerId = "LAN",
                            senderEphemeralPubEncoded = connPubEncoded,
                            senderPrivateKeyHex = priv
                        )
                    }
                    val pubWire = if (!lanSig.isNullOrBlank()) "$connPubEncoded|$lanSig" else connPubEncoded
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
                    if (remotePubEncoded.isBlank() || remotePubEncoded == connPubEncoded) return@execute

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
                        localPrivateKey = connKeyPair.private,
                        remotePublicKeyEncoded = remotePubEncoded,
                        peerIdA = localPeerId,
                        peerIdB = peerId
                    )

                    // 2. Key confirmation: a replayed greeting cannot produce this frame, because only the
                    // holder of the advertised ephemeral private key can derive this connection's key.
                    val confirmOut = LanFrameCrypto.sealFrame(sharedKey, localPeerId, 0L, LAN_KEY_CONFIRM)
                    output.writeInt(confirmOut.size)
                    output.write(confirmOut)
                    output.flush()
                    val confirmLen = input.readInt()
                    if (confirmLen !in 1..1024) return@execute
                    val confirmIn = ByteArray(confirmLen)
                    input.readFully(confirmIn)
                    val confirmPlain = runCatching { LanFrameCrypto.openFrame(sharedKey, peerId, 0L, confirmIn) }.getOrNull()
                    if (confirmPlain == null || !confirmPlain.contentEquals(LAN_KEY_CONFIRM)) return@execute

                    // Atomically enforce max peers ceiling, prevent hijacking an already-connected live peerId,
                    // and refuse registration once stopAll() has ended this lifecycle.
                    val connection = LanConnection(peerId, socket, output, sharedKey)
                    val registered = synchronized(peerRegisterLock) {
                        val existing = peerConnections[peerId]
                        if (!running || lifecycleGeneration.get() != startGeneration) {
                            false
                        } else if (existing != null && !existing.socket.isClosed) {
                            false
                        } else if (existing == null && peerConnections.size >= MAX_PEERS) {
                            false
                        } else {
                            peerConnections[peerId] = connection
                            true
                        }
                    }
                    if (!registered) {
                        connection.writer.shutdownNow()
                        return@execute
                    }
                    // Own the cleanup first: if the watchdog closes the socket now, the timeout setter
                    // below throws, and the finally block must still remove this peer.
                    registeredConnection = connection
                    pendingSockets.remove(socket)

                    // Clear handshake timeout once authenticated peer loop starts
                    socket.soTimeout = 0
                    handshakeDone = true
                    handshakeFinished.set(true)
                    deadline.cancel(false)

                    if (!isHostMode && running && lifecycleGeneration.get() == startGeneration) {
                        reconnectAttempt.set(0)
                        if (isReconnect) {
                            reconnectListener?.invoke()
                        } else {
                            onHandshakeSucceeded(peerId)
                        }
                    }

                    var expectedRecvSeq = 1L
                    while (running && !socket.isClosed) {
                        val len = input.readInt()
                        if (len <= 0 || len > MAX_FRAME_BYTES) break
                        val encryptedPayload = ByteArray(len)
                        input.readFully(encryptedPayload)
                        val plaintext = runCatching {
                            LanFrameCrypto.openFrame(sharedKey, peerId, expectedRecvSeq, encryptedPayload)
                        }.getOrNull() ?: continue
                        expectedRecvSeq++
                        val msg = runCatching { WireCodec.decode(plaintext) }.getOrNull() ?: continue
                        msgListener?.invoke(peerId, msg)
                    }
                } catch (_: Exception) {
                    // Socket closed or handshake failed
                } finally {
                    deadline.cancel(false)
                    pendingSockets.remove(socket)
                    val dropped = registeredConnection
                    if (dropped != null) {
                        dropped.writer.shutdownNow()
                        if (peerConnections.remove(dropped.peerId, dropped) && running) {
                            disconnectListener?.invoke(dropped.peerId)
                        }
                    }
                    runCatching { socket.close() }
                    if (running && !isHostMode && lifecycleGeneration.get() == startGeneration) {
                        if (handshakeDone || isReconnect) {
                            // A reconnect that reached TCP but failed the handshake keeps retrying too.
                            scheduleClientReconnect()
                        } else {
                            onHandshakeFailed("LAN handshake failed")
                        }
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            pendingSockets.remove(socket)
            runCatching { socket.close() }
            if (!isHostMode) {
                if (isReconnect) scheduleClientReconnect() else onHandshakeFailed("LAN worker pool saturated")
            }
        }
    }

    private fun enqueuePeerWrite(connection: LanConnection, rawMessage: ByteArray) {
        if (!running) return
        try {
            connection.writer.execute {
                if (!running || connection.socket.isClosed) return@execute
                val ok = runCatching {
                    val sealed = LanFrameCrypto.sealFrame(connection.key, localPeerId, connection.nextSendSeq++, rawMessage)
                    connection.output.writeInt(sealed.size)
                    connection.output.write(sealed)
                    connection.output.flush()
                }.isSuccess
                if (!ok) {
                    // Treat write failure as a failure of this connection (not a replacement for the same
                    // peer), so peers never silently diverge.
                    runCatching { connection.socket.close() }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // This peer cannot keep up (or its connection already ended): drop only its connection.
            runCatching { connection.socket.close() }
        }
    }

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        val connection = peerConnections[targetPeerId] ?: return
        enqueuePeerWrite(connection, WireCodec.encode(message))
    }

    override fun broadcast(message: TableMessage) {
        val raw = WireCodec.encode(message)
        for (connection in peerConnections.values) {
            enqueuePeerWrite(connection, raw)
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

    override fun connectedPeerIds(): Set<String> = peerConnections.keys.toSet()

    fun stopAll() {
        hostStartGeneration.incrementAndGet()
        // Same guard as peer registration, so no handshake can register after this point.
        val connections = synchronized(peerRegisterLock) {
            lifecycleGeneration.incrementAndGet()
            running = false
            val current = peerConnections.values.toList()
            peerConnections.clear()
            current
        }
        lastHostAddress = null
        lastHostPort = -1
        lastConnectErrorCallback = null
        registrationListener?.let { runCatching { nsdManager.unregisterService(it) } }
        registrationListener = null
        stopDiscovery()
        runCatching { serverSocket?.close() }
        serverSocket = null
        connections.forEach { connection ->
            connection.writer.shutdownNow()
            runCatching { connection.socket.close() }
        }
        pendingSockets.toList().forEach { runCatching { it.close() } }
        pendingSockets.clear()
        runCatching { reconnectScheduler.shutdownNow() }
    }
}
