package com.cardgames.core.protocol

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.crypto.hexToBytes
import com.cardgames.core.crypto.toHex

/** The encryption one [StreamGuest] needs. Browsers answer later, so everything reports to a callback; null means it failed. */
interface StreamGuestCrypto {
    /** Makes this connection's ECDH P-256 key pair and gives its public key (SPKI, Base64url without padding). */
    fun newKeyPair(onPublicKey: (String?) -> Unit)

    /** Derives this connection's AES-256-GCM key with the other side's public key and both Player keys. */
    fun derive(remotePublicKey: String, peerA: String, peerB: String, onDone: (Boolean) -> Unit)
    fun encrypt(plain: ByteArray, aad: String, onSealed: (ByteArray?) -> Unit)
    fun decrypt(sealed: ByteArray, aad: String, onPlain: (ByteArray?) -> Unit)

    /** Drops the keys. */
    fun forget()
}

/**
 * The guest's end of an authenticated byte stream to an Android Hub: the same signed key exchange and
 * numbered AES-256-GCM frames as the app's `LanSignedHandshake` and `AuthenticatedStreamPeers`, written
 * without blocking so that a browser can run it. One instance serves one connection.
 */
class StreamGuest(
    private val localPeerId: String,
    private val localPrivateKeyHex: String,
    private val domain: String,
    private val crypto: StreamGuestCrypto,
    /** Set when coming back: only this Hub is accepted. */
    private val expectedHostId: String? = null,
    private val write: (ByteArray) -> Unit,
    private val onConnected: (hostPeerId: String) -> Unit,
    private val onMessage: (TableMessage) -> Unit,
    /** The connection can't go on: a check failed, or the bytes make no sense. Runs once, and not after [close]. */
    private val onFailed: () -> Unit
) {
    private enum class Step { KEY_PAIR, HOST_ID, HOST_KEY, CONFIRM, OPEN, CLOSED }

    private var step = Step.KEY_PAIR
    /** True while a frame is being checked or opened; later ones wait, so they are handled in order. */
    private var busy = false
    private var hostId = ""
    private var publicKey = ""
    private var nextSend = 0L
    private var nextReceive = 0L
    private val outbound = ArrayDeque<ByteArray>()
    private var sealing = false
    private var buffer = ByteArray(1024)
    private var buffered = 0

    fun start() = crypto.newKeyPair { key ->
        if (step != Step.KEY_PAIR) return@newKeyPair
        if (key == null) return@newKeyPair fail()
        val signature = runCatching {
            Ed25519.sign(transcript(localPeerId, key), localPrivateKeyHex.hexToBytes()).toHex()
        }.getOrNull() ?: return@newKeyPair fail()
        publicKey = key
        step = Step.HOST_ID
        write(framed(localPeerId.encodeToByteArray()) + framed("$key|$signature".encodeToByteArray()))
        pump()
    }

    fun receive(bytes: ByteArray) {
        if (step == Step.CLOSED) return
        if (buffered + bytes.size > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, buffered + bytes.size))
        bytes.copyInto(buffer, buffered)
        buffered += bytes.size
        pump()
    }

    fun send(message: TableMessage) {
        if (step != Step.OPEN) return
        outbound.addLast(TableMessageProtobufCodec.encode(message))
        pumpSend()
    }

    fun close() {
        if (step == Step.CLOSED) return
        step = Step.CLOSED
        outbound.clear()
        buffer = ByteArray(0)
        buffered = 0
        crypto.forget()
    }

    private fun fail() {
        if (step == Step.CLOSED) return
        close()
        onFailed()
    }

    private fun pump() {
        while (!busy && step != Step.KEY_PAIR && step != Step.CLOSED) {
            if (buffered < 4) return
            val length = (0 until 4).fold(0) { n, i -> (n shl 8) or (buffer[i].toInt() and 0xFF) }
            if (length !in 1..(if (step == Step.OPEN) MAX_FRAME_BYTES else MAX_GREETING_BYTES)) return fail()
            if (buffered < 4 + length) return
            val frame = buffer.copyOfRange(4, 4 + length)
            buffer.copyInto(buffer, 0, 4 + length, buffered)
            buffered -= 4 + length
            handle(frame)
        }
    }

    private fun handle(frame: ByteArray) {
        when (step) {
            Step.HOST_ID -> {
                val id = frame.decodeToString()
                val canonical = id.length == 64 && id.all { it in '0'..'9' || it in 'a'..'f' }
                if (!canonical || id == localPeerId || (expectedHostId != null && id != expectedHostId)) return fail()
                hostId = id
                step = Step.HOST_KEY
            }
            Step.HOST_KEY -> onHostKey(frame.decodeToString())
            Step.CONFIRM, Step.OPEN -> {
                busy = true
                crypto.decrypt(frame, aad(hostId, nextReceive++)) { plain ->
                    busy = false
                    if (step == Step.CLOSED) return@decrypt
                    // The stream is ordered and reliable: a frame that doesn't open means tampering.
                    if (plain == null) return@decrypt fail()
                    if (step == Step.CONFIRM) {
                        if (!plain.contentEquals(KEY_CONFIRM)) return@decrypt fail()
                        step = Step.OPEN
                        onConnected(hostId)
                    } else {
                        runCatching { TableMessageProtobufCodec.decode(plain) }.getOrNull()?.let(onMessage)
                    }
                    pump()
                }
            }
            Step.KEY_PAIR, Step.CLOSED -> Unit
        }
    }

    private fun onHostKey(wire: String) {
        val key = wire.substringBefore('|')
        val signature = wire.substringAfter('|', "")
        val signed = key.isNotBlank() && key == key.trim() && key != publicKey && signature.length == 128 && runCatching {
            Ed25519.verify(transcript(hostId, key), signature.hexToBytes(), hostId.hexToBytes())
        }.getOrDefault(false)
        if (!signed) return fail()
        busy = true
        crypto.derive(key, localPeerId, hostId) { ok ->
            busy = false
            if (step == Step.CLOSED) return@derive
            if (!ok) return@derive fail()
            step = Step.CONFIRM
            outbound.addFirst(KEY_CONFIRM)
            pumpSend()
            pump()
        }
    }

    /** Seals strictly in order, so frame numbers match the order on the wire. */
    private fun pumpSend() {
        if (sealing) return
        val raw = outbound.removeFirstOrNull() ?: return
        sealing = true
        crypto.encrypt(raw, aad(localPeerId, nextSend++)) { sealed ->
            sealing = false
            if (step == Step.CLOSED) return@encrypt
            if (sealed == null) return@encrypt fail()
            write(framed(sealed))
            pumpSend()
        }
    }

    private fun transcript(sender: String, key: String): ByteArray =
        "MCG-KX-V1|$domain|$sender|$domain|$key".encodeToByteArray()

    private fun aad(sender: String, number: Long): String = "MCG-LAN-TCP-V2|$sender|$number"

    private fun framed(body: ByteArray): ByteArray =
        ByteArray(4) { (body.size shr (24 - 8 * it)).toByte() } + body

    private companion object {
        val KEY_CONFIRM = "MCG-LAN-KEY-CONFIRM-V1".encodeToByteArray()
        const val MAX_GREETING_BYTES = 1024
        const val MAX_FRAME_BYTES = 2 * 1024 * 1024
    }
}
