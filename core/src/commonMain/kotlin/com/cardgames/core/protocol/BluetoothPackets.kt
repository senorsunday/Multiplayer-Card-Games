package com.cardgames.core.protocol

/**
 * How a browser reaches an Android Hub over Bluetooth. Browsers can't open the L2CAP channel that Android
 * guests use, so the Hub also offers a GATT service that carries the same byte stream in small packets:
 * the guest writes packets to [TO_HOST], and the Hub sends its own as notifications of [TO_GUEST].
 */
object BluetoothPackets {
    const val SERVICE = "6d636774-0010-4b1e-9c5a-2f0d7a51c3e8"

    /** Written by the guest. Reading it gives the largest packet this connection carries (2 bytes, big-endian). */
    const val TO_HOST = "6d636774-0011-4b1e-9c5a-2f0d7a51c3e8"
    const val TO_GUEST = "6d636774-0012-4b1e-9c5a-2f0d7a51c3e8"

    /** What the key exchange's signatures are bound to, on both kinds of Bluetooth connection. */
    const val DOMAIN = "BLUETOOTH"

    /** What every Bluetooth LE connection carries, and the most one GATT value may hold. */
    const val MIN_PACKET = 20
    const val MAX_PACKET = 512
}

/** Cuts a byte stream into packets, each led by a counter so that a lost one is noticed. */
class PacketSplitter {
    private var counter = 0

    fun split(bytes: ByteArray, maxPacket: Int): List<ByteArray> {
        val room = maxPacket.coerceIn(BluetoothPackets.MIN_PACKET, BluetoothPackets.MAX_PACKET) - 1
        return (bytes.indices step room).map { start ->
            byteArrayOf((counter++).toByte()) + bytes.copyOfRange(start, minOf(bytes.size, start + room))
        }
    }
}

/** Reads what [PacketSplitter] wrote. */
class PacketJoiner {
    private var expected = 0

    /** The stream bytes in [packet], or null if a packet before it went missing: the stream can't go on. */
    fun accept(packet: ByteArray): ByteArray? {
        if (packet.isEmpty() || packet[0] != expected.toByte()) return null
        expected++
        return packet.copyOfRange(1, packet.size)
    }
}
