package com.cardgames.app.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.cardgames.core.protocol.UltrasonicAcousticModem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class UltrasonicTransceiverStatus(
    val isListening: Boolean = false,
    val isTransmitting: Boolean = false,
    val signalLevel: Float = 0f,
    val chunksReceived: Int = 0,
    val chunksExpected: Int = 0,
    val transmitChunkIndex: Int = 0,
    val transmitChunkTotal: Int = 0,
    val crcErrors: Int = 0,
    val retryAttempt: Int = 0,
    val lastError: String? = null
)

/**
 * Real Android audio transceiver for near-ultrasonic (`18.0–19.44 kHz`), audible fallback
 * (`2.76–4.20 kHz`), and narrowband phone-call voice (`780–2,400 Hz`) game joining and turn sync.
 */
class UltrasonicTransceiver(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _status = MutableStateFlow(UltrasonicTransceiverStatus())
    val status: StateFlow<UltrasonicTransceiverStatus> = _status.asStateFlow()

    private val packetCounter = AtomicInteger(1 + java.security.SecureRandom().nextInt(254))
    private val listenGeneration = AtomicInteger(0)
    @Volatile private var lastAckedPacketId: Int = -1
    @Volatile private var activeRecorder: AudioRecord? = null
    /** Playbacks (packet or ACK) currently using the speaker; [UltrasonicTransceiverStatus.isTransmitting] while > 0. */
    private val activePlaybacks = AtomicInteger(0)
    private var listenJob: Job? = null
    private var transmitJob: Job? = null
    private var ackJob: Job? = null

    private companion object {
        /** Peer decode + reply latency allowed on top of the ACK burst itself. */
        const val ACK_TURNAROUND_MS = 1_500L
        /** How often a full speaker buffer is checked again. */
        const val WRITE_POLL_MS = 10L
        /** How long a speaker buffer may stay full before the burst gives up. */
        const val WRITE_STALL_LIMIT_MS = 2_000L
    }

    fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Guards the playback count and the busy flag together, so they can't disagree. */
    private val playbackLock = Any()

    private fun beginPlayback() = synchronized(playbackLock) {
        activePlaybacks.incrementAndGet()
        _status.update { it.copy(isTransmitting = true) }
    }

    private fun endPlayback() = synchronized(playbackLock) {
        val remaining = activePlaybacks.decrementAndGet().coerceAtLeast(0)
        // Another playback (packet or ACK) may still own the speaker: keep the flag until all finish.
        _status.update { it.copy(isTransmitting = remaining > 0) }
    }

    fun startListening(
        band: UltrasonicAcousticModem.AcousticBand,
        onPacketReceived: (UltrasonicAcousticModem.DecodedPacket) -> Unit
    ) {
        stopListening()
        if (!hasRecordAudioPermission()) {
            _status.update { it.copy(isListening = false, lastError = "Microphone permission required") }
            return
        }
        val gen = listenGeneration.incrementAndGet()
        val demod = UltrasonicAcousticModem.StreamDemodulator(band)
        _status.update {
            it.copy(
                isListening = true,
                signalLevel = 0f,
                chunksReceived = 0,
                chunksExpected = 0,
                lastError = null
            )
        }

        listenJob = scope.launch(Dispatchers.Default) {
            // Packet deliveries are children of this listen job, so stopListening() cancels queued ones.
            val listenScope: CoroutineScope = this
            val minBuf = AudioRecord.getMinBufferSize(
                UltrasonicAcousticModem.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val recorder = createBestAudioRecord(minBuf * 2)
            if (recorder == null) {
                if (listenGeneration.get() == gen) {
                    _status.update { it.copy(isListening = false, lastError = "Audio recorder unavailable") }
                }
                return@launch
            }
            if (listenGeneration.get() != gen) {
                runCatching { recorder.release() }
                return@launch
            }
            activeRecorder = recorder
            // stopListening() may have run between the check above and publishing the recorder.
            if (listenGeneration.get() != gen) {
                if (activeRecorder === recorder) activeRecorder = null
                runCatching { recorder.release() }
                return@launch
            }
            val readBuf = ShortArray(2048)

            try {
                recorder.startRecording()
                while (isActive && listenGeneration.get() == gen) {
                    val n = recorder.read(readBuf, 0, readBuf.size)
                    if (n > 0) {
                        if (_status.value.isTransmitting) continue
                        demod.feed(
                            chunk = readBuf,
                            length = n,
                            onPacket = { packet ->
                                if (listenGeneration.get() != gen) return@feed
                                if (packet.type == UltrasonicAcousticModem.PacketType.ACK) {
                                    lastAckedPacketId = packet.packetId
                                }
                                listenScope.launch(Dispatchers.Main) {
                                    if (isActive && listenGeneration.get() == gen) {
                                        onPacketReceived(packet)
                                    }
                                }
                            }
                        )
                        val (rxDone, rxTotal) = demod.chunkProgress
                        if (listenGeneration.get() == gen) {
                            _status.update {
                                it.copy(
                                    signalLevel = demod.lastSignalLevel,
                                    chunksReceived = rxDone,
                                    chunksExpected = rxTotal,
                                    crcErrors = demod.crcErrorsDetected
                                )
                            }
                        }
                    } else if (n == AudioRecord.ERROR_DEAD_OBJECT || n == AudioRecord.ERROR_INVALID_OPERATION) {
                        // This recorder can never deliver audio again: end the session and surface why.
                        throw IllegalStateException("Microphone capture stopped (AudioRecord error $n)")
                    } else if (n < 0) {
                        delay(25L)
                    }
                }
            } catch (_: SecurityException) {
                if (listenGeneration.get() == gen) {
                    _status.update { it.copy(isListening = false, lastError = "Microphone permission required") }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (listenGeneration.get() == gen) {
                    _status.update { it.copy(isListening = false, lastError = t.message ?: "Audio record error") }
                }
            } finally {
                if (activeRecorder === recorder) activeRecorder = null
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                readBuf.fill(0)
                demod.reset()
                if (listenGeneration.get() == gen) {
                    _status.update {
                        it.copy(
                            isListening = false,
                            signalLevel = 0f,
                            chunksReceived = 0,
                            chunksExpected = 0
                        )
                    }
                }
            }
        }
    }

    fun stopListening() {
        listenGeneration.incrementAndGet()
        runCatching { activeRecorder?.stop() }
        listenJob?.cancel()
        listenJob = null
        _status.update {
            it.copy(
                isListening = false,
                signalLevel = 0f,
                chunksReceived = 0,
                chunksExpected = 0
            )
        }
    }

    /**
     * Transmits [payload]. Retries (narrowband default: 2 attempts) are ACK-based, so they only apply
     * while this transceiver is listening; with capture off the send is explicitly unacknowledged.
     */
    fun transmitPacket(
        type: UltrasonicAcousticModem.PacketType,
        payload: ByteArray,
        band: UltrasonicAcousticModem.AcousticBand,
        maxAttempts: Int = if (band == UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE) 2 else 1,
        onComplete: (Boolean) -> Unit = {}
    ) {
        transmitJob?.cancel()
        val id = ((packetCounter.getAndIncrement() - 1) and 0x7F) + 1
        lastAckedPacketId = -1
        // Without a receive job nothing can observe the peer's ACK, so never retry blindly.
        val canObserveAck = _status.value.isListening
        transmitJob = scope.launch(Dispatchers.Default) {
            val bursts = runCatching {
                UltrasonicAcousticModem.modulatePacket(type, payload, band, packetId = id)
            }.getOrNull()
            if (bursts == null) {
                _status.update { it.copy(lastError = "Payload too large for acoustic transfer") }
                withContext(Dispatchers.Main) { onComplete(false) }
                return@launch
            }
            var ok = true
            val attempts = if (canObserveAck) maxAttempts.coerceIn(1, 3) else 1
            try {
                for (attempt in 1..attempts) {
                    if (!isActive || lastAckedPacketId == id) break
                    _status.update {
                        it.copy(
                            transmitChunkIndex = 0,
                            transmitChunkTotal = bursts.size,
                            retryAttempt = attempt,
                            lastError = null
                        )
                    }
                    beginPlayback()
                    try {
                        for ((idx, burst) in bursts.withIndex()) {
                            if (!isActive) {
                                ok = false
                                break
                            }
                            _status.update { it.copy(transmitChunkIndex = idx + 1) }
                            playPcmBurst(burst)
                            if (idx < bursts.lastIndex) {
                                delay(if (band == UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE) 180L else 120L)
                            }
                        }
                    } finally {
                        endPlayback()
                    }
                    if (!ok || attempt >= attempts) break
                    awaitAck(id, ackWindowMs(id, band))
                }
            } catch (c: CancellationException) {
                ok = false
                throw c
            } catch (t: Throwable) {
                ok = false
                _status.update { it.copy(lastError = t.message ?: "Audio transmit error") }
            } finally {
                _status.update {
                    it.copy(
                        transmitChunkIndex = 0,
                        transmitChunkTotal = 0,
                        retryAttempt = 0
                    )
                }
                withContext(Dispatchers.Main) { onComplete(ok) }
            }
        }
    }

    /** Receive window after playback: the peer's full ACK burst plus turnaround time. */
    private fun ackWindowMs(packetId: Int, band: UltrasonicAcousticModem.AcousticBand): Long {
        val ackSamples = runCatching { UltrasonicAcousticModem.modulateAck(packetId, band).size }.getOrDefault(0)
        val ackDurationMs = ackSamples.toLong() * 1000L / UltrasonicAcousticModem.SAMPLE_RATE
        return ackDurationMs + ACK_TURNAROUND_MS
    }

    private suspend fun awaitAck(packetId: Int, windowMs: Long) {
        val deadline = System.currentTimeMillis() + windowMs
        while (lastAckedPacketId != packetId && System.currentTimeMillis() < deadline) {
            delay(50L)
        }
    }

    /**
     * Plays the ACK for [packetId], waiting for the speaker if another burst is still playing.
     * [onComplete] runs once it is over with true when the ACK played, false when it couldn't (the
     * sender then keeps repeating), so callers can wait for it before closing the UI that owns this
     * transceiver. Playback failures never escape the job.
     */
    private val ACK_WAIT_FOR_SPEAKER_MS = 10_000L

    fun transmitAck(packetId: Int, band: UltrasonicAcousticModem.AcousticBand, onComplete: (played: Boolean) -> Unit = {}) {
        ackJob?.cancel()
        ackJob = scope.launch(Dispatchers.Default) {
            var played = false
            try {
                // Queue behind a burst that is still playing rather than skipping the ACK.
                var waited = 0L
                while (_status.value.isTransmitting && waited < ACK_WAIT_FOR_SPEAKER_MS) {
                    delay(50L)
                    waited += 50L
                }
                if (_status.value.isTransmitting) {
                    _status.update { it.copy(lastError = "Couldn't reply: the speaker is busy") }
                    return@launch
                }
                val burst = UltrasonicAcousticModem.modulateAck(packetId, band)
                beginPlayback()
                try {
                    playPcmBurst(burst)
                    played = true
                } finally {
                    endPlayback()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _status.update { it.copy(lastError = "ACK playback failed: ${t.message ?: "audio error"}") }
            } finally {
                onComplete(played)
            }
        }
    }

    fun stopAll() {
        stopListening()
        transmitJob?.cancel()
        transmitJob = null
        ackJob?.cancel()
        ackJob = null
        // A cancelled burst still holds the speaker until its track is released (endPlayback runs
        // then), so keep the speaker marked busy while any playback is still winding down.
        synchronized(playbackLock) { _status.value = UltrasonicTransceiverStatus(isTransmitting = activePlaybacks.get() > 0) }
    }

    private fun createBestAudioRecord(bufferBytes: Int): AudioRecord? {
        if (!hasRecordAudioPermission()) return null
        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val rec = runCatching {
                @Suppress("MissingPermission")
                AudioRecord(
                    source,
                    UltrasonicAcousticModem.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) return rec
            runCatching { rec?.release() }
        }
        return null
    }

    private suspend fun playPcmBurst(samples: ShortArray) {
        val byteLen = samples.size * 2
        val minBuf = AudioTrack.getMinBufferSize(
            UltrasonicAcousticModem.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(UltrasonicAcousticModem.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBuf * 2, 8192))
            .build()

        try {
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                throw IllegalStateException("AudioTrack failed to initialize")
            }
            track.play()
            var written = 0
            var stalledMs = 0L
            while (written < samples.size) {
                // Non-blocking writes, waiting with a cancellable delay while the buffer is full, so a
                // stopped burst frees the speaker at once instead of after a blocked write returns.
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val count = minOf(2048, samples.size - written)
                val res = track.write(samples, written, count, AudioTrack.WRITE_NON_BLOCKING)
                when {
                    res < 0 -> throw IllegalStateException("AudioTrack write failed ($res)")
                    res == 0 -> {
                        // A track that never drains (a stuck audio route) must not hold the speaker forever.
                        if (stalledMs >= WRITE_STALL_LIMIT_MS) throw IllegalStateException("AudioTrack stopped draining")
                        delay(WRITE_POLL_MS)
                        stalledMs += WRITE_POLL_MS
                    }
                    else -> {
                        written += res
                        stalledMs = 0L
                    }
                }
            }
            val durationMs = (byteLen.toLong() * 1000L) / (UltrasonicAcousticModem.SAMPLE_RATE * 2L)
            delay(minOf(250L, durationMs.coerceAtLeast(40L)))
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
