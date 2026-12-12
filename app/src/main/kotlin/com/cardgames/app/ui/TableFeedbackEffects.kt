package com.cardgames.app.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class TableAudioCue {
    CARD_PLAY,
    SHUFFLE,
    CHIP_CLINK,
    ACTION_TAP,
    DEAL_COMPLETE,
    SLAP,
    TURN_CHIME
}

/**
 * Pure-Kotlin, zero-asset procedural PCM tabletop sound synthesizer (Issue #56).
 * Generates crisp 16-bit mono 22.05 kHz buffers that are cached in memory and unit-testable on JVM.
 */
object TableAudioSynthesizer {
    const val SAMPLE_RATE = 22050

    private val cache = HashMap<TableAudioCue, ShortArray>()

    @Synchronized
    fun pcmFor(cue: TableAudioCue): ShortArray =
        cache.getOrPut(cue) { synthesize(cue) }

    fun synthesize(cue: TableAudioCue): ShortArray = when (cue) {
        TableAudioCue.CARD_PLAY -> synthesizeCardFlick()
        TableAudioCue.SHUFFLE -> synthesizeRiffleShuffle()
        TableAudioCue.CHIP_CLINK -> synthesizeChipClink()
        TableAudioCue.ACTION_TAP -> synthesizeWoodTap()
        TableAudioCue.SLAP -> synthesizeSlapThud()
        TableAudioCue.TURN_CHIME -> synthesizeTurnChime()
        TableAudioCue.DEAL_COMPLETE -> synthesizeWinFanfare()
    }

    private fun synthesizeCardFlick(): ShortArray {
        val len = (SAMPLE_RATE * 0.055).toInt()
        val out = ShortArray(len)
        var seed = 0x51A7B3
        var prev = 0.0
        for (i in 0 until len) {
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0x7FFF) / 16383.5 - 1.0
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 68.0) * (1.0 - exp(-t * 900.0))
            // High-pass crisp paper snap + subtle low card flick body
            val hp = noise - 0.62 * prev
            prev = noise
            val snap = 0.25 * sin(2.0 * PI * 320.0 * t) * exp(-t * 95.0)
            out[i] = ((hp * 0.55 + snap) * env * 18000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeRiffleShuffle(): ShortArray {
        val len = (SAMPLE_RATE * 0.22).toInt()
        val out = ShortArray(len)
        var seed = 0x2F91C3
        var prev = 0.0
        for (i in 0 until len) {
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0x7FFF) / 16383.5 - 1.0
            val t = i.toDouble() / SAMPLE_RATE
            val burst = 0.5 + 0.5 * sin(2.0 * PI * 42.0 * t)
            val env = sin(PI * (i.toDouble() / len)) * (0.35 + 0.65 * burst)
            val hp = noise - 0.58 * prev
            prev = noise
            out[i] = (hp * env * 13500.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeChipClink(): ShortArray {
        val len = (SAMPLE_RATE * 0.095).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 42.0) * (1.0 - exp(-t * 1400.0))
            // Ceramic/clay poker chip dual-harmonic ring
            val tone = 0.55 * sin(2.0 * PI * 2420.0 * t) +
                0.30 * sin(2.0 * PI * 3860.0 * t) +
                0.15 * sin(2.0 * PI * 5180.0 * t)
            out[i] = (tone * env * 15000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeWoodTap(): ShortArray {
        val len = (SAMPLE_RATE * 0.048).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 78.0)
            val tone = 0.7 * sin(2.0 * PI * 540.0 * t) + 0.3 * sin(2.0 * PI * 1180.0 * t)
            out[i] = (tone * env * 15000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeSlapThud(): ShortArray {
        val len = (SAMPLE_RATE * 0.085).toInt()
        val out = ShortArray(len)
        var seed = 0x7E419A
        for (i in 0 until len) {
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0x7FFF) / 16383.5 - 1.0
            val t = i.toDouble() / SAMPLE_RATE
            val bodyFreq = 165.0 - 75.0 * (i.toDouble() / len)
            val thud = sin(2.0 * PI * bodyFreq * t) * exp(-t * 36.0)
            val palm = noise * exp(-t * 90.0) * 0.4
            out[i] = ((thud * 0.8 + palm) * 21000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeTurnChime(): ShortArray {
        val len = (SAMPLE_RATE * 0.14).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 22.0) * (1.0 - exp(-t * 450.0))
            val bell = 0.72 * sin(2.0 * PI * 880.0 * t) + 0.28 * sin(2.0 * PI * 1320.0 * t)
            out[i] = (bell * env * 12000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeWinFanfare(): ShortArray {
        val len = (SAMPLE_RATE * 0.30).toInt()
        val out = ShortArray(len)
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50) // C5-E5-G5-C6
        val noteDur = 0.072
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            var acc = 0.0
            for (n in notes.indices) {
                val start = n * noteDur
                if (t >= start) {
                    val dt = t - start
                    val env = exp(-dt * 14.0) * (1.0 - exp(-dt * 500.0))
                    acc += env * (0.75 * sin(2.0 * PI * notes[n] * dt) + 0.25 * sin(4.0 * PI * notes[n] * dt))
                }
            }
            out[i] = (acc * 9500.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }
}

/**
 * Zero-asset synthesized tabletop audio player backed by a single daemon worker thread (Issue #56).
 * Completely silent when disabled in [com.cardgames.app.data.UiPreferences.soundEnabled]
 * and safely guards against headless or muted audio environments.
 */
object TableFeedbackEffects {
    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mcg-table-audio").apply { isDaemon = true }
    }

    fun playCue(cue: TableAudioCue, enabled: Boolean) {
        if (!enabled) return
        val pcm = TableAudioSynthesizer.pcmFor(cue)
        audioExecutor.execute {
            runCatching {
                val byteLen = pcm.size * 2
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(TableAudioSynthesizer.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(byteLen)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    val waitMs = ((pcm.size.toLong() * 1000L) / TableAudioSynthesizer.SAMPLE_RATE) + 35L
                    Thread.sleep(waitMs)
                } finally {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
        }
    }
}
