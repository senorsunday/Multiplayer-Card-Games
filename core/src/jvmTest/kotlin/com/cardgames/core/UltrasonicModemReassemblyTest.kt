package com.cardgames.core

import com.cardgames.core.protocol.UltrasonicAcousticModem
import com.cardgames.core.protocol.UltrasonicAcousticModem.AcousticBand
import com.cardgames.core.protocol.UltrasonicAcousticModem.DecodedPacket
import com.cardgames.core.protocol.UltrasonicAcousticModem.PacketType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** How packets sent as several bursts of sound survive lost, repeated, damaged and late bursts. */
class UltrasonicModemReassemblyTest {
    private val band = AcousticBand.AUDIBLE_FALLBACK
    private val payload = ByteArray(UltrasonicAcousticModem.MAX_CHUNK_BYTES * 2 + 5) { (it * 31).toByte() }
    private val bursts = send(payload, packetId = 7)

    private fun send(bytes: ByteArray, packetId: Int, type: PacketType = PacketType.TURN_STATE) =
        UltrasonicAcousticModem.modulatePacket(type, bytes, band, packetId)

    /** A receiver that keeps every whole packet it hears. */
    private inner class Receiver {
        val modem = UltrasonicAcousticModem.StreamDemodulator(band)
        val packets = mutableListOf<DecodedPacket>()

        fun hear(vararg sounds: ShortArray) = apply {
            for (sound in sounds) modem.feed(sound, onPacket = { packets += it })
            // Trailing quiet lets the last burst finish decoding.
            modem.feed(ShortArray(band.symbolSamples * 2), onPacket = { packets += it })
        }
    }

    private fun quiet(seconds: Int) = ShortArray(UltrasonicAcousticModem.SAMPLE_RATE * seconds)

    @Test
    fun burstsMayArriveInAnyOrderAndTwice() {
        val (a, b, c) = bursts
        val receiver = Receiver().hear(c, a, a)
        assertEquals("two of three heard", 2 to 3, receiver.modem.chunkProgress)
        assertTrue(receiver.packets.isEmpty())
        receiver.hear(b)
        assertArrayEquals(payload, receiver.packets.single().payload)
        assertEquals(7, receiver.packets.single().packetId)
        assertEquals(0 to 0, receiver.modem.chunkProgress)
    }

    @Test
    fun aDamagedBurstIsCountedAndItsRepeatCompletesThePacket() {
        val (a, b, c) = bursts
        val damaged = b.copyOf()
        // Replace two symbols near the end, inside the payload, with another part of the burst.
        val symbol = band.symbolSamples
        val at = (damaged.size / symbol - 14) * symbol
        for (i in 0 until symbol * 2) damaged[at + i] = b[i]
        val receiver = Receiver().hear(a, damaged, c)
        assertTrue(receiver.modem.crcErrorsDetected > 0)
        assertTrue("a damaged burst must not complete a packet", receiver.packets.isEmpty())
        receiver.hear(b)
        assertArrayEquals(payload, receiver.packets.single().payload)
    }

    @Test
    fun burstsOfTwoPacketsAreNeverMixed() {
        val other = send(ByteArray(payload.size) { 1 }, packetId = 8)
        val receiver = Receiver().hear(bursts[0], bursts[1], other[2])
        assertTrue(receiver.packets.isEmpty())
        assertEquals("the newer packet replaced the older one", 1 to 3, receiver.modem.chunkProgress)
        receiver.hear(other[0], other[1])
        assertArrayEquals(ByteArray(payload.size) { 1 }, receiver.packets.single().payload)
    }

    @Test
    fun aPacketLeftUnfinishedForHalfAMinuteIsForgotten() {
        val receiver = Receiver().hear(bursts[0], bursts[1], quiet(20))
        assertEquals("still waiting after 20 s", 2 to 3, receiver.modem.chunkProgress)
        receiver.hear(quiet(12))
        assertEquals(0 to 0, receiver.modem.chunkProgress)
        receiver.hear(bursts[2])
        assertTrue("the late burst alone is no packet", receiver.packets.isEmpty())
    }

    @Test
    fun resetForgetsBurstsAlreadyHeard() {
        val receiver = Receiver().hear(bursts[0], bursts[1])
        receiver.modem.reset()
        assertEquals(0 to 0, receiver.modem.chunkProgress)
        assertTrue(receiver.hear(bursts[2]).packets.isEmpty())
    }

    @Test
    fun emptyPacketsAndAcknowledgementsAreWholeInOneBurst() {
        val receiver = Receiver().hear(send(ByteArray(0), 1, PacketType.JOIN_INVITE).single())
        assertEquals(DecodedPacket(PacketType.JOIN_INVITE, 1, ByteArray(0)), receiver.packets.single())
        val ack = Receiver().hear(send("OK".toByteArray(), 9, PacketType.ACK).single()).packets.single()
        assertEquals(PacketType.ACK to 9, ack.type to ack.packetId)
    }

    @Test
    fun aPayloadTooBigForOnePacketIsRefused() {
        val limit = UltrasonicAcousticModem.MAX_CHUNK_BYTES * UltrasonicAcousticModem.MAX_TOTAL_CHUNKS
        assertThrows(IllegalArgumentException::class.java) { send(ByteArray(limit + 1), 1) }
    }
}
