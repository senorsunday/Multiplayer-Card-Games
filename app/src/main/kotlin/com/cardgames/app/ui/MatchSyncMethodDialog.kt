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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.AppScreen
import com.cardgames.app.AppUiState
import com.cardgames.app.AppViewModel
import com.cardgames.app.TableTrouble
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.network.UsbDirectTransport
import com.cardgames.app.network.readHostAndPort
import com.cardgames.app.network.safetyCodesToCompare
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
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val permissionGate = rememberRuntimePermissionGate()
    val radios = uiState.radios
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

    fun hostOverRadio(mode: PlayMode, name: String) {
        val ctrl = activeTable?.controller ?: return
        permissionGate.runWithPermissions(
            permissions = AppPermissions.requiredPermissionsForPlayMode(mode),
            onDenied = { missing ->
                permissionMessage = GameplayLocalization.app("permissionIsRequiredForFormat", uiLoc, AppPermissions.describeMissingPermissions(missing, uiLoc), name)
            },
            onGranted = {
                permissionMessage = null
                joinErrorMessage = null
                viewModel.prepareLiveSyncSwitch()
                if (!viewModel.hostP2pRoom(
                        ctrl.preset, ctrl.ruleset, mode, ctrl.seats.size,
                        onReady = hostReady(mode), onFailed = hostFailed
                    )
                ) {
                    joinErrorMessage = latestConnectError(GameplayLocalization.app("unableToHostOverFormat", uiLoc, name))
                }
            }
        )
    }

    fun joinOverRadio(channel: TransportChannelKind, name: String) {
        joinErrorMessage = null
        permissionMessage = null
        val code = roomCodeInput
        permissionGate.runWithPermissions(
            permissions = AppPermissions.requiredPermissionsForChannel(channel),
            onDenied = { missing ->
                permissionMessage = GameplayLocalization.app("permissionIsRequiredForFormat", uiLoc, AppPermissions.describeMissingPermissions(missing, uiLoc), name)
            },
            onGranted = {
                permissionMessage = null
                viewModel.selectJoinTransport(channel)
                viewModel.setJoinAsSpectator(false)
                viewModel.updateJoinInput(code)
                viewModel.clearConnectionError()
                if (viewModel.submitJoinDialog()) {
                    connectingRoomCode = code
                    connectingTo = viewModel.playModeFor(channel)
                    connectingAttempt = viewModel.latestJoinAttempt()
                } else {
                    joinErrorMessage = viewModel.uiState.value.joinError ?: GameplayLocalization.app("unableToJoinRoomOverFormat", uiLoc, code, name)
                }
            }
        )
    }

    val currentModeLabel = GameplayLocalization.playModeLabel(currentMode.name, loc, currentMode.name)

    if (showHandoffQr) {
        val handoffPayload = remember(uiState.tableTick, uiState.roomState, uiState.webHostUrl, uiState.activeLanHostDisplay, uiState.usbDirectIp) {
            JoinInviteCodec.buildDeepLink(viewModel.buildJoinInviteCode())
        }
        QrCodeDisplayDialog(
            title = GameplayLocalization.app("handoffInviteQr", uiLoc),
            subtitle = GameplayLocalization.app("haveYourOpponentScanThis", uiLoc),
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
            title = GameplayLocalization.app("scanHandoffTurnQr", uiLoc),
            subtitle = GameplayLocalization.app("pointCameraAtOpponentsQr", uiLoc),
            localeTag = loc,
            onCodeScanned = { code ->
                showScanHandoffQr = false
                // A join invite may need transport permissions (e.g. Nearby) before it can be applied;
                // turn imports need none.
                val decodedInvite = JoinInviteCodec.extractCode(code)?.let { token ->
                    runCatching { JoinInviteCodec.decode(token) }.getOrNull()
                }
                val perms = decodedInvite?.let { AppPermissions.requiredPermissionsForJoinInvite(it, radios = radios) }.orEmpty()
                permissionGate.runWithPermissions(
                    permissions = perms,
                    onDenied = { missing ->
                        permissionMessage = GameplayLocalization.app("permissionIsRequiredToJoinFormat", uiLoc, AppPermissions.describeMissingPermissions(missing, uiLoc))
                    },
                    onGranted = {
                        permissionMessage = null
                        // Say why a scanned code was refused (e.g. a turn already applied); Scan QR stays open for a retry.
                        joinErrorMessage = when (val result = viewModel.importRawPayload(code)) {
                            is AppViewModel.RawImportResult.Imported -> null
                            is AppViewModel.RawImportResult.Rejected -> result.reason
                            AppViewModel.RawImportResult.Unrecognized -> GameplayLocalization.app("thatQrCodeIsntA", uiLoc)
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
        title = { Text(GameplayLocalization.app("syncJoinMethods", uiLoc), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Nothing is active yet for a saved online game that nobody has been let back into.
                if (viewModel.tableTrouble() != TableTrouble.NOBODY_CONNECTED) Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = GameplayLocalization.app("activeSyncFormat", uiLoc, currentModeLabel),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                SafetyCodeLines(safetyCodesToCompare(uiState.roomState, uiState.safetyCodes))

                connectingTo?.let { mode ->
                    Text(
                        GameplayLocalization.app("connectingActiveSyncChangesWhenFormat", uiLoc, GameplayLocalization.playModeLabel(mode.name, uiLoc)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                                (permissionMessage ?: joinErrorMessage?.let { GameplayLocalization.status(it, uiLoc) })?.let { msg ->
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
                        Text(GameplayLocalization.app("showHandoffQr", uiLoc))
                    }
                    OutlinedButton(
                        onClick = { showScanHandoffQr = true },
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                    ) {
                        Text(GameplayLocalization.ui("scanQrButton", uiLoc))
                    }
                    OutlinedButton(
                        onClick = {
                            // The link can carry the PIN-bearing Browser Host URL: copy it as sensitive.
                            copySensitiveText(context, GameplayLocalization.app("tableJoinLink", uiLoc), viewModel.buildWebInviteLink() ?: viewModel.buildJoinInviteDeepLink()) { text ->
                                clipboard.setText(AnnotatedString(text))
                            }
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(GameplayLocalization.app("copyLink", uiLoc))
                    }
                }

                Text(
                    text = GameplayLocalization.app("liveConnectionsInstantSync", uiLoc),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                // 1. Direct USB Cable
                SyncOptionCard(title = GameplayLocalization.app("directUsbCable", uiLoc)) {
                    FilledTonalButton(
                        onClick = {
                            joinErrorMessage = null
                            permissionMessage = null
                            // Show USB as the active sync only once its transport is attached.
                            if (viewModel.startUsbDirectHost()) {
                                viewModel.switchActiveMatchSyncMode(PlayMode.USB_DIRECT_P2P, context)
                            } else {
                                joinErrorMessage = viewModel.uiState.value.usbDirectStatus.ifBlank { GameplayLocalization.app("unableToStartUsbDirect", uiLoc) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                    ) { Text(GameplayLocalization.app("hostOverUsb", uiLoc)) }
                    if (uiState.usbDirectStatus.isNotBlank()) {
                        Text(GameplayLocalization.status(uiState.usbDirectStatus, uiLoc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = usbHostIp,
                            onValueChange = {
                                usbHostIp = it.trim()
                                joinErrorMessage = null
                                permissionMessage = null
                            },
                            label = { Text(GameplayLocalization.app("hostUsbIp", uiLoc), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                                    joinErrorMessage = latestConnectError(GameplayLocalization.app("unableToConnectOverUsbFormat", uiLoc, usbHostIp))
                                }
                            },
                            enabled = usbHostIp.isNotBlank()
                        ) { Text(GameplayLocalization.app("connect", uiLoc)) }
                    }
                }

                // 2. Same Wi-Fi (LAN)
                SyncOptionCard(title = GameplayLocalization.app("sameWiFiLan", uiLoc)) {
                    FilledTonalButton(
                        onClick = {
                            permissionGate.runWithPermissions(
                                permissions = AppPermissions.wifiDiscoveryPermissionsForSdk(),
                                onDenied = { missing ->
                                    permissionMessage = GameplayLocalization.app("permissionIsRequiredToHostFormat", uiLoc, AppPermissions.describeMissingPermissions(missing, uiLoc))
                                },
                                onGranted = {
                                    permissionMessage = null
                                    joinErrorMessage = null
                                    if (!viewModel.startLanDirectHost(onReady = hostReady(PlayMode.LAN_TCP_P2P), onFailed = hostFailed)) {
                                        joinErrorMessage = latestConnectError(GameplayLocalization.app("unableToHostOnLocal", uiLoc))
                                    }
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                    ) { Text(GameplayLocalization.app("hostOnLocalWiFi", uiLoc)) }
                    if (uiState.activeLanHostDisplay.isNotBlank()) {
                        Text(
                            GameplayLocalization.app("lanHostFormat", uiLoc, uiState.activeLanHostDisplay),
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
                                val address = readHostAndPort(lanHostInput)
                                val ip = address?.first.orEmpty()
                                val port = address?.second ?: 0
                                joinErrorMessage = null
                                permissionMessage = null
                                if (ip.isBlank() || port <= 0) {
                                    joinErrorMessage = GameplayLocalization.app("enterTheHostAsIp", uiLoc)
                                } else {
                                    viewModel.prepareLiveSyncSwitch()
                                    viewModel.clearConnectionError()
                                    if (viewModel.joinLanDirectHost(ip, port)) {
                                        connectingTo = PlayMode.LAN_TCP_P2P
                                        connectingAttempt = viewModel.latestJoinAttempt()
                                    } else {
                                        joinErrorMessage = latestConnectError(GameplayLocalization.app("unableToConnectToFormat", uiLoc, lanHostInput))
                                    }
                                }
                            },
                            enabled = lanHostInput.contains(":")
                        ) { Text(GameplayLocalization.app("join", uiLoc)) }
                    }
                }

                // 3. Local Wi-Fi Browser Host
                SyncOptionCard(title = GameplayLocalization.app("localWiFiBrowserHostZero", uiLoc)) {
                    if (uiState.webHostRunning && uiState.webHostUrl.isNotBlank()) {
                        Text(
                            text = GameplayLocalization.app("runningAtFormat", uiLoc, uiState.webHostUrl),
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
                        ) { Text(if (uiState.webHostRunning) GameplayLocalization.app("showUrlQr", uiLoc) else GameplayLocalization.app("startWebHost", uiLoc)) }
                        if (uiState.webHostRunning) {
                            OutlinedButton(onClick = { viewModel.stopLocalWebHost(context) }) { Text(GameplayLocalization.app("stop", uiLoc)) }
                        }
                    }
                }

                // 4. Nearby Offline, Bluetooth & Internet Room Code
                SyncOptionCard(title = listOfNotNull(
                    GameplayLocalization.playModeLabel(PlayMode.NEARBY_P2P.name, uiLoc).takeIf { radios.nearby },
                    GameplayLocalization.playModeLabel(PlayMode.BLUETOOTH_P2P.name, uiLoc).takeIf { radios.bluetooth },
                    GameplayLocalization.app("internetP2p", uiLoc)
                ).joinToString(" & ")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (radios.nearby) {
                            FilledTonalButton(
                                onClick = { hostOverRadio(PlayMode.NEARBY_P2P, GameplayLocalization.playModeLabel(PlayMode.NEARBY_P2P.name, uiLoc)) },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                            ) { Text(GameplayLocalization.app("hostNearby", uiLoc)) }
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
                                        joinErrorMessage = latestConnectError(GameplayLocalization.app("unableToHostAnInternet", uiLoc))
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("hostInternet", uiLoc)) }
                    }
                    if (radios.bluetooth) {
                        FilledTonalButton(
                            onClick = { hostOverRadio(PlayMode.BLUETOOTH_P2P, GameplayLocalization.playModeLabel(PlayMode.BLUETOOTH_P2P.name, uiLoc)) },
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("hostBluetooth", uiLoc)) }
                    }
                    if (uiState.roomState.isActive && uiState.roomState.roomCode.isNotBlank()) {
                        Text(
                            text = GameplayLocalization.app("activeRoomCodeFormat", uiLoc, uiState.roomState.roomCode),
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
                            label = { Text(GameplayLocalization.app("sixCharRoomCode", uiLoc), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                                    joinErrorMessage = viewModel.uiState.value.joinError ?: GameplayLocalization.app("unableToJoinRoomFormat", uiLoc, roomCodeInput)
                                }
                            },
                            enabled = roomCodeInput.length == 6
                        ) { Text(GameplayLocalization.app("join", uiLoc)) }
                    }
                    if (radios.nearby) {
                        OutlinedButton(
                            onClick = { joinOverRadio(TransportChannelKind.OFFLINE_NEARBY, GameplayLocalization.playModeLabel(PlayMode.NEARBY_P2P.name, uiLoc)) },
                            enabled = roomCodeInput.length == 6,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(GameplayLocalization.app("joinNearbyRoom", uiLoc)) }
                    }
                    if (radios.bluetooth) {
                        OutlinedButton(
                            onClick = { joinOverRadio(TransportChannelKind.BLUETOOTH, GameplayLocalization.playModeLabel(PlayMode.BLUETOOTH_P2P.name, uiLoc)) },
                            enabled = roomCodeInput.length == 6,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(GameplayLocalization.app("joinBluetoothRoom", uiLoc)) }
                    }
                }

                HorizontalDivider()

                Text(
                    text = GameplayLocalization.app("turnByTurnSyncOffline", uiLoc),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                // 5. SMS / MMS / RCS / Messenger
                SyncOptionCard(title = GameplayLocalization.app("smsMmsRcsMessenger", uiLoc)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                // Live tables keep their live sync; only offline tables switch to turn exchange.
                                viewModel.prepareTurnTransfer(PlayMode.SMS_MMS_RCS, context)
                                onOpenSmsSend()
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("sendTurn", uiLoc)) }
                        OutlinedButton(
                            onClick = onOpenSmsImport,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("importTurn", uiLoc)) }
                    }
                }

                // 6. QR Turn Transfer
                SyncOptionCard(title = GameplayLocalization.app("qrCodeTurnTransfer", uiLoc)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.prepareTurnTransfer(PlayMode.SMS_MMS_RCS, context)
                                onOpenQrTurnSend()
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("showTurnQr", uiLoc)) }
                        OutlinedButton(
                            onClick = onOpenQrTurnScan,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("scanTurnQr", uiLoc)) }
                    }
                }

                // 7. NFC & Audio/Phone-Call Modem
                SyncOptionCard(title = GameplayLocalization.app("nfcTapAudioPhoneCall", uiLoc)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenNfc,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("nfcTap", uiLoc)) }
                        FilledTonalButton(
                            onClick = {
                                viewModel.prepareTurnTransfer(PlayMode.ULTRASONIC_AUDIO, context)
                                onOpenUltrasonicTurn()
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                        ) { Text(GameplayLocalization.app("ultrasonic", uiLoc)) }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(GameplayLocalization.ui("close", uiLoc)) }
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
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(GameplayLocalization.app("localWiFiBrowserHost", uiLoc), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = GameplayLocalization.app("nearbyAndroidIosOrLaptop", uiLoc),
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
                            text = GameplayLocalization.app("tablePinAutoFilledWhenFormat", uiLoc, uiState.webHostPin),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            copySensitiveText(context, GameplayLocalization.app("webTableJoinUrl", uiLoc), uiState.webHostUrl) { text ->
                                clipboard.setText(AnnotatedString(text))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(GameplayLocalization.app("copyJoinUrlWithPin", uiLoc)) }
                    if (uiState.webHostPlayers.isNotEmpty()) {
                        Text(
                            text = GameplayLocalization.app("browserPlayersJoinedFormat", uiLoc, uiState.webHostPlayers.entries.joinToString(", ") { "S${it.key + 1} ${it.value}" }),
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
                    ) { Text(GameplayLocalization.app("stopWebHost", uiLoc)) }
                } else {
                    OfflineWebBuildToggle(
                        status = uiState.offlineWebBuild,
                        webHostUrl = "",
                        onSetKeep = onSetKeepOfflineWebBuild
                    )
                    Button(
                        onClick = onStart,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) { Text(GameplayLocalization.app("startLocalWiFiBrowser", uiLoc)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(GameplayLocalization.app("done", uiLoc)) }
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
