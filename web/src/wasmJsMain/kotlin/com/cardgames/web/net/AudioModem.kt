package com.cardgames.web.net

import com.cardgames.core.protocol.UhfAcousticModem
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@JsFun("() => !!(window.mcgAudio && window.mcgAudio.available())")
external fun audioOutAvailable(): Boolean

@JsFun("() => !!(window.mcgAudio && window.mcgAudio.micAvailable())")
external fun audioInAvailable(): Boolean

// done(true) when playback ends normally, done(false) when it couldn't play.
@JsFun("(b64, done) => window.mcgAudio.play(b64, (ok) => done(!!ok))")
private external fun jsPlay(b64: String, done: (Boolean) -> Unit)

@JsFun("(onChunk, onError) => window.mcgAudio.listen((s) => onChunk(s), (e) => onError(e))")
private external fun jsListen(onChunk: (String) -> Unit, onError: (String) -> Unit)

@JsFun("() => window.mcgAudio && window.mcgAudio.stop()")
private external fun jsStop()

/**
 * The shared 4-FSK [UhfAcousticModem] over WebAudio: the same bursts, bands and ACKs the Android
 * app uses, so a turn can travel between a browser and a phone by sound, even down a phone call.
 */
@OptIn(ExperimentalEncodingApi::class)
object WebAudioModem {
    private var packetCounter = 1 + kotlin.random.Random.nextInt(254)
    private var demod: UhfAcousticModem.StreamDemodulator? = null

    val isListening: Boolean get() = demod != null

    private fun gapSamples(band: UhfAcousticModem.UhfBand): Int =
        UhfAcousticModem.SAMPLE_RATE * (if (band == UhfAcousticModem.UhfBand.NARROWBAND_VOICE) 180 else 120) / 1000

    private fun toBase64(samples: ShortArray): String {
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = samples[i].toInt()
            bytes[2 * i] = v.toByte()
            bytes[2 * i + 1] = (v shr 8).toByte()
        }
        return Base64.Default.encode(bytes)
    }

    private fun play(samples: ShortArray, onDone: (Boolean) -> Unit) = jsPlay(toBase64(samples), onDone)

    /** Plays [payload] as one burst train. Returns the number of chunks, or null when it's too large. */
    /** [onDone] gets true once playback finished, false if the browser couldn't play it. */
    fun send(type: UhfAcousticModem.PacketType, payload: ByteArray, band: UhfAcousticModem.UhfBand, onDone: (Boolean) -> Unit): Int? {
        val id = ((packetCounter++ - 1) and 0x7F) + 1
        val bursts = runCatching { UhfAcousticModem.modulatePacket(type, payload, band, packetId = id) }.getOrNull() ?: return null
        val gap = gapSamples(band)
        val total = bursts.sumOf { it.size } + gap * (bursts.size - 1)
        val all = ShortArray(total)
        var o = 0
        for ((i, b) in bursts.withIndex()) {
            b.copyInto(all, o)
            o += b.size + if (i < bursts.lastIndex) gap else 0
        }
        play(all, onDone)
        return bursts.size
    }

    fun ack(packetId: Int, band: UhfAcousticModem.UhfBand, onDone: (Boolean) -> Unit = {}) =
        play(UhfAcousticModem.modulateAck(packetId, band), onDone)

    /**
     * Listens on the microphone. [onProgress] reports chunks heard of chunks expected; [onPacket]
     * gets each whole packet. Call [stopListening] to release the microphone.
     */
    fun listen(
        band: UhfAcousticModem.UhfBand,
        onProgress: (Int, Int) -> Unit,
        onPacket: (UhfAcousticModem.DecodedPacket) -> Unit,
        onError: (String) -> Unit
    ) {
        stopListening()
        val d = UhfAcousticModem.StreamDemodulator(band)
        demod = d
        jsListen({ b64 ->
            if (demod !== d) return@jsListen
            val bytes = runCatching { Base64.Default.decode(b64) }.getOrNull() ?: return@jsListen
            val samples = ShortArray(bytes.size / 2) { i -> ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }
            d.feed(samples, onPacket = onPacket)
            val (got, of) = d.chunkProgress
            onProgress(got, of)
        }, { err ->
            // A request the player already stopped (or replaced) reports nothing.
            if (demod !== d) return@jsListen
            demod = null
            onError(err)
        })
    }

    fun stopListening() {
        demod = null
        jsStop()
    }
}
