package com.cardgames.core.catalog

import com.cardgames.core.platform.normalizeNfd
import kotlin.concurrent.Volatile
import com.cardgames.core.platform.Synchronized
import com.cardgames.core.model.*
import com.cardgames.core.tutorial.GameTutorialCatalog

/**
 * Extensible Catalog Tag facet keys (seeded with 14 core facets; custom facets/user tags are open-ended).
 */
object CatalogFacets {
    const val FAMILY = "family"
    const val PLAYER_COUNT = "playerCount"
    const val PARTNERSHIP = "partnership"
    const val DECK_SYSTEM = "deckSystem"
    const val REGION = "region"
    const val TEMPO = "tempo"
    const val MECHANICS = "mechanics"
    const val SESSION_LENGTH = "sessionLength"
    const val COMPLEXITY = "complexity"
    const val DIFFICULTY = "difficulty"
    const val MIN_AGE = "minAge"
    const val SKILL_LUCK = "skillLuck"
    const val LANGUAGE_INDEPENDENCE = "languageIndependence"
    const val ACCESSIBILITY = "accessibility"
    const val RELATED_GAMES = "relatedGames"
    const val USER_TAGS = "userTags"
}

/**
 * Standardized 4-tier difficulty scale surfaced as a searchable catalog tag and filter chip.
 */
enum class DifficultyLevel(val label: String) {
    EASY("Easy"),
    MEDIUM("Medium"),
    HARD("Hard"),
    EXPERT("Expert");

    companion object {
        val orderedLabels: List<String> = entries.map { it.label }
    }
}

/**
 * Standardized suggested minimum player age tiers (aligned with Bicycle Cards age ratings).
 */
enum class SuggestedMinAge(val label: String, val years: Int) {
    AGE_4("4+", 4),
    AGE_6("6+", 6),
    AGE_8("8+", 8),
    AGE_10("10+", 10),
    AGE_13("13+", 13),
    AGE_18("18+", 18);

    companion object {
        val orderedLabels: List<String> = entries.map { it.label }
        fun fromLabel(label: String): SuggestedMinAge? = entries.firstOrNull { it.label == label }
    }
}

/**
 * Standardized estimated game duration buckets surfaced as searchable tags and filter chips.
 */
enum class EstimatedDuration(
    val label: String,
    val shortLabel: String,
    val minMinutes: Int,
    val maxMinutes: Int
) {
    QUICK("Quick (<10 min)", "<10 min", 3, 10),
    SHORT("Short (10–20 min)", "10–20 min", 10, 20),
    MEDIUM("Medium (20–30 min)", "20–30 min", 20, 30),
    LONG("Long (30–60 min)", "30–60 min", 30, 60),
    EXTENDED("Extended (60+ min)", "60+ min", 60, 120);

    companion object {
        val orderedLabels: List<String> = entries.map { it.label }
        fun fromLabel(label: String): EstimatedDuration? = entries.firstOrNull { it.label == label }
    }
}

/**
 * Standardized player-count filter options surfaced as a primary catalog filter.
 * A preset matches every exact seat count within [PresetMetadata.minPlayers]..[PresetMetadata.maxPlayers]
 * and matches [SEVEN_PLUS] whenever [PresetMetadata.maxPlayers] >= 7.
 */
enum class PlayerCountOption(
    val label: String,
    val shortLabel: String,
    val exactSeats: Int?,
    val minMaxPlayers: Int
) {
    TWO("2 Players", "2", exactSeats = 2, minMaxPlayers = 2),
    THREE("3 Players", "3", exactSeats = 3, minMaxPlayers = 3),
    FOUR("4 Players", "4", exactSeats = 4, minMaxPlayers = 4),
    FIVE("5 Players", "5", exactSeats = 5, minMaxPlayers = 5),
    SIX("6 Players", "6", exactSeats = 6, minMaxPlayers = 6),
    SEVEN_PLUS("7+ Players", "7+", exactSeats = null, minMaxPlayers = 7);

    fun matches(preset: PresetMetadata): Boolean =
        if (exactSeats != null) preset.supportsSeatCount(exactSeats) else preset.maxPlayers >= minMaxPlayers

    companion object {
        val orderedLabels: List<String> = entries.map { it.label }
        fun fromLabel(label: String): PlayerCountOption? = entries.firstOrNull { it.label == label }
        fun labelsFor(preset: PresetMetadata): Set<String> =
            entries.filter { it.matches(preset) }.mapTo(linkedSetOf()) { it.label }
    }
}

