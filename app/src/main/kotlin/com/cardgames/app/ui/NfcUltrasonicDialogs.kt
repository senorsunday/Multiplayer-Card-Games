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
import com.cardgames.core.catalog.GameplayLocalization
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
 * Turn Transfers (`mcg://turn?data=MCGT3:...`), supporting:
 * - Tab 0: Send via phone-to-phone HCE tap
 * - Tab 1: Receive via phone-to-phone HCE tap OR NDEF NFC tag
 * - Tab 2: Write payload to a physical NFC sticker/tag
 */
@Composable
fun NfcJoinDialog(
    title: String = GameplayLocalization.app("nfcTapToJoinTransfer", LocalAppLocale.current.code),
    outboundPayloadUri: String,
    initialTab: Int = 0,
    onPayloadReceived: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    val activity = remember(context) { context.findActivityOrNull() }
    val nfcSupported = remember(context) { NfcJoinManager.isNfcSupported(context) }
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
    // Counts returns. Leaving and coming back can both happen before the screen is drawn again, and then
    // isForeground alone looks as if nothing happened, though NFC was stopped on the way out.
    var resumes by remember { mutableIntStateOf(0) }
    // Read again on return: the Player may have been to the settings to turn NFC on.
    val nfcEnabled = remember(context, resumes) { NfcJoinManager.isNfcEnabled(context) }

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
                    resumes++
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(selectedTab, outboundPayloadUri, activity, nfcSupported, nfcEnabled, isForeground, resumes, sendArmGeneration) {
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
                            statusText = GameplayLocalization.app("sentViaNfcTap", uiLoc)
                            isError = false
                        }
                    }
                    if (!hceSupported) {
                        statusText = GameplayLocalization.app("thisPhoneCantSendBy", uiLoc)
                        isError = true
                    } else if (published) {
                        sendArmed = true
                        statusText = GameplayLocalization.app("holdTheBackOfYour", uiLoc)
                        isError = false
                    } else {
                        statusText = GameplayLocalization.app("thisPayloadIsTooLarge", uiLoc)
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
                                    statusText = GameplayLocalization.app("receivedViaNfc", uiLoc)
                                    isError = false
                                    onPayloadReceived(raw)
                                }
                            },
                            onError = { err ->
                                if (sessionActive) {
                                    statusText = GameplayLocalization.status(err, uiLoc)
                                    isError = true
                                }
                            }
                        )
                        statusText = if (started) GameplayLocalization.app("readyTapAnNfcTag", uiLoc) else GameplayLocalization.app("couldNotEnableNfcReader", uiLoc)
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
                                    statusText = GameplayLocalization.app("nfcTagWrittenSuccessfully", uiLoc)
                                    isError = false
                                }
                            },
                            onError = { err ->
                                if (sessionActive) {
                                    statusText = GameplayLocalization.status(err, uiLoc)
                                    isError = true
                                }
                            }
                        )
                        statusText = if (started) GameplayLocalization.app("tapAWritableNfcSticker", uiLoc) else GameplayLocalization.app("couldNotEnableNfcWriter", uiLoc)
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
    LaunchedEffect(selectedTab, outboundPayloadUri, isForeground, resumes, sendArmGeneration, sendArmed) {
        if (selectedTab != 0 || !isForeground || !nfcSupported || !nfcEnabled || !sendArmed) return@LaunchedEffect
        kotlinx.coroutines.delay(NfcHcePayloadStore.DEFAULT_TTL_MS)
        if (!sendServed) {
            sendExpired = true
            statusText = GameplayLocalization.app("thisNfcTapExpiredAfterFormat", uiLoc, NfcHcePayloadStore.DEFAULT_TTL_MS / 60_000)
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
                        text = GameplayLocalization.app("thisDeviceDoesNotHave", uiLoc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (!nfcEnabled) {
                    Text(
                        text = GameplayLocalization.app("nfcIsTurnedOffPlease", uiLoc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf(GameplayLocalization.app("sendTap", uiLoc), GameplayLocalization.app("receive", uiLoc), GameplayLocalization.app("writeTag", uiLoc)).forEachIndexed { idx, label ->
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
                        ) { Text(GameplayLocalization.app("sendAgain", uiLoc)) }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(GameplayLocalization.ui("close", uiLoc)) }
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
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transceiver = remember(context) { UltrasonicTransceiver(context.applicationContext, scope) }
    val status by transceiver.status.collectAsState()
    var band by remember { mutableStateOf(UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK) }
    var infoMessage by remember { mutableStateOf(GameplayLocalization.app("chooseAnAudioBandThen", uiLoc)) }
    // Bumped when the app pauses or the dialog closes, so replies finishing later don't deliver.
    var receiveSession by remember { mutableIntStateOf(0) }

    // Reply with the ACK first and hand the invite over only after it has played: handing it over closes
    // this dialog, which would cancel the ACK and leave the sender without a reply.
    val acknowledgeInvite: (UltrasonicAcousticModem.DecodedPacket, JoinInviteCodec.JoinInvite) -> Unit = { packet, decoded ->
        transceiver.stopListening()
        infoMessage = GameplayLocalization.app("inviteReceivedReplying", uiLoc)
        val session = receiveSession
        transceiver.transmitAck(packet.packetId, band) { played ->
            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                // A pause or close ended this receive; a cancelled reply must not deliver.
                if (session != receiveSession) return@launch
                // The invite arrived either way; without the reply the sender keeps repeating it.
                if (!played) {
                    infoMessage = GameplayLocalization.app("inviteReceivedButTheReply", uiLoc)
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
            infoMessage = GameplayLocalization.app("microphonePermissionIsNeededTo", uiLoc)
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
        title = { Text(GameplayLocalization.app("audioUltrasonicJoin", uiLoc), fontWeight = FontWeight.Bold) },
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
                            infoMessage = GameplayLocalization.app("transmittingJoinInviteBytesFormat", uiLoc, bytes.size)
                            transceiver.transmitPacket(UltrasonicAcousticModem.PacketType.JOIN_INVITE, bytes, band) { ok ->
                                infoMessage = if (ok) GameplayLocalization.app("joinInviteSent", uiLoc) else GameplayLocalization.app("transmitFailed", uiLoc)
                            }
                        },
                        enabled = !status.isTransmitting,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                    ) { Text(GameplayLocalization.app("sendInvite", uiLoc)) }
                    FilledTonalButton(
                        onClick = {
                            if (status.isListening) {
                                transceiver.stopListening()
                                infoMessage = GameplayLocalization.app("stoppedListening", uiLoc)
                            } else if (transceiver.hasRecordAudioPermission()) {
                                infoMessage = GameplayLocalization.app("listeningForAudioInvite", uiLoc)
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
                    ) { Text(if (status.isListening) GameplayLocalization.app("stop", uiLoc) else GameplayLocalization.app("listen", uiLoc)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(GameplayLocalization.ui("close", uiLoc)) } }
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
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transceiver = remember(context) { UltrasonicTransceiver(context.applicationContext, scope) }
    val status by transceiver.status.collectAsState()
    var band by remember { mutableStateOf(UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE) }
    var infoMessage by remember { mutableStateOf(GameplayLocalization.app("sendOrListenForCompressed", uiLoc)) }
    // Bumped when the app pauses or the dialog closes, so replies finishing later don't deliver.
    var receiveSession by remember { mutableIntStateOf(0) }

    // Hand the turn over only after its ACK has played (handing it over closes this dialog).
    val acknowledgeTurn: (UltrasonicAcousticModem.DecodedPacket) -> Unit = { packet ->
        transceiver.stopListening()
        infoMessage = GameplayLocalization.app("turnReceivedReplying", uiLoc)
        val session = receiveSession
        transceiver.transmitAck(packet.packetId, band) { played ->
            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                // A pause or close ended this receive; a cancelled reply must not deliver.
                if (session != receiveSession) return@launch
                // The turn arrived either way; without the reply the sender keeps repeating it.
                if (!played) {
                    infoMessage = GameplayLocalization.app("turnReceivedButTheReply", uiLoc)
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
                        infoMessage = GameplayLocalization.app("ignoredCorruptedTurnAudioBurst", uiLoc)
                    }
                }
            }
        } else {
            infoMessage = GameplayLocalization.app("microphonePermissionIsRequiredTo", uiLoc)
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
        title = { Text(GameplayLocalization.app("audioPhoneCallTurnSync", uiLoc), fontWeight = FontWeight.Bold) },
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
                            infoMessage = GameplayLocalization.app("transmittingTurnBytesFormat", uiLoc, bytes.size)
                            transceiver.transmitPacket(UltrasonicAcousticModem.PacketType.TURN_STATE, bytes, band) { ok ->
                                infoMessage = if (ok) GameplayLocalization.app("turnBurstTransmitted", uiLoc) else GameplayLocalization.app("transmitFailed", uiLoc)
                            }
                        },
                        enabled = outboundTurnBytes != null && !status.isTransmitting,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                    ) { Text(GameplayLocalization.app("sendTurn", uiLoc)) }
                    FilledTonalButton(
                        onClick = {
                            if (status.isListening) {
                                transceiver.stopListening()
                                infoMessage = GameplayLocalization.app("stoppedListening", uiLoc)
                            } else if (transceiver.hasRecordAudioPermission()) {
                                infoMessage = GameplayLocalization.app("listeningForOpponentsTurnBurst", uiLoc)
                                transceiver.startListening(band) { packet ->
                                    if (packet.type == UltrasonicAcousticModem.PacketType.TURN_STATE) {
                                        val validTurn = runCatching {
                                            com.cardgames.core.protocol.MessageTurnCodec.decodeCompressedBytes(packet.payload)
                                        }.getOrNull() != null
                                        if (validTurn) {
                                            acknowledgeTurn(packet)
                                        } else {
                                            infoMessage = GameplayLocalization.app("ignoredCorruptedTurnAudioBurst", uiLoc)
                                        }
                                    }
                                }
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                    ) { Text(if (status.isListening) GameplayLocalization.app("stop", uiLoc) else GameplayLocalization.app("listen", uiLoc)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(GameplayLocalization.ui("close", uiLoc)) } }
    )
}

@Composable
private fun AcousticBandSelector(
    selected: UltrasonicAcousticModem.AcousticBand,
    onSelect: (UltrasonicAcousticModem.AcousticBand) -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(GameplayLocalization.app("audioBand", uiLoc), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val items = listOf(
                UltrasonicAcousticModem.AcousticBand.NEAR_ULTRASONIC to GameplayLocalization.app("ultrasonic", uiLoc),
                UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK to GameplayLocalization.app("audible", uiLoc),
                UltrasonicAcousticModem.AcousticBand.NARROWBAND_VOICE to GameplayLocalization.app("phoneCall", uiLoc)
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
    val uiLoc = LocalAppLocale.current.code
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = when {
                        status.isTransmitting -> GameplayLocalization.app("transmittingChunkFormat", uiLoc, status.transmitChunkIndex, status.transmitChunkTotal)
                        status.isListening -> GameplayLocalization.app("listeningChunksFormat", uiLoc, status.chunksReceived, status.chunksExpected)
                        else -> GameplayLocalization.app("idle", uiLoc)
                    },
                    style = MaterialTheme.typography.labelMedium
                )
                if (status.crcErrors > 0) {
                    Text(GameplayLocalization.app("crcRetriesFormat", uiLoc, status.crcErrors), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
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
                Text(GameplayLocalization.status(err, uiLoc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
