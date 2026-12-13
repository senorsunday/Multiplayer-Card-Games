package com.cardgames.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.BrowseFilterState
import com.cardgames.app.CatalogSortOrder
import com.cardgames.app.withBalanceRange
import com.cardgames.app.ui.theme.DisplayFontFamily
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.*
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset

/**
 * Dedicated Browse screen holding the 300+ game catalog, search, active-filter chip row,
 * sort dropdown, Filter bottom sheet (or permanent side pane on tablets), and Game Card v2 items.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseCatalogScreen(
    registry: FamilyRegistry,
    filterState: BrowseFilterState,
    favoritePresetIds: Set<String>,
    savedRulesets: List<Ruleset>,
    recentPresetIds: List<String>,
    customGameNames: Map<String, String>,
    currentLobbySeatCount: Int?,
    preferredSkin: RegionalSuitSkin,
    showPermanentFilterPane: Boolean,
    onUpdateFilter: ((BrowseFilterState) -> BrowseFilterState) -> Unit,
    onClearFilters: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectPreset: (PresetMetadata, Ruleset) -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val browser = remember(registry) { CatalogBrowser(registry) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var debouncedQuery by remember { mutableStateOf(filterState.searchQuery) }

    LaunchedEffect(filterState.searchQuery) {
        if (filterState.searchQuery.isEmpty()) {
            debouncedQuery = ""
        } else {
            kotlinx.coroutines.delay(90L)
            debouncedQuery = filterState.searchQuery
        }
    }

    val requiredFacets = remember(
        filterState.selectedPlayerCount,
        filterState.selectedDuration,
        filterState.selectedDifficulty,
        filterState.selectedRegion,
        filterState.selectedMinAge,
        filterState.balanceRanges
    ) {
        filterState.toRequiredFacets()
    }

    val browseResult = remember(
        filterState.selectedFamilyId,
        debouncedQuery,
        filterState.fitLobbyOnly,
        filterState.favoritesOnly,
        currentLobbySeatCount,
        requiredFacets,
        favoritePresetIds,
        savedRulesets,
        activeLocale.code,
        customGameNames
    ) {
        browser.browseWithCounts(
            filter = CatalogFilter(
                familyId = filterState.selectedFamilyId,
                lobbySeatCount = if (filterState.fitLobbyOnly) currentLobbySeatCount else null,
                requiredFacets = requiredFacets,
                query = debouncedQuery,
                favoritesOnly = filterState.favoritesOnly,
                localeTag = activeLocale.code,
                customNamesByPreset = customGameNames
            ),
            favoritePresetIds = favoritePresetIds,
            savedRulesets = savedRulesets,
            countedFacets = setOf(
                CatalogFacets.PLAYER_COUNT,
                CatalogFacets.SESSION_LENGTH,
                CatalogFacets.DIFFICULTY,
                CatalogFacets.REGION,
                CatalogFacets.MIN_AGE
            )
        )
    }

    val sortedCards = remember(
        browseResult.cards,
        filterState.sortOrder,
        recentPresetIds,
        customGameNames,
        activeLocale.code
    ) {
        CatalogSorting.sort(
            cards = browseResult.cards,
            sortOrder = filterState.sortOrder,
            recentPresetIds = recentPresetIds,
            customGameNames = customGameNames,
            localeCode = activeLocale.code
        )
    }

    val totalCatalogCount = remember(registry) { registry.allPresets().size }
    val familyDisplayNames = remember(registry, activeLocale.code) {
        registry.allFamilies().associate {
            it.familyId to GameplayLocalization.familyName(it.familyId, activeLocale.code, it.displayName)
        }
    }
    val allRegions = remember(registry) {
        val preferredOrder = listOf(
            "Global", "North America", "Western Europe", "Central/Eastern Europe",
            "Mediterranean", "East Asia", "South Asia", "Middle East", "Latin America", "Africa"
        )
        val present = registry.allPresets()
            .flatMap { it.effectiveTags[CatalogFacets.REGION].orEmpty() }
            .toSet()
        preferredOrder.filter { it in present } + (present - preferredOrder.toSet()).sorted()
    }

    val sortLabel = when (filterState.sortOrder) {
        CatalogSortOrder.POPULAR -> strings.sortPopular
        CatalogSortOrder.A_TO_Z -> strings.sortAZ
        CatalogSortOrder.SHORTEST -> strings.sortShortest
        CatalogSortOrder.EASIEST -> strings.sortEasiest
    }

    val activeFacetCount = filterState.facetFilterCount

    Row(modifier = Modifier.fillMaxSize()) {
        if (showPermanentFilterPane) {
            Surface(
                modifier = Modifier
                    .width(widthForTextScale(300.dp, maxGrowth = 1.4f))
                    .fillMaxHeight(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = cardBorderStroke()
            ) {
                CatalogFilterPanelContent(
                    registry = registry,
                    browseResult = browseResult,
                    filterState = filterState,
                    allRegions = allRegions,
                    favoriteCount = favoritePresetIds.size,
                    currentLobbySeatCount = currentLobbySeatCount,
                    onUpdateFilter = onUpdateFilter,
                    onClearFilters = onClearFilters,
                    onDone = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .statusBarsPadding()
        ) {
            // Browse Title
            Text(
                text = strings.navBrowse,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = DisplayFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
                    .semantics { heading() }
            )

            // Search bar + Filters button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = filterState.searchQuery,
                    onValueChange = { q -> onUpdateFilter { it.copy(searchQuery = q) } },
                    placeholder = {
                        Text(
                            text = GameplayLocalization.formatPattern(strings.searchPlaceholder, activeLocale.code, totalCatalogCount),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    leadingIcon = {
                        Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = if (filterState.searchQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { onUpdateFilter { it.copy(searchQuery = "") } },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = strings.clearFilters
                                )
                            }
                        }
                    } else null,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                )

                if (!showPermanentFilterPane) {
                    FilledTonalButton(
                        onClick = { showFilterSheet = true },
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 52.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (activeFacetCount > 0) "${strings.filtersLabel} ($activeFacetCount)" else strings.filtersLabel,
                            maxLines = 1
                        )
                    }
                }
            }

            // Single active-filter chip row (plus Fits Lobby toggle when lobby active)
            val showActiveRow = activeFacetCount > 0 || currentLobbySeatCount != null
            if (showActiveRow) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (filterState.selectedFamilyId != null) {
                        val famName = familyDisplayNames[filterState.selectedFamilyId] ?: filterState.selectedFamilyId
                        item(key = "active-family") {
                            ActiveRemovableFilterChip(
                                label = famName,
                                onRemove = { onUpdateFilter { it.copy(selectedFamilyId = null) } }
                            )
                        }
                    }
                    if (filterState.selectedPlayerCount != null) {
                        val localizedPlayers = CatalogLocalizationRegistry.resolveFacetValue(
                            CatalogFacets.PLAYER_COUNT, filterState.selectedPlayerCount, activeLocale.code
                        )
                        item(key = "active-players") {
                            ActiveRemovableFilterChip(
                                label = localizedPlayers,
                                onRemove = { onUpdateFilter { it.copy(selectedPlayerCount = null) } }
                            )
                        }
                    }
                    if (filterState.selectedDuration != null) {
                        val shortDur = EstimatedDuration.fromLabel(filterState.selectedDuration)
                            ?.let { GameplayLocalization.shortDuration(it, activeLocale.code) }
                            ?: CatalogLocalizationRegistry.resolveFacetValue(
                                CatalogFacets.SESSION_LENGTH, filterState.selectedDuration, activeLocale.code
                            )
                        item(key = "active-dur") {
                            ActiveRemovableFilterChip(
                                label = shortDur,
                                onRemove = { onUpdateFilter { it.copy(selectedDuration = null) } }
                            )
                        }
                    }
                    if (filterState.selectedDifficulty != null) {
                        val localizedDiff = CatalogLocalizationRegistry.resolveFacetValue(
                            CatalogFacets.DIFFICULTY, filterState.selectedDifficulty, activeLocale.code
                        )
                        item(key = "active-diff") {
                            ActiveRemovableFilterChip(
                                label = localizedDiff,
                                onRemove = { onUpdateFilter { it.copy(selectedDifficulty = null) } }
                            )
                        }
                    }
                    if (filterState.selectedRegion != null) {
                        val localizedRegion = CatalogLocalizationRegistry.resolveFacetValue(
                            CatalogFacets.REGION, filterState.selectedRegion, activeLocale.code
                        )
                        item(key = "active-region") {
                            ActiveRemovableFilterChip(
                                label = localizedRegion,
                                onRemove = { onUpdateFilter { it.copy(selectedRegion = null) } }
                            )
                        }
                    }
                    if (filterState.selectedMinAge != null) {
                        val localizedAge = CatalogLocalizationRegistry.resolveFacetValue(
                            CatalogFacets.MIN_AGE, filterState.selectedMinAge, activeLocale.code
                        )
                        item(key = "active-age") {
                            ActiveRemovableFilterChip(
                                label = localizedAge,
                                onRemove = { onUpdateFilter { it.copy(selectedMinAge = null) } }
                            )
                        }
                    }
                    for ((axisKey, range) in filterState.balanceRanges) {
                        val axis = BalanceAxis.fromKey(axisKey) ?: continue
                        item(key = "active-balance-$axisKey") {
                            ActiveRemovableFilterChip(
                                label = GameplayLocalization.balance(
                                    "rangeFormat", activeLocale.code, axis.label(activeLocale.code), range.first, range.last
                                ),
                                onRemove = { onUpdateFilter { it.copy(balanceRanges = it.balanceRanges - axisKey) } }
                            )
                        }
                    }
                    if (filterState.favoritesOnly) {
                        item(key = "active-favs") {
                            ActiveRemovableFilterChip(
                                label = strings.yourFavorites,
                                onRemove = { onUpdateFilter { it.copy(favoritesOnly = false) } }
                            )
                        }
                    }
                    if (currentLobbySeatCount != null) {
                        item(key = "active-lobby") {
                            FilterChip(
                                selected = filterState.fitLobbyOnly,
                                onClick = {
                                    onUpdateFilter {
                                        val next = !it.fitLobbyOnly
                                        it.copy(
                                            fitLobbyOnly = next,
                                            selectedPlayerCount = if (next) null else it.selectedPlayerCount
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = AppIcons.Groups,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(GameplayLocalization.ui("fitsLobbyFormat", activeLocale.code, currentLobbySeatCount)) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    if (filterState.hasActiveFilters) {
                        item(key = "active-reset") {
                            TextButton(
                                onClick = onClearFilters,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(GameplayLocalization.ui("reset", activeLocale.code))
                            }
                        }
                    }
                }
            }

            // Polite live-region count + Sort dropdown
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = GameplayLocalization.formatPattern(strings.showingGamesFormat, activeLocale.code, sortedCards.size, totalCatalogCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )

                Box {
                    TextButton(
                        onClick = { showSortMenu = true },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Sort,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("${strings.sortLabel}: $sortLabel")
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        val options = listOf(
                            CatalogSortOrder.POPULAR to strings.sortPopular,
                            CatalogSortOrder.A_TO_Z to strings.sortAZ,
                            CatalogSortOrder.SHORTEST to strings.sortShortest,
                            CatalogSortOrder.EASIEST to strings.sortEasiest
                        )
                        for ((order, label) in options) {
                            DropdownMenuItem(
                                text = { Text(label) },
                                trailingIcon = if (filterState.sortOrder == order) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null) }
                                } else null,
                                onClick = {
                                    onUpdateFilter { it.copy(sortOrder = order) }
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // Catalog list
            // One column on phones; on tablets, foldables and desktops as many columns as fit, so
            // wide screens show more games at once instead of stretching each row.
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = widthForTextScale(400.dp)),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (sortedCards.isEmpty()) {
                    item(key = "browse-empty", span = { GridItemSpan(maxLineSpan) }) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = cardBorderStroke()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = GameplayLocalization.ui("noGamesMatch", activeLocale.code),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = GameplayLocalization.ui("tryClearingFiltersFormat", activeLocale.code, totalCatalogCount),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = onClearFilters,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(strings.clearFilters)
                                }
                            }
                        }
                    }
                } else {
                    items(sortedCards, key = { it.preset.id }) { card ->
                        GamePresetCardV2(
                            card = card,
                            familyLabel = familyDisplayNames[card.preset.familyId] ?: card.preset.familyId,
                            preferredSkin = preferredSkin,
                            customGameNames = customGameNames,
                            onSelect = { onSelectPreset(card.preset, card.preset.defaultRuleset) },
                            onToggleFavorite = { onToggleFavorite(card.preset.id) }
                        )
                    }
                }
            }
        }
    }

    if (showFilterSheet && !showPermanentFilterPane) {
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            CatalogFilterPanelContent(
                registry = registry,
                browseResult = browseResult,
                filterState = filterState,
                allRegions = allRegions,
                favoriteCount = favoritePresetIds.size,
                currentLobbySeatCount = currentLobbySeatCount,
                onUpdateFilter = onUpdateFilter,
                onClearFilters = onClearFilters,
                onDone = { showFilterSheet = false },
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp)
            )
        }
    }
}

@Composable
private fun ActiveRemovableFilterChip(
    label: String,
    onRemove: () -> Unit
) {
    FilterChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label) },
        trailingIcon = {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = label,
                modifier = Modifier.size(16.dp)
            )
        },
        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun CatalogFilterPanelContent(
    registry: FamilyRegistry,
    browseResult: CatalogBrowseResult,
    filterState: BrowseFilterState,
    allRegions: List<String>,
    favoriteCount: Int,
    currentLobbySeatCount: Int?,
    onUpdateFilter: ((BrowseFilterState) -> BrowseFilterState) -> Unit,
    onClearFilters: () -> Unit,
    onDone: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val playerCountCounts = browseResult.countsByFacetValue[CatalogFacets.PLAYER_COUNT].orEmpty()
    val durationCounts = browseResult.countsByFacetValue[CatalogFacets.SESSION_LENGTH].orEmpty()
    val difficultyCounts = browseResult.countsByFacetValue[CatalogFacets.DIFFICULTY].orEmpty()
    val regionCounts = browseResult.countsByFacetValue[CatalogFacets.REGION].orEmpty()
    val minAgeCounts = browseResult.countsByFacetValue[CatalogFacets.MIN_AGE].orEmpty()

    val visiblePlayerCounts = remember(playerCountCounts, filterState.selectedPlayerCount) {
        PlayerCountOption.entries.filter { option ->
            (playerCountCounts[option.label] ?: 0) > 0 || option.label == filterState.selectedPlayerCount
        }
    }
    val visibleDurations = remember(durationCounts, filterState.selectedDuration) {
        EstimatedDuration.entries.filter { duration ->
            (durationCounts[duration.label] ?: 0) > 0 || duration.label == filterState.selectedDuration
        }
    }
    val visibleDifficulties = remember(difficultyCounts, filterState.selectedDifficulty) {
        DifficultyLevel.orderedLabels.filter { level ->
            (difficultyCounts[level] ?: 0) > 0 || level == filterState.selectedDifficulty
        }
    }
    val visibleRegions = remember(allRegions, regionCounts, filterState.selectedRegion) {
        allRegions.filter { region ->
            (regionCounts[region] ?: 0) > 0 || region == filterState.selectedRegion
        }
    }
    val visibleMinAges = remember(minAgeCounts, filterState.selectedMinAge) {
        SuggestedMinAge.orderedLabels.filter { age ->
            (minAgeCounts[age] ?: 0) > 0 || age == filterState.selectedMinAge
        }
    }
    val visibleFamilies = remember(registry, browseResult, filterState.selectedFamilyId) {
        registry.allFamilies().filter { family ->
            (browseResult.countsByFamily[family.familyId] ?: 0) > 0 || family.familyId == filterState.selectedFamilyId
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.filtersLabel,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            if (filterState.hasActiveFilters) {
                TextButton(
                    onClick = onClearFilters,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.clearFilters)
                }
            }
        }

        if (favoriteCount > 0 || filterState.favoritesOnly) {
            FilterChip(
                selected = filterState.favoritesOnly,
                onClick = { onUpdateFilter { it.copy(favoritesOnly = !it.favoritesOnly) } },
                leadingIcon = {
                    Icon(
                        imageVector = if (filterState.favoritesOnly) Icons.Rounded.Star else AppIcons.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("${strings.yourFavorites} ($favoriteCount)") },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            )
        }

        // Players
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = strings.playersFilter,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (currentLobbySeatCount != null) {
                    run {
                        FilterChip(
                            selected = filterState.fitLobbyOnly,
                            onClick = {
                                onUpdateFilter {
                                    val next = !it.fitLobbyOnly
                                    it.copy(
                                        fitLobbyOnly = next,
                                        selectedPlayerCount = if (next) null else it.selectedPlayerCount
                                    )
                                }
                            },
                            leadingIcon = { Icon(AppIcons.Groups, null, Modifier.size(16.dp)) },
                            label = { Text(GameplayLocalization.ui("fitsLobbyFormat", activeLocale.code, currentLobbySeatCount)) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
                visiblePlayerCounts.forEach { option ->
                    val count = playerCountCounts[option.label] ?: 0
                    FilterChip(
                        selected = filterState.selectedPlayerCount == option.label,
                        onClick = {
                            onUpdateFilter {
                                val next = if (it.selectedPlayerCount == option.label) null else option.label
                                it.copy(
                                    selectedPlayerCount = next,
                                    fitLobbyOnly = if (next != null) false else it.fitLobbyOnly
                                )
                            }
                        },
                        label = { Text("${option.shortLabel} ($count)") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        // Duration
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = strings.durationFilter,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleDurations.forEach { duration ->
                    val count = durationCounts[duration.label] ?: 0
                    FilterChip(
                        selected = filterState.selectedDuration == duration.label,
                        onClick = {
                            onUpdateFilter {
                                it.copy(selectedDuration = if (it.selectedDuration == duration.label) null else duration.label)
                            }
                        },
                        leadingIcon = { Icon(AppIcons.Schedule, null, Modifier.size(16.dp)) },
                        label = { Text("${GameplayLocalization.shortDuration(duration, activeLocale.code)} ($count)") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        // Difficulty
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = strings.difficultyFilter,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleDifficulties.forEach { level ->
                    val count = difficultyCounts[level] ?: 0
                    val localized = CatalogLocalizationRegistry.resolveFacetValue(
                        CatalogFacets.DIFFICULTY, level, activeLocale.code
                    )
                    FilterChip(
                        selected = filterState.selectedDifficulty == level,
                        onClick = {
                            onUpdateFilter {
                                it.copy(selectedDifficulty = if (it.selectedDifficulty == level) null else level)
                            }
                        },
                        label = { Text("$localized ($count)") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        // Balance (from each game's Luck / Strategy / Speed / Bluffing chart): a min/max range per axis.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = GameplayLocalization.balance("filterHeading", activeLocale.code),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = GameplayLocalization.balance("rangeHint", activeLocale.code) + " " +
                    GameplayLocalization.balance("miniChartKey", activeLocale.code),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            BalanceAxis.entries.forEach { axis ->
                val range = filterState.balanceRanges[axis.key] ?: BalanceProfile.MIN..BalanceProfile.MAX
                val axisLabel = axis.label(activeLocale.code)
                val rangeText = GameplayLocalization.balance(
                    "rangeFormat", activeLocale.code, axisLabel, range.first, range.last
                )
                val startHandleDescription = GameplayLocalization.balance(
                    "rangeMinHandleFormat", activeLocale.code, axisLabel, range.first, BalanceProfile.MAX
                )
                val endHandleDescription = GameplayLocalization.balance(
                    "rangeMaxHandleFormat", activeLocale.code, axisLabel, range.last, BalanceProfile.MAX
                )
                Column {
                    Text(text = rangeText, style = MaterialTheme.typography.labelMedium)
                    BalanceRangeSlider(
                        value = range.first.toFloat()..range.last.toFloat(),
                        onValueChange = { v ->
                            val next = kotlin.math.round(v.start).toInt()..kotlin.math.round(v.endInclusive).toInt()
                            if (next != range) onUpdateFilter { it.withBalanceRange(axis.key, next) }
                        },
                        valueRange = BalanceProfile.MIN.toFloat()..BalanceProfile.MAX.toFloat(),
                        steps = BalanceProfile.MAX - BalanceProfile.MIN - 1,
                        axisLabel = axisLabel,
                        rangeText = rangeText,
                        startHandleDescription = startHandleDescription,
                        endHandleDescription = endHandleDescription,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Game Families
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "${strings.gameFamilies} (${browseResult.matchingFamilyCount})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                run {
                    FilterChip(
                        selected = filterState.selectedFamilyId == null,
                        onClick = { onUpdateFilter { it.copy(selectedFamilyId = null) } },
                        label = { Text("${strings.allLabel} (${browseResult.totalMatchingWithoutFamilyFilter})") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
                visibleFamilies.forEach { family ->
                    val count = browseResult.countsByFamily[family.familyId] ?: 0
                    val famName = GameplayLocalization.familyName(family.familyId, activeLocale.code, family.displayName)
                    FilterChip(
                        selected = filterState.selectedFamilyId == family.familyId,
                        onClick = {
                            onUpdateFilter {
                                it.copy(selectedFamilyId = if (it.selectedFamilyId == family.familyId) null else family.familyId)
                            }
                        },
                        label = { Text("$famName ($count)") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        // Region
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = GameplayLocalization.ui("regionLabel", activeLocale.code),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleRegions.forEach { region ->
                    val count = regionCounts[region] ?: 0
                    val localizedRegion = CatalogLocalizationRegistry.resolveFacetValue(
                        CatalogFacets.REGION, region, activeLocale.code
                    )
                    FilterChip(
                        selected = filterState.selectedRegion == region,
                        onClick = {
                            onUpdateFilter {
                                it.copy(selectedRegion = if (it.selectedRegion == region) null else region)
                            }
                        },
                        label = { Text("$localizedRegion ($count)") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        // Minimum Age
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = GameplayLocalization.ui("suggestedMinAge", activeLocale.code),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleMinAges.forEach { age ->
                    val count = minAgeCounts[age] ?: 0
                    val localizedAge = CatalogLocalizationRegistry.resolveFacetValue(
                        CatalogFacets.MIN_AGE, age, activeLocale.code
                    )
                    FilterChip(
                        selected = filterState.selectedMinAge == age,
                        onClick = {
                            onUpdateFilter {
                                it.copy(selectedMinAge = if (it.selectedMinAge == age) null else age)
                            }
                        },
                        leadingIcon = { Icon(Icons.Rounded.Face, null, Modifier.size(16.dp)) },
                        label = { Text("$localizedAge ($count)") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        if (onDone != null) {
            Button(
                onClick = onDone,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Text("${strings.applyFilters} (${browseResult.cards.size})")
            }
        }
    }
}
