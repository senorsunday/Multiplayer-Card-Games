@file:OptIn(ExperimentalLayoutApi::class)

package com.cardgames.app

import com.cardgames.app.ui.theme.keyboardFocusRing
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.DiscoveredLobby
import com.cardgames.app.network.MultiplayerSessionCoordinator
import com.cardgames.app.network.NfcJoinManager
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.ui.*
import com.cardgames.app.ui.theme.CardGamesTheme
import com.cardgames.app.ui.theme.LocalReduceMotion
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.model.JoinInviteCodec
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.PlayMode
import com.cardgames.core.multiplayer.SeatConnectionPolicy
import com.cardgames.core.protocol.MessageTurnCodec
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_INTENT_CONSUMED = "com.cardgames.app.EXTRA_INTENT_CONSUMED"
        private const val USB_ACCESSORY_MANUFACTURER = "MultiplayerCardGames"
        private const val USB_ACCESSORY_MODEL = "DirectLink"
    }

    private lateinit var viewModel: AppViewModel
    private lateinit var backgroundTable: BackgroundTable
    private val pendingExternalPayload = mutableStateOf<String?>(null)
    private val pendingExternalTurnConfirm = mutableStateOf<String?>(null)
    private val externalTurnRefused = mutableStateOf(false)
    private val pendingUsbHostConfirm = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val created = runCatching {
            ViewModelProvider(this, AppViewModelFactory(applicationContext))[AppViewModel::class.java]
        }
        val createdViewModel = created.getOrNull()
        if (createdViewModel == null) {
            val error = created.exceptionOrNull()
            // Only an unreadable encrypted identity is recoverable here; any other startup failure is a bug.
            if (!LocalPersistenceRepository(applicationContext).hasUnreadableSecrets()) {
                throw error ?: IllegalStateException("App state could not be created")
            }
            showIdentityRecoveryScreen(error)
            return
        }
        viewModel = createdViewModel
        backgroundTable = BackgroundTable(applicationContext, viewModel, lifecycleScope)
        syncSystemLocale(resources.configuration)
        if (savedInstanceState == null) {
            handleLaunchIntent(intent)
        } else {
            // A turn still waiting for the user's answer survives a rotation through the retained
            // ViewModel. After process death it's gone on purpose: the Hub key and Match it would be
            // checked against are gone too, so the sender has to send it again.
            pendingExternalTurnConfirm.value = viewModel.pendingExternalTurn
        }

        setContent {
            val state by viewModel.uiState.collectAsState()
            val effectiveLocale = state.effectiveLocale
            val uiLoc = effectiveLocale.code
            val appStrings = remember(effectiveLocale.code) {
                AppStringsCatalog.forLocale(effectiveLocale.code)
            }
            val layoutDirection = if (effectiveLocale.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            val foldInfo by rememberFoldInfo()
            val permissionGate = rememberRuntimePermissionGate()
            var showGlobalJoinQrScanner by remember { mutableStateOf(false) }
            var showSwitchGamePicker by remember { mutableStateOf(false) }
            var showSyncMethodDialog by remember { mutableStateOf(false) }
            var showSeatConnectionsDialog by remember { mutableStateOf(false) }
            var showWebHostDialog by remember { mutableStateOf(false) }
            var showSendTurnDialog by remember { mutableStateOf(false) }
            var showImportTurnDialog by remember { mutableStateOf(false) }
            var showNfcDialog by remember { mutableStateOf(false) }
            var nfcInitialTab by remember { mutableIntStateOf(0) }
            var showUltrasonicJoinDialog by remember { mutableStateOf(false) }
            var showUltrasonicTurnDialog by remember { mutableStateOf(false) }
            var showQrTurnDisplayDialog by remember { mutableStateOf(false) }
            var showQrTurnScanDialog by remember { mutableStateOf(false) }

            val requestManualLobbyScan: () -> Unit = {
                permissionGate.requestLobbyScanPermissions(state.radios) { wifiGranted, bluetoothGranted, missing ->
                    if (wifiGranted || bluetoothGranted) {
                        // Starting the scan sets the notice: the partial-denial note, or none when all was granted.
                        val partial = if (missing.isNotEmpty()) {
                            GameplayLocalization.app("permissionDeniedScanningAvailableChannelsFormat", uiLoc, AppPermissions.describeMissingPermissions(missing, uiLoc))
                        } else null
                        viewModel.refreshLobbyDiscovery(partial)
                    } else {
                        val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                        viewModel.refreshInternetRoomsOnly(
                            GameplayLocalization.app("permissionIsRequiredToScanFormat", uiLoc, desc, scannedRadios(state.radios, uiLoc))
                        )
                    }
                }
            }

            val toggleAutoScan: (Boolean) -> Unit = { enable ->
                if (!enable) {
                    viewModel.clearPermissionNotice()
                    viewModel.setAutoScanWifiAndBluetooth(false)
                } else {
                    permissionGate.runWithPermissions(
                        permissions = AppPermissions.lobbyScanPermissionsForSdk(radios = state.radios),
                        onDenied = { missing ->
                            val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                            viewModel.showPermissionNotice(GameplayLocalization.app("permissionIsRequiredBeforeAutoFormat", uiLoc, desc, scannedRadios(state.radios, uiLoc)))
                            viewModel.setAutoScanWifiAndBluetooth(false)
                        },
                        onGranted = {
                            viewModel.clearPermissionNotice()
                            viewModel.setAutoScanWifiAndBluetooth(true)
                        }
                    )
                }
            }

            val joinDiscoveredWithPermission: (DiscoveredLobby, Boolean) -> Unit = { lobby, asSpectator ->
                val perms = AppPermissions.requiredPermissionsForChannel(lobby.channel)
                permissionGate.runWithPermissions(
                    permissions = perms,
                    onDenied = { missing ->
                        val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                        viewModel.showPermissionNotice(GameplayLocalization.app("permissionIsRequiredToConnectFormat", uiLoc, desc, GameplayLocalization.playModeLabel(viewModel.playModeFor(lobby.channel).name, uiLoc)))
                    },
                    onGranted = {
                        viewModel.clearPermissionNotice()
                        viewModel.joinDiscoveredLobby(lobby, asSpectator = asSpectator)
                    }
                )
            }

            val handleRawPayloadWithPermission: (String, Boolean) -> Unit = { raw, asSpectator ->
                val decodedInvite = JoinInviteCodec.extractCode(raw)?.let { token ->
                    runCatching { JoinInviteCodec.decode(token) }.getOrNull()
                }
                val perms = decodedInvite?.let { AppPermissions.requiredPermissionsForJoinInvite(it, radios = state.radios) }.orEmpty()
                permissionGate.runWithPermissions(
                    permissions = perms,
                    onDenied = { missing ->
                        val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                        viewModel.showPermissionNotice(GameplayLocalization.app("permissionIsRequiredToJoinFormat", uiLoc, desc))
                    },
                    onGranted = {
                        viewModel.clearPermissionNotice()
                        if (viewModel.handleIncomingRawPayload(raw, asSpectator = asSpectator) == null) {
                            viewModel.updateJoinInput(raw)
                            if (!viewModel.submitJoinDialog()) viewModel.showJoinProblem()
                        }
                    }
                )
            }

            val queuedPayload = pendingExternalPayload.value
            LaunchedEffect(queuedPayload) {
                if (queuedPayload != null) {
                    pendingExternalPayload.value = null
                    handleRawPayloadWithPermission(queuedPayload, false)
                }
            }

            val submitJoinWithPermission: () -> Unit = {
                val input = state.joinInput.trim()
                val decodedInvite = JoinInviteCodec.extractCode(input)?.let { token ->
                    runCatching { JoinInviteCodec.decode(token) }.getOrNull()
                }
                val directTcp = (state.joinTransportKind == TransportChannelKind.USB_DIRECT ||
                    state.joinTransportKind == TransportChannelKind.LOCAL_LAN) &&
                    Regex("""^[0-9]{1,3}(?:\.[0-9]{1,3}){3}(?::[0-9]{2,5})?$""").matches(input)
                val perms = when {
                    decodedInvite != null -> AppPermissions.requiredPermissionsForJoinInvite(decodedInvite, radios = state.radios)
                    MessageTurnCodec.extractCode(input) != null -> emptyList() // A turn code needs no radio
                    com.cardgames.core.model.InviteLinkCodec.roomCodeFromWebLink(input) != null -> emptyList() // An internet room
                    directTcp -> emptyList() // Direct IP:port TCP connect does not scan Wi-Fi
                    // Anything else (a room code or classic room link) joins over the selected channel.
                    else -> AppPermissions.requiredPermissionsForChannel(state.joinTransportKind)
                }
                permissionGate.runWithPermissions(
                    permissions = perms,
                    onDenied = { missing ->
                        val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                        viewModel.showPermissionNotice(GameplayLocalization.app("permissionIsRequiredToConnectFormat", uiLoc, desc, GameplayLocalization.playModeLabel(viewModel.playModeFor(state.joinTransportKind).name, uiLoc)))
                    },
                    onGranted = {
                        viewModel.clearPermissionNotice()
                        viewModel.submitJoinDialog()
                    }
                )
            }

            val startWebHostWithPermission: () -> Unit = {
                permissionGate.runWithPermissions(
                    permissions = AppPermissions.notificationPermissionsForSdk(),
                    allowProceedOnDenial = true,
                    onGranted = {
                        viewModel.startLocalWebHost(applicationContext)
                    }
                )
            }

            LaunchedEffect(state.uiPrefs.screenPrivacyEnabled) {
                if (state.uiPrefs.screenPrivacyEnabled) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            CompositionLocalProvider(
                LocalAppLocale provides effectiveLocale,
                LocalAppStrings provides appStrings,
                LocalShowDescriptions provides state.uiPrefs.showDescriptions,
                LocalRadiosAvailable provides state.radios,
                LocalLayoutDirection provides layoutDirection
            ) {
                CardGamesTheme(
                    themeMode = state.uiPrefs.themeMode,
                    highContrast = state.uiPrefs.highContrast,
                    reduceMotion = state.uiPrefs.reduceMotion,
                    feltTheme = state.uiPrefs.feltTheme,
                    cardBackPattern = state.uiPrefs.cardBackPattern
                ) {
                  ProvideWindowLayout(foldInfo) {
                    val reduceMotion = LocalReduceMotion.current
                    // Glossary filters live for the whole glossary flow, so Back from an entry keeps them.
                    var glossaryQuery by rememberSaveable { mutableStateOf("") }
                    var glossaryCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
                    val inGlossary = state.screen == AppScreen.GlossaryIndex || state.screen is AppScreen.GlossaryDetail
                    // Home and the glossary keep their place in their lists while another screen is open.
                    val places = rememberSaveableStateHolder()
                    LaunchedEffect(inGlossary) {
                        if (!inGlossary) {
                            places.removeState("glossary")
                            glossaryQuery = ""
                            glossaryCategoryName = null
                        }
                    }

                    BackHandler(
                        enabled = state.screen != AppScreen.Home || state.activeTab != HomeTab.PLAY
                    ) {
                        when (val current = state.screen) {
                            AppScreen.Home -> viewModel.selectTab(HomeTab.PLAY)
                            AppScreen.ProfileAndSettings -> viewModel.navigateHome(HomeTab.PLAY)
                            AppScreen.GlossaryIndex -> viewModel.navigateHome()
                            is AppScreen.GlossaryDetail -> viewModel.openGlossary()
                            AppScreen.GameBuilder -> viewModel.navigateHome()
                            is AppScreen.GameEditor -> viewModel.openGameBuilder()
                            is AppScreen.Tutorial -> viewModel.navigateHome()
                            is AppScreen.Lobby -> viewModel.navigateHome()
                            is AppScreen.ActiveTable -> viewModel.requestLeaveTable()
                        }
                    }

                    AnimatedContent(
                        targetState = state.screen,
                        transitionSpec = {
                            if (reduceMotion) {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            } else {
                                (fadeIn(tween(200)) + scaleIn(initialScale = 0.98f, animationSpec = tween(200)))
                                    .togetherWith(fadeOut(tween(150)))
                            }
                        },
                        contentKey = { screen ->
                            when (screen) {
                                AppScreen.Home -> "home"
                                AppScreen.ProfileAndSettings -> "profile"
                                AppScreen.GlossaryIndex -> "glossary-index"
                                is AppScreen.GlossaryDetail -> "glossary-detail-${screen.entryId}"
                                AppScreen.GameBuilder -> "game-builder"
                                is AppScreen.GameEditor -> "game-editor-${screen.game.id}"
                                is AppScreen.Tutorial -> "tutorial-${screen.preset.id}"
                                is AppScreen.Lobby -> "lobby-${screen.preset.id}"
                                is AppScreen.ActiveTable -> "table-${screen.controller.matchId}"
                            }
                        },
                        label = "appScreenTransition"
                    ) { current ->
                        val placeKey = when (current) {
                            AppScreen.Home -> "home"
                            AppScreen.GlossaryIndex -> "glossary"
                            else -> null
                        }
                        KeepPlace(places, placeKey) { when (current) {
                            AppScreen.Home -> {
                                val recentPresetIds = remember(state.dealHistory) {
                                    state.dealHistory.map { it.presetId }.distinct().take(8)
                                }
                                HomeShellScreen(
                                    activeTab = state.activeTab,
                                    registry = viewModel.registry,
                                    profile = state.profile,
                                    stats = state.stats,
                                    favoritePresetIds = state.favorites,
                                    savedRulesets = state.savedRulesets,
                                    pausedMatches = state.pausedMatches,
                                    dealHistory = state.dealHistory,
                                    recentPresetIds = recentPresetIds,
                                    customGameNames = state.customGameNames,
                                    currentLobbySeatCount = state.roomState.connectedPeers.size.takeIf { state.roomState.isActive },
                                    hasActiveNotification = state.pendingInviteNotice != null || state.roomState.isActive,
                                    uiPrefs = state.uiPrefs,
                                    detectedSystemLocale = state.detectedSystemLocale,
                                    networkSettings = state.networkSettings,
                                    browseFilter = state.browseFilter,
                                    discoveredLobbies = state.discoveredLobbies,
                                    isScanningLobbies = state.isScanningLobbies,
                                    lobbyChannelFilter = state.lobbyChannelFilter,
                                    lobbyChannelStatuses = state.lobbyChannelStatuses,
                                    roomState = state.roomState,
                                    joinInput = state.joinInput,
                                    joinTransportKind = state.joinTransportKind,
                                    joinError = state.joinError,
                                    isJoining = state.joiningAttempt != null,
                                    onCancelJoin = { viewModel.cancelJoin() },
                                    onSelectTab = { viewModel.selectTab(it) },
                                    onOpenBrowseWithFamily = { viewModel.openBrowseWithFamily(it) },
                                    onOpenBrowseForLobby = { viewModel.openBrowseForLobby() },
                                    onUpdateBrowseFilter = { viewModel.updateBrowseFilter(it) },
                                    onClearBrowseFilters = { viewModel.clearBrowseFilters() },
                                    onSelectLobbyChannel = { viewModel.setLobbyChannelFilter(it) },
                                    onRefreshLobbies = requestManualLobbyScan,
                                    onJoinDiscoveredLobby = { joinDiscoveredWithPermission(it, false) },
                                    onUpdateJoinInput = { viewModel.updateJoinInput(it) },
                                    onSelectJoinTransport = { viewModel.selectJoinTransport(it) },
                                    onSubmitJoinCode = submitJoinWithPermission,
                                    onLeaveActiveRoom = { viewModel.leaveP2pRoom() },
                                    onReturnToRoom = { viewModel.returnToRoom() },
                                    leftTable = state.leftTable,
                                    onRejoinLeftTable = { viewModel.rejoinLeftTable() },
                                    onDismissLeftTable = { viewModel.dismissLeftTable() },
                                    onResumePausedMatch = { viewModel.resumePausedMatch(it) },
                                    pausedMatchRestoreError = state.pausedMatchRestoreError,
                                    onDismissPausedMatchRestoreError = { viewModel.clearPausedMatchRestoreError() },
                                    onDeletePausedMatch = { viewModel.deletePausedMatch(it) },
                                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                                    onSelectPreset = { preset, rs, mode -> viewModel.openLobby(preset, rs, mode) },
                                    onSelectPresetWithSeats = { preset, rs, seats -> viewModel.openLobby(preset, rs, initialSeatCount = seats) },
                                    onOpenTutorial = { preset, rs -> viewModel.openTutorial(preset, rs) },
                                    onOpenGlossary = { viewModel.openGlossary() },
                                    onOpenGameBuilder = { viewModel.openGameBuilder() },
                                    onOpenJoinLobby = { viewModel.openJoinDialog() },
                                    onOpenLanguagePicker = { viewModel.openLanguageDialog() },
                                    onUpdateProfileName = { viewModel.updateProfileName(it) },
                                    onUpdateUiPrefs = { viewModel.updateUiPreferences(it) },
                                    onSelectLanguageTag = { viewModel.setLanguageTag(it) },
                                    onUpdateNetworkSettings = { viewModel.updateNetworkSettings(it) },
                                    joinAsSpectator = state.joinAsSpectator,
                                    onSetJoinAsSpectator = { viewModel.setJoinAsSpectator(it) },
                                    onSpectateDiscoveredLobby = { joinDiscoveredWithPermission(it, true) },
                                    onQrCodeScanned = { code ->
                                        handleRawPayloadWithPermission(code, state.joinAsSpectator)
                                    },
                                    onOpenNfcJoin = {
                                        nfcInitialTab = 1
                                        showNfcDialog = true
                                    },
                                    onOpenUltrasonicJoin = { showUltrasonicJoinDialog = true },
                                    onOpenImportTurn = { showImportTurnDialog = true },
                                    onToggleAutoScan = toggleAutoScan,
                                    onStopScanLobbies = { viewModel.stopLobbyDiscovery() },
                                    permissionNotice = state.permissionNotice,
                                    onDismissPermissionNotice = { viewModel.clearPermissionNotice() },
                                    onRotateIdentityKey = { viewModel.rotateIdentityKey() },
                                    onEraseAllLocalData = { viewModel.eraseAllLocalData(applicationContext) }
                                )
                            }

                            AppScreen.GameBuilder -> GameBuilderScreen(
                                games = state.savedRulesets.filter { GameBuilder.isBuilt(it.presetId) },
                                onSave = { viewModel.saveCustomRuleset(it) },
                                onDelete = { viewModel.deleteCustomRuleset(it.id) },
                                onEdit = { viewModel.openGameEditor(it) },
                                onPlay = { preset, rs -> viewModel.openLobby(preset, rs) },
                                onBack = { viewModel.navigateHome() }
                            )

                            is AppScreen.GameEditor -> GameEditorScreen(
                                game = current.game,
                                onSave = { viewModel.saveCustomRuleset(it) },
                                onPlay = { preset, rs, seats -> viewModel.openLobby(preset, rs, initialSeatCount = seats) },
                                onBack = { viewModel.openGameBuilder() }
                            )

                            AppScreen.GlossaryIndex -> {
                                GlossaryIndexScreen(
                                    registry = viewModel.registry,
                                    onOpenEntry = { entryId -> viewModel.openGlossaryEntry(entryId) },
                                    onBack = { viewModel.navigateHome() },
                                    query = glossaryQuery,
                                    onQueryChange = { glossaryQuery = it },
                                    selectedCategory = glossaryCategoryName?.let { name ->
                                        com.cardgames.core.catalog.GlossaryCategory.entries.firstOrNull { it.name == name }
                                    },
                                    onCategoryChange = { glossaryCategoryName = it?.name }
                                )
                            }

                            is AppScreen.GlossaryDetail -> {
                                GlossaryDetailScreen(
                                    entryId = current.entryId,
                                    registry = viewModel.registry,
                                    customGameNames = state.customGameNames,
                                    preferredSkin = state.uiPrefs.preferredSkin,
                                    onSelectPreset = { preset, rs -> viewModel.openLobby(preset, rs) },
                                    onOpenRelatedTerm = { relId -> viewModel.openGlossaryEntry(relId) },
                                    onBack = { viewModel.openGlossary() }
                                )
                            }

                            AppScreen.ProfileAndSettings -> {
                                ProfileStatsAndSettingsScreen(
                                    profile = state.profile,
                                    stats = state.stats,
                                    pausedMatches = state.pausedMatches,
                                    dealHistory = state.dealHistory,
                                    uiPrefs = state.uiPrefs,
                                    detectedSystemLocale = state.detectedSystemLocale,
                                    networkSettings = state.networkSettings,
                                    onUpdateProfileName = { viewModel.updateProfileName(it) },
                                    onUpdateUiPrefs = { viewModel.updateUiPreferences(it) },
                                    onSelectLanguageTag = { viewModel.setLanguageTag(it) },
                                    onUpdateNetworkSettings = { viewModel.updateNetworkSettings(it) },
                                    onRotateIdentityKey = { viewModel.rotateIdentityKey() },
                                    onEraseAllLocalData = { viewModel.eraseAllLocalData(applicationContext) },
                                    onResumePausedMatch = { viewModel.resumePausedMatch(it) },
                                    onBack = { viewModel.navigateHome() },
                                    registry = viewModel.registry
                                )
                            }

                            is AppScreen.Tutorial -> {
                                TutorialWalkthroughScreen(
                                    preset = current.preset,
                                    ruleset = current.ruleset,
                                    onBack = { viewModel.navigateHome() },
                                    onStartGuidedPractice = { preset, rs, recommendedOverlay ->
                                        viewModel.startGuidedPractice(preset, rs, recommendedOverlay)
                                    },
                                    onOpenLobby = { preset, rs ->
                                        viewModel.openLobby(preset, rs)
                                    }
                                )
                            }

                            is AppScreen.Lobby -> {
                                val pausedForPreset = remember(state.pausedMatches, current.preset.id) {
                                    state.pausedMatches.filter { it.presetId == current.preset.id }
                                }
                                // The tutorial and glossary open over the lobby, so closing them returns to it
                                // with every rule, name and connection still as it was set.
                                var lobbyTutorialRules by remember(current.preset.id) { mutableStateOf<com.cardgames.core.model.Ruleset?>(null) }
                                var lobbyGlossaryOpen by remember(current.preset.id) { mutableStateOf(false) }
                                lobbyTutorialRules?.let { tutorialRules ->
                                    val closeTutorial: () -> Unit = { lobbyTutorialRules = null }
                                    FullScreenOverlay(onDismiss = closeTutorial) {
                                        TutorialWalkthroughScreen(
                                            preset = current.preset,
                                            ruleset = tutorialRules,
                                            onBack = closeTutorial,
                                            // Not while people wait in the room: practising alone would leave them there.
                                            onStartGuidedPractice = if (state.roomState.isActive) null else ({ preset, rs, recommendedOverlay ->
                                                closeTutorial()
                                                viewModel.startGuidedPractice(preset, rs, recommendedOverlay)
                                            }),
                                            onOpenLobby = null
                                        )
                                    }
                                }
                                if (lobbyGlossaryOpen) {
                                    GlossaryOverlay(
                                        registry = viewModel.registry,
                                        customGameNames = state.customGameNames,
                                        preferredSkin = state.uiPrefs.preferredSkin,
                                        onSelectPreset = { preset, rs ->
                                            lobbyGlossaryOpen = false
                                            if (preset.id != current.preset.id) viewModel.openLobby(preset, rs)
                                        },
                                        onDismiss = { lobbyGlossaryOpen = false }
                                    )
                                }
                                LobbySetupScreen(
                                    preset = current.preset,
                                    initialRuleset = current.ruleset,
                                    localProfile = state.profile,
                                    initialPlayMode = current.initialPlayMode,
                                    initialSeatCount = current.initialSeatCount,
                                    isFavorite = current.preset.id in state.favorites,
                                    customName = state.customGameNames[current.preset.id],
                                    pausedMatchesForPreset = pausedForPreset,
                                    onResumePausedMatch = { viewModel.resumePausedMatch(it) },
                                    roomState = state.roomState,
                                    safetyCodes = state.safetyCodes,
                                    onHostP2pRoom = { configuredRuleset, playMode, seatCount, isPublic ->
                                        val perms = AppPermissions.requiredPermissionsForPlayMode(playMode)
                                        permissionGate.runWithPermissions(
                                            permissions = perms,
                                            allowProceedOnDenial = (playMode == PlayMode.LOCAL_WEB_HOST),
                                            onDenied = { missing ->
                                                if (playMode != PlayMode.LOCAL_WEB_HOST) {
                                                    val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                                                    viewModel.showPermissionNotice(GameplayLocalization.app("permissionIsRequiredToHostInFormat", uiLoc, desc))
                                                }
                                            },
                                            onGranted = {
                                                viewModel.clearPermissionNotice()
                                                viewModel.hostP2pRoom(current.preset, configuredRuleset, playMode, seatCount, isPublic)
                                            }
                                        )
                                    },
                                    onLeaveP2pRoom = { viewModel.leaveP2pRoom() },
                                    hostTransferTargets = remember(state.roomState) { viewModel.hostTransferTargets() },
                                    onTransferHost = { viewModel.transferHost(it) },
                                    onShareInviteText = { text -> launchShareSheet(text) },
                                    onSwitchPreset = { targetPresetId ->
                                        viewModel.registry.getPreset(targetPresetId)?.let { target ->
                                            viewModel.openLobby(target, target.defaultRuleset)
                                        }
                                    },
                                    onToggleFavorite = { viewModel.toggleFavorite(current.preset.id) },
                                    onSetCustomName = { name -> viewModel.setCustomGameName(current.preset.id, name) },
                                    onOpenGlossary = { lobbyGlossaryOpen = true },
                                    onBack = { viewModel.navigateHome() },
                                    onOpenTutorial = { _, rs -> lobbyTutorialRules = rs },
                                    onSaveCustomRuleset = { viewModel.saveCustomRuleset(it) },
                                    onStartMatch = { configuredRuleset, playMode, seats ->
                                        viewModel.startMatch(current.preset, configuredRuleset, playMode, seats)
                                    },
                                    seatConnectionChoices = remember(current.preset.id, state.radios) { viewModel.seatConnectionChoices(current.preset) },
                                    onStartMixedMatch = { configuredRuleset, seats, kinds ->
                                        viewModel.validateSeatConnections(current.preset, seats, kinds) ?: run {
                                            // Ask once for every radio the chosen connections need; a refused one reports its own error.
                                            val perms = kinds.values.toSet().flatMap { kind ->
                                                PlayMode.entries
                                                    .firstOrNull { com.cardgames.core.multiplayer.ConnectionKind.fromPlayMode(it) == kind }
                                                    ?.let { AppPermissions.requiredPermissionsForPlayMode(it) }
                                                    .orEmpty()
                                            }.distinct()
                                            permissionGate.runWithPermissions(
                                                permissions = perms,
                                                allowProceedOnDenial = true,
                                                onGranted = {
                                                    viewModel.clearPermissionNotice()
                                                    viewModel.startMatchWithSeatConnections(current.preset, configuredRuleset, seats, kinds)
                                                        ?.let { viewModel.showPermissionNotice(it) }
                                                }
                                            )
                                            null
                                        }
                                    },
                                    isExpandedWidth = LocalWindowLayout.current.useTwoPanes,
                                    preferredSkin = state.uiPrefs.preferredSkin,
                                    initialAiTier = state.uiPrefs.defaultAiTier,
                                    onAiTierChanged = { tier -> viewModel.setDefaultAiTier(tier) },
                                    onToggleReady = { viewModel.toggleLobbyReady() },
                                    onClaimSeat = { sIdx -> viewModel.claimLobbySeat(sIdx) },
                                    onBroadcastPreview = { pid, rs, sc -> viewModel.broadcastLobbyPreview(pid, rs, sc) },
                                    onSeatCountChanged = { sc -> viewModel.setActiveLobbySeatCount(sc) },
                                    webHostRunning = state.webHostRunning,
                                    webHostUrl = state.webHostUrl,
                                    webHostPlayers = state.webHostPlayers,
                                    offlineWebBuild = state.offlineWebBuild,
                                    onSetKeepOfflineWebBuild = { viewModel.setKeepOfflineWebBuild(it) },
                                    usbDirectStatus = state.usbDirectStatus,
                                    activeLanHostDisplay = state.activeLanHostDisplay,
                                    onStartWebHost = startWebHostWithPermission,
                                    onStopWebHost = { viewModel.stopLocalWebHost(applicationContext) },
                                    onOpenNfcInvite = {
                                        nfcInitialTab = 0
                                        showNfcDialog = true
                                    },
                                    onOpenUltrasonicInvite = { showUltrasonicJoinDialog = true },
                                    onOpenImportTurn = { showImportTurnDialog = true },
                                    onBuildInviteDeepLink = { viewModel.buildJoinInviteDeepLink() },
                                    webInviteLink = remember(state.roomState, state.networkSettings) { viewModel.buildWebInviteLink() }
                                )
                            }

                            is AppScreen.ActiveTable -> {
                                BackHandler {
                                    viewModel.requestLeaveTable()
                                }
                                if (state.uiPrefs.turnAlerts == null && viewModel.isAtSharedTable()) {
                                    TurnAlertOffer(onAnswer = { viewModel.setTurnAlerts(it) })
                                }
                                val controller = current.controller
                                val trouble = remember(controller, state.roomState, state.activeSyncMode, state.webHostRunning, state.tableTick) { viewModel.tableTrouble() }
                                // The tutorial opens over the table so the match (and any live sync) keeps
                                // running and closing the tutorial returns to it.
                                var tableTutorialOpen by remember(controller.matchId) { mutableStateOf(false) }
                                if (tableTutorialOpen) {
                                    FullScreenOverlay(onDismiss = { tableTutorialOpen = false }) {
                                        TutorialWalkthroughScreen(
                                            preset = controller.preset,
                                            ruleset = controller.ruleset,
                                            onBack = { tableTutorialOpen = false },
                                            // Practice and lobby would replace the running match.
                                            onStartGuidedPractice = null,
                                            onOpenLobby = null
                                        )
                                    }
                                }
                                val deckSupportedSkins = remember(controller.ruleset.deckSystemId) {
                                    CardVisualMapper.cycleableSkinsFor(controller.ruleset.deckSystemId)
                                }
                                var activeSkin by remember(controller.ruleset.deckSystemId, state.uiPrefs.preferredSkin) {
                                    // Honor any skin the deck supports (e.g. High-Contrast on French decks), even
                                    // when the Palette cycle list is a smaller subset.
                                    val deckSkins = DeckSystems.get(controller.ruleset.deckSystemId).supportedSkins
                                    mutableStateOf(
                                        if (state.uiPrefs.preferredSkin in deckSupportedSkins || state.uiPrefs.preferredSkin in deckSkins) {
                                            state.uiPrefs.preferredSkin
                                        } else {
                                            deckSupportedSkins.firstOrNull() ?: DeckSystems.get(controller.ruleset.deckSystemId).defaultSkin
                                        }
                                    )
                                }

                                LaunchedEffect(controller, effectiveLocale.code) {
                                    controller.localeTag = effectiveLocale.code
                                }
                                val isSpectator = state.roomState.isActive && state.roomState.isSpectator
                                val localViewerSeat = remember(controller.matchId, state.profile.publicKeyHex, state.tableTick, state.activeSyncMode) {
                                    viewModel.localSeatIndexFor(controller)
                                }
                                val snap = remember(state.tableTick, controller.matchId, effectiveLocale.code, isSpectator, localViewerSeat) {
                                    controller.snapshot(
                                        defaultViewerSeat = localViewerSeat,
                                        localeTag = effectiveLocale.code,
                                        isSpectator = isSpectator
                                    )
                                }
                                val effectiveOverlay = remember(state.uiPrefs.learnerOverlay, current.recommendedOverlay) {
                                    val rec = current.recommendedOverlay
                                    if (rec == null) {
                                        state.uiPrefs.learnerOverlay
                                    } else {
                                        LearnerOverlayConfig(
                                            showCardPointValues = state.uiPrefs.learnerOverlay.showCardPointValues || rec.showCardPointValues,
                                            showHanafudaMonthAndTier = state.uiPrefs.learnerOverlay.showHanafudaMonthAndTier || rec.showHanafudaMonthAndTier,
                                            showTrumpAndRankBadges = state.uiPrefs.learnerOverlay.showTrumpAndRankBadges || rec.showTrumpAndRankBadges,
                                            showHandRankHelper = state.uiPrefs.learnerOverlay.showHandRankHelper || rec.showHandRankHelper
                                        )
                                    }
                                }
                                val liveCoachHint = remember(snap, current.coachMode, state.soloHintAsked) {
                                    if (current.coachMode || state.soloHintAsked && !snap.dealComplete) {
                                        controller.coachHint(snap.viewingSeatIndex, effectiveLocale.code)
                                    } else null
                                }

                                // Drive AI seats and temporarily bot-held human seats (#54, #59)
                                LaunchedEffect(
                                    state.tableTick,
                                    snap.activeSeatIndex,
                                    snap.dealComplete,
                                    snap.awaitingPrivacyHandoffForSeat,
                                    state.uiPrefs.aiPaceMs,
                                    snap.botHeldSeats
                                ) {
                                    val activeSeat = snap.seats.firstOrNull { it.seatIndex == snap.activeSeatIndex }
                                    val shouldAutoStep = activeSeat != null &&
                                        (activeSeat.isAi || activeSeat.seatIndex in snap.botHeldSeats)
                                    if (!snap.dealComplete && snap.awaitingPrivacyHandoffForSeat == null && shouldAutoStep) {
                                        delay(state.uiPrefs.aiPaceMs)
                                        viewModel.stepAiTurnIfNeeded()
                                    }
                                }

                                // Live Turn Timer countdown & auto-play on expiry (Issue #54).
                                // The displayed countdown and the expiry effect share one turn identity and one
                                // eligibility condition, so they always describe the same turn.
                                val timerConfig = snap.ruleset.turnTimer
                                val timerTurnEligible = isTurnTimerEligible(snap, state.seatConnections, state.roomState.disconnectedPeerIds)
                                val timerTurnActionCount = controller.currentActionCount()
                                var turnSecondsRemaining by remember(
                                    controller.matchId,
                                    snap.dealNumber,
                                    snap.activeSeatIndex,
                                    timerTurnActionCount,
                                    timerTurnEligible,
                                    timerConfig.secondsPerTurn
                                ) {
                                    mutableStateOf(
                                        if (timerTurnEligible) timerConfig.secondsPerTurn.coerceAtLeast(5) else null
                                    )
                                }
                                LaunchedEffect(
                                    controller.matchId,
                                    snap.dealNumber,
                                    snap.activeSeatIndex,
                                    timerTurnActionCount,
                                    timerTurnEligible,
                                    timerConfig.secondsPerTurn
                                ) {
                                    if (!timerTurnEligible) {
                                        turnSecondsRemaining = null
                                        return@LaunchedEffect
                                    }
                                    var remaining = timerConfig.secondsPerTurn.coerceAtLeast(5)
                                    turnSecondsRemaining = remaining
                                    while (remaining > 0) {
                                        delay(1000L)
                                        remaining -= 1
                                        turnSecondsRemaining = remaining
                                    }
                                    viewModel.triggerTurnTimeoutAutoPlay(
                                        expectedSeat = snap.activeSeatIndex,
                                        expectedDeal = snap.dealNumber,
                                        expectedActionCount = timerTurnActionCount
                                    )
                                }

                                // Poker Blind Escalation timer (Issue #54)
                                LaunchedEffect(controller.matchId, timerConfig.blindEscalationMinutes) {
                                    val mins = timerConfig.blindEscalationMinutes ?: return@LaunchedEffect
                                    if (mins <= 0) return@LaunchedEffect
                                    while (true) {
                                        delay(mins * 60_000L)
                                        viewModel.escalateBlindsIfDue()
                                    }
                                }

                                val seatSnapshots = remember(state.tableTick, controller.matchId, snap.playMode, effectiveLocale.code) {
                                    val here = if (snap.playMode != PlayMode.SPLIT_TABLE) emptyList() else {
                                        (state.seatConnections?.localSeats ?: snap.seats.filter { !it.isAi }.map { it.seatIndex }).sorted()
                                    }
                                    here.take(SeatConnectionPolicy.MAX_SPLIT_TABLE_SEATS).map { controller.snapshot(it, effectiveLocale.code) }
                                }

                                AdaptiveTableScreen(
                                    snapshot = snap,
                                    selectedCardIds = state.selectedCardIds,
                                    skin = activeSkin,
                                    learnerOverlay = effectiveOverlay,
                                    hapticsEnabled = state.uiPrefs.hapticsEnabled,
                                    soundEnabled = state.uiPrefs.soundEnabled,
                                    callouts = state.callouts.at(controller.matchId),
                                    coachHintBanner = liveCoachHint,
                                    validationMessage = state.tableValidationMessage,
                                    seatSnapshots = seatSnapshots,
                                    onOpenTutorial = { tableTutorialOpen = true },
                                    onToggleCardSelection = { card: Card -> viewModel.toggleCardSelection(card) },
                                    onPlaySelected = { viewModel.playSelectedCards() },
                                    onTriggerAction = { actionId -> viewModel.triggerTableAction(actionId) },
                                    onTriggerSeatAction = { seatIdx, actionId -> viewModel.triggerSeatAction(seatIdx, actionId) },
                                    onPlaySeatCard = { seatIdx, card -> viewModel.playSeatCard(seatIdx, card) },
                                    onConfirmPrivacyHandoff = { viewModel.confirmPassAndPlayHandoff() },
                                    onCycleSkin = {
                                        if (deckSupportedSkins.size > 1) {
                                            // A starting skin outside the cycle list (-1) moves to the list's first skin.
                                            val curIdx = deckSupportedSkins.indexOf(activeSkin)
                                            val nextSkin = deckSupportedSkins[(curIdx + 1) % deckSupportedSkins.size]
                                            activeSkin = nextSkin
                                            viewModel.setPreferredSkin(nextSkin)
                                        }
                                    },
                                    initialSortByRank = state.uiPrefs.sortHandByRank,
                                    onSortByRankChanged = { viewModel.setSortHandByRank(it) },
                                    aiPaceMs = state.uiPrefs.aiPaceMs,
                                    onSelectAiPaceMs = { viewModel.setAiPaceMs(it) },
                                    onUndoLastMove = { viewModel.undoLastMove() },
                                    // Turn codes carry a turn and nothing else.
                                    onEmitCallout = if ((state.activeSyncMode ?: snap.playMode).isAsyncTurnExchange) null
                                    else { callout -> viewModel.emitCallout(callout) },
                                    onDismissValidation = { viewModel.clearTableValidationMessage() },
                                    onExplainIllegalCard = { msg -> viewModel.showTableValidationMessage(msg) },
                                    customTitle = state.customGameNames[controller.preset.id],
                                    onPauseAndExit = { viewModel.requestLeaveTable() },
                                    turnSecondsRemaining = turnSecondsRemaining,
                                    turnTimerTotalSeconds = if (timerConfig.enabled) timerConfig.secondsPerTurn else null,
                                    onToggleAfkBot = if (!isSpectator && viewModel.canLeaveSeatToAi()) {
                                        { viewModel.toggleAfkBotTakeover() }
                                    } else null,
                                    onRequestSoloHint = if (snap.playMode == PlayMode.SOLO_AI) {
                                        { viewModel.requestSoloCoachHint() }
                                    } else null,
                                    onDismissSoloHint = { viewModel.dismissSoloCoachHint() },
                                    // In a live room only the host can move the shared table to another game.
                                    onOpenSwitchGame = if (!isSpectator && (!state.roomState.isActive || state.roomState.isHost)) {
                                        { showSwitchGamePicker = true }
                                    } else null,
                                    activeRuleProposals = state.roomState.activeRuleProposals,
                                    onProposeBetweenDealRule = { k, v -> viewModel.proposeBetweenDealRule(k, v) },
                                    onVoteBetweenDealRule = { pid, approve -> viewModel.voteBetweenDealRule(pid, approve) },
                                    disconnectedPeerIds = state.roomState.disconnectedPeerIds,
                                    onRequestResync = if (current.isNetworked) {
                                        { viewModel.requestMidGameResync() }
                                    } else null,
                                    isNetworked = current.isNetworked,
                                    onOpenSyncMethods = if (state.seatConnections != null) {
                                        { viewModel.checkSeatConnections(); showSeatConnectionsDialog = true }
                                    } else if (snap.playMode != PlayMode.SPLIT_TABLE) {
                                        { showSyncMethodDialog = true }
                                    } else null,
                                    onSendTurn = {
                                        if ((state.activeSyncMode ?: snap.playMode) == PlayMode.ULTRASONIC_AUDIO) {
                                            showUltrasonicTurnDialog = true
                                        } else {
                                            showSendTurnDialog = true
                                        }
                                    },
                                    onImportTurn = {
                                        if ((state.activeSyncMode ?: snap.playMode) == PlayMode.ULTRASONIC_AUDIO) {
                                            showUltrasonicTurnDialog = true
                                        } else {
                                            showImportTurnDialog = true
                                        }
                                    },
                                    pendingTurnSyncPrompt = state.pendingTurnSyncPrompt,
                                    activeSyncMode = state.activeSyncMode,
                                    connectionNotice = when (trouble) {
                                        TableTrouble.RECONNECTING -> GameplayLocalization.status("Reconnecting…", uiLoc)
                                        TableTrouble.LINK_LOST -> GameplayLocalization.app("tableLinkLost", uiLoc)
                                        TableTrouble.HOST_AWAY -> GameplayLocalization.status(MultiplayerSessionCoordinator.HOST_AWAY_MID_MATCH, uiLoc)
                                        TableTrouble.NOBODY_CONNECTED -> GameplayLocalization.app("othersNotConnected", uiLoc)
                                        null -> null
                                    },
                                    onConnectionNotice = when (trouble) {
                                        TableTrouble.LINK_LOST -> ({ viewModel.openJoinDialogForLostRoom() })
                                        TableTrouble.NOBODY_CONNECTED -> if (state.seatConnections != null) {
                                            ({ viewModel.checkSeatConnections(); showSeatConnectionsDialog = true })
                                        } else ({ showSyncMethodDialog = true })
                                        else -> null
                                    }
                                )
                            }
                        } }
                    }

                    // What happened with an invite, a join or a turn code, on whichever screen is open.
                    val notices = remember { SnackbarHostState() }
                    LaunchedEffect(state.pendingInviteNotice, state.showJoinDialog) {
                        // The join form shows its own progress and errors.
                        val notice = state.pendingInviteNotice?.takeIf { !state.showJoinDialog } ?: return@LaunchedEffect
                        notices.showSnackbar(GameplayLocalization.status(notice, uiLoc), withDismissAction = true, duration = SnackbarDuration.Long)
                        viewModel.clearInviteNotice(notice)
                    }
                    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                        SnackbarHost(notices)
                    }

                    // Post-Match 'Play Another Game (Keep Room)' Preset Picker (Issue #58)
                    if (showSwitchGamePicker) {
                        val loc = effectiveLocale.code
                        var query by remember { mutableStateOf("") }
                        val allPresets = remember(viewModel.registry) { viewModel.registry.allPresets() }
                        val filtered = remember(allPresets, query, loc) {
                            val q = query.trim()
                            if (q.isEmpty()) allPresets.take(20)
                            else allPresets.filter { p ->
                                val title = CatalogLocalizationRegistry.resolvePreset(p.id, loc)?.displayName ?: p.displayName
                                title.contains(q, ignoreCase = true) || p.id.contains(q, ignoreCase = true)
                            }.take(20)
                        }
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { showSwitchGamePicker = false },
                            title = { Text(GameplayLocalization.tableUi("switchGameKeepRoom", loc)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = query,
                                        onValueChange = { query = it },
                                        singleLine = true,
                                        label = {
                                            Text(
                                                GameplayLocalization.formatPattern(
                                                    appStrings.searchPlaceholder,
                                                    loc,
                                                    allPresets.size
                                                )
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    LazyColumn(
                                        modifier = Modifier.heightIn(max = 280.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(filtered, key = { it.id }) { preset ->
                                            val title = state.customGameNames[preset.id]
                                                ?: CatalogLocalizationRegistry.resolvePreset(preset.id, loc)?.displayName
                                                ?: preset.displayName
                                            OutlinedButton(
                                                onClick = {
                                                    showSwitchGamePicker = false
                                                    viewModel.switchGameKeepingRoom(preset)
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(title)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = {
                                TextButton(onClick = { showSwitchGamePicker = false }) { Text(appStrings.cancel) }
                            }
                        )
                    }

                    state.leavePrompt?.let { prompt ->
                        // The table can move on (say, to the lobby) while the question is up; then it's moot.
                        if ((state.screen as? AppScreen.ActiveTable)?.controller?.matchId == prompt.matchId) {
                            LeaveTableDialog(
                                prompt = prompt,
                                localeTag = effectiveLocale.code,
                                hostTransferTargets = remember(state.roomState) { viewModel.hostTransferTargets() },
                                onTransferHost = { peerId ->
                                    viewModel.dismissLeavePrompt()
                                    viewModel.transferHost(peerId)
                                },
                                onLeave = { viewModel.confirmLeaveTable() },
                                onStay = { viewModel.dismissLeavePrompt() }
                            )
                        }
                    }

                    state.pendingPauseEviction?.let {
                        val oldest = state.pausedMatches.minByOrNull { it.savedAtEpochMs }
                        val loc = effectiveLocale.code
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { viewModel.cancelPauseEviction() },
                            title = { Text(GameplayLocalization.ui("savedLimitTitleFormat", loc, AppViewModel.MAX_PAUSED_MATCHES)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(GameplayLocalization.ui("savedLimitBody", loc))
                                    for (saved in state.pausedMatches.sortedBy { it.savedAtEpochMs }.take(5)) {
                                        val title = GameBuilder.savedName(saved.presetId, saved.rulesetCode)
                                            ?: state.customGameNames[saved.presetId]
                                            ?: CatalogLocalizationRegistry.resolvePreset(saved.presetId, loc)?.displayName
                                            ?: viewModel.registry.getPreset(saved.presetId)?.displayName
                                            ?: saved.presetId
                                        val modeTag = if (saved.playMode != PlayMode.SOLO_AI) {
                                            GameplayLocalization.ui("multiplayer", loc)
                                        } else {
                                            GameplayLocalization.ui("soloTable", loc)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.confirmPauseWithEviction(saved.matchId) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(GameplayLocalization.ui("replaceMatchFormat", loc, title, modeTag, saved.dealNumber))
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                if (oldest != null) {
                                    Button(onClick = { viewModel.confirmPauseWithEviction(oldest.matchId) }) {
                                        Text(GameplayLocalization.ui("replaceOldest", loc))
                                    }
                                }
                            },
                            dismissButton = {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { viewModel.confirmPauseWithEviction(null) }) {
                                        Text(GameplayLocalization.ui("exitWithoutSaving", loc))
                                    }
                                    TextButton(onClick = { viewModel.cancelPauseEviction() }) {
                                        Text(appStrings.cancel)
                                    }
                                }
                            }
                        )
                    }

                    if (state.showLanguageDialog) {
                        LanguagePickerDialog(
                            selectedPreferenceTag = state.uiPrefs.languageTag,
                            detectedSystemLocale = state.detectedSystemLocale,
                            onSelectLanguageTag = { viewModel.setLanguageTag(it) },
                            onDismiss = { viewModel.dismissLanguageDialog() }
                        )
                    }

                    if (showGlobalJoinQrScanner) {
                        QrScannerDialog(
                            title = GameplayLocalization.ui("scanQrTitle", effectiveLocale.code),
                            subtitle = GameplayLocalization.ui("scanQrInviteSubtitle", effectiveLocale.code),
                            localeTag = effectiveLocale.code,
                            onCodeScanned = { code ->
                                showGlobalJoinQrScanner = false
                                handleRawPayloadWithPermission(code, state.joinAsSpectator)
                            },
                            onDismiss = { showGlobalJoinQrScanner = false }
                        )
                    }

                    if (state.showJoinDialog) {
                        val strings = LocalAppStrings.current
                        val loc = effectiveLocale.code
                        val dialogChannels = joinableChannels(state.radios)
                        val joining = state.joiningAttempt != null
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { viewModel.dismissJoinDialog() },
                            title = { Text(strings.joinP2pLobby) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = strings.joinPrompt,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(dialogChannels) { kind ->
                                            val kindLabel = when (kind) {
                                                TransportChannelKind.LOCAL_LAN -> strings.sameWifi
                                                TransportChannelKind.OFFLINE_NEARBY -> strings.nearbyOffline
                                                TransportChannelKind.INTERNET_WEBRTC -> strings.internetRooms
                                                TransportChannelKind.BLUETOOTH -> GameplayLocalization.playModeLabel(PlayMode.BLUETOOTH_P2P.name, loc)
                                                TransportChannelKind.USB_DIRECT -> GameplayLocalization.app("usbCable", uiLoc)
                                                else -> GameplayLocalization.playModeLabel(viewModel.playModeFor(kind).name, uiLoc)
                                            }
                                            FilterChip(
                                                selected = state.joinTransportKind == kind,
                                                onClick = { viewModel.selectJoinTransport(kind) },
                                                label = { Text(kindLabel) }
                                            )
                                        }
                                        item(key = "dialog-spectator") {
                                            FilterChip(
                                                selected = state.joinAsSpectator,
                                                onClick = { viewModel.setJoinAsSpectator(!state.joinAsSpectator) },
                                                label = { Text(GameplayLocalization.ui("joinAsSpectator", loc)) }
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = state.joinInput,
                                        onValueChange = { viewModel.updateJoinInput(it) },
                                        label = { Text(GameplayLocalization.ui("roomCodeFieldLabel", loc)) },
                                        enabled = !joining,
                                        isError = state.joinError != null,
                                        supportingText = {
                                            Text(
                                                if (joining) GameplayLocalization.party("connecting", loc)
                                                else state.joinError?.let { GameplayLocalization.status(it, uiLoc) } ?: GameplayLocalization.app("roomCodeIpPortMcgj2", uiLoc)
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        FilledTonalButton(
                                            onClick = { showGlobalJoinQrScanner = true },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(AppIcons.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("QR")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.dismissJoinDialog()
                                                nfcInitialTab = 1
                                                showNfcDialog = true
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("NFC") }
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.dismissJoinDialog()
                                                showUltrasonicJoinDialog = true
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text(GameplayLocalization.app("audio", uiLoc)) }
                                    }
                                }
                            },
                            confirmButton = {
                                Button(onClick = submitJoinWithPermission, enabled = !joining) {
                                    Text(if (state.joinAsSpectator) GameplayLocalization.ui("spectateButton", loc) else strings.connect)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { viewModel.dismissJoinDialog() }) { Text(strings.cancel) }
                            }
                        )
                    }

                    // Mixed table: each Player's own connection, switchable at a fair point
                    val seatConnectionsView = state.seatConnections
                    val seatConnectionsTable = state.screen as? AppScreen.ActiveTable
                    if (showSeatConnectionsDialog && seatConnectionsView != null && seatConnectionsTable != null) {
                        SeatConnectionsDialog(
                            view = seatConnectionsView,
                            seats = seatConnectionsTable.controller.seats,
                            safetyCodes = state.safetyCodes,
                            isHub = state.roomState.isHost,
                            onRequestSwitch = { seatIdx, kind -> viewModel.requestSeatConnectionSwitch(seatIdx, kind) },
                            botHeldSeats = seatConnectionsTable.controller.botHeldSeats.toSet(),
                            onLetAiHold = { seatIdx, holding -> viewModel.letAiHoldSeat(seatIdx, holding) },
                            onRetryFailed = { viewModel.retryFailedSeatConnections() },
                            onReleaseSeat = { seatIdx -> viewModel.releaseMixedSeat(seatIdx) },
                            onOpenSendTurn = {
                                showSeatConnectionsDialog = false
                                showSendTurnDialog = true
                            },
                            onOpenImportTurn = {
                                showSeatConnectionsDialog = false
                                showImportTurnDialog = true
                            },
                            onDismiss = { showSeatConnectionsDialog = false }
                        )
                    } else if (showSeatConnectionsDialog) {
                        showSeatConnectionsDialog = false
                    }

                    // Mid-match Live Sync Method & Turn-Transfer Switcher
                    if (showSyncMethodDialog) {
                        MatchSyncMethodDialog(
                            uiState = state,
                            viewModel = viewModel,
                            onOpenWebHostDialog = {
                                showSyncMethodDialog = false
                                showWebHostDialog = true
                            },
                            onOpenSmsSend = {
                                showSyncMethodDialog = false
                                showSendTurnDialog = true
                            },
                            onOpenSmsImport = {
                                showSyncMethodDialog = false
                                showImportTurnDialog = true
                            },
                            onOpenNfc = {
                                showSyncMethodDialog = false
                                nfcInitialTab = 0
                                showNfcDialog = true
                            },
                            onOpenUltrasonicTurn = {
                                showSyncMethodDialog = false
                                showUltrasonicTurnDialog = true
                            },
                            onOpenQrTurnSend = {
                                showSyncMethodDialog = false
                                showQrTurnDisplayDialog = true
                            },
                            onOpenQrTurnScan = {
                                showSyncMethodDialog = false
                                showQrTurnScanDialog = true
                            },
                            onDismiss = { showSyncMethodDialog = false }
                        )
                    }

                    // Local Wi-Fi Browser Host Dialog
                    if (showWebHostDialog) {
                        LocalWebHostDialog(
                            uiState = state,
                            onStart = startWebHostWithPermission,
                            onStop = { viewModel.stopLocalWebHost(applicationContext) },
                            onSetKeepOfflineWebBuild = { viewModel.setKeepOfflineWebBuild(it) },
                            onDismiss = { showWebHostDialog = false }
                        )
                    }

                    // Send Async Turn Dialog (SMS / MMS / Messenger / QR / NFC / Audio)
                    if (showSendTurnDialog) {
                        val activeTable = state.screen as? AppScreen.ActiveTable
                        if (activeTable != null) {
                            val localSeat = viewModel.localSeatIndexFor(activeTable.controller)
                            val snap = activeTable.controller.snapshot(defaultViewerSeat = localSeat, localeTag = effectiveLocale.code)
                            val turnCode = remember(state.tableTick) { viewModel.exportCurrentTurnCode().orEmpty() }
                            val shareText = remember(state.tableTick) { viewModel.exportCurrentTurnShareMessage().orEmpty() }
                            SendTurnMessageDialog(
                                snapshot = snap,
                                shareMessage = shareText,
                                turnCode = turnCode,
                                onOpenQrTurn = {
                                    showSendTurnDialog = false
                                    showQrTurnDisplayDialog = true
                                },
                                onOpenNfcTurn = {
                                    showSendTurnDialog = false
                                    nfcInitialTab = 0
                                    showNfcDialog = true
                                },
                                onOpenUltrasonicTurn = {
                                    showSendTurnDialog = false
                                    showUltrasonicTurnDialog = true
                                },
                                onDismiss = {
                                    showSendTurnDialog = false
                                    viewModel.dismissTurnSyncPrompt()
                                }
                            )
                        } else {
                            showSendTurnDialog = false
                        }
                    }

                    // Import Async Turn / Invite Dialog
                    if (showImportTurnDialog) {
                        ImportTurnMessageDialog(
                            onImportRaw = { raw, report ->
                                // A pasted invite that needs discovery permissions goes through the same
                                // permission prompt as a scanned one; turn codes import without a prompt.
                                // The form stays open (text kept) until the prompt and the import finish.
                                val invite = JoinInviteCodec.extractCode(raw)?.let { runCatching { JoinInviteCodec.decode(it) }.getOrNull() }
                                val perms = invite?.let { AppPermissions.requiredPermissionsForJoinInvite(it, radios = state.radios) }.orEmpty()
                                if (perms.isNotEmpty() && !AppPermissions.hasAllPermissions(this@MainActivity, perms)) {
                                    permissionGate.runWithPermissions(
                                        permissions = perms,
                                        onDenied = { missing ->
                                            report(AppViewModel.RawImportResult.Rejected(
                                                GameplayLocalization.app("permissionIsRequiredToJoinFormat", uiLoc, AppPermissions.describeMissingPermissions(missing, uiLoc))
                                            ))
                                        },
                                        onGranted = {
                                            viewModel.clearPermissionNotice()
                                            report(viewModel.importRawPayload(raw))
                                        }
                                    )
                                } else {
                                    report(viewModel.importRawPayload(raw))
                                }
                            },
                            onScanQr = {
                                showImportTurnDialog = false
                                showQrTurnScanDialog = true
                            },
                            onDismiss = { showImportTurnDialog = false }
                        )
                    }

                    // NFC HCE / Tag Join & Turn Transfer Dialog
                    if (showNfcDialog) {
                        val isActiveTable = state.screen is AppScreen.ActiveTable
                        val outboundUri = remember(state.screen, state.tableTick, state.roomState, state.webHostUrl) {
                            if (isActiveTable && (state.activeSyncMode?.isAsyncTurnExchange == true || !state.roomState.isActive)) {
                                viewModel.exportCurrentTurnCode()?.let { MessageTurnCodec.buildDeepLink(it) }
                                    ?: viewModel.buildJoinInviteDeepLink()
                            } else {
                                viewModel.buildJoinInviteDeepLink()
                            }
                        }
                        NfcJoinDialog(
                            title = if (isActiveTable) GameplayLocalization.app("nfcTapTurnHandoff", uiLoc) else GameplayLocalization.app("nfcTapToJoin", uiLoc),
                            outboundPayloadUri = outboundUri,
                            initialTab = nfcInitialTab,
                            onPayloadReceived = { raw ->
                                showNfcDialog = false
                                handleRawPayloadWithPermission(raw, state.joinAsSpectator)
                            },
                            onDismiss = { showNfcDialog = false }
                        )
                    }

                    // Ultrasonic / Audible / Phone-Call Join Dialog
                    if (showUltrasonicJoinDialog) {
                        val outboundInvite = remember(state.screen, state.roomState, state.webHostUrl, state.activeLanHostDisplay, state.usbDirectIp) {
                            viewModel.buildJoinInviteForCurrentLobby()
                        }
                        UltrasonicJoinDialog(
                            outboundInvite = outboundInvite,
                            onInviteReceived = { invite ->
                                showUltrasonicJoinDialog = false
                                // Keep the Join dialog's Spectate choice, as the QR and NFC paths do.
                                val asSpectator = state.joinAsSpectator
                                val perms = AppPermissions.requiredPermissionsForJoinInvite(invite, radios = state.radios)
                                permissionGate.runWithPermissions(
                                    permissions = perms,
                                    onDenied = { missing ->
                                        val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                                        viewModel.showPermissionNotice(GameplayLocalization.app("permissionIsRequiredToJoinFormat", uiLoc, desc))
                                    },
                                    onGranted = {
                                        viewModel.clearPermissionNotice()
                                        viewModel.applyJoinInvite(invite, asSpectator = asSpectator)
                                    }
                                )
                            },
                            onDismiss = { showUltrasonicJoinDialog = false }
                        )
                    }

                    // Ultrasonic / Audible / Phone-Call Turn Sync Dialog
                    if (showUltrasonicTurnDialog) {
                        val outboundBytes = remember(state.tableTick) {
                            viewModel.exportCurrentTurnCompressedBytes()
                        }
                        UltrasonicTurnDialog(
                            outboundTurnBytes = outboundBytes,
                            onTurnBytesReceived = { bytes ->
                                showUltrasonicTurnDialog = false
                                viewModel.importTurnCompressedBytes(bytes, targetMode = PlayMode.ULTRASONIC_AUDIO)
                            },
                            onDismiss = {
                                showUltrasonicTurnDialog = false
                                viewModel.dismissTurnSyncPrompt()
                            }
                        )
                    }

                    // QR Code Turn Transfer Display Dialog
                    if (showQrTurnDisplayDialog) {
                        val qrTurnPayload = remember(state.tableTick) {
                            viewModel.exportCurrentTurnCode()?.let { MessageTurnCodec.buildDeepLink(it) }.orEmpty()
                        }
                        QrCodeDisplayDialog(
                            title = GameplayLocalization.app("turnSyncQrCode", uiLoc),
                            subtitle = GameplayLocalization.app("haveYourOpponentScanThisQr", uiLoc),
                            payload = qrTurnPayload,
                            onScanAnother = {
                                showQrTurnDisplayDialog = false
                                showQrTurnScanDialog = true
                            },
                            onDismiss = {
                                showQrTurnDisplayDialog = false
                                viewModel.dismissTurnSyncPrompt()
                            }
                        )
                    }

                    // QR Code Turn / Invite Scanner Dialog
                    if (showQrTurnScanDialog) {
                        QrScannerDialog(
                            title = GameplayLocalization.app("scanTurnOrInviteQr", uiLoc),
                            subtitle = GameplayLocalization.app("scanATurnCodeMcgt3", uiLoc),
                            localeTag = effectiveLocale.code,
                            onCodeScanned = { code ->
                                showQrTurnScanDialog = false
                                handleRawPayloadWithPermission(code, state.joinAsSpectator)
                            },
                            onDismiss = { showQrTurnScanDialog = false }
                        )
                    }

                    val pendingTurnPayload = pendingExternalTurnConfirm.value
                    if (pendingTurnPayload != null) {
                        val previewPacket = remember(pendingTurnPayload) {
                            embeddedTurnCode(pendingTurnPayload)?.let { code ->
                                runCatching { MessageTurnCodec.decode(code) }.getOrNull()
                            }
                        }
                        // The sender's name is whatever they typed, and a valid signature only proves
                        // the key inside the packet signed it. Say only what the device can vouch for.
                        val claimedName = previewPacket?.senderName?.ifBlank { null }?.let { "\"${it.take(24)}\"" } ?: GameplayLocalization.app("theSender", uiLoc)
                        val signatureNote = when (previewPacket?.let { viewModel.externalTurnSigner(it) }) {
                            null -> GameplayLocalization.app("thisLinksTurnCouldntBe", uiLoc)
                            ExternalTurnSigner.KNOWN_KEY -> GameplayLocalization.app("signedByTheSameKey", uiLoc)
                            ExternalTurnSigner.FIRST_CONTACT -> GameplayLocalization.app("thisDeviceHasntSeenThisFormat", uiLoc, claimedName)
                            ExternalTurnSigner.CHANGED_KEY -> GameplayLocalization.app("signedByADifferentKey", uiLoc)
                            ExternalTurnSigner.UNSIGNED -> GameplayLocalization.app("thisTurnIsntSignedSo", uiLoc)
                            ExternalTurnSigner.BAD_SIGNATURE -> GameplayLocalization.app("thisTurnsSignatureDoesntCheck", uiLoc)
                        }
                        AlertDialog(
                            onDismissRequest = { setPendingExternalTurn(null) },
                            title = { Text(GameplayLocalization.app("importExternalTurn", uiLoc)) },
                            text = {
                                Text(
                                    buildString {
                                        append(GameplayLocalization.app("anExternalLinkWantsTo", uiLoc))
                                        append("\n\n")
                                        if (previewPacket != null) {
                                            append(GameplayLocalization.app("matchDealFormat", uiLoc, previewPacket.matchId, previewPacket.dealNumber))
                                            append("\n")
                                        }
                                        append(signatureNote)
                                    }
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        val payloadToImport = pendingTurnPayload
                                        val stillApplies = viewModel.pendingExternalTurnStillApplies()
                                        setPendingExternalTurn(null)
                                        if (stillApplies) {
                                            handleRawPayloadWithPermission(payloadToImport, false)
                                        } else {
                                            externalTurnRefused.value = true
                                        }
                                    }
                                ) {
                                    Text(GameplayLocalization.app("importTurn", uiLoc))
                                }
                            },
                            dismissButton = {
                                OutlinedButton(onClick = { setPendingExternalTurn(null) }) {
                                    Text(GameplayLocalization.ui("cancel", uiLoc))
                                }
                            }
                        )
                    }

                    if (pendingUsbHostConfirm.value) {
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { pendingUsbHostConfirm.value = false },
                            title = { Text(GameplayLocalization.app("usbDirectLinkDetected", uiLoc)) },
                            text = {
                                Text(GameplayLocalization.app("startHostingALocalUsb", uiLoc))
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        pendingUsbHostConfirm.value = false
                                        viewModel.startUsbDirectHost()
                                    }
                                ) {
                                    Text(GameplayLocalization.app("startUsbHost", uiLoc))
                                }
                            },
                            dismissButton = {
                                OutlinedButton(onClick = { pendingUsbHostConfirm.value = false }) {
                                    Text(GameplayLocalization.ui("cancel", uiLoc))
                                }
                            }
                        )
                    }

                    // A Player's turn code is signed by a new key (restored or reinstalled app): ask first.
                    state.pendingKeyChange?.let { change ->
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { viewModel.declinePendingKeyChange() },
                            title = { Text(GameplayLocalization.app("hasANewKeyFormat", uiLoc, change.displayName)) },
                            text = {
                                Text(
                                    GameplayLocalization.app("thisTurnCodeIsSignedFormat", uiLoc, change.displayName, change.displayName, change.newKeyCode)
                                )
                            },
                            confirmButton = {
                                Button(onClick = { viewModel.acceptPendingKeyChange() }) { Text(GameplayLocalization.app("itMatchesAccept", uiLoc)) }
                            },
                            dismissButton = {
                                OutlinedButton(onClick = { viewModel.declinePendingKeyChange() }) { Text(GameplayLocalization.app("decline", uiLoc)) }
                            }
                        )
                    }

                    if (externalTurnRefused.value) {
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { externalTurnRefused.value = false },
                            title = { Text(GameplayLocalization.app("turnNotImported", uiLoc)) },
                            text = {
                                Text(GameplayLocalization.app("aDifferentTableOpenedWhile", uiLoc))
                            },
                            confirmButton = {
                                Button(onClick = { externalTurnRefused.value = false }) { Text("OK") }
                            }
                        )
                    }

                    val activeStorageNotice = state.storageNotice
                    if (activeStorageNotice != null) {
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { viewModel.clearStorageNotice() },
                            title = { Text(GameplayLocalization.app("couldNotSave", uiLoc)) },
                            text = { Text(GameplayLocalization.status(activeStorageNotice, uiLoc)) },
                            confirmButton = {
                                Button(onClick = { viewModel.clearStorageNotice() }) {
                                    Text("OK")
                                }
                            }
                        )
                    }

                    val activeRestoreError = state.pausedMatchRestoreError
                    if (activeRestoreError != null && !(state.screen == AppScreen.Home && state.activeTab == HomeTab.PLAY)) {
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { viewModel.clearPausedMatchRestoreError() },
                            title = { Text(GameplayLocalization.app("couldNotResumeMatch", uiLoc)) },
                            text = { Text(GameplayLocalization.status(activeRestoreError, uiLoc)) },
                            confirmButton = {
                                Button(onClick = { viewModel.clearPausedMatchRestoreError() }) {
                                    Text("OK")
                                }
                            }
                        )
                    }

                    val activePermissionNotice = state.permissionNotice
                    if (activePermissionNotice != null && !(state.screen == AppScreen.Home && state.activeTab == HomeTab.LOBBIES)) {
                        AlertDialog(
                            modifier = Modifier.keyboardFocusRing(),
                            onDismissRequest = { viewModel.clearPermissionNotice() },
                            title = { Text(GameplayLocalization.app("permissionRequired", uiLoc)) },
                            text = { Text(GameplayLocalization.status(activePermissionNotice, uiLoc)) },
                            confirmButton = {
                                Button(onClick = { viewModel.clearPermissionNotice() }) {
                                    Text("OK")
                                }
                            }
                        )
                    }
                  }
                }
            }
        }
    }

    /**
     * Shown when the encrypted identity cannot be read at startup (for example, while the Keystore is
     * temporarily unavailable). The secrets file is left untouched unless the player explicitly chooses
     * to start over with a new identity key.
     */
    private fun showIdentityRecoveryScreen(error: Throwable?) {
        // The language setting is stored with the data that could not be read, so follow the device.
        val uiLoc = java.util.Locale.getDefault().toLanguageTag()
        val detail = error?.message?.takeIf { it.isNotBlank() } ?: GameplayLocalization.app("unknownError", uiLoc)
        setContent {
            CardGamesTheme {
                var confirmReset by remember { mutableStateOf(false) }
                var resetError by remember { mutableStateOf<String?>(null) }
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(GameplayLocalization.app("yourIdentityKeyCouldNot", uiLoc), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            GameplayLocalization.app("theAppCouldNotReadFormat", uiLoc, detail)
                        )
                        Button(onClick = { recreate() }) { Text(GameplayLocalization.app("tryAgain", uiLoc)) }
                        OutlinedButton(onClick = { confirmReset = true }) { Text(GameplayLocalization.app("startOverWithANew", uiLoc)) }
                        resetError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
                if (confirmReset) {
                    AlertDialog(
                        modifier = Modifier.keyboardFocusRing(),
                        onDismissRequest = { confirmReset = false },
                        title = { Text(GameplayLocalization.app("replaceIdentityKey", uiLoc)) },
                        text = {
                            Text(GameplayLocalization.app("theUnreadableIdentityKeyWill", uiLoc))
                        },
                        confirmButton = {
                            Button(onClick = {
                                confirmReset = false
                                val reset = runCatching {
                                    LocalPersistenceRepository(applicationContext).discardUnreadableSecrets()
                                }
                                if (reset.isSuccess) {
                                    recreate()
                                } else {
                                    resetError = GameplayLocalization.app("couldNotDeleteTheUnreadableFormat", uiLoc, reset.exceptionOrNull()?.message)
                                }
                            }) { Text(GameplayLocalization.app("replaceKey", uiLoc)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmReset = false }) { Text(GameplayLocalization.ui("cancel", uiLoc)) }
                        }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::viewModel.isInitialized) {
            viewModel.refreshAvailableRadios()
            backgroundTable.onShown()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::viewModel.isInitialized) {
            viewModel.autoSaveActiveMatchIfNeeded()
            // Turning the phone replaces this screen at once.
            if (!isChangingConfigurations && !isFinishing) backgroundTable.onHidden()
        }
    }

    override fun onDestroy() {
        if (::backgroundTable.isInitialized) backgroundTable.onShown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::viewModel.isInitialized) {
            syncSystemLocale(newConfig)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    /**
     * A payload from outside the app (deep link, NFC tag, shared text). A turn can open or replace a
     * Match, so one waits for the user's say-so, whether it comes as a turn code or inside a join invite.
     */
    private fun setPendingExternalTurn(raw: String?) {
        pendingExternalTurnConfirm.value = raw
        viewModel.pendingExternalTurn = raw
    }

    private fun queueExternalPayload(raw: String) {
        // Gate only what really carries a turn, so the prompt never stands in for joining a room.
        if (embeddedTurnCode(raw) != null) {
            setPendingExternalTurn(raw)
        } else {
            pendingExternalPayload.value = raw
        }
    }

    /** The turn code [raw] would import: a turn code or link itself, or the one a join invite carries. */
    private fun embeddedTurnCode(raw: String): String? {
        // Classify the text the import will see: the join fallback trims it, and padding could
        // otherwise push a turn past the classifier's length limit and around this prompt.
        val text = raw.trim()
        // The import refuses anything longer, so never offer to import it.
        if (text.length > AppViewModel.MAX_INCOMING_PAYLOAD_CHARS) return null
        val code = if (MessageTurnCodec.extractCode(text) != null) {
            text
        } else {
            if (JoinInviteCodec.extractCode(text) == null) return null
            runCatching { JoinInviteCodec.decode(text).turnCode }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        }
        // Only a turn that decodes gets the prompt; a damaged one can't be imported anyway.
        return code.takeIf { runCatching { MessageTurnCodec.decode(it) }.isSuccess }
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null || !::viewModel.isInitialized) return
        if (intent.getBooleanExtra(EXTRA_INTENT_CONSUMED, false)) return
        // 1. NFC NDEF tag launch
        NfcJoinManager.extractPayloadFromIntent(intent)?.let { nfcPayload ->
            intent.putExtra(EXTRA_INTENT_CONSUMED, true)
            queueExternalPayload(nfcPayload)
            return
        }
        // 2. Shared text from SMS / WhatsApp / Messenger (`ACTION_SEND`)
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { sharedText ->
                intent.putExtra(EXTRA_INTENT_CONSUMED, true)
                queueExternalPayload(sharedText)
                return
            }
        }
        // 3. Direct USB Accessory attached — verify a genuine attached accessory matching
        //    usb_accessory_filter.xml AND require explicit user confirmation before binding a TCP socket (S01).
        if (intent.action == "android.hardware.usb.action.USB_ACCESSORY_ATTACHED") {
            intent.putExtra(EXTRA_INTENT_CONSUMED, true)
            val accessory = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(android.hardware.usb.UsbManager.EXTRA_ACCESSORY, android.hardware.usb.UsbAccessory::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(android.hardware.usb.UsbManager.EXTRA_ACCESSORY)
            }
            val usbManager = getSystemService(android.hardware.usb.UsbManager::class.java)
            val attached = usbManager?.accessoryList
            val matchesFilter = accessory != null &&
                accessory.manufacturer == USB_ACCESSORY_MANUFACTURER &&
                accessory.model == USB_ACCESSORY_MODEL &&
                attached != null &&
                attached.any { it == accessory }
            if (matchesFilter) {
                pendingUsbHostConfirm.value = true
            }
            return
        }
        // 4. Deep link (`mcg://join?...` or `mcg://turn?...`).
        intent.data?.toString()?.takeIf { it.isNotBlank() }?.let { uri ->
            intent.putExtra(EXTRA_INTENT_CONSUMED, true)
            queueExternalPayload(uri)
        }
    }

    private fun syncSystemLocale(config: Configuration) {
        val deviceLocale = if (!config.locales.isEmpty) config.locales[0] else java.util.Locale.getDefault()
        viewModel.updateSystemLocale(deviceLocale.toLanguageTag())
    }

    private fun launchShareSheet(text: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val title = GameplayLocalization.ui("shareTableInvite", viewModel.uiState.value.effectiveLocale.code)
        startActivity(Intent.createChooser(shareIntent, title))
    }
}

/** Keeps what [content] remembers under [key] while it is off screen. A null [key] keeps nothing. */
@Composable
private fun KeepPlace(places: SaveableStateHolder, key: String?, content: @Composable () -> Unit) {
    if (key == null) content() else places.SaveableStateProvider(key, content)
}
