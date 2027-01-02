package com.cardgames.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.app.ui.theme.keyboardFocusRing
import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.takeWhole
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.WorldExplorerCalculator
import com.cardgames.core.storage.recordedPlayerName

/**
 * The Player's wins, streaks, games explored and recorded Deals, on both apps' Settings (:web compiles
 * this file). [onClear] offers to erase just these; the Android app erases them with everything else.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayRecordCard(
    stats: LocalStatsSnapshot,
    dealHistory: List<DealReplayRecord>,
    skin: RegionalSuitSkin,
    registry: FamilyRegistry,
    notice: String? = null,
    onClear: (() -> Unit)? = null
) {
    val loc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    var selectedReplay by remember { mutableStateOf<DealReplayRecord?>(null) }
    var replaySearchQuery by remember { mutableStateOf("") }
    var confirmingClear by remember { mutableStateOf(false) }
    val explorerReport = remember(stats, registry) { WorldExplorerCalculator.compute(stats, registry) }
    val filteredReplays = remember(dealHistory, replaySearchQuery, loc) {
        WorldExplorerCalculator.filterReplays(dealHistory, replaySearchQuery) { pid ->
            CatalogLocalizationRegistry.resolvePreset(pid, loc)?.displayName ?: pid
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
                            text = GameplayLocalization.settings("winRateLabel", loc),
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
                            text = GameplayLocalization.settings("dealsPlayedLabel", loc),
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
                            text = GameplayLocalization.settings("bestStreakLabel", loc),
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
                text = GameplayLocalization.settings("worldExplorerTitle", loc),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = GameplayLocalization.settings(
                    "worldExplorerSummaryFormat",
                    loc,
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
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (reg in explorerReport.playedRegions) {
                    val label = CatalogLocalizationRegistry.resolveFacetValue(
                        CatalogFacets.REGION,
                        reg.id,
                        loc
                    )
                    MetadataPill(text = "$label ${reg.playedCount}/${reg.totalCount}")
                }
            }

            // Family breakdown
            if (stats.byFamily.isEmpty()) {
                Text(
                    text = GameplayLocalization.settings("playDealToRecordStats", loc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = GameplayLocalization.settings(
                        "familiesExploredFormat",
                        loc,
                        familiesExplored,
                        explorerReport.playedFamilies.size
                    ),
                    style = MaterialTheme.typography.labelLarge
                )
                for ((family, bucket) in stats.byFamily) {
                    val famLabel = GameplayLocalization.familyName(family, loc, family)
                    Text(
                        text = GameplayLocalization.settings(
                            "statsBucketFormat",
                            loc,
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
                    text = GameplayLocalization.settings("headToHeadTitle", loc),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                for ((peerKey, rec) in explorerReport.headToHeadRecords.take(5)) {
                    Text(
                        text = GameplayLocalization.app("wLDealsFormat", loc, recordedPlayerName(peerKey, stats.namesByPeerKey, loc).takeWhole(20), rec.matchesWon, rec.matchesLost, rec.dealsPlayed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider()
            Text(
                text = GameplayLocalization.settings("recordedReplaysFormat", loc, dealHistory.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            if (dealHistory.isNotEmpty()) {
                OutlinedTextField(
                    value = replaySearchQuery,
                    onValueChange = { replaySearchQuery = it },
                    singleLine = true,
                    label = { Text(GameplayLocalization.settings("filterReplaysHint", loc)) },
                    modifier = Modifier.fillMaxWidth()
                )
                for (record in filteredReplays.take(8)) {
                    val recTitle = CatalogLocalizationRegistry.resolvePreset(record.presetId, loc)?.displayName
                        ?: record.presetId
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = GameplayLocalization.settings("replayRowStepsFormat", loc, recTitle, record.events.size),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = if (!record.auditDeckCommitmentHash.isNullOrBlank()) {
                                    GameplayLocalization.settings(
                                        "auditShaShortFormat",
                                        loc,
                                        record.auditDeckCommitmentHash!!.take(12)
                                    )
                                } else {
                                    GameplayLocalization.settings("matchIdFormat", loc, record.matchId)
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

            notice?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (onClear != null && (dealHistory.isNotEmpty() || stats != LocalStatsSnapshot())) {
                OutlinedButton(
                    onClick = { confirmingClear = true },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text(GameplayLocalization.settings("clearRecords", loc), color = MaterialTheme.colorScheme.error) }
            }
        }
    }

    selectedReplay?.let { record ->
        DealReplayViewerDialog(record = record, skin = skin, onDismiss = { selectedReplay = null })
    }

    if (confirmingClear) {
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { confirmingClear = false },
            title = { Text(GameplayLocalization.settings("clearRecordsQuestion", loc), fontWeight = FontWeight.Bold) },
            text = { Text(GameplayLocalization.settings("clearRecordsExplained", loc)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmingClear = false
                        replaySearchQuery = ""
                        onClear?.invoke()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(GameplayLocalization.settings("clearRecordsConfirm", loc)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingClear = false }) { Text(GameplayLocalization.ui("cancel", loc)) }
            }
        )
    }
}
