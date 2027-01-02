@file:OptIn(ExperimentalLayoutApi::class)

package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.recordedPlayerName
import kotlinx.coroutines.delay

/**
 * Parses serialized card codes (e.g. "SA", "H10", "DK", "CQ", "JK1") from replay events
 * and shown-hand records into renderable [Card] objects for visual replay playback (Issue #51).
 */
internal object ReplayCardCodeParser {
    private val codeRegex = Regex("""\b(JK[12]?|[SHDC][2-9JQKA]|[SHDC]10)\b""")
    /** Trick events record `card.displayName`, such as "A of Spades". */
    private val displayNameRegex = Regex("""\b(A|K|Q|J|10|[2-9]) of (Spades|Hearts|Diamonds|Clubs)\b""")
    private val frenchDecks = setOf(DeckSystemIds.FRENCH_52, DeckSystemIds.FRENCH_54_JOKERS)

    /** Only French codes decode faithfully; other decks (Latin S2/B2 and so on) stay as raw text. */
    fun supportsDeck(deckSystemId: String?): Boolean = deckSystemId in frenchDecks

    /** All-or-nothing: a partial reconstruction would hide cards, so any unknown code returns null. */
    fun parseAll(codes: List<String>, deckSystemId: String?, seedOffset: Int = 0): List<Card>? {
        if (!supportsDeck(deckSystemId)) return null
        val cards = codes.mapIndexed { idx, code -> parseCode(code, seedOffset + idx) ?: return null }
        return cards.takeIf { it.isNotEmpty() }
    }

    fun parseCode(raw: String, indexId: Int = 0): Card? {
        val code = raw.trim().uppercase()
        if (code.startsWith("JK")) {
            return Card(
                id = 90_000 + indexId,
                deckSystemId = DeckSystemIds.FRENCH_54_JOKERS,
                copyIndex = 0,
                suit = "JOKER",
                rank = 15,
                code = code,
                displayName = "Joker"
            )
        }
        if (code.length < 2) return null
        val suit = when (code[0]) {
            'S' -> "SPADES"
            'H' -> "HEARTS"
            'D' -> "DIAMONDS"
            'C' -> "CLUBS"
            else -> return null
        }
        val rankStr = code.substring(1)
        val rank = when (rankStr) {
            "A" -> 14
            "K" -> 13
            "Q" -> 12
            "J" -> 11
            else -> rankStr.toIntOrNull()?.takeIf { it in 2..10 } ?: return null
        }
        return Card(
            id = 80_000 + indexId,
            deckSystemId = DeckSystemIds.FRENCH_52,
            copyIndex = 0,
            suit = suit,
            rank = rank,
            code = code,
            displayName = "$rankStr of ${suit.lowercase().replaceFirstChar { it.uppercase() }}"
        )
    }

    fun extractCardsFromEvent(eventText: String, seedOffset: Int = 0, deckSystemId: String? = DeckSystemIds.FRENCH_52): List<Card> {
        if (!supportsDeck(deckSystemId)) return emptyList()
        val codes = (codeRegex.findAll(eventText).map { it.range.first to it.value } +
            displayNameRegex.findAll(eventText).map { m ->
                m.range.first to "${m.groupValues[2].first()}${m.groupValues[1]}"
            }).sortedBy { it.first }.map { it.second }.toList()
        return codes.mapIndexedNotNull { idx, code -> parseCode(code, seedOffset + idx) }
    }
}

/**
 * Interactive Visual Step-Through Deal Replay & Fairness Audit Viewer (Issues #19, #51).
 * Steps through every recorded event with Play/Pause/Prev/Next controls, renders cards visually
 * using [ProceduralCardView] for both event moves and revealed showdown hands, preserves
 * folded-hand privacy redaction, and displays the SHA-256 deck commitment hash.
 */
