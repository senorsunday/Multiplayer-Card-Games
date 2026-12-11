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
import com.cardgames.core.protocol.UhfAcousticModem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class UhfTransceiverStatus(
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
 * Real Android audio transceiver for UHF near-ultrasonic (`18.0–19.44 kHz`), audible fallback
 * (`2.76–4.20 kHz`), and narrowband phone-call voice (`780–2,400 Hz`) game joining and turn sync.
 */
class UhfTransceiver(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _status = MutableStateFlow(UhfTransceiverStatus())
    val status: StateFlow<UhfTransceiverStatus> = _status.asStateFlow()

    private val packetCounter = AtomicInteger(1 + java.security.SecureRandom().nextInt(254))
    private val listenGeneration = AtomicInteger(0)
    @Volatile private var lastAckedPacketId: Int = -1
    @Volatile private var activeRecorder: AudioRecord? = null
    private var listenJob: Job? = null
    private var transmitJob: Job? = null
    private var ackJob: Job? = null

    fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening(
        band: UhfAcousticModem.UhfBand,
        onPacketReceived: (UhfAcousticModem.DecodedPacket) -> Unit
    ) {
        stopListening()
        if (!hasRecordAudioPermission()) {
            _status.value = _status.value.copy(isListening = false, lastError = "Microphone permission required")
            return
        }
        val gen = listenGeneration.incrementAndGet()
        val demod = UhfAcousticModem.StreamDemodulator(band)
        _status.value = _status.value.copy(
            isListening = true,
            signalLevel = 0f,
            chunksReceived = 0,
            chunksExpected = 0,
            lastError = null
        )

        listenJob = scope.launch(Dispatchers.Default) {
            val minBuf = AudioRecord.getMinBufferSize(
                UhfAcousticModem.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val recorder = createBestAudioRecord(minBuf * 2)
            if (recorder == null) {
                if (listenGeneration.get() == gen) {
                    _status.value = _status.value.copy(isListening = false, lastError = "Audio recorder unavailable")
                }
                return@launch
            }
            if (listenGeneration.get() != gen) {
                runCatching { recorder.release() }
                return@launch
            }
            activeRecorder = recorder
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
                                if (packet.type == UhfAcousticModem.PacketType.ACK) {
                                    lastAckedPacketId = packet.packetId
                                }
                                scope.launch(Dispatchers.Main) {
                                    if (listenGeneration.get() == gen) {
                                        onPacketReceived(packet)
                                    }
                                }
                            }
                        )
                        val (rxDone, rxTotal) = demod.chunkProgress
                        if (listenGeneration.get() == gen) {
                            _status.value = _status.value.copy(
                                signalLevel = demod.lastSignalLevel,
                                chunksReceived = rxDone,
                                chunksExpected = rxTotal,
                                crcErrors = demod.crcErrorsDetected
                            )
                        }
                    } else if (n < 0) {
                        delay(25L)
                    }
                }
            } catch (_: SecurityException) {
                if (listenGeneration.get() == gen) {
                    _status.value = _status.value.copy(isListening = false, lastError = "Microphone permission required")
                }
            } catch (t: Throwable) {
                if (listenGeneration.get() == gen) {
                    _status.value = _status.value.copy(isListening = false, lastError = t.message ?: "Audio record error")
                }
            } finally {
                if (activeRecorder === recorder) activeRecorder = null
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                readBuf.fill(0)
                demod.reset()
                if (listenGeneration.get() == gen) {
                    _status.value = _status.value.copy(
                        isListening = false,
                        signalLevel = 0f,
                        chunksReceived = 0,
                        chunksExpected = 0
                    )
                }
            }
        }
    }

    fun stopListening() {
        listenGeneration.incrementAndGet()
        runCatching { activeRecorder?.stop() }
        listenJob?.cancel()
        listenJob = null
        _status.value = _status.value.copy(
            isListening = false,
            signalLevel = 0f,
            chunksReceived = 0,
            chunksExpected = 0
        )
    }

    fun transmitPacket(
        type: UhfAcousticModem.PacketType,
        payload: ByteArray,
        band: UhfAcousticModem.UhfBand,
        maxAttempts: Int = if (band == UhfAcousticModem.UhfBand.NARROWBAND_VOICE) 2 else 1,
        onComplete: (Boolean) -> Unit = {}
    ) {
        transmitJob?.cancel()
        val id = ((packetCounter.getAndIncrement() - 1) and 0x7F) + 1
        lastAckedPacketId = -1
        transmitJob = scope.launch(Dispatchers.Default) {
            val bursts = runCatching {
                UhfAcousticModem.modulatePacket(type, payload, band, packetId = id)
            }.getOrNull()
            if (bursts == null) {
                _status.value = _status.value.copy(isTransmitting = false, lastError = "Payload too large for acoustic transfer")
                withContext(Dispatchers.Main) { onComplete(false) }
                return@launch
            }
            var ok = true
            val attempts = maxAttempts.coerceIn(1, 3)
            try {
                for (attempt in 1..attempts) {
                    if (!isActive || lastAckedPacketId == id) break
                    _status.value = _status.value.copy(
                        isTransmitting = true,
                        transmitChunkIndex = 0,
                        transmitChunkTotal = bursts.size,
                        retryAttempt = attempt,
                        lastError = null
                    )
                    for ((idx, burst) in bursts.withIndex()) {
                        if (!isActive) {
                            ok = false
                            break
                        }
                        _status.value = _status.value.copy(transmitChunkIndex = idx + 1)
                        playPcmBurst(burst)
                        if (idx < bursts.lastIndex) {
                            delay(if (band == UhfAcousticModem.UhfBand.NARROWBAND_VOICE) 180L else 120L)
                        }
                    }
                    if (!ok || attempt >= attempts) break
                    _status.value = _status.value.copy(isTransmitting = false)
                    delay(900L)
                }
            } catch (t: Throwable) {
                ok = false
                _status.value = _status.value.copy(lastError = t.message ?: "Audio transmit error")
            } finally {
                _status.value = _status.value.copy(
                    isTransmitting = false,
                    transmitChunkIndex = 0,
                    transmitChunkTotal = 0,
                    retryAttempt = 0
                )
                withContext(Dispatchers.Main) { onComplete(ok) }
            }
        }
    }

    /**
     * Plays the ACK for [packetId]. [onComplete] runs once playback has finished (or was skipped or
     * stopped), so callers can wait for the ACK before closing the UI that owns this transceiver.
     */
    fun transmitAck(packetId: Int, band: UhfAcousticModem.UhfBand, onComplete: () -> Unit = {}) {
        ackJob?.cancel()
        ackJob = scope.launch(Dispatchers.Default) {
            try {
                if (_status.value.isTransmitting) return@launch
                val burst = UhfAcousticModem.modulateAck(packetId, band)
                _status.value = _status.value.copy(isTransmitting = true)
                try {
                    playPcmBurst(burst)
                } finally {
                    _status.value = _status.value.copy(isTransmitting = false)
                }
            } finally {
                onComplete()
            }
        }
    }

    fun stopAll() {
        stopListening()
        transmitJob?.cancel()
        transmitJob = null
        ackJob?.cancel()
        ackJob = null
        _status.value = UhfTransceiverStatus()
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
                    UhfAcousticModem.SAMPLE_RATE,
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
            UhfAcousticModem.SAMPLE_RATE,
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
                    .setSampleRate(UhfAcousticModem.SAMPLE_RATE)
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
            while (written < samples.size) {
                val count = minOf(2048, samples.size - written)
                val res = track.write(samples, written, count, AudioTrack.WRITE_BLOCKING)
                if (res <= 0) {
                    throw IllegalStateException("AudioTrack write failed ($res)")
                }
                written += res
            }
            val durationMs = (byteLen.toLong() * 1000L) / (UhfAcousticModem.SAMPLE_RATE * 2L)
            delay(minOf(250L, durationMs.coerceAtLeast(40L)))
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
