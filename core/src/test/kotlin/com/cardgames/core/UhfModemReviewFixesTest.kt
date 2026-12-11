package com.cardgames.core

import com.cardgames.core.protocol.UhfAcousticModem
import org.junit.Assert.*
import org.junit.Test

class UhfModemReviewFixesTest {

    @Test
    fun demodulateBufferDecodesEveryBurstOfALongRecording() {
        val band = UhfAcousticModem.UhfBand.AUDIBLE_FALLBACK
        val payload = ByteArray(UhfAcousticModem.MAX_CHUNK_BYTES * 5) { (it * 7).toByte() }
        val bursts = UhfAcousticModem.modulatePacket(UhfAcousticModem.PacketType.JOIN_INVITE, payload, band, packetId = 3)
        assertEquals(5, bursts.size)
        val recording = ShortArray(bursts.sumOf { it.size })
        var offset = 0
        for (b in bursts) {
            b.copyInto(recording, offset)
            offset += b.size
        }
        assertTrue("Recording should exceed the 16 s streaming cap", recording.size > UhfAcousticModem.SAMPLE_RATE * 16)
        val frames = UhfAcousticModem.demodulateBuffer(recording, band)
        assertEquals((0 until 5).toList(), frames.map { it.chunkIndex })

        // Incremental feeding yields the same frames and the whole packet.
        val demod = UhfAcousticModem.StreamDemodulator(band)
        val incremental = mutableListOf<UhfAcousticModem.DecodedFrame>()
        var packet: UhfAcousticModem.DecodedPacket? = null
        for (b in bursts) demod.feed(b, onFrame = { incremental += it }, onPacket = { packet = it })
        demod.feed(ShortArray(band.symbolSamples * 2), onFrame = { incremental += it }, onPacket = { packet = it })
        assertEquals(5, incremental.size)
        assertArrayEquals(payload, packet?.payload)
    }
}
