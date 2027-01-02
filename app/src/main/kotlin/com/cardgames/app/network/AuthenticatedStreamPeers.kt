package com.cardgames.app.network

import com.cardgames.core.protocol.TableMessage
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.SecretKey

/** One open two-way byte stream to another device, whatever radio carries it. */
internal interface StreamLink {
    val input: InputStream
    val output: OutputStream
    fun close()
}

/**
 * The devices connected over [StreamLink]s. Each link runs the same signed key exchange as same-Wi-Fi
 * play ([LanSignedHandshake]) and then carries sealed, numbered frames, so the radio underneath
 * doesn't have to be paired or encrypted. It has no Android dependency, so it runs in JVM tests.
 */
internal class AuthenticatedStreamPeers(
    private val localPeerId: String,
    private val localPrivateKeyHex: String,
    private val domain: String,
    private val maxPeers: Int,
    private val handshakeTimeoutMs: Long = 10_000L
) {
    /** How [serve] ended. */
    enum class End { HANDSHAKE_FAILED, REFUSED, DISCONNECTED }

    private class Peer(val id: String, val link: StreamLink, val output: DataOutputStream, val key: SecretKey) {
        /** Next outbound frame number (0 is the key confirmation); only touched by [writer]. */
        var nextSendSeq = 1L
        val closed = AtomicBoolean(false)

        /** Its own bounded writer, so a device that stops reading only stalls itself. */
        val writer = ThreadPoolExecutor(
            1, 1, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(MAX_QUEUED_FRAMES), ThreadPoolExecutor.AbortPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            writer.shutdownNow()
            runCatching { link.close() }
        }
    }

    private val lock = Any()
    private var stopped = false
    private val peers = ConcurrentHashMap<String, Peer>()
    private val pending: MutableSet<StreamLink> = ConcurrentHashMap.newKeySet()

    @Volatile var onMessage: ((String, TableMessage) -> Unit)? = null
    @Volatile var onDisconnected: ((String) -> Unit)? = null

    val size: Int get() = peers.size
    fun peerIds(): Set<String> = peers.keys.toSet()

    /**
     * Authenticates [link] and reads from it until it ends; blocks the calling thread.
     * [onConnected] runs once the other device has proved it holds the key it names.
     */
    fun serve(link: StreamLink, expectedPeerId: String? = null, onConnected: (peerId: String) -> Unit = {}): End {
        synchronized(lock) {
            if (stopped) {
                runCatching { link.close() }
                return End.REFUSED
            }
            pending += link
        }
        var peer: Peer? = null
        // One deadline for the whole handshake, so a device that trickles bytes can't hold this thread.
        val handshakeOver = AtomicBoolean(false)
        val deadline = watchdog.schedule(
            { if (handshakeOver.compareAndSet(false, true)) runCatching { link.close() } },
            handshakeTimeoutMs,
            TimeUnit.MILLISECONDS
        )
        try {
            val input = DataInputStream(link.input)
            // Buffered, so a frame leaves as few radio packets instead of one per field.
            val output = DataOutputStream(BufferedOutputStream(link.output, WRITE_BUFFER_BYTES))
            val handshake = LanSignedHandshake.perform(
                input, output, localPeerId, localPrivateKeyHex, expectedPeerId, domain
            ) ?: return End.HANDSHAKE_FAILED
            if (!handshakeOver.compareAndSet(false, true)) return End.HANDSHAKE_FAILED

            val connected = Peer(handshake.remotePeerId, link, output, handshake.sharedKey)
            var replaced: Peer? = null
            val registered = synchronized(lock) {
                // This device has just proved that it is the one on the older link, which it lost without the
                // link closing here: the new one takes its place.
                replaced = peers[connected.id]
                (!stopped && (replaced != null || peers.size < maxPeers)).also { if (it) peers[connected.id] = connected }
            }
            if (!registered) return End.REFUSED
            peer = connected
            replaced?.close()
            onConnected(connected.id)

            var nextReceiveSeq = 1L
            while (!connected.closed.get()) {
                val length = input.readInt()
                if (length !in 1..MAX_FRAME_BYTES) break
                val sealed = ByteArray(length)
                input.readFully(sealed)
                // The stream is ordered and reliable: a frame that doesn't open means tampering, so end the link.
                val plain = runCatching { LanFrameCrypto.openFrame(connected.key, connected.id, nextReceiveSeq, sealed) }
                    .getOrNull() ?: break
                nextReceiveSeq++
                val message = runCatching { WireCodec.decode(plain) }.getOrNull() ?: continue
                onMessage?.invoke(connected.id, message)
            }
            return End.DISCONNECTED
        } catch (_: Exception) {
            return if (peer != null) End.DISCONNECTED else End.HANDSHAKE_FAILED
        } finally {
            deadline.cancel(false)
            pending -= link
            runCatching { link.close() }
            peer?.let {
                it.close()
                if (peers.remove(it.id, it) && !isStopped()) onDisconnected?.invoke(it.id)
            }
        }
    }

    fun send(peerId: String, message: TableMessage) {
        peers[peerId]?.let { enqueue(it, WireCodec.encode(message)) }
    }

    fun broadcast(message: TableMessage) {
        val raw = WireCodec.encode(message)
        peers.values.forEach { enqueue(it, raw) }
    }

    private fun enqueue(peer: Peer, raw: ByteArray) {
        try {
            peer.writer.execute {
                val sent = runCatching {
                    val sealed = LanFrameCrypto.sealFrame(peer.key, localPeerId, peer.nextSendSeq++, raw)
                    peer.output.writeInt(sealed.size)
                    peer.output.write(sealed)
                    peer.output.flush()
                }.isSuccess
                if (!sent) peer.close()
            }
        } catch (_: RejectedExecutionException) {
            // It can't keep up, or has already gone: drop only this device.
            peer.close()
        }
    }

    private fun isStopped(): Boolean = synchronized(lock) { stopped }

    /** Ends every link for good, without reporting the devices as disconnected. */
    fun stop() {
        val open = synchronized(lock) {
            stopped = true
            peers.values.toList().also { peers.clear() }
        }
        open.forEach { it.close() }
        pending.toList().forEach { runCatching { it.close() } }
    }

    private companion object {
        const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        const val MAX_QUEUED_FRAMES = 256
        const val WRITE_BUFFER_BYTES = 8 * 1024
        val watchdog: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "stream-handshake-watchdog").apply { isDaemon = true } }
        }
    }
}
