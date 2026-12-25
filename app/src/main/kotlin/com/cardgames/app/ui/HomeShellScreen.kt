package com.cardgames.app.ui

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.BrowseFilterState
import com.cardgames.app.HomeTab
import com.cardgames.app.LeftTable
import com.cardgames.app.data.UiPreferences
import com.cardgames.app.network.DiscoveredLobby
import com.cardgames.app.network.MultiplayerRoomState
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.ui.theme.LocalReduceMotion
import com.cardgames.core.catalog.*
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.model.Ruleset
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.PausedMatchSnapshot

/**
 * Adaptive 4-tab application shell (Play, Browse, Lobbies, Profile).
 * Renders a Material 3 NavigationBar on phones and switches to a NavigationRail +
 * two-column Play/Lobbies and permanent-filter Browse layouts on tablets and landscape screens.
 */
@Composable
fun HomeShellScreen(
    activeTab: HomeTab,
    registry: FamilyRegistry,
    profile: PlayerProfile,
    stats: LocalStatsSnapshot,
    favoritePresetIds: Set<String>,
    savedRulesets: List<Ruleset>,
    pausedMatches: List<PausedMatchSnapshot>,
    dealHistory: List<DealReplayRecord>,
    recentPresetIds: List<String>,
    customGameNames: Map<String, String>,
    currentLobbySeatCount: Int?,
    hasActiveNotification: Boolean,
    uiPrefs: UiPreferences,
    detectedSystemLocale: AppLocaleOption,
    networkSettings: NetworkSettings,
    browseFilter: BrowseFilterState,
    discoveredLobbies: List<DiscoveredLobby>,
    isScanningLobbies: Boolean,
    lobbyChannelFilter: TransportChannelKind?,
    lobbyChannelStatuses: Map<TransportChannelKind, String>,
    roomState: MultiplayerRoomState,
    joinInput: String,
    joinTransportKind: TransportChannelKind,
    joinError: String?,
    isJoining: Boolean = false,
    onCancelJoin: () -> Unit = {},
    onSelectTab: (HomeTab) -> Unit,
    onOpenBrowseWithFamily: (String?) -> Unit,
    onOpenBrowseForLobby: () -> Unit,
    onUpdateBrowseFilter: ((BrowseFilterState) -> BrowseFilterState) -> Unit,
    onClearBrowseFilters: () -> Unit,
    onSelectLobbyChannel: (TransportChannelKind?) -> Unit,
    onRefreshLobbies: () -> Unit,
    onJoinDiscoveredLobby: (DiscoveredLobby) -> Unit,
    onUpdateJoinInput: (String) -> Unit,
    onSelectJoinTransport: (TransportChannelKind) -> Unit,
    onSubmitJoinCode: () -> Unit,
    onLeaveActiveRoom: () -> Unit,
    onReturnToRoom: () -> Unit,
    leftTable: LeftTable? = null,
    onRejoinLeftTable: () -> Unit = {},
    onDismissLeftTable: () -> Unit = {},
    onResumePausedMatch: (PausedMatchSnapshot) -> Unit,
    onDeletePausedMatch: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectPreset: (PresetMetadata, Ruleset, PlayMode?) -> Unit,
    /** Opens a lobby with a starting seat count (Game Night's player count). */
    onSelectPresetWithSeats: (PresetMetadata, Ruleset, Int) -> Unit = { preset, rs, _ -> onSelectPreset(preset, rs, null) },
    onOpenTutorial: (PresetMetadata, Ruleset) -> Unit,
    onOpenGlossary: () -> Unit,
    onOpenGameBuilder: () -> Unit,
    onOpenJoinLobby: () -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onUpdateProfileName: (String) -> Unit,
    onUpdateUiPrefs: (UiPreferences) -> Unit,
    onSelectLanguageTag: (String) -> Unit,
    onUpdateNetworkSettings: (NetworkSettings) -> Unit,
    joinAsSpectator: Boolean = false,
    onSetJoinAsSpectator: (Boolean) -> Unit = {},
    onSpectateDiscoveredLobby: (DiscoveredLobby) -> Unit = {},
    onQrCodeScanned: (String) -> Unit = {},
    onOpenNfcJoin: () -> Unit = {},
    onOpenUltrasonicJoin: () -> Unit = {},
    onOpenImportTurn: () -> Unit = {},
    onToggleAutoScan: (Boolean) -> Unit = {},
    onStopScanLobbies: () -> Unit = {},
    permissionNotice: String? = null,
    onDismissPermissionNotice: () -> Unit = {},
    pausedMatchRestoreError: String? = null,
    onDismissPausedMatchRestoreError: () -> Unit = {},
    onRotateIdentityKey: () -> Boolean = { false },
    onEraseAllLocalData: () -> Boolean = { false }
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val reduceMotion = LocalReduceMotion.current
    val recommender = remember(registry) { GameNightRecommender(registry) }

    var showGameNightPicker by remember { mutableStateOf(false) }
    var quickStartMode by remember { mutableStateOf<PlayMode?>(null) }
    // A Quick Start that continued to Browse All keeps its mode (e.g. Host Table) for the Browse pick.
    var browseIntentMode by remember { mutableStateOf<PlayMode?>(null) }
    LaunchedEffect(activeTab) {
        if (activeTab != HomeTab.BROWSE) browseIntentMode = null
    }

    val navItems = remember(strings) {
        listOf(
            NavDestination(HomeTab.PLAY, strings.navPlay, Icons.Rounded.PlayArrow),
            NavDestination(HomeTab.BROWSE, strings.navBrowse, AppIcons.GridView),
            NavDestination(HomeTab.LOBBIES, strings.navLobbies, AppIcons.Groups),
            NavDestination(HomeTab.PROFILE, strings.navProfile, Icons.Rounded.Person)
        )
    }

    // Each tab keeps its place in its lists while another tab, a lobby or a table is open.
    val places = rememberSaveableStateHolder()
    // A family or "fits your lobby" opens another list, which starts at its top.
    val browseFromTop = { places.removeState(HomeTab.BROWSE.name) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val windowLayout = LocalWindowLayout.current
        val useRail = windowLayout.useNavigationRail
        val showPermanentFilterPane = windowLayout.widthClass >= WidthClass.EXPANDED

        val tabContent: @Composable (Modifier) -> Unit = { contentModifier ->
            AnimatedContent(
                targetState = activeTab,
                modifier = contentModifier,
                transitionSpec = {
                    val dur = if (reduceMotion) 0 else 180
                    fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                },
                label = "homeTabTransition"
            ) { tab ->
                places.SaveableStateProvider(tab.name) { when (tab) {
                    HomeTab.PLAY -> PlayHomeScreen(
                        registry = registry,
                        profile = profile,
                        favoritePresetIds = favoritePresetIds,
                        pausedMatches = pausedMatches,
                        pausedMatchRestoreError = pausedMatchRestoreError,
                        onDismissPausedMatchRestoreError = onDismissPausedMatchRestoreError,
                        recentPresetIds = recentPresetIds,
                        customGameNames = customGameNames,
                        currentLobbySeatCount = currentLobbySeatCount,
                        hasActiveNotification = hasActiveNotification,
                        preferredSkin = uiPrefs.preferredSkin,
                        isExpandedWidth = windowLayout.useTwoPanes,
                        onResumePausedMatch = onResumePausedMatch,
                        onDeletePausedMatch = onDeletePausedMatch,
                        onOpenHostPicker = { quickStartMode = PlayMode.WEBRTC_P2P },
                        onOpenJoinLobby = onOpenJoinLobby,
                        onOpenAiPicker = { quickStartMode = PlayMode.SOLO_AI },
                        onOpenGameNightPicker = { showGameNightPicker = true },
                        onSurpriseMe = {
                            val pick = recommender.surpriseMe(
                                filter = CatalogFilter(
                                    lobbySeatCount = currentLobbySeatCount,
                                    localeTag = activeLocale.code,
                                    customNamesByPreset = customGameNames
                                ),
                                excludeRecentIds = recentPresetIds.toSet(),
                                favoritePresetIds = favoritePresetIds
                            )
                            if (pick != null) onSelectPreset(pick, pick.defaultRuleset, null)
                        },
                        onOpenBrowseFamily = { family ->
                            browseFromTop()
                            onOpenBrowseWithFamily(family)
                        },
                        onOpenBrowseForLobby = {
                            browseFromTop()
                            onOpenBrowseForLobby()
                        },
                        onOpenProfileTab = { onSelectTab(HomeTab.PROFILE) },
                        onOpenLanguagePicker = onOpenLanguagePicker,
                        onSelectPreset = { preset, rs -> onSelectPreset(preset, rs, null) },
                        onOpenTutorial = onOpenTutorial,
                        onOpenGlossary = onOpenGlossary,
                        onOpenGameBuilder = onOpenGameBuilder,
                        onToggleFavorite = onToggleFavorite
                    )

                    HomeTab.BROWSE -> BrowseCatalogScreen(
                        registry = registry,
                        filterState = browseFilter,
                        favoritePresetIds = favoritePresetIds,
                        savedRulesets = savedRulesets,
                        recentPresetIds = recentPresetIds,
                        customGameNames = customGameNames,
                        currentLobbySeatCount = currentLobbySeatCount,
                        preferredSkin = uiPrefs.preferredSkin,
                        showPermanentFilterPane = showPermanentFilterPane,
                        onUpdateFilter = onUpdateBrowseFilter,
                        onClearFilters = onClearBrowseFilters,
                        onToggleFavorite = onToggleFavorite,
                        onSelectPreset = { preset, rs ->
                            val mode = browseIntentMode
                            browseIntentMode = null
                            onSelectPreset(preset, rs, mode)
                        }
                    )

                    HomeTab.LOBBIES -> LobbiesScreen(
                        registry = registry,
                        discoveredLobbies = discoveredLobbies,
                        isScanning = isScanningLobbies,
                        selectedChannel = lobbyChannelFilter,
                        channelStatuses = lobbyChannelStatuses,
                        roomState = roomState,
                        joinInput = joinInput,
                        joinTransportKind = joinTransportKind,
                        joinError = joinError,
                        isJoining = isJoining,
                        onCancelJoin = onCancelJoin,
                        customGameNames = customGameNames,
                        preferredSkin = uiPrefs.preferredSkin,
                        isExpandedWidth = windowLayout.useTwoPanes,
                        onSelectChannel = onSelectLobbyChannel,
                        onRefreshScan = onRefreshLobbies,
                        onJoinDiscoveredLobby = onJoinDiscoveredLobby,
                        onUpdateJoinInput = onUpdateJoinInput,
                        onSelectJoinTransport = onSelectJoinTransport,
                        onSubmitJoinCode = onSubmitJoinCode,
                        onOpenHostPicker = { quickStartMode = PlayMode.WEBRTC_P2P },
                        onLeaveActiveRoom = onLeaveActiveRoom,
                        onReturnToRoom = onReturnToRoom,
                        joinAsSpectator = joinAsSpectator,
                        onSetJoinAsSpectator = onSetJoinAsSpectator,
                        onSpectateDiscoveredLobby = onSpectateDiscoveredLobby,
                        onQrCodeScanned = onQrCodeScanned,
                        onOpenNfcJoin = onOpenNfcJoin,
                        onOpenUltrasonicJoin = onOpenUltrasonicJoin,
                        onOpenImportTurn = onOpenImportTurn,
                        autoScanWifiAndBluetooth = networkSettings.autoScanWifiAndBluetooth,
                        onToggleAutoScan = onToggleAutoScan,
                        onStopScan = onStopScanLobbies,
                        permissionNotice = permissionNotice,
                        onDismissPermissionNotice = onDismissPermissionNotice
                    )

                    HomeTab.PROFILE -> ProfileStatsAndSettingsScreen(
                        profile = profile,
                        stats = stats,
                        pausedMatches = pausedMatches,
                        dealHistory = dealHistory,
                        uiPrefs = uiPrefs,
                        detectedSystemLocale = detectedSystemLocale,
                        networkSettings = networkSettings,
                        onUpdateProfileName = onUpdateProfileName,
                        onUpdateUiPrefs = onUpdateUiPrefs,
                        onSelectLanguageTag = onSelectLanguageTag,
                        onUpdateNetworkSettings = onUpdateNetworkSettings,
                        onResumePausedMatch = onResumePausedMatch,
                        onRotateIdentityKey = onRotateIdentityKey,
                        onEraseAllLocalData = onEraseAllLocalData,
                        onBack = { onSelectTab(HomeTab.PLAY) },
                        showBackButton = false,
                        registry = registry
                    )
                } }
            }
        }

        val roomBar: @Composable (Modifier) -> Unit = { barModifier ->
            // The Lobbies tab has its own card for an open room.
            if (activeTab != HomeTab.LOBBIES || !roomState.isActive) {
                RoomBar(
                    roomState = roomState,
                    leftTable = leftTable,
                    onReturnToRoom = onReturnToRoom,
                    onRejoin = onRejoinLeftTable,
                    onDismissLeftTable = onDismissLeftTable,
                    modifier = barModifier
                )
            }
        }

        val renderTabIcon: @Composable (NavDestination) -> Unit = { item ->
            if (item.tab == HomeTab.LOBBIES && discoveredLobbies.isNotEmpty()) {
                BadgedBox(
                    badge = {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        ) {
                            Text("${discoveredLobbies.size.coerceAtMost(99)}")
                        }
                    }
                ) {
                    Icon(imageVector = item.icon, contentDescription = null)
                }
            } else {
                Icon(imageVector = item.icon, contentDescription = null)
            }
        }

        if (useRail) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.statusBarsPadding().navigationBarsPadding()
                    ) {
                        // A short window can't fit every destination: the rail scrolls rather than cutting one off.
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Spacer(Modifier.height(12.dp))
                            for (item in navItems) {
                                val selected = activeTab == item.tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { onSelectTab(item.tab) },
                                    icon = { renderTabIcon(item) },
                                    label = {
                                        Text(
                                            text = item.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        tabContent(Modifier.weight(1f).fillMaxWidth())
                        roomBar(Modifier.navigationBarsPadding())
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 2.dp
                    ) {
                        for (item in navItems) {
                            val selected = activeTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { onSelectTab(item.tab) },
                                icon = { renderTabIcon(item) },
                                label = {
                                    Text(
                                        text = item.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Column(Modifier.fillMaxSize().padding(bottom = innerPadding.calculateBottomPadding())) {
                    tabContent(Modifier.weight(1f).fillMaxWidth())
                    roomBar(Modifier)
                }
            }
        }
    }

    if (showGameNightPicker) {
        GameNightPickerSheet(
            registry = registry,
            favoritePresetIds = favoritePresetIds,
            customGameNames = customGameNames,
            preferredSkin = uiPrefs.preferredSkin,
            initialPlayerCount = currentLobbySeatCount ?: 4,
            onToggleFavorite = onToggleFavorite,
            onSelectPreset = { preset, rs, players -> onSelectPresetWithSeats(preset, rs, players) },
            onDismiss = { showGameNightPicker = false }
        )
    }

    quickStartMode?.let { mode ->
        QuickStartGamePickerSheet(
            targetMode = mode,
            registry = registry,
            favoritePresetIds = favoritePresetIds,
            recentPresetIds = recentPresetIds,
            customGameNames = customGameNames,
            preferredSkin = uiPrefs.preferredSkin,
            onSelectPreset = { preset, rs, playMode ->
                onSelectPreset(preset, rs, playMode)
            },
            onBrowseAll = {
                browseIntentMode = mode
                onSelectTab(HomeTab.BROWSE)
            },
            onDismiss = { quickStartMode = null }
        )
    }
}

private data class NavDestination(
    val tab: HomeTab,
    val label: String,
    val icon: ImageVector
)
