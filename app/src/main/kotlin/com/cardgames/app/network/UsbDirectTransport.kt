package com.cardgames.app.network

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32

/**
 * Direct USB cable multiplayer transport supporting BOTH:
 * 1. Android USB Accessory (`UsbManager.openAccessory`) framed streams with CRC-32 checksums, AND
 * 2. Direct USB-Tethered TCP sockets (`usb0` / `rndis0` / `ncm0` local link on port [DEFAULT_USB_TCP_PORT])
 *    for two Android devices joined over a USB-C cable with zero Wi-Fi/internet needed.
 */
class UsbDirectTransport(
    context: Context,
    override val localPeerId: String,
    private val displayName: String,
    private val roomCode: String = "USBDIR",
    private val onStatusUpdate: (String) -> Unit = {}
) : PeerTransport, HostLink {

    companion object {
        const val DEFAULT_USB_TCP_PORT = 41929
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private const val MAX_PEERS = 32
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val MAX_QUEUED_FRAMES_PER_PEER = 256
        private const val ACCESSORY_KEY = "usb-accessory"
        private const val ACTION_USB_PERMISSION = "com.cardgames.app.USB_ACCESSORY_PERMISSION"

        fun detectUsbInterfaceIp(): String? = runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val usbFirst = ifaces.filter { iface ->
                val n = iface.name.lowercase()
                iface.isUp && !iface.isLoopback && (n.startsWith("usb") || n.startsWith("rndis") || n.startsWith("ncm"))
            }
            val candidates = usbFirst.ifEmpty {
                ifaces.filter { it.isUp && !it.isLoopback }
            }
            for (iface in candidates) {
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return@runCatching addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()

        /** Returns an IPv4 address strictly on an active USB tethering interface (never Wi-Fi/cellular). */
        fun detectUsbOnlyInterfaceIp(): String? = runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in ifaces) {
                val n = iface.name.lowercase()
                if (!iface.isUp || iface.isLoopback) continue
                if (!(n.startsWith("usb") || n.startsWith("rndis") || n.startsWith("ncm"))) continue
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return@runCatching addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    private val appContext: Context = context.applicationContext
    private val usbManager: UsbManager? = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val ioExecutor = java.util.concurrent.ThreadPoolExecutor(
        0,
        36,
        30L,
        java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue(),
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
    )

    /**
     * One USB connection (TCP socket or accessory stream) with its own bounded, ordered writer, so a
     * peer that stops reading only stalls (and eventually loses) its own connection. The idle writer
     * thread exits after 30 s, so a retired transport does not leave a parked thread behind.
     */
    private class UsbLink(
        val output: DataOutputStream,
        val socket: Socket?,
        private val closeStream: () -> Unit
    ) {
        val writer = java.util.concurrent.ThreadPoolExecutor(
            1,
            1,
            30L,
            java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue(MAX_QUEUED_FRAMES_PER_PEER),
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

        fun close() {
            writer.shutdownNow()
            runCatching { closeStream() }
        }
    }

    private val peerLinks = ConcurrentHashMap<String, UsbLink>()
    private val peerRegisterLock = Any()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var accessoryFd: ParcelFileDescriptor? = null
    @Volatile private var usbPermissionReceiver: BroadcastReceiver? = null
    @Volatile private var running = false
    /** True on a phone that joined a table. Nothing here dials the host again, so losing it once is final. */
    @Volatile private var isGuest = false
    private val lostHost = LostSignal()
    @Volatile private var boundHostIp: String = "127.0.0.1"
    @Volatile private var messageListener: ((String, TableMessage) -> Unit)? = null
    @Volatile private var disconnectListener: ((String) -> Unit)? = null
    @Volatile private var reconnectListener: (() -> Unit)? = null

    val boundPort: Int
        get() = serverSocket?.localPort ?: DEFAULT_USB_TCP_PORT

    val boundIp: String
        get() = boundHostIp

    fun connectedUsbAccessory(): UsbAccessory? = runCatching {
        usbManager?.accessoryList?.firstOrNull()
    }.getOrNull()

    private fun requestUsbAccessoryPermission(
        accessory: UsbAccessory,
        onGranted: () -> Unit,
        onDenied: () -> Unit = {}
    ) {
        val manager = usbManager ?: run {
            onDenied()
            return
        }
        if (manager.hasPermission(accessory)) {
            onGranted()
            return
        }
        unregisterUsbPermissionReceiver()
        onStatusUpdate("Requesting USB accessory permission…")
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ACTION_USB_PERMISSION) return
                unregisterUsbPermissionReceiver()
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (granted && running) {
                    onGranted()
                } else {
                    onStatusUpdate("USB accessory permission denied")
                    onDenied()
                }
            }
        }
        usbPermissionReceiver = receiver
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(ACTION_USB_PERMISSION),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getBroadcast(
                appContext,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(appContext.packageName),
                flags
            )
            manager.requestPermission(accessory, pi)
        }.onFailure {
            unregisterUsbPermissionReceiver()
            onDenied()
        }
    }

    private fun unregisterUsbPermissionReceiver() {
        usbPermissionReceiver?.let { r ->
            runCatching { appContext.unregisterReceiver(r) }
        }
        usbPermissionReceiver = null
    }

    /**
     * Starts the USB host listener and returns the bound port (or -1). When [allowPortFallback] is false,
     * an occupied [port] is reported as an error instead of silently moving to an unadvertised port.
     */
    fun startHost(
        port: Int = DEFAULT_USB_TCP_PORT,
        onError: (String) -> Unit = {},
        allowPortFallback: Boolean = true,
        /**
         * Runs once the host can be reached: at once when a USB network address is bound, otherwise
         * only after the accessory stream opens. A denied permission or failed open reports [onError].
         */
        onReady: () -> Unit = {}
    ): Int {
        stop()
        running = true
        isGuest = false

        // Bind strictly to an active USB interface IP or 127.0.0.1 loopback (never 0.0.0.0 Wi-Fi)
        val usbIp = detectUsbOnlyInterfaceIp()
        // The accessory found now is the one asked for and opened below: a second lookup could find
        // none (cable pulled) and leave a loopback host that never reports ready or failed.
        val accessory = connectedUsbAccessory()
        if (usbIp == null && accessory == null) {
            // Loopback alone can't be reached from another phone: don't report a room nobody can join.
            stop()
            onError("No USB connection found. Turn on USB tethering, or connect the other phone by cable, then try again.")
            return -1
        }
        val bindIp = usbIp ?: "127.0.0.1"
        val bindAddr = runCatching { java.net.InetAddress.getByName(bindIp) }.getOrNull()
        val srv = try {
            ServerSocket(port, 8, bindAddr)
        } catch (e: Exception) {
            if (!allowPortFallback) {
                // A failed start releases what it opened (an accessory may already be open).
                stop()
                onError("USB Direct port $port is unavailable: ${e.message ?: "bind failed"}")
                return -1
            }
            try {
                ServerSocket(0, 8, bindAddr)
            } catch (e: Exception) {
                stop()
                onError(e.message ?: "USB Direct host socket failed")
                return -1
            }
        }
        serverSocket = srv
        boundHostIp = bindIp
        val actualPort = srv.localPort
        onStatusUpdate("USB Direct hosting on $bindIp:$actualPort")
        if (usbIp != null) onReady()
        // Ask for the accessory only once the socket is bound, so readiness follows a working host.
        accessory?.let { acc ->
            requestUsbAccessoryPermission(
                accessory = acc,
                onGranted = {
                    val opened = running && openAccessoryStream(acc)
                    when {
                        usbIp != null -> Unit
                        opened -> onReady()
                        // Loopback alone can't be reached from the other phone: this host isn't ready.
                        else -> {
                            stop()
                            onError("Couldn't open the USB connection to the other phone. Reconnect the cable and try again.")
                        }
                    }
                },
                onDenied = {
                    if (usbIp == null) {
                        stop()
                        onError("USB access was denied, so the other phone can't connect. Allow USB access and try again.")
                    }
                }
            )
        }

        try {
            ioExecutor.execute {
                while (running && !srv.isClosed) {
                    try {
                        val sock = srv.accept()
                        handleTcpPeerSocket(sock)
                    } catch (_: Exception) {
                        if (!running || srv.isClosed) break
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            stop()
            onError("USB worker pool saturated")
            return -1
        }
        // A permission already granted runs its callback before we get here; if that failed and
        // stopped the host, say so instead of returning a port for a stopped listener.
        if (!running || srv.isClosed) return -1
        return actualPort
    }

    fun connectToHost(
        hostIp: String,
        port: Int = DEFAULT_USB_TCP_PORT,
        onConnected: (hostPeerId: String?) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        stop()
        running = true
        isGuest = true
        lostHost.reset()
        val cleanIp = hostIp.trim().ifBlank { "127.0.0.1" }
        onStatusUpdate("Connecting via USB to $cleanIp:$port…")

        connectedUsbAccessory()?.let { acc ->
            if (usbManager?.hasPermission(acc) == true) {
                if (openAccessoryStream(acc)) {
                    onConnected(null)
                    return
                }
            } else {
                requestUsbAccessoryPermission(
                    accessory = acc,
                    onGranted = {
                        if (openAccessoryStream(acc)) {
                            onConnected(null)
                        } else {
                            connectTcpFallback(cleanIp, port, onConnected, onError)
                        }
                    },
                    onDenied = {
                        connectTcpFallback(cleanIp, port, onConnected, onError)
                    }
                )
                return
            }
        }

        connectTcpFallback(cleanIp, port, onConnected, onError)
    }

    private fun connectTcpFallback(
        cleanIp: String,
        port: Int,
        onConnected: (hostPeerId: String?) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            ioExecutor.execute {
                var attempt = 0
                while (running && attempt < 3) {
                    attempt++
                    try {
                        val sock = Socket()
                        sock.connect(InetSocketAddress(cleanIp, port), 4000)
                        onStatusUpdate("Connected over USB ($cleanIp:$port) — handshaking…")
                        handleTcpPeerSocket(
                            socket = sock,
                            onHandshakeSucceeded = { peerId -> onConnected(peerId) },
                            onHandshakeFailed = { msg -> onError(msg) }
                        )
                        return@execute
                    } catch (e: Exception) {
                        if (attempt >= 3 || !running) {
                            val msg = "USB connect failed: ${e.message}"
                            onStatusUpdate(msg)
                            onError(msg)
                        } else {
                            runCatching { Thread.sleep(600L * attempt) }
                        }
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            onError("USB worker pool saturated")
        }
    }

    private fun openAccessoryStream(accessory: UsbAccessory): Boolean {
        val fd = runCatching { usbManager?.openAccessory(accessory) }.getOrNull() ?: return false
        accessoryFd = fd
        val input = DataInputStream(FileInputStream(fd.fileDescriptor))
        val output = DataOutputStream(FileOutputStream(fd.fileDescriptor))
        val remoteKey = ACCESSORY_KEY
        val link = UsbLink(output, socket = null) { fd.close() }
        peerLinks[remoteKey] = link
        onStatusUpdate("USB Accessory connected")

        val greeted = runCatching {
            writeCrcFrame(output, WireCodec.encode(TableMessage.PeerHello(roomCode, localPeerId, displayName)))
        }.isSuccess
        if (!greeted) {
            // Without a greeting the other side never learns who we are: fail, so TCP can be tried.
            peerLinks.remove(remoteKey, link)
            link.close()
            accessoryFd = null
            return false
        }

        try {
            ioExecutor.execute {
                var knownPeerId = remoteKey
                try {
                    while (running) {
                        val raw = readCrcFrame(input) ?: continue
                        val msg = runCatching { WireCodec.decode(raw) }.getOrNull() ?: continue
                        if (msg is TableMessage.PeerHello && knownPeerId == remoteKey) {
                            val candidateId = msg.peerId.trim()
                            if (candidateId.isBlank() || candidateId.length > 128 || candidateId == localPeerId) continue
                            knownPeerId = candidateId
                            peerLinks.remove(remoteKey, link)
                            peerLinks[knownPeerId] = link
                        }
                        messageListener?.invoke(knownPeerId, msg)
                    }
                } catch (_: Exception) {
                } finally {
                    val wasCurrent = peerLinks.remove(knownPeerId, link) || peerLinks.remove(remoteKey, link)
                    // Close the descriptor now, not at the next stop(), and forget it if it is still ours.
                    link.close()
                    if (accessoryFd === fd) accessoryFd = null
                    disconnectListener?.invoke(knownPeerId)
                    if (isGuest && running && wasCurrent) lostHost.lost()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            peerLinks.remove(remoteKey, link)
            link.close()
            accessoryFd = null
            return false
        }
        return true
    }

    private fun handleTcpPeerSocket(
        socket: Socket,
        onHandshakeSucceeded: (String) -> Unit = {},
        onHandshakeFailed: (String) -> Unit = {}
    ) {
        if (peerLinks.size >= MAX_PEERS) {
            runCatching { socket.close() }
            onHandshakeFailed("USB room full")
            return
        }
        try {
            ioExecutor.execute {
                var remotePeerId: String? = null
                var registeredLink: UsbLink? = null
                try {
                    socket.tcpNoDelay = true
                    socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                    val input = DataInputStream(socket.getInputStream())
                    val output = DataOutputStream(socket.getOutputStream())
                    writeCrcFrame(output, WireCodec.encode(TableMessage.PeerHello(roomCode, localPeerId, displayName)))

                    while (running && !socket.isClosed) {
                        val raw = readCrcFrame(input) ?: continue
                        val msg = runCatching { WireCodec.decode(raw) }.getOrNull() ?: continue
                        if (msg is TableMessage.PeerHello && remotePeerId == null) {
                            val candidateId = msg.peerId.trim()
                            if (candidateId.isEmpty() || candidateId.length > 128 || candidateId == localPeerId) break
                            val link = UsbLink(output, socket) { socket.close() }
                            val registered = synchronized(peerRegisterLock) {
                                val existing = peerLinks[candidateId]
                                when {
                                    !running -> false
                                    existing != null && existing.socket?.isClosed != true -> false
                                    existing == null && peerLinks.size >= MAX_PEERS -> false
                                    else -> {
                                        peerLinks[candidateId] = link
                                        true
                                    }
                                }
                            }
                            if (!registered) {
                                link.writer.shutdownNow()
                                break
                            }
                            socket.soTimeout = 0
                            remotePeerId = candidateId
                            registeredLink = link
                            val safeName = com.cardgames.core.model.BotIdentityCatalog.sanitizeHumanName(msg.displayName, fallback = "USB Peer")
                            onStatusUpdate("USB peer connected: $safeName")
                            onHandshakeSucceeded(candidateId)
                        }
                        val sender = remotePeerId ?: continue
                        messageListener?.invoke(sender, msg)
                    }
                } catch (_: Exception) {
                } finally {
                    val id = remotePeerId
                    if (id == null && running) {
                        onHandshakeFailed("USB peer handshake failed")
                    }
                    val link = registeredLink
                    if (link != null) {
                        link.writer.shutdownNow()
                        if (id != null && peerLinks.remove(id, link)) {
                            disconnectListener?.invoke(id)
                            if (isGuest && running) lostHost.lost()
                        }
                    }
                    runCatching { socket.close() }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            runCatching { socket.close() }
            onHandshakeFailed("USB worker pool saturated")
        }
    }

    private fun writeCrcFrame(out: DataOutputStream, bytes: ByteArray) {
        val crc = CRC32().apply { update(bytes) }.value.toInt()
        synchronized(out) {
            out.writeInt(bytes.size)
            out.writeInt(crc)
            out.write(bytes)
            out.flush()
        }
    }

    private fun readCrcFrame(inp: DataInputStream): ByteArray? {
        val len = inp.readInt()
        val expectedCrc = inp.readInt()
        if (len <= 0 || len > MAX_FRAME_BYTES) {
            throw java.io.IOException("Invalid USB frame length: $len")
        }
        val buf = ByteArray(len)
        inp.readFully(buf)
        val actualCrc = CRC32().apply { update(buf) }.value.toInt()
        if (actualCrc != expectedCrc) return null
        return buf
    }

    /** Queues a frame on [link]'s own writer; a failed or overflowing write closes only that link. */
    private fun enqueueWrite(link: UsbLink, bytes: ByteArray) {
        if (!running) return
        try {
            link.writer.execute {
                if (!running) return@execute
                runCatching { writeCrcFrame(link.output, bytes) }.onFailure { link.close() }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            link.close()
        }
    }

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        // Never misroute targeted messages (e.g., private hands or slot keys) to another peer, including an
        // accessory that has not identified itself yet: pre-greeting setup traffic goes through broadcast.
        val link = peerLinks[targetPeerId] ?: return
        enqueueWrite(link, WireCodec.encode(message))
    }

    override fun broadcast(message: TableMessage) {
        val bytes = WireCodec.encode(message)
        for (link in peerLinks.values.toSet()) {
            enqueueWrite(link, bytes)
        }
    }

    override fun setMessageListener(listener: (fromPeerId: String, message: TableMessage) -> Unit) {
        messageListener = listener
    }

    override fun setConnectionLifecycleListener(
        onPeerDisconnected: (peerId: String) -> Unit,
        onReconnected: () -> Unit
    ) {
        disconnectListener = onPeerDisconnected
        reconnectListener = onReconnected
    }

    override fun setLostListener(listener: () -> Unit) = lostHost.listen(listener)

    override val guestsReachOnlyHost: Boolean get() = true

    override fun connectedPeerIds(): Set<String> = peerLinks.keys.toSet()

    fun stop() {
        synchronized(peerRegisterLock) { running = false }
        unregisterUsbPermissionReceiver()
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { accessoryFd?.close() }
        accessoryFd = null
        val links = synchronized(peerRegisterLock) {
            val current = peerLinks.values.toSet()
            peerLinks.clear()
            current
        }
        links.forEach { it.close() }
    }
}
