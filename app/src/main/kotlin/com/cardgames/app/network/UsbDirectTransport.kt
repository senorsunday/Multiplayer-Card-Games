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
import java.util.concurrent.Executors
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
) : PeerTransport {

    companion object {
        const val DEFAULT_USB_TCP_PORT = 41929
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private const val MAX_PEERS = 32
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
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
    // Single ordered sender whose idle worker exits after 30 s, so a retired transport (the factory
    // calls stop() and drops the instance) does not leave a parked thread behind.
    private val sendExecutor = java.util.concurrent.ThreadPoolExecutor(
        1,
        1,
        30L,
        java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue()
    ).apply { allowCoreThreadTimeOut(true) }
    private val peerOutputs = ConcurrentHashMap<String, DataOutputStream>()
    private val peerSockets = ConcurrentHashMap<String, Socket>()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var accessoryFd: ParcelFileDescriptor? = null
    @Volatile private var usbPermissionReceiver: BroadcastReceiver? = null
    @Volatile private var running = false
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

    fun startHost(port: Int = DEFAULT_USB_TCP_PORT, onError: (String) -> Unit = {}): Int {
        stop()
        running = true

        connectedUsbAccessory()?.let { acc ->
            requestUsbAccessoryPermission(
                accessory = acc,
                onGranted = { openAccessoryStream(acc) }
            )
        }

        // Bind strictly to an active USB interface IP or 127.0.0.1 loopback (never 0.0.0.0 Wi-Fi)
        val bindIp = detectUsbOnlyInterfaceIp() ?: "127.0.0.1"
        val bindAddr = runCatching { java.net.InetAddress.getByName(bindIp) }.getOrNull()
        val srv = try {
            ServerSocket(port, 8, bindAddr)
        } catch (_: Exception) {
            try {
                ServerSocket(0, 8, bindAddr)
            } catch (e: Exception) {
                running = false
                onError(e.message ?: "USB Direct host socket failed")
                return -1
            }
        }
        serverSocket = srv
        boundHostIp = bindIp
        val actualPort = srv.localPort
        onStatusUpdate("USB Direct hosting on $bindIp:$actualPort")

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
            runCatching { srv.close() }
            running = false
            onError("USB worker pool saturated")
            return -1
        }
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
        val remoteKey = "usb-accessory"
        peerOutputs[remoteKey] = output
        onStatusUpdate("USB Accessory connected")

        runCatching {
            writeCrcFrame(output, WireCodec.encode(TableMessage.PeerHello(roomCode, localPeerId, displayName)))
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
                            peerOutputs.remove(remoteKey, output)
                            peerOutputs[knownPeerId] = output
                        }
                        messageListener?.invoke(knownPeerId, msg)
                    }
                } catch (_: Exception) {
                } finally {
                    peerOutputs.remove(knownPeerId, output)
                    peerOutputs.remove(remoteKey, output)
                    disconnectListener?.invoke(knownPeerId)
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            peerOutputs.remove(remoteKey, output)
            runCatching { fd.close() }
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
        if (peerSockets.size >= MAX_PEERS) {
            runCatching { socket.close() }
            onHandshakeFailed("USB room full")
            return
        }
        try {
            ioExecutor.execute {
                var remotePeerId: String? = null
                var registeredOutput: DataOutputStream? = null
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
                            val existing = peerSockets[candidateId]
                            if (existing != null && !existing.isClosed) break
                            if (existing == null && peerSockets.size >= MAX_PEERS) break
                            socket.soTimeout = 0
                            remotePeerId = candidateId
                            registeredOutput = output
                            peerOutputs[candidateId] = output
                            peerSockets[candidateId] = socket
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
                    if (id != null && peerSockets.remove(id, socket)) {
                        registeredOutput?.let { peerOutputs.remove(id, it) }
                        disconnectListener?.invoke(id)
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

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        // Never misroute targeted messages (e.g., private hands or slot keys) to another peer.
        // Only fall back to the direct 1-to-1 physical USB accessory stream when it is the sole pre-hello link.
        val out = peerOutputs[targetPeerId]
            ?: (if (peerOutputs.size == 1) peerOutputs["usb-accessory"] else null)
            ?: return
        val bytes = WireCodec.encode(message)
        runCatching {
            sendExecutor.execute {
                if (!running) return@execute
                runCatching { writeCrcFrame(out, bytes) }.onFailure {
                    peerSockets[targetPeerId]?.let { sock -> runCatching { sock.close() } }
                }
            }
        }
    }

    override fun broadcast(message: TableMessage) {
        val bytes = WireCodec.encode(message)
        val entries = peerOutputs.entries.map { it.key to it.value }
        runCatching {
            sendExecutor.execute {
                if (!running) return@execute
                val seen = HashSet<DataOutputStream>()
                for ((peerId, out) in entries) {
                    if (!seen.add(out)) continue
                    runCatching { writeCrcFrame(out, bytes) }.onFailure {
                        peerSockets[peerId]?.let { sock -> runCatching { sock.close() } }
                    }
                }
            }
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

    override fun connectedPeerIds(): Set<String> = peerOutputs.keys.toSet()

    fun stop() {
        running = false
        unregisterUsbPermissionReceiver()
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { accessoryFd?.close() }
        accessoryFd = null
        peerSockets.values.forEach { runCatching { it.close() } }
        peerSockets.clear()
        peerOutputs.clear()
    }
}
