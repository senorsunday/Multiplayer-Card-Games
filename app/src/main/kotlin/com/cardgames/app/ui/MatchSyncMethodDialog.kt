package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.AppScreen
import com.cardgames.app.AppUiState
import com.cardgames.app.AppViewModel
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.network.UsbDirectTransport
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.JoinInviteCodec
import com.cardgames.core.model.PlayMode
import kotlinx.coroutines.launch

/**
 * Mid-match dialog allowing players to switch turn-sync mechanisms live without losing cards,
 * scores, chips, or deal state:
 * - Live connections: Direct USB Cable, Home Wi-Fi (LAN), Nearby Offline, Local Wi-Fi Browser Host,
 *   and Internet P2P Room Code.
 * - Turn-by-turn transfers: SMS/MMS/RCS/Messenger, Ultrasonic/Phone-Call Audio Modem, QR Code, NFC Tap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchSyncMethodDialog(
    uiState: AppUiState,
    viewModel: AppViewModel,
    onOpenWebHostDialog: () -> Unit,
    onOpenSmsSend: () -> Unit,
    onOpenSmsImport: () -> Unit,
    onOpenNfc: () -> Unit,
    onOpenUltrasonicTurn: () -> Unit,
    onOpenQrTurnSend: () -> Unit,
    onOpenQrTurnScan: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val permissionGate = rememberRuntimePermissionGate()
    val nearbyAvailable = uiState.nearbyAvailable
    val loc = uiState.effectiveLocale.code
    var usbHostIp by remember { mutableStateOf(uiState.usbDirectIp.ifBlank { UsbDirectTransport.detectUsbInterfaceIp() ?: "127.0.0.1" }) }
    var lanHostInput by remember { mutableStateOf(uiState.activeLanHostDisplay) }
    var roomCodeInput by remember { mutableStateOf("") }
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    var joinErrorMessage by remember { mutableStateOf<String?>(null) }
    // A LAN or USB join in progress: the mode changes only when the handshake completes.
    var connectingTo by remember { mutableStateOf<PlayMode?>(null) }
    // A room-code join in progress: the form stays open (code kept) until that room is joined.
    var connectingRoomCode by remember { mutableStateOf<String?>(null) }
    // The join attempt in progress: only its own result ends the wait, not a mode already active.
    var connectingAttempt by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connectingAttempt, uiState.joinOutcome) {
        val attempt = connectingAttempt ?: return@LaunchedEffect
        val outcome = uiState.joinOutcome?.takeIf { it.attempt == attempt } ?: return@LaunchedEffect
        val roomCode = connectingRoomCode
        connectingTo = null
        connectingRoomCode = null
        connectingAttempt = null
        // A host or another join took over: nothing to report for this one.
        if (outcome.cancelled) return@LaunchedEffect
        val err = outcome.error
        if (err != null) joinErrorMessage = err else if (roomCode != null) onDismiss()
    }
    // Host buttons: the ViewModel commits the mode once the host is ready, even if this dialog has closed.
    fun hostReady(mode: PlayMode): () -> Unit = viewModel.syncModeCommitterFor(mode)
    val hostFailed: (String) -> Unit = { err -> scope.launch { joinErrorMessage = err } }
    fun latestConnectError(fallback: String): String {
        val st = viewModel.uiState.value
        return st.roomState.lastError?.takeIf { it.isNotBlank() }
            ?: st.pendingInviteNotice?.takeIf { it.isNotBlank() }
            ?: fallback
    }
    var showHandoffQr by remember { mutableStateOf(false) }
    var showScanHandoffQr by remember { mutableStateOf(false) }

    val activeTable = uiState.screen as? AppScreen.ActiveTable
    val currentMode = uiState.activeSyncMode ?: activeTable?.controller?.playMode ?: PlayMode.WEBRTC_P2P
    val currentModeLabel = GameplayLocalization.playModeLabel(currentMode.name, loc, currentMode.name)

    if (showHandoffQr) {
        val handoffPayload = remember(uiState.tableTick, uiState.roomState, uiState.webHostUrl, uiState.activeLanHostDisplay, uiState.usbDirectIp) {
            JoinInviteCodec.buildDeepLink(viewModel.buildJoinInviteCode())
        }
        QrCodeDisplayDialog(
            title = "Handoff Invite QR",
            subtitle = "Have your opponent scan this QR to jump straight onto the new sync channel.",
            payload = handoffPayload,
            onScanAnother = {
                showHandoffQr = false
                showScanHandoffQr = true
            },
            onDismiss = { showHandoffQr = false }
        )
    }

    if (showScanHandoffQr) {
        QrScannerDialog(
            title = "Scan Handoff / Turn QR",
            subtitle = "Point camera at opponent's QR code to switch channels or import their turn.",
            localeTag = loc,
            onCodeScanned = { code ->
                showScanHandoffQr = false
                // A join invite may need transport permissions (e.g. Nearby) before it can be applied;
                // turn imports need none.
                val decodedInvite = JoinInviteCodec.extractCode(code)?.let { token ->
                    runCatching { JoinInviteCodec.decode(token) }.getOrNull()
                }
                val perms = decodedInvite?.let { AppPermissions.requiredPermissionsForJoinInvite(it, nearbyAvailable = nearbyAvailable) }.orEmpty()
                permissionGate.runWithPermissions(
                    permissions = perms,
                    onDenied = { missing ->
                        permissionMessage = "${AppPermissions.describeMissingPermissions(missing)} permission is required to join this invite."
                    },
                    onGranted = {
                        permissionMessage = null
                        // Say why a scanned code was refused (e.g. a turn already applied); Scan QR stays open for a retry.
                        joinErrorMessage = when (val result = viewModel.importRawPayload(code)) {
                            is AppViewModel.RawImportResult.Imported -> null
                            is AppViewModel.RawImportResult.Rejected -> result.reason
                            AppViewModel.RawImportResult.Unrecognized -> "That QR code isn't a turn code or invite for this table."
                        }
                    }
                )
            },
            onDismiss = { showScanHandoffQr = false }
        )
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text("Sync & Join Methods", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Active sync: $currentModeLabel",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                connectingTo?.let { mode ->
                    Text(
                        "Connecting (${mode.name.replace('_', ' ').lowercase()})… Active sync changes when the other device answers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                                (permissionMessage ?: joinErrorMessage)?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                val hostTargets = remember(uiState.roomState, uiState.tableTick) { viewModel.hostTransferTargets() }
                HostTransferMenu(hostTargets, loc, sendsTable = true) { peerId ->
                    onDismiss()
                    viewModel.transferHost(peerId)
                }

                // Quick Handoff QR row
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showHandoffQr = true },
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                    ) {
                        Icon(AppIcons.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Show Handoff QR")
                    }
                    OutlinedButton(
                        onClick = { showScanHandoffQr = true },
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                    ) {
                        Text("Scan QR")
                    }
                    OutlinedButton(
                        onClick = {
                            // The link can carry the PIN-bearing Browser Host URL: copy it as sensitive.
                            copySensitiveText(context, "Table Join Link", viewModel.buildJoinInviteDeepLink()) { text ->
                                clipboard.setText(AnnotatedString(text))
                            }
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy Link")
                    }
                }

                Text(
                    text = "Live Connections (Instant Sync)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                // 1. Direct USB Cable
                SyncOptionCard(title = "Direct USB Cable") {
                    FilledTonalButton(
                        onClick = {
                            joinErrorMessage = null
                            permissionMessage = null
                            // Show USB as the active sync only once its transport is attached.
                            if (viewModel.startUsbDirectHost()) {
                                viewModel.switchActiveMatchSyncMode(PlayMode.USB_DIRECT_P2P, context)
                            } else {
                                joinErrorMessage = viewModel.uiState.value.usbDirectStatus.ifBlank { "Unable to start USB Direct host" }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                    ) { Text("Host over USB") }
                    if (uiState.usbDirectStatus.isNotBlank()) {
                        Text(uiState.usbDirectStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = usbHostIp,
                            onValueChange = {
                                usbHostIp = it.trim()
                                joinErrorMessage = null
                                permissionMessage = null
                            },
                            label = { Text("Host USB IP") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                joinErrorMessage = null
                                permissionMessage = null
                                viewModel.prepareLiveSyncSwitch()
                                viewModel.clearConnectionError()
                                if (viewModel.joinUsbDirectHost(usbHostIp)) {
                                    // The join's handshake sets Active sync; until then show progress.
                                    connectingTo = PlayMode.USB_DIRECT_P2P
                                    connectingAttempt = viewModel.latestJoinAttempt()
                                } else {
                                    joinErrorMessage = latestConnectError("Unable to connect over USB to $usbHostIp")
                                }
                            },
                            enabled = usbHostIp.isNotBlank()
                        ) { Text("Connect") }
                    }
                }

                // 2. Same Wi-Fi (LAN)
                SyncOptionCard(title = "Same Wi-Fi (LAN)") {
                    FilledTonalButton(
                        onClick = {
                            permissionGate.runWithPermissions(
                                permissions = AppPermissions.wifiDiscoveryPermissionsForSdk(),
                                onDenied = { missing ->
                                    permissionMessage = "${AppPermissions.describeMissingPermissions(missing)} permission is required to host on local Wi-Fi."
                                },
                                onGranted = {
                                    permissionMessage = null
                                    joinErrorMessage = null
                                    if (!viewModel.startLanDirectHost(onReady = hostReady(PlayMode.LAN_TCP_P2P), onFailed = hostFailed)) {
                                        joinErrorMessage = latestConnectError("Unable to host on local Wi-Fi")
                                    }
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                    ) { Text("Host on Local Wi-Fi") }
                    if (uiState.activeLanHostDisplay.isNotBlank()) {
                        Text(
                            "LAN Host: ${uiState.activeLanHostDisplay}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = lanHostInput,
                            onValueChange = {
                                lanHostInput = it.trim()
                                joinErrorMessage = null
                                permissionMessage = null
                            },
                            label = { Text("IP:Port") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val parts = lanHostInput.split(":")
                                val ip = parts.getOrNull(0).orEmpty()
                                val port = parts.getOrNull(1)?.toIntOrNull() ?: 0
                                joinErrorMessage = null
                                permissionMessage = null
                                if (ip.isBlank() || port <= 0) {
                                    joinErrorMessage = "Enter the host as IP:port, for example 192.168.1.20:47321"
                                } else {
                                    viewModel.prepareLiveSyncSwitch()
                                    viewModel.clearConnectionError()
                                    if (viewModel.joinLanDirectHost(ip, port)) {
                                        connectingTo = PlayMode.LAN_TCP_P2P
                                        connectingAttempt = viewModel.latestJoinAttempt()
                                    } else {
                                        joinErrorMessage = latestConnectError("Unable to connect to $lanHostInput")
                                    }
                                }
                            },
                            enabled = lanHostInput.contains(":")
                        ) { Text("Join") }
                    }
                }

                // 3. Local Wi-Fi Browser Host
                SyncOptionCard(title = "Local Wi-Fi Browser Host (Zero Install)") {
                    if (uiState.webHostRunning && uiState.webHostUrl.isNotBlank()) {
                        Text(
                            text = "Running at ${uiState.webHostUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                permissionGate.runWithPermissions(
                                    permissions = AppPermissions.notificationPermissionsForSdk(),
                                    allowProceedOnDenial = true,
                                    onGranted = {
                                        permissionMessage = null
                                        viewModel.switchActiveMatchSyncMode(PlayMode.LOCAL_WEB_HOST, context)
                                        onOpenWebHostDialog()
                                    }
                                )
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(if (uiState.webHostRunning) "Show URL & QR" else "Start Web Host") }
                        if (uiState.webHostRunning) {
                            OutlinedButton(onClick = { viewModel.stopLocalWebHost(context) }) { Text("Stop") }
                        }
                    }
                }

                // 4. Nearby Offline & Internet Room Code
                SyncOptionCard(title = if (nearbyAvailable) "Nearby Offline & Internet P2P" else "Internet P2P") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (nearbyAvailable) {
                            FilledTonalButton(
                                onClick = {
                                    val ctrl = activeTable?.controller
                                    if (ctrl != null) {
                                        permissionGate.runWithPermissions(
                                            permissions = AppPermissions.nearbyPermissionsForSdk(),
                                            onDenied = { missing ->
                                                permissionMessage = "${AppPermissions.describeMissingPermissions(missing)} permission is required for Nearby Offline."
                                            },
                                            onGranted = {
                                                permissionMessage = null
                                                joinErrorMessage = null
                                                viewModel.prepareLiveSyncSwitch()
                                                if (!viewModel.hostP2pRoom(
                                                        ctrl.preset, ctrl.ruleset, PlayMode.NEARBY_P2P, ctrl.seats.size,
                                                        onReady = hostReady(PlayMode.NEARBY_P2P), onFailed = hostFailed
                                                    )
                                                ) {
                                                    joinErrorMessage = latestConnectError("Unable to host Nearby Offline")
                                                }
                                            }
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                            ) { Text("Host Nearby") }
                        }
                        FilledTonalButton(
                            onClick = {
                                val ctrl = activeTable?.controller
                                if (ctrl != null) {
                                    joinErrorMessage = null
                                    permissionMessage = null
                                    viewModel.prepareLiveSyncSwitch()
                                    if (!viewModel.hostP2pRoom(
                                            ctrl.preset, ctrl.ruleset, PlayMode.WEBRTC_P2P, ctrl.seats.size,
                                            onReady = hostReady(PlayMode.WEBRTC_P2P), onFailed = hostFailed
                                        )
                                    ) {
                                        joinErrorMessage = latestConnectError("Unable to host an Internet room")
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text("Host Internet") }
                    }
                    if (uiState.roomState.isActive && uiState.roomState.roomCode.isNotBlank()) {
                        Text(
                            text = "Active Room Code: ${uiState.roomState.roomCode}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = roomCodeInput,
                            onValueChange = {
                                roomCodeInput = it.uppercase().take(6)
                                joinErrorMessage = null
                                permissionMessage = null
                            },
                            label = { Text("6-char Room Code") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                joinErrorMessage = null
                                permissionMessage = null
                                viewModel.selectJoinTransport(TransportChannelKind.INTERNET_WEBRTC)
                                // This button joins as a player; a spectator choice left over from the Join dialog must not apply.
                                viewModel.setJoinAsSpectator(false)
                                viewModel.updateJoinInput(roomCodeInput)
                                viewModel.clearConnectionError()
                                if (viewModel.submitJoinDialog()) {
                                    connectingRoomCode = roomCodeInput
                                    connectingTo = PlayMode.WEBRTC_P2P
                                    connectingAttempt = viewModel.latestJoinAttempt()
                                } else {
                                    joinErrorMessage = viewModel.uiState.value.joinError ?: "Unable to join room $roomCodeInput"
                                }
                            },
                            enabled = roomCodeInput.length == 6
                        ) { Text("Join") }
                    }
                    if (nearbyAvailable) {
                        OutlinedButton(
                            onClick = {
                                joinErrorMessage = null
                                permissionMessage = null
                                val code = roomCodeInput
                                permissionGate.runWithPermissions(
                                    permissions = AppPermissions.nearbyPermissionsForSdk(),
                                    onDenied = { missing ->
                                        permissionMessage = "${AppPermissions.describeMissingPermissions(missing)} permission is required for Nearby Offline."
                                    },
                                    onGranted = {
                                        permissionMessage = null
                                        viewModel.selectJoinTransport(TransportChannelKind.OFFLINE_NEARBY)
                                        viewModel.setJoinAsSpectator(false)
                                        viewModel.updateJoinInput(code)
                                        viewModel.clearConnectionError()
                                        if (viewModel.submitJoinDialog()) {
                                            connectingRoomCode = code
                                            connectingTo = PlayMode.NEARBY_P2P
                                            connectingAttempt = viewModel.latestJoinAttempt()
                                        } else {
                                            joinErrorMessage = viewModel.uiState.value.joinError ?: "Unable to join Nearby room $code"
                                        }
                                    }
                                )
                            },
                            enabled = roomCodeInput.length == 6,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Join Nearby Room") }
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Turn-by-Turn Sync (Offline / Async)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                // 5. SMS / MMS / RCS / Messenger
                SyncOptionCard(title = "SMS / MMS / RCS / Messenger") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                // Live tables keep their live sync; only offline tables switch to turn exchange.
                                viewModel.prepareTurnTransfer(PlayMode.SMS_MMS_RCS, context)
                                onOpenSmsSend()
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text("Send Turn") }
                        OutlinedButton(
                            onClick = onOpenSmsImport,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text("Import Turn") }
                    }
                }

                // 6. QR Turn Transfer
                SyncOptionCard(title = "QR Code Turn Transfer") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.prepareTurnTransfer(PlayMode.SMS_MMS_RCS, context)
                                onOpenQrTurnSend()
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text("Show Turn QR") }
                        OutlinedButton(
                            onClick = onOpenQrTurnScan,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text("Scan Turn QR") }
                    }
                }

                // 7. NFC & Audio/Phone-Call Modem
                SyncOptionCard(title = "NFC Tap & Audio / Phone-Call Modem") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenNfc,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text("NFC Tap") }
                        FilledTonalButton(
                            onClick = {
                                viewModel.prepareTurnTransfer(PlayMode.ULTRASONIC_AUDIO, context)
                                onOpenUltrasonicTurn()
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text("Ultrasonic") }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun LocalWebHostDialog(
    uiState: AppUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
    onSetKeepOfflineWebBuild: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text("Local Wi-Fi Browser Host", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Nearby Android, iOS, or laptop players on the same Wi-Fi can scan this QR code or open the URL in any browser — no app install required!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (uiState.webHostRunning && uiState.webHostUrl.isNotBlank()) {
                    QrCodeView(
                        payload = uiState.webHostUrl,
                        caption = uiState.webHostUrl.substringBefore("?"),
                        sizeDp = 210.dp
                    )
                    if (uiState.webHostPin.isNotBlank()) {
                        Text(
                            text = "Table PIN: ${uiState.webHostPin} (auto-filled when scanning QR)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            copySensitiveText(context, "Web Table Join URL", uiState.webHostUrl) { text ->
                                clipboard.setText(AnnotatedString(text))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Copy Join URL (with PIN)") }
                    if (uiState.webHostPlayers.isNotEmpty()) {
                        Text(
                            text = "Connected browser players: " + uiState.webHostPlayers.entries.joinToString(", ") { "S${it.key + 1} ${it.value}" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OfflineWebBuildToggle(
                        status = uiState.offlineWebBuild,
                        webHostUrl = uiState.webHostUrl,
                        onSetKeep = onSetKeepOfflineWebBuild
                    )
                    OutlinedButton(
                        onClick = onStop,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Stop Web Host") }
                } else {
                    OfflineWebBuildToggle(
                        status = uiState.offlineWebBuild,
                        webHostUrl = "",
                        onSetKeep = onSetKeepOfflineWebBuild
                    )
                    Button(
                        onClick = onStart,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) { Text("Start Local Wi-Fi Browser Host") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

/**
 * Copies [text] marked as sensitive (Android 13+ hides it from clipboard previews), falling back to
 * [fallbackCopy] when the system clipboard service is unavailable.
 */
private fun copySensitiveText(
    context: android.content.Context,
    label: String,
    text: String,
    fallbackCopy: (String) -> Unit
) {
    val sysClipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
    if (sysClipboard == null) {
        fallbackCopy(text)
        return
    }
    val clip = android.content.ClipData.newPlainText(label, text)
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    sysClipboard.setPrimaryClip(clip)
}

@Composable
private fun SyncOptionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