data class PresetMetadata(
    val id: String,
    val familyId: String,
    val displayName: String,
    val summary: String,
    val minPlayers: Int,
    val maxPlayers: Int,
    val recommendedPlayers: Set<Int>,
    val playTempo: PlayTempo,
    val supportedPlayModes: Set<PlayMode>,
    val defaultRuleset: Ruleset,
    val tags: Map<String, Set<String>>,
    val quickRules: QuickRules,
    val houseRuleSpecs: List<HouseRuleSpec>
) {
    fun supportsSeatCount(seats: Int): Boolean = seats in minPlayers..maxPlayers

    fun fairPlayForSeatCount(seats: Int): FairPlayMode =
        FairPlayResolver.resolve(playTempo, seats)

    /**
     * Full ordered list of play modes available in the lobby for this preset, automatically
     * enabling Direct USB Cable, Local Wi-Fi Browser Host, and (for non-reflex games)
     * async SMS/MMS/RCS and Ultrasonic/Audio turn-by-turn sync alongside [supportedPlayModes].
     */
    fun allSupportedPlayModes(): List<PlayMode> {
        val result = linkedSetOf<PlayMode>()
        result += supportedPlayModes
        val hasNetworked = supportedPlayModes.any { it.isLiveNetworked }
        if (hasNetworked) {
            result += PlayMode.BLUETOOTH_P2P
            result += PlayMode.USB_DIRECT_P2P
            result += PlayMode.LOCAL_WEB_HOST
            if (playTempo != PlayTempo.REAL_TIME_REFLEX) {
                result += PlayMode.SMS_MMS_RCS
                result += PlayMode.ULTRASONIC_AUDIO
            }
        }
        return result.toList()
    }

    val classification: PresetClassification
        get() = PresetClassificationCatalog.forPreset(this)

    val difficultyLevel: DifficultyLevel
        get() = classification.difficulty

    val difficultyLabel: String
        get() = classification.difficulty.label

    val suggestedMinAge: SuggestedMinAge
        get() = classification.minAge

    val suggestedMinAgeLabel: String
        get() = classification.minAge.label

    val estimatedDuration: EstimatedDuration
        get() = classification.duration

    val estimatedDurationLabel: String
        get() = classification.duration.label

    val estimatedDurationShortLabel: String
        get() = classification.duration.shortLabel

    val playerCountLabels: Set<String>
        get() = PlayerCountOption.labelsFor(this)

    /**
     * Full searchable tag map combining declared preset tags with standardized
     * [CatalogFacets.PLAYER_COUNT], [CatalogFacets.DIFFICULTY], [CatalogFacets.MIN_AGE],
     * and [CatalogFacets.SESSION_LENGTH] facets.
     */
    val effectiveTags: Map<String, Set<String>>
        get() {
            val base = tags.toMutableMap()
            base[CatalogFacets.PLAYER_COUNT] = playerCountLabels
            if (base[CatalogFacets.DIFFICULTY].isNullOrEmpty()) {
                base[CatalogFacets.DIFFICULTY] = setOf(difficultyLabel)
            }
            if (base[CatalogFacets.MIN_AGE].isNullOrEmpty()) {
                base[CatalogFacets.MIN_AGE] = setOf(suggestedMinAgeLabel)
            }
            base[CatalogFacets.SESSION_LENGTH] = setOf(estimatedDurationLabel)
            return base
        }

    val historyAndLore: GameHistoryAndLore
        get() = GameHistoryCatalog.forPreset(id)

    val tutorialWalkthrough: GameTutorialWalkthrough
        get() = GameTutorialCatalog.forPreset(this)

    val aliases: List<String>
        get() = PresetAliasCatalog.aliasesFor(id)
}

/**
 * Extensible Game Family SPI.
 * New Game Families register into [FamilyRegistry] with zero changes to catalog or transport code.
 */
