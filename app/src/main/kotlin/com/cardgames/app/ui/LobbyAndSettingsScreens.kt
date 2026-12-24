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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme
import com.cardgames.app.data.UiPreferences
import com.cardgames.app.network.AppPermissions
import com.cardgames.app.network.MultiplayerRoomState
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.FamilyRegistry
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
    /** Connections each human Seat can use when Players pick their own (empty hides the option). */
    seatConnectionChoices: List<com.cardgames.core.multiplayer.ConnectionKind> = emptyList(),
    /** Starts a table where each Player has their own connection; returns why it can't start. */
    onStartMixedMatch: ((Ruleset, List<Seat>, Map<Int, com.cardgames.core.multiplayer.ConnectionKind>) -> String?)? = null
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val allModes = remember(preset.id) { preset.allSupportedPlayModes() }
    val basePresetName = remember(preset.id, activeLocale.code) {
        com.cardgames.core.catalog.CatalogLocalizationRegistry.resolvePreset(preset.id, activeLocale.code)?.displayName
            ?: preset.displayName
    }
    val localizedPresetName = customName?.takeIf { it.isNotBlank() } ?: basePresetName
    var ruleset by remember(initialRuleset) { mutableStateOf(initialRuleset) }
    var selectedPlayMode by remember(preset, initialPlayMode) {
        mutableStateOf(
            when {
                initialPlayMode != null && initialPlayMode in allModes -> initialPlayMode
                PlayMode.SOLO_AI in allModes -> PlayMode.SOLO_AI
                else -> allModes.first()
            }
        )
    }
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
                            importError = "Share code is for ${imported.presetId}, not $localizedPresetName"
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
    val simplifiedNotice = remember(preset.id, activeLocale.code) {
        com.cardgames.core.catalog.RulesFidelityCatalog.notice(preset.id, activeLocale.code) { targetId ->
            CatalogLocalizationRegistry.resolvePreset(targetId, activeLocale.code)?.displayName ?: targetId
        }
    }
    val groupedRules = remember(preset.id) {
        // Only house rules that change play for this preset (family-wide rules for other engines are hidden).
        val visible = HouseRuleAdvisor.visibleSpecs(preset)
        val specs = if (preset.familyId == com.cardgames.core.families.PokerVyingEngine.FAMILY_ID) {
            visible.filterNot { it.key == "bankruptcyMode" }
        } else {
            visible
        }
        HouseRuleGrouper.group(specs)
    }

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
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics {
                                stateDescription = if (isFavorite) "Saved to favorites" else "Not saved"
                            }
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else AppIcons.StarBorder,
                            contentDescription = localizedPresetName,
                            tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showHistoryDialog = true },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.HistoryEdu, contentDescription = strings.historyAndFacts)
                    }
                    TextButton(
                        onClick = { onOpenTutorial(preset, ruleset) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.School, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.tutorial)
                    }
                }
            )
        }
    ) { padding ->
        if (showHistoryDialog) {
            GameHistoryAndFactsDialog(
                preset = preset,
                onOpenTutorial = { onOpenTutorial(preset, ruleset) },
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
                    .widthIn(max = 720.dp)
                    .navigationBarsPadding(),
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

                // Rules review notices: simplified-rules notice, blocking problems and balance warnings.
                if (simplifiedNotice != null || ruleAdvice.isNotEmpty()) {
                    item(key = "rule-advice-banner") {
                        RuleAdviceBanner(
                            simplifiedNotice = simplifiedNotice,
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

                // Quick Guide Strip inside each game's page: Tutorial, History & Facts, Glossary, and Rename
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "game-tutorial") {
                            FilledTonalButton(
                                onClick = { onOpenTutorial(preset, ruleset) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(AppIcons.School, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.tutorial)
                            }
                        }
                        item(key = "game-history") {
                            OutlinedButton(
                                onClick = { showHistoryDialog = true },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(AppIcons.HistoryEdu, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.historyAndFacts)
                            }
                        }
                        item(key = "game-glossary") {
                            OutlinedButton(
                                onClick = {
                                    if (onOpenGlossary != null) onOpenGlossary() else showGlossaryDialog = true
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(AppIcons.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.glossary)
                            }
                        }
                        item(key = "game-rename") {
                            OutlinedButton(
                                onClick = { showRenameDialog = true },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (customName.isNullOrBlank()) {
                                        GameplayLocalization.ui("rename", activeLocale.code)
                                    } else {
                                        GameplayLocalization.ui("namePrefixFormat", activeLocale.code, customName)
                                    }
                                )
                            }
                        }
                    }
                }

                // Plain-language Fair-Play Mode Card (zero jargon)
                item {
                    val isPrivate = fairPlay == FairPlayMode.PRIVATE_SHUFFLING
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = cardBorderStroke()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (isPrivate) AppIcons.VerifiedUser else AppIcons.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = GameplayLocalization.fairPlayTitle(fairPlay.name, activeLocale.code, fairPlay.title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = GameplayLocalization.fairPlayExplanation(fairPlay.name, activeLocale.code, fairPlay.plainEnglishExplanation),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }

                // Live Estimated Time Card (adjusts dynamically with House Rules, Deck, Suits & Seats)
                item(key = "estimated-game-time") {
                    EstimatedTimeCard(estimate = timeEstimate)
                }

                // Game Balance chart (Luck / Strategy / Speed / Bluffing), live with the table's house rules
                item(key = "game-balance") {
                    GameBalanceCard(preset = preset, ruleset = ruleset, onRulesetChange = { ruleset = it })
                }

                // Play Mode Selector
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeading(text = strings.playMode)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(allModes) { mode ->
                                val label = GameplayLocalization.playModeLabel(mode.name, activeLocale.code, mode.name)
                                FilterChip(
                                    selected = selectedPlayMode == mode && !usePerPlayer,
                                    onClick = {
                                        selectedPlayMode = mode
                                        perPlayerConnections = false
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                        if (canPickPerPlayer) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Each player picks their connection", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Mix this screen, same-room and remote players at one table, and switch mid-match.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = usePerPlayer,
                                    onCheckedChange = { on ->
                                        perPlayerConnections = on
                                        mixedStartError = null
                                        if (on && selectedPlayMode == PlayMode.SPLIT_TABLE) {
                                            selectedPlayMode = if (PlayMode.PASS_AND_PLAY in allModes) PlayMode.PASS_AND_PLAY else allModes.first()
                                        }
                                    },
                                    modifier = Modifier.semantics { contentDescription = "Each player picks their connection" }
                                )
                            }
                        }
                    }
                }

                // Seat Count, Match Mode (Structured vs Drop-In), Turn Timer & AI Difficulty Tier
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(strings.tableSeats, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (selectedPlayMode == PlayMode.SPLIT_TABLE && isExpandedWidth) {
                                            "$seatCount (${preset.minPlayers}–$maxSeatsForMode • ${GameplayLocalization.ui("tabletSplitMode", activeLocale.code)})"
                                        } else {
                                            "$seatCount (${preset.minPlayers}–$maxSeatsForMode)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalIconButton(
                                        onClick = { if (seatCount > preset.minPlayers) seatCount-- },
                                        enabled = seatCount > preset.minPlayers,
                                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    ) {
                                        Icon(AppIcons.Remove, contentDescription = "-")
                                    }
                                    FilledTonalIconButton(
                                        onClick = { if (seatCount < maxSeatsForMode) seatCount++ },
                                        enabled = seatCount < maxSeatsForMode,
                                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = "+")
                                    }
                                }
                            }

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    FilterChip(
                                        selected = ruleset.matchMode == MatchMode.STRUCTURED,
                                        onClick = { ruleset = ruleset.copy(matchMode = MatchMode.STRUCTURED, ruleLockEnabled = true) },
                                        label = { Text(GameplayLocalization.playModeLabel(MatchMode.STRUCTURED.name, activeLocale.code)) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = ruleset.matchMode == MatchMode.DROP_IN,
                                        onClick = { ruleset = ruleset.copy(matchMode = MatchMode.DROP_IN, ruleLockEnabled = false) },
                                        label = { Text(GameplayLocalization.playModeLabel(MatchMode.DROP_IN.name, activeLocale.code)) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }

                            // Turn Timer & Blind Escalation Picker (Issue #54)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = GameplayLocalization.ui("turnTimerLabel", activeLocale.code),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val timerOptions = com.cardgames.core.catalog.BalanceHouseRules.TURN_TIMER_CHOICES
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(timerOptions) { secs ->
                                        val selected = if (secs == 0) !ruleset.turnTimer.enabled
                                            else ruleset.turnTimer.enabled && ruleset.turnTimer.secondsPerTurn == secs
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                ruleset = ruleset.copy(
                                                    turnTimer = ruleset.turnTimer.copy(
                                                        enabled = secs > 0,
                                                        secondsPerTurn = if (secs > 0) secs else 30
                                                    )
                                                )
                                            },
                                            label = {
                                                Text(
                                                    if (secs == 0) GameplayLocalization.ui("timerOff", activeLocale.code)
                                                    else "${secs}s"
                                                )
                                            },
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                        )
                                    }
                                }
                                if (preset.familyId == com.cardgames.core.families.PokerVyingEngine.FAMILY_ID) {
                                    Text(
                                        text = GameplayLocalization.ui("blindEscalationLabel", activeLocale.code),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val blindOptions = listOf<Int?>(null, 5, 10, 15)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(blindOptions) { mins ->
                                            FilterChip(
                                                selected = ruleset.turnTimer.blindEscalationMinutes == mins,
                                                onClick = {
                                                    ruleset = ruleset.copy(
                                                        turnTimer = ruleset.turnTimer.copy(blindEscalationMinutes = mins)
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        if (mins == null) GameplayLocalization.ui("timerOff", activeLocale.code)
                                                        else GameplayLocalization.ui("everyMinutesFormat", activeLocale.code, mins)
                                                    )
                                                },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                            // Interactive Table Roster: Mixed Human + AI Seats, Editable Human Names & Monospace Emoji Bots
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = GameplayLocalization.ui("tableRoster", activeLocale.code),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val humanTotal = (0 until seatCount).count { !isSeatAi(it) }
                                    val botTotal = seatCount - humanTotal
                                    Text(
                                        text = GameplayLocalization.ui("humansBotsFormat", activeLocale.code, humanTotal, botTotal),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = GameplayLocalization.ui("botReservedNotice", activeLocale.code, BotIdentityCatalog.BOT_EMOJI),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                for (idx in 0 until seatCount) {
                                    val seatAi = isSeatAi(idx)
                                    val currentBotName = botSeatNames[idx] ?: BotIdentityCatalog.nextRandomBotName(
                                        excludeNames = botSeatNames.values.toSet()
                                    ).also { botSeatNames = botSeatNames + (idx to it) }
                                    val fallbackPlayerName = GameplayLocalization.ui("playerNumberFormat", activeLocale.code, idx + 1)
                                    val currentHumanName = humanSeatNames[idx] ?: if (idx == 0) {
                                        BotIdentityCatalog.sanitizeHumanName(localProfile.displayName, fallbackPlayerName)
                                    } else {
                                        fallbackPlayerName
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = MaterialTheme.shapes.small,
                                            color = if (idx == 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Text(
                                                text = "S${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (idx == 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                            )
                                        }
                                        if (seatAi) {
                                            Surface(
                                                shape = MaterialTheme.shapes.small,
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                border = cardBorderStroke(),
                                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = currentBotName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    IconButton(
                                                        onClick = {
                                                            val nextName = BotIdentityCatalog.nextRandomBotName(
                                                                excludeNames = botSeatNames.values.toSet()
                                                            )
                                                            botSeatNames = botSeatNames + (idx to nextName)
                                                        },
                                                        modifier = Modifier.size(36.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = AppIcons.Shuffle,
                                                            contentDescription = currentBotName,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            OutlinedTextField(
                                                value = currentHumanName,
                                                onValueChange = { raw ->
                                                    humanSeatNames = humanSeatNames + (idx to raw.take(28))
                                                },
                                                placeholder = {
                                                    Text(
                                                        if (idx == 0) {
                                                            GameplayLocalization.ui("yourNamePlaceholder", activeLocale.code)
                                                        } else {
                                                            fallbackPlayerName
                                                        }
                                                    )
                                                },
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (idx > 0 && selectedPlayMode != PlayMode.SPLIT_TABLE) {
                                            FilterChip(
                                                selected = seatAi,
                                                onClick = {
                                                    seatIsAiOverrides = seatIsAiOverrides + (idx to !seatAi)
                                                },
                                                label = {
                                                    Text(
                                                        text = if (seatAi) {
                                                            GameplayLocalization.ui("botLabel", activeLocale.code)
                                                        } else {
                                                            GameplayLocalization.ui("humanLabel", activeLocale.code)
                                                        },
                                                        fontFamily = if (seatAi) FontFamily.Monospace else FontFamily.Default
                                                    )
                                                },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        } else if (idx == 0) {
                                            Text(
                                                text = GameplayLocalization.ui("hostLabel", activeLocale.code),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    if (usePerPlayer && idx > 0 && !seatAi) {
                                        SeatConnectionPicker(
                                            seatLabel = "S${idx + 1}",
                                            selected = seatKinds[idx] ?: com.cardgames.core.multiplayer.ConnectionKind.PASS_AND_PLAY,
                                            choices = seatConnectionChoices,
                                            onSelect = { kind ->
                                                seatKinds = seatKinds + (idx to kind)
                                                mixedStartError = null
                                            },
                                            modifier = Modifier.fillMaxWidth().padding(start = 40.dp)
                                        )
                                    }
                                }
                            }

                            if (anyAiSeat) {
                                val aiDiffLabel = GameplayLocalization.ui("aiDifficultyFormat", activeLocale.code, aiTier, localProfile.displayName)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = aiDiffLabel,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Slider(
                                        value = aiTier.toFloat(),
                                        onValueChange = {
                                            val next = it.toInt().coerceIn(1, 10)
                                            aiTier = next
                                            onAiTierChanged(next)
                                        },
                                        valueRange = 1f..10f,
                                        steps = 8,
                                        modifier = Modifier.semantics {
                                            contentDescription = aiDiffLabel
                                        }
                                    )
                                }
                            }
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
                                    Text(
                                        text = GameplayLocalization.ui("whenOutOfChips", activeLocale.code),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val bankruptcySpec = remember(preset.id) {
                                        preset.houseRuleSpecs.firstOrNull { it.key == "bankruptcyMode" }
                                            ?: HouseRuleSpec(
                                                key = "bankruptcyMode",
                                                label = "Bankruptcy Mode",
                                                description = "",
                                                allowedValues = listOf("ELIMINATE", "BANK_LOAN", "PEER_OR_BANK_LOAN", "UNLIMITED_REBUY"),
                                                defaultValue = "UNLIMITED_REBUY"
                                            )
                                    }
                                    val modeKeys = listOf("ELIMINATE", "BANK_LOAN", "PEER_OR_BANK_LOAN", "UNLIMITED_REBUY")
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        for (modeKey in modeKeys) {
                                            FilterChip(
                                                selected = activeBankruptcy == modeKey,
                                                onClick = { ruleset = ruleset.withHouseRule("bankruptcyMode", modeKey) },
                                                label = { Text(HouseRuleFormatter.formatOptionLabel(bankruptcySpec, modeKey, activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Grouped House Rules with named toggle buttons where appropriate (Issues #30, #38)
                if (groupedRules.isNotEmpty()) {
                    item {
                        val localizedRange = timeEstimate.formattedRange(activeLocale.code)
                        val localizedDelta = timeEstimate.deltaSummary(activeLocale.code)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionHeading(text = strings.houseRules)
                            MetadataPill(
                                text = localizedDelta?.let { "$localizedRange ($it)" } ?: localizedRange,
                                icon = AppIcons.Schedule
                            )
                        }
                    }
                    items(groupedRules, key = { "hr-group-${it.id}" }) { group ->
                        val hasActiveGroupTransform = group.specs.any { spec ->
                            val cur = ruleset.stringRule(spec.key, spec.defaultValue)
                            HouseRuleTransformationCatalog.ruleSubtextForValue(preset, spec.key, cur) != null
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = cardBorderStroke(emphasized = hasActiveGroupTransform)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = HouseRuleFormatter.formatGroupTitle(group, activeLocale.code),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.semantics { heading() }
                                    )
                                    Text(
                                        text = HouseRuleFormatter.formatGroupSubtitle(group, activeLocale.code),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (group.useNamedToggleButtons && group.specs.all { HouseRuleGrouper.isBooleanSpec(it) }) {
                                    // Compact named toggle buttons (e.g., Wild Card names, Slap Patterns, Action Twists)
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        for (spec in group.specs) {
                                            val current = ruleset.stringRule(spec.key, spec.defaultValue)
                                            val enabled = current == "true"
                                            FilterChip(
                                                selected = enabled,
                                                onClick = {
                                                    ruleset = ruleset.withHouseRule(spec.key, (!enabled).toString())
                                                },
                                                leadingIcon = if (enabled) {
                                                    {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Check,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                } else null,
                                                label = { Text(HouseRuleFormatter.formatShortButtonLabel(spec, activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                    }

                                    // Concise summary of active toggles in this button group + any transformation subtexts
                                    val enabledNames = group.specs.filter {
                                        ruleset.stringRule(it.key, it.defaultValue) == "true"
                                    }.map { HouseRuleFormatter.formatShortButtonLabel(it, activeLocale.code) }
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = if (enabledNames.isEmpty()) {
                                                GameplayLocalization.ui("noneActiveTap", activeLocale.code)
                                            } else {
                                                GameplayLocalization.ui("activePrefixFormat", activeLocale.code, enabledNames.joinToString(" • "))
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        )
                                    }

                                    for (spec in group.specs) {
                                        val current = ruleset.stringRule(spec.key, spec.defaultValue)
                                        val ruleHint = HouseRuleTransformationCatalog.hintForRuleRow(preset, spec, current)
                                        val isTransformActive = HouseRuleTransformationCatalog.ruleSubtextForValue(preset, spec.key, current) != null
                                        if (ruleHint != null) {
                                            Text(
                                                text = if (isTransformActive) {
                                                    GameplayLocalization.ui("activeVariantFormat", activeLocale.code, ruleHint.reason)
                                                } else {
                                                    GameplayLocalization.ui("variantNoteFormat", activeLocale.code, ruleHint.reason)
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (isTransformActive) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isTransformActive) {
                                                    MaterialTheme.colorScheme.tertiary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                } else {
                                    group.specs.forEachIndexed { idx, spec ->
                                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        val current = ruleset.stringRule(spec.key, spec.defaultValue)
                                        val localizedTitle = HouseRuleFormatter.formatRuleTitle(spec, activeLocale.code)
                                        val localizedDesc = HouseRuleFormatter.formatRuleDescription(spec, activeLocale.code)
                                        val selectionExplanation = HouseRuleFormatter.explainSelection(spec, current, activeLocale.code)
                                        val ruleHint = HouseRuleTransformationCatalog.hintForRuleRow(preset, spec, current)
                                        val isTransformActive = HouseRuleTransformationCatalog.ruleSubtextForValue(preset, spec.key, current) != null

                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (HouseRuleGrouper.isBooleanSpec(spec)) {
                                                AccessibleSwitchRow(
                                                    title = localizedTitle,
                                                    subtitle = localizedDesc,
                                                    checked = current == "true",
                                                    onCheckedChange = { ruleset = ruleset.withHouseRule(spec.key, it.toString()) }
                                                )
                                            } else {
                                                Text(localizedTitle, style = MaterialTheme.typography.titleSmall)
                                                Text(
                                                    text = localizedDesc,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                if (spec.allowedValues.isNotEmpty()) {
                                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        items(spec.allowedValues) { value ->
                                                            FilterChip(
                                                                selected = current == value,
                                                                onClick = { ruleset = ruleset.withHouseRule(spec.key, value) },
                                                                label = { Text(HouseRuleFormatter.formatOptionLabel(spec, value, activeLocale.code)) },
                                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = MaterialTheme.shapes.small,
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                                            ) {
                                                Text(
                                                    text = selectionExplanation,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                            if (ruleHint != null) {
                                                Text(
                                                    text = if (isTransformActive) {
                                                        GameplayLocalization.ui("activeVariantFormat", activeLocale.code, ruleHint.reason)
                                                    } else {
                                                        GameplayLocalization.ui("variantNoteFormat", activeLocale.code, ruleHint.reason)
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isTransformActive) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (isTransformActive) {
                                                        MaterialTheme.colorScheme.tertiary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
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
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = cardBorderStroke(
                                emphasized = deckTransform != null || copiesTransform != null || selectedSuits.isNotEmpty()
                            )
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Shuffle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = GameplayLocalization.ui("adventurousTitle", activeLocale.code),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = GameplayLocalization.ui("adventurousSubtitle", activeLocale.code),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (allowedCopies.size > 1) {
                                    Text(GameplayLocalization.ui("numberOfDecks", activeLocale.code), style = MaterialTheme.typography.labelLarge)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(allowedCopies) { copies ->
                                            val label = when (copies) {
                                                null -> GameplayLocalization.ui("autoLabel", activeLocale.code)
                                                1 -> GameplayLocalization.time("oneDeck", activeLocale.code)
                                                else -> GameplayLocalization.time("multiDecksFormat", activeLocale.code, copies)
                                            }
                                            FilterChip(
                                                selected = ruleset.deckCopiesOverride == copies,
                                                onClick = { ruleset = ruleset.copy(deckCopiesOverride = copies) },
                                                label = { Text(label) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                    }
                                    if (copiesTransform != null) {
                                        Text(
                                            text = GameplayLocalization.ui("activeVariantFormat", activeLocale.code, copiesTransform.reason),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }

                                if (compatibleDecks.size > 1) {
                                    Text(GameplayLocalization.ui("deckType", activeLocale.code), style = MaterialTheme.typography.labelLarge)
                                    val defaultSuffix = GameplayLocalization.ui("defaultSuffix", activeLocale.code)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(compatibleDecks, key = { it.deckSystemId }) { option ->
                                            val isNative = option.deckSystemId == preset.defaultRuleset.deckSystemId
                                            val deckLabel = GameplayLocalization.deckSwapLabel(option.deckSystemId, activeLocale.code, option.label)
                                            FilterChip(
                                                selected = ruleset.deckSystemId == option.deckSystemId,
                                                onClick = { ruleset = ruleset.copy(deckSystemId = option.deckSystemId) },
                                                label = {
                                                    Text(if (isNative) "$deckLabel ($defaultSuffix)" else deckLabel)
                                                },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                    }
                                    compatibleDecks.firstOrNull { it.deckSystemId == ruleset.deckSystemId }?.let { activeDeck ->
                                        Text(
                                            text = activeDeck.shortNote,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (deckTransform != null) {
                                        Text(
                                            text = GameplayLocalization.ui("activeVariantFormat", activeLocale.code, deckTransform.reason),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }

                                if (supportsCustomSuits) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    val allSuitIds = remember { AdventurousHouseRules.ALL_SUIT_OPTIONS.map { it.id } }
                                    val frenchIds = AdventurousHouseRules.FRENCH_SUIT_IDS
                                    val latinIds = AdventurousHouseRules.LATIN_SUIT_IDS
                                    val swissIds = AdventurousHouseRules.SWISS_SUIT_IDS
                                    val symbolIds = AdventurousHouseRules.SYMBOL_SUIT_IDS
                                    val effectiveSuits = remember(ruleset) { AdventurousHouseRules.effectiveSuits(ruleset) }
                                    val effectiveSuitSet = remember(effectiveSuits) { effectiveSuits.toSet() }

                                    Text(
                                        text = if (selectedSuits.isEmpty()) {
                                            if (effectiveSuits.isNotEmpty()) {
                                                GameplayLocalization.ui("customSuitsDefaultFormat", activeLocale.code, effectiveSuits.size)
                                            } else {
                                                GameplayLocalization.ui("customSuitsUsingDefault", activeLocale.code)
                                            }
                                        } else {
                                            GameplayLocalization.ui("customSuitsSelectedFormat", activeLocale.code, selectedSuits.size, allSuitIds.size)
                                        },
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        item(key = "suits-default") {
                                            FilterChip(
                                                selected = selectedSuits.isEmpty(),
                                                onClick = { ruleset = AdventurousHouseRules.withCustomSuits(ruleset, emptyList()) },
                                                label = { Text(GameplayLocalization.suitGroup("default", activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                        item(key = "suits-french") {
                                            FilterChip(
                                                selected = frenchIds.all { it in effectiveSuitSet },
                                                onClick = { ruleset = AdventurousHouseRules.toggleSuitGroup(ruleset, frenchIds) },
                                                label = { Text(GameplayLocalization.suitGroup("french", activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                        item(key = "suits-latin") {
                                            FilterChip(
                                                selected = latinIds.all { it in effectiveSuitSet },
                                                onClick = { ruleset = AdventurousHouseRules.toggleSuitGroup(ruleset, latinIds) },
                                                label = { Text(GameplayLocalization.suitGroup("latin", activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                        item(key = "suits-swiss") {
                                            FilterChip(
                                                selected = swissIds.all { it in effectiveSuitSet },
                                                onClick = { ruleset = AdventurousHouseRules.toggleSuitGroup(ruleset, swissIds) },
                                                label = { Text(GameplayLocalization.suitGroup("swiss", activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                        item(key = "suits-symbols") {
                                            FilterChip(
                                                selected = symbolIds.all { it in effectiveSuitSet },
                                                onClick = { ruleset = AdventurousHouseRules.toggleSuitGroup(ruleset, symbolIds) },
                                                label = { Text(GameplayLocalization.suitGroup("symbols", activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                        item(key = "suits-all") {
                                            val allSelected = effectiveSuitSet.size == allSuitIds.size
                                            FilterChip(
                                                selected = allSelected,
                                                onClick = {
                                                    ruleset = AdventurousHouseRules.withCustomSuits(
                                                        ruleset,
                                                        if (allSelected) emptyList() else allSuitIds
                                                    )
                                                },
                                                label = { Text(GameplayLocalization.suitGroup("allFormat", activeLocale.code, allSuitIds.size)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                            )
                                        }
                                    }
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        for (suitOpt in AdventurousHouseRules.ALL_SUIT_OPTIONS) {
                                            val isSelected = suitOpt.id in effectiveSuitSet
                                            val localizedSuit = GameplayLocalization.suitName(suitOpt.id, activeLocale.code)
                                            val iconKey = SuitVectorIcons.iconKeyForSuit(suitOpt.id, preferredSkin)
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    ruleset = AdventurousHouseRules.toggleSuit(ruleset, suitOpt.id)
                                                },
                                                leadingIcon = {
                                                    SuitEmblemIcon(
                                                        iconKey = iconKey,
                                                        tint = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                                                        size = 16.dp
                                                    )
                                                },
                                                label = { Text(localizedSuit) },
                                                modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                                            )
                                        }
                                    }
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
                }

                // Live P2P Room, Interactive Ready Checks, Seat Claiming, Spectators & QR Invite (Issues #15, #16, #55, #60)
                if (isP2pMode) {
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
                                            onClick = { onShareInviteText(roomState.inviteUri ?: roomState.roomCode) },
                                            label = { Text(GameplayLocalization.ui("roomCodeBadgeFormat", activeLocale.code, roomState.roomCode)) },
                                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        )
                                    }
                                }
                                Text(
                                    text = roomState.statusMessage,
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
                                            AssistChip(
                                                onClick = {},
                                                label = { Text("$peerName$suffix") },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.Person,
                                                        contentDescription = null,
                                                        tint = if (isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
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

                                    roomState.inviteUri?.let { uri ->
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
                                            text = "LAN Direct IP: $activeLanHostDisplay",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (usbDirectStatus.isNotBlank() && selectedPlayMode == PlayMode.USB_DIRECT_P2P) {
                                        Text(
                                            text = usbDirectStatus,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                onShareInviteText("$localizedPresetName — ${GameplayLocalization.ui("roomCodeBadgeFormat", activeLocale.code, roomState.roomCode)}\n$sharePayload")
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
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = onOpenNfcInvite,
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Icon(AppIcons.Sensors, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("NFC Tap")
                                        }
                                        OutlinedButton(
                                            onClick = onOpenUltrasonicInvite,
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Icon(AppIcons.SignalCellularAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Ultrasonic")
                                        }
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
                                SectionHeading(text = "Local Wi-Fi Browser Host")
                                Text(
                                    text = "Guests on Android, iOS, or laptops on the same Wi-Fi scan the QR code or open the URL in any browser — no app install needed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                            text = "Browser players joined: " + webHostPlayers.entries.joinToString(", ") { "S${it.key + 1} ${it.value}" },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { onShareInviteText("Join $localizedPresetName in your browser:\n$webHostUrl") },
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                                        ) { Text("Share URL") }
                                        OutlinedButton(
                                            onClick = onOpenNfcInvite,
                                            modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                                        ) { Text("NFC") }
                                        OutlinedButton(
                                            onClick = onStopWebHost,
                                            modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                                        ) { Text("Stop") }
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
                                        Text("Start Browser Host Server")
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
                                SectionHeading(
                                    text = if (selectedPlayMode == PlayMode.ULTRASONIC_AUDIO) "Audio / Phone-Call Turn Sync"
                                    else "SMS / MMS / Messenger Turn Sync"
                                )
                                Text(
                                    text = if (selectedPlayMode == PlayMode.ULTRASONIC_AUDIO) {
                                        "Start the deal, play your turn, then transmit compact 4-FSK audio bursts over Silent Ultrasonic, Audible tones, or a live Phone Call."
                                    } else {
                                        "Start the deal, play your turn, then send a compact signed turn link via SMS, MMS (with table snapshot), any messenger, QR code, or NFC tap."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = onOpenImportTurn,
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 46.dp)
                                    ) { Text("Import Turn Code") }
                                    OutlinedButton(
                                        onClick = onOpenNfcInvite,
                                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                                    ) { Text("NFC") }
                                    OutlinedButton(
                                        onClick = onOpenUltrasonicInvite,
                                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                                    ) { Text("Audio") }
                                }
                            }
                        }
                    }
                }

                // Portable Share Code Export / Import with inline validation (WCAG 3.3.1) & In-App QR Scanner (#53)
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = strings.customRulesetPortability)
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
                                            caption = "${strings.houseRules} QR (MCG1)",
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
                                                    importError = "Share code is for ${imported.presetId}, not $localizedPresetName"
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

                item {
                    val canStartTable = (!roomState.isActive || roomState.isHost) && !rulesBlocked
                    ruleAdvice.firstOrNull { it.blocking }?.let { block ->
                        Text(
                            text = block.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    mixedStartError?.let { err ->
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    Button(
                        enabled = canStartTable,
                        onClick = {
                            if (!canStartTable) return@Button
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
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 54.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (canStartTable) {
                                "${strings.startTable} • ${timeEstimate.formattedRange(activeLocale.code)} (${fairPlay.shortBadge})"
                            } else if (roomState.isSpectator) {
                                "Spectating room — waiting for host to start"
                            } else {
                                "Waiting for host to start table…"
                            }
                        )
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
        Column(
            modifier = Modifier.padding(14.dp),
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
                // Language & System Auto-Detection Selector (Issue #10)
                item {
                    val isSystemSelected = uiPrefs.languageTag.equals(
                        CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG,
                        ignoreCase = true
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = cardBorderStroke(emphasized = true)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.Language,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                SectionHeading(text = strings.language)
                            }
                            Text(
                                text = if (isSystemSelected) {
                                    "${strings.systemDefault} (${detectedSystemLocale.nativeLabel}) • ${strings.followSystemSubtitle}"
                                } else {
                                    strings.followSystemSubtitle
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item(key = "lang-system") {
                                    FilterChip(
                                        selected = isSystemSelected,
                                        onClick = { onSelectLanguageTag(CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG) },
                                        label = { Text("${strings.systemDefault} (${detectedSystemLocale.nativeLabel})") },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                                items(CatalogLocalizationRegistry.supportedLocales, key = { "lang-${it.code}" }) { option ->
                                    val chosen = !isSystemSelected && uiPrefs.languageTag.equals(option.code, ignoreCase = true)
                                    FilterChip(
                                        selected = chosen,
                                        onClick = { onSelectLanguageTag(option.code) },
                                        label = { Text(if (option.isRtl) "${option.nativeLabel} (RTL)" else option.nativeLabel) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Accessibility & Display Settings (WCAG AAA High Contrast, Theme, Reduce Motion, Colorblind Deck, Overlays)
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke(emphasized = true)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.AccessibilityNew,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                SectionHeading(text = strings.accessibilityAndDisplay)
                            }

                            Text(strings.themeAppearance, style = MaterialTheme.typography.labelLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(AppThemeMode.entries) { mode ->
                                    val label = when (mode) {
                                        AppThemeMode.SYSTEM -> GameplayLocalization.settings("themeSystem", activeLocale.code)
                                        AppThemeMode.DARK -> GameplayLocalization.settings("themeDark", activeLocale.code)
                                        AppThemeMode.LIGHT -> GameplayLocalization.settings("themeLight", activeLocale.code)
                                    }
                                    FilterChip(
                                        selected = uiPrefs.themeMode == mode,
                                        onClick = { onUpdateUiPrefs(uiPrefs.copy(themeMode = mode)) },
                                        label = { Text(label) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }

                            AccessibleSwitchRow(
                                title = strings.highContrastMode,
                                subtitle = GameplayLocalization.settings("highContrastSub", activeLocale.code),
                                checked = uiPrefs.highContrast,
                                onCheckedChange = { onUpdateUiPrefs(uiPrefs.copy(highContrast = it)) }
                            )
                            HorizontalDivider()
                            AccessibleSwitchRow(
                                title = strings.reduceMotion,
                                subtitle = GameplayLocalization.settings("reduceMotionSub", activeLocale.code),
                                checked = uiPrefs.reduceMotion,
                                onCheckedChange = { onUpdateUiPrefs(uiPrefs.copy(reduceMotion = it)) }
                            )
                            HorizontalDivider()
                            val isColorblindDeck = uiPrefs.preferredSkin == RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST ||
                                uiPrefs.preferredSkin == RegionalSuitSkin.FOUR_COLOR_TOURNAMENT
                            AccessibleSwitchRow(
                                title = strings.colorblindSuits,
                                subtitle = GameplayLocalization.settings("colorblindSub", activeLocale.code),
                                checked = isColorblindDeck,
                                onCheckedChange = { enabled ->
                                    onUpdateUiPrefs(
                                        uiPrefs.copy(
                                            preferredSkin = if (enabled) RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST
                                            else RegionalSuitSkin.FRENCH_CLASSIC
                                        )
                                    )
                                }
                            )

                            Text(GameplayLocalization.settings("regionalSuitSkin", activeLocale.code), style = MaterialTheme.typography.labelLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(RegionalSuitSkin.entries) { skin ->
                                    val fallbackLabel = skin.name.lowercase()
                                        .split("_")
                                        .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                                    val skinLabel = GameplayLocalization.skinName(skin.name, activeLocale.code, fallbackLabel)
                                    FilterChip(
                                        selected = uiPrefs.preferredSkin == skin,
                                        onClick = { onUpdateUiPrefs(uiPrefs.copy(preferredSkin = skin)) },
                                        label = { Text(skinLabel) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }

                            Text(GameplayLocalization.settings("tableFeltTheme", activeLocale.code), style = MaterialTheme.typography.labelLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(TableFeltTheme.entries) { felt ->
                                    val feltLabel = GameplayLocalization.feltThemeName(felt.name, activeLocale.code, felt.defaultLabel)
                                    FilterChip(
                                        selected = uiPrefs.feltTheme == felt,
                                        onClick = { onUpdateUiPrefs(uiPrefs.copy(feltTheme = felt)) },
                                        label = { Text(feltLabel) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }

                            Text(GameplayLocalization.settings("cardBackPattern", activeLocale.code), style = MaterialTheme.typography.labelLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(CardBackPattern.entries) { back ->
                                    val backLabel = GameplayLocalization.cardBackName(back.name, activeLocale.code, back.defaultLabel)
                                    FilterChip(
                                        selected = uiPrefs.cardBackPattern == back,
                                        onClick = { onUpdateUiPrefs(uiPrefs.copy(cardBackPattern = back)) },
                                        label = { Text(backLabel) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }

                            HorizontalDivider()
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
                            HorizontalDivider()
                            Text(GameplayLocalization.settings("paceLabel", activeLocale.code), style = MaterialTheme.typography.labelLarge)
                            val paceChoices = listOf(
                                750L to GameplayLocalization.settings("paceRelaxed", activeLocale.code),
                                380L to GameplayLocalization.settings("paceNormal", activeLocale.code),
                                120L to GameplayLocalization.settings("paceFast", activeLocale.code)
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(paceChoices) { (ms, label) ->
                                    FilterChip(
                                        selected = uiPrefs.aiPaceMs == ms,
                                        onClick = { onUpdateUiPrefs(uiPrefs.copy(aiPaceMs = ms)) },
                                        label = { Text(label) },
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                    )
                                }
                            }
                            HorizontalDivider()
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
                }

                // Local Profile Card
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = strings.localPlayerProfile)
                            Text(
                                text = GameplayLocalization.settings("deviceIdentityFormat", activeLocale.code, profile.publicKeyHex.take(16)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        val pausedTitle = CatalogLocalizationRegistry.resolvePreset(paused.presetId, activeLocale.code)?.displayName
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
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("$label ${reg.playedCount}/${reg.totalCount}") }
                                    )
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
                                        text = "${peerKey.take(14)}: ${rec.matchesWon}W-${rec.matchesLost}L (${rec.dealsPlayed} deals)",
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

                // Privacy, Security & Discovery Settings (off by default)
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = "Privacy, Security & Discovery")
                            AccessibleSwitchRow(
                                title = "Auto-scan Wi-Fi & Bluetooth",
                                subtitle = "Automatically scan local Wi-Fi and Bluetooth for nearby tables when opening Lobbies. Off by default; you can always tap Scan manually.",
                                checked = networkSettings.autoScanWifiAndBluetooth,
                                onCheckedChange = { enable ->
                                    if (!enable) {
                                        discoveryPermissionNotice = null
                                        onUpdateNetworkSettings(networkSettings.copy(autoScanWifiAndBluetooth = false))
                                    } else {
                                        permissionGate.runWithPermissions(
                                            permissions = AppPermissions.lobbyScanPermissionsForSdk(),
                                            onDenied = { missing ->
                                                val desc = AppPermissions.describeMissingPermissions(missing)
                                                discoveryPermissionNotice = "$desc permission is required before auto-scanning Wi-Fi & Bluetooth."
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
                                title = "Auto-refresh online public rooms",
                                subtitle = "Automatically query the relay server for public rooms when opening Lobbies. Off by default for strict zero-network privacy.",
                                checked = networkSettings.autoRefreshOnlineRooms,
                                onCheckedChange = { enable ->
                                    onUpdateNetworkSettings(networkSettings.copy(autoRefreshOnlineRooms = enable))
                                }
                            )
                            AccessibleSwitchRow(
                                title = "Screen privacy (block screenshots & Recents)",
                                subtitle = "Prevents Android screenshots, screen recording, and app-switcher thumbnails — ideal for Pass-and-Play and Split-Table.",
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
                                    Text("Rotate Local Identity Key")
                                }
                                OutlinedButton(
                                    onClick = { showEraseDataConfirm = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Erase All Local Data", color = MaterialTheme.colorScheme.error)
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
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = strings.signalingAndTurn)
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
                                    text = "Warning: Unencrypted ws:// / http:// URLs to remote internet hosts are blocked by Android Network Security Config and expose room metadata. Use wss:// instead.",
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

                // About, Open-Source Licenses, Bundled Font Notices & Trademarks
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeading(text = "About & Legal")
                            Text(
                                text = "Multiplayer Card Games — MIT License. Includes Fraunces & Plus Jakarta Sans (SIL OFL 1.1), Apache-2.0 open-source libraries, and Google Play Services Nearby. Independent open-source project; not affiliated with any commercial game publisher.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showPrivacyPolicyDialog = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Privacy Policy")
                                }
                                OutlinedButton(
                                    onClick = { showLicensesDialog = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Licenses, Copyrights & Trademarks")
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
            title = { Text("Rotate Local Identity Key?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Generates a brand-new Ed25519 keypair stored in Android Keystore. Your display name, stats, and saved rulesets stay intact, while future multiplayer peers will see a fresh cryptographic peer ID."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showRotateKeyConfirm = false
                    // Only confirm success when the key was actually rotated (failures are reported separately).
                    if (onRotateIdentityKey()) {
                        privacyActionNotice = "New local Ed25519 identity key generated."
                    }
                }) { Text("Rotate Key") }
            },
            dismissButton = {
                TextButton(onClick = { showRotateKeyConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showEraseDataConfirm) {
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { showEraseDataConfirm = false },
            title = { Text("Erase All Local Data?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Permanently deletes all local stats, deal replays, paused matches, custom rulesets, preferences, and your local Ed25519 keypair from this device. This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEraseDataConfirm = false
                        if (onEraseAllLocalData()) {
                            privacyActionNotice = "All local app data erased."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Erase Everything") }
            },
            dismissButton = {
                TextButton(onClick = { showEraseDataConfirm = false }) { Text("Cancel") }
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
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                .semantics { contentDescription = "$seatLabel connection: ${selected.bucket.label}, ${selected.label}" }
        ) {
            Text(
                text = "${selected.bucket.label} · ${selected.label}",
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
                    text = bucket.label,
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


/** Lobby card for the rules review: a simplified-rules notice, then blocking problems, then balance warnings. */
@Composable
private fun RuleAdviceBanner(
    simplifiedNotice: String?,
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
            if (simplifiedNotice != null) {
                Text(
                    text = GameplayLocalization.text("ruleAdvice", "simplifiedBadge", localeCode),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = onContainer
                )
                Text(simplifiedNotice, style = MaterialTheme.typography.bodySmall, color = onContainer)
            }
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
