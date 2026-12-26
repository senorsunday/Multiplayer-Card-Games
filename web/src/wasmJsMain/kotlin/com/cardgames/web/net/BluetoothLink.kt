package com.cardgames.web.net

import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.protocol.BluetoothPackets
import com.cardgames.core.protocol.PacketJoiner
import com.cardgames.core.protocol.PacketSplitter
import com.cardgames.core.protocol.StreamGuest
import com.cardgames.core.protocol.StreamGuestCrypto
import com.cardgames.core.protocol.TableMessage
import kotlin.io.encoding.Base64

/**
 * A guest's connection to a Bluetooth table on an Android phone, through Web Bluetooth. The stream is
 * authenticated and encrypted by [StreamGuest], so the phones aren't paired. When the connection drops it
 * tries the same phone again by itself; [listener] hears about each drop and return.
 */
class BluetoothLink(private val profile: PlayerProfile, private val listener: LinkListener) : PeerLink {
    override val kind = ConnectionKind.BLUETOOTH
    override val linkId = "bluetooth"
    override val lostNotice get() = "Lost the Bluetooth connection to the host. Trying to reconnect…"
    override val leavingNotice
        get() = "The game goes on without you. Your Seat is held for a minute; choose the host's phone again to come back."

    private var phone = ""
    /** The Hub this link first met. Only that one may answer when it comes back. */
    private var hostId: String? = null
    private var guest: StreamGuest? = null
    private var connected = false
    private var closed = false
    private var failures = 0
    /** Bumped for each connection, so nothing from an older one is acted on. */
    private var connection = 0

    override fun connectedPeers(): Set<String> = setOfNotNull(hostId.takeIf { connected })

    override fun send(peerId: String, message: TableMessage) {
        if (connected && peerId == hostId) guest?.send(message)
    }

    override fun close() {
        if (closed) return
        closed = true
        connected = false
        guest?.close()
        guest = null
        if (phone.isNotEmpty()) bluetoothDisconnect(phone)
    }

    /** Shows the browser's list of phones hosting a table, then joins the one the player picks. */
    fun pickHostAndJoin() = bluetoothPick(BluetoothPackets.SERVICE) { id, reason ->
        when {
            id.isEmpty() -> if (!closed) {
                listener.onStatus(this, when (reason) {
                    "off" -> "Bluetooth is off. Turn it on and try again."
                    "cancelled" -> "No phone chosen."
                    else -> "Couldn't scan over Bluetooth: $reason"
                })
                close()
            }
            // Another way of joining was started while the list was open.
            closed -> bluetoothDisconnect(id)
            else -> {
                phone = id
                listener.onStatus(this, "Connecting to the host's phone…")
                connect()
            }
        }
    }

    private fun connect() {
        val current = ++connection
        val joiner = PacketJoiner()
        val outbound = Outbound(phone)
        val stream = StreamGuest(
            localPeerId = profile.publicKeyHex,
            localPrivateKeyHex = profile.privateKeyHex,
            domain = BluetoothPackets.DOMAIN,
            crypto = BrowserStreamCrypto(),
            expectedHostId = hostId,
            write = outbound::write,
            onConnected = { id ->
                hostId = id
                connected = true
                listener.onPeerConnected(this, id)
            },
            onMessage = { message ->
                // Only now has the Hub accepted us: a full table also gets as far as connecting.
                failures = 0
                hostId?.let { listener.onMessage(this, it, message) }
            },
            onFailed = { bluetoothDrop(phone) }
        )
        guest = stream
        bluetoothConnect(
            phone, BluetoothPackets.SERVICE, BluetoothPackets.TO_HOST, BluetoothPackets.TO_GUEST,
            { size ->
                if (current == connection && !closed) {
                    outbound.maxPacket = size
                    stream.start()
                    // The Hub ends a greeting that takes too long. This covers one that never answers.
                    bluetoothLater(GREETING_TIMEOUT_MS) { if (current == connection && !connected && !closed) bluetoothDrop(phone) }
                }
            },
            { packet ->
                if (current == connection && !closed) {
                    val bytes = joiner.accept(Base64.decode(packet))
                    if (bytes != null) stream.receive(bytes) else bluetoothDrop(phone)
                }
            },
            { if (current == connection) onEnded(stream) }
        )
    }