interface GameFamilyEngine {
    val familyId: String
    val displayName: String
    val description: String
    val presets: List<PresetMetadata>
    val familyHouseRuleSpecs: List<HouseRuleSpec>
}

class FamilyRegistry {
    private val families = linkedMapOf<String, GameFamilyEngine>()

    /** Bumped on every registration so cached search indexes know to rebuild. */
    @Volatile
    var revision: Long = 0L
        private set

    @Synchronized
    fun register(family: GameFamilyEngine) {
        families[family.familyId] = family
        revision++
    }

    fun getFamily(familyId: String): GameFamilyEngine? = families[familyId]

    fun allFamilies(): List<GameFamilyEngine> = families.values.toList()

    fun allPresets(): List<PresetMetadata> = families.values.flatMap { it.presets }

    /** The Preset with that id: one from the catalog, or a kind of game Players build themselves. */
    fun getPreset(presetId: String): PresetMetadata? = allPresets().firstOrNull { it.id == presetId } ?: GameBuilder.kind(presetId)
}

data class CatalogFilter(
    val familyId: String? = null,
    val lobbySeatCount: Int? = null,
    val maxSuggestedMinAge: Int? = null,
    val maxEstimatedMinutes: Int? = null,
    val requiredFacets: Map<String, Set<String>> = emptyMap(),
    val query: String = "",
    val favoritesOnly: Boolean = false,
    val localeTag: String = "en",
    val customNamesByPreset: Map<String, String> = emptyMap()
)

data class PresetDiscoveryCard(
    val preset: PresetMetadata,
    val fairPlayMode: FairPlayMode,
    val isFavorite: Boolean,
    val matchedAlias: String? = null,
    /** How well the name fits the search; lower is better, and 0 when nothing was searched for. */
    val nameRank: Int = 0
)

data class CatalogBrowseResult(
    val cards: List<PresetDiscoveryCard>,
    val totalMatchingWithoutFamilyFilter: Int,
    val countsByFamily: Map<String, Int>,
    val matchingFamilyCount: Int,
    val countsByFacetValue: Map<String, Map<String, Int>>
)

/**
 * Powers the Main Menu Family Hubs, Quick Launch, and multi-facet Catalog Tag browser.
 *
 * Uses a lazily-cached per-locale normalized search index and single-pass facet counting (Issue #33)
 * so typing in the search bar executes in sub-millisecond time without main-thread regex churn.
 */
class CatalogBrowser(private val registry: FamilyRegistry) {

    private data class IndexedAlias(
        val raw: String,
        val norm: String,
        val compact: String
    )

    private data class IndexedPreset(
        val preset: PresetMetadata,
        val effectiveTags: Map<String, Set<String>>,
        /** The game's name in English and in the index's language, each as [searchableName] splits it. */
        val names: List<List<String>>,
        val primaryTitleNorm: String,
        val primaryTitleCompact: String,
        val baseHaystackNorm: String,
        val baseHaystackCompact: String,
        val indexedAliases: List<IndexedAlias>
    )

    private val indexByLocale = HashMap<String, List<IndexedPreset>>()
    private var indexedRegistryRevision = -1L

