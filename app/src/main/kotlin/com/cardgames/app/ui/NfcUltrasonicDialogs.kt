package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.network.NfcHcePayloadStore
import com.cardgames.app.network.NfcJoinManager
import com.cardgames.app.network.UltrasonicTransceiver
import com.cardgames.core.model.JoinInviteCodec
import com.cardgames.core.protocol.UltrasonicAcousticModem
import kotlinx.coroutines.launch

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

/**
 * Interactive NFC dialog for BOTH Join Invites (`mcg://join?data=MCGJ2:...`) and
 * Turn Transfers (`mcg://turn?data=MCGT2:...`), supporting:
 * - Tab 0: Send via phone-to-phone HCE tap
 * - Tab 1: Receive via phone-to-phone HCE tap OR NDEF NFC tag
 * - Tab 2: Write payload to a physical NFC sticker/tag
 */
@Composable
fun NfcJoinDialog(
    title: String = "NFC Tap-to-Join / Transfer",
    outboundPayloadUri: String,
    initialTab: Int = 0,
    onPayloadReceived: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivityOrNull() }
    val nfcSupported = remember(context) { NfcJoinManager.isNfcSupported(context) }
    val nfcEnabled = remember(context) { NfcJoinManager.isNfcEnabled(context) }
    // Send Tap serves the payload by host card emulation, which some NFC phones lack.
    val hceSupported = remember(context) {
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
    }
    // True only while a Send Tap payload is actually being served.
    var sendArmed by remember { mutableStateOf(false) }

    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    // Bumped by "Send Again" to re-arm the HCE payload after it expires.
    var sendArmGeneration by remember { mutableIntStateOf(0) }
    var sendExpired by remember { mutableStateOf(false) }
    var sendServed by remember { mutableStateOf(false) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isForeground by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    isForeground = false
                    NfcHcePayloadStore.clear()
                    activity?.let { NfcJoinManager.stopReaderMode(it) }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    isForeground = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(selectedTab, outboundPayloadUri, activity, nfcSupported, nfcEnabled, isForeground, sendArmGeneration) {
        // Results posted by NFC after this session ends (tab change, pause, close) must be ignored.
        var sessionActive = true
        if (isForeground && nfcSupported && nfcEnabled) {
            when (selectedTab) {
                0 -> {
                    activity?.let { NfcJoinManager.stopReaderMode(it) }
                    sendExpired = false
                    sendServed = false
                    sendArmed = false
                    val published = hceSupported && NfcHcePayloadStore.setPayloadText(outboundPayloadUri) {
                        if (sessionActive) {
                            sendServed = true
                            statusText = "Sent via NFC tap! ✓"
                            isError = false
                        }
                    }
                    if (!hceSupported) {
                        statusText = "This phone can't send by tap. Use Write Tag, a QR code, sound, or another connection method instead."
                        isError = true
                    } else if (published) {
                        sendArmed = true
                        statusText = "Hold the back of your phone against your opponent's phone (with Receive open)."
                        isError = false
                    } else {
                        statusText = "This payload is too large for an NFC tap. Use a QR code, sound, or another connection method instead."
                        isError = true
                    }
                }
                1 -> {
                    NfcHcePayloadStore.clear()
                    if (activity != null) {
                        val started = NfcJoinManager.startReaderMode(
                            activity = activity,
                            writeUriPayload = null,
                            onPayloadRead = { raw ->
                                if (sessionActive) {
                                    statusText = "Received via NFC! ✓"
                                    isError = false
                                    onPayloadReceived(raw)
                                }
                            },
                            onError = { err ->
                                if (sessionActive) {
                                    statusText = err
                                    isError = true
                                }
                            }
                        )
                        statusText = if (started) "Ready — tap an NFC tag or another phone's back." else "Could not enable NFC reader mode."
                        isError = !started
                    }
                }
                2 -> {
                    NfcHcePayloadStore.clear()
                    if (activity != null) {
                        val started = NfcJoinManager.startReaderMode(
                            activity = activity,
                            writeUriPayload = outboundPayloadUri,
                            onPayloadRead = {},
                            onTagWritten = {
                                if (sessionActive) {
                                    statusText = "NFC tag written successfully! ✓"
                                    isError = false
                                }
                            },
                            onError = { err ->
                                if (sessionActive) {
                                    statusText = err
                                    isError = true
                                }
                            }
                        )
                        statusText = if (started) "Tap a writable NFC sticker/tag to program it." else "Could not enable NFC writer mode."
                        isError = !started
                    }
                }
            }
        }
        onDispose {
            sessionActive = false
            NfcHcePayloadStore.clear()
            activity?.let { NfcJoinManager.stopReaderMode(it) }
        }
    }

    // The HCE store stops serving the payload after its TTL; say so and offer to re-arm it.
    LaunchedEffect(selectedTab, outboundPayloadUri, isForeground, sendArmGeneration, sendArmed) {
        if (selectedTab != 0 || !isForeground || !nfcSupported || !nfcEnabled || !sendArmed) return@LaunchedEffect
        kotlinx.coroutines.delay(NfcHcePayloadStore.DEFAULT_TTL_MS)
        if (!sendServed) {
            sendExpired = true
            statusText = "This NFC tap expired after ${NfcHcePayloadStore.DEFAULT_TTL_MS / 60_000} minutes. Tap Send Again to re-arm it."
            isError = true
        }
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!nfcSupported) {
                    Text(
                        text = "This device does not have NFC hardware. Use QR Code, LAN, USB, or Audio instead.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (!nfcEnabled) {
                    Text(
                        text = "NFC is turned off. Please enable NFC in Android Settings and reopen this dialog.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("Send Tap", "Receive", "Write Tag").forEachIndexed { idx, label ->
                            SegmentedButton(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3)
                            ) { Text(label, maxLines = 1) }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusText.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    if (selectedTab == 0 && sendExpired) {
                        OutlinedButton(
                            onClick = { sendArmGeneration += 1 },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Send Again") }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * Interactive Ultrasonic / Audible / Phone-Call Acoustic Modem dialog for joining a table via sound.
 */
@Composable
fun UltrasonicJoinDialog(
    outboundInvite: JoinInviteCodec.JoinInvite,
    onInviteReceived: (JoinInviteCodec.JoinInvite) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transceiver = remember(context) { UltrasonicTransceiver(context.applicationContext, scope) }
    val status by transceiver.status.collectAsState()
    var band by remember { mutableStateOf(UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK) }
    var infoMessage by remember { mutableStateOf("Choose an audio band, then Send Invite or Listen.") }
    // Bumped when the app pauses or the dialog closes, so replies finishing later don't deliver.
    var receiveSession by remember { mutableIntStateOf(0) }

    // Reply with the ACK first and hand the invite over only after it has played: handing it over closes
    // this dialog, which would cancel the ACK and leave the sender without a reply.
    val acknowledgeInvite: (UltrasonicAcousticModem.DecodedPacket, JoinInviteCodec.JoinInvite) -> Unit = { packet, decoded ->
        transceiver.stopListening()
        infoMessage = "Invite received — replying…"
        val session = receiveSession
        transceiver.transmitAck(packet.packetId, band) { played ->
            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                // A pause or close ended this receive; a cancelled reply must not deliver.
                if (session != receiveSession) return@launch
                // The invite arrived either way; without the reply the sender keeps repeating it.
                if (!played) {
                    infoMessage = "Invite received, but the reply couldn't play. Ask them to stop sending."
                    kotlinx.coroutines.delay(2_500L)
                    if (session != receiveSession) return@launch
                }
                onInviteReceived(decoded)
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            transceiver.startListening(band) { packet ->
                if (packet.type == UltrasonicAcousticModem.PacketType.JOIN_INVITE) {
                    val decoded = runCatching { JoinInviteCodec.decodeBytes(packet.payload) }.getOrNull()
                    if (decoded != null) {
                        acknowledgeInvite(packet, decoded)
                    }
                }
            }
        } else {
            infoMessage = "Microphone permission is needed to listen for audio invites."
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE ||
                event == androidx.lifecycle.Lifecycle.Event.ON_STOP
            ) {
                receiveSession++
                transceiver.stopAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            receiveSession++
            transceiver.stopAll()
        }
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text("Audio / Ultrasonic Join", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AcousticBandSelector(selected = band, onSelect = {
                    band = it
                    if (status.isListening) {
                        transceiver.stopListening()
                    }
                })
                Text(infoMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AcousticSignalPanel(status = status)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val bytes = JoinInviteCodec.encodeBytes(outboundInvite)
                            infoMessage = "Transmitting join invite (${bytes.size} bytes)…"
                            transceiver.transmitPacket(UltrasonicAcousticModem.PacketType.JOIN_INVITE, bytes, band) { ok ->
                                infoMessage = if (ok) "Join invite sent!" else "Transmit failed"
                            }
                        },
                        enabled = !status.isTransmitting,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                    ) { Text("Send Invite") }
                    FilledTonalButton(
                        onClick = {
                            if (status.isListening) {
                                transceiver.stopListening()
                                infoMessage = "Stopped listening."
                            } else if (transceiver.hasRecordAudioPermission()) {
                                infoMessage = "Listening for audio invite…"
                                transceiver.startListening(band) { packet ->
                                    if (packet.type == UltrasonicAcousticModem.PacketType.JOIN_INVITE) {
                                        val decoded = runCatching { JoinInviteCodec.decodeBytes(packet.payload) }.getOrNull()
                                        if (decoded != null) {
                                            acknowledgeInvite(packet, decoded)
                                        }
                                    }
                                }
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                    ) { Text(if (status.isListening) "Stop" else "Listen") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/**
 * Interactive Ultrasonic / Audible / Narrowband Phone-Call Acoustic Modem dialog for sending & receiving turns.
 */
@Composable
fun UltrasonicTurnDialog(
    outboundTurnBytes: ByteArray?,
    onTurnBytesReceived: (ByteArray) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transceiver = remember(context) { UltrasonicTransceiver(context.applicationContext, scope) }
    val status by transceiver.status.collectAsState()
    var band by remember { mutableStateOf(UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE) }
    var infoMessage by remember { mutableStateOf("Send or listen for compressed turn bursts (even over a phone call!).") }
    // Bumped when the app pauses or the dialog closes, so replies finishing later don't deliver.
    var receiveSession by remember { mutableIntStateOf(0) }

    // Hand the turn over only after its ACK has played (handing it over closes this dialog).
    val acknowledgeTurn: (UltrasonicAcousticModem.DecodedPacket) -> Unit = { packet ->
        transceiver.stopListening()
        infoMessage = "Turn received — replying…"
        val session = receiveSession
        transceiver.transmitAck(packet.packetId, band) { played ->
            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                // A pause or close ended this receive; a cancelled reply must not deliver.
                if (session != receiveSession) return@launch
                // The turn arrived either way; without the reply the sender keeps repeating it.
                if (!played) {
                    infoMessage = "Turn received, but the reply couldn't play. Ask them to stop sending."
                    kotlinx.coroutines.delay(2_500L)
                    if (session != receiveSession) return@launch
                }
                onTurnBytesReceived(packet.payload)
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            transceiver.startListening(band) { packet ->
                if (packet.type == UltrasonicAcousticModem.PacketType.TURN_STATE) {
                    val validTurn = runCatching {
                        com.cardgames.core.protocol.MessageTurnCodec.decodeCompressedBytes(packet.payload)
                    }.getOrNull() != null
                    if (validTurn) {
                        acknowledgeTurn(packet)
                    } else {
                        infoMessage = "Ignored corrupted turn audio burst — ask opponent to resend."
                    }
                }
            }
        } else {
            infoMessage = "Microphone permission is required to receive turns via audio."
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE ||
                event == androidx.lifecycle.Lifecycle.Event.ON_STOP
            ) {
                receiveSession++
                transceiver.stopAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            receiveSession++
            transceiver.stopAll()
        }
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text("Audio / Phone-Call Turn Sync", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AcousticBandSelector(selected = band, onSelect = {
                    band = it
                    if (status.isListening) transceiver.stopListening()
                })
                Text(infoMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AcousticSignalPanel(status = status)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val bytes = outboundTurnBytes ?: return@Button
                            infoMessage = "Transmitting turn (${bytes.size} bytes)…"
                            transceiver.transmitPacket(UltrasonicAcousticModem.PacketType.TURN_STATE, bytes, band) { ok ->
                                infoMessage = if (ok) "Turn burst transmitted! ✓" else "Transmit failed"
                            }
                        },
                        enabled = outboundTurnBytes != null && !status.isTransmitting,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                    ) { Text("Send Turn") }
                    FilledTonalButton(
                        onClick = {
                            if (status.isListening) {
                                transceiver.stopListening()
                                infoMessage = "Stopped listening."
                            } else if (transceiver.hasRecordAudioPermission()) {
                                infoMessage = "Listening for opponent's turn burst…"
                                transceiver.startListening(band) { packet ->
                                    if (packet.type == UltrasonicAcousticModem.PacketType.TURN_STATE) {
                                        val validTurn = runCatching {
                                            com.cardgames.core.protocol.MessageTurnCodec.decodeCompressedBytes(packet.payload)
                                        }.getOrNull() != null
                                        if (validTurn) {
                                            acknowledgeTurn(packet)
                                        } else {
                                            infoMessage = "Ignored corrupted turn audio burst — ask opponent to resend."
                                        }
                                    }
                                }
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                    ) { Text(if (status.isListening) "Stop" else "Listen") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun AcousticBandSelector(
    selected: UltrasonicAcousticModem.AcousticBand,
    onSelect: (UltrasonicAcousticModem.AcousticBand) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Audio Band", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val items = listOf(
                UltrasonicAcousticModem.AcousticBand.NEAR_ULTRASONIC to "Ultrasonic",
                UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK to "Audible",
                UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE to "Phone Call"
            )
            items.forEachIndexed { idx, (b, label) ->
                SegmentedButton(
                    selected = selected == b,
                    onClick = { onSelect(b) },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = items.size)
                ) { Text(label, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun AcousticSignalPanel(status: com.cardgames.app.network.UltrasonicTransceiverStatus) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = when {
                        status.isTransmitting -> "Transmitting chunk ${status.transmitChunkIndex}/${status.transmitChunkTotal}"
                        status.isListening -> "Listening… (${status.chunksReceived}/${status.chunksExpected} chunks)"
                        else -> "Idle"
                    },
                    style = MaterialTheme.typography.labelMedium
                )
                if (status.crcErrors > 0) {
                    Text("CRC retries: ${status.crcErrors}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            LinearProgressIndicator(
                progress = {
                    when {
                        status.isTransmitting && status.transmitChunkTotal > 0 ->
                            status.transmitChunkIndex.toFloat() / status.transmitChunkTotal.toFloat()
                        status.isListening -> status.signalLevel.coerceIn(0f, 1f)
                        else -> 0f
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            status.lastError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