    private fun onEnded(stream: StreamGuest) {
        connection++
        stream.close()
        if (closed) return
        val wasConnected = connected
        connected = false
        if (wasConnected) hostId?.let { listener.onPeerDisconnected(this, it) }
        if (closed) return
        // Coming back is worth more tries than a first connection.
        val tries = if (hostId == null) FIRST_TRIES else RETURN_TRIES
        if (++failures >= tries) {
            listener.onStatus(
                this,
                if (hostId == null) "Couldn't connect to the Bluetooth table. Move closer and try again."
                else "Lost the Bluetooth connection to the host. Join again to come back."
            )
            close()
            return
        }
        bluetoothLater(RETRY_MS * failures) { if (!closed) connect() }
    }

    /** Sends the stream one confirmed packet at a time: browsers refuse a second write before the first is done. */
    private class Outbound(private val phone: String) {
        var maxPacket = BluetoothPackets.MIN_PACKET
        private val splitter = PacketSplitter()
        private val packets = ArrayDeque<ByteArray>()
        private var writing = false

        fun write(bytes: ByteArray) {
            packets.addAll(splitter.split(bytes, maxPacket))
            pump()
        }

        private fun pump() {
            if (writing) return
            val packet = packets.removeFirstOrNull() ?: return
            writing = true
            bluetoothWrite(phone, Base64.encode(packet)) { sent ->
                writing = false
                if (sent) pump() else {
                    packets.clear()
                    bluetoothDrop(phone)
                }
            }
        }
    }

    companion object {
        private const val FIRST_TRIES = 3
        private const val RETURN_TRIES = 6
        private const val RETRY_MS = 1000
        private const val GREETING_TIMEOUT_MS = 15_000

        /** False in browsers without Web Bluetooth, and on pages that aren't served securely. */
        fun isAvailable(): Boolean = bluetoothAvailable()
    }
}

/** [StreamGuestCrypto] with the WebCrypto helpers that relay play uses (mcg-net.js). */
private class BrowserStreamCrypto : StreamGuestCrypto {
    private var keyPair = ""
    private var key = ""
    private var forgotten = false

    override fun newKeyPair(onPublicKey: (String?) -> Unit) = com.cardgames.web.net.newKeyPair { id, pub ->
        if (forgotten) forgetKey(id) else {
            keyPair = id
            onPublicKey(pub.takeIf { it.isNotEmpty() })
        }
    }

    override fun derive(remotePublicKey: String, peerA: String, peerB: String, onDone: (Boolean) -> Unit) =
        derive(keyPair, remotePublicKey, peerA, peerB) { id ->
            if (forgotten) forgetKey(id) else {
                key = id
                onDone(id.isNotEmpty())
            }
        }

    override fun encrypt(plain: ByteArray, aad: String, onSealed: (ByteArray?) -> Unit) =
        encrypt(key, Base64.encode(plain), aad) { onSealed(bytes(it)) }

    override fun decrypt(sealed: ByteArray, aad: String, onPlain: (ByteArray?) -> Unit) =
        decrypt(key, Base64.encode(sealed), aad) { onPlain(bytes(it)) }

    override fun forget() {
        forgotten = true
        forgetKey(keyPair)
        forgetKey(key)
    }

    private fun bytes(b64: String): ByteArray? = b64.takeIf { it.isNotEmpty() }?.let { Base64.decode(it) }
}

@JsFun("() => window.mcgBluetooth.available()")
private external fun bluetoothAvailable(): Boolean

@JsFun("(service, cb) => window.mcgBluetooth.pick(service, (id, reason) => cb(id, reason))")
private external fun bluetoothPick(service: String, cb: (String, String) -> Unit)

@JsFun("(id, service, toHost, toGuest, onOpen, onPacket, onClose) => window.mcgBluetooth.connect(id, service, toHost, toGuest, (size) => onOpen(size), (p) => onPacket(p), () => onClose())")
private external fun bluetoothConnect(id: String, service: String, toHost: String, toGuest: String, onOpen: (Int) -> Unit, onPacket: (String) -> Unit, onClose: () -> Unit)

@JsFun("(id, packet, cb) => window.mcgBluetooth.write(id, packet, (ok) => cb(ok))")
private external fun bluetoothWrite(id: String, packet: String, cb: (Boolean) -> Unit)

@JsFun("(id) => window.mcgBluetooth.drop(id)")
private external fun bluetoothDrop(id: String)

@JsFun("(id) => window.mcgBluetooth.disconnect(id)")
private external fun bluetoothDisconnect(id: String)

@JsFun("(ms, cb) => { setTimeout(() => cb(), ms); }")
private external fun bluetoothLater(ms: Int, cb: () -> Unit)
