package com.cardgames.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.cardgames.core.platform.Base64Url
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.UltrasonicAcousticModem
import com.cardgames.web.net.WebAudioModem
import com.cardgames.web.net.audioInAvailable
import com.cardgames.web.net.audioOutAvailable

private val BANDS = listOf(
    UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE to "Phone call",
    UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK to "Audible",
    UltrasonicAcousticModem.AcousticBand.NEAR_ULTRASONIC to "Near-silent"
)

@Composable
private fun BandPicker(band: UltrasonicAcousticModem.AcousticBand, onPick: (UltrasonicAcousticModem.AcousticBand) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((b, label) in BANDS) FilterChip(selected = b == band, onClick = { onPick(b) }, label = { Text(label) })
    }
}

/** "Play by sound" for a turn code: the same bursts the Android app sends and listens for. */
@Composable
fun SoundSend(code: String) {
    if (!audioOutAvailable()) return
    val bytes = remember(code) {
        MessageTurnCodec.extractCode(code)?.let { runCatching { MessageTurnCodec.encodeCompressedBytes(MessageTurnCodec.decode(it)) }.getOrNull() }
    } ?: return
    var open by remember { mutableStateOf(false) }
    var band by remember { mutableStateOf(UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE) }
    var status by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    if (!open) {
        OutlinedButton(onClick = { open = true }) { Text("Send by sound") }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Hold the speaker near the other device while it listens. Phone call works through a call; near-silent needs a good speaker.", style = MaterialTheme.typography.bodySmall)
        BandPicker(band) { band = it }
        Button(enabled = !playing, onClick = {
            playing = true
            var finished = false
            val chunks = WebAudioModem.send(UltrasonicAcousticModem.PacketType.TURN_STATE, bytes, band) { ok ->
                finished = true
                playing = false
                status = if (ok) "Sent. If the other device didn't get it, play it again."
                else "This browser couldn't play the sound. Try again, or share the turn another way."
            }
            if (chunks == null) {
                playing = false
                status = "This turn is too large to send by sound."
            } else if (!finished) status = "Playing $chunks bursts…"
        }) { Text(if (playing) "Playing…" else "Play turn") }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Listens for a turn sent by sound and hands back its turn code. */
@Composable
fun SoundListen(onTurnCode: (String) -> Unit) {
    if (!audioInAvailable()) return
    var band by remember { mutableStateOf(UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE) }
    var listening by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    // Bumped when the screen closes or listening stops, so a late ACK callback can't open a turn.
    var attempt by remember { mutableStateOf(0) }
    DisposableEffect(Unit) { onDispose { attempt++; WebAudioModem.stopListening() } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BandPicker(band) {
            band = it
            if (listening) { WebAudioModem.stopListening(); listening = false; status = null }
        }
        Button(onClick = {
            if (listening) {
                WebAudioModem.stopListening()
                attempt++
                listening = false
                status = null
                return@Button
            }
            val mine = ++attempt
            listening = true
            status = "Listening… play the turn on the other device."
            WebAudioModem.listen(band, onProgress = { got, of ->
                if (of > 0) status = "Heard $got of $of bursts…"
            }, onPacket = { packet ->
                if (packet.type != UltrasonicAcousticModem.PacketType.TURN_STATE) return@listen
                // Check the signature too before acknowledging: a turn that won't open keeps us listening.
                val ok = runCatching { MessageTurnCodec.decodeCompressedBytes(packet.payload).verifySignature() }.getOrDefault(false)
                if (!ok) {
                    status = "That turn was damaged. Ask them to play it again."
                    return@listen
                }
                WebAudioModem.stopListening()
                listening = false
                status = "Turn received."
                // Answer with an ACK so an Android sender stops repeating, and open the turn now: a
                // suspended audio output may never finish the ACK, and the turn mustn't wait on it.
                WebAudioModem.ack(packet.packetId, band) {}
                if (attempt == mine) onTurnCode(MessageTurnCodec.PREFIX + Base64Url.encode(packet.payload))
            }, onError = {
                listening = false
                status = "The microphone isn't available: $it"
            })
        }) { Text(if (listening) "Stop listening" else "Listen for a turn by sound") }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
