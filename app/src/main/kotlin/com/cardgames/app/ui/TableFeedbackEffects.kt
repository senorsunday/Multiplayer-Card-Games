package com.cardgames.app.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors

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
