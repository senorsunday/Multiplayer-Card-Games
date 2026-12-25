package com.cardgames.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cardgames.app.network.DiscoveredLobby
import com.cardgames.app.network.MultiplayerRoomState
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.ui.theme.DisplayFontFamily
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.RegionalSuitSkin

/**
 * Dedicated Lobbies screen for discovering and joining open multiplayer tables across
 * Same Wi-Fi (LAN mDNS), Offline Proximity (Nearby Bluetooth/Wi-Fi Direct), and
 * open Internet Rooms, plus direct Room Code / invite link / QR joining and Spectating.
 */
@Composable
fun LobbiesScreen(
    registry: FamilyRegistry,
    discoveredLobbies: List<DiscoveredLobby>,
    isScanning: Boolean,
    selectedChannel: TransportChannelKind?,
    channelStatuses: Map<TransportChannelKind, String>,
    roomState: MultiplayerRoomState,
    joinInput: String,
    joinTransportKind: TransportChannelKind,
    joinError: String?,
    isJoining: Boolean = false,
    onCancelJoin: () -> Unit = {},
    customGameNames: Map<String, String>,
    preferredSkin: RegionalSuitSkin,
    isExpandedWidth: Boolean,
    onSelectChannel: (TransportChannelKind?) -> Unit,
    onRefreshScan: () -> Unit,
    onJoinDiscoveredLobby: (DiscoveredLobby) -> Unit,
    onUpdateJoinInput: (String) -> Unit,
    onSelectJoinTransport: (TransportChannelKind) -> Unit,
    onSubmitJoinCode: () -> Unit,
    onOpenHostPicker: () -> Unit,
    onLeaveActiveRoom: () -> Unit,
    onReturnToRoom: () -> Unit,
    joinAsSpectator: Boolean = false,
    onSetJoinAsSpectator: (Boolean) -> Unit = {},
    onSpectateDiscoveredLobby: (DiscoveredLobby) -> Unit = {},
    onQrCodeScanned: (String) -> Unit = {},
    onOpenNfcJoin: () -> Unit = {},
    onOpenUltrasonicJoin: () -> Unit = {},
    onOpenImportTurn: () -> Unit = {},
    autoScanWifiAndBluetooth: Boolean = false,
    onToggleAutoScan: (Boolean) -> Unit = {},
    onStopScan: () -> Unit = {},
    permissionNotice: String? = null,
    onDismissPermissionNotice: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    var showQrScanner by remember { mutableStateOf(false) }

    if (showQrScanner) {
        QrScannerDialog(
            title = GameplayLocalization.ui("scanQrTitle", activeLocale.code),
            subtitle = GameplayLocalization.ui("scanQrInviteSubtitle", activeLocale.code),
            localeTag = activeLocale.code,
            onCodeScanned = { code ->
                showQrScanner = false
                onQrCodeScanned(code)
            },
            onDismiss = { showQrScanner = false }
        )
    }

    val counts = remember(discoveredLobbies) { discoveredLobbies.groupingBy { it.channel }.eachCount() }
    val filteredLobbies = remember(discoveredLobbies, selectedChannel) {
        if (selectedChannel == null) discoveredLobbies
        else discoveredLobbies.filter { it.channel == selectedChannel }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // Header row: serif title + Scan + Host button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = strings.navLobbies,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onRefreshScan,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = strings.scanForTables,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalButton(
                    onClick = onOpenHostPicker,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Groups,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.hostTable, maxLines = 1)
                }
            }
        }

        if (isExpandedWidth) {
            // On a foldable held like a book, the gutter between the two lists sits on the hinge.
            TwoPaneRow(
                modifier = Modifier.padding(horizontal = 20.dp),
                first = { paneModifier ->
                LazyColumn(
                    modifier = paneModifier,
                    contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (permissionNotice != null) {
                        item(key = "permission-notice") {
                            PermissionNoticeBanner(
                                message = permissionNotice,
                                onRetry = onRefreshScan,
                                onDismiss = onDismissPermissionNotice
                            )
                        }
                    }
                    if (roomState.isActive) {
                        item(key = "active-room") {
                            ActiveRoomBannerCard(
                                roomState = roomState,
                                onReturn = onReturnToRoom,
                                onLeave = onLeaveActiveRoom
                            )
                        }
                    }
                    // A discovered room can fail before any room is active; show why.
                    val roomError = roomState.lastError
                    if (!roomState.isActive && roomError != null) {
                        item(key = "room-error") {
                            Text(
                                text = GameplayLocalization.status(roomError, activeLocale.code),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    item(key = "join-code-card") {
                        InlineJoinByCodeCard(
                            joinInput = joinInput,
                            joinTransportKind = joinTransportKind,
                            joinError = joinError,
                            isJoining = isJoining,
                            onCancelJoin = onCancelJoin,
                            joinAsSpectator = joinAsSpectator,
                            onSetJoinAsSpectator = onSetJoinAsSpectator,
                            onUpdateJoinInput = onUpdateJoinInput,
                            onSelectJoinTransport = onSelectJoinTransport,
                            onOpenQrScanner = { showQrScanner = true },
                            onOpenNfcJoin = onOpenNfcJoin,
                            onOpenUltrasonicJoin = onOpenUltrasonicJoin,
                            onOpenImportTurn = onOpenImportTurn,
                            onSubmit = onSubmitJoinCode
                        )
                    }
                    item(key = "channel-status") {
                        ConnectionChannelsStatusCard(
                            channelStatuses = channelStatuses,
                            counts = counts,
                            isScanning = isScanning,
                            autoScanWifiAndBluetooth = autoScanWifiAndBluetooth,
                            onToggleAutoScan = onToggleAutoScan,
                            onScanNow = onRefreshScan,
                            onStopScan = onStopScan
                        )
                    }
                }
            },
            second = { paneModifier ->
                LazyColumn(
                    modifier = paneModifier,
                    contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "open-tables-heading") {
                        OpenTablesHeading(
                            shownCount = filteredLobbies.size,
                            selectedChannel = selectedChannel,
                            totalCount = discoveredLobbies.size,
                            counts = counts,
                            onSelectChannel = onSelectChannel
                        )
                    }
                    if (filteredLobbies.isEmpty()) {
                        item(key = "empty-lobbies") {
                            EmptyLobbiesCard(
                                isScanning = isScanning,
                                autoScanWifiAndBluetooth = autoScanWifiAndBluetooth,
                                onScan = onRefreshScan,
                                onHost = onOpenHostPicker
                            )
                        }
                    } else {
                        items(filteredLobbies, key = { it.id }) { lobby ->
                            DiscoveredLobbyCard(
                                lobby = lobby,
                                registry = registry,
                                customGameNames = customGameNames,
                                preferredSkin = preferredSkin,
                                onJoin = { onJoinDiscoveredLobby(lobby) },
                                onSpectate = { onSpectateDiscoveredLobby(lobby) }
                            )
                        }
                    }
                }
            }
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (permissionNotice != null) {
                    item(key = "permission-notice") {
                        PermissionNoticeBanner(
                            message = permissionNotice,
                            onRetry = onRefreshScan,
                            onDismiss = onDismissPermissionNotice
                        )
                    }
                }
                if (roomState.isActive) {
                    item(key = "active-room") {
                        ActiveRoomBannerCard(
                            roomState = roomState,
                            onReturn = onReturnToRoom,
                            onLeave = onLeaveActiveRoom
                        )
                    }
                }
                // A discovered room can fail before any room is active; show why.
                val roomError = roomState.lastError
                if (!roomState.isActive && roomError != null) {
                    item(key = "room-error") {
                        Text(
                            text = GameplayLocalization.status(roomError, activeLocale.code),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                item(key = "join-code-card") {
                    InlineJoinByCodeCard(
                        joinInput = joinInput,
                        joinTransportKind = joinTransportKind,
                        joinError = joinError,
                        isJoining = isJoining,
                        onCancelJoin = onCancelJoin,
                        joinAsSpectator = joinAsSpectator,
                        onSetJoinAsSpectator = onSetJoinAsSpectator,
                        onUpdateJoinInput = onUpdateJoinInput,
                        onSelectJoinTransport = onSelectJoinTransport,
                        onOpenQrScanner = { showQrScanner = true },
                        onOpenNfcJoin = onOpenNfcJoin,
                        onOpenUltrasonicJoin = onOpenUltrasonicJoin,
                        onOpenImportTurn = onOpenImportTurn,
                        onSubmit = onSubmitJoinCode
                    )
                }

                item(key = "channel-status") {
                    ConnectionChannelsStatusCard(
                        channelStatuses = channelStatuses,
                        counts = counts,
                        isScanning = isScanning,
                        autoScanWifiAndBluetooth = autoScanWifiAndBluetooth,
                        onToggleAutoScan = onToggleAutoScan,
                        onScanNow = onRefreshScan,
                        onStopScan = onStopScan
                    )
                }

                item(key = "open-tables-heading") {
                    OpenTablesHeading(
                        shownCount = filteredLobbies.size,
                        selectedChannel = selectedChannel,
                        totalCount = discoveredLobbies.size,
                        counts = counts,
                        onSelectChannel = onSelectChannel
                    )
                }

                if (filteredLobbies.isEmpty()) {
                    item(key = "empty-lobbies") {
                        EmptyLobbiesCard(
                            isScanning = isScanning,
                            autoScanWifiAndBluetooth = autoScanWifiAndBluetooth,
                            onScan = onRefreshScan,
                            onHost = onOpenHostPicker
                        )
                    }
                } else {
                    items(filteredLobbies, key = { it.id }) { lobby ->
                        DiscoveredLobbyCard(
                            lobby = lobby,
                            registry = registry,
                            customGameNames = customGameNames,
                            preferredSkin = preferredSkin,
                            onJoin = { onJoinDiscoveredLobby(lobby) },
                            onSpectate = { onSpectateDiscoveredLobby(lobby) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveRoomBannerCard(
    roomState: MultiplayerRoomState,
    onReturn: () -> Unit,
    onLeave: () -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        border = cardBorderStroke(emphasized = true),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.secondaryContainer
                        )
                    )
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (roomState.isHost) {
                        GameplayLocalization.ui("hostingCodeFormat", activeLocale.code, roomState.roomCode)
                    } else {
                        GameplayLocalization.ui("inRoomCodeFormat", activeLocale.code, roomState.roomCode)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = GameplayLocalization.status(roomState.statusMessage, activeLocale.code),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = GameplayLocalization.ui(
                        "connectedChannelFormat",
                        activeLocale.code,
                        roomState.connectedPeers.size,
                        channelShortLabel(roomState.transportKind, strings, activeLocale.code)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Button(
                    onClick = onReturn,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(GameplayLocalization.ui("returnToRoom", activeLocale.code))
                }
                OutlinedButton(
                    onClick = onLeave,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.leaveRoom)
                }
            }
        }
    }
}

@Composable
private fun InlineJoinByCodeCard(
    joinInput: String,
    joinTransportKind: TransportChannelKind,
    joinError: String?,
    isJoining: Boolean = false,
    onCancelJoin: () -> Unit = {},
    joinAsSpectator: Boolean,
    onSetJoinAsSpectator: (Boolean) -> Unit,
    onUpdateJoinInput: (String) -> Unit,
    onSelectJoinTransport: (TransportChannelKind) -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenNfcJoin: () -> Unit = {},
    onOpenUltrasonicJoin: () -> Unit = {},
    onOpenImportTurn: () -> Unit = {},
    onSubmit: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val joinableChannels = joinableChannels(LocalRadiosAvailable.current)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = strings.joinByCode,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenQrScanner, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = AppIcons.QrCode2,
                            contentDescription = GameplayLocalization.ui("scanQrButton", activeLocale.code),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    // Joining by NFC tap, by sound, or from a turn code
                    OverflowMenu(
                        listOf(
                            MenuAction(GameplayLocalization.app("nfcTap", uiLoc), AppIcons.Sensors, onOpenNfcJoin),
                            MenuAction(GameplayLocalization.app("ultrasonic", uiLoc), AppIcons.SignalCellularAlt, onOpenUltrasonicJoin),
                            MenuAction(GameplayLocalization.app("importTurn", uiLoc), AppIcons.Link, onOpenImportTurn)
                        )
                    )
                }
            }

            ChoiceField(
                label = GameplayLocalization.ui("connectionLabel", activeLocale.code),
                options = joinableChannels,
                selected = joinTransportKind,
                optionLabel = { channelShortLabel(it, strings, activeLocale.code) },
                onSelect = onSelectJoinTransport
            )
            AccessibleSwitchRow(
                title = GameplayLocalization.ui("joinAsSpectator", activeLocale.code),
                checked = joinAsSpectator,
                onCheckedChange = onSetJoinAsSpectator
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                OutlinedTextField(
                    value = joinInput,
                    onValueChange = onUpdateJoinInput,
                    placeholder = { Text("A7K9P2 / mcg://join...") },
                    singleLine = true,
                    enabled = !isJoining,
                    isError = joinError != null,
                    supportingText = if (isJoining) {
                        { Text(GameplayLocalization.party("connecting", activeLocale.code)) }
                    } else if (joinError != null) {
                        { Text(GameplayLocalization.status(joinError, uiLoc)) }
                    } else null,
                    trailingIcon = if (joinInput.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { onUpdateJoinInput("") },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = strings.clearFilters)
                            }
                        }
                    } else null,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f)
                )

                Button(
                    onClick = if (isJoining) onCancelJoin else onSubmit,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.defaultMinSize(minHeight = 56.dp)
                ) {
                    Text(if (isJoining) strings.cancel else if (joinAsSpectator) GameplayLocalization.ui("spectateButton", activeLocale.code) else strings.connect)
                }
            }
        }
    }
}