    @Synchronized
    private fun getOrBuildIndex(effectiveLocale: String): List<IndexedPreset> {
        if (indexedRegistryRevision != registry.revision) {
            indexByLocale.clear()
            indexedRegistryRevision = registry.revision
        }
        indexByLocale[effectiveLocale]?.let { return it }
        val localizedBundle = if (effectiveLocale != "en") {
            CatalogLocalizationRegistry.loadBundle(effectiveLocale)
        } else {
            null
        }
        val built = registry.allPresets().map { preset ->
            val searchableTags = preset.effectiveTags
            val effectiveTags = searchableTags + BalanceAxis.facetsFor(preset)
            val localized = localizedBundle?.presets?.get(preset.id)
            val primaryTitleNorm = normalizeForSearch(
                buildString {
                    append(preset.displayName)
                    if (localized != null) {
                        append(' ').append(localized.displayName)
                    }
                }
            )
            val indexedAliases = preset.aliases.map { alias ->
                val n = normalizeForSearch(alias)
                IndexedAlias(raw = alias, norm = n, compact = n.replace(" ", ""))
            }
            val baseHaystackNorm = normalizeForSearch(buildString {
                append(preset.id).append(' ')
                append(preset.displayName).append(' ')
                append(preset.summary).append(' ')
                if (localized != null) {
                    append(localized.displayName).append(' ')
                    append(localized.summary).append(' ')
                }
                preset.aliases.forEach { append(it).append(' ') }
                append(preset.familyId).append(' ')
                append("age ").append(preset.suggestedMinAgeLabel).append(' ')
                append("ages ").append(preset.suggestedMinAgeLabel).append(' ')
                append(preset.difficultyLabel).append(' ')
                append(preset.estimatedDurationLabel).append(' ')
                append(preset.estimatedDurationShortLabel).append(' ')
                append(preset.estimatedDurationShortLabel.replace('–', '-')).append(' ')
                searchableTags.values.flatten().forEach { append(it).append(' ') }
            })
            IndexedPreset(
                names = listOfNotNull(preset.displayName, localized?.displayName).distinct().map(::searchableName),
                preset = preset,
                effectiveTags = effectiveTags,
                primaryTitleNorm = primaryTitleNorm,
                primaryTitleCompact = primaryTitleNorm.replace(" ", ""),
                baseHaystackNorm = baseHaystackNorm,
                baseHaystackCompact = baseHaystackNorm.replace(" ", ""),
                indexedAliases = indexedAliases
            )
        }
        // An English fallback (translation still loading) is not cached under the selected locale.
        if (localizedBundle == null || localizedBundle.locale == effectiveLocale) indexByLocale[effectiveLocale] = built
        return built
    }

    fun browse(
        filter: CatalogFilter = CatalogFilter(),
        favoritePresetIds: Set<String> = emptySet(),
        savedRulesets: List<Ruleset> = emptyList()
    ): List<PresetDiscoveryCard> = browseWithCounts(
        filter = filter,
        favoritePresetIds = favoritePresetIds,
        savedRulesets = savedRulesets,
        countedFacets = emptySet()
    ).cards

    private fun evaluateQueryMatch(
        item: IndexedPreset,
        normalizedQuery: String,
        compactQuery: String,
        extraUserTags: Set<String>,
        customName: String?
    ): Pair<Boolean, String?> {
        if (normalizedQuery.isEmpty()) return true to null

        var titleMatched = matchesPreNormalized(item.primaryTitleNorm, item.primaryTitleCompact, normalizedQuery, compactQuery)
        var haystackMatched = matchesPreNormalized(item.baseHaystackNorm, item.baseHaystackCompact, normalizedQuery, compactQuery)

        if (!customName.isNullOrBlank()) {
            val customNorm = normalizeForSearch(customName)
            val customCompact = customNorm.replace(" ", "")
            if (matchesPreNormalized(customNorm, customCompact, normalizedQuery, compactQuery)) {
                titleMatched = true
                haystackMatched = true
            }
        }

        if (!haystackMatched && extraUserTags.isNotEmpty()) {
            val userTagNorm = normalizeForSearch(extraUserTags.joinToString(" "))
            val userTagCompact = userTagNorm.replace(" ", "")
            if (matchesPreNormalized(userTagNorm, userTagCompact, normalizedQuery, compactQuery)) {
                haystackMatched = true
            }
        }

        if (!haystackMatched) return false to null

        val matchedAlias = if (!titleMatched) {
            item.indexedAliases.firstOrNull { alias ->
                matchesPreNormalized(alias.norm, alias.compact, normalizedQuery, compactQuery)
            }?.raw
        } else {
            null
        }
        return true to matchedAlias
    }

    private fun matchesPreNormalized(
        normText: String,
        compactText: String,
        normalizedQuery: String,
        compactQuery: String
    ): Boolean {
        if (normalizedQuery in normText) return true
        if (compactQuery.length >= 3 && compactQuery in compactText) return true
        return false
    }