@Composable
fun DealReplayViewerDialog(
    record: DealReplayRecord,
    skin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val localeCode = LocalAppLocale.current.code
    val presetTitle = remember(record.presetId, localeCode) {
        CatalogLocalizationRegistry.resolvePreset(record.presetId, localeCode)?.displayName ?: record.presetId
    }
    val totalSteps = record.events.size
    var stepIndex by remember(record.dealId) { mutableStateOf(0) }
    var isPlaying by remember(record.dealId) { mutableStateOf(false) }

    LaunchedEffect(isPlaying, stepIndex, totalSteps) {
        if (isPlaying && totalSteps > 1) {
            if (stepIndex >= totalSteps - 1) {
                isPlaying = false
            } else {
                delay(900L)
                stepIndex = (stepIndex + 1).coerceAtMost(totalSteps - 1)
            }
        }
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(AppIcons.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(
                        text = "$presetTitle • ${GameplayLocalization.tableUi("visualReplay", localeCode)}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = GameplayLocalization.tableUi("matchStepsFormat", localeCode, record.matchId, record.events.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Fairness Audit Commitment Card
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = cardBorderStroke()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                AppIcons.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = GameplayLocalization.tableUi("fairnessAuditTitle", localeCode),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        val hash = record.auditDeckCommitmentHash
                        Text(
                            text = if (!hash.isNullOrBlank()) "SHA-256: ${hash.take(24)}...${hash.takeLast(8)}"
                            else GameplayLocalization.tableUi("localSummaryNoHash", localeCode),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (record.redactedFoldedPeers.isNotEmpty()) {
                            Text(
                                text = GameplayLocalization.tableUi("privacyRedactedFormat", localeCode, record.redactedFoldedPeers.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                // Visual Step-Through Player (Play/Pause + Rendered Cards)
                if (totalSteps > 0) {
                    val activeEvent = record.events[stepIndex]
                    val activeCards = remember(stepIndex, activeEvent) {
                        ReplayCardCodeParser.extractCardsFromEvent(activeEvent, seedOffset = stepIndex * 16, deckSystemId = record.deckSystemId)
                    }
                    // Cumulative cards played up to the current step (recent 6)
                    val recentTableCards = remember(stepIndex, record.dealId) {
                        val collected = mutableListOf<Card>()
                        for (i in 0..stepIndex) {
                            collected += ReplayCardCodeParser.extractCardsFromEvent(record.events[i], seedOffset = i * 16, deckSystemId = record.deckSystemId)
                        }
                        collected.takeLast(6)
                    }

                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = cardBorderStroke(emphasized = true)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val stepLabel = GameplayLocalization.tableUi("stepOfFormat", localeCode, stepIndex + 1, totalSteps)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stepLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                FilledTonalButton(
                                    onClick = {
                                        if (!isPlaying && stepIndex >= totalSteps - 1) {
                                            stepIndex = 0
                                        }
                                        isPlaying = !isPlaying
                                    },
                                    enabled = totalSteps > 1,
                                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        if (isPlaying) GameplayLocalization.tableUi("pause", localeCode)
                                        else GameplayLocalization.tableUi("playBtn", localeCode)
                                    )
                                }
                            }
                            Text(
                                text = activeEvent,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
                            val cardsToRender = activeCards.ifEmpty { recentTableCards }
                            if (cardsToRender.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = if (activeCards.isNotEmpty()) GameplayLocalization.tableUi("cardsInMove", localeCode)
                                        else GameplayLocalization.tableUi("recentTableCards", localeCode),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(cardsToRender, key = { "rep-card-${it.id}" }) { card ->
                                            ProceduralCardView(
                                                card = card,
                                                skin = skin,
                                                learnerOverlay = LearnerOverlayConfig(),
                                                width = 50.dp,
                                                height = 70.dp
                                            )
                                        }
                                    }
                                }
                            }
                            if (totalSteps > 1) {
                                Slider(
                                    value = stepIndex.toFloat(),
                                    onValueChange = {
                                        isPlaying = false
                                        stepIndex = it.toInt().coerceIn(0, totalSteps - 1)
                                    },
                                    valueRange = 0f..(totalSteps - 1).toFloat(),
                                    steps = (totalSteps - 2).coerceAtLeast(0),
                                    modifier = Modifier.semantics {
                                        contentDescription = stepLabel
                                    }
                                )
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                OutlinedButton(
                                    onClick = { isPlaying = false; stepIndex = 0 },
                                    enabled = stepIndex > 0,
                                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                ) { Text(GameplayLocalization.tableUi("start", localeCode)) }
                                FilledTonalButton(
                                    onClick = { isPlaying = false; if (stepIndex > 0) stepIndex-- },
                                    enabled = stepIndex > 0,
                                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                ) { Text(GameplayLocalization.tableUi("prev", localeCode)) }
                                FilledTonalButton(
                                    onClick = { isPlaying = false; if (stepIndex < totalSteps - 1) stepIndex++ },
                                    enabled = stepIndex < totalSteps - 1,
                                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                ) { Text(GameplayLocalization.tableUi("next", localeCode)) }
                                OutlinedButton(
                                    onClick = { isPlaying = false; stepIndex = totalSteps - 1 },
                                    enabled = stepIndex < totalSteps - 1,
                                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                ) { Text(GameplayLocalization.tableUi("end", localeCode)) }
                            }
                        }
                    }

                    // Visible Timeline up to active step
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(GameplayLocalization.tableUi("timeline", localeCode), style = MaterialTheme.typography.labelLarge)
                        val start = (stepIndex - 4).coerceAtLeast(0)
                        for (idx in start..stepIndex) {
                            Text(
                                text = "${idx + 1}. ${record.events[idx]}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (idx == stepIndex) FontWeight.Bold else FontWeight.Normal,
                                color = if (idx == stepIndex) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Text(
                        text = GameplayLocalization.tableUi("noStepLogs", localeCode),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Score Deltas
                if (record.scoreDeltasByPeer.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(GameplayLocalization.tableUi("scoreOutcome", localeCode), style = MaterialTheme.typography.labelLarge)
                        for ((peer, delta) in record.scoreDeltasByPeer) {
                            val sign = if (delta >= 0) "+" else ""
                            Text(
                                text = "• ${recordedPlayerName(peer, record.namesByPeer, localeCode)}: ${GameplayLocalization.tableUi("ptsUnitFormat", localeCode, sign, delta)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                // Visual Rendered Showdown / Revealed Hands (Issue #51)
                if (record.shownHandsByPeer.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(GameplayLocalization.tableUi("revealedHands", localeCode), style = MaterialTheme.typography.labelLarge)
                        record.shownHandsByPeer.entries.forEachIndexed { peerIdx, (peer, codes) ->
                            val parsedCards = remember(peer, codes, record.deckSystemId) {
                                ReplayCardCodeParser.parseAll(codes, record.deckSystemId, peerIdx * 32).orEmpty()
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = recordedPlayerName(peer, record.namesByPeer, localeCode),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (parsedCards.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        items(parsedCards, key = { "shown-$peerIdx-${it.id}" }) { card ->
                                            ProceduralCardView(
                                                card = card,
                                                skin = skin,
                                                learnerOverlay = LearnerOverlayConfig(),
                                                width = 46.dp,
                                                height = 64.dp
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = codes.joinToString(" "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