/** "Open tables" with the connection filter for the list right below it. */
@Composable
private fun OpenTablesHeading(
    shownCount: Int,
    selectedChannel: TransportChannelKind?,
    totalCount: Int,
    counts: Map<TransportChannelKind, Int>,
    onSelectChannel: (TransportChannelKind?) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "${LocalAppStrings.current.openTables} ($shownCount)",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f).semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            }
        )
        ConnectionChannelFilterMenu(selectedChannel, totalCount, counts, onSelectChannel)
    }
}

@Composable
private fun ConnectionChannelFilterMenu(
    selectedChannel: TransportChannelKind?,
    totalCount: Int,
    counts: Map<TransportChannelKind, Int>,
    onSelectChannel: (TransportChannelKind?) -> Unit
) {
    val strings = LocalAppStrings.current
    val localeTag = LocalAppLocale.current.code
    CompactChoice(
        label = strings.openTables,
        options = listOf(null) + discoveryChannels(LocalRadiosAvailable.current),
        selected = selectedChannel,
        optionLabel = { channel ->
            if (channel == null) "${strings.allConnections} ($totalCount)"
            else "${channelShortLabel(channel, strings, localeTag)} (${counts[channel] ?: 0})"
        },
        onSelect = onSelectChannel,
        icon = AppIcons.Tune
    )
}

