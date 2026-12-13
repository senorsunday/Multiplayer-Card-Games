package com.cardgames.core

import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.JoinInviteCodec
import com.cardgames.core.model.PlayMode
import com.cardgames.core.protocol.UltrasonicAcousticModem
import org.junit.Assert.*
import org.junit.Test

class UltrasonicModemReviewFixesTest {

    @Test
    fun demodulateBufferDecodesEveryBurstOfALongRecording() {
        val band = UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK
        val payload = ByteArray(UltrasonicAcousticModem.MAX_CHUNK_BYTES * 5) { (it * 7).toByte() }
        val bursts = UltrasonicAcousticModem.modulatePacket(UltrasonicAcousticModem.PacketType.JOIN_INVITE, payload, band, packetId = 3)
        assertEquals(5, bursts.size)
        val recording = ShortArray(bursts.sumOf { it.size })
        var offset = 0
        for (b in bursts) {
            b.copyInto(recording, offset)
            offset += b.size
        }
        assertTrue("Recording should exceed the 16 s streaming cap", recording.size > UltrasonicAcousticModem.SAMPLE_RATE * 16)
        val frames = UltrasonicAcousticModem.demodulateBuffer(recording, band)
        assertEquals((0 until 5).toList(), frames.map { it.chunkIndex })

        // Incremental feeding yields the same frames and the whole packet.
        val demod = UltrasonicAcousticModem.StreamDemodulator(band)
        val incremental = mutableListOf<UltrasonicAcousticModem.DecodedFrame>()
        var packet: UltrasonicAcousticModem.DecodedPacket? = null
        for (b in bursts) demod.feed(b, onFrame = { incremental += it }, onPacket = { packet = it })
        demod.feed(ShortArray(band.symbolSamples * 2), onFrame = { incremental += it }, onPacket = { packet = it })
        assertEquals(5, incremental.size)
        assertArrayEquals(payload, packet?.payload)
    }

    @Test
    fun ultrasonicNamingPreservesWireOrdinalsLegacySavesAndLocalization() {
        // Legacy persisted JSON paused matches saved under "UHF_RADIO" must still load cleanly.
        assertEquals(PlayMode.ULTRASONIC_AUDIO, PlayMode.fromSerializedName("UHF_RADIO"))
        assertEquals(PlayMode.ULTRASONIC_AUDIO, PlayMode.fromSerializedName("ULTRASONIC_AUDIO"))
        assertEquals(9, PlayMode.ULTRASONIC_AUDIO.ordinal)
        assertEquals(6, JoinInviteCodec.JoinChannel.ULTRASONIC_AUDIO.ordinal)
        assertEquals(0, UltrasonicAcousticModem.AcousticBand.NEAR_ULTRASONIC.ordinal)

        val enLabel = GameplayLocalization.playModeLabel(PlayMode.ULTRASONIC_AUDIO.name, "en")
        assertFalse("English playModeLabel must not reference UHF", enLabel.contains("UHF", ignoreCase = true))
        assertTrue("English playModeLabel should mention Ultrasonic", enLabel.contains("Ultrasonic", ignoreCase = true))
    }
}
