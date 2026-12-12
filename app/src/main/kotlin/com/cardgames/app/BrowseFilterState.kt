package com.cardgames.app

// Platform-free, shared with the web build (:web compiles this file).

enum class HomeTab {
    PLAY,
    BROWSE,
    LOBBIES,
    PROFILE
}

enum class CatalogSortOrder {
    POPULAR,
    A_TO_Z,
    SHORTEST,
    EASIEST
}

data class BrowseFilterState(
    val searchQuery: String = "",
    val selectedFamilyId: String? = null,
    val selectedPlayerCount: String? = null,
    val selectedDuration: String? = null,
    val selectedDifficulty: String? = null,
    val selectedRegion: String? = null,
    val selectedMinAge: String? = null,
    /**
     * Balance range filters by axis key (luck, strategy, speed, bluffing). An axis left at its full
     * 0..10 range is not stored, so only the axes the player narrowed count as filters.
     */
    val balanceRanges: Map<String, IntRange> = emptyMap(),
    val fitLobbyOnly: Boolean = false,
    val favoritesOnly: Boolean = false,
    val sortOrder: CatalogSortOrder = CatalogSortOrder.POPULAR
) {
    val facetFilterCount: Int
        get() = listOfNotNull(
            selectedFamilyId,
            selectedPlayerCount,
            selectedDuration,
            selectedDifficulty,
            selectedRegion,
            selectedMinAge
        ).size + balanceRanges.size + (if (favoritesOnly) 1 else 0) + (if (fitLobbyOnly) 1 else 0)

    /** Clears every filter and the search but keeps the chosen sort order (shared by Android and web). */
    fun cleared(): BrowseFilterState = BrowseFilterState(sortOrder = sortOrder)

    val hasActiveFilters: Boolean
        get() = facetFilterCount > 0 || searchQuery.isNotBlank()

    fun toRequiredFacets(): Map<String, Set<String>> = buildMap {
        selectedPlayerCount?.let { put(com.cardgames.core.catalog.CatalogFacets.PLAYER_COUNT, setOf(it)) }
        selectedDuration?.let { put(com.cardgames.core.catalog.CatalogFacets.SESSION_LENGTH, setOf(it)) }
        selectedDifficulty?.let { put(com.cardgames.core.catalog.CatalogFacets.DIFFICULTY, setOf(it)) }
        selectedRegion?.let { put(com.cardgames.core.catalog.CatalogFacets.REGION, setOf(it)) }
        selectedMinAge?.let { put(com.cardgames.core.catalog.CatalogFacets.MIN_AGE, setOf(it)) }
        for ((axisKey, range) in balanceRanges) {
            val axis = com.cardgames.core.catalog.BalanceAxis.fromKey(axisKey) ?: continue
            put(axis.facet, range.map { it.toString() }.toSet())
        }
    }
}

/** Sets [axisKey]'s Balance range, dropping it when it covers the whole scale (no filter). */
fun BrowseFilterState.withBalanceRange(axisKey: String, range: IntRange): BrowseFilterState {
    val full = range.first <= com.cardgames.core.catalog.BalanceProfile.MIN &&
        range.last >= com.cardgames.core.catalog.BalanceProfile.MAX
    return copy(balanceRanges = if (full) balanceRanges - axisKey else balanceRanges + (axisKey to range))
}