@Composable
private fun ConnectionChannelsStatusCard(
    channelStatuses: Map<TransportChannelKind, String>,
    counts: Map<TransportChannelKind, Int>,
    isScanning: Boolean,
    autoScanWifiAndBluetooth: Boolean,
    onToggleAutoScan: (Boolean) -> Unit,
    onScanNow: () -> Unit,
    onStopScan: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    val radios = LocalRadiosAvailable.current
    val activeLocale = LocalAppLocale.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (channel in discoveryChannels(radios)) {
                val label = channelShortLabel(channel, strings, activeLocale.code)
                val count = counts[channel] ?: 0
                val statusText = GameplayLocalization.discoveryStatus(
                    rawStatus = channelStatuses[channel],
                    isScanning = isScanning,
                    scanningFallback = strings.scanningTables,
                    localeTag = activeLocale.code
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = channelIcon(channel),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Column {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    MetadataPill(text = "$count")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            AccessibleSwitchRow(
                title = GameplayLocalization.app("autoScanFormat", uiLoc, scannedRadios(radios, uiLoc)),
                subtitle = GameplayLocalization.app("scansNearbyAutomaticallyWhenLobbies", uiLoc),
                checked = autoScanWifiAndBluetooth,
                onCheckedChange = onToggleAutoScan
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onScanNow,
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 42.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isScanning) if (radios.any) GameplayLocalization.app("rescanNearby", uiLoc) else GameplayLocalization.app("rescanWiFi", uiLoc) else GameplayLocalization.app("scanFormat", uiLoc, scannedRadios(radios, uiLoc)))
                }
                if (isScanning) {
                    OutlinedButton(
                        onClick = onStopScan,
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp)
                    ) {
                        Text(GameplayLocalization.app("stop", uiLoc))
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredLobbyCard(
    lobby: DiscoveredLobby,
    registry: FamilyRegistry,
    customGameNames: Map<String, String>,
    preferredSkin: RegionalSuitSkin,
    onJoin: () -> Unit,
    onSpectate: () -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val preset = remember(lobby.presetId) { lobby.presetId?.let { registry.getPreset(it) } }
    val gameTitle = remember(preset, activeLocale.code, customGameNames) {
        if (preset == null) {
            strings.openTables
        } else {
            customGameNames[preset.id]
                ?: CatalogLocalizationRegistry.resolvePreset(preset.id, activeLocale.code)?.displayName
                ?: preset.displayName
        }
    }
    val deckSystemId = preset?.defaultRuleset?.deckSystemId ?: DeckSystemIds.FRENCH_52
    val seatText = if (lobby.maxPlayers != null) {
        "${lobby.currentPlayers}/${lobby.maxPlayers}"
    } else {
        "${lobby.currentPlayers}+"
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DeckThumbnailView(
                deckSystemId = deckSystemId,
                preferredSkin = preferredSkin,
                width = 46.dp,
                height = 64.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = channelIcon(lobby.channel),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = channelShortLabel(lobby.channel, strings, activeLocale.code).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = gameTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = DisplayFontFamily,
                        fontSize = 18.sp,
                        lineHeight = 23.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = GameplayLocalization.formatPattern(strings.hostedByFormat, activeLocale.code, lobby.hostName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetadataPill(text = seatText, icon = AppIcons.Groups)
                    lobby.roomCode?.let { code ->
                        MetadataPill(text = code)
                    }
                    lobby.lanHost?.let { host ->
                        MetadataPill(text = host)
                    }
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End
            ) {
                Button(
                    onClick = onJoin,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                ) {
                    Text(strings.joinTable, fontWeight = FontWeight.Bold)
                }
                TextButton(
                    onClick = onSpectate,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = GameplayLocalization.ui("spectateButton", activeLocale.code),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionNoticeBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = GameplayLocalization.status(message, uiLoc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onRetry,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                ) {
                    Text(GameplayLocalization.app("grantScan", uiLoc), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                ) {
                    Text(GameplayLocalization.app("dismiss", uiLoc), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun EmptyLobbiesCard(
    isScanning: Boolean,
    autoScanWifiAndBluetooth: Boolean,
    onScan: () -> Unit,
    onHost: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.noOpenTablesTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            val radios = LocalRadiosAvailable.current
            val subtitle = when {
                radios.nearby -> strings.noOpenTablesSubtitle
                radios.bluetooth -> strings.noOpenTablesSubtitleBluetooth
                else -> strings.noOpenTablesSubtitleWithoutNearby
            }
            Text(
                text = if (!isScanning && !autoScanWifiAndBluetooth) {
                    GameplayLocalization.app("autoScanIsOffByFormat", uiLoc, subtitle, scannedRadios(radios, uiLoc), strings.scanForTables)
                } else {
                    subtitle
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = onScan,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.scanForTables)
                }
                Button(
                    onClick = onHost,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(AppIcons.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.hostTable)
                }
            }
        }
    }
}

private fun channelIcon(channel: TransportChannelKind): ImageVector = when (channel) {
    TransportChannelKind.LOCAL_LAN -> AppIcons.Wifi
    TransportChannelKind.OFFLINE_NEARBY, TransportChannelKind.BLUETOOTH -> AppIcons.Sensors
    TransportChannelKind.INTERNET_WEBRTC -> AppIcons.Language
    TransportChannelKind.USB_DIRECT -> AppIcons.Link
    TransportChannelKind.LOCAL_WEB_HOST -> AppIcons.OpenInNew
    TransportChannelKind.SMS_MMS_RCS -> AppIcons.Groups
    TransportChannelKind.ULTRASONIC_AUDIO -> AppIcons.SignalCellularAlt
}

private fun channelShortLabel(channel: TransportChannelKind, strings: AppStrings, uiLoc: String): String = when (channel) {
    TransportChannelKind.LOCAL_LAN -> strings.sameWifi
    TransportChannelKind.OFFLINE_NEARBY -> strings.nearbyOffline
    TransportChannelKind.INTERNET_WEBRTC -> strings.internetRooms
    TransportChannelKind.BLUETOOTH -> GameplayLocalization.playModeLabel(PlayMode.BLUETOOTH_P2P.name, uiLoc)
    TransportChannelKind.USB_DIRECT -> GameplayLocalization.app("usbCable", uiLoc)
    TransportChannelKind.LOCAL_WEB_HOST -> GameplayLocalization.app("webHost", uiLoc)
    TransportChannelKind.SMS_MMS_RCS -> GameplayLocalization.app("smsChat", uiLoc)
    TransportChannelKind.ULTRASONIC_AUDIO -> GameplayLocalization.app("ultrasonic", uiLoc)
}
