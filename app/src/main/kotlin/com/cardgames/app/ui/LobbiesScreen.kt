package com.cardgames.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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

    val lanCount = remember(discoveredLobbies) {
        discoveredLobbies.count { it.channel == TransportChannelKind.LOCAL_LAN }
    }
    val nearbyCount = remember(discoveredLobbies) {
        discoveredLobbies.count { it.channel == TransportChannelKind.OFFLINE_NEARBY }
    }
    val internetCount = remember(discoveredLobbies) {
        discoveredLobbies.count { it.channel == TransportChannelKind.INTERNET_WEBRTC }
    }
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
                                onLeave = onLeaveActiveRoom
                            )
                        }
                    }
                    // A discovered room can fail before any room is active; show why.
                    val roomError = roomState.lastError
                    if (!roomState.isActive && roomError != null) {
                        item(key = "room-error") {
                            Text(
                                text = roomError,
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
                            lanCount = lanCount,
                            nearbyCount = nearbyCount,
                            internetCount = internetCount,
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
                    item(key = "channel-filters") {
                        ConnectionChannelFilterRow(
                            selectedChannel = selectedChannel,
                            totalCount = discoveredLobbies.size,
                            lanCount = lanCount,
                            nearbyCount = nearbyCount,
                            internetCount = internetCount,
                            onSelectChannel = onSelectChannel
                        )
                    }
                    item(key = "open-tables-heading") {
                        Text(
                            text = "${strings.openTables} (${filteredLobbies.size})",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            }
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
                            onLeave = onLeaveActiveRoom
                        )
                    }
                }
                // A discovered room can fail before any room is active; show why.
                val roomError = roomState.lastError
                if (!roomState.isActive && roomError != null) {
                    item(key = "room-error") {
                        Text(
                            text = roomError,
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

                item(key = "channel-filters") {
                    ConnectionChannelFilterRow(
                        selectedChannel = selectedChannel,
                        totalCount = discoveredLobbies.size,
                        lanCount = lanCount,
                        nearbyCount = nearbyCount,
                        internetCount = internetCount,
                        onSelectChannel = onSelectChannel
                    )
                }

                item(key = "channel-status") {
                    ConnectionChannelsStatusCard(
                        channelStatuses = channelStatuses,
                        lanCount = lanCount,
                        nearbyCount = nearbyCount,
                        internetCount = internetCount,
                        isScanning = isScanning,
                        autoScanWifiAndBluetooth = autoScanWifiAndBluetooth,
                        onToggleAutoScan = onToggleAutoScan,
                        onScanNow = onRefreshScan,
                        onStopScan = onStopScan
                    )
                }

                item(key = "open-tables-heading") {
                    Text(
                        text = "${strings.openTables} (${filteredLobbies.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.semantics {
                            heading()
                            liveRegion = LiveRegionMode.Polite
                        }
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
                    text = roomState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = GameplayLocalization.ui(
                        "connectedChannelFormat",
                        activeLocale.code,
                        roomState.connectedPeers.size,
                        channelShortLabel(roomState.transportKind, strings)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                )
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

@Composable
private fun InlineJoinByCodeCard(
    joinInput: String,
    joinTransportKind: TransportChannelKind,
    joinError: String?,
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
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val joinableChannels = remember {
        listOf(
            TransportChannelKind.INTERNET_WEBRTC,
            TransportChannelKind.LOCAL_LAN,
            TransportChannelKind.OFFLINE_NEARBY,
            TransportChannelKind.USB_DIRECT
        )
    }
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
                FilledTonalButton(
                    onClick = onOpenQrScanner,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = GameplayLocalization.ui("scanQrButton", activeLocale.code),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }

            // Quick join by NFC tap, Audio/Ultrasonic burst, or async Turn Code import
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "quick-nfc") {
                    OutlinedButton(
                        onClick = onOpenNfcJoin,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                    ) {
                        Icon(AppIcons.Sensors, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("NFC Tap", style = MaterialTheme.typography.labelMedium)
                    }
                }
                item(key = "quick-ultrasonic") {
                    OutlinedButton(
                        onClick = onOpenUltrasonicJoin,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                    ) {
                        Icon(AppIcons.SignalCellularAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ultrasonic", style = MaterialTheme.typography.labelMedium)
                    }
                }
                item(key = "quick-import-turn") {
                    OutlinedButton(
                        onClick = onOpenImportTurn,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                    ) {
                        Icon(AppIcons.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Turn", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(joinableChannels, key = { "join-ch-${it.name}" }) { kind ->
                    FilterChip(
                        selected = joinTransportKind == kind,
                        onClick = { onSelectJoinTransport(kind) },
                        leadingIcon = {
                            Icon(
                                imageVector = channelIcon(kind),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(channelShortLabel(kind, strings)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
                item(key = "join-as-spectator") {
                    FilterChip(
                        selected = joinAsSpectator,
                        onClick = { onSetJoinAsSpectator(!joinAsSpectator) },
                        label = { Text(GameplayLocalization.ui("joinAsSpectator", activeLocale.code)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }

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
                    isError = joinError != null,
                    supportingText = if (joinError != null) {
                        { Text(joinError) }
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
                    onClick = onSubmit,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.defaultMinSize(minHeight = 56.dp)
                ) {
                    Text(if (joinAsSpectator) GameplayLocalization.ui("spectateButton", activeLocale.code) else strings.connect)
                }
            }
        }
    }
}

@Composable
private fun ConnectionChannelFilterRow(
    selectedChannel: TransportChannelKind?,
    totalCount: Int,
    lanCount: Int,
    nearbyCount: Int,
    internetCount: Int,
    onSelectChannel: (TransportChannelKind?) -> Unit
) {
    val strings = LocalAppStrings.current
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "ch-all") {
            FilterChip(
                selected = selectedChannel == null,
                onClick = { onSelectChannel(null) },
                label = { Text("${strings.allConnections} ($totalCount)") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            )
        }
        item(key = "ch-lan") {
            FilterChip(
                selected = selectedChannel == TransportChannelKind.LOCAL_LAN,
                onClick = {
                    onSelectChannel(
                        if (selectedChannel == TransportChannelKind.LOCAL_LAN) null else TransportChannelKind.LOCAL_LAN
                    )
                },
                leadingIcon = { Icon(AppIcons.Wifi, null, Modifier.size(16.dp)) },
                label = { Text("${strings.sameWifi} ($lanCount)") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            )
        }
        item(key = "ch-nearby") {
            FilterChip(
                selected = selectedChannel == TransportChannelKind.OFFLINE_NEARBY,
                onClick = {
                    onSelectChannel(
                        if (selectedChannel == TransportChannelKind.OFFLINE_NEARBY) null else TransportChannelKind.OFFLINE_NEARBY
                    )
                },
                leadingIcon = { Icon(AppIcons.Sensors, null, Modifier.size(16.dp)) },
                label = { Text("${strings.nearbyOffline} ($nearbyCount)") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            )
        }
        item(key = "ch-internet") {
            FilterChip(
                selected = selectedChannel == TransportChannelKind.INTERNET_WEBRTC,
                onClick = {
                    onSelectChannel(
                        if (selectedChannel == TransportChannelKind.INTERNET_WEBRTC) null else TransportChannelKind.INTERNET_WEBRTC
                    )
                },
                leadingIcon = { Icon(AppIcons.Language, null, Modifier.size(16.dp)) },
                label = { Text("${strings.internetRooms} ($internetCount)") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            )
        }
    }
}

@Composable
private fun ConnectionChannelsStatusCard(
    channelStatuses: Map<TransportChannelKind, String>,
    lanCount: Int,
    nearbyCount: Int,
    internetCount: Int,
    isScanning: Boolean,
    autoScanWifiAndBluetooth: Boolean,
    onToggleAutoScan: (Boolean) -> Unit,
    onScanNow: () -> Unit,
    onStopScan: () -> Unit
) {
    val strings = LocalAppStrings.current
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
            val rows = listOf(
                Triple(TransportChannelKind.LOCAL_LAN, strings.sameWifi, lanCount),
                Triple(TransportChannelKind.OFFLINE_NEARBY, strings.nearbyOffline, nearbyCount),
                Triple(TransportChannelKind.INTERNET_WEBRTC, strings.internetRooms, internetCount)
            )
            for ((channel, label, count) in rows) {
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Auto-scan Wi-Fi & Bluetooth",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (autoScanWifiAndBluetooth) {
                            "Scans nearby automatically when Lobbies opens"
                        } else {
                            "Off by default — tap Scan when you want to search nearby"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoScanWifiAndBluetooth,
                    onCheckedChange = onToggleAutoScan
                )
            }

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
                    Text(if (isScanning) "Rescan Nearby" else "Scan Wi-Fi & Bluetooth")
                }
                if (isScanning) {
                    OutlinedButton(
                        onClick = onStopScan,
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp)
                    ) {
                        Text("Stop")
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
                        text = channelShortLabel(lobby.channel, strings).uppercase(),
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
                OutlinedButton(
                    onClick = onSpectate,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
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
                text = message,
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
                    Text("Grant & Scan", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                ) {
                    Text("Dismiss", style = MaterialTheme.typography.labelMedium)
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
            Text(
                text = if (!isScanning && !autoScanWifiAndBluetooth) {
                    "${strings.noOpenTablesSubtitle}\n\nWi-Fi & Bluetooth auto-scan is off by default. Tap \"${strings.scanForTables}\" to request permission and search nearby."
                } else {
                    strings.noOpenTablesSubtitle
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
    TransportChannelKind.OFFLINE_NEARBY -> AppIcons.Sensors
    TransportChannelKind.INTERNET_WEBRTC -> AppIcons.Language
    TransportChannelKind.USB_DIRECT -> AppIcons.Link
    TransportChannelKind.LOCAL_WEB_HOST -> AppIcons.OpenInNew
    TransportChannelKind.SMS_MMS_RCS -> AppIcons.Groups
    TransportChannelKind.ULTRASONIC_AUDIO -> AppIcons.SignalCellularAlt
}

private fun channelShortLabel(channel: TransportChannelKind, strings: AppStrings): String = when (channel) {
    TransportChannelKind.LOCAL_LAN -> strings.sameWifi
    TransportChannelKind.OFFLINE_NEARBY -> strings.nearbyOffline
    TransportChannelKind.INTERNET_WEBRTC -> strings.internetRooms
    TransportChannelKind.USB_DIRECT -> "USB Cable"
    TransportChannelKind.LOCAL_WEB_HOST -> "Web Host"
    TransportChannelKind.SMS_MMS_RCS -> "SMS / Chat"
    TransportChannelKind.ULTRASONIC_AUDIO -> "Ultrasonic"
}
