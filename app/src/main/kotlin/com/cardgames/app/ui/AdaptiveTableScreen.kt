package com.cardgames.app.ui

import androidx.compose.foundation.text.selection.DisableSelection
import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.cardgames.app.network.ActiveRuleProposal
import com.cardgames.app.ui.theme.LocalHighContrast
import com.cardgames.app.ui.theme.LocalReduceMotion
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.DealScoreEntry
import com.cardgames.core.engine.DealSummary
import com.cardgames.core.engine.GoFishSubEngine
import com.cardgames.core.engine.PokerRaiseBounds
import com.cardgames.core.engine.ScoringHandInspection
import com.cardgames.core.engine.ScoringHandInspector
import com.cardgames.core.engine.TableEventPopup
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.games.HandOrder
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.TurnWatch
import com.cardgames.core.table.QuickCallout
import com.cardgames.core.table.ShownCallout
import com.cardgames.core.table.TableControls
import com.cardgames.core.table.TableStory
import com.cardgames.core.table.arrangedHand
import com.cardgames.core.table.toggleSelection
import com.cardgames.core.table.canSortHand
import kotlinx.coroutines.delay

/**
 * Adaptive Mobile Card Table UI wired to [TableUiSnapshot] (Issues #6, #19, #21, #22, #28, #52-#61):
 *  - Full Seat chips for 2-6 Seats; automatically compacts at 7+ Seats.
 *  - Smooth card/table transitions honoring Reduce Motion + procedural sound & haptics.
 *  - Swipe-up-to-play cards, custom SVG suit emblems, persistent felt indicators, and Match Score Ledger.
 *  - Turn Timer countdown, Blind Level indicator, AFK Bot Takeover & Reconnect Resync controls.
 *  - Read-only Spectator view & Drop-In between-deal house-rule voting.
 *  - Optional Solo Coach Hint & Post-Match 'Play Another Game (Keep Room)' flow.
 *  - Same-Device Split-Table (2-player phones & 4-side tablets with tap-to-peek privacy).
 */
/** Cards laid out in a grid (the square games) are smaller than a fanned hand, so all rows stay in view. */
private const val GRID_CARD_SCALE = 0.62f

/** How much of each card in a pile shows beside the card that lies on it, as a share of its width. */
private const val PILE_STEP = 0.36f

/** Between two piles, wide enough to tell them apart. */
private val PILE_GAP = 14.dp

private const val MANY_PILES = 9

/** The cards on the table are made this small to stay in one row. */
private const val ONE_ROW_FIT = 0.64f

/** Size of the cards on a table that takes more than one row, and on one that would take more than three. */
private const val WRAPPED_FIT = 0.72f
private const val CROWDED_FIT = 0.56f

