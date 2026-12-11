package com.cardgames.core.storage

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.FamilyRegistry

/**
 * Aggregated competitive stats and "World Explorer" catalog progression computed from
 * [LocalStatsSnapshot] + [FamilyRegistry] (Issue #63).
 */
data class ExplorerCategoryProgress(
    val id: String,
    val playedCount: Int,
    val totalCount: Int
)

data class PresetPlaySummary(
    val presetId: String,
    val dealsPlayed: Int,
    val matchesWon: Int,
    val matchesLost: Int,
    val bestWinStreak: Int
)

data class WorldExplorerReport(
    val totalDealsPlayed: Int,
    val totalMatchesWon: Int,
    val totalMatchesLost: Int,
    val winRatePercent: Int,
    val bestWinStreak: Int,
    val playedPresetCount: Int,
    val totalPresetCount: Int,
    val playedRegions: List<ExplorerCategoryProgress>,
    val playedFamilies: List<ExplorerCategoryProgress>,
    val playedDeckSystems: List<ExplorerCategoryProgress>,
    val topPlayedPresets: List<PresetPlaySummary>,
    val headToHeadRecords: List<Pair<String, StatBucket>>
)

object WorldExplorerCalculator {

    private val preferredRegionOrder = listOf(
        "Global", "North America", "Western Europe", "Central/Eastern Europe",
        "Mediterranean", "East Asia", "South Asia", "Middle East", "Latin America", "Africa"
    )

    fun compute(stats: LocalStatsSnapshot, registry: FamilyRegistry): WorldExplorerReport {
        val allPresets = registry.allPresets()
        val playedIds = stats.byPreset.filterValues { it.dealsPlayed > 0 }.keys

        val totalDeals = stats.byPreset.values.sumOf { it.dealsPlayed }
            .takeIf { it > 0 } ?: stats.byFamily.values.sumOf { it.dealsPlayed }
        val totalWon = stats.byPreset.values.sumOf { it.matchesWon }
            .takeIf { it > 0 } ?: stats.byFamily.values.sumOf { it.matchesWon }
        val totalLost = stats.byPreset.values.sumOf { it.matchesLost }
            .takeIf { it > 0 } ?: stats.byFamily.values.sumOf { it.matchesLost }
        val totalMatches = totalWon + totalLost
        val winRate = if (totalMatches > 0) ((totalWon * 100.0) / totalMatches).toInt().coerceIn(0, 100) else 0
        val bestStreak = maxOf(
            stats.byPreset.values.maxOfOrNull { it.bestWinStreak } ?: 0,
            stats.byFamily.values.maxOfOrNull { it.bestWinStreak } ?: 0
        )

        // Region mastery
        val presetsByRegion = linkedMapOf<String, MutableSet<String>>()
        for (region in preferredRegionOrder) presetsByRegion[region] = linkedSetOf()
        for (preset in allPresets) {
            val regions = preset.effectiveTags[CatalogFacets.REGION].orEmpty().ifEmpty { setOf("Global") }
            for (r in regions) {
                presetsByRegion.getOrPut(r) { linkedSetOf() } += preset.id
            }
        }
        val regionProgress = presetsByRegion
            .filterValues { it.isNotEmpty() }
            .map { (region, ids) ->
                ExplorerCategoryProgress(
                    id = region,
                    playedCount = ids.count { it in playedIds },
                    totalCount = ids.size
                )
            }

        // Family mastery
        val familyProgress = registry.allFamilies().map { fam ->
            ExplorerCategoryProgress(
                id = fam.familyId,
                playedCount = fam.presets.count { it.id in playedIds },
                totalCount = fam.presets.size
            )
        }

        // Deck system mastery (all 22 deck systems)
        val presetsByDeck = linkedMapOf<String, MutableSet<String>>()
        for (preset in allPresets) {
            presetsByDeck.getOrPut(preset.defaultRuleset.deckSystemId) { linkedSetOf() } += preset.id
        }
        val deckProgress = presetsByDeck.map { (deckId, ids) ->
            ExplorerCategoryProgress(
                id = deckId,
                playedCount = ids.count { it in playedIds },
                totalCount = ids.size
            )
        }

        val topPresets = stats.byPreset.entries
            .filter { it.value.dealsPlayed > 0 }
            .sortedWith(
                compareByDescending<Map.Entry<String, StatBucket>> { it.value.dealsPlayed }
                    .thenByDescending { it.value.matchesWon }
            )
            .take(6)
            .map { (id, b) ->
                PresetPlaySummary(
                    presetId = id,
                    dealsPlayed = b.dealsPlayed,
                    matchesWon = b.matchesWon,
                    matchesLost = b.matchesLost,
                    bestWinStreak = b.bestWinStreak
                )
            }

        val h2h = stats.headToHeadByPeerKey.entries
            .filter { it.value.dealsPlayed > 0 }
            .sortedByDescending { it.value.dealsPlayed }
            .take(8)
            .map { it.key to it.value }

        return WorldExplorerReport(
            totalDealsPlayed = totalDeals,
            totalMatchesWon = totalWon,
            totalMatchesLost = totalLost,
            winRatePercent = winRate,
            bestWinStreak = bestStreak,
            playedPresetCount = playedIds.size,
            totalPresetCount = allPresets.size,
            playedRegions = regionProgress,
            playedFamilies = familyProgress,
            playedDeckSystems = deckProgress,
            topPlayedPresets = topPresets,
            headToHeadRecords = h2h
        )
    }

    /** Filters deal replays by search query (matching preset ID, localized title, or match ID). */
    fun filterReplays(
        replays: List<DealReplayRecord>,
        query: String,
        titleResolver: (String) -> String = { it }
    ): List<DealReplayRecord> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return replays
        return replays.filter { r ->
            r.presetId.contains(trimmed, ignoreCase = true) ||
                r.matchId.contains(trimmed, ignoreCase = true) ||
                titleResolver(r.presetId).contains(trimmed, ignoreCase = true)
        }
    }
}
