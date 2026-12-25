package com.cardgames.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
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
import com.cardgames.app.ui.ChoiceField
import com.cardgames.app.ui.LocalAppLocale
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.UltrasonicAcousticModem
import com.cardgames.web.net.WebAudioModem
import com.cardgames.web.net.audioInAvailable
import com.cardgames.web.net.audioOutAvailable

private val BANDS = listOf(
    UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE,
    UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK,
    UltrasonicAcousticModem.AcousticBand.NEAR_ULTRASONIC
)

@Composable
private fun BandPicker(band: UltrasonicAcousticModem.AcousticBand, onPick: (UltrasonicAcousticModem.AcousticBand) -> Unit) {
    val uiLoc = LocalAppLocale.current.code
    ChoiceField(
        label = GameplayLocalization.web("sound", uiLoc),
        options = BANDS,
        selected = band,
        optionLabel = { b ->
            when (b) {
                UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE -> GameplayLocalization.web("phoneCall", uiLoc)
                UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK -> GameplayLocalization.app("audible", uiLoc)
                UltrasonicAcousticModem.AcousticBand.NEAR_ULTRASONIC -> GameplayLocalization.web("nearSilent", uiLoc)
            }
        },
        onSelect = onPick
    )
}

/** "Play by sound" for a turn code: the same bursts the Android app sends and listens for. */
@Composable
fun SoundSend(code: String) {
    val uiLoc = LocalAppLocale.current.code
    if (!audioOutAvailable()) return
    val bytes = remember(code) {
        MessageTurnCodec.extractCode(code)?.let { runCatching { MessageTurnCodec.encodeCompressedBytes(MessageTurnCodec.decode(it)) }.getOrNull() }
    } ?: return
    var open by remember { mutableStateOf(false) }
    var band by remember { mutableStateOf(UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE) }
    var status by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    if (!open) {
        OutlinedButton(onClick = { open = true }) { Text(GameplayLocalization.web("sendBySound", uiLoc)) }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(GameplayLocalization.web("holdTheSpeakerNear", uiLoc), style = MaterialTheme.typography.bodySmall)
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
        }) { Text(if (playing) GameplayLocalization.web("playing", uiLoc) else GameplayLocalization.web("playTurn", uiLoc)) }
        status?.let { Text(GameplayLocalization.status(it, uiLoc), style = MaterialTheme.typography.bodySmall) }
    }
}

/** Listens for a turn sent by sound and hands back its turn code. */
@Composable
fun SoundListen(onTurnCode: (String) -> Unit) {
    val uiLoc = LocalAppLocale.current.code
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
                if (attempt == mine) onTurnCode(MessageTurnCodec.codeOf(packet.payload))
            }, onError = {
                listening = false
                status = "The microphone isn't available: $it"
            })
        }) { Text(if (listening) GameplayLocalization.web("stopListening", uiLoc) else GameplayLocalization.web("listenForATurn", uiLoc)) }
        status?.let { Text(GameplayLocalization.status(it, uiLoc), style = MaterialTheme.typography.bodySmall) }
    }
}