    companion object {
        private val NAME_PARTS = Regex("[/()]")

        /** [name] normalized, followed by the separate names in one like "Speed / Spit". */
        private fun searchableName(name: String): List<String> = (listOf(name) + name.split(NAME_PARTS)).map(::normalizeForSearch)

        /**
         * How well a game's [names] ([searchableName]) fit a normalized [query]: 0 for the full name; 1 for one of
         * the names in it, like "Spit" in "Speed / Spit"; 2 when a name starts with it; 3 when a word does; 4 inside a word; 5 not at all.
         */
        private fun nameRank(names: List<List<String>>, query: String): Int {
            if (query.isEmpty()) return 0
            return names.minOf { parts ->
                val whole = parts.first()
                when {
                    query == whole -> 0
                    query in parts -> 1
                    parts.any { it.startsWith(query) } -> 2
                    " $query" in whole -> 3
                    query in whole -> 4
                    else -> 5
                }
            }
        }

        private val COMBINING_MARKS = Regex("\\p{Mn}+")
        private val APOSTROPHES = Regex("['’`\"]")
        private val SEPARATOR_PUNCT = Regex("[-–—/_.,:&()!?]+")
        private val MULTI_SPACE = Regex("\\s+")

        private val NUMBER_WORD_REPLACEMENTS: List<Pair<Regex, String>> = listOf(
            Regex("\\bone thousand\\b") to "1000",
            Regex("\\bfive hundred\\b") to "500",
            Regex("\\bninety nine\\b") to "99",
            Regex("\\bthirty one\\b") to "31",
            Regex("\\btwenty nine\\b") to "29",
            Regex("\\btwenty eight\\b") to "28",
            Regex("\\btwenty one\\b") to "21",
            Regex("\\bfifty two\\b") to "52",
            Regex("\\bthirteen\\b") to "13",
            Regex("\\bten\\b") to "10",
            Regex("\\bnine\\b") to "9",
            Regex("\\beight\\b") to "8",
            Regex("\\bseven\\b") to "7",
            Regex("\\bsix\\b") to "6",
            Regex("\\bfive\\b") to "5",
            Regex("\\bfour\\b") to "4",
            Regex("\\bthree\\b") to "3",
            Regex("\\btwo\\b") to "2",
            Regex("\\bone\\b") to "1",
            Regex("\\bzero\\b") to "0"
        )

        /**
         * Normalizes game names and search queries so punctuation, hyphens, apostrophes, accents,
         * and spelled-out numbers match identically (e.g., "5-card", "5 card", and "five card").
         */
        fun normalizeForSearch(input: String): String {
            val decomposed = normalizeNfd(input.lowercase().replace('ı', 'i'))
            var cleaned = COMBINING_MARKS.replace(decomposed, "")
            cleaned = APOSTROPHES.replace(cleaned, "")
            cleaned = SEPARATOR_PUNCT.replace(cleaned, " ")
            cleaned = MULTI_SPACE.replace(cleaned, " ").trim()
            for ((pattern, digit) in NUMBER_WORD_REPLACEMENTS) {
                cleaned = pattern.replace(cleaned, digit)
            }
            return MULTI_SPACE.replace(cleaned, " ").trim()
        }
    }

