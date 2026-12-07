package com.cardgames.app.network

import com.cardgames.core.protocol.TableMessage
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPair
import java.security.SecureRandom
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey

/**
 * Pure-Kotlin zero-server direct P2P link for manual invite/reply token exchange (MCG2 tokens).
 *
 * Replaces WebRTC's ~43 MB native SDP/ICE stack (Issue #25) with:
 *  - Minimal RFC 5389 STUN Binding Request client to discover public UDP reflexive endpoints,
 *  - Compact MCG2 invite/reply tokens carrying ephemeral P-256 ECDH keys + UDP/TCP endpoints,
 *  - Dual-path connection: direct TCP (instant on LAN/reachable IPs) racing simultaneous UDP
 *    NAT hole-punching with lightweight reliable ordered chunking & ACKs,
 *  - End-to-end AES-256-GCM encryption on every packet.
 */
internal class DirectPeerLink(
    private val localPeerId: String,
    private val localKeyPair: KeyPair,
    private val stunUrls: List<String>,
    private val onPeerConnected: (String) -> Unit,
    private val onPeerDisconnected: (String) -> Unit,
    private val onMessage: (String, TableMessage) -> Unit
) {
    companion object {
        private const val TOKEN_PREFIX_V2 = "MCG2:"
        private const val TOKEN_PREFIX_LEGACY = "MCG-SDP1:"
        private const val STUN_MAGIC_COOKIE = 0x2112A442
        private const val STUN_BINDING_REQUEST = 0x0001
        private const val STUN_BINDING_SUCCESS = 0x0101
        private const val STUN_ATTR_MAPPED_ADDRESS = 0x0001
        private const val STUN_ATTR_XOR_MAPPED_ADDRESS = 0x0020
        private const val STUN_TIMEOUT_MS = 1000
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val MAX_TCP_FRAME_BYTES = 2 * 1024 * 1024
        private const val MAX_UDP_CHUNKS = 256
        private const val MAX_INFLIGHT_UDP_MESSAGES = 32
        private const val MAX_COMPLETED_MSG_IDS = 1024
        private const val MAX_INVITE_TOKEN_CHARS = 8 * 1024
        private const val MAX_DIRECT_CANDIDATES = 8
        private const val MAX_DIRECT_SESSIONS = 16
        private const val MAX_PENDING_TCP_CANDIDATES = 4
        private const val UDP_PROTOCOL_VERSION: Byte = 2
        private const val UDP_TYPE_HELLO: Byte = 1
        private const val UDP_TYPE_DATA: Byte = 2
        private const val UDP_TYPE_ACK: Byte = 3
        private const val UDP_TYPE_KEEPALIVE: Byte = 4
        private const val UDP_CHUNK_BYTES = 1024
        private const val UDP_MAX_RETRIES = 25
        private const val PUNCH_MAX_ATTEMPTS = 60
        private const val UDP_KEEPALIVE_INTERVAL_MS = 3_000L
        private const val UDP_PEER_TIMEOUT_MS = 15_000L

        private val AAD_TCP = "MCG-DIRECT-TCP-V2".toByteArray(Charsets.UTF_8)
        private val AAD_UDP = "MCG-DIRECT-UDP-V2".toByteArray(Charsets.UTF_8)
    }

    internal data class InvitePayload(
        val peerId: String,
        val type: String,
        val publicKeyEncoded: String,
        val udpCandidates: List<String>,
        val tcpCandidates: List<String>,
        val nonce: String
    )

    private data class PendingUdpFrame(
        val seq: Int,
        val rawDatagram: ByteArray,
        var retriesLeft: Int = UDP_MAX_RETRIES,
        @Volatile var lastSentMs: Long = 0L
    )

    private class PendingDirectSession(
        val placeholderId: String,
        val localNonce: String,
        val tcpServer: ServerSocket,
        val udpSocket: DatagramSocket,
        val connected: AtomicBoolean = AtomicBoolean(false),
        val closed: AtomicBoolean = AtomicBoolean(false),
        val pendingTcpCount: AtomicInteger = AtomicInteger(0),
        @Volatile var remotePeerId: String? = null,
        @Volatile var remoteNonce: String? = null,
        @Volatile var sharedKey: SecretKey? = null,
        @Volatile var activeTcpSocket: Socket? = null,
        @Volatile var activeTcpOut: DataOutputStream? = null,
        @Volatile var activeUdpRemote: InetSocketAddress? = null,
        @Volatile var lastUdpRxMs: Long = System.currentTimeMillis(),
        @Volatile var lastUdpKeepaliveSentMs: Long = 0L
    ) {
        val nextSeq = AtomicInteger(1)
        val nextMsgId = AtomicInteger(1)
        val nextDeliverMsgId = AtomicInteger(1)
        val minAcceptedMsgId = AtomicInteger(1)
        val pendingAcks = ConcurrentHashMap<Int, PendingUdpFrame>()
        val inboundChunks = ConcurrentHashMap<Int, ConcurrentHashMap<Int, ByteArray>>()
        val readyUdpMessages = ConcurrentHashMap<Int, ByteArray>()
        val completedMsgIds = Collections.newSetFromMap(ConcurrentHashMap<Int, Boolean>())
        val openTcpSockets = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())
    }

    private val ioExecutor = java.util.concurrent.ThreadPoolExecutor(
        0,
        48,
        30L,
        TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue(),
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
    )
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val sessionsByPlaceholder = ConcurrentHashMap<String, PendingDirectSession>()
    private val activeSessionsByPeer = ConcurrentHashMap<String, PendingDirectSession>()
    private val closed = AtomicBoolean(false)

    init {
        scheduler.scheduleWithFixedDelay({ retransmitAndKeepaliveTick() }, 200, 200, TimeUnit.MILLISECONDS)
    }

    private fun submitIo(onRejected: (() -> Unit)? = null, task: () -> Unit): Boolean {
        return try {
            ioExecutor.execute(task)
            true
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            onRejected?.invoke()
            false
        }
    }

    fun createOfferToken(
        remotePeerPlaceholderId: String,
        onTokenReady: (inviteToken: String) -> Unit
    ) {
        submitIo {
            if (closed.get()) return@submitIo
            if (!sessionsByPlaceholder.containsKey(remotePeerPlaceholderId) &&
                sessionsByPlaceholder.size + activeSessionsByPeer.size >= MAX_DIRECT_SESSIONS
            ) return@submitIo
            val session = openLocalSession(remotePeerPlaceholderId)
            try {
                sessionsByPlaceholder.put(remotePeerPlaceholderId, session)?.let { old ->
                    closeSession(old, notify = false)
                }
                val token = buildToken("offer", session)
                startAcceptLoop(session)
                onTokenReady(token)
            } catch (t: Throwable) {
                sessionsByPlaceholder.remove(remotePeerPlaceholderId, session)
                closeSession(session, notify = false)
                throw t
            }
        }
    }

    fun acceptOfferAndCreateAnswerToken(
        inviteToken: String,
        onAnswerTokenReady: (answerToken: String, remotePeerId: String) -> Unit
    ) {
        val offer = decodeToken(inviteToken)
        require(offer.type == "offer") { "Expected an invite offer token" }

        submitIo {
            if (closed.get()) return@submitIo
            if (!activeSessionsByPeer.containsKey(offer.peerId) &&
                sessionsByPlaceholder.size + activeSessionsByPeer.size >= MAX_DIRECT_SESSIONS
            ) return@submitIo
            val session = openLocalSession(offer.peerId)
            try {
                val sharedKey = PeerChannelCrypto.deriveSharedAesKey(
                    localPrivateKey = localKeyPair.private,
                    remotePublicKeyEncoded = offer.publicKeyEncoded,
                    peerIdA = localPeerId,
                    peerIdB = offer.peerId
                )
                session.remotePeerId = offer.peerId
                session.remoteNonce = offer.nonce
                session.sharedKey = sharedKey
                sessionsByPlaceholder.put(offer.peerId, session)?.let { old -> closeSession(old, notify = false) }
                activeSessionsByPeer.put(offer.peerId, session)?.let { old ->
                    if (old !== session) closeSession(old, notify = false)
                }

                val answerToken = buildToken("answer", session)
                startAcceptLoop(session)
                startUdpReceiveLoop(session)
                beginDirectConnect(session, offer)
                onAnswerTokenReady(answerToken, offer.peerId)
            } catch (t: Throwable) {
                sessionsByPlaceholder.remove(offer.peerId, session)
                activeSessionsByPeer.remove(offer.peerId, session)
                closeSession(session, notify = false)
                throw t
            }
        }
    }

    fun completeHandshake(remotePeerPlaceholderId: String, answerToken: String) {
        val answer = decodeToken(answerToken)
        require(answer.type == "answer") { "Expected a reply answer token" }

        // Validate answer key BEFORE removing the pending offer so malformed replies do not destroy it.
        val session = sessionsByPlaceholder[remotePeerPlaceholderId]
            ?: sessionsByPlaceholder[answer.peerId]
            ?: activeSessionsByPeer[answer.peerId]
            ?: error("No pending invite found; create an invite code first")

        val sharedKey = PeerChannelCrypto.deriveSharedAesKey(
            localPrivateKey = localKeyPair.private,
            remotePublicKeyEncoded = answer.publicKeyEncoded,
            peerIdA = localPeerId,
            peerIdB = answer.peerId
        )

        sessionsByPlaceholder.remove(remotePeerPlaceholderId, session)
        sessionsByPlaceholder.remove(answer.peerId, session)
        session.remotePeerId = answer.peerId
        session.remoteNonce = answer.nonce
        session.sharedKey = sharedKey
        activeSessionsByPeer[answer.peerId] = session

        startUdpReceiveLoop(session)
        beginDirectConnect(session, answer)
    }

    fun sendToPeer(targetPeerId: String, payload: ByteArray): Boolean {
        val session = activeSessionsByPeer[targetPeerId] ?: return false
        val key = session.sharedKey ?: return false
        if (!session.connected.get() || session.closed.get()) return false

        val tcpOut = session.activeTcpOut
        if (tcpOut != null) {
            if (payload.size > MAX_TCP_FRAME_BYTES - 64) return false
            return runCatching {
                sendExecutor.execute {
                    if (closed.get() || session.closed.get()) return@execute
                    val encrypted = PeerChannelCrypto.encrypt(key, payload, AAD_TCP)
                    synchronized(tcpOut) {
                        runCatching {
                            tcpOut.writeInt(encrypted.size)
                            tcpOut.write(encrypted)
                            tcpOut.flush()
                        }.onFailure {
                            handleSessionDisconnect(session)
                        }
                    }
                }
                true
            }.getOrDefault(false)
        }

        val udpRemote = session.activeUdpRemote ?: return false
        return sendOverReliableUdp(session, key, udpRemote, payload)
    }

    fun connectedPeerIds(): Set<String> =
        activeSessionsByPeer.filterValues { it.connected.get() && !it.closed.get() }.keys.toSet()

    fun closeAll() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { scheduler.shutdownNow() }
        val all = (sessionsByPlaceholder.values + activeSessionsByPeer.values).toSet()
        sessionsByPlaceholder.clear()
        activeSessionsByPeer.clear()
        all.forEach { closeSession(it, notify = false) }
        runCatching { sendExecutor.shutdownNow() }
        runCatching { ioExecutor.shutdownNow() }
    }

    private fun openLocalSession(placeholderId: String): PendingDirectSession {
        val tcpServer = ServerSocket(0)
        val udpSocket = try {
            DatagramSocket(0)
        } catch (t: Throwable) {
            runCatching { tcpServer.close() }
            throw t
        }
        return PendingDirectSession(
            placeholderId = placeholderId,
            localNonce = PeerChannelCrypto.randomNonceHex(8),
            tcpServer = tcpServer,
            udpSocket = udpSocket
        )
    }

    private fun buildToken(type: String, session: PendingDirectSession): String {
        val udpCandidates = LinkedHashSet<String>()
        val tcpCandidates = LinkedHashSet<String>()

        val stunEndpoint = discoverStunMappedEndpoint(session.udpSocket)
        if (stunEndpoint != null) {
            udpCandidates.add(stunEndpoint)
        }

        val localIps = discoverLocalIpv4Addresses()
        val udpPort = session.udpSocket.localPort
        val tcpPort = session.tcpServer.localPort
        for (ip in localIps) {
            udpCandidates.add("$ip:$udpPort")
            tcpCandidates.add("$ip:$tcpPort")
        }
        udpCandidates.add("127.0.0.1:$udpPort")
        tcpCandidates.add("127.0.0.1:$tcpPort")

        return encodeToken(
            InvitePayload(
                peerId = localPeerId,
                type = type,
                publicKeyEncoded = PeerChannelCrypto.encodePublicKey(localKeyPair),
                udpCandidates = udpCandidates.toList(),
                tcpCandidates = tcpCandidates.toList(),
                nonce = session.localNonce
            )
        )
    }

    private fun startAcceptLoop(session: PendingDirectSession) {
        submitIo {
            while (!closed.get() && !session.closed.get() && !session.tcpServer.isClosed) {
                val socket = runCatching { session.tcpServer.accept() }.getOrNull() ?: break
                if (session.pendingTcpCount.incrementAndGet() > MAX_PENDING_TCP_CANDIDATES) {
                    session.pendingTcpCount.decrementAndGet()
                    runCatching { socket.close() }
                    continue
                }
                val accepted = submitIo(onRejected = {
                    session.pendingTcpCount.decrementAndGet()
                    runCatching { socket.close() }
                }) {
                    try {
                        handleTcpCandidateSocket(session, socket, isOutbound = false)
                    } finally {
                        session.pendingTcpCount.decrementAndGet()
                    }
                }
                if (!accepted) continue
            }
        }
    }

    private fun beginDirectConnect(session: PendingDirectSession, remote: InvitePayload) {
        for (candidate in remote.tcpCandidates) {
            val (host, port) = parseHostPort(candidate) ?: continue
            submitIo {
                if (closed.get() || session.closed.get() || session.connected.get()) return@submitIo
                val socket = Socket()
                val ok = runCatching {
                    socket.connect(InetSocketAddress(host, port), 1500)
                }.isSuccess
                if (ok) {
                    handleTcpCandidateSocket(session, socket, isOutbound = true)
                } else {
                    runCatching { socket.close() }
                }
            }
        }

        val udpTargets = remote.udpCandidates.mapNotNull { parseHostPort(it) }
            .mapNotNull { (h, p) -> runCatching { InetSocketAddress(InetAddress.getByName(h), p) }.getOrNull() }
        if (udpTargets.isEmpty()) return

        submitIo {
            val key = session.sharedKey ?: return@submitIo
            val helloBody = "$localPeerId|${session.localNonce}".toByteArray(Charsets.UTF_8)
            repeat(PUNCH_MAX_ATTEMPTS) {
                if (closed.get() || session.closed.get() || session.connected.get()) return@submitIo
                // Encrypt each punch probe with a fresh AES-GCM IV
                val helloPacket = buildEncryptedUdpPacket(key, UDP_TYPE_HELLO, helloBody)
                for (target in udpTargets) {
                    runCatching {
                        session.udpSocket.send(DatagramPacket(helloPacket, helloPacket.size, target))
                    }
                }
                runCatching { Thread.sleep(250) }
            }
        }
    }

    private fun handleTcpCandidateSocket(session: PendingDirectSession, socket: Socket, isOutbound: Boolean) {
        session.openTcpSockets.add(socket)
        if (session.closed.get()) {
            session.openTcpSockets.remove(socket)
            runCatching { socket.close() }
            return
        }
        var waitMs = 0
        while (session.sharedKey == null && waitMs < 15_000 && !closed.get() && !session.closed.get()) {
            runCatching { Thread.sleep(100) }
            waitMs += 100
        }
        val key = session.sharedKey ?: run {
            session.openTcpSockets.remove(socket)
            runCatching { socket.close() }
            return
        }
        val expectedPeerId = session.remotePeerId ?: run {
            session.openTcpSockets.remove(socket)
            runCatching { socket.close() }
            return
        }

        try {
            socket.tcpNoDelay = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val dis = DataInputStream(socket.getInputStream())
            val dos = DataOutputStream(socket.getOutputStream())

            val helloPlain = "HELLO:$localPeerId:${session.localNonce}".toByteArray(Charsets.UTF_8)
            val helloEnc = PeerChannelCrypto.encrypt(key, helloPlain, AAD_TCP)
            synchronized(dos) {
                dos.writeInt(helloEnc.size)
                dos.write(helloEnc)
                dos.flush()
            }

            val respLen = dis.readInt()
            if (respLen <= 0 || respLen > MAX_TCP_FRAME_BYTES) {
                runCatching { socket.close() }
                return
            }
            val respBuf = ByteArray(respLen)
            dis.readFully(respBuf)
            val respPlain = PeerChannelCrypto.decrypt(key, respBuf, AAD_TCP).toString(Charsets.UTF_8)
            val parts = respPlain.split(":")
            val expectedRemoteNonce = session.remoteNonce
            if (parts.size < 3 || parts[0] != "HELLO" || parts[1] != expectedPeerId ||
                parts[2].isBlank() || (expectedRemoteNonce != null && parts[2] != expectedRemoteNonce)
            ) {
                runCatching { socket.close() }
                return
            }
            socket.soTimeout = 0

            // Deterministic glare tie-breaker: both peers choose the same active socket if both
            // connect simultaneously, while still reading from any secondary socket until closed.
            synchronized(session) {
                val preferThis = isOutbound == (localPeerId < expectedPeerId)
                if (session.activeTcpSocket == null || preferThis) {
                    session.activeTcpSocket = socket
                    session.activeTcpOut = dos
                }
            }
            runCatching { session.tcpServer.close() }

            if (session.connected.compareAndSet(false, true)) {
                onPeerConnected(expectedPeerId)
            }

            while (!closed.get() && !session.closed.get() && !socket.isClosed) {
                val len = dis.readInt()
                if (len <= 0 || len > MAX_TCP_FRAME_BYTES) break
                val enc = ByteArray(len)
                dis.readFully(enc)
                val plain = PeerChannelCrypto.decrypt(key, enc, AAD_TCP)
                val msg = runCatching { WireCodec.decode(plain) }.getOrNull() ?: continue
                onMessage(expectedPeerId, msg)
            }
        } catch (_: Exception) {
            // Connection closed or handshake failed on this candidate
        } finally {
            session.openTcpSockets.remove(socket)
            runCatching { socket.close() }
            val wasActive = synchronized(session) {
                if (session.activeTcpSocket == socket) {
                    session.activeTcpSocket = null
                    session.activeTcpOut = null
                    true
                } else {
                    false
                }
            }
            if (wasActive) {
                handleSessionDisconnect(session)
            }
        }
    }

    private fun startUdpReceiveLoop(session: PendingDirectSession) {
        submitIo {
            val buf = ByteArray(2048)
            while (!closed.get() && !session.closed.get() && !session.udpSocket.isClosed) {
                val packet = DatagramPacket(buf, buf.size)
                val ok = runCatching {
                    session.udpSocket.soTimeout = 0
                    session.udpSocket.receive(packet)
                }.isSuccess
                if (!ok) break

                val key = session.sharedKey ?: continue
                val expectedPeerId = session.remotePeerId ?: continue
                if (packet.length < 2 || buf[0] != UDP_PROTOCOL_VERSION) continue

                val encrypted = buf.copyOfRange(1, packet.length)
                val inner = runCatching { PeerChannelCrypto.decrypt(key, encrypted, AAD_UDP) }.getOrNull() ?: continue
                if (inner.isEmpty()) continue

                val senderAddr = InetSocketAddress(packet.address, packet.port)
                session.lastUdpRxMs = System.currentTimeMillis()
                when (inner[0]) {
                    UDP_TYPE_HELLO -> {
                        val text = inner.copyOfRange(1, inner.size).toString(Charsets.UTF_8)
                        val remoteId = text.substringBefore("|")
                        val remoteNonce = text.substringAfter("|", "")
                        val expectedRemoteNonce = session.remoteNonce
                        if (remoteId != expectedPeerId || remoteNonce.isBlank() ||
                            (expectedRemoteNonce != null && remoteNonce != expectedRemoteNonce)
                        ) continue
                        // Latch UDP peer endpoint once to prevent passive HELLO replay from hijacking
                        // outbound routing, while still replying to HELLO retries from the latched endpoint.
                        val shouldReply = synchronized(session) {
                            when (session.activeUdpRemote) {
                                null -> {
                                    session.activeUdpRemote = senderAddr
                                    true
                                }
                                senderAddr -> true
                                else -> false
                            }
                        }
                        if (shouldReply) {
                            val reply = buildEncryptedUdpPacket(
                                key,
                                UDP_TYPE_HELLO,
                                "$localPeerId|${session.localNonce}".toByteArray(Charsets.UTF_8)
                            )
                            runCatching { session.udpSocket.send(DatagramPacket(reply, reply.size, senderAddr)) }
                        }
                        if (session.connected.compareAndSet(false, true)) {
                            onPeerConnected(expectedPeerId)
                        }
                    }

                    UDP_TYPE_DATA -> {
                        val currentRemote = session.activeUdpRemote
                        if (currentRemote == null) {
                            session.activeUdpRemote = senderAddr
                        }
                        handleInboundUdpData(session, key, expectedPeerId, senderAddr, inner)
                    }

                    UDP_TYPE_ACK -> {
                        if (inner.size >= 5) {
                            val seq = DataInputStream(ByteArrayInputStream(inner, 1, 4)).readInt()
                            session.pendingAcks.remove(seq)
                        }
                    }

                    UDP_TYPE_KEEPALIVE -> {
                        // Only accept keepalive from the already-latched UDP endpoint
                        if (session.activeTcpSocket == null && session.activeUdpRemote == senderAddr) {
                            session.activeUdpRemote = senderAddr
                        }
                    }
                }
            }
        }
    }

    private fun sendOverReliableUdp(
        session: PendingDirectSession,
        key: SecretKey,
        remote: InetSocketAddress,
        payload: ByteArray
    ): Boolean {
        val totalChunks = ((payload.size + UDP_CHUNK_BYTES - 1) / UDP_CHUNK_BYTES).coerceAtLeast(1)
        if (totalChunks > MAX_UDP_CHUNKS) return false
        val msgId = session.nextMsgId.getAndIncrement()
        val now = System.currentTimeMillis()

        for (idx in 0 until totalChunks) {
            val start = idx * UDP_CHUNK_BYTES
            val end = minOf(payload.size, start + UDP_CHUNK_BYTES)
            val slice = if (start < end) payload.copyOfRange(start, end) else ByteArray(0)
            val seq = session.nextSeq.getAndIncrement()

            val bodyOut = ByteArrayOutputStream(12 + slice.size)
            DataOutputStream(bodyOut).use { dos ->
                dos.writeInt(seq)
                dos.writeInt(msgId)
                dos.writeShort(idx)
                dos.writeShort(totalChunks)
                dos.write(slice)
            }
            val datagram = buildEncryptedUdpPacket(key, UDP_TYPE_DATA, bodyOut.toByteArray())
            val pending = PendingUdpFrame(seq = seq, rawDatagram = datagram, lastSentMs = now)
            session.pendingAcks[seq] = pending
            runCatching {
                sendExecutor.execute {
                    if (!closed.get() && !session.closed.get()) {
                        runCatching { session.udpSocket.send(DatagramPacket(datagram, datagram.size, remote)) }
                    }
                }
            }
        }
        return true
    }

    private fun handleInboundUdpData(
        session: PendingDirectSession,
        key: SecretKey,
        remotePeerId: String,
        senderAddr: InetSocketAddress,
        inner: ByteArray
    ) {
        if (inner.size < 13) return
        val dis = DataInputStream(ByteArrayInputStream(inner, 1, inner.size - 1))
        val seq = dis.readInt()
        val msgId = dis.readInt()
        val chunkIdx = dis.readUnsignedShort()
        val totalChunks = dis.readUnsignedShort()
        val chunkBytes = ByteArray(inner.size - 13)
        dis.readFully(chunkBytes)

        if (totalChunks <= 0 || totalChunks > MAX_UDP_CHUNKS || chunkIdx >= totalChunks) return

        fun sendAck() {
            val ackOut = ByteArrayOutputStream(4)
            DataOutputStream(ackOut).use { it.writeInt(seq) }
            val ackPacket = buildEncryptedUdpPacket(key, UDP_TYPE_ACK, ackOut.toByteArray())
            runCatching { session.udpSocket.send(DatagramPacket(ackPacket, ackPacket.size, senderAddr)) }
        }

        // Permanent sliding-window replay floor: once IDs below minAcceptedMsgId are pruned from
        // completedMsgIds, they are permanently rejected so old datagrams can never be replayed.
        if (msgId < session.minAcceptedMsgId.get() || session.completedMsgIds.contains(msgId)) {
            sendAck()
            return
        }

        // Do not evict chunks of older messages that were already ACKed; apply backpressure by
        // leaving newer out-of-window chunks un-ACKed until older in-flight messages finish.
        if (!session.inboundChunks.containsKey(msgId) && session.inboundChunks.size >= MAX_INFLIGHT_UDP_MESSAGES) {
            return
        }

        val chunkMap = session.inboundChunks.computeIfAbsent(msgId) { ConcurrentHashMap() }
        chunkMap[chunkIdx] = chunkBytes
        sendAck()

        if (chunkMap.size == totalChunks) {
            if (!session.completedMsgIds.add(msgId)) return
            if (session.completedMsgIds.size > MAX_COMPLETED_MSG_IDS) {
                val cutoff = (msgId - (MAX_COMPLETED_MSG_IDS / 2)).coerceAtLeast(1)
                session.minAcceptedMsgId.accumulateAndGet(cutoff) { cur, cand -> maxOf(cur, cand) }
                val floor = session.minAcceptedMsgId.get()
                session.completedMsgIds.removeIf { it < floor }
            }
            session.inboundChunks.remove(msgId)
            val assembled = ByteArrayOutputStream()
            for (i in 0 until totalChunks) {
                val part = chunkMap[i] ?: return
                assembled.write(part)
            }
            // Deliver completed UDP messages strictly in send order (`msgId` = 1, 2, 3, ...).
            val toDeliver = mutableListOf<ByteArray>()
            synchronized(session.readyUdpMessages) {
                session.readyUdpMessages[msgId] = assembled.toByteArray()
                while (true) {
                    val expected = session.nextDeliverMsgId.get()
                    val ready = session.readyUdpMessages.remove(expected) ?: break
                    session.nextDeliverMsgId.incrementAndGet()
                    toDeliver += ready
                }
            }
            for (raw in toDeliver) {
                val msg = runCatching { WireCodec.decode(raw) }.getOrNull() ?: continue
                onMessage(remotePeerId, msg)
            }
        }
    }

    private fun retransmitAndKeepaliveTick() {
        if (closed.get()) return
        val now = System.currentTimeMillis()
        for (session in activeSessionsByPeer.values) {
            if (session.closed.get() || !session.connected.get()) continue
            val remote = session.activeUdpRemote ?: continue
            if (session.activeTcpSocket != null) continue
            val key = session.sharedKey ?: continue

            var expired = (now - session.lastUdpRxMs) > UDP_PEER_TIMEOUT_MS
            for ((seq, frame) in session.pendingAcks) {
                if (now - frame.lastSentMs >= 200) {
                    if (frame.retriesLeft <= 0) {
                        session.pendingAcks.remove(seq)
                        expired = true
                        break
                    }
                    frame.retriesLeft--
                    frame.lastSentMs = now
                    runCatching {
                        session.udpSocket.send(DatagramPacket(frame.rawDatagram, frame.rawDatagram.size, remote))
                    }
                }
            }
            if (expired) {
                closeSession(session, notify = true)
                continue
            }
            if (now - session.lastUdpKeepaliveSentMs >= UDP_KEEPALIVE_INTERVAL_MS) {
                session.lastUdpKeepaliveSentMs = now
                val ka = buildEncryptedUdpPacket(key, UDP_TYPE_KEEPALIVE, ByteArray(0))
                runCatching {
                    session.udpSocket.send(DatagramPacket(ka, ka.size, remote))
                }
            }
        }
    }

    private fun handleSessionDisconnect(session: PendingDirectSession) {
        if (session.activeTcpSocket != null || session.activeUdpRemote != null) return
        closeSession(session, notify = true)
    }

    private fun closeSession(session: PendingDirectSession, notify: Boolean) {
        if (!session.closed.compareAndSet(false, true)) return
        val peerId = session.remotePeerId
        if (peerId != null) {
            activeSessionsByPeer.remove(peerId, session)
        }
        val socketsToClose = session.openTcpSockets.toList()
        session.openTcpSockets.clear()
        for (s in socketsToClose) {
            runCatching { s.close() }
        }
        runCatching { session.activeTcpSocket?.close() }
        runCatching { session.tcpServer.close() }
        runCatching { session.udpSocket.close() }
        if (notify && peerId != null && session.connected.getAndSet(false)) {
            onPeerDisconnected(peerId)
        }
    }

    private fun buildEncryptedUdpPacket(key: SecretKey, type: Byte, body: ByteArray): ByteArray {
        val inner = ByteArray(1 + body.size)
        inner[0] = type
        System.arraycopy(body, 0, inner, 1, body.size)
        val encrypted = PeerChannelCrypto.encrypt(key, inner, AAD_UDP)
        return ByteArray(1 + encrypted.size).apply {
            this[0] = UDP_PROTOCOL_VERSION
            System.arraycopy(encrypted, 0, this, 1, encrypted.size)
        }
    }

    internal fun discoverStunMappedEndpoint(socket: DatagramSocket): String? {
        val random = SecureRandom()
        val prevTimeout = runCatching { socket.soTimeout }.getOrDefault(0)
        try {
            socket.soTimeout = STUN_TIMEOUT_MS
            for (rawUrl in stunUrls) {
                val (host, port) = parseStunUrl(rawUrl) ?: continue
                val endpoint = runCatching {
                    val txId = ByteArray(12).also { random.nextBytes(it) }
                    val req = ByteArray(20)
                    req[0] = (STUN_BINDING_REQUEST ushr 8).toByte()
                    req[1] = (STUN_BINDING_REQUEST and 0xFF).toByte()
                    req[2] = 0
                    req[3] = 0
                    req[4] = ((STUN_MAGIC_COOKIE ushr 24) and 0xFF).toByte()
                    req[5] = ((STUN_MAGIC_COOKIE ushr 16) and 0xFF).toByte()
                    req[6] = ((STUN_MAGIC_COOKIE ushr 8) and 0xFF).toByte()
                    req[7] = (STUN_MAGIC_COOKIE and 0xFF).toByte()
                    System.arraycopy(txId, 0, req, 8, 12)

                    val addr = InetAddress.getByName(host)
                    socket.send(DatagramPacket(req, req.size, addr, port))

                    val respBuf = ByteArray(512)
                    val resp = DatagramPacket(respBuf, respBuf.size)
                    socket.receive(resp)
                    if (resp.address != addr || resp.port != port) return@runCatching null
                    parseStunBindingResponse(respBuf, resp.length, txId)
                }.getOrNull()
                if (endpoint != null) return endpoint
            }
            return null
        } finally {
            runCatching { socket.soTimeout = prevTimeout }
        }
    }

    internal fun parseStunBindingResponse(buf: ByteArray, length: Int, expectedTxId: ByteArray): String? {
        if (length < 20) return null
        val msgType = ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
        if (msgType != STUN_BINDING_SUCCESS) return null
        val magicCookie = ((buf[4].toInt() and 0xFF) shl 24) or
            ((buf[5].toInt() and 0xFF) shl 16) or
            ((buf[6].toInt() and 0xFF) shl 8) or
            (buf[7].toInt() and 0xFF)
        if (magicCookie != STUN_MAGIC_COOKIE) return null
        for (i in 0 until 12) {
            if (buf[8 + i] != expectedTxId[i]) return null
        }
        val msgLen = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
        val limit = minOf(length, 20 + msgLen)
        var offset = 20
        while (offset + 4 <= limit) {
            val attrType = ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
            val attrLen = ((buf[offset + 2].toInt() and 0xFF) shl 8) or (buf[offset + 3].toInt() and 0xFF)
            val valueStart = offset + 4
            if (valueStart + attrLen > limit) break
            if ((attrType == STUN_ATTR_XOR_MAPPED_ADDRESS || attrType == STUN_ATTR_MAPPED_ADDRESS) && attrLen >= 8) {
                val family = buf[valueStart + 1].toInt() and 0xFF
                if (family == 0x01) {
                    val rawPort = ((buf[valueStart + 2].toInt() and 0xFF) shl 8) or (buf[valueStart + 3].toInt() and 0xFF)
                    val port = if (attrType == STUN_ATTR_XOR_MAPPED_ADDRESS) rawPort xor (STUN_MAGIC_COOKIE ushr 16) else rawPort
                    val ipBytes = ByteArray(4)
                    for (i in 0 until 4) {
                        val b = buf[valueStart + 4 + i].toInt() and 0xFF
                        val cookieByte = (STUN_MAGIC_COOKIE ushr (24 - i * 8)) and 0xFF
                        ipBytes[i] = (if (attrType == STUN_ATTR_XOR_MAPPED_ADDRESS) b xor cookieByte else b).toByte()
                    }
                    val ipStr = InetAddress.getByAddress(ipBytes).hostAddress
                    if (!ipStr.isNullOrBlank() && port in 1..65535) {
                        return "$ipStr:$port"
                    }
                }
            }
            val paddedLen = (attrLen + 3) and 3.inv()
            offset = valueStart + paddedLen
        }
        return null
    }

    private fun parseStunUrl(url: String): Pair<String, Int>? {
        val trimmed = url.trim()
        val lower = trimmed.lowercase()
        // Only plaintext UDP STUN (`stun:`) is supported by DatagramSocket; reject `stuns:` so
        // callers never silently downgrade TLS/DTLS STUN URLs to plaintext UDP.
        if (!lower.startsWith("stun:")) return null
        val clean = trimmed.substring(5).trim()
        if (clean.isEmpty() || clean.contains('/') || clean.contains('@')) return null
        val colon = clean.lastIndexOf(':')
        return if (colon > 0) {
            val host = clean.substring(0, colon).trim()
            val port = clean.substring(colon + 1).toIntOrNull() ?: return null
            if (host.isEmpty() || port !in 1..65535) return null
            host to port
        } else {
            clean to 3478
        }
    }

    private fun discoverLocalIpv4Addresses(): List<String> = runCatching {
        val result = LinkedHashSet<String>()
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching emptyList()
        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement()
            if (!iface.isUp || iface.isLoopback) continue
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                    addr.hostAddress?.let { result.add(it) }
                }
            }
        }
        result.toList()
    }.getOrDefault(emptyList())

    private fun parseHostPort(candidate: String): Pair<String, Int>? {
        val idx = candidate.lastIndexOf(':')
        if (idx <= 0 || idx >= candidate.lastIndex) return null
        val host = candidate.substring(0, idx).trim().removePrefix("[").removeSuffix("]")
        val port = candidate.substring(idx + 1).trim().toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535 || !isNumericIpLiteral(host)) return null
        return host to port
    }

    private fun isNumericIpLiteral(host: String): Boolean {
        if (host.contains('.')) {
            val octets = host.split('.')
            return octets.size == 4 && octets.all { part ->
                part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } && (part.toIntOrNull() ?: -1) in 0..255
            }
        }
        return host.contains(':') && host.length <= 45 && host.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' }
    }

    internal fun encodeToken(payload: InvitePayload): String {
        val json = JSONObject().apply {
            put("v", 2)
            put("p", payload.peerId)
            put("t", payload.type)
            put("k", payload.publicKeyEncoded)
            put("u", JSONArray(payload.udpCandidates))
            put("tcp", JSONArray(payload.tcpCandidates))
            put("n", payload.nonce)
        }
        val raw = json.toString().toByteArray(Charsets.UTF_8)
        return TOKEN_PREFIX_V2 + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    internal fun decodeToken(token: String): InvitePayload {
        val trimmed = token.trim()
        require(trimmed.length <= MAX_INVITE_TOKEN_CHARS) { "Invite token exceeds max allowed size" }
        if (trimmed.startsWith(TOKEN_PREFIX_LEGACY)) {
            error("Legacy WebRTC MCG-SDP1 token is no longer supported; both devices must use the updated app.")
        }
        require(trimmed.startsWith(TOKEN_PREFIX_V2)) { "Unrecognized invite token format" }
        val encoded = trimmed.removePrefix(TOKEN_PREFIX_V2)
        val json = JSONObject(Base64.getUrlDecoder().decode(encoded).toString(Charsets.UTF_8))
        val peerId = json.getString("p").trim().take(128)
        val type = json.getString("t")
        val pubKey = json.getString("k").trim().take(512)
        val nonce = json.getString("n").trim().take(64)
        require(peerId.isNotBlank() && peerId != localPeerId) { "Invalid invite peerId" }
        require(type == "offer" || type == "answer") { "Invalid invite token type" }
        require(pubKey.isNotBlank() && nonce.length >= 8) { "Invite token missing key or nonce" }
        val udpArr = json.optJSONArray("u") ?: JSONArray()
        val tcpArr = json.optJSONArray("tcp") ?: JSONArray()
        val udpLimit = minOf(udpArr.length(), MAX_DIRECT_CANDIDATES)
        val tcpLimit = minOf(tcpArr.length(), MAX_DIRECT_CANDIDATES)
        return InvitePayload(
            peerId = peerId,
            type = type,
            publicKeyEncoded = pubKey,
            udpCandidates = (0 until udpLimit).mapNotNull { i ->
                udpArr.optString(i, "").takeIf { parseHostPort(it) != null }
            },
            tcpCandidates = (0 until tcpLimit).mapNotNull { i ->
                tcpArr.optString(i, "").takeIf { parseHostPort(it) != null }
            },
            nonce = nonce
        )
    }
}