/** The room there is for them, as a share of what they take at full size, below which they are [CROWDED_FIT]. */
private const val CROWDED = 0.3f

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdaptiveTableScreen(
    snapshot: TableUiSnapshot,
    selectedCardIds: Set<Int>,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    hapticsEnabled: Boolean,
    soundEnabled: Boolean = true,
    /** What Players have just called out at this table. */
    callouts: List<ShownCallout> = emptyList(),
    coachHintBanner: String? = null,
    validationMessage: String? = null,
    seatSnapshots: List<TableUiSnapshot> = emptyList(),
    onOpenTutorial: (() -> Unit)? = null,
    onToggleCardSelection: (Card) -> Unit,
    onPlaySelected: () -> Unit,
    onTriggerAction: (String) -> Unit,
    onTriggerSeatAction: (Int, String) -> Unit = { _, act -> onTriggerAction(act) },
    onPlaySeatCards: (Int, List<Card>) -> Unit = { _, _ -> },
    onConfirmPrivacyHandoff: () -> Unit,
    onCycleSkin: () -> Unit,
    initialSortByRank: Boolean = false,
    onSortByRankChanged: (Boolean) -> Unit = {},
    aiPaceMs: Long = 380L,
    onSelectAiPaceMs: (Long) -> Unit = {},
    /** Null where a move can't be taken back; the table then has no Undo button. */
    onUndoLastMove: (() -> Unit)? = null,
    /** Calls out to everyone at the table. Null hides the callouts, where nobody else would hear them. */
    onEmitCallout: ((QuickCallout) -> Unit)?,
    onDismissValidation: () -> Unit = {},
    onExplainIllegalCard: (String) -> Unit = {},
    customTitle: String? = null,
    onPauseAndExit: () -> Unit,
    /** True when leaving can't be undone by resuming a saved match, so the button says leave, not pause. */
    leavingEndsGame: Boolean = false,
    turnSecondsRemaining: Int? = null,
    turnTimerTotalSeconds: Int? = null,
    onToggleAfkBot: (() -> Unit)? = null,
    onRequestSoloHint: (() -> Unit)? = null,
    onDismissSoloHint: () -> Unit = {},
    onOpenSwitchGame: (() -> Unit)? = null,
    activeRuleProposals: List<ActiveRuleProposal> = emptyList(),
    onProposeBetweenDealRule: ((String, String) -> Unit)? = null,
    onVoteBetweenDealRule: ((String, Boolean) -> Unit)? = null,
    disconnectedPeerIds: Set<String> = emptySet(),
    onRequestResync: (() -> Unit)? = null,
    isNetworked: Boolean = false,
    onOpenSyncMethods: (() -> Unit)? = null,
    onSendTurn: (() -> Unit)? = null,
    onImportTurn: (() -> Unit)? = null,
    pendingTurnSyncPrompt: Boolean = false,
    /** The sync mode the table currently uses (may differ from [TableUiSnapshot.playMode] after a switch). */
    activeSyncMode: PlayMode? = null,
    /** Why the table can't go on for now, such as a host who can't be reached. Stays until that is over. */
    connectionNotice: String? = null,
    onConnectionNotice: (() -> Unit)? = null
) {
    val uiLoc = LocalAppLocale.current.code
    val haptics = LocalHapticFeedback.current
    val reduceMotion = LocalReduceMotion.current
    val strings = LocalAppStrings.current
    val loc = LocalAppLocale.current.code
    val controls = remember(snapshot.preset.id, snapshot.ruleset) { TableControls.forGame(snapshot.preset, snapshot.ruleset) }
    var showQuickRules by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showGlossaryDialog by remember { mutableStateOf(false) }
    var showActionLogDialog by remember { mutableStateOf(false) }
    var showRaiseDialog by remember { mutableStateOf(false) }
    var showScoreLedgerDialog by remember { mutableStateOf(false) }
    var showRuleProposalDialog by remember { mutableStateOf(false) }
    var sortByRank by remember(initialSortByRank) { mutableStateOf(initialSortByRank) }
    var dismissedPopupId by remember(snapshot.matchId) { mutableStateOf<Long?>(null) }
    var toolbarFeedback by remember { mutableStateOf<String?>(null) }
    var inspectedHand by remember(snapshot.matchId) { mutableStateOf<ScoringHandInspection?>(null) }

    // Transient mid-deal cues only; post-round summary is always rendered via DealSummaryCard (Issue #43)
    val activePopup: TableEventPopup? = snapshot.latestPopup?.takeIf { popup ->
        popup.id != dismissedPopupId && !(snapshot.dealComplete && snapshot.lastDealSummary != null)
    }

    fun inspectCardGroup(heading: String, cards: List<Card>, extraContext: List<Card> = emptyList()) {
        if (cards.isEmpty()) return
        inspectedHand = ScoringHandInspector.inspect(
            heading = heading,
            cards = cards,
            extraContextCards = extraContext,
            preset = snapshot.preset,
            ruleset = snapshot.ruleset,
            loc = uiLoc
        )
    }

    LaunchedEffect(activePopup?.id, reduceMotion) {
        val popup = activePopup ?: return@LaunchedEffect
        val durationMs = if (reduceMotion) 3400L else 2600L
        delay(durationMs)
        dismissedPopupId = popup.id
    }

    LaunchedEffect(toolbarFeedback) {
        if (toolbarFeedback != null) {
            delay(2400L)
            toolbarFeedback = null
        }
    }

    LaunchedEffect(validationMessage) {
        if (validationMessage != null) {
            if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(3200L)
            onDismissValidation()
        }
    }

    LaunchedEffect(snapshot.dealComplete) {
        if (snapshot.dealComplete) {
            TableFeedbackEffects.playCue(TableAudioCue.DEAL_COMPLETE, soundEnabled)
        }
    }

    // A turn code's Player who has played waits for the host's next code, which only comes once theirs is sent.
    val turnMade = snapshot.moveMade && (activeSyncMode ?: snapshot.playMode).isAsyncTurnExchange
    val turnToSend = pendingTurnSyncPrompt || turnMade
    val seatToPlay = TableStory.seatToPlay(snapshot)
    LaunchedEffect(seatToPlay, snapshot.dealNumber) {
        if (!snapshot.isSpectatorView && seatToPlay == snapshot.viewingSeatIndex) {
            TableFeedbackEffects.playCue(TableAudioCue.TURN_CHIME, soundEnabled)
        }
    }

    // Pass-and-Play Privacy Handoff Gate
    val handoffSeatIdx = snapshot.awaitingPrivacyHandoffForSeat
    if (handoffSeatIdx != null) {
        val nextPlayerName = snapshot.seats.firstOrNull { it.seatIndex == handoffSeatIdx }?.displayName
            ?: GameplayLocalization.ui("playerNumberFormat", loc, handoffSeatIdx + 1)
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = AppIcons.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(strings.passTheDevice, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = GameplayLocalization.tableUi("privacyPromptFormat", loc, nextPlayerName),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onConfirmPrivacyHandoff,
                    modifier = Modifier.defaultMinSize(minHeight = 52.dp)
                ) {
                    Text(GameplayLocalization.tableUi("showMyHandFormat", loc, nextPlayerName))
                }
            }
        }
        return
    }

    // Split Table: everybody who plays on this screen has a side of it.
    if (snapshot.playMode == PlayMode.SPLIT_TABLE && seatSnapshots.size >= 2) {
        SplitTableScreen(
            snapshot = snapshot,
            places = seatSnapshots,
            refusal = validationMessage,
            onExplainIllegalCard = onExplainIllegalCard,
            skin = skin,
            learnerOverlay = learnerOverlay,
            onTriggerSeatAction = { seatIdx, action ->
                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                TableFeedbackEffects.playCue(
                    if (action == "SLAP") TableAudioCue.SLAP else TableAudioCue.ACTION_TAP,
                    soundEnabled
                )
                onTriggerSeatAction(seatIdx, action)
            },
            onPlaySeatCards = { seatIdx, cards ->
                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                TableFeedbackEffects.playCue(TableAudioCue.CARD_PLAY, soundEnabled)
                onPlaySeatCards(seatIdx, cards)
            },
            leavingEndsGame = leavingEndsGame || snapshot.isMatchOver,
            onOpenSwitchGame = onOpenSwitchGame,
            onExit = onPauseAndExit
        )
        return
    }

    // A finished Match isn't saved, so there is no pausing it.
    val leavesForGood = leavingEndsGame || snapshot.isMatchOver
    val handColumns = remember(snapshot.preset.id, snapshot.ruleset) { GameRegistry.handColumns(snapshot.preset.id, snapshot.ruleset) }
    val sortedHand = remember(snapshot.handCards, sortByRank, snapshot.handOrder, snapshot.faceDownHandIndices) {
        snapshot.arrangedHand(sortByRank)
    }
    // A game that arranges the hand itself, such as trumps together, switches between that and by rank.
    val otherSortIsBySuit = snapshot.handOrder != HandOrder.ARRANGED
    val localizedTopTitle = remember(snapshot.preset.id, customTitle, loc) {
        customTitle?.takeIf { it.isNotBlank() && !GameBuilder.isBuilt(snapshot.preset.id) }
            ?: GameBuilder.gameName(snapshot.preset, snapshot.ruleset, loc)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TableTopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = {
                    Text(
                        text = localizedTopTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onPauseAndExit,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = if (leavesForGood) Icons.Rounded.Close else AppIcons.Pause,
                            contentDescription = if (leavesForGood) GameplayLocalization.app("leaveTable", uiLoc) else GameplayLocalization.app("pauseAndExitMatch", uiLoc)
                        )
                    }
                },
                actions = {
                    if (snapshot.playMode == PlayMode.SOLO_AI && !snapshot.dealComplete && onRequestSoloHint != null) {
                        IconButton(
                            onClick = {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRequestSoloHint()
                            },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.TipsAndUpdates,
                                contentDescription = GameplayLocalization.tableUi("soloHintButton", loc),
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    if (snapshot.dealScoreLedger.isNotEmpty()) {
                        IconButton(
                            onClick = { showScoreLedgerDialog = true },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.EmojiEvents,
                                contentDescription = GameplayLocalization.tableUi("scorecardTitle", loc),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (onOpenSyncMethods != null) {
                        IconButton(
                            onClick = {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onOpenSyncMethods()
                            },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Sensors,
                                contentDescription = GameplayLocalization.app("syncAndJoinMethods", uiLoc),
                                tint = if (isNetworked || snapshot.playMode.isAsyncTurnExchange) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    LocalContentColor.current
                                }
                            )
                        }
                    }
                    if (isNetworked && onRequestResync != null) {
                        IconButton(
                            onClick = {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRequestResync()
                                toolbarFeedback = GameplayLocalization.tableUi("resyncRequestedToast", loc)
                            },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = GameplayLocalization.tableUi("resyncTableButton", loc)
                            )
                        }
                    }
                    if (snapshot.playMode == PlayMode.SOLO_AI && snapshot.canUndo && onUndoLastMove != null) {
                        IconButton(
                            onClick = {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onUndoLastMove()
                            },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = GameplayLocalization.app("undoLastMove", uiLoc)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            val available = CardVisualMapper.cycleableSkinsFor(snapshot.ruleset.deckSystemId)
                            if (available.size <= 1) {
                                toolbarFeedback = GameplayLocalization.app("cardStyleFixedForThisFormat", uiLoc, GameplayLocalization.skinName(skin.name, uiLoc))
                            } else {
                                val nextSkin = available[(available.indexOf(skin) + 1) % available.size]
                                onCycleSkin()
                                toolbarFeedback = GameplayLocalization.app("cardStyleFormat", uiLoc, GameplayLocalization.skinName(nextSkin.name, uiLoc))
                            }
                        },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Palette,
                            contentDescription = GameplayLocalization.app("cycleCardSuitSkin", uiLoc),
                            tint = if (skin != RegionalSuitSkin.FRENCH_CLASSIC) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                LocalContentColor.current
                            }
                        )
                    }
                    if (snapshot.canSortHand) {
                        IconButton(
                            onClick = {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val nextSortByRank = !sortByRank
                                sortByRank = nextSortByRank
                                onSortByRankChanged(nextSortByRank)
                                val sorted = when {
                                    nextSortByRank -> GameplayLocalization.app("handSortedByRankHigh", uiLoc)
                                    otherSortIsBySuit -> GameplayLocalization.app("handSortedBySuit", uiLoc)
                                    else -> GameplayLocalization.app("handSortedInTheGames", uiLoc)
                                }
                                toolbarFeedback = if (snapshot.handCards.size <= 1) GameplayLocalization.app("appliesWith2CardsFormat", uiLoc, sorted) else sorted
                            },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Sort,
                                contentDescription = if (!sortByRank) GameplayLocalization.app("sortHandByRank", uiLoc) else if (otherSortIsBySuit) GameplayLocalization.app("sortHandBySuit", uiLoc) else GameplayLocalization.app("sortHandInTheGames", uiLoc),
                                tint = if (sortByRank) MaterialTheme.colorScheme.primary else LocalContentColor.current
                            )
                        }
                    }
                    IconButton(
                        onClick = { showQuickRules = true },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.MenuBook,
                            contentDescription = GameplayLocalization.app("openQuickRulesAndHistory", uiLoc)
                        )
                    }
                }
            )
        }
    ) { padding ->
        // Cards grow with the window (and fit the lower half when a foldable stands in tabletop posture).
        val windowLayout = LocalWindowLayout.current
        val tabletopHinge = windowLayout.tabletopHinge
        CompositionLocalProvider(LocalCardSize provides windowLayout.tableCardSize) {
        // A phone held sideways is too low for all three parts on top of each other, so there the table stands beside the rest.
        val tableBeside = windowLayout.heightClass == HeightClass.COMPACT && windowLayout.width >= 560.dp && tabletopHinge == null
        TableParts(
            beside = tableBeside,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = if (tableBeside) 4.dp else 10.dp)
        ) {
            // Adaptive Seat Header (compact strip with Partnership Scores, Dealer D, AI tier, monospace bot names, stacks, bets & Cribbage track)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (connectionNotice != null) ConnectionNotice(connectionNotice, onConnectionNotice)
                val effectiveSyncMode = activeSyncMode ?: snapshot.playMode
                if ((effectiveSyncMode.isAsyncTurnExchange || turnToSend) && (onSendTurn != null || onImportTurn != null)) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (turnToSend) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        border = cardBorderStroke(emphasized = turnToSend),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (turnToSend) GameplayLocalization.app("turnReadySendToOpponent", uiLoc) else GameplayLocalization.app("turnByTurnSync", uiLoc),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (turnToSend) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (onSendTurn != null) {
                                    FilledTonalButton(
                                        onClick = onSendTurn,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                    ) { Text(GameplayLocalization.app("sendTurn", uiLoc), style = MaterialTheme.typography.labelSmall) }
                                }
                                if (onImportTurn != null) {
                                    OutlinedButton(
                                        onClick = onImportTurn,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                    ) { Text(GameplayLocalization.app("import", uiLoc), style = MaterialTheme.typography.labelSmall) }
                                }
                            }
                        }
                    }
                }
                if (snapshot.partnershipScores.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = cardBorderStroke(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // On a phone the partnerships take a line each, so that the target keeps its place beside them.
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                for ((teamLabel, teamPts) in snapshot.partnershipScores) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "$teamLabel:",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "$teamPts",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            snapshot.matchTargetScore?.let { target ->
                                Text(
                                    text = GameplayLocalization.tableUi("targetFormat", loc, target),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
                val compactHeader = snapshot.seats.size >= 7
                val seatStrip = rememberLazyListState()
                LaunchedEffect(seatToPlay) {
                    val active = snapshot.seats.indexOfFirst { it.seatIndex == seatToPlay }
                    if (active >= 0) seatStrip.bringIntoView(active, reduceMotion)
                }
                LazyRow(
                    state = seatStrip,
                    horizontalArrangement = Arrangement.spacedBy(if (compactHeader) 6.dp else 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(snapshot.seats) { seat ->
                        val isActive = seat.seatIndex == seatToPlay
                        val isDealer = seat.seatIndex == snapshot.dealerSeatIndex
                        val isEliminated = seat.seatIndex in snapshot.eliminatedSeats
                        val hasPersistentChips = snapshot.seatChipStacks.isNotEmpty()
                        val chipStack = snapshot.seatChipStacks[seat.seatIndex]
                        val debt = snapshot.totalDebtBySeat[seat.seatIndex] ?: 0L
                        val streetBet = snapshot.seatStreetBets[seat.seatIndex] ?: 0L
                        // Points already won this Deal (Go Fish books) count toward the shown score right away.
                        val score = (snapshot.cumulativeScores[seat.seatIndex] ?: 0) + (snapshot.liveDealScores[seat.seatIndex] ?: 0)
                        val handCount = snapshot.seatHandCounts[seat.seatIndex]
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = when {
                                isEliminated -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                                isActive -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainer
                            },
                            border = cardBorderStroke(emphasized = isActive),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .semantics(mergeDescendants = true) {
                                    stateDescription = when {
                                        isEliminated -> GameplayLocalization.app("eliminated", uiLoc)
                                        isActive -> GameplayLocalization.app("activeTurn", uiLoc)
                                        else -> GameplayLocalization.app("waiting", uiLoc)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (isActive && !isEliminated) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                if (isDealer && !isEliminated) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.tertiary
                                    ) {
                                        Text(
                                            text = "D",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onTertiary,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = seat.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = if (seat.isAi) FontFamily.Monospace else FontFamily.Default,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        isEliminated -> MaterialTheme.colorScheme.onErrorContainer
                                        isActive -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 136.dp)
                                )
                                if (seat.isAi) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        }
                                    ) {
                                        Text(
                                            text = "T${seat.aiDifficultyTier}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = when {
                                        isEliminated -> GameplayLocalization.app("eliminated", uiLoc)
                                        hasPersistentChips && chipStack != null -> "${chipStack}c"
                                        else -> "$score"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isEliminated -> MaterialTheme.colorScheme.error
                                        isActive -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                )
                                if (handCount != null && !snapshot.dealComplete && !isEliminated) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Text(
                                            text = GameplayLocalization.tableUi("seatCardCountFormat", loc, handCount),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                if (streetBet > 0L && !snapshot.dealComplete) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = GameplayLocalization.tableUi("betFormat", loc, streetBet),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                if (debt > 0L) {
                                    Text(
                                        text = "(−${debt})",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                val isBotHeld = seat.seatIndex in snapshot.botHeldSeats
                                val isDisconnected = seat.peerId in disconnectedPeerIds
                                if (isBotHeld || isDisconnected) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = if (isDisconnected) {
                                                GameplayLocalization.tableUi("reconnectingShort", loc)
                                            } else {
                                                GameplayLocalization.tableUi("botHoldingShort", loc)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Compact Cribbage Pegging Progress Track (0..121). On a low screen the Seats above say the scores.
                snapshot.cribbageTargetScore?.takeUnless { tableBeside }?.let { cribTarget ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = cardBorderStroke(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = GameplayLocalization.tableUi("cribbagePegTrack", loc),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "0 → $cribTarget ${GameplayLocalization.tableUi("unitPoints", loc)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            for (seat in snapshot.seats) {
                                val pts = ((snapshot.cumulativeScores[seat.seatIndex] ?: 0) + (snapshot.liveDealScores[seat.seatIndex] ?: 0)).coerceAtLeast(0)
                                val frac = (pts.toFloat() / cribTarget.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = seat.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = if (seat.isAi) FontFamily.Monospace else FontFamily.Default,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(92.dp)
                                    )
                                    LinearProgressIndicator(
                                        progress = { frac },
                                        modifier = Modifier.weight(1f).height(6.dp),
                                        color = if (seat.seatIndex == snapshot.viewingSeatIndex) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.tertiary
                                        }
                                    )
                                    Text(
                                        text = "$pts/$cribTarget",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // Live status banner with clean Material pill badge (zero developer bracket tags)
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = when (snapshot.phase) {
                        com.cardgames.core.engine.TablePhase.BIDDING,
                        com.cardgames.core.engine.TablePhase.PASSING,
                        com.cardgames.core.engine.TablePhase.CONTRACT_SELECTION,
                        com.cardgames.core.engine.TablePhase.DEAL_COMPLETE -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    },
                    border = cardBorderStroke(
                        emphasized = snapshot.phase != com.cardgames.core.engine.TablePhase.PLAYING
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    val phaseBadge = if (TableStory.isViewersTurn(snapshot) && !turnMade) {
                        GameplayLocalization.text("status", "yourTurnNow", loc)
                    } else when (snapshot.phase) {
                        com.cardgames.core.engine.TablePhase.BIDDING -> GameplayLocalization.app("bidding", uiLoc)
                        com.cardgames.core.engine.TablePhase.PASSING -> snapshot.playActionLabel.takeIf { snapshot.canPlayCardsNow }
                        com.cardgames.core.engine.TablePhase.CONTRACT_SELECTION -> GameplayLocalization.app("contract", uiLoc)
                        com.cardgames.core.engine.TablePhase.DEAL_COMPLETE -> GameplayLocalization.app("dealSummary", uiLoc)
                        com.cardgames.core.engine.TablePhase.PLAYING -> null
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (phaseBadge != null) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = phaseBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = snapshot.statusBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = when (snapshot.phase) {
                                com.cardgames.core.engine.TablePhase.BIDDING,
                                com.cardgames.core.engine.TablePhase.PASSING,
                                com.cardgames.core.engine.TablePhase.CONTRACT_SELECTION,
                                com.cardgames.core.engine.TablePhase.DEAL_COMPLETE -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Persistent Felt Indicators: Trump SVG emblem, Hearts pass arrow, Blind Level, AFK Bot Takeover (#52, #54, #57)
                val showFeltIndicators = TableStory.trumpToName(snapshot) != null ||
                    snapshot.heartsPassDirection != null ||
                    (snapshot.currentStartingBet != null && snapshot.blindLevel > 1) ||
                    (onToggleAfkBot != null && !snapshot.isSpectatorView && !snapshot.dealComplete)
                if (showFeltIndicators) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TableStory.trumpToName(snapshot)?.let { trumpSuit ->
                            item(key = "felt-trump") {
                                val iconKey = SuitVectorIcons.iconKeyForSuit(trumpSuit, skin)
                                FeltNote(
                                    leadingIcon = {
                                        SuitEmblemIcon(
                                            iconKey = iconKey,
                                            tint = MaterialTheme.colorScheme.primary,
                                            size = 16.dp
                                        )
                                    },
                                    label = {
                                        Text(
                                            GameplayLocalization.tableUi(
                                                "trumpIndicatorFormat",
                                                loc,
                                                GameplayLocalization.suitName(trumpSuit, loc)
                                            )
                                        )
                                    }
                                )
                            }
                        }
                        snapshot.heartsPassDirection?.let { passDir ->
                            item(key = "felt-pass") {
                                FeltNote(
                                    label = { Text("⇄ $passDir") }
                                )
                            }
                        }
                        if (snapshot.currentStartingBet != null && snapshot.blindLevel > 1) {
                            item(key = "felt-blinds") {
                                FeltNote(
                                    label = {
                                        Text(
                                            GameplayLocalization.tableUi(
                                                "blindLevelFormat",
                                                loc,
                                                snapshot.blindLevel,
                                                snapshot.currentStartingBet
                                            )
                                        )
                                    }
                                )
                            }
                        }
                        if (onToggleAfkBot != null && !snapshot.isSpectatorView && !snapshot.dealComplete) {
                            val localBotHeld = snapshot.viewingSeatIndex in snapshot.botHeldSeats
                            item(key = "felt-afk-bot") {
                                FilterChip(
                                    selected = localBotHeld,
                                    modifier = Modifier.spokenAsToggle(localBotHeld),
                                    onClick = onToggleAfkBot,
                                    label = {
                                        Text(
                                            if (localBotHeld) GameplayLocalization.tableUi("reclaimSeatButton", loc)
                                            else GameplayLocalization.tableUi("afkBotToggle", loc)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Turn Timer countdown bar (Issue #54)
                if (turnSecondsRemaining != null && turnTimerTotalSeconds != null && turnTimerTotalSeconds > 0 && !snapshot.dealComplete) {
                    val frac = (turnSecondsRemaining.toFloat() / turnTimerTotalSeconds.toFloat()).coerceIn(0f, 1f)
                    val lowTime = turnSecondsRemaining <= 5
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.weight(1f).height(6.dp),
                            color = if (lowTime) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${turnSecondsRemaining}s",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (lowTime) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Read-Only Spectator Banner (Issue #55)
                if (snapshot.isSpectatorView) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        border = cardBorderStroke(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = GameplayLocalization.tableUi("spectatorModeBanner", loc),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }

                // Active Drop-In Between-Deal Rule Proposals & Voting Banner (Issue #55)
                val openProposals = activeRuleProposals.filter { it.approved == null }
                if (openProposals.isNotEmpty() && !snapshot.isSpectatorView && onVoteBetweenDealRule != null) {
                    for (prop in openProposals.take(2)) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = cardBorderStroke(emphasized = true),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = GameplayLocalization.tableUi(
                                            "ruleVotePromptFormat",
                                            loc,
                                            prop.proposedByName,
                                            prop.key,
                                            prop.value
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilledTonalButton(
                                        onClick = { onVoteBetweenDealRule(prop.proposalId, true) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                    ) { Text(GameplayLocalization.tableUi("voteYes", loc)) }
                                    OutlinedButton(
                                        onClick = { onVoteBetweenDealRule(prop.proposalId, false) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                    ) { Text(GameplayLocalization.tableUi("voteNo", loc)) }
                                }
                            }
                        }
                    }
                }

                // Instant feedback pill when cycling Card Style or Hand Sort from top bar
                AnimatedVisibility(
                    visible = toolbarFeedback != null,
                    enter = if (reduceMotion) fadeIn(tween(0)) else fadeIn(tween(140)),
                    exit = if (reduceMotion) fadeOut(tween(0)) else fadeOut(tween(120))
                ) {
                    toolbarFeedback?.let { msg ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.inverseSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button, onClickLabel = GameplayLocalization.app("dismissFeedback", uiLoc)) { toolbarFeedback = null }
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                // Actionable validation feedback banner (Issue #21 — tap to dismiss)
                AnimatedVisibility(
                    visible = validationMessage != null,
                    enter = if (reduceMotion) fadeIn(tween(0)) else fadeIn(tween(150)) + slideInVertically { -it / 2 },
                    exit = if (reduceMotion) fadeOut(tween(0)) else fadeOut(tween(120))
                ) {
                    validationMessage?.let { msg ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            border = cardBorderStroke(emphasized = true),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button, onClickLabel = GameplayLocalization.app("dismissMessage", uiLoc)) { onDismissValidation() }
                                .semantics { liveRegion = LiveRegionMode.Assertive }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = GameplayLocalization.status(msg, uiLoc),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp).spokenAsText(strings.close)
                                )
                            }
                        }
                    }
                }

                coachHintBanner?.let { hint ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        border = cardBorderStroke(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = strings.close) { onDismissSoloHint() }
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = AppIcons.TipsAndUpdates,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(18.dp).padding(top = 2.dp)
                            )
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

            }

            // Center Table Play Surface, Event Popup (Issue #28), Deal Summary (Issue #22) & Action Buttons
            // drawn on a felt in the chosen table colour, so the play area reads as a table on any screen size.
            val highContrastTable = LocalHighContrast.current
            val feltBrush = if (highContrastTable) {
                SolidColor(MaterialTheme.colorScheme.surface)
            } else {
                Brush.radialGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        MaterialTheme.colorScheme.surfaceContainerLow
                    )
                )
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(if (windowLayout.widthClass == WidthClass.COMPACT) 20.dp else 36.dp))
                    .background(feltBrush)
                    .border(
                        width = if (highContrastTable) 2.dp else 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(if (windowLayout.widthClass == WidthClass.COMPACT) 20.dp else 36.dp)
                    )
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                // On a short, wide table, as on an unfolded phone, who has what stands beside the cards in play.
                val sideBySide = maxHeight < 360.dp && maxWidth >= 560.dp
                val feltScroll = rememberScrollState()
                LaunchedEffect(snapshot.dealComplete, snapshot.dealNumber) { feltScroll.scrollTo(0) }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(feltScroll),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        val recentEvents: @Composable () -> Unit = {
                            if (snapshot.recentLog.isNotEmpty()) RecentEvents(
                                // As many lines as there are Players, so that it shows what everyone did since the last move.
                                lines = snapshot.recentLog.takeLast(if (snapshot.dealComplete) 1 else snapshot.seats.size.coerceIn(2, 4)),
                                count = snapshot.recentLog.size,
                                onOpenLog = { showActionLogDialog = true },
                                openLogLabel = GameplayLocalization.tableUi("actionLogTitleFormat", loc, snapshot.dealNumber)
                            )
                        }
                        if (snapshot.dealComplete && snapshot.lastDealSummary != null) {
                            val summary = snapshot.lastDealSummary!!
                            DealSummaryCard(
                                summary = summary,
                                matchWinnerHeadline = snapshot.matchWinnerHeadline,
                                closingLines = TableStory.closingLines(snapshot, loc),
                                cardRows = { GameRegistry.rows(snapshot.preset.id, snapshot.ruleset, it) },
                                sideBySide = sideBySide,
                                viewingSeatIndex = snapshot.viewingSeatIndex,
                                skin = skin,
                                learnerOverlay = learnerOverlay,
                                showsScoringHands = controls.showsScoringHands,
                                inspectsTable = controls.inspectsTable,
                                onInspectCards = { title, cards, board ->
                                    inspectCardGroup(title, cards, board)
                                }
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (snapshot.dealScoreLedger.isNotEmpty()) {
                                    item(key = "post-deal-scorecard") {
                                        OutlinedButton(
                                            onClick = { showScoreLedgerDialog = true },
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Text(GameplayLocalization.tableUi("scorecardTitle", loc))
                                        }
                                    }
                                }
                                if (snapshot.ruleset.matchMode == MatchMode.DROP_IN &&
                                    !snapshot.isSpectatorView &&
                                    onProposeBetweenDealRule != null &&
                                    snapshot.preset.houseRuleSpecs.isNotEmpty()
                                ) {
                                    item(key = "post-deal-propose-rule") {
                                        OutlinedButton(
                                            onClick = { showRuleProposalDialog = true },
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Text(GameplayLocalization.tableUi("proposeRuleButton", loc))
                                        }
                                    }
                                }
                                if (onOpenSwitchGame != null && !snapshot.isSpectatorView) {
                                    item(key = "post-deal-switch-game") {
                                        FilledTonalButton(
                                            onClick = onOpenSwitchGame,
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Text(GameplayLocalization.tableUi("switchGameKeepRoom", loc))
                                        }
                                    }
                                }
                                // Playing again is the table's own main button, under the cards.
                                if (snapshot.isMatchOver) {
                                    item(key = "post-deal-leave") {
                                        OutlinedButton(
                                            onClick = onPauseAndExit,
                                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                        ) {
                                            Text(GameplayLocalization.ui("leaveTable", loc))
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            recentEvents()
                        } else {
                            val inPlay: @Composable () -> Unit = {
                                snapshot.currentPotChips?.let { potChips ->
                                    Surface(
                                        shape = MaterialTheme.shapes.large,
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        border = cardBorderStroke(emphasized = true),
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.EmojiEvents,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = GameplayLocalization.tableUi("potPlayChipsFormat", loc, potChips),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                    }
                                }
                                if (snapshot.tableCards.isNotEmpty() || snapshot.visibleSeatCards.isEmpty() || sideBySide) {
                                    AnimatedContent(
                                        targetState = TableStory.played(snapshot),
                                        transitionSpec = {
                                            if (reduceMotion) {
                                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                            } else {
                                                (slideInVertically(animationSpec = tween(220)) { it / 2 } +
                                                    fadeIn(tween(180)) +
                                                    scaleIn(initialScale = 0.88f, animationSpec = tween(220))) togetherWith
                                                    (slideOutVertically(animationSpec = tween(140)) { -it / 4 } + fadeOut(tween(140)))
                                            }
                                        },
                                        label = "tableCardsTransition"
                                    ) { played ->
                                        val cardsOnTable = played.flatMap { it.cards }
                                        if (cardsOnTable.isEmpty()) {
                                            if (snapshot.lastCompletedTrickCards.isEmpty()) {
                                                Text(
                                                    text = strings.tableClear,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        } else {
                                            val boardHeading = GameplayLocalization.tableUi("boardCards", loc)
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.clickable(
                                                    enabled = controls.inspectsTable,
                                                    role = Role.Button,
                                                    onClickLabel = GameplayLocalization.tableUi("tapTableCardsForHands", loc)
                                                ) {
                                                    inspectCardGroup(boardHeading, cardsOnTable)
                                                }
                                            ) {
                                                PlayedCards(
                                                    played = played,
                                                    isAi = { seat -> snapshot.seats.any { it.seatIndex == seat && it.isAi } },
                                                    skin = skin,
                                                    learnerOverlay = learnerOverlay,
                                                    onClick = if (controls.inspectsTable) {
                                                        { inspectCardGroup(boardHeading, cardsOnTable) }
                                                    } else null
                                                )
                                                if (controls.inspectsTable) Text(
                                                    text = GameplayLocalization.tableUi(
                                                        if (controls.showsScoringHands) "tapTableCardsForHands" else "tapToInspect", loc
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }

                                // Visual Last Completed Trick Strip so players can see what won the previous trick (Issue #40)
                                if (snapshot.lastCompletedTrickCards.isNotEmpty()) {
                                    val trickCardsOnly = snapshot.lastCompletedTrickCards.map { it.second }
                                    val trickHeading = snapshot.lastCompletedTrickLabel ?: GameplayLocalization.app("lastTrick", uiLoc)
                                    Spacer(Modifier.height(10.dp))
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = cardBorderStroke(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(
                                                enabled = controls.inspectsTable,
                                                role = Role.Button,
                                                onClickLabel = GameplayLocalization.tableUi("tapToInspect", loc)
                                            ) {
                                                inspectCardGroup(trickHeading, trickCardsOnly)
                                            }
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = trickHeading,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                if (controls.inspectsTable) Text(
                                                    text = GameplayLocalization.tableUi("tapToInspect", loc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(snapshot.lastCompletedTrickCards, key = { "last-${it.second.id}" }) { (playerLabel, card) ->
                                                    val isBotLabel = playerLabel.startsWith(BotIdentityCatalog.BOT_EMOJI)
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        ProceduralCardView(
                                                            card = card,
                                                            skin = skin,
                                                            learnerOverlay = learnerOverlay,
                                                            width = 50.dp,
                                                            height = 70.dp,
                                                            onClick = if (controls.inspectsTable) {
                                                                { inspectCardGroup(trickHeading, trickCardsOnly) }
                                                            } else null
                                                        )
                                                        Text(
                                                            text = playerLabel,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = if (isBotLabel) FontFamily.Monospace else FontFamily.Default,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            // So many piles fill the screen, and would push what just happened out of sight.
                            val eventsFirst = !sideBySide && snapshot.tablePiles.size > MANY_PILES
                            val beside: @Composable () -> Unit = {
                                Spacer(Modifier.height(8.dp))
                                if (!eventsFirst) recentEvents()
                                // Below what is in play now: publicly visible per-seat face-up cards (Stud, Razz, Golf, Rummy Table Melds, Blackjack Hands)
                                if (snapshot.visibleSeatCards.isNotEmpty()) {
                                    val ruleRowsTitle = when {
                                        snapshot.preset.familyId == com.cardgames.core.families.RummyMeldingEngine.FAMILY_ID -> GameplayLocalization.app("tableMelds", uiLoc)
                                        snapshot.preset.id == "blackjack" -> GameplayLocalization.app("blackjackTableHands", uiLoc)
                                        snapshot.preset.id == "go-fish" -> GameplayLocalization.tableUi("goFishBooksTitle", loc)
                                        else -> GameplayLocalization.tableUi("boardCards", loc)
                                    }
                                    // Open Hands rows are live hands, so they get their own label apart from melds or up-cards.
                                    val openHandsTitle = GameplayLocalization.balance("openHandsTitle", loc)
                                    fun rowTitle(row: com.cardgames.core.engine.RevealedSeatCards) = if (row.isOpenHand) openHandsTitle else ruleRowsTitle
                                    val visibleSectionTitle = snapshot.visibleSeatCards.map { rowTitle(it) }.distinct().joinToString(" • ")
                                    Surface(
                                        shape = MaterialTheme.shapes.large,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = cardBorderStroke(),
                                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            // Rows without cards, such as points so far, are not board cards or melds and need no heading.
                                            if (snapshot.preset.id == "go-fish" || snapshot.visibleSeatCards.any { it.cards.isNotEmpty() && !TableStory.showsInTheMiddle(it, snapshot) }) Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = visibleSectionTitle,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                if (controls.showsScoringHands && snapshot.visibleSeatCards.any { it.cards.isNotEmpty() }) {
                                                    Text(
                                                        text = GameplayLocalization.tableUi("tapCardsForHands", loc),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            // Two rows side by side where there is room, so that more of them show at once.
                                            val narrow = windowLayout.widthClass == WidthClass.COMPACT || sideBySide
                                            val perLine = when {
                                                // Grids are narrow, and a Player compares them with their own.
                                                handColumns != null && snapshot.visibleSeatCards.any { it.cards.size > handColumns } -> if (handColumns <= 3) 3 else 2
                                                narrow -> 1
                                                else -> 2
                                            }
                                            for (line in snapshot.visibleSeatCards.chunked(perLine)) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                                for (seatVis in line) {
                                                    val isBotVis = snapshot.seats.firstOrNull { it.seatIndex == seatVis.seatIndex }?.isAi == true
                                                    val youTag = GameplayLocalization.tableUi("youBadge", loc)
                                                    val rowHeading = if (seatVis.isViewer) {
                                                        "${seatVis.displayName} ($youTag) • ${rowTitle(seatVis)}"
                                                    } else {
                                                        "${seatVis.displayName} • ${rowTitle(seatVis)}"
                                                    }
                                                    val viewerCombined = if (seatVis.isViewer) {
                                                        val faceUpOwnHand = if (controls.scoresWonCardsOnly) emptyList()
                                                        else snapshot.handCards.filterIndexed { i, _ -> i !in snapshot.faceDownHandIndices }
                                                        (faceUpOwnHand + seatVis.cards).distinctBy { it.id }
                                                    } else {
                                                        seatVis.cards
                                                    }
                                                    Column(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clickable(
                                                                enabled = controls.showsScoringHands && viewerCombined.isNotEmpty(),
                                                                role = Role.Button,
                                                                onClickLabel = rowHeading
                                                            ) {
                                                                inspectCardGroup(rowHeading, viewerCombined, snapshot.tableCards)
                                                            },
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                text = if (seatVis.isViewer) "${seatVis.displayName} ($youTag)" else seatVis.displayName,
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontFamily = if (isBotVis) FontFamily.Monospace else FontFamily.Default,
                                                                fontWeight = if (seatVis.isViewer) FontWeight.Bold else FontWeight.Medium,
                                                                color = if (seatVis.isViewer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                            )
                                                            seatVis.statusNote?.let { note ->
                                                                Text(
                                                                    text = note,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                            }
                                                        }
                                                        if (handColumns != null && seatVis.cards.size > handColumns) {
                                                            CardGrid(seatVis.cards.chunked(handColumns), 44.dp, skin, learnerOverlay, onClick = null)
                                                        } else if (seatVis.cards.isNotEmpty() && !TableStory.showsInTheMiddle(seatVis, snapshot)) {
                                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                                items(seatVis.cards, key = { "vis-${seatVis.seatIndex}-${it.id}" }) { card ->
                                                                    ProceduralCardView(
                                                                        card = card,
                                                                        skin = skin,
                                                                        learnerOverlay = learnerOverlay,
                                                                        width = 56.dp,
                                                                        height = 80.dp,
                                                                        onClick = if (controls.showsScoringHands) {
                                                                            { inspectCardGroup(rowHeading, viewerCombined, snapshot.tableCards) }
                                                                        } else null
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                if (line.size < perLine) Spacer(Modifier.weight((perLine - line.size).toFloat()))
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                            if (sideBySide) Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { inPlay() }
                                Column(Modifier.weight(1f)) { beside() }
                            } else {
                                if (eventsFirst) {
                                    recentEvents()
                                    Spacer(Modifier.height(8.dp))
                                }
                                inPlay()
                                beside()
                            }
                        }

                        val relevantCallouts = remember(snapshot.preset.id, snapshot.playMode) {
                            com.cardgames.core.engine.TableCalloutCatalog.calloutsFor(snapshot.preset, snapshot.playMode)
                        }
                        if (onEmitCallout != null && !snapshot.isSpectatorView && (isNetworked || TableStory.hasListeners(snapshot))) {
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(relevantCallouts) { callout ->
                                    TextButton(
                                        onClick = { onEmitCallout(callout) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) { Text(callout.label) }
                                }
                            }
                        }
                    }
                    // Outside the part that scrolls, so that what the Player can do now is always on the screen.
                    if (snapshot.actionButtons.isNotEmpty()) {
                        val canCustomRaise = snapshot.pokerRaiseBounds != null && !snapshot.pokerRaiseBounds!!.isFixedLimit
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .heightIn(max = MAX_BUTTONS_HEIGHT)
                                .verticalScroll(rememberScrollState())
                        ) {
                            // Of many buttons the last may be out of sight, so the main one comes first.
                            val buttons = snapshot.actionButtons.let { all -> if (all.size > 4) all.sortedByDescending { it.emphasized } else all }
                            for (btn in buttons) key(btn.id) {
                                val suitIconKey: String? = remember(btn.id, skin) {
                                    when {
                                        btn.id.startsWith("TRUMP_") && btn.id != "TRUMP_NT" ->
                                            SuitVectorIcons.iconKeyForSuit(btn.id.removePrefix("TRUMP_"), skin)
                                        btn.id.startsWith("WILD_SUIT:") ->
                                            SuitVectorIcons.iconKeyForSuit(btn.id.removePrefix("WILD_SUIT:"), skin)
                                        (btn.id.startsWith("TRUMP:") || btn.id.startsWith("SUIT:")) &&
                                            AdventurousHouseRules.ALL_SUIT_OPTIONS.any { it.id == btn.id.substringAfter(':') } ->
                                            SuitVectorIcons.iconKeyForSuit(btn.id.substringAfter(':'), skin)
                                        else -> null
                                    }
                                }
                                val onBtnClick: () -> Unit = {
                                    if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val cue = when {
                                        btn.id == "SLAP" -> TableAudioCue.SLAP
                                        btn.id == "NEXT_DEAL" -> TableAudioCue.SHUFFLE
                                        btn.id in setOf("CALL", "RAISE", "CHECK", "FOLD", "BET", "ALL_IN") || btn.id.startsWith("RAISE_TO:") ->
                                            TableAudioCue.CHIP_CLINK
                                        else -> TableAudioCue.ACTION_TAP
                                    }
                                    TableFeedbackEffects.playCue(cue, soundEnabled)
                                    if (btn.id == "RAISE" && canCustomRaise) {
                                        showRaiseDialog = true
                                    } else {
                                        onTriggerAction(btn.id)
                                    }
                                }
                                if (btn.emphasized) {
                                    Button(
                                        onClick = onBtnClick,
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        if (suitIconKey != null) {
                                            SuitEmblemIcon(iconKey = suitIconKey, tint = MaterialTheme.colorScheme.onPrimary, size = 16.dp)
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(btn.label)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = onBtnClick,
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        if (suitIconKey != null) {
                                            SuitEmblemIcon(iconKey = suitIconKey, tint = MaterialTheme.colorScheme.primary, size = 16.dp)
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(if (btn.id == "RAISE" && canCustomRaise) "${btn.label}…" else btn.label)
                                    }
                                }
                            }
                        }
                    }
                }

                CalloutBubbles(
                    callouts,
                    snapshot.seats,
                    MaterialTheme.typography.labelLarge,
                    // Below the event cue while there is one.
                    Modifier.align(Alignment.TopCenter).padding(top = if (activePopup != null) 72.dp else 4.dp)
                )

                // Floating Tap-to-Dismiss / Auto-Dismissed Mid-Deal Event Cue (Issues #28, #43)
                androidx.compose.animation.AnimatedVisibility(
                    visible = activePopup != null,
                    enter = if (reduceMotion) fadeIn(tween(0)) else fadeIn(tween(180)) + slideInVertically { -it / 2 },
                    exit = if (reduceMotion) fadeOut(tween(0)) else fadeOut(tween(150)) + slideOutVertically { -it / 2 },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp)
                ) {
                    activePopup?.let { popup ->
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.inverseSurface,
                            border = cardBorderStroke(),
                            tonalElevation = 6.dp,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button, onClickLabel = GameplayLocalization.tableUi("tapToDismiss", loc)) {
                                    dismissedPopupId = popup.id
                                }
                                .semantics { liveRegion = LiveRegionMode.Polite }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = AppIcons.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.inversePrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = popup.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.inverseOnSurface
                                    )
                                    if (popup.detail.isNotBlank()) {
                                        Text(
                                            text = popup.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.88f)
                                        )
                                    }
                                    Text(
                                        text = GameplayLocalization.tableUi("tapToDismiss", loc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.65f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Phase-Aware Hand Fan with legal-card highlighting, swipe-up-to-play & Spectator privacy (Issues #21, #55, #57)
            if (!snapshot.isSpectatorView) {
                Column(
                    modifier = if (tabletopHinge != null) {
                        // Tabletop posture: the shared table stays on the upright half, the hand sits below the hinge.
                        Modifier.padding(top = tabletopHinge.bottom - tabletopHinge.top).heightIn(min = (windowLayout.height - tabletopHinge.bottom - 24.dp).coerceAtLeast(0.dp))
                    } else Modifier,
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val viewerName = snapshot.seats.firstOrNull { it.seatIndex == snapshot.viewingSeatIndex }?.displayName
                            ?: GameplayLocalization.ui("playerNumberFormat", loc, snapshot.viewingSeatIndex + 1)
                        val faceUpOwnCards = remember(sortedHand, snapshot.faceDownHandIndices) {
                            sortedHand.filterIndexed { i, _ -> i !in snapshot.faceDownHandIndices }
                        }
                        val viewerFaceUpTableCards = snapshot.visibleSeatCards.firstOrNull { it.isViewer }?.cards.orEmpty()
                        val inspectableOwnCards = remember(faceUpOwnCards, viewerFaceUpTableCards) {
                            (if (controls.scoresWonCardsOnly) viewerFaceUpTableCards else faceUpOwnCards + viewerFaceUpTableCards).distinctBy { it.id }
                        }
                        val liveHandPreviewBadge = remember(
                            inspectableOwnCards,
                            snapshot.tableCards,
                            snapshot.preset.id,
                            snapshot.ruleset,
                            learnerOverlay.showHandRankHelper,
                            uiLoc
                        ) {
                            if (controls.showsScoringHands && learnerOverlay.showHandRankHelper && inspectableOwnCards.isNotEmpty()) {
                                ScoringHandInspector.quickSummaryBadge(
                                    cards = inspectableOwnCards,
                                    extraContextCards = snapshot.tableCards,
                                    preset = snapshot.preset,
                                    ruleset = snapshot.ruleset,
                                    loc = uiLoc
                                )
                            } else null
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            val sortLabel = when {
                                !snapshot.canSortHand || sortedHand.size < 2 -> ""
                                sortByRank -> " • " + GameplayLocalization.app("byRank", uiLoc)
                                otherSortIsBySuit -> " • " + GameplayLocalization.app("bySuit", uiLoc)
                                else -> ""
                            }
                            Text(
                                text = "$viewerName (${sortedHand.size})$sortLabel",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.semantics { heading() }
                            )
                            if (!snapshot.canPlayCardsNow && !snapshot.cardPlayDisabledHint.isNullOrBlank()) {
                                Text(
                                    text = snapshot.cardPlayDisabledHint!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (controls.showsScoringHands && inspectableOwnCards.isNotEmpty()) {
                                val handsWord = GameplayLocalization.tableUi("handsLabel", loc)
                                val handsChipLabel = if (liveHandPreviewBadge != null) {
                                    "$handsWord • $liveHandPreviewBadge"
                                } else {
                                    handsWord
                                }
                                AssistChip(
                                    onClick = {
                                        inspectCardGroup("$viewerName ($handsWord)", inspectableOwnCards, snapshot.tableCards)
                                    },
                                    label = { Text(handsChipLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                                )
                            }
                            if (snapshot.canPlayCardsNow) {
                                val selectedRank = if (controls.playsByRank) {
                                    sortedHand.firstOrNull { it.id in selectedCardIds }?.rank
                                } else null
                                val selectedCount = sortedHand.count { it.id in selectedCardIds }
                                Button(
                                    onClick = {
                                        if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        TableFeedbackEffects.playCue(TableAudioCue.CARD_PLAY, soundEnabled)
                                        onPlaySelected()
                                    },
                                    enabled = selectedCount > 0 &&
                                        (controls.playsByRank || snapshot.cardPick.allows(selectedCount)),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(
                                        if (selectedRank != null) GameplayLocalization.action("askForRankFormat", loc, GoFishSubEngine.rankLabel(selectedRank))
                                        else playLabel(snapshot, selectedCount)
                                    )
                                }
                            }
                        }
                    }
                    val handCard: @Composable (Int, Card, Float) -> Unit = { idx, card, scale ->
                        val isFaceDown = idx in snapshot.faceDownHandIndices
                        val isLegal = snapshot.canPlayCardsNow &&
                            (snapshot.legalCardIds.isEmpty() || card.id in snapshot.legalCardIds)
                        ProceduralCardView(
                            card = card,
                            skin = skin,
                            learnerOverlay = learnerOverlay,
                            selected = snapshot.canPlayCardsNow && card.id in selectedCardIds,
                            highlightedLegal = isLegal,
                            // A card laid into a square stays easy to read.
                            dimUnplayable = handColumns == null,
                            faceDown = isFaceDown,
                            width = LocalCardSize.current.width * scale,
                            height = LocalCardSize.current.height * scale,
                            onSwipeUpToPlay = if (isLegal && !isFaceDown && snapshot.cardPick.allows(1)) {
                                {
                                    if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    TableFeedbackEffects.playCue(TableAudioCue.CARD_PLAY, soundEnabled)
                                    onPlaySeatCards(snapshot.viewingSeatIndex, listOf(card))
                                }
                            } else null,
                            togglesSelection = isLegal,
                            onClick = {
                                if (isLegal) {
                                    onToggleCardSelection(card)
                                } else {
                                    val hint = snapshot.cardPlayDisabledHint
                                        ?: GameplayLocalization.hint("cardCannotPlay", loc)
                                    onExplainIllegalCard(hint)
                                }
                            },
                            onExplainNotPlayable = {
                                onExplainIllegalCard(
                                    snapshot.cardPlayDisabledHint ?: GameplayLocalization.hint("cardCannotPlay", loc)
                                )
                            }
                        )
                    }
                    val stacksByRank = controls.playsByRank && snapshot.faceDownHandIndices.isEmpty()
                    val handItems = handColumns ?: if (stacksByRank) sortedHand.distinctBy { it.rank }.size else sortedHand.size
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val tableCard = LocalCardSize.current
                        val fit = if (handColumns == null) handFitScale(maxWidth, tableCard.width, handItems) else 1f
                        CompositionLocalProvider(LocalCardSize provides DpSize(tableCard.width * fit, tableCard.height * fit)) {
                            val handScroll = rememberLazyListState()
                            // A long hand opens at the first card that can be played, not at cards that can't.
                            val isTurn = TableStory.isViewersTurn(snapshot) && snapshot.canPlayCardsNow
                            LaunchedEffect(isTurn, snapshot.dealNumber) {
                                val legal = snapshot.legalCardIds
                                if (isTurn && handColumns == null && !stacksByRank && legal.isNotEmpty()) {
                                    val at = sortedHand.indices.filter { sortedHand[it].id in legal }
                                    val shown = handScroll.layoutInfo.visibleItemsInfo.map { it.index }
                                    if (at.isNotEmpty() && at.none { it in shown }) handScroll.bringIntoView(at.first(), reduceMotion)
                                }
                            }
                            LazyRow(
                                state = handScroll,
                                modifier = Modifier.fillMaxWidth(),
                                // Centred when the whole hand fits, as it does on tablets and desktops.
                                horizontalArrangement = Arrangement.spacedBy(HAND_GAP, Alignment.CenterHorizontally),
                                contentPadding = PaddingValues(top = 10.dp, bottom = 4.dp)
                            ) {
                                if (handColumns != null) {
                                    // Cards that keep their places: every item is one column of the grid.
                                    items(handColumns, key = { "column-$it" }) { column ->
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            for (idx in column until sortedHand.size step handColumns) handCard(idx, sortedHand[idx], GRID_CARD_SCALE)
                                        }
                                    }
                                } else if (stacksByRank) {
                                    items(rankStacks(sortedHand), key = { "rank-${it.first().rank}" }) { stack ->
                                        val isLegal = snapshot.canPlayCardsNow &&
                                            (snapshot.legalCardIds.isEmpty() || stack.first().id in snapshot.legalCardIds)
                                        RankStack(
                                            cards = stack,
                                            skin = skin,
                                            learnerOverlay = learnerOverlay,
                                            selected = snapshot.canPlayCardsNow && stack.any { it.id in selectedCardIds },
                                            togglesSelection = isLegal,
                                            highlightedLegal = isLegal,
                                            onSwipeUpToPlay = if (isLegal) {
                                                {
                                                    if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    TableFeedbackEffects.playCue(TableAudioCue.CARD_PLAY, soundEnabled)
                                                    onPlaySeatCards(snapshot.viewingSeatIndex, listOf(stack.first()))
                                                }
                                            } else null,
                                            onClick = {
                                                if (isLegal) {
                                                    onToggleCardSelection(stack.first())
                                                } else {
                                                    onExplainIllegalCard(
                                                        snapshot.cardPlayDisabledHint ?: GameplayLocalization.hint("cardCannotPlay", loc)
                                                    )
                                                }
                                            }
                                        )
                                    }
                                } else {
                                    itemsIndexed(sortedHand, key = { _, c -> c.id }) { idx, card -> handCard(idx, card, 1f) }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showScoreLedgerDialog) {
        MatchScoreLedgerDialog(
            seats = snapshot.seats,
            ledger = snapshot.dealScoreLedger,
            onDismiss = { showScoreLedgerDialog = false }
        )
    }

    if (showRuleProposalDialog && onProposeBetweenDealRule != null) {
        DropInRuleProposalDialog(
            preset = snapshot.preset,
            ruleset = snapshot.ruleset,
            onPropose = { key, value ->
                showRuleProposalDialog = false
                onProposeBetweenDealRule(key, value)
            },
            onDismiss = { showRuleProposalDialog = false }
        )
    }

    if (showQuickRules) {
        val activeLocale = LocalAppLocale.current
        val specsByKey = remember(snapshot.preset.id) { snapshot.preset.houseRuleSpecs.associateBy { it.key } }
        val localizedPreset = remember(snapshot.preset.id, activeLocale.code) {
            CatalogLocalizationRegistry.resolvePreset(snapshot.preset.id, activeLocale.code)
        }
        val localizedPresetName = GameBuilder.gameName(snapshot.preset, snapshot.ruleset, activeLocale.code)
        val displayObjective = localizedPreset?.objective?.takeIf { it.isNotBlank() }
            ?: snapshot.preset.quickRules.objective
        val displayTurnFlow = localizedPreset?.turnFlow?.takeIf { it.isNotBlank() }
            ?: snapshot.preset.quickRules.turnFlow
        val displayScoring = localizedPreset?.scoringSummary?.takeIf { it.isNotBlank() }
            ?: snapshot.preset.quickRules.scoringSummary
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { showQuickRules = false },
            title = { Text("$localizedPresetName • ${strings.quickRules}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("${strings.objectiveLabel}: $displayObjective", style = MaterialTheme.typography.bodyMedium)
                    Text("${strings.turnFlowLabel}: $displayTurnFlow", style = MaterialTheme.typography.bodyMedium)
                    Text("${strings.scoringLabel}: $displayScoring", style = MaterialTheme.typography.bodyMedium)
                    val activeCustom = snapshot.ruleset.houseRules.entries.filter { (k, v) ->
                        snapshot.preset.defaultRuleset.houseRules[k] != v
                    }
                    if (activeCustom.isNotEmpty()) {
                        HorizontalDivider()
                        Text(strings.activeHouseRules, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                        for ((k, v) in activeCustom) {
                            val spec = specsByKey[k]
                            val label = when {
                                spec != null -> HouseRuleFormatter.formatRuleTitle(spec, activeLocale.code)
                                k == "startingBet" -> GameplayLocalization.tableUi("startingBetLabel", activeLocale.code)
                                k == AdventurousHouseRules.CUSTOM_SUITS_RULE_KEY -> GameplayLocalization.tableUi("customSuitsLabel", activeLocale.code)
                                k == "reverseRankOrder" -> GameplayLocalization.tableUi("reverseRankLabel", activeLocale.code)
                                else -> HouseRuleFormatter.formatRuleKeyTitle(k, k, activeLocale.code)
                            }
                            val formattedVal = when {
                                spec != null -> HouseRuleFormatter.formatOptionLabel(spec, v, activeLocale.code)
                                k == "startingBet" -> GameplayLocalization.tableUi("chipsUnitFormat", activeLocale.code, v)
                                k == AdventurousHouseRules.CUSTOM_SUITS_RULE_KEY -> GameplayLocalization.formatCustomSuitsValue(v, activeLocale.code)
                                else -> v
                            }
                            Text("• $label: $formattedVal", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (snapshot.seats.any { it.isAi }) {
                        HorizontalDivider()
                        Text(GameplayLocalization.settings("paceLabel", activeLocale.code), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                        val paceOptions = listOf(
                            750L to GameplayLocalization.settings("paceRelaxed", activeLocale.code),
                            380L to GameplayLocalization.settings("paceNormal", activeLocale.code),
                            120L to GameplayLocalization.settings("paceFast", activeLocale.code)
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(paceOptions) { (ms, label) ->
                                FilterChip(
                                    selected = aiPaceMs == ms,
                                    modifier = Modifier.spokenAsToggle(aiPaceMs == ms),
                                    onClick = { onSelectAiPaceMs(ms) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "table-history-btn") {
                            FilledTonalButton(
                                onClick = {
                                    showQuickRules = false
                                    showHistoryDialog = true
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(AppIcons.HistoryEdu, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (GameBuilder.isBuilt(snapshot.preset.id)) strings.houseRules else strings.historyAndFacts)
                            }
                        }
                        item(key = "table-glossary-btn") {
                            OutlinedButton(
                                onClick = {
                                    showQuickRules = false
                                    showGlossaryDialog = true
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(AppIcons.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.glossary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showQuickRules = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text(strings.close) }
            },
            dismissButton = onOpenTutorial?.let { openTut ->
                {
                    OutlinedButton(
                        onClick = {
                            showQuickRules = false
                            openTut()
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) { Text(strings.tutorial) }
                }
            }
        )
    }

    if (showHistoryDialog) {
        GameHistoryAndFactsDialog(
            preset = snapshot.preset,
            ruleset = snapshot.ruleset,
            onOpenTutorial = onOpenTutorial,
            onOpenGlossary = { showGlossaryDialog = true },
            onDismiss = { showHistoryDialog = false }
        )
    }

    if (showGlossaryDialog) {
        CardGlossaryDialog(onDismiss = { showGlossaryDialog = false })
    }

    if (showActionLogDialog) {
        RoundActionLogDialog(
            dealNumber = snapshot.dealNumber,
            entries = snapshot.recentLog,
            onDismiss = { showActionLogDialog = false }
        )
    }

    if (showRaiseDialog) {
        val bounds = snapshot.pokerRaiseBounds
        if (bounds != null && !bounds.isFixedLimit) {
            RaiseAmountDialog(
                bounds = bounds,
                onConfirmRaiseTo = { targetBet ->
                    showRaiseDialog = false
                    onTriggerAction("RAISE_TO:$targetBet")
                },
                onDismiss = { showRaiseDialog = false }
            )
        } else {
            showRaiseDialog = false
        }
    }

    inspectedHand?.let { inspection ->
        ScoringHandsInspectorDialog(
            inspection = inspection,
            skin = skin,
            learnerOverlay = learnerOverlay,
            onDismiss = { inspectedHand = null }
        )
    }
}

/** [hand] grouped into one stack per rank, highest rank first. */
private fun rankStacks(hand: List<Card>): List<List<Card>> =
    hand.groupBy { it.rank }.toList().sortedByDescending { it.first }.map { (_, cards) -> cards.sortedBy { it.suit } }

/**
 * Cards of one rank fanned as a single control, for games played by rank. The corner of every card
 * stays visible, and screen readers hear one button that names all the cards.
 */
@Composable
private fun RankStack(
    cards: List<Card>,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    onClick: () -> Unit,
    selected: Boolean = false,
    /** On when [onClick] selects the stack or puts it back, instead of playing it. */
    togglesSelection: Boolean = false,
    highlightedLegal: Boolean = true,
    width: Dp = LocalCardSize.current.width,
    height: Dp = LocalCardSize.current.height,
    onSwipeUpToPlay: (() -> Unit)? = null
) {
    val uiLoc = LocalAppLocale.current.code
    val step = width * 0.36f
    val lift by selectedCardLift(selected)
    val description = cards.joinToString(", ") {
        spokenCardLabel(it, CardVisualMapper.resolve(it, skin, learnerOverlay, uiLoc), uiLoc)
    }
    val unplayable = !selected && !highlightedLegal
    Box(
        modifier = Modifier
            .offset(y = lift)
            // Fades the stack as one, so covered cards don't show through the ones on top.
            .alpha(if (highlightedLegal) 1f else 0.58f)
            .then(if (togglesSelection) Modifier.spokenAsToggle(selected) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = if (unplayable) spokenUnplayable(description, uiLoc) else description
                if (!unplayable) {
                    stateDescription = GameplayLocalization.app(if (selected) "selected" else "playable", uiLoc)
                    this.selected = selected
                }
            }
    ) {
        Box(Modifier.width(width + step * (cards.size - 1)).height(height).clearAndSetSemantics {}) {
            cards.forEachIndexed { i, card ->
                Box(Modifier.offset(x = step * i)) {
                    ProceduralCardView(
                        card = card,
                        skin = skin,
                        learnerOverlay = learnerOverlay,
                        selected = selected,
                        width = width,
                        height = height,
                        onSwipeUpToPlay = onSwipeUpToPlay,
                        liftWhenSelected = false
                    )
                }
            }
        }
    }
}

/** The least height left for the table itself when much is said above it; that part then scrolls. */
private val LEAST_TABLE_HEIGHT = 150.dp

/**
 * Lays out the parts of the table screen, which come in this order: who plays and what happens, the table, and
 * the viewer's hand (left out for a spectator). They stand on top of each other and the table takes the room
 * that is left, or with [beside] the table takes one side, from top to bottom, and the others share the other.
 */
@Composable
private fun TableParts(beside: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { parts, constraints ->
        val (width, height) = constraints.maxWidth to constraints.maxHeight
        val gap = 12.dp.roundToPx()
        val side = if (beside) (width - gap) * 9 / 20 else width
        val free = Constraints(maxWidth = side, maxHeight = height)
        val hand = parts.getOrNull(2)?.measure(free.copy(minWidth = side))
        val below = height - (hand?.height ?: 0)
        val leastTable = if (beside) 0 else minOf(LEAST_TABLE_HEIGHT.roundToPx(), below / 2)
        val header = parts[0].measure(free.copy(minWidth = side, maxHeight = (below - leastTable).coerceAtLeast(0)))
        val table = parts[1].measure(
            if (beside) Constraints.fixed(width - gap - side, height)
            else Constraints.fixed(width, (below - header.height).coerceAtLeast(0))
        )
        layout(width, height) {
            val sideX = if (beside) table.width + gap else 0
            header.placeRelative(sideX, 0)
            table.placeRelative(0, if (beside) 0 else header.height)
            hand?.placeRelative(sideX, height - hand.height)
        }
    }
}

@Composable
private fun SwitchGameButton(onOpenSwitchGame: (() -> Unit)?) {
    if (onOpenSwitchGame == null) return
    FilledTonalButton(onClick = onOpenSwitchGame, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
        Text(GameplayLocalization.tableUi("switchGameKeepRoom", LocalAppLocale.current.code))
    }
}

private val HAND_GAP = 8.dp
/** Two rows of buttons and the top of a third, which tells that there are more to scroll to. */
private val MAX_BUTTONS_HEIGHT = 128.dp

/** Scrolls to the item at [index] unless all of it shows already. */
private suspend fun LazyListState.bringIntoView(index: Int, atOnce: Boolean) {
    val view = layoutInfo
    val item = view.visibleItemsInfo.firstOrNull { it.index == index }
    if (item != null && item.offset >= view.viewportStartOffset && item.offset + item.size <= view.viewportEndOffset) return
    if (atOnce) scrollToItem(index) else animateScrollToItem(index)
}

/**
 * The cards in the middle of the table, each with the name of the Player who put it there. The cards of a pile lie on one
 * another, the last on top and the corner of each in sight, with what the pile is underneath.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayedCards(
    played: List<TableStory.Played>,
    isAi: (Int?) -> Boolean,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    onClick: (() -> Unit)?
) {
    BoxWithConstraints {
        val card = LocalCardSize.current
        fun widthOf(group: TableStory.Played) =
            if (group.pile) card.width * (1 + (group.cards.size - 1) * PILE_STEP)
            else card.width * group.cards.size + HAND_GAP * (group.cards.size - 1)
        val gap = if (played.any { it.pile && it.cards.size > 1 }) PILE_GAP else HAND_GAP
        val room = (maxWidth - gap * (played.size - 1)) / played.fold(0.dp) { sum, group -> sum + widthOf(group) }
        // What doesn't fit side by side goes on in further rows, so that the whole table is in view.
        val wraps = room < ONE_ROW_FIT
        val fit = if (!wraps) room.coerceAtMost(1f) else if (room < CROWDED) CROWDED_FIT else WRAPPED_FIT
        val group: @Composable (TableStory.Played) -> Unit = { one ->
            PlayedGroup(one, DpSize(card.width * fit, card.height * fit), widthOf(one) * fit, isAi(one.seatIndex), skin, learnerOverlay, onClick)
        }
        if (wraps) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) { for (one in played) key(one.cards.first().id) { group(one) } }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
                items(played, key = { it.cards.first().id }) { group(it) }
            }
        }
    }
}

/** One card, pile or play of [PlayedCards], [width] wide, with whose it is or what it is underneath. */
@Composable
private fun PlayedGroup(
    group: TableStory.Played,
    card: DpSize,
    width: Dp,
    isAi: Boolean,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    onClick: (() -> Unit)?
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(if (group.pile) card.width * (PILE_STEP - 1) else HAND_GAP)) {
            for (one in group.cards) ProceduralCardView(
                card = one,
                skin = skin,
                learnerOverlay = learnerOverlay,
                width = card.width,
                height = card.height,
                onClick = onClick
            )
        }
        (group.label ?: group.displayName)?.let { name ->
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = if (group.label == null && isAi) FontFamily.Monospace else FontFamily.Default,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = if (group.label == null) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = width)
            )
        }
    }
}

/** Cards that keep their places in the [lines] of a grid, as large as the room allows up to [cardWidth]. */
@Composable
private fun CardGrid(lines: List<List<Card>>, cardWidth: Dp, skin: RegionalSuitSkin, learnerOverlay: LearnerOverlayConfig, onClick: (() -> Unit)?) {
    BoxWithConstraints {
        val gap = 4.dp
        val columns = lines.maxOf { it.size }
        val width = minOf(cardWidth, (maxWidth - gap * (columns - 1)) / columns)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (line in lines) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (card in line) ProceduralCardView(
                    card = card,
                    skin = skin,
                    learnerOverlay = learnerOverlay,
                    width = width,
                    height = width * WindowLayout.CARD_ASPECT,
                    onClick = onClick
                )
            }
        }
    }
}

/** What happened last at the table, newest at the bottom. Opens the whole log. */
@Composable
private fun RecentEvents(lines: List<String>, count: Int, onOpenLog: () -> Unit, openLogLabel: String) {
    val loc = LocalAppLocale.current.code
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = cardBorderStroke(),
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = openLogLabel, onClick = onOpenLog)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                lines.forEachIndexed { i, line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (i == lines.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (i == lines.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        // The newest line is read whole: a capture names every card it takes.
                        maxLines = if (i == lines.lastIndex) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = GameplayLocalization.tableUi("logCountFormat", loc, count),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}
/** Cards aren't made smaller than this share of their size to fit a hand; a longer hand scrolls. */
private const val MIN_HAND_FIT = 0.8f

/**
 * How much smaller to draw a hand of [count] cards so that all of it shows in [width] at once. Stays 1
 * when it fits already, and when it would still have to scroll with smaller cards, as on a phone.
 */
internal fun handFitScale(width: Dp, cardWidth: Dp, count: Int): Float {
    if (count < 1) return 1f
    val scale = (width - HAND_GAP * (count - 1)) / (cardWidth * count)
    return if (scale >= 1f || scale < MIN_HAND_FIT) 1f else scale
}

/** What the next Deal's button says once the Match has a winner; null while it goes on. */
private fun playAgainLabel(snapshot: TableUiSnapshot, loc: String): String? = when {
    !snapshot.isMatchOver -> null
    snapshot.matchChampionSeat != null -> GameplayLocalization.action("newTableResetChips", loc)
    else -> GameplayLocalization.action("newMatchResetScores", loc)
}

/** Cards in a hand when more than two people play at the table, and the least size for two. */
private val SMALL_CARD = DpSize(46.dp, 46.dp * WindowLayout.CARD_ASPECT)
/** The cards in the middle, which everybody looks at. */
private val MIDDLE_CARD = DpSize(58.dp, 82.dp)
/** From this width on, two Players sit at the sides; below it they stand side by side above the middle. */
private val ROOM_FOR_SIDES = 600.dp

/**
 * Turns what it holds by a quarter, for a Player at the side of the screen, and takes the room that it fills then.
 * The top of it points to the right for a Player at the left, and the other way round.
 */
private fun Modifier.quarterTurn(towardsRight: Boolean): Modifier = layout { measurable, constraints ->
    val upright = measurable.measure(Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth))
    layout(upright.height, upright.width) {
        upright.placeWithLayer((upright.height - upright.width) / 2, (upright.width - upright.height) / 2) {
            rotationZ = if (towardsRight) 90f else -90f
        }
    }
}

/**
 * Split Table: everybody in [places] plays on this one screen, each at a side of their own with their cards and
 * buttons towards them (Issue #61). The Players who are not here, computers and people on other devices, show in the
 * middle with the cards on the table.
 *
 * The cards lie face down until their Player peeks. Two people who race each other, as at Speed, keep theirs open.
 */
@Composable
private fun SplitTableScreen(
    snapshot: TableUiSnapshot,
    places: List<TableUiSnapshot>,
    /** Why the last move tried here can't be made. */
    refusal: String?,
    onExplainIllegalCard: (String) -> Unit,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    onTriggerSeatAction: (Int, String) -> Unit,
    onPlaySeatCards: (Int, List<Card>) -> Unit,
    leavingEndsGame: Boolean,
    onOpenSwitchGame: (() -> Unit)?,
    onExit: () -> Unit
) {
    val loc = LocalAppLocale.current.code
    val faceToFace = snapshot.seats.size == 2
    // Open Hands: every hand is face up for the whole table, so there is nothing to peek at.
    val race = TableStory.playsOpenFaceToFace(snapshot)
    val open = race || com.cardgames.core.catalog.BalanceHouseRules.openHands(snapshot.preset, snapshot.ruleset)
    var peekingSeats by remember(snapshot.matchId, snapshot.dealNumber) { mutableStateOf(emptySet<Int>()) }
    var triedBy by remember(snapshot.matchId) { mutableStateOf<Int?>(null) }
    // Everybody looks at the middle, whoever is to play.
    val shared = if (race) snapshot else TableStory.sharedMiddle(snapshot, places)

    val zone: @Composable (Int, DpSize, Modifier) -> Unit = { place, cardSize, modifier ->
        places.getOrNull(place)?.let { view ->
            val seat = view.viewingSeatIndex
            SplitTableZone(
                view = view,
                others = places.filter { it !== view },
                drawn = if (race) emptyList() else TableStory.ownMiddleCards(view, shared),
                roomy = faceToFace,
                peeking = open || seat in peekingSeats,
                onTogglePeek = if (open) null else ({
                    peekingSeats = if (seat in peekingSeats) peekingSeats - seat else peekingSeats + seat
                }),
                cardSize = cardSize,
                skin = skin,
                learnerOverlay = learnerOverlay,
                refusal = refusal.takeIf { triedBy == seat },
                onNotPlayable = { triedBy = seat; onExplainIllegalCard(view.cardPlayDisabledHint ?: GameplayLocalization.hint("cardCannotPlay", loc)) },
                onAction = { triedBy = seat; onTriggerSeatAction(seat, it) },
                onPlayCards = { triedBy = seat; onPlaySeatCards(seat, it) },
                modifier = modifier
            )
        }
    }
    val middle: @Composable (Modifier) -> Unit = { modifier ->
        SplitTableMiddle(
            snapshot = shared,
            others = snapshot.seats.filter { seat -> places.none { it.viewingSeatIndex == seat.seatIndex } },
            skin = skin,
            learnerOverlay = learnerOverlay,
            leavingEndsGame = leavingEndsGame,
            onNextDeal = { onTriggerSeatAction(places.first().viewingSeatIndex, "NEXT_DEAL") },
            onOpenSwitchGame = onOpenSwitchGame,
            onExit = onExit,
            modifier = modifier
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(8.dp)) {
            val gap = Arrangement.spacedBy(8.dp)
            // The first at the sides sits at the left, or at the right in a language written from there.
            val sitsLeft = LocalLayoutDirection.current == LayoutDirection.Ltr
            val cardHeight = if (faceToFace) (maxHeight * 0.14f).coerceIn(SMALL_CARD.height, LocalCardSize.current.height) else SMALL_CARD.height
            val card = DpSize(cardHeight / WindowLayout.CARD_ASPECT, cardHeight)
            if (maxHeight < 480.dp && maxWidth > maxHeight) {
                // A phone on its side is too low for Players above and below the cards.
                Row(Modifier.fillMaxSize(), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = gap) {
                        for (place in places.indices step 2) Box(Modifier.weight(1f)) { zone(place, card, Modifier.quarterTurn(towardsRight = sitsLeft).fillMaxWidth()) }
                    }
                    middle(Modifier.weight(1f).fillMaxHeight())
                    Column(verticalArrangement = gap) {
                        for (place in 1 until places.size step 2) Box(Modifier.weight(1f)) { zone(place, card, Modifier.quarterTurn(towardsRight = !sitsLeft).fillMaxWidth()) }
                    }
                }
            } else {
                val besideMiddle = maxWidth >= ROOM_FOR_SIDES
                Column(Modifier.fillMaxSize(), verticalArrangement = gap) {
                    zone(1, card, Modifier.fillMaxWidth().rotate(180f))
                    if (!besideMiddle && places.size > 2) Row(horizontalArrangement = gap) {
                        for (place in 2 until places.size) zone(place, card, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
                        if (besideMiddle) zone(2, card, Modifier.quarterTurn(towardsRight = sitsLeft))
                        middle(Modifier.weight(1f).fillMaxHeight())
                        if (besideMiddle) zone(3, card, Modifier.quarterTurn(towardsRight = !sitsLeft))
                    }
                    zone(0, card, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** What lies on the table between the Players of a [SplitTableScreen], and how the game stands for all of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitTableMiddle(
    snapshot: TableUiSnapshot,
    others: List<Seat>,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    leavingEndsGame: Boolean,
    onNextDeal: () -> Unit,
    onOpenSwitchGame: (() -> Unit)?,
    onExit: () -> Unit,
    modifier: Modifier
) {
    val loc = LocalAppLocale.current.code
    val status = TableStory.sharedStatus(snapshot)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = cardBorderStroke(emphasized = true),
        modifier = modifier
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
                )
                IconButton(onClick = onExit) {
                    Icon(
                        if (leavingEndsGame) Icons.Rounded.Close else AppIcons.Pause,
                        contentDescription = if (leavingEndsGame) GameplayLocalization.app("leaveTable", loc) else GameplayLocalization.app("pauseAndExit", loc)
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (others.isNotEmpty()) FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val onTurn = TableStory.seatToPlay(snapshot)
                    for (seat in others) Text(
                        text = listOfNotNull(
                            seat.displayName,
                            "${snapshot.cumulativeScores[seat.seatIndex] ?: 0}",
                            snapshot.visibleSeatCards.firstOrNull { it.seatIndex == seat.seatIndex }?.statusNote
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = if (seat.isAi) FontFamily.Monospace else FontFamily.Default,
                        fontWeight = if (onTurn == seat.seatIndex) FontWeight.Bold else FontWeight.Normal,
                        color = if (onTurn == seat.seatIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val played = TableStory.played(snapshot).ifEmpty {
                    snapshot.lastCompletedTrickCards.map { (who, card) -> TableStory.Played(null, who, listOf(card)) }
                }
                if (played.isEmpty()) {
                    Text(
                        text = LocalAppStrings.current.tableClear,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else CompositionLocalProvider(LocalCardSize provides MIDDLE_CARD) {
                    PlayedCards(
                        played = played,
                        isAi = { seat -> snapshot.seats.any { it.seatIndex == seat && it.isAi } },
                        skin = skin,
                        learnerOverlay = learnerOverlay,
                        onClick = null
                    )
                }
                // What happened last; after the Deal, who won it.
                val news = if (snapshot.dealComplete) snapshot.matchWinnerHeadline ?: snapshot.lastDealSummary?.headline else snapshot.recentLog.lastOrNull()
                news?.takeIf { it != status }?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
                if (snapshot.dealComplete) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    Button(onClick = onNextDeal, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                        Text(playAgainLabel(snapshot, loc) ?: GameplayLocalization.action("startDealFormat", loc, snapshot.dealNumber + 1))
                    }
                    SwitchGameButton(onOpenSwitchGame)
                }
            }
        }
    }
}

/** What the button that plays [count] selected cards says. */
private fun playLabel(snapshot: TableUiSnapshot, count: Int): String = when {
    snapshot.cardPick.fixedSize != null -> "${snapshot.playActionLabel} ($count/${snapshot.cardPick.fixedSize})"
    // Games played one card at a time have nothing to count.
    count > 1 -> "${snapshot.playActionLabel} ($count)"
    else -> snapshot.playActionLabel
}

/** The side of the screen that belongs to one Player of a [SplitTableScreen]: [view] is the table as they see it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitTableZone(
    view: TableUiSnapshot,
    others: List<TableUiSnapshot>,
    /** Cards that only this Player may see and that are not in their hand yet. */
    drawn: List<Card>,
    roomy: Boolean,
    peeking: Boolean,
    onTogglePeek: (() -> Unit)?,
    cardSize: DpSize,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    refusal: String?,
    /** A press on a card that can't be played now, to say why. */
    onNotPlayable: () -> Unit,
    onAction: (String) -> Unit,
    onPlayCards: (List<Card>) -> Unit,
    modifier: Modifier
) {
    val loc = LocalAppLocale.current.code
    val seat = view.viewingSeatIndex
    val controls = remember(view.preset.id, view.ruleset) { TableControls.forGame(view.preset, view.ruleset) }
    val row = view.visibleSeatCards.firstOrNull { it.seatIndex == seat }
    val name = view.seats.first { it.seatIndex == seat }.displayName
    val score = view.cumulativeScores[seat] ?: 0
    val isTurn = TableStory.seatToPlay(view) == seat
    // A hand that its Player may not look at either, as at Snap, leaves nothing to peek at.
    // What is turned up for everybody in a row of cards, as at Golf, needs no peek.
    val open = remember(view, others) { if (view.handOrder == HandOrder.FIXED && TurnWatch.hasTurns(view.preset)) TableStory.openHandCards(view, others) else emptySet() }
    val canPeek = onTogglePeek != null && (drawn.isNotEmpty() || view.handCards.withIndex().any { (i, card) -> i !in view.faceDownHandIndices && card.id !in open })
    // A turn or a hand that changes starts anew, so a card that comes back later isn't picked already.
    var picked by remember(view.matchId, view.dealNumber, view.activeSeatIndex, view.handCards.map { it.id }) { mutableStateOf(emptySet<Int>()) }
    fun playable(card: Card) = view.canPlayCardsNow && (view.legalCardIds.isEmpty() || card.id in view.legalCardIds)
    // With nothing left to look at, the next cards come face down again.
    LaunchedEffect(canPeek) { if (!canPeek && peeking) onTogglePeek?.invoke() }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isTurn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(emphasized = isTurn),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name.let { if (onTogglePeek == null) GameplayLocalization.tableUi("scoreLabelFormat", loc, it, score) else "$it • $score" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                // The cards themselves can be pressed to peek too, so the button need not take the room of a large one.
                if (canPeek) CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (roomy) 48.dp else 32.dp) {
                    OutlinedButton(
                        onClick = { onTogglePeek?.invoke() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 32.dp)
                    ) {
                        Text(GameplayLocalization.tableUi(if (peeking) "hideCards" else "peekCards", loc), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            // Each Player reads their own side of the story, such as how many cards they have left.
            // Without a hand there is nothing to peek at, so nobody can look away from what it says of their points.
            val readByAll = if (canPeek) !peeking else onTogglePeek != null && view.handCards.isEmpty()
            (if (readByAll) TableStory.openStatus(view, others, loc) else TableStory.ownStatus(view))?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            refusal?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            // A press plays a card at once where moves take one. Where they can take several, as a meld does, it picks the card.
            val picksSeveral = view.canPlayCardsNow && !controls.playsByRank && view.cardPick.sizes.let { sizes -> sizes.isEmpty() || sizes.any { it > 1 } }
            val chosen = if (picksSeveral) view.handCards.filter { it.id in picked && playable(it) } else emptyList()
            // With nothing to peek at, or cards picked that lie open, the button is there without a peek.
            if (picksSeveral && (peeking || !canPeek || chosen.isNotEmpty())) {
                Button(
                    onClick = { onPlayCards(chosen) },
                    enabled = view.cardPick.allows(chosen.size),
                    modifier = Modifier.defaultMinSize(minHeight = if (roomy) 48.dp else 40.dp)
                ) { Text(playLabel(view, chosen.size)) }
            }
            // While the cards lie face down, so do the moves that give them away.
            val buttons = if (view.dealComplete) emptyList() else view.actionButtons
                .filterNot { canPeek && !peeking && TableStory.givesAwayHand(it.id, it.label, view, loc, drawn) }
            if (buttons.isNotEmpty()) FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (button in buttons) key(button.id) {
                    val large = Modifier.defaultMinSize(minHeight = if (roomy) 48.dp else 40.dp)
                    if (button.id == "FLIP" || button.id == "BATTLE_FLIP") {
                        Button(onClick = { onAction(button.id) }, modifier = large) { Text(button.label) }
                    } else {
                        FilledTonalButton(onClick = { onAction(button.id) }, modifier = large) { Text(button.label) }
                    }
                }
            }
            if (view.handCards.isNotEmpty()) BoxWithConstraints(contentAlignment = Alignment.Center) {
                val gap = 6.dp
                // As many cards as fit side by side get a little smaller for it, and the rest scrolls.
                val fitting = (maxWidth - gap * (view.handCards.size - 1)) / view.handCards.size
                val width = fitting.coerceIn(minOf(SMALL_CARD.width, cardSize.width), cardSize.width)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    // Only while peeking: stacks of face-down cards would give away the pairs in a hand.
                    if (peeking && controls.playsByRank && view.faceDownHandIndices.isEmpty()) {
                        items(rankStacks(view.handCards), key = { "rank-${it.first().rank}" }) { stack ->
                            RankStack(
                                cards = stack,
                                skin = skin,
                                learnerOverlay = learnerOverlay,
                                highlightedLegal = playable(stack.first()),
                                width = cardSize.width,
                                height = cardSize.height,
                                onClick = { if (playable(stack.first())) onPlayCards(listOf(stack.first())) }
                            )
                        }
                    } else itemsIndexed(view.handCards, key = { _, card -> card.id }) { index, card ->
                        val unseen = index in view.faceDownHandIndices
                        val hidden = unseen || !peeking && card.id !in open
                        // A card its own Player can't see either is turned up or swapped by a press on its back, as at Golf.
                        val blind = unseen && view.canPlayCardsNow && card.id in view.legalCardIds
                        ProceduralCardView(
                            card = card,
                            skin = skin,
                            learnerOverlay = learnerOverlay,
                            highlightedLegal = if (unseen) blind && (peeking || !canPeek) else !hidden && playable(card),
                            faceDown = hidden,
                            width = width,
                            height = width * WindowLayout.CARD_ASPECT,
                            onClick = when {
                                !peeking && canPeek && card.id !in open || !peeking && drawn.isNotEmpty() -> onTogglePeek
                                unseen -> if (blind) ({ onPlayCards(listOf(card)) }) else null
                                hidden -> null
                                else -> ({
                                    when {
                                        !playable(card) && card.id !in picked -> onNotPlayable()
                                        picksSeveral -> picked = view.toggleSelection(picked, card)
                                        else -> onPlayCards(listOf(card))
                                    }
                                })
                            },
                            selected = !hidden && picksSeveral && card.id in picked,
                            togglesSelection = !hidden && picksSeveral
                        )
                    }
                }
            }
            if ((peeking || view.dealComplete) && drawn.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(drawn, key = { "drawn-${it.id}" }) { card ->
                    ProceduralCardView(card = card, skin = skin, learnerOverlay = learnerOverlay, width = SMALL_CARD.width, height = SMALL_CARD.height)
                }
            }
            // Cards in front of a Player that lie neither in their hand nor in the middle.
            val inHand = view.handCards.mapTo(HashSet()) { it.id }
            row?.takeIf { !TableStory.showsInTheMiddle(it, view) }?.cards?.filter { it.id !in inHand }?.takeIf { it.isNotEmpty() }?.let { cards ->
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(cards, key = { "front-${it.id}" }) { card ->
                        ProceduralCardView(card = card, skin = skin, learnerOverlay = learnerOverlay, width = SMALL_CARD.width, height = SMALL_CARD.height)
                    }
                }
            }
        }
    }
}

/**
 * Glanceable, unclipped human-readable Deal Summary & Scoreboard rendered on Deal completion
 * with visual board cards, outlined local player hand, and tap-to-inspect scoring hands.
 */
@Composable
private fun DealSummaryCard(
    summary: DealSummary,
    matchWinnerHeadline: String? = null,
    /** How the points came about, from the log. */
    closingLines: List<String> = emptyList(),
    /** The rows each Player's cards lie in; null shows them all in one. */
    cardRows: (List<Card>) -> List<List<Card>>? = { null },
    /** Puts the points beside the last cards, where the table is wide but not high. */
    sideBySide: Boolean = false,
    viewingSeatIndex: Int = 0,
    skin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC,
    learnerOverlay: LearnerOverlayConfig = LearnerOverlayConfig(),
    showsScoringHands: Boolean = true,
    inspectsTable: Boolean = true,
    onInspectCards: (heading: String, cards: List<Card>, board: List<Card>) -> Unit = { _, _, _ -> }
) {
    val loc = LocalAppLocale.current.code
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = cardBorderStroke(emphasized = true),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (matchWinnerHeadline != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    border = cardBorderStroke(emphasized = true),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = AppIcons.EmojiEvents,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = matchWinnerHeadline,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = GameplayLocalization.tableUi("playAgainForNewMatch", loc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = AppIcons.EmojiEvents,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = summary.headline,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            val howItEnded: @Composable () -> Unit = {
                // The shared board or starter, or the last cards played (tap to inspect where a hand counts them)
                if (summary.boardCards.isNotEmpty()) {
                    val boardTitle = summary.boardLabel ?: GameplayLocalization.tableUi("boardCards", loc)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = inspectsTable,
                                role = Role.Button,
                                onClickLabel = GameplayLocalization.tableUi("tapToInspect", loc)
                            ) {
                                onInspectCards(boardTitle, summary.boardCards, emptyList())
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = boardTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (inspectsTable) Text(
                                text = GameplayLocalization.tableUi("tapToInspect", loc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(summary.boardCards, key = { "sum-board-${it.id}" }) { card ->
                                ProceduralCardView(
                                    card = card,
                                    skin = skin,
                                    learnerOverlay = learnerOverlay,
                                    width = 52.dp,
                                    height = 74.dp,
                                    onClick = if (inspectsTable) {
                                        { onInspectCards(boardTitle, summary.boardCards, emptyList()) }
                                    } else null
                                )
                            }
                        }
                    }
                }

                if (closingLines.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (line in closingLines) Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Visual Cribbage Crib or extra revealed bonus cards (tap to inspect with board/starter context)
                if (summary.extraCards.isNotEmpty()) {
                    val extraTitle = summary.extraCardsLabel ?: GameplayLocalization.tableUi("cribCards", loc)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = inspectsTable,
                                role = Role.Button,
                                onClickLabel = GameplayLocalization.tableUi("tapToInspect", loc)
                            ) {
                                onInspectCards(extraTitle, summary.extraCards, summary.boardCards)
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = extraTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            if (inspectsTable) Text(
                                text = GameplayLocalization.tableUi("tapToInspect", loc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(summary.extraCards, key = { "sum-extra-${it.id}" }) { card ->
                                ProceduralCardView(
                                    card = card,
                                    skin = skin,
                                    learnerOverlay = learnerOverlay,
                                    width = 50.dp,
                                    height = 70.dp,
                                    onClick = if (inspectsTable) {
                                        { onInspectCards(extraTitle, summary.extraCards, summary.boardCards) }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
            val points: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = GameplayLocalization.tableUi("playerCol", loc),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1.4f)
                    )
                    Text(
                        text = GameplayLocalization.tableUi("dealCol", loc),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(0.7f)
                    )
                    Text(
                        text = GameplayLocalization.tableUi("totalColFormat", loc, summary.unitLabel),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                for (row in summary.rows) {
                    val isLocalPlayer = row.seatIndex == viewingSeatIndex
                    val deltaText = when {
                        row.dealDelta > 0 -> "+${row.dealDelta}"
                        else -> "${row.dealDelta}"
                    }
                    val inspectTitle = "${row.displayName} • ${GameplayLocalization.tableUi("handsLabel", loc)}"
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = when {
                            row.isWinner -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                            isLocalPlayer -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.48f)
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = if (isLocalPlayer) {
                            BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary)
                        } else if (row.isWinner) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = showsScoringHands && row.revealedCards.isNotEmpty(),
                                role = Role.Button,
                                onClickLabel = inspectTitle
                            ) {
                                onInspectCards(inspectTitle, row.revealedCards, summary.boardCards)
                            }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1.4f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = row.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontFamily = if (row.isAi) FontFamily.Monospace else FontFamily.Default,
                                            fontWeight = if (row.isWinner || isLocalPlayer) FontWeight.Bold else FontWeight.Medium,
                                            color = if (row.isWinner) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isLocalPlayer) {
                                            Surface(
                                                shape = MaterialTheme.shapes.small,
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = GameplayLocalization.tableUi("youBadge", loc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (row.isWinner) {
                                            Surface(
                                                shape = MaterialTheme.shapes.small,
                                                color = MaterialTheme.colorScheme.tertiary
                                            ) {
                                                Text(
                                                    text = GameplayLocalization.tableUi("winBadge", loc),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onTertiary,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    row.handDescription?.let { desc ->
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (row.isWinner) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                                Text(
                                    text = deltaText,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        row.dealDelta > 0 -> MaterialTheme.colorScheme.primary
                                        row.dealDelta < 0 -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.weight(0.7f)
                                )
                                Column(modifier = Modifier.weight(0.9f)) {
                                    Text(
                                        text = "${row.newTotal}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (row.isWinner) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    row.netProfit?.let { net ->
                                        if (net != row.newTotal.toLong()) {
                                            Text(
                                                text = GameplayLocalization.tableUi("netFormat", loc, GameplayLocalization.bidiIsolateLtr(net.toString(), loc)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (net < 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            if (row.revealedCards.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    val rows = remember(row.revealedCards) { cardRows(row.revealedCards) }
                                    if (rows != null) CardGrid(
                                        rows, 44.dp, skin, learnerOverlay,
                                        onClick = if (showsScoringHands) {
                                            { onInspectCards(inspectTitle, row.revealedCards, summary.boardCards) }
                                        } else null
                                    ) else LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        items(row.revealedCards, key = { "sum-${row.seatIndex}-${it.id}" }) { card ->
                                            ProceduralCardView(
                                                card = card,
                                                skin = skin,
                                                learnerOverlay = learnerOverlay,
                                                width = 48.dp,
                                                height = 68.dp,
                                                onClick = if (showsScoringHands) {
                                                    { onInspectCards(inspectTitle, row.revealedCards, summary.boardCards) }
                                                } else null
                                            )
                                        }
                                    }
                                    if (showsScoringHands) {
                                        Text(
                                            text = if (isLocalPlayer) {
                                                GameplayLocalization.tableUi("yourHandTapBreakdown", loc)
                                            } else {
                                                GameplayLocalization.tableUi("tapCardsBreakdown", loc)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isLocalPlayer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (sideBySide && (summary.boardCards.isNotEmpty() || summary.extraCards.isNotEmpty() || closingLines.isNotEmpty())) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { howItEnded() }
                    Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(8.dp)) { points() }
                }
            } else {
                howItEnded()
                HorizontalDivider()
                points()
            }
        }
    }
}

/**
 * Interactive visual breakdown of all scoring hands, melds, draws, and point cards
 * found within any tapped set of visible cards on the table or in the Deal Summary.
 */
@Composable
private fun ScoringHandsInspectorDialog(
    inspection: ScoringHandInspection,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val loc = LocalAppLocale.current.code
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = inspection.heading,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = inspection.subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            SelectableText {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (inspection.inspectedCards.isNotEmpty()) {
                        DisableSelection {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(inspection.inspectedCards, key = { "insp-all-${it.id}" }) { card ->
                                    ProceduralCardView(
                                        card = card,
                                        skin = skin,
                                        learnerOverlay = learnerOverlay,
                                        width = 50.dp,
                                        height = 70.dp
                                    )
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                    Text(
                        text = GameplayLocalization.tableUi("scoringHandsTitle", loc),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    for ((idx, entry) in inspection.entries.withIndex()) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (entry.highlighted) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = cardBorderStroke(emphasized = entry.highlighted),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (entry.highlighted) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    entry.pointsLabel?.let { badge ->
                                        Surface(
                                            shape = MaterialTheme.shapes.small,
                                            color = if (entry.highlighted) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            }
                                        ) {
                                            Text(
                                                text = badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (entry.highlighted) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = entry.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (entry.highlighted) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                if (entry.cards.isNotEmpty()) {
                                    DisableSelection {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            items(entry.cards, key = { "insp-e-$idx-${it.id}" }) { card ->
                                                ProceduralCardView(
                                                    card = card,
                                                    skin = skin,
                                                    learnerOverlay = learnerOverlay,
                                                    width = 42.dp,
                                                    height = 58.dp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text(strings.close) }
        }
    )
}

/**
 * Interactive raise-sizing dialog for No-Limit and Pot-Limit Poker hands (Issue #44):
 * combines a continuous slider, direct numeric text box, and quick pot-fraction shortcuts.
 */
@Composable
private fun RaiseAmountDialog(
    bounds: PokerRaiseBounds,
    onConfirmRaiseTo: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val loc = LocalAppLocale.current.code
    val minTo = bounds.minRaiseTo.coerceAtLeast(1L)
    val maxTo = bounds.maxRaiseTo.coerceAtLeast(minTo)
    var raiseTo by remember(minTo, maxTo) { mutableStateOf(minTo) }
    var textValue by remember(minTo, maxTo) { mutableStateOf(minTo.toString()) }
    // The typed amount is what gets submitted: an empty or out-of-range entry blocks confirmation
    // instead of silently submitting a different (clamped or previous) amount.
    val typedAmount = textValue.toLongOrNull()
    val typedAmountValid = typedAmount != null && typedAmount in minTo..maxTo

    val halfPotTo = bounds.potRaiseTo(part = 2).coerceIn(minTo, maxTo)
    val fullPotTo = bounds.potRaiseTo().coerceIn(minTo, maxTo)

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(GameplayLocalization.tableUi("chooseRaiseAmount", loc), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = GameplayLocalization.tableUi("raiseStatsFormat", loc, bounds.potSize, bounds.currentBet, bounds.stack),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(GameplayLocalization.tableUi("raiseToLabel", loc), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = GameplayLocalization.tableUi("minMaxFormat", loc, minTo, maxTo),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(7)
                            textValue = digits
                            digits.toLongOrNull()?.takeIf { it in minTo..maxTo }?.let { parsed ->
                                raiseTo = parsed
                            }
                        },
                        label = { Text(GameplayLocalization.tableUi("totalBetLabel", loc)) },
                        isError = !typedAmountValid,
                        supportingText = if (!typedAmountValid) {
                            { Text(GameplayLocalization.tableUi("minMaxFormat", loc, minTo, maxTo)) }
                        } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(124.dp)
                    )
                }
                if (maxTo > minTo) {
                    Slider(
                        value = raiseTo.toFloat().coerceIn(minTo.toFloat(), maxTo.toFloat()),
                        onValueChange = { v ->
                            val next = v.toLong().coerceIn(minTo, maxTo)
                            raiseTo = next
                            textValue = next.toString()
                        },
                        valueRange = minTo.toFloat()..maxTo.toFloat(),
                        modifier = Modifier.semantics {
                            contentDescription = GameplayLocalization.tableUi("raiseToBtnFormat", loc, raiseTo)
                        }
                    )
                }
                // Where two of them come to the same amount, the later one says it best: "All-In" rather than "Min".
                val shortcuts = listOfNotNull(
                    GameplayLocalization.tableUi("minChipFormat", loc, minTo) to minTo,
                    "½ ${GameplayLocalization.tableUi("potChipFormat", loc, halfPotTo)}" to halfPotTo,
                    GameplayLocalization.tableUi("potChipFormat", loc, fullPotTo) to fullPotTo,
                    (GameplayLocalization.tableUi("allInChipFormat", loc, maxTo) to maxTo).takeIf { bounds.reachesAllIn }
                ).asReversed().distinctBy { it.second }.asReversed()
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shortcuts) { (label, target) ->
                        FilterChip(
                            selected = raiseTo == target,
                            onClick = {
                                raiseTo = target
                                textValue = target.toString()
                            },
                            label = { Text(label) },
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp).spokenAsToggle(raiseTo == target)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { typedAmount?.takeIf { typedAmountValid }?.let(onConfirmRaiseTo) },
                enabled = typedAmountValid,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(
                    if (raiseTo >= maxTo) GameplayLocalization.tableUi("allInChipFormat", loc, maxTo)
                    else GameplayLocalization.tableUi("raiseToBtnFormat", loc, raiseTo)
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

/**
 * Scrollable turn-by-turn action log for the current deal (Issue #50).
 */
@Composable
private fun RoundActionLogDialog(
    dealNumber: Int,
    entries: List<String>,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val loc = LocalAppLocale.current.code
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(GameplayLocalization.tableUi("actionLogTitleFormat", loc, dealNumber), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = GameplayLocalization.tableUi("recordedEventsFormat", loc, entries.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            SelectableText {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entries.isEmpty()) {
                        Text(GameplayLocalization.tableUi("noMovesRecorded", loc), style = MaterialTheme.typography.bodySmall)
                    } else {
                        entries.asReversed().forEachIndexed { idx, line ->
                            val stepNum = entries.size - idx
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (idx == 0) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "$stepNum. $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (idx == 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text(strings.close) }
        }
    )
}

/**
 * Multi-deal Match Score Ledger showing per-deal deltas and running totals for every Seat (Issue #57).
 */
@Composable
private fun MatchScoreLedgerDialog(
    seats: List<Seat>,
    ledger: List<DealScoreEntry>,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val loc = LocalAppLocale.current.code
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = GameplayLocalization.tableUi("scorecardTitle", loc),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            SelectableText {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (ledger.isEmpty()) {
                        Text(
                            text = GameplayLocalization.tableUi("noCompletedDealsYet", loc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        // Header row
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "#",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(28.dp)
                            )
                            for (seat in seats) {
                                Text(
                                    text = seat.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        HorizontalDivider()
                        for (entry in ledger) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "D${entry.dealNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(28.dp)
                                )
                                for (seat in seats) {
                                    val delta = entry.deltasBySeat[seat.seatIndex] ?: 0
                                    val total = entry.totalsBySeat[seat.seatIndex] ?: 0
                                    val sign = if (delta > 0) "+$delta" else "$delta"
                                    Text(
                                        text = "$total ($sign)",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text(strings.close) }
        }
    )
}

/**
 * Between-Deal Drop-In House Rule Proposal Dialog (Issue #55).
 */
@Composable
private fun DropInRuleProposalDialog(
    preset: com.cardgames.core.catalog.PresetMetadata,
    ruleset: Ruleset,
    onPropose: (key: String, value: String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val loc = LocalAppLocale.current.code
    val specs = com.cardgames.core.model.HouseRuleAdvisor.visibleSpecs(preset).filter { it.allowedValues.size >= 2 }
    var selectedSpec by remember(preset.id) { mutableStateOf(specs.firstOrNull()) }
    var selectedValue by remember(selectedSpec) {
        val sp = selectedSpec
        val cur = sp?.let { ruleset.stringRule(it.key, it.defaultValue) }
        mutableStateOf(sp?.allowedValues?.firstOrNull { it != cur } ?: sp?.allowedValues?.firstOrNull().orEmpty())
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = GameplayLocalization.tableUi("proposeRuleTitle", loc),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SelectableText {
                    Text(
                        text = GameplayLocalization.tableUi("proposeRuleSubtitle", loc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(specs, key = { it.key }) { spec ->
                        FilterChip(
                            selected = selectedSpec?.key == spec.key,
                            modifier = Modifier.spokenAsToggle(selectedSpec?.key == spec.key),
                            onClick = { selectedSpec = spec },
                            label = { Text(HouseRuleFormatter.formatRuleTitle(spec, loc)) }
                        )
                    }
                }
                selectedSpec?.let { spec ->
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(spec.allowedValues) { option ->
                            FilterChip(
                                selected = selectedValue == option,
                                modifier = Modifier.spokenAsToggle(selectedValue == option),
                                onClick = { selectedValue = option },
                                label = { Text(HouseRuleFormatter.formatOptionLabel(spec, option, loc)) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedSpec != null && selectedValue.isNotBlank(),
                onClick = {
                    selectedSpec?.let { onPropose(it.key, selectedValue) }
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text(GameplayLocalization.tableUi("submitProposal", loc)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

/**
 * A [TopAppBar] whose [actions] move a little closer together when a narrow phone can't fit them all beside
 * the [navigationIcon]. Left to itself, the bar would lay the first of them over that button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TableTopAppBar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    colors: TopAppBarColors
) {
    TopAppBar(
        title = title,
        navigationIcon = navigationIcon,
        colors = colors,
        actions = {
            val row = this
            Layout(content = { row.actions() }) { measurables, constraints ->
                val buttons = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
                val wanted = buttons.sumOf { it.width }
                val last = buttons.lastOrNull()?.width ?: 0
                // The button before them, with the bar's own margin.
                val room = if (constraints.hasBoundedWidth) constraints.maxWidth - 52.dp.roundToPx() else wanted
                val closer = if (wanted <= room || wanted == last) 1f else ((room - last).toFloat() / (wanted - last)).coerceAtLeast(0f)
                val height = buttons.maxOfOrNull { it.height } ?: 0
                layout(minOf(wanted, maxOf(room, last)), height) {
                    var x = 0f
                    for (button in buttons) {
                        button.placeRelative(x.toInt(), (height - button.height) / 2)
                        x += button.width * closer
                    }
                }
            }
        }
    )
}

/** A fact about the deal, like its trumps: looks like a chip but isn't one, so nothing offers it as a button. */
@Composable
internal fun FeltNote(label: @Composable () -> Unit, leadingIcon: (@Composable () -> Unit)? = null) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .padding(start = if (leadingIcon == null) 16.dp else 8.dp, end = 16.dp)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leadingIcon?.invoke()
            ProvideTextStyle(MaterialTheme.typography.labelLarge, label)
        }
    }
}

/** One line above the Seats that says why the table waits; [onClick] leads to where the Player can change that. */
@Composable
private fun ConnectionNotice(text: String, onClick: (() -> Unit)?) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            modifier = Modifier.defaultMinSize(minHeight = if (onClick != null) 48.dp else 0.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
    }
}
