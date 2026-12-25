package com.cardgames.app.network

import com.cardgames.core.protocol.PacketJoiner
import com.cardgames.core.protocol.PacketSplitter
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** A [StreamLink] over a connection that only carries small packets, like Bluetooth GATT. */
internal class PacketLink(
    /** The largest packet the connection carries now. */
    private val maxPacket: () -> Int,
    /** Sends one packet and waits until the next may follow; false if it couldn't be sent. */
    private val transmit: (ByteArray) -> Boolean,
    private val onClose: () -> Unit
) : StreamLink {
    private val splitter = PacketSplitter()
    private val joiner = PacketJoiner()
    private val closed = AtomicBoolean(false)
    private val waiting = LinkedBlockingQueue<ByteArray>()
    private val waitingBytes = AtomicInteger(0)

    /** One packet from the other side, in the order they arrived. */
    fun receive(packet: ByteArray) {
        if (closed.get()) return
        val bytes = joiner.accept(packet)
        if (bytes == null || waitingBytes.addAndGet(bytes.size) > MAX_WAITING_BYTES) return close()
        if (bytes.isNotEmpty()) waiting += bytes
    }

    override val input: InputStream = object : InputStream() {
        private var current = END
        private var position = 0

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (position == current.size) {
                val next = waiting.take()
                if (next === END) {
                    waiting += END // For any later read.
                    return -1
                }
                waitingBytes.addAndGet(-next.size)
                current = next
                position = 0
            }
            val count = minOf(length, current.size - position)
            current.copyInto(target, offset, position, position + count)
            position += count
            return count
        }
    }

    override val output: OutputStream = object : OutputStream() {
        override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)

        override fun write(source: ByteArray, offset: Int, length: Int) {
            for (packet in splitter.split(source.copyOfRange(offset, offset + length), maxPacket())) {
                if (closed.get() || !transmit(packet)) throw IOException("The connection has ended")
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        waiting += END
        onClose()
    }

    private companion object {
        val END = ByteArray(0)
        const val MAX_WAITING_BYTES = 4 * 1024 * 1024
    }
}