    /**
     * Evaluates the catalog filter and computes dynamic faceted counts in a SINGLE pass over the
     * cached per-locale search index (Issue #33):
     * - [countsByFamily] & [totalMatchingWithoutFamilyFilter] reflect all active filters except `familyId`.
     * - [countsByFacetValue] reflects all active filters except each counted facet itself.
     */
    fun browseWithCounts(
        filter: CatalogFilter = CatalogFilter(),
        favoritePresetIds: Set<String> = emptySet(),
        savedRulesets: List<Ruleset> = emptyList(),
        countedFacets: Set<String> = setOf(
            CatalogFacets.PLAYER_COUNT,
            CatalogFacets.SESSION_LENGTH,
            CatalogFacets.DIFFICULTY,
            CatalogFacets.REGION,
            CatalogFacets.MIN_AGE
        )
    ): CatalogBrowseResult {
        val normalizedQuery = normalizeForSearch(filter.query.trim())
        val compactQuery = normalizedQuery.replace(" ", "")
        val effectiveLocale = CatalogLocalizationRegistry.resolveEffectiveLocale(filter.localeTag).code
        val indexed = getOrBuildIndex(effectiveLocale)

        val userTagsByPreset = if (savedRulesets.isEmpty()) {
            emptyMap()
        } else {
            savedRulesets.groupBy { it.presetId }
                .mapValues { (_, list) -> list.flatMap { it.customTags }.toSet() }
        }

        val activeRequiredFacets = filter.requiredFacets.filterValues { it.isNotEmpty() }
        val cards = ArrayList<PresetDiscoveryCard>(indexed.size)
        val countsByFamily = HashMap<String, Int>(16)
        var totalMatchingWithoutFamily = 0
        val countsByFacetMutable: Map<String, MutableMap<String, Int>> =
            countedFacets.associateWith { HashMap<String, Int>() }

        for (item in indexed) {
            val preset = item.preset

            // Fast scalar filters first (must pass for BOTH cards and all facet counts)
            if (filter.lobbySeatCount != null && !preset.supportsSeatCount(filter.lobbySeatCount)) continue
            if (filter.maxSuggestedMinAge != null && preset.suggestedMinAge.years > filter.maxSuggestedMinAge) continue
            if (filter.maxEstimatedMinutes != null && preset.estimatedDuration.maxMinutes > filter.maxEstimatedMinutes) continue
            if (filter.favoritesOnly && preset.id !in favoritePresetIds) continue

            val extraUserTags = userTagsByPreset[preset.id].orEmpty()
            val (queryOk, matchedAlias) = evaluateQueryMatch(
                item = item,
                normalizedQuery = normalizedQuery,
                compactQuery = compactQuery,
                extraUserTags = extraUserTags,
                customName = filter.customNamesByPreset[preset.id]
            )
            if (!queryOk) continue

            // Evaluate required facets once; track how many failed and which single facet failed (if any)
            var failedFacetCount = 0
            var singleFailedFacet: String? = null
            for ((facet, requiredValues) in activeRequiredFacets) {
                val present = if (facet == CatalogFacets.USER_TAGS && extraUserTags.isNotEmpty()) {
                    item.effectiveTags[facet].orEmpty() + extraUserTags
                } else {
                    item.effectiveTags[facet].orEmpty()
                }
                if (present.none { it in requiredValues }) {
                    failedFacetCount++
                    singleFailedFacet = facet
                    if (failedFacetCount > 1) break
                }
            }
            if (failedFacetCount > 1) continue

            val familyMatches = filter.familyId == null || preset.familyId == filter.familyId

            // Matches everything except possibly familyId
            if (failedFacetCount == 0) {
                totalMatchingWithoutFamily++
                countsByFamily[preset.familyId] = (countsByFamily[preset.familyId] ?: 0) + 1
                if (familyMatches) {
                    val seatEstimate = filter.lobbySeatCount ?: preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
                    cards += PresetDiscoveryCard(
                        preset = preset,
                        fairPlayMode = preset.fairPlayForSeatCount(seatEstimate),
                        isFavorite = preset.id in favoritePresetIds,
                        matchedAlias = matchedAlias,
                        nameRank = nameRank(item.names + listOfNotNull(filter.customNamesByPreset[preset.id]?.let(::searchableName)), normalizedQuery)
                    )
                }
            }

            // Facet counts: include this preset in `facet` count if familyMatches AND every OTHER required facet passed
            if (familyMatches && countedFacets.isNotEmpty()) {
                for ((facet, map) in countsByFacetMutable) {
                    val eligibleForThisFacet = failedFacetCount == 0 || (failedFacetCount == 1 && singleFailedFacet == facet)
                    if (!eligibleForThisFacet) continue
                    val values = if (facet == CatalogFacets.USER_TAGS && extraUserTags.isNotEmpty()) {
                        item.effectiveTags[facet].orEmpty() + extraUserTags
                    } else {
                        item.effectiveTags[facet].orEmpty()
                    }
                    for (v in values) {
                        map[v] = (map[v] ?: 0) + 1
                    }
                }
            }
        }

        return CatalogBrowseResult(
            cards = cards,
            totalMatchingWithoutFamilyFilter = totalMatchingWithoutFamily,
            countsByFamily = countsByFamily,
            matchingFamilyCount = countsByFamily.count { it.value > 0 },
            countsByFacetValue = countsByFacetMutable
        )
    }
}
