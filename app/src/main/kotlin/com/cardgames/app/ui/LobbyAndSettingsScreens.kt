package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.data.UiPreferences
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.MultiplayerRoomState
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.lobbyPlayModes
import com.cardgames.app.network.safetyCodesToCompare
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.ProjectLinks
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.PausedMatchSnapshot
import com.cardgames.core.storage.WorldExplorerCalculator

/**
 * Multi-Mode Lobby Staging Screen (Issues #6, #7, #15, #16, #52, #53, #54, #60, #61):
 * Supports Solo vs AI, Pass-and-Play, Same-Device Split-Table (2 on phones, 2-4 on tablets),
 * Offline Nearby Connections, LAN NSD+TCP, and Internet WebRTC with interactive ready checks,
 * guest seat claiming, live rules preview, turn timers, blind escalation, custom SVG suit pickers,
 * and in-app QR import.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LobbySetupScreen(
    preset: PresetMetadata,
    initialRuleset: Ruleset,
    localProfile: PlayerProfile,
    initialPlayMode: PlayMode? = null,
    initialSeatCount: Int? = null,
    isFavorite: Boolean = false,
    customName: String? = null,
    pausedMatchesForPreset: List<PausedMatchSnapshot> = emptyList(),
    onResumePausedMatch: (PausedMatchSnapshot) -> Unit = {},
    roomState: MultiplayerRoomState = MultiplayerRoomState(),
    safetyCodes: Map<String, String> = emptyMap(),
    onHostP2pRoom: (Ruleset, PlayMode, Int, Boolean) -> Unit = { _, _, _, _ -> },
    onLeaveP2pRoom: () -> Unit = {},
    /** Players the Host can hand the lobby to, as peer ID to name (empty hides the control). */
    hostTransferTargets: Map<String, String> = emptyMap(),
    onTransferHost: (String) -> Unit = {},
    onShareInviteText: (String) -> Unit = {},
    onSwitchPreset: ((String) -> Unit)? = null,
    onToggleFavorite: () -> Unit = {},
    onSetCustomName: (String?) -> Unit = {},
    onOpenGlossary: (() -> Unit)? = null,
    onBack: () -> Unit,
    onOpenTutorial: (PresetMetadata, Ruleset) -> Unit = { _, _ -> },
    onSaveCustomRuleset: (Ruleset) -> Unit,
    onStartMatch: (Ruleset, PlayMode, List<Seat>) -> Unit,
    isExpandedWidth: Boolean = false,
    preferredSkin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC,
    initialAiTier: Int = 6,
    onAiTierChanged: (Int) -> Unit = {},
    onToggleReady: () -> Unit = {},
    onClaimSeat: (Int) -> Unit = {},
    onBroadcastPreview: (String, Ruleset, Int) -> Unit = { _, _, _ -> },
    onSeatCountChanged: (Int) -> Unit = {},
    webHostRunning: Boolean = false,
    webHostUrl: String = "",
    webHostPlayers: Map<Int, String> = emptyMap(),
    offlineWebBuild: com.cardgames.app.network.OfflineWebBuildStatus = com.cardgames.app.network.OfflineWebBuildStatus(),
    onSetKeepOfflineWebBuild: (Boolean) -> Unit = {},
    usbDirectStatus: String = "",
    activeLanHostDisplay: String = "",
    onStartWebHost: () -> Unit = {},
    onStopWebHost: () -> Unit = {},
    onOpenNfcInvite: () -> Unit = {},
    onOpenUltrasonicInvite: () -> Unit = {},
    onOpenImportTurn: () -> Unit = {},
    onBuildInviteDeepLink: (() -> String)? = null,
    /** The room's link for people without the app; null when a browser can't join it. */
    webInviteLink: String? = null,
    /** Connections each human Seat can use when Players pick their own (empty hides the option). */
    seatConnectionChoices: List<com.cardgames.core.multiplayer.ConnectionKind> = emptyList(),
    /** Starts a table where each Player has their own connection; returns why it can't start. */
    onStartMixedMatch: ((Ruleset, List<Seat>, Map<Int, com.cardgames.core.multiplayer.ConnectionKind>) -> String?)? = null
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val radios = LocalRadiosAvailable.current
    val supportedModes = remember(preset.id, radios) { preset.allSupportedPlayModes().offeredOnThisDevice(radios) }
    val allModes = remember(supportedModes, roomState.isActive, roomState.isHost, roomState.transportKind) {
        lobbyPlayModes(roomState, supportedModes)
    }
    val basePresetName = remember(preset.id, activeLocale.code) {
        com.cardgames.core.catalog.CatalogLocalizationRegistry.resolvePreset(preset.id, activeLocale.code)?.displayName
            ?: preset.displayName
    }
    val ownGame = GameBuilder.isBuilt(preset.id)
    var ruleset by remember(initialRuleset) { mutableStateOf(initialRuleset) }
    val localizedPresetName = if (ownGame) GameBuilder.gameName(preset, ruleset, activeLocale.code) else customName?.takeIf { it.isNotBlank() } ?: basePresetName
    var pickedPlayMode by remember(preset, initialPlayMode) {
        mutableStateOf(
            when {
                initialPlayMode != null && initialPlayMode in supportedModes -> initialPlayMode
                PlayMode.SOLO_AI in supportedModes -> PlayMode.SOLO_AI
                else -> supportedModes.first()
            }
        )
    }
    // An open room decides the mode however the lobby was reached; the pick returns once the room is closed.
    val selectedPlayMode = pickedPlayMode.takeIf { it in allModes } ?: allModes.first()
    val maxSeatsForMode = remember(preset, selectedPlayMode, isExpandedWidth) {
        if (selectedPlayMode == PlayMode.SPLIT_TABLE) {
            minOf(preset.maxPlayers, if (isExpandedWidth) 4 else 2).coerceAtLeast(preset.minPlayers)
        } else {
            preset.maxPlayers
        }
    }
    var seatCount by remember(preset, initialSeatCount) {
        mutableStateOf(
            initialSeatCount?.coerceIn(preset.minPlayers, maxSeatsForMode)
                ?: preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
        )
    }
    LaunchedEffect(maxSeatsForMode) {
        if (seatCount > maxSeatsForMode) seatCount = maxSeatsForMode
    }
    LaunchedEffect(seatCount) {
        onSeatCountChanged(seatCount)
    }
    LaunchedEffect(roomState.isActive, roomState.isHost, preset.id, ruleset, seatCount) {
        if (roomState.isActive && roomState.isHost) {
            onBroadcastPreview(preset.id, ruleset, seatCount)
        }
    }
    var aiTier by remember(initialAiTier) { mutableStateOf(initialAiTier.coerceIn(1, 10)) }
    var seatIsAiOverrides by remember(preset.id, selectedPlayMode) {
        mutableStateOf<Map<Int, Boolean>>(emptyMap())
    }
    var humanSeatNames by remember(preset.id, localProfile.displayName) {
        mutableStateOf(
            mapOf(0 to BotIdentityCatalog.sanitizeHumanName(localProfile.displayName, "Player 1"))
        )
    }
    var botSeatNames by remember(preset.id) {
        val generated = BotIdentityCatalog.generateBotNames(preset.maxPlayers.coerceAtLeast(8))
        mutableStateOf(generated.mapIndexed { i, n -> (i + 1) to n }.toMap())
    }
    var perPlayerConnections by remember(preset.id) { mutableStateOf(false) }
    var seatKinds by remember(preset.id) { mutableStateOf<Map<Int, com.cardgames.core.multiplayer.ConnectionKind>>(emptyMap()) }
    var mixedStartError by remember(preset.id) { mutableStateOf<String?>(null) }
    val canPickPerPlayer = onStartMixedMatch != null && seatConnectionChoices.isNotEmpty() &&
        (!roomState.isActive || roomState.isHost)
    val usePerPlayer = perPlayerConnections && canPickPerPlayer
    var importCodeInput by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var shareCodeMessage by remember { mutableStateOf<String?>(null) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showGlossaryDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showRulesetQrScanner by remember { mutableStateOf(false) }

    if (showRulesetQrScanner) {
        QrScannerDialog(
            title = GameplayLocalization.ui("scanQrTitle", activeLocale.code),
            subtitle = GameplayLocalization.ui("scanQrRulesetSubtitle", activeLocale.code),
            localeTag = activeLocale.code,
            onCodeScanned = { code ->
                showRulesetQrScanner = false
                runCatching { RulesetCodec.fromShareCode(code.trim()) }
                    .onSuccess { imported ->
                        if (imported.familyId != preset.familyId || imported.presetId != preset.id) {
                            importCodeInput = code.trim()
                            importError = GameplayLocalization.app("shareCodeIsForNotFormat", uiLoc, imported.presetId, localizedPresetName)
                        } else {
                            ruleset = imported
                            importCodeInput = ""
                            importError = null
                        }
                    }
                    .onFailure {
                        importCodeInput = code.trim()
                        importError = GameplayLocalization.ui("invalidShareCodeError", activeLocale.code)
                    }
            },
            onDismiss = { showRulesetQrScanner = false }
        )
    }

    fun defaultSeatIsAi(idx: Int): Boolean = when {
        idx == 0 -> false
        selectedPlayMode == PlayMode.PASS_AND_PLAY ||
            selectedPlayMode == PlayMode.SPLIT_TABLE ||
            selectedPlayMode == PlayMode.LOCAL_WEB_HOST ||
            selectedPlayMode.isAsyncTurnExchange -> false
        else -> true
    }

    fun isSeatAi(idx: Int): Boolean {
        if (idx == 0 || selectedPlayMode == PlayMode.SPLIT_TABLE) return false
        return seatIsAiOverrides[idx] ?: defaultSeatIsAi(idx)
    }

    val anyAiSeat = (0 until seatCount).any { isSeatAi(it) }

    val fairPlay = preset.fairPlayForSeatCount(seatCount)
    val isP2pMode = selectedPlayMode == PlayMode.WEBRTC_P2P ||
        selectedPlayMode == PlayMode.LAN_TCP_P2P ||
        selectedPlayMode == PlayMode.NEARBY_P2P ||
        selectedPlayMode == PlayMode.BLUETOOTH_P2P ||
        selectedPlayMode == PlayMode.USB_DIRECT_P2P
    val activeTransformation = remember(preset, ruleset) {
        HouseRuleTransformationCatalog.activeTransformation(preset, ruleset)
    }
    val timeEstimate = remember(preset, ruleset, seatCount, activeLocale.code) {
        com.cardgames.core.catalog.GameTimeEstimator.estimate(preset, ruleset, seatCount, activeLocale.code)
    }
    val allowedCopies = remember(preset, seatCount, ruleset) { AdventurousHouseRules.allowedDeckCopies(preset, seatCount, ruleset) }
    // Drop an explicit deck-copy count that can no longer supply the table (e.g. after adding seats).
    LaunchedEffect(allowedCopies) {
        if (ruleset.deckCopiesOverride !in allowedCopies) ruleset = ruleset.copy(deckCopiesOverride = null)
    }
    val compatibleDecks = remember(preset) { AdventurousHouseRules.compatibleDeckSwaps(preset) }
    val supportsReverseRank = remember(preset) { AdventurousHouseRules.supportsReverseRankOrder(preset) }
    val supportsCustomSuits = remember(preset) { AdventurousHouseRules.supportsCustomSuits(preset) }
    // Rules review: blocking problems stop the table; warnings say how a rule tilts the game.
    val ruleAdvice = remember(preset, ruleset, seatCount, activeLocale.code) {
        HouseRuleAdvisor.review(preset, ruleset, seatCount, activeLocale.code)
    }
    val rulesBlocked = ruleAdvice.any { it.blocking }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = {
                    Text(
                        text = "$localizedPresetName • ${strings.lobby}",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.close
                        )
                    }
                },
                actions = {
                    // Favorite toggle right inside the game page (Issue #37)
                    if (!ownGame) IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics {
                                stateDescription = if (isFavorite) GameplayLocalization.app("savedToFavorites", uiLoc) else GameplayLocalization.app("notSaved", uiLoc)
                            }
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else AppIcons.StarBorder,
                            contentDescription = localizedPresetName,
                            tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onOpenTutorial(preset, ruleset) },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.School, contentDescription = strings.tutorial)
                    }
                    OverflowMenu(
                        listOfNotNull(
                            MenuAction(if (ownGame) strings.houseRules else strings.historyAndFacts, AppIcons.HistoryEdu) { showHistoryDialog = true },
                            MenuAction(strings.glossary, AppIcons.MenuBook) {
                                if (onOpenGlossary != null) onOpenGlossary() else showGlossaryDialog = true
                            },
                            // A built game carries its own name, which its maker changes in the Game Builder.
                            MenuAction(GameplayLocalization.ui("rename", activeLocale.code), Icons.Rounded.Edit) {
                                showRenameDialog = true
                            }.takeIf { !ownGame }
                        )
                    )
                }
            )
        },
        bottomBar = {
            val canStartTable = (!roomState.isActive || roomState.isHost) && !rulesBlocked
            LobbyStartBar(
                label = if (canStartTable) {
                    "${strings.startTable} • ${timeEstimate.formattedRange(activeLocale.code)}"
                } else if (rulesBlocked) {
                    strings.startTable
                } else if (roomState.isSpectator) {
                    GameplayLocalization.app("spectatingRoomWaitingForHost", uiLoc)
                } else {
                    GameplayLocalization.app("waitingForHostToStart", uiLoc)
                },
                enabled = canStartTable,
                problems = listOfNotNull(ruleAdvice.firstOrNull { it.blocking }?.message, mixedStartError?.let { GameplayLocalization.status(it, uiLoc) }),
                onStart = {
                    if (!canStartTable) return@LobbyStartBar
                    val usedBotNames = mutableSetOf<String>()
                    val builtSeats = (0 until seatCount).map { idx ->
                        val seatAi = isSeatAi(idx)
                        if (!seatAi) {
                            val fallbackPlayer = GameplayLocalization.ui("playerNumberFormat", activeLocale.code, idx + 1)
                            val rawHuman = humanSeatNames[idx] ?: if (idx == 0) localProfile.displayName else fallbackPlayer
                            val cleanHuman = BotIdentityCatalog.sanitizeHumanName(rawHuman, fallback = fallbackPlayer)
                            Seat(
                                seatIndex = idx,
                                peerId = if (idx == 0) localProfile.publicKeyHex else "local-human-$idx",
                                displayName = cleanHuman,
                                isAi = false,
                                playChips = ruleset.startingPlayChips
                            )
                        } else {
                            val botName = botSeatNames[idx]
                                ?.takeIf { BotIdentityCatalog.isBotDisplayName(it) && usedBotNames.add(it) }
                                ?: BotIdentityCatalog.nextRandomBotName(excludeNames = usedBotNames).also { usedBotNames += it }
                            Seat(
                                seatIndex = idx,
                                peerId = "ai-$idx",
                                displayName = botName,
                                isAi = true,
                                aiDifficultyTier = aiTier,
                                aiRunnerPeerId = localProfile.publicKeyHex,
                                playChips = ruleset.startingPlayChips
                            )
                        }
                    }
                    val mixedStart = onStartMixedMatch
                    if (usePerPlayer && mixedStart != null) {
                        val kinds = builtSeats.filter { !it.isAi && it.seatIndex > 0 }.associate { s ->
                            s.seatIndex to (seatKinds[s.seatIndex] ?: com.cardgames.core.multiplayer.ConnectionKind.PASS_AND_PLAY)
                        }
                        mixedStartError = mixedStart(ruleset, builtSeats, kinds)
                    } else {
                        onStartMatch(ruleset, selectedPlayMode, builtSeats)
                    }
                },
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) { padding ->
        if (showHistoryDialog) {
            GameHistoryAndFactsDialog(
                preset = preset,
                ruleset = ruleset,
                onOpenTutorial = {
                    showHistoryDialog = false
                    onOpenTutorial(preset, ruleset)
                },
                onOpenGlossary = {
                    showHistoryDialog = false
                    if (onOpenGlossary != null) onOpenGlossary() else showGlossaryDialog = true
                },
                onDismiss = { showHistoryDialog = false }
            )
        }
        if (showGlossaryDialog) {
            CardGlossaryDialog(onDismiss = { showGlossaryDialog = false })
        }
        if (showRenameDialog) {
            var draftName by remember(customName, preset.id) { mutableStateOf(customName ?: "") }
            val knownNames = remember(preset.id, basePresetName) {
                (listOf(basePresetName) + preset.aliases).distinct()
            }
            val defaultLabel = GameplayLocalization.ui("defaultSuffix", activeLocale.code)
            AlertDialog(
                modifier = Modifier.keyboardFocusRing(),
                onDismissRequest = { showRenameDialog = false },
                title = { Text(GameplayLocalization.ui("chooseGameName", activeLocale.code)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = GameplayLocalization.ui("chooseGameNameSub", activeLocale.code),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (knownNames.size > 1) {
                            Text(GameplayLocalization.ui("knownNames", activeLocale.code), style = MaterialTheme.typography.labelLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(knownNames) { alias ->
                                    val isSelected = if (draftName.isBlank()) {
                                        alias == basePresetName
                                    } else {
                                        draftName.equals(alias, ignoreCase = true)
                                    }
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            draftName = if (alias == basePresetName) "" else alias
                                        },
                                        label = { Text(if (alias == basePresetName) "$alias ($defaultLabel)" else alias) }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = draftName,
                            onValueChange = { draftName = it.take(48) },
                            label = { Text(GameplayLocalization.ui("customName", activeLocale.code)) },
                            placeholder = { Text(basePresetName) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val trimmed = draftName.trim()
                            onSetCustomName(
                                if (trimmed.isEmpty() || trimmed.equals(basePresetName, ignoreCase = true)) null else trimmed
                            )
                            showRenameDialog = false
                        }
                    ) { Text(GameplayLocalization.ui("save", activeLocale.code)) }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!customName.isNullOrBlank()) {
                            TextButton(
                                onClick = {
                                    onSetCustomName(null)
                                    showRenameDialog = false
                                }
                            ) { Text(GameplayLocalization.ui("reset", activeLocale.code)) }
                        }
                        TextButton(onClick = { showRenameDialog = false }) { Text(strings.cancel) }
                    }
                }
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Resume Paused Game Banner inside this game's Lobby (especially handy for 1-human Solo games)
                if (pausedMatchesForPreset.isNotEmpty()) {
                    item(key = "resume-paused-preset") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = cardBorderStroke(emphasized = true)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = GameplayLocalization.ui("pausedTableAvailableFormat", activeLocale.code, pausedMatchesForPreset.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                for (paused in pausedMatchesForPreset.take(3)) {
                                    val isHumanTable = paused.playMode != PlayMode.SOLO_AI || paused.seats.count { !it.isAi } > 1
                                    val modeText = if (isHumanTable) {
                                        GameplayLocalization.ui("multiplayer", activeLocale.code)
                                    } else {
                                        GameplayLocalization.ui("soloOneHuman", activeLocale.code)
                                    }
                                    val dealText = GameplayLocalization.banner("dealPrefixFormat", activeLocale.code, paused.dealNumber)
                                    val playersText = GameplayLocalization.ui("playersCountFormat", activeLocale.code, paused.seats.size)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "$modeText • $dealText",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Text(
                                                text = "$playersText • ${paused.fairPlayMode.shortBadge}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                            )
                                        }
                                        Button(
                                            onClick = { onResumePausedMatch(paused) },
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(strings.resume)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Rules review notices: blocking problems and balance warnings.
                if (ruleAdvice.isNotEmpty()) {
                    item(key = "rule-advice-banner") {
                        RuleAdviceBanner(
                            advice = ruleAdvice,
                            localeCode = activeLocale.code
                        )
                    }
                }

                // Top Game-Transformation Banner when active house rules change this game into another (Issue #30)
                if (activeTransformation != null) {
                    item(key = "active-transformation-banner") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            border = cardBorderStroke(emphasized = true)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = AppIcons.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = GameplayLocalization.ui("effectivelyChangedFormat", activeLocale.code, activeTransformation.targetGameName),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        Text(
                                            text = activeTransformation.reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                                val targetId = activeTransformation.targetPresetId
                                if (targetId != null && onSwitchPreset != null) {
                                    FilledTonalButton(
                                        onClick = { onSwitchPreset(targetId) },
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                    ) {
                                        Text(GameplayLocalization.ui("switchToPresetFormat", activeLocale.code, activeTransformation.targetGameName))
                                    }
                                }
                            }
                        }
                    }
                }

                // How the Players connect, with the chosen connection's own settings right below it
                item(key = "play-mode") {
                    SettingsGroup(title = strings.playMode, icon = AppIcons.Link) {
                        ChoiceField(
                            label = GameplayLocalization.ui("connectionLabel", activeLocale.code),
                            options = allModes,
                            selected = selectedPlayMode,
                            optionLabel = { GameplayLocalization.playModeLabel(it.name, activeLocale.code, it.name) },
                            onSelect = {
                                pickedPlayMode = it
                                perPlayerConnections = false
                            },
                            enabled = !usePerPlayer && allModes.size > 1
                        )
                        if (canPickPerPlayer) {
                            AccessibleSwitchRow(
                                title = GameplayLocalization.app("eachPlayerPicksTheirConnection", uiLoc),
                                subtitle = GameplayLocalization.app("mixThisScreenSameRoom", uiLoc),
                                checked = usePerPlayer,
                                onCheckedChange = { on ->
                                    perPlayerConnections = on
                                    mixedStartError = null
                                    if (on && selectedPlayMode == PlayMode.SPLIT_TABLE) {
                                        pickedPlayMode = if (PlayMode.PASS_AND_PLAY in allModes) PlayMode.PASS_AND_PLAY else allModes.first()
                                    }
                                }
                            )
                        }
                    }
                }

                // Live P2P Room, Interactive Ready Checks, Seat Claiming, Spectators & QR Invite (Issues #15, #16, #55, #60)
                if (isP2pMode || roomState.isActive) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = cardBorderStroke(emphasized = roomState.isActive)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SectionHeading(text = strings.liveP2pTable)
                                    if (roomState.isActive && roomState.roomCode.isNotBlank()) {
                                        AssistChip(
                                            onClick = { onShareInviteText(webInviteLink ?: roomState.inviteUri ?: roomState.roomCode) },
                                            label = { Text(GameplayLocalization.ui("roomCodeBadgeFormat", activeLocale.code, roomState.roomCode)) },
                                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                    }
                                }
                                Text(
                                    text = GameplayLocalization.status(roomState.statusMessage, uiLoc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                )
                                if (roomState.connectedPeers.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(roomState.connectedPeers.entries.toList()) { (peerId, peerName) ->
                                            val isReady = peerId in roomState.readyPeers
                                            val claimedIdx = roomState.claimedSeats.entries.firstOrNull { it.value == peerId }?.key
                                            val suffix = buildString {
                                                if (claimedIdx != null) append(" (S${claimedIdx + 1})")
                                                if (isReady) append(" ✓")
                                            }
                                            MetadataPill(
                                                text = "$peerName$suffix",
                                                icon = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.Person
                                            )
                                        }
                                    }
                                }
                                SafetyCodeLines(safetyCodesToCompare(roomState, safetyCodes))
                                if (roomState.isActive) {
                                    HostTransferMenu(hostTransferTargets, activeLocale.code, onTransferHost = onTransferHost)
                                    val cannotVote = roomState.connectedPeers.filterKeys { it in roomState.peersWithoutBallots }.values
                                    if (cannotVote.isNotEmpty()) {
                                        Text(
                                            text = GameplayLocalization.ui("cannotVoteHouseRulesFormat", activeLocale.code, cannotVote.joinToString(", ")),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (roomState.spectators.isNotEmpty()) {
                                    Text(
                                        text = GameplayLocalization.ui(
                                            "spectatorsListFormat",
                                            activeLocale.code,
                                            roomState.spectators.joinToString(", ") { it.displayName }
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (roomState.isActive) {
                                    // Guest interactive Ready Check & Seat Claiming (#60)
                                    if (!roomState.isHost && !roomState.isSpectator) {
                                        val isLocalReady = localProfile.publicKeyHex in roomState.readyPeers
                                        val previewSeats = (roomState.previewSeatCount ?: seatCount).coerceIn(2, 8)
                                        Text(
                                            text = GameplayLocalization.ui("claimSeatLabel", activeLocale.code),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items((0 until previewSeats).toList()) { sIdx ->
                                                val ownerPeer = roomState.claimedSeats[sIdx]
                                                val claimedByMe = ownerPeer == localProfile.publicKeyHex
                                                val takenByOther = ownerPeer != null && !claimedByMe
                                                FilterChip(
                                                    selected = claimedByMe,
                                                    enabled = !takenByOther,
                                                    onClick = { onClaimSeat(sIdx) },
                                                    label = { Text("S${sIdx + 1}") },
                                                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = onToggleReady,
                                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isLocalReady) Icons.Rounded.CheckCircle else AppIcons.Schedule,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                if (isLocalReady) GameplayLocalization.ui("readyChecked", activeLocale.code)
                                                else GameplayLocalization.ui("markReady", activeLocale.code)
                                            )
                                        }
                                    } else if (roomState.isSpectator) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = GameplayLocalization.ui("spectatorWaitingNotice", activeLocale.code),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }

                                    // The browser link: any phone's camera can open it, and this app's scanner reads it too.
                                    (webInviteLink ?: roomState.inviteUri)?.let { uri ->
                                        if (uri.encodeToByteArray().size <= QrCodeMatrix.MAX_BYTE_CAPACITY) {
                                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                                QrCodeView(
                                                    payload = uri,
                                                    caption = GameplayLocalization.ui("roomScanCaptionFormat", activeLocale.code, roomState.roomCode),
                                                    sizeDp = 168.dp
                                                )
                                            }
                                        }
                                    }
                                    if (activeLanHostDisplay.isNotBlank() && selectedPlayMode == PlayMode.LAN_TCP_P2P) {
                                        Text(
                                            text = GameplayLocalization.app("lanDirectIpFormat", uiLoc, activeLanHostDisplay),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (usbDirectStatus.isNotBlank() && selectedPlayMode == PlayMode.USB_DIRECT_P2P) {
                                        Text(
                                            text = GameplayLocalization.status(usbDirectStatus, uiLoc),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                val sharePayload = onBuildInviteDeepLink?.invoke()?.takeIf { it.isNotBlank() }
                                                    ?: runCatching {
                                                        InviteLinkCodec.encode(
                                                            InviteLinkPayload(
                                                                roomCode = roomState.roomCode,
                                                                presetId = preset.id,
                                                                rulesetCode = RulesetCodec.toShareCode(ruleset)
                                                            )
                                                        )
                                                    }.getOrElse {
                                                        InviteLinkCodec.encode(InviteLinkPayload(roomCode = roomState.roomCode, presetId = preset.id))
                                                    }
                                                val links = if (webInviteLink != null) {
                                                    webInviteLink + "\n" + GameplayLocalization.ui("androidAppLinkFormat", activeLocale.code, sharePayload)
                                                } else {
                                                    sharePayload
                                                }
                                                onShareInviteText("$localizedPresetName — ${GameplayLocalization.ui("roomCodeBadgeFormat", activeLocale.code, roomState.roomCode)}\n$links")
                                            },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(strings.shareInvite)
                                        }
                                        OutlinedButton(
                                            onClick = onLeaveP2pRoom,
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text(strings.leaveRoom)
                                        }
                                        Spacer(Modifier.weight(1f))
                                        OverflowMenu(
                                            listOf(
                                                MenuAction(GameplayLocalization.app("nfcTap", uiLoc), AppIcons.Sensors, onOpenNfcInvite),
                                                MenuAction(GameplayLocalization.app("ultrasonic", uiLoc), AppIcons.SignalCellularAlt, onOpenUltrasonicInvite)
                                            )
                                        )
                                    }
                                } else {
                                    var listPublicly by remember(preset.id, selectedPlayMode) { mutableStateOf(false) }
                                    if (selectedPlayMode == PlayMode.WEBRTC_P2P) {
                                        AccessibleSwitchRow(
                                            title = strings.listPublicly,
                                            subtitle = strings.listPubliclySubtitle,
                                            checked = listPublicly,
                                            onCheckedChange = { listPublicly = it }
                                        )
                                    }
                                    Button(
                                        onClick = { onHostP2pRoom(ruleset, selectedPlayMode, seatCount, listPublicly) },
                                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(AppIcons.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(strings.openLiveRoomQr)
                                    }
                                }
                            }
                        }
                    }
                }

                // Local Wi-Fi Browser Host card (zero-install browser guests on same Wi-Fi)
                if (selectedPlayMode == PlayMode.LOCAL_WEB_HOST) {
                    item(key = "local-web-host-card") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = cardBorderStroke(emphasized = webHostRunning)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HintLabel(
                                    label = GameplayLocalization.app("localWiFiBrowserHost", uiLoc),
                                    description = GameplayLocalization.app("guestsOnAndroidIosOr", uiLoc),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    isHeading = true
                                )
                                if (webHostRunning && webHostUrl.isNotBlank()) {
                                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        QrCodeView(
                                            payload = webHostUrl,
                                            caption = webHostUrl,
                                            sizeDp = 180.dp
                                        )
                                    }
                                    if (webHostPlayers.isNotEmpty()) {
                                        Text(
                                            text = GameplayLocalization.app("browserPlayersJoinedFormat", uiLoc, webHostPlayers.entries.joinToString(", ") { "S${it.key + 1} ${it.value}" }),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { onShareInviteText(GameplayLocalization.app("joinInYourBrowserFormat", uiLoc, localizedPresetName, webHostUrl)) },
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                                        ) { Text(GameplayLocalization.app("shareUrl", uiLoc)) }
                                        OutlinedButton(
                                            onClick = onOpenNfcInvite,
                                            modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                                        ) { Text("NFC") }
                                        OutlinedButton(
                                            onClick = onStopWebHost,
                                            modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                                        ) { Text(GameplayLocalization.app("stop", uiLoc)) }
                                    }
                                    OfflineWebBuildToggle(
                                        status = offlineWebBuild,
                                        webHostUrl = webHostUrl,
                                        onSetKeep = onSetKeepOfflineWebBuild
                                    )
                                } else {
                                    OfflineWebBuildToggle(
                                        status = offlineWebBuild,
                                        webHostUrl = "",
                                        onSetKeep = onSetKeepOfflineWebBuild
                                    )
                                    Button(
                                        onClick = onStartWebHost,
                                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(AppIcons.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(GameplayLocalization.app("startBrowserHostServer", uiLoc))
                                    }
                                }
                            }
                        }
                    }
                }

                // Async Turn-by-Turn Sync card (SMS / MMS / RCS / QR / NFC / Audio Modem)
                if (selectedPlayMode.isAsyncTurnExchange) {
                    item(key = "async-turn-sync-card") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = cardBorderStroke(emphasized = true)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HintLabel(
                                    label = if (selectedPlayMode == PlayMode.ULTRASONIC_AUDIO) GameplayLocalization.app("audioPhoneCallTurnSync", uiLoc)
                                    else GameplayLocalization.app("smsMmsMessengerTurnSync", uiLoc),
                                    description = if (selectedPlayMode == PlayMode.ULTRASONIC_AUDIO) {
                                        GameplayLocalization.app("startTheDealPlayYour", uiLoc)
                                    } else {
                                        GameplayLocalization.app("startTheDealPlayYourTurn", uiLoc)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    isHeading = true
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = onOpenImportTurn,
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                                    ) { Text(GameplayLocalization.app("importTurnCode", uiLoc)) }
                                    OverflowMenu(
                                        listOf(
                                            MenuAction(GameplayLocalization.app("nfcTap", uiLoc), AppIcons.Sensors, onOpenNfcInvite),
                                            MenuAction(GameplayLocalization.app("ultrasonic", uiLoc), AppIcons.SignalCellularAlt, onOpenUltrasonicInvite)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // Who sits at the table: how many Seats, their names, Human or Bot, and how strong the Bots play
                item(key = "players") {
                    val humanTotal = (0 until seatCount).count { !isSeatAi(it) }
                    SettingsGroup(
                        title = strings.playersFilter,
                        icon = AppIcons.Groups,
                        description = GameplayLocalization.ui("botReservedNotice", activeLocale.code, BotIdentityCatalog.BOT_EMOJI)
                    ) {
                        NumberStepper(
                            label = strings.tableSeats,
                            value = seatCount,
                            range = preset.minPlayers..maxSeatsForMode,
                            onChange = { seatCount = it },
                            decreaseLabel = GameplayLocalization.ui("fewerPlayers", activeLocale.code),
                            increaseLabel = GameplayLocalization.ui("morePlayers", activeLocale.code)
                        )
                        Text(
                            text = "${preset.minPlayers}–$maxSeatsForMode • " +
                                GameplayLocalization.ui("humansBotsFormat", activeLocale.code, humanTotal, seatCount - humanTotal) +
                                if (selectedPlayMode == PlayMode.SPLIT_TABLE && isExpandedWidth) {
                                    " • ${GameplayLocalization.ui("tabletSplitMode", activeLocale.code)}"
                                } else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        for (idx in 0 until seatCount) {
                            val seatAi = isSeatAi(idx)
                            val botName = botSeatNames[idx] ?: BotIdentityCatalog.nextRandomBotName(
                                excludeNames = botSeatNames.values.toSet()
                            ).also { botSeatNames = botSeatNames + (idx to it) }
                            val fallbackPlayerName = GameplayLocalization.ui("playerNumberFormat", activeLocale.code, idx + 1)
                            val humanName = humanSeatNames[idx] ?: if (idx == 0) {
                                BotIdentityCatalog.sanitizeHumanName(localProfile.displayName, fallbackPlayerName)
                            } else {
                                fallbackPlayerName
                            }
                            SeatRosterRow(
                                seatIndex = idx,
                                name = if (seatAi) botName else humanName,
                                isAi = seatAi,
                                isHost = idx == 0,
                                onNameChange = { humanSeatNames = humanSeatNames + (idx to it.take(28)) },
                                onShuffleBotName = {
                                    botSeatNames = botSeatNames + (idx to BotIdentityCatalog.nextRandomBotName(
                                        excludeNames = botSeatNames.values.toSet()
                                    ))
                                },
                                onSetAi = if (idx > 0 && selectedPlayMode != PlayMode.SPLIT_TABLE) {
                                    { ai -> seatIsAiOverrides = seatIsAiOverrides + (idx to ai) }
                                } else null,
                                below = if (usePerPlayer && idx > 0 && !seatAi) {
                                    {
                                        SeatConnectionPicker(
                                            seatLabel = fallbackPlayerName,
                                            selected = seatKinds[idx] ?: com.cardgames.core.multiplayer.ConnectionKind.PASS_AND_PLAY,
                                            choices = seatConnectionChoices,
                                            onSelect = { kind ->
                                                seatKinds = seatKinds + (idx to kind)
                                                mixedStartError = null
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                } else null
                            )
                        }
                        if (anyAiSeat) {
                            val aiDiffLabel = GameplayLocalization.ui("aiDifficultyFormat", activeLocale.code, aiTier, localProfile.displayName)
                            Column {
                                Text(text = aiDiffLabel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Slider(
                                    value = aiTier.toFloat(),
                                    onValueChange = {
                                        val next = kotlin.math.round(it).toInt().coerceIn(1, 10)
                                        aiTier = next
                                        onAiTierChanged(next)
                                    },
                                    valueRange = 1f..10f,
                                    steps = 8,
                                    modifier = Modifier.semantics { contentDescription = aiDiffLabel }
                                )
                            }
                        }
                    }
                }

                // Joining mid-match, the Turn Timer and (poker) blinds
                item(key = "table-options") {
                    SettingsGroup(title = GameplayLocalization.ui("tableOptions", activeLocale.code), icon = AppIcons.Schedule) {
                        ChoiceField(
                            label = GameplayLocalization.ui("matchModeLabel", activeLocale.code),
                            options = listOf(MatchMode.STRUCTURED, MatchMode.DROP_IN),
                            selected = ruleset.matchMode,
                            optionLabel = { GameplayLocalization.playModeLabel(it.name, activeLocale.code) },
                            onSelect = { ruleset = ruleset.copy(matchMode = it, ruleLockEnabled = it == MatchMode.STRUCTURED) }
                        )
                        TurnTimerField(
                            ruleset = ruleset,
                            onRulesetChange = { ruleset = it },
                            description = GameplayLocalization.balance("timerHint", activeLocale.code)
                        )
                        if (preset.familyId == com.cardgames.core.families.PokerVyingEngine.FAMILY_ID) {
                            ChoiceField(
                                label = GameplayLocalization.ui("blindEscalationLabel", activeLocale.code),
                                options = listOf<Int?>(null, 5, 10, 15),
                                selected = ruleset.turnTimer.blindEscalationMinutes,
                                optionLabel = { mins ->
                                    if (mins == null) GameplayLocalization.ui("timerOff", activeLocale.code)
                                    else GameplayLocalization.ui("everyMinutesFormat", activeLocale.code, mins)
                                },
                                onSelect = {
                                    ruleset = ruleset.copy(turnTimer = ruleset.turnTimer.copy(blindEscalationMinutes = it))
                                }
                            )
                        }
                    }
                }

                // Starting Chips, Starting Bet Size & Bankroll settings for Poker / Betting games
                if (preset.familyId == com.cardgames.core.families.PokerVyingEngine.FAMILY_ID) {
                    item(key = "betting-starting-chips") {
                        val activeBankruptcy = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
                        val currentStartingBet = com.cardgames.core.families.PokerVyingEngine.effectiveStartingBet(ruleset)
                        val isStudPreset = com.cardgames.core.families.PokerVyingEngine.isStudRuleset(ruleset)
                        var chipsInputText by remember(preset.id) { mutableStateOf(ruleset.startingPlayChips.toString()) }
                        var betInputText by remember(preset.id) { mutableStateOf(currentStartingBet.toString()) }

                        LaunchedEffect(ruleset.startingPlayChips) {
                            val parsed = chipsInputText.toLongOrNull()
                            if (parsed != ruleset.startingPlayChips && chipsInputText.isNotEmpty()) {
                                chipsInputText = ruleset.startingPlayChips.toString()
                            }
                        }
                        LaunchedEffect(currentStartingBet) {
                            val parsed = betInputText.toLongOrNull()
                            if (parsed != currentStartingBet && betInputText.isNotEmpty()) {
                                betInputText = currentStartingBet.toString()
                            }
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = cardBorderStroke(emphasized = ruleset.startingPlayChips > 0L)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = GameplayLocalization.ui("startingChipsSectionTitle", activeLocale.code),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.semantics { heading() }
                                )

                                // Starting Chips: Slider + Numeric Text Box
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = GameplayLocalization.ui("startingChipsLabel", activeLocale.code),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (ruleset.startingPlayChips <= 0L) {
                                                    GameplayLocalization.ui("unlimitedCasualMode", activeLocale.code)
                                                } else {
                                                    GameplayLocalization.ui("persistentBankrollFormat", activeLocale.code, ruleset.startingPlayChips)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        OutlinedTextField(
                                            value = chipsInputText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(7)
                                                chipsInputText = digits
                                                val parsed = digits.toLongOrNull() ?: 0L
                                                ruleset = ruleset.copy(startingPlayChips = parsed.coerceAtLeast(0L))
                                            },
                                            label = { Text(GameplayLocalization.ui("chipsLabel", activeLocale.code)) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.width(116.dp)
                                        )
                                    }
                                    val chipsSliderDesc = "${GameplayLocalization.ui("startingChipsLabel", activeLocale.code)}: ${ruleset.startingPlayChips}"
                                    Slider(
                                        value = ruleset.startingPlayChips.coerceIn(0L, 10000L).toFloat(),
                                        onValueChange = { v ->
                                            val snapped = ((v / 50f).toInt() * 50L).coerceIn(0L, 10000L)
                                            chipsInputText = snapped.toString()
                                            ruleset = ruleset.copy(startingPlayChips = snapped)
                                        },
                                        valueRange = 0f..10000f,
                                        modifier = Modifier.semantics {
                                            contentDescription = chipsSliderDesc
                                        }
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                                // Starting Bet Size: Slider + Numeric Text Box
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val halfBet = maxOf(1L, currentStartingBet / 2L)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = GameplayLocalization.ui("startingBetSize", activeLocale.code),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (isStudPreset) {
                                                    GameplayLocalization.ui("minBetAnteFormat", activeLocale.code, currentStartingBet, halfBet)
                                                } else {
                                                    GameplayLocalization.ui("bigSmallBlindFormat", activeLocale.code, currentStartingBet, halfBet)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        OutlinedTextField(
                                            value = betInputText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(6)
                                                betInputText = digits
                                                val parsed = digits.toLongOrNull()
                                                if (parsed != null && parsed >= 1L) {
                                                    ruleset = ruleset.withHouseRule("startingBet", parsed.toString())
                                                }
                                            },
                                            label = { Text(GameplayLocalization.ui("betLabel", activeLocale.code)) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.width(116.dp)
                                        )
                                    }
                                    val betSliderMax = if (ruleset.startingPlayChips > 0L) {
                                        ruleset.startingPlayChips.coerceIn(50L, 500L).toFloat()
                                    } else {
                                        500f
                                    }
                                    val betSliderDesc = "${GameplayLocalization.ui("startingBetSize", activeLocale.code)}: $currentStartingBet"
                                    Slider(
                                        value = currentStartingBet.toFloat().coerceIn(1f, betSliderMax),
                                        onValueChange = { v ->
                                            val snapped = when {
                                                v < 10f -> v.toLong().coerceAtLeast(1L)
                                                else -> ((v / 5f).toInt() * 5L).coerceAtLeast(10L)
                                            }
                                            betInputText = snapped.toString()
                                            ruleset = ruleset.withHouseRule("startingBet", snapped.toString())
                                        },
                                        valueRange = 1f..betSliderMax,
                                        modifier = Modifier.semantics {
                                            contentDescription = betSliderDesc
                                        }
                                    )
                                }

                                // Single bankruptcy rule selector (deduplicated from grouped house rules below)
                                if (ruleset.startingPlayChips > 0L) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    val bankruptcySpec = remember(preset.id) {
                                        preset.houseRuleSpecs.firstOrNull { it.key == "bankruptcyMode" }
                                            ?: HouseRuleSpec(
                                                key = "bankruptcyMode",
                                                label = GameplayLocalization.app("bankruptcyMode", uiLoc),
                                                description = "",
                                                allowedValues = listOf("ELIMINATE", "BANK_LOAN", "PEER_OR_BANK_LOAN", "UNLIMITED_REBUY"),
                                                defaultValue = "UNLIMITED_REBUY"
                                            )
                                    }
                                    val modeKeys = listOf("ELIMINATE", "BANK_LOAN", "PEER_OR_BANK_LOAN", "UNLIMITED_REBUY")
                                    ChoiceField(
                                        label = GameplayLocalization.ui("whenOutOfChips", activeLocale.code),
                                        options = modeKeys,
                                        selected = activeBankruptcy,
                                        optionLabel = { HouseRuleFormatter.formatOptionLabel(bankruptcySpec, it, activeLocale.code) },
                                        optionDescription = { HouseRuleFormatter.explainSelection(bankruptcySpec, it, activeLocale.code) },
                                        onSelect = { ruleset = ruleset.withHouseRule("bankruptcyMode", it) }
                                    )
                                }
                            }
                        }
                    }
                }

                // House rules, folded until opened so the Players stay in view (Issues #30, #38)
                if (lobbyHouseRules(preset).isNotEmpty()) {
                    item(key = "house-rules") {
                        HouseRulesGroup(preset = preset, ruleset = ruleset, onRulesetChange = { ruleset = it })
                    }
                }

                // Adventurous Deck & Chaos House Rules (Issue #31)
                if (allowedCopies.size > 1 || compatibleDecks.size > 1 || supportsReverseRank || supportsCustomSuits) {
                    item(key = "adventurous-house-rules") {
                        val deckTransform = HouseRuleTransformationCatalog.ruleSubtextForValue(
                            preset, "deckSystemId", ruleset.deckSystemId
                        )
                        val copiesTransform = ruleset.deckCopiesOverride?.let { copies ->
                            HouseRuleTransformationCatalog.ruleSubtextForValue(
                                preset, "deckCopiesOverride", copies.toString()
                            )
                        }
                        val selectedSuits = AdventurousHouseRules.parseCustomSuits(ruleset)
                        val deckChanges = listOf(
                            ruleset.deckCopiesOverride != preset.defaultRuleset.deckCopiesOverride,
                            ruleset.deckSystemId != preset.defaultRuleset.deckSystemId,
                            selectedSuits.isNotEmpty(),
                            ruleset.boolRule("reverseRankOrder", false)
                        ).count { it }
                        ExpandableSettingsGroup(
                            title = GameplayLocalization.ui("adventurousTitle", activeLocale.code),
                            icon = AppIcons.Shuffle,
                            summary = if (deckChanges == 0) {
                                GameplayLocalization.balance("legendStandard", activeLocale.code)
                            } else {
                                GameplayLocalization.ui("changedCountFormat", activeLocale.code, deckChanges)
                            },
                            description = GameplayLocalization.ui("adventurousSubtitle", activeLocale.code),
                            emphasized = deckChanges > 0
                        ) {
                            if (allowedCopies.size > 1) {
                                ChoiceField(
                                    label = GameplayLocalization.ui("numberOfDecks", activeLocale.code),
                                    options = allowedCopies,
                                    selected = ruleset.deckCopiesOverride,
                                    optionLabel = { copies ->
                                        when (copies) {
                                            null -> GameplayLocalization.ui("autoLabel", activeLocale.code)
                                            1 -> GameplayLocalization.time("oneDeck", activeLocale.code)
                                            else -> GameplayLocalization.time("multiDecksFormat", activeLocale.code, copies)
                                        }
                                    },
                                    onSelect = { ruleset = ruleset.copy(deckCopiesOverride = it) }
                                )
                                if (copiesTransform != null) ActiveVariantNote(copiesTransform.reason)
                            }

                            if (compatibleDecks.size > 1) {
                                val defaultSuffix = GameplayLocalization.ui("defaultSuffix", activeLocale.code)
                                ChoiceField(
                                    label = GameplayLocalization.ui("deckType", activeLocale.code),
                                    options = compatibleDecks.map { it.deckSystemId },
                                    selected = ruleset.deckSystemId,
                                    optionLabel = { id ->
                                        val label = GameplayLocalization.deckSwapLabel(
                                            id, activeLocale.code, compatibleDecks.firstOrNull { it.deckSystemId == id }?.label ?: id
                                        )
                                        if (id == preset.defaultRuleset.deckSystemId) "$label ($defaultSuffix)" else label
                                    },
                                    optionDescription = { id -> compatibleDecks.firstOrNull { it.deckSystemId == id }?.shortNote },
                                    onSelect = { ruleset = ruleset.copy(deckSystemId = it) },
                                    description = compatibleDecks.firstOrNull { it.deckSystemId == ruleset.deckSystemId }?.shortNote
                                )
                                if (deckTransform != null) ActiveVariantNote(deckTransform.reason)
                            }

                            if (supportsCustomSuits) {
                                CustomSuitsPicker(ruleset = ruleset, preferredSkin = preferredSkin, onRulesetChange = { ruleset = it })
                            }

                            if (supportsReverseRank) {
                                AccessibleSwitchRow(
                                    title = GameplayLocalization.ui("reverseRankTitle", activeLocale.code),
                                    subtitle = GameplayLocalization.ui("reverseRankSubtitle", activeLocale.code),
                                    checked = ruleset.boolRule("reverseRankOrder", false),
                                    onCheckedChange = {
                                        ruleset = ruleset.withHouseRule("reverseRankOrder", it.toString())
                                    }
                                )
                            }
                        }
                    }
                }

                // Game Balance chart (Luck / Strategy / Speed / Bluffing), live with the table's house rules
                item(key = "game-balance") {
                    GameBalanceCard(preset = preset, ruleset = ruleset, onRulesetChange = { ruleset = it })
                }

                // Fair play and the estimated time, which follows House Rules, Deck, Suits & Seats
                item(key = "about-game") {
                    SettingsGroup(title = GameplayLocalization.ui("aboutThisGame", activeLocale.code), icon = AppIcons.Lightbulb) {
                        HintLabel(
                            label = GameplayLocalization.fairPlayTitle(fairPlay.name, activeLocale.code, fairPlay.title),
                            description = GameplayLocalization.fairPlayExplanation(fairPlay.name, activeLocale.code, fairPlay.plainEnglishExplanation),
                            icon = if (fairPlay == FairPlayMode.PRIVATE_SHUFFLING) AppIcons.VerifiedUser else AppIcons.Bolt
                        )
                        EstimatedTimeContent(estimate = timeEstimate)
                    }
                }

                // Portable Share Code Export / Import with inline validation (WCAG 3.3.1) & In-App QR Scanner (#53)
                item(key = "share-rules") {
                    ExpandableSettingsGroup(title = strings.customRulesetPortability, icon = Icons.Rounded.Share) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        onSaveCustomRuleset(ruleset)
                                        shareCodeMessage = RulesetCodec.toShareCode(ruleset)
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.ui("saveExportCode", activeLocale.code))
                                }
                                FilledTonalButton(
                                    onClick = { showRulesetQrScanner = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(AppIcons.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(GameplayLocalization.ui("scanQrButton", activeLocale.code))
                                }
                                shareCodeMessage?.let { code ->
                                    FilledTonalButton(
                                        onClick = { onShareInviteText(code) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(GameplayLocalization.ui("share", activeLocale.code))
                                    }
                                }
                            }
                            shareCodeMessage?.let { code ->
                                Text(
                                    text = GameplayLocalization.ui("savedShareCodeFormat", activeLocale.code, code.take(48)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                )
                                if (code.encodeToByteArray().size <= QrCodeMatrix.MAX_BYTE_CAPACITY) {
                                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        QrCodeView(
                                            payload = code,
                                            caption = GameplayLocalization.app("qrMcg1Format", uiLoc, strings.houseRules),
                                            sizeDp = 152.dp
                                        )
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = importCodeInput,
                                onValueChange = {
                                    importCodeInput = it
                                    importError = null
                                },
                                label = { Text(GameplayLocalization.ui("pasteShareCodeLabel", activeLocale.code)) },
                                isError = importError != null,
                                supportingText = {
                                    Text(importError ?: GameplayLocalization.ui("pasteShareCodeHelp", activeLocale.code))
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (importCodeInput.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching { RulesetCodec.fromShareCode(importCodeInput.trim()) }
                                            .onSuccess { imported ->
                                                if (imported.familyId != preset.familyId || imported.presetId != preset.id) {
                                                    importError = GameplayLocalization.app("shareCodeIsForNotFormat", uiLoc, imported.presetId, localizedPresetName)
                                                } else {
                                                    ruleset = imported
                                                    importCodeInput = ""
                                                    importError = null
                                                }
                                            }
                                            .onFailure {
                                                importError = GameplayLocalization.ui("invalidShareCodeError", activeLocale.code)
                                            }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.ui("applyImportedRuleset", activeLocale.code))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EstimatedTimeCard(
    estimate: com.cardgames.core.catalog.AdjustedTimeEstimate,
    modifier: Modifier = Modifier
) {
    val activeLocale = LocalAppLocale.current
    val localizedRange = estimate.formattedRange(activeLocale.code)
    val localizedDelta = estimate.deltaSummary(activeLocale.code)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = if (estimate.isAdjusted) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(emphasized = estimate.isAdjusted)
    ) {
        EstimatedTimeContent(estimate, Modifier.padding(14.dp))
    }
}

/** The estimate with what moved it away from the game's usual length, for use inside another card. */
@Composable
fun EstimatedTimeContent(
    estimate: com.cardgames.core.catalog.AdjustedTimeEstimate,
    modifier: Modifier = Modifier
) {
    val activeLocale = LocalAppLocale.current
    val localizedRange = estimate.formattedRange(activeLocale.code)
    val localizedDelta = estimate.deltaSummary(activeLocale.code)
    Column(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppIcons.Schedule,
                    contentDescription = null,
                    tint = if (estimate.isAdjusted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = GameplayLocalization.time("estimatedTimeFormat", activeLocale.code, localizedRange),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            localizedDelta?.let { delta ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = delta,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
        if (estimate.isAdjusted) {
            Text(
                text = GameplayLocalization.time(
                    "adjustedFromDefaultFormat",
                    activeLocale.code,
                    GameplayLocalization.shortDuration(estimate.baseDuration, activeLocale.code)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (estimate.factors.isNotEmpty()) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (factor in estimate.factors) {
                        MetadataPill(text = factor)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveVariantNote(reason: String) {
    Text(
        text = GameplayLocalization.ui("activeVariantFormat", LocalAppLocale.current.code, reason),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.tertiary
    )
}

/** Which suits are in play: start from a ready-made set, then add or remove single suits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomSuitsPicker(
    ruleset: Ruleset,
    preferredSkin: RegionalSuitSkin,
    onRulesetChange: (Ruleset) -> Unit
) {
    val loc = LocalAppLocale.current.code
    val allSuitIds = remember { AdventurousHouseRules.ALL_SUIT_OPTIONS.map { it.id } }
    val effectiveSuits = remember(ruleset) { AdventurousHouseRules.effectiveSuits(ruleset).toSet() }
    val sets = remember(ruleset) {
        listOf(
            "default" to emptyList(),
            "french" to AdventurousHouseRules.FRENCH_SUIT_IDS,
            "latin" to AdventurousHouseRules.LATIN_SUIT_IDS,
            "swiss" to AdventurousHouseRules.SWISS_SUIT_IDS,
            "symbols" to AdventurousHouseRules.SYMBOL_SUIT_IDS,
            "allFormat" to allSuitIds
        ).associate { (key, ids) -> key to AdventurousHouseRules.withSuitSet(ruleset, ids) }
    }
    // A set counts as chosen when picking it would change nothing; a mix of single suits matches none.
    val chosen = if (AdventurousHouseRules.parseCustomSuits(ruleset).isEmpty()) {
        "default"
    } else {
        sets.entries.firstOrNull { AdventurousHouseRules.effectiveSuits(it.value).toSet() == effectiveSuits }?.key ?: ""
    }
    ChoiceField(
        label = GameplayLocalization.ui("suitsLabel", loc),
        options = sets.keys.toList(),
        selected = chosen,
        optionLabel = { key ->
            when (key) {
                "" -> GameplayLocalization.ui("customSuitsSelectedFormat", loc, effectiveSuits.size, allSuitIds.size)
                "allFormat" -> GameplayLocalization.suitGroup("allFormat", loc, allSuitIds.size)
                else -> GameplayLocalization.suitGroup(key, loc)
            }
        },
        onSelect = { key -> sets[key]?.let(onRulesetChange) }
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (suitOpt in AdventurousHouseRules.ALL_SUIT_OPTIONS) {
            val isSelected = suitOpt.id in effectiveSuits
            FilterChip(
                selected = isSelected,
                onClick = { onRulesetChange(AdventurousHouseRules.toggleSuit(ruleset, suitOpt.id)) },
                leadingIcon = {
                    SuitEmblemIcon(
                        iconKey = SuitVectorIcons.iconKeyForSuit(suitOpt.id, preferredSkin),
                        tint = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                        size = 16.dp
                    )
                },
                label = { Text(GameplayLocalization.suitName(suitOpt.id, loc)) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            )
        }
    }
}

/**
 * Local Player Profile, Accessibility & Display Controls, Stats, Paused Matches, and Network Settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileStatsAndSettingsScreen(
    profile: PlayerProfile,
    stats: LocalStatsSnapshot,
    pausedMatches: List<PausedMatchSnapshot>,
    dealHistory: List<DealReplayRecord>,
    uiPrefs: UiPreferences,
    detectedSystemLocale: com.cardgames.core.catalog.AppLocaleOption = com.cardgames.core.catalog.CatalogLocalizationRegistry.resolveEffectiveLocale(),
    networkSettings: NetworkSettings,
    onUpdateProfileName: (String) -> Unit,
    onUpdateUiPrefs: (UiPreferences) -> Unit,
    onSelectLanguageTag: (String) -> Unit = { tag -> onUpdateUiPrefs(uiPrefs.copy(languageTag = tag)) },
    onUpdateNetworkSettings: (NetworkSettings) -> Unit,
    onRotateIdentityKey: () -> Boolean = { false },
    onEraseAllLocalData: () -> Boolean = { false },
    onResumePausedMatch: (PausedMatchSnapshot) -> Unit,
    onBack: () -> Unit,
    showBackButton: Boolean = true,
    registry: FamilyRegistry = DefaultFamilyRegistry.create()
) {
    val uiLoc = LocalAppLocale.current.code
    val radios = LocalRadiosAvailable.current
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    var displayName by remember(profile) { mutableStateOf(profile.displayName) }
    var signalingUrl by remember(networkSettings) { mutableStateOf(networkSettings.signalingServerUrl) }
    var turnUrl by remember(networkSettings) { mutableStateOf(networkSettings.turnUrl) }
    var profileSavedNotice by remember { mutableStateOf<String?>(null) }
    var networkSavedNotice by remember { mutableStateOf<String?>(null) }
    var discoveryPermissionNotice by remember { mutableStateOf<String?>(null) }
    var privacyActionNotice by remember { mutableStateOf<String?>(null) }
    val permissionGate = rememberRuntimePermissionGate()
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showPrivacyPolicyDialog by remember { mutableStateOf(false) }
    var showRotateKeyConfirm by remember { mutableStateOf(false) }
    var showEraseDataConfirm by remember { mutableStateOf(false) }
    var selectedReplay by remember { mutableStateOf<DealReplayRecord?>(null) }
    var replaySearchQuery by remember { mutableStateOf("") }
    val explorerReport = remember(stats, registry) { WorldExplorerCalculator.compute(stats, registry) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = {
                    Text(
                        text = strings.profileAndAccessibility,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = strings.close
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .then(if (showBackButton) Modifier.navigationBarsPadding() else Modifier),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Local Profile Card
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HintLabel(
                                label = strings.localPlayerProfile,
                                description = GameplayLocalization.settings("deviceIdentityFormat", activeLocale.code, profile.publicKeyHex.take(16)),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                isHeading = true,
                                icon = Icons.Rounded.Person
                            )
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = {
                                    displayName = it
                                    profileSavedNotice = null
                                },
                                label = { Text(strings.displayName) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onUpdateProfileName(displayName.trim().ifBlank { "Player" })
                                        profileSavedNotice = GameplayLocalization.settings("displayNameSaved", activeLocale.code)
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(strings.saveName)
                                }
                                profileSavedNotice?.let { notice ->
                                    Text(
                                        text = notice,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                    )
                                }
                            }
                        }
                    }
                }

                // Concurrent Paused Matches
                if (pausedMatches.isNotEmpty()) {
                    item { SectionHeading(text = "${strings.pausedMatches} (${pausedMatches.size})") }
                    items(pausedMatches, key = { it.matchId }) { paused ->
                        val pausedTitle = GameBuilder.savedName(paused.presetId, paused.rulesetCode)
                            ?: CatalogLocalizationRegistry.resolvePreset(paused.presetId, activeLocale.code)?.displayName
                            ?: paused.presetId
                        val dealLabel = GameplayLocalization.banner("dealPrefixFormat", activeLocale.code, paused.dealNumber)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = cardBorderStroke()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("$pausedTitle • $dealLabel", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = paused.fairPlayMode.shortBadge,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = { onResumePausedMatch(paused) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text(strings.resume) }
                            }
                        }
                    }
                }

                // Language & System Auto-Detection Selector (Issue #10)
                item(key = "language") {
                    LanguageSettings(uiPrefs.languageTag, detectedSystemLocale, onSelectLanguageTag)
                }

                // Reading and motion needs. "Maximum accessibility" is the three switches below it at once.
                item(key = "accessibility") {
                    SettingsGroup(title = strings.accessibilityAndDisplay, icon = AppIcons.AccessibilityNew) {
                        AccessibleSwitchRow(
                            title = GameplayLocalization.settings("maxAccessibility", activeLocale.code),
                            subtitle = GameplayLocalization.settings("maxAccessibilitySub", activeLocale.code),
                            checked = uiPrefs.maxAccessibility,
                            onCheckedChange = { onUpdateUiPrefs(uiPrefs.withMaxAccessibility(it)) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        AccessibleSwitchRow(
                            title = GameplayLocalization.settings("showDescriptions", activeLocale.code),
                            subtitle = GameplayLocalization.settings("showDescriptionsSub", activeLocale.code),
                            checked = uiPrefs.showDescriptions,
                            onCheckedChange = { onUpdateUiPrefs(uiPrefs.copy(showDescriptions = it)) }
                        )
                        AccessibleSwitchRow(
                            title = strings.highContrastMode,
                            subtitle = GameplayLocalization.settings("highContrastSub", activeLocale.code),
                            checked = uiPrefs.highContrast,
                            onCheckedChange = { onUpdateUiPrefs(uiPrefs.copy(highContrast = it)) }
                        )
                        AccessibleSwitchRow(
                            title = strings.reduceMotion,
                            subtitle = GameplayLocalization.settings("reduceMotionSub", activeLocale.code),
                            checked = uiPrefs.reduceMotion,
                            onCheckedChange = { onUpdateUiPrefs(uiPrefs.copy(reduceMotion = it)) }
                        )
                    }
                }

                // How the app and its cards look
                item(key = "appearance") {
                    SettingsGroup(
                        title = GameplayLocalization.settings("appearanceGroup", activeLocale.code),
                        icon = AppIcons.Palette
                    ) {
                        AppearanceSettings(
                            themeMode = uiPrefs.themeMode,
                            skin = uiPrefs.preferredSkin,
                            felt = uiPrefs.feltTheme,
                            cardBack = uiPrefs.cardBackPattern,
                            onThemeMode = { onUpdateUiPrefs(uiPrefs.copy(themeMode = it)) },
                            onSkin = { onUpdateUiPrefs(uiPrefs.copy(preferredSkin = it)) },
                            onFelt = { onUpdateUiPrefs(uiPrefs.copy(feltTheme = it)) },
                            onCardBack = { onUpdateUiPrefs(uiPrefs.copy(cardBackPattern = it)) }
                        )
                    }
                }

                // Pace, help and feedback while a game is on
                item(key = "at-the-table") {
                    SettingsGroup(
                        title = GameplayLocalization.settings("atTheTable", activeLocale.code),
                        icon = AppIcons.GridView
                    ) {
                        AiPaceField(paceMs = uiPrefs.aiPaceMs, onSelect = { onUpdateUiPrefs(uiPrefs.copy(aiPaceMs = it)) })
                        AccessibleSwitchRow(
                            title = GameplayLocalization.settings("cardPointOverlay", activeLocale.code),
                            subtitle = GameplayLocalization.settings("cardPointOverlaySub", activeLocale.code),
                            checked = uiPrefs.learnerOverlay.showCardPointValues,
                            onCheckedChange = {
                                onUpdateUiPrefs(uiPrefs.copy(learnerOverlay = uiPrefs.learnerOverlay.copy(showCardPointValues = it)))
                            }
                        )
                        AccessibleSwitchRow(
                            title = GameplayLocalization.settings("hanafudaOverlay", activeLocale.code),
                            subtitle = GameplayLocalization.settings("hanafudaOverlaySub", activeLocale.code),
                            checked = uiPrefs.learnerOverlay.showHanafudaMonthAndTier,
                            onCheckedChange = {
                                onUpdateUiPrefs(uiPrefs.copy(learnerOverlay = uiPrefs.learnerOverlay.copy(showHanafudaMonthAndTier = it)))
                            }
                        )
                        AccessibleSwitchRow(
                            title = GameplayLocalization.settings("liveHandPreview", activeLocale.code),
                            subtitle = GameplayLocalization.settings("liveHandPreviewSub", activeLocale.code),
                            checked = uiPrefs.learnerOverlay.showHandRankHelper,
                            onCheckedChange = {
                                onUpdateUiPrefs(uiPrefs.copy(learnerOverlay = uiPrefs.learnerOverlay.copy(showHandRankHelper = it)))
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        AccessibleSwitchRow(
                            title = strings.tableSoundEffects,
                            subtitle = GameplayLocalization.settings("soundSub", activeLocale.code),
                            checked = uiPrefs.soundEnabled,
                            onCheckedChange = { onUpdateUiPrefs(uiPrefs.copy(soundEnabled = it)) }
                        )
                        AccessibleSwitchRow(
                            title = strings.hapticFeedback,
                            subtitle = GameplayLocalization.settings("hapticSub", activeLocale.code),
                            checked = uiPrefs.hapticsEnabled,
                            onCheckedChange = { onUpdateUiPrefs(uiPrefs.copy(hapticsEnabled = it)) }
                        )
                    }
                }

                // Privacy, Security & Discovery Settings (off by default)
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = GameplayLocalization.app("privacySecurityDiscovery", uiLoc))
                            AccessibleSwitchRow(
                                title = GameplayLocalization.app("autoScanFormat", uiLoc, scannedRadios(radios, uiLoc)),
                                subtitle = GameplayLocalization.app("automaticallyScanLocalForNearbyFormat", uiLoc, scannedRadios(radios, uiLoc)),
                                checked = networkSettings.autoScanWifiAndBluetooth,
                                onCheckedChange = { enable ->
                                    if (!enable) {
                                        discoveryPermissionNotice = null
                                        onUpdateNetworkSettings(networkSettings.copy(autoScanWifiAndBluetooth = false))
                                    } else {
                                        permissionGate.runWithPermissions(
                                            permissions = AppPermissions.lobbyScanPermissionsForSdk(radios = radios),
                                            onDenied = { missing ->
                                                val desc = AppPermissions.describeMissingPermissions(missing, uiLoc)
                                                discoveryPermissionNotice = GameplayLocalization.app("permissionIsRequiredBeforeAutoFormat", uiLoc, desc, scannedRadios(radios, uiLoc))
                                                onUpdateNetworkSettings(networkSettings.copy(autoScanWifiAndBluetooth = false))
                                            },
                                            onGranted = {
                                                discoveryPermissionNotice = null
                                                onUpdateNetworkSettings(networkSettings.copy(autoScanWifiAndBluetooth = true))
                                            }
                                        )
                                    }
                                }
                            )
                            AccessibleSwitchRow(
                                title = GameplayLocalization.app("autoRefreshOnlinePublicRooms", uiLoc),
                                subtitle = GameplayLocalization.app("automaticallyQueryTheRelayServer", uiLoc),
                                checked = networkSettings.autoRefreshOnlineRooms,
                                onCheckedChange = { enable ->
                                    onUpdateNetworkSettings(networkSettings.copy(autoRefreshOnlineRooms = enable))
                                }
                            )
                            AccessibleSwitchRow(
                                title = GameplayLocalization.app("screenPrivacyBlockScreenshotsRecents", uiLoc),
                                subtitle = GameplayLocalization.app("preventsAndroidScreenshotsScreenRecording", uiLoc),
                                checked = uiPrefs.screenPrivacyEnabled,
                                onCheckedChange = { enable ->
                                    onUpdateUiPrefs(uiPrefs.copy(screenPrivacyEnabled = enable))
                                }
                            )
                            discoveryPermissionNotice?.let { notice ->
                                Text(
                                    text = notice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            }
                            HorizontalDivider()
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showRotateKeyConfirm = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.app("rotateLocalIdentityKey", uiLoc))
                                }
                                OutlinedButton(
                                    onClick = { showEraseDataConfirm = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.app("eraseAllLocalData", uiLoc), color = MaterialTheme.colorScheme.error)
                                }
                            }
                            privacyActionNotice?.let { notice ->
                                Text(
                                    text = notice,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            }
                        }
                    }
                }

                // Custom Signaling & TURN Server Settings
                item {
                    ExpandableSettingsGroup(title = strings.signalingAndTurn, icon = AppIcons.Wifi) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = signalingUrl,
                                onValueChange = {
                                    signalingUrl = it
                                    networkSavedNotice = null
                                },
                                label = { Text(GameplayLocalization.settings("signalingUrlLabel", activeLocale.code)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (NetworkSettings.isInsecureRemoteRelayUrl(signalingUrl)) {
                                Text(
                                    text = GameplayLocalization.app("warningUnencryptedWsHttpUrls", uiLoc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            OutlinedTextField(
                                value = turnUrl,
                                onValueChange = {
                                    turnUrl = it
                                    networkSavedNotice = null
                                },
                                label = { Text(GameplayLocalization.settings("turnRelayUrlLabel", activeLocale.code)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onUpdateNetworkSettings(networkSettings.copy(signalingServerUrl = signalingUrl, turnUrl = turnUrl))
                                        networkSavedNotice = GameplayLocalization.settings("networkSaved", activeLocale.code)
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text(strings.saveSettings) }
                                networkSavedNotice?.let { notice ->
                                    Text(
                                        text = notice,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                    )
                                }
                            }
                        }
                    }
                }

                // Visual Stats Dashboard & "World Explorer" Catalog Progression (Issue #63)
                item {
                    val filteredReplays = remember(dealHistory, replaySearchQuery, activeLocale.code) {
                        WorldExplorerCalculator.filterReplays(dealHistory, replaySearchQuery) { pid ->
                            CatalogLocalizationRegistry.resolvePreset(pid, activeLocale.code)?.displayName ?: pid
                        }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke(emphasized = explorerReport.totalDealsPlayed > 0)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = strings.localCompetitiveStats)

                            // Top KPI tiles: Win Rate, Deals Played, Best Streak, Games Explored
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "${explorerReport.winRatePercent}%",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = GameplayLocalization.settings("winRateLabel", activeLocale.code),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "${explorerReport.totalDealsPlayed}",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = GameplayLocalization.settings("dealsPlayedLabel", activeLocale.code),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "${explorerReport.bestWinStreak}",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        Text(
                                            text = GameplayLocalization.settings("bestStreakLabel", activeLocale.code),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }

                            // World Explorer Catalog Mastery
                            HorizontalDivider()
                            val regionsExplored = explorerReport.playedRegions.count { it.playedCount > 0 }
                            val familiesExplored = explorerReport.playedFamilies.count { it.playedCount > 0 }
                            val decksExplored = explorerReport.playedDeckSystems.count { it.playedCount > 0 }
                            Text(
                                text = GameplayLocalization.settings("worldExplorerTitle", activeLocale.code),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = GameplayLocalization.settings(
                                    "worldExplorerSummaryFormat",
                                    activeLocale.code,
                                    explorerReport.playedPresetCount,
                                    explorerReport.totalPresetCount,
                                    regionsExplored,
                                    explorerReport.playedRegions.size,
                                    decksExplored,
                                    explorerReport.playedDeckSystems.size
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = {
                                    if (explorerReport.totalPresetCount > 0) {
                                        explorerReport.playedPresetCount.toFloat() / explorerReport.totalPresetCount.toFloat()
                                    } else 0f
                                },
                                modifier = Modifier.fillMaxWidth().height(8.dp)
                            )
                            // Region mastery chips
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                for (reg in explorerReport.playedRegions) {
                                    val label = CatalogLocalizationRegistry.resolveFacetValue(
                                        com.cardgames.core.catalog.CatalogFacets.REGION,
                                        reg.id,
                                        activeLocale.code
                                    )
                                    MetadataPill(text = "$label ${reg.playedCount}/${reg.totalCount}")
                                }
                            }

                            // Family breakdown
                            if (stats.byFamily.isEmpty()) {
                                Text(
                                    text = GameplayLocalization.settings("playDealToRecordStats", activeLocale.code),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = GameplayLocalization.settings(
                                        "familiesExploredFormat",
                                        activeLocale.code,
                                        familiesExplored,
                                        explorerReport.playedFamilies.size
                                    ),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                for ((family, bucket) in stats.byFamily) {
                                    val famLabel = GameplayLocalization.familyName(family, activeLocale.code, family)
                                    Text(
                                        text = GameplayLocalization.settings(
                                            "statsBucketFormat",
                                            activeLocale.code,
                                            famLabel,
                                            bucket.matchesWon,
                                            bucket.matchesLost,
                                            bucket.dealsPlayed,
                                            bucket.bestWinStreak
                                        ),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            if (explorerReport.headToHeadRecords.isNotEmpty()) {
                                HorizontalDivider()
                                Text(
                                    text = GameplayLocalization.settings("headToHeadTitle", activeLocale.code),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                for ((peerKey, rec) in explorerReport.headToHeadRecords.take(5)) {
                                    Text(
                                        text = GameplayLocalization.app("wLDealsFormat", uiLoc, peerKey.take(14), rec.matchesWon, rec.matchesLost, rec.dealsPlayed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            HorizontalDivider()
                            Text(
                                text = GameplayLocalization.settings("recordedReplaysFormat", activeLocale.code, dealHistory.size),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (dealHistory.isNotEmpty()) {
                                OutlinedTextField(
                                    value = replaySearchQuery,
                                    onValueChange = { replaySearchQuery = it },
                                    singleLine = true,
                                    label = { Text(GameplayLocalization.settings("filterReplaysHint", activeLocale.code)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                for (record in filteredReplays.take(8)) {
                                    val recTitle = CatalogLocalizationRegistry.resolvePreset(record.presetId, activeLocale.code)?.displayName
                                        ?: record.presetId
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = GameplayLocalization.settings("replayRowStepsFormat", activeLocale.code, recTitle, record.events.size),
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Text(
                                                text = if (!record.auditDeckCommitmentHash.isNullOrBlank()) {
                                                    GameplayLocalization.settings(
                                                        "auditShaShortFormat",
                                                        activeLocale.code,
                                                        record.auditDeckCommitmentHash!!.take(12)
                                                    )
                                                } else {
                                                    GameplayLocalization.settings("matchIdFormat", activeLocale.code, record.matchId)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { selectedReplay = record },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) { Text(strings.replay) }
                                    }
                                }
                            }
                        }
                    }
                }

                // About, Open-Source Licenses, Bundled Font Notices & Trademarks
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = GameplayLocalization.app("aboutLegal", uiLoc))
                            Text(
                                text = if (radios.nearby) {
                                    GameplayLocalization.app("multiplayerCardGamesMitLicense", uiLoc)
                                } else {
                                    GameplayLocalization.app("multiplayerCardGamesMitLicenseIncludes", uiLoc)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showPrivacyPolicyDialog = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.app("privacyPolicy", uiLoc))
                                }
                                OutlinedButton(
                                    onClick = { showLicensesDialog = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.app("licensesCopyrightsTrademarks", uiLoc))
                                }
                                val uriHandler = LocalUriHandler.current
                                OutlinedButton(
                                    // A device without a browser has nothing to open these with.
                                    onClick = { runCatching { uriHandler.openUri(ProjectLinks.REPOSITORY) } },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.app("sourceCode", uiLoc))
                                }
                                OutlinedButton(
                                    onClick = { runCatching { uriHandler.openUri(ProjectLinks.REPORT_PROBLEM) } },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(GameplayLocalization.app("reportProblem", uiLoc))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRotateKeyConfirm) {
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { showRotateKeyConfirm = false },
            title = { Text(GameplayLocalization.app("rotateLocalIdentityKeyQuestion", uiLoc), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    GameplayLocalization.app("generatesABrandNewEd25519", uiLoc)
                )
            },
            confirmButton = {
                Button(onClick = {
                    showRotateKeyConfirm = false
                    // Only confirm success when the key was actually rotated (failures are reported separately).
                    if (onRotateIdentityKey()) {
                        privacyActionNotice = GameplayLocalization.app("newLocalEd25519IdentityKey", uiLoc)
                    }
                }) { Text(GameplayLocalization.app("rotateKey", uiLoc)) }
            },
            dismissButton = {
                TextButton(onClick = { showRotateKeyConfirm = false }) { Text(GameplayLocalization.ui("cancel", uiLoc)) }
            }
        )
    }

    if (showEraseDataConfirm) {
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { showEraseDataConfirm = false },
            title = { Text(GameplayLocalization.app("eraseAllLocalDataQuestion", uiLoc), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    GameplayLocalization.app("permanentlyDeletesAllLocalStats", uiLoc)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEraseDataConfirm = false
                        if (onEraseAllLocalData()) {
                            privacyActionNotice = GameplayLocalization.app("allLocalAppDataErased", uiLoc)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(GameplayLocalization.app("eraseEverything", uiLoc)) }
            },
            dismissButton = {
                TextButton(onClick = { showEraseDataConfirm = false }) { Text(GameplayLocalization.ui("cancel", uiLoc)) }
            }
        )
    }

    if (showPrivacyPolicyDialog) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyPolicyDialog = false })
    }

    if (showLicensesDialog) {
        LicensesAndAttributionsDialog(onDismiss = { showLicensesDialog = false })
    }

    selectedReplay?.let { record ->
        DealReplayViewerDialog(
            record = record,
            skin = uiPrefs.preferredSkin,
            onDismiss = { selectedReplay = null }
        )
    }
}

/** A compact menu for one Seat's connection, grouped by Local / Same-room / Remote. */
@Composable
fun SeatConnectionPicker(
    seatLabel: String,
    selected: com.cardgames.core.multiplayer.ConnectionKind,
    choices: List<com.cardgames.core.multiplayer.ConnectionKind>,
    onSelect: (com.cardgames.core.multiplayer.ConnectionKind) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val uiLoc = LocalAppLocale.current.code
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                .semantics { contentDescription = GameplayLocalization.app("connectionFormat", uiLoc, seatLabel, connectionBucketLabel(selected.bucket, uiLoc), connectionLabel(selected, uiLoc)) }
        ) {
            Text(
                text = "${connectionBucketLabel(selected.bucket, uiLoc)} · ${connectionLabel(selected, uiLoc)}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (bucket in com.cardgames.core.multiplayer.ConnectionBucket.entries) {
                val inBucket = choices.filter { it.bucket == bucket }
                if (inBucket.isEmpty()) continue
                Text(
                    text = connectionBucketLabel(bucket, uiLoc),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
                for (kind in inBucket) {
                    DropdownMenuItem(
                        text = { Text(kind.label) },
                        leadingIcon = if (kind == selected) {
                            { Icon(Icons.Rounded.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            open = false
                            onSelect(kind)
                        }
                    )
                }
            }
        }
    }
}


/** Lobby card for the rules review: blocking problems, then balance warnings. */
@Composable
private fun RuleAdviceBanner(
    advice: List<RuleAdvice>,
    localeCode: String
) {
    val blocked = advice.filter { it.blocking }
    val warnings = advice.filterNot { it.blocking }
    val container = if (blocked.isNotEmpty()) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val onContainer = if (blocked.isNotEmpty()) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = container,
        border = cardBorderStroke(emphasized = blocked.isNotEmpty())
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (blocked.isNotEmpty()) {
                Text(
                    text = GameplayLocalization.text("ruleAdvice", "blockedHeading", localeCode),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = onContainer
                )
                blocked.forEach { Text("• ${it.message}", style = MaterialTheme.typography.bodySmall, color = onContainer) }
            }
            if (warnings.isNotEmpty()) {
                Text(
                    text = GameplayLocalization.text("ruleAdvice", "warningsHeading", localeCode),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = onContainer
                )
                warnings.forEach { Text("• ${it.message}", style = MaterialTheme.typography.bodySmall, color = onContainer) }
            }
        }
    }
}
