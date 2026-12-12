package com.cardgames.core.catalog

import com.cardgames.core.model.PlayTempo
import kotlin.random.Random

/**
 * Player mood / vibe options for the 3-tap Game Night Picker (Issue #18).
 */
enum class GameNightVibe(val label: String, val subtitle: String) {
    FAMILY("Family & Kids", "Welcoming rules for mixed ages (4+ to 10+)"),
    PARTY("Party & Social", "Fast laughs, bluffing, and big-group energy"),
    STRATEGIC("Deep Strategy", "Skill-heavy classics with rich decision trees"),
    QUICK_DUEL("Quick Duel", "Brisk head-to-head or rapid-fire rounds")
}

data class GameNightQuery(
    val playerCount: Int,
    val maxMinutes: Int,
    val vibe: GameNightVibe
)

data class RecommendedGame(
    val preset: PresetMetadata,
    val score: Int,
    val reason: String
)

/**
 * Pure-Kotlin 3-tap Game Night Recommender, Surprise Me picker, and Similar Games resolver (Issue #18).
 */
class GameNightRecommender(private val registry: FamilyRegistry) {

    fun recommend(query: GameNightQuery, limit: Int = 6): List<RecommendedGame> {
        val candidates = registry.allPresets()
            .filter { it.supportsSeatCount(query.playerCount) }
            .filter { it.estimatedDuration.maxMinutes <= query.maxMinutes }

        return candidates.map { preset ->
            var score = 0
            val reasons = mutableListOf<String>()
            if (query.playerCount in preset.recommendedPlayers) {
                score += 25
                reasons += "Sweet spot for ${query.playerCount} players"
            } else {
                score += 10
                reasons += "Supports ${query.playerCount} players"
            }

            when (query.vibe) {
                GameNightVibe.FAMILY -> {
                    if (preset.suggestedMinAge.years <= 8) {
                        score += 35
                        reasons += "Ages ${preset.suggestedMinAgeLabel}"
                    }
                    if (preset.difficultyLevel == DifficultyLevel.EASY) score += 20
                    if (preset.familyId in setOf("shedding-climbing", "fishing-capturing", "memory-grid", "layout-adding")) score += 10
                }
                GameNightVibe.PARTY -> {
                    if (preset.playTempo == PlayTempo.REAL_TIME_REFLEX || preset.familyId in setOf("bluffing-social", "real-time-reflex", "shedding-climbing")) {
                        score += 35
                        reasons += "Lively social energy"
                    }
                    if (preset.maxPlayers >= 6) score += 15
                    if (preset.difficultyLevel == DifficultyLevel.EASY) score += 10
                }
                GameNightVibe.STRATEGIC -> {
                    if (preset.difficultyLevel == DifficultyLevel.HARD || preset.difficultyLevel == DifficultyLevel.EXPERT) {
                        score += 40
                        reasons += "${preset.difficultyLabel} strategy"
                    }
                    if (preset.familyId in setOf("trick-taking", "rummy-melding", "compendium", "poker-vying")) score += 15
                }
                GameNightVibe.QUICK_DUEL -> {
                    if (preset.estimatedDuration == EstimatedDuration.QUICK || preset.estimatedDuration == EstimatedDuration.SHORT) {
                        score += 30
                        reasons += preset.estimatedDurationShortLabel
                    }
                    if (preset.minPlayers == 2 && 2 in preset.recommendedPlayers) {
                        score += 25
                        reasons += "Crisp head-to-head play"
                    }
                }
            }
            if (reasons.size < 2) {
                reasons += "${preset.difficultyLabel} • ${preset.estimatedDurationShortLabel}"
            }
            RecommendedGame(preset = preset, score = score, reason = reasons.take(2).joinToString(" • "))
        }
            .sortedWith(compareByDescending<RecommendedGame> { it.score }.thenBy { it.preset.displayName })
            .take(limit)
    }

    /**
     * Picks a random preset matching the user's currently active [CatalogFilter],
     * favoring presets with fewer recent plays if [excludeRecentIds] is supplied.
     */
    fun surpriseMe(
        filter: CatalogFilter = CatalogFilter(),
        excludeRecentIds: Set<String> = emptySet(),
        rng: Random = Random.Default,
        favoritePresetIds: Set<String> = emptySet()
    ): PresetMetadata? {
        val matches = CatalogBrowser(registry).browse(filter, favoritePresetIds = favoritePresetIds).map { it.preset }
        if (matches.isEmpty()) return null
        val fresh = matches.filterNot { it.id in excludeRecentIds }
        val pool = fresh.ifEmpty { matches }
        return pool[rng.nextInt(pool.size)]
    }

    /**
     * Resolves clickable Similar Games using [CatalogFacets.RELATED_GAMES] plus same-family fallback.
     */
    fun similarGames(presetId: String, limit: Int = 4): List<PresetMetadata> {
        val base = registry.getPreset(presetId) ?: return emptyList()
        val relatedIds = base.tags[CatalogFacets.RELATED_GAMES].orEmpty()
        val direct = relatedIds.mapNotNull { registry.getPreset(it) }.filter { it.id != presetId }
        if (direct.size >= limit) return direct.take(limit)
        val sameFamily = registry.allPresets()
            .filter { it.familyId == base.familyId && it.id != presetId && it.id !in relatedIds }
            .sortedBy { kotlin.math.abs(it.difficultyLevel.ordinal - base.difficultyLevel.ordinal) }
        return (direct + sameFamily).distinctBy { it.id }.take(limit)
    }
}
