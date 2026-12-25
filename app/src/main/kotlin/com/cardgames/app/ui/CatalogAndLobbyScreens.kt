package com.cardgames.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.BrowseFilterState
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.GameTimeEstimator
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.HouseRuleFormatter
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset

/**
 * Backwards-compatible catalog entry point delegating to [BrowseCatalogScreen].
 * Main app navigation now uses [HomeShellScreen] (Play, Browse, Learn, Profile).
 */
@Composable
fun CatalogHomeScreen(
    registry: FamilyRegistry,
    favoritePresetIds: Set<String>,
    savedRulesets: List<Ruleset>,
    currentLobbySeatCount: Int?,
    pausedMatchCount: Int = 0,
    pausedMatches: List<com.cardgames.core.storage.PausedMatchSnapshot> = emptyList(),
    recentPresetIds: List<String> = emptyList(),
    customGameNames: Map<String, String> = emptyMap(),
    onResumePausedMatch: (com.cardgames.core.storage.PausedMatchSnapshot) -> Unit = {},
    onDeletePausedMatch: (String) -> Unit = {},
    onToggleFavorite: (String) -> Unit,
    onSelectPreset: (PresetMetadata, Ruleset) -> Unit,
    onOpenTutorial: (PresetMetadata, Ruleset) -> Unit = { _, _ -> },
    onOpenGlossary: () -> Unit = {},
    onOpenJoinLobby: () -> Unit,
    onOpenLanguagePicker: () -> Unit = {},
    onOpenProfileAndSettings: () -> Unit = {}
) {
    var filterState by remember { mutableStateOf(BrowseFilterState()) }
    BrowseCatalogScreen(
        registry = registry,
        filterState = filterState,
        favoritePresetIds = favoritePresetIds,
        savedRulesets = savedRulesets,
        recentPresetIds = recentPresetIds,
        customGameNames = customGameNames,
        currentLobbySeatCount = currentLobbySeatCount,
        preferredSkin = RegionalSuitSkin.FRENCH_CLASSIC,
        showPermanentFilterPane = false,
        onUpdateFilter = { transform -> filterState = transform(filterState) },
        onClearFilters = { filterState = filterState.cleared() },
        onToggleFavorite = onToggleFavorite,
        onSelectPreset = onSelectPreset
    )
}

/**
 * Preset House-Rule Editor & Custom Ruleset Builder with portable share-code display.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HouseRuleEditorScreen(
    preset: PresetMetadata,
    initialRuleset: Ruleset,
    onBack: () -> Unit,
    onOpenTutorial: (PresetMetadata, Ruleset) -> Unit = { _, _ -> },
    onLaunchTable: (Ruleset) -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val localizedPreset = remember(preset.id, activeLocale.code) {
        CatalogLocalizationRegistry.resolvePreset(preset.id, activeLocale.code)
    }
    val presetTitle = localizedPreset?.displayName ?: preset.displayName
    var ruleset by remember(initialRuleset) { mutableStateOf(initialRuleset) }
    var seatCount by remember(preset) { mutableStateOf(preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers) }
    val fairPlay = preset.fairPlayForSeatCount(seatCount)
    val timeEstimate = remember(preset, ruleset, seatCount, activeLocale.code) {
        GameTimeEstimator.estimate(preset, ruleset, seatCount, activeLocale.code)
    }
    val lore = remember(preset) { preset.historyAndLore }
    var showFullHistory by remember(preset) { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                title = {
                    Text(
                        text = "$presetTitle • ${strings.houseRules}",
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
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = fairPlay.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = fairPlay.plainEnglishExplanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                item {
                    EstimatedTimeCard(estimate = timeEstimate)
                }

                item {
                    GameBalanceCard(preset = preset, ruleset = ruleset, onRulesetChange = { ruleset = it })
                }

                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                role = Role.Button,
                                onClickLabel = strings.historyAndFacts,
                                onClick = { showFullHistory = !showFullHistory }
                            )
                            .semantics {
                                stateDescription = if (showFullHistory) GameplayLocalization.app("expanded", uiLoc) else GameplayLocalization.app("collapsed", uiLoc)
                            },
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${strings.historyAndFacts} (${lore.originPeriod})",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (showFullHistory) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                    contentDescription = null
                                )
                            }
                            Text(
                                text = CatalogLocalizationRegistry.resolveFacetValue(
                                    CatalogFacets.REGION, lore.originRegion, activeLocale.code
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(localizedPreset?.history ?: lore.history, style = MaterialTheme.typography.bodySmall)
                            if (showFullHistory) {
                                HorizontalDivider()
                                Text(strings.culturalFunFacts, style = MaterialTheme.typography.labelLarge)
                                val facts = listOfNotNull(localizedPreset?.funFact).ifEmpty { lore.funFacts }
                                facts.forEach { fact ->
                                    Text("• $fact", style = MaterialTheme.typography.bodySmall)
                                }
                                HorizontalDivider()
                                Text(strings.sources, style = MaterialTheme.typography.labelLarge)
                                lore.sources.forEach { src ->
                                    val yearPart = src.year?.let { " ($it)" } ?: ""
                                    val urlPart = src.url?.let { " — $it" } ?: ""
                                    Text("• ${src.title}, ${src.authorOrOrg}$yearPart$urlPart", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }

                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${strings.tableSeats}: $seatCount", style = MaterialTheme.typography.titleSmall)
                        FilledTonalIconButton(
                            onClick = { if (seatCount > preset.minPlayers) seatCount-- },
                            enabled = seatCount > preset.minPlayers,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(AppIcons.Remove, contentDescription = "-")
                        }
                        FilledTonalIconButton(
                            onClick = { if (seatCount < preset.maxPlayers) seatCount++ },
                            enabled = seatCount < preset.maxPlayers,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "+")
                        }
                    }
                }

                items(com.cardgames.core.model.HouseRuleAdvisor.visibleSpecs(preset)) { spec ->
                    val current = ruleset.stringRule(spec.key, spec.defaultValue)
                    val localizedTitle = HouseRuleFormatter.formatRuleTitle(spec, activeLocale.code)
                    val localizedDesc = HouseRuleFormatter.formatRuleDescription(spec, activeLocale.code)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (spec.allowedValues == listOf("true", "false")) {
                                AccessibleSwitchRow(
                                    title = localizedTitle,
                                    subtitle = localizedDesc,
                                    checked = current == "true",
                                    onCheckedChange = { checked ->
                                        ruleset = ruleset.withHouseRule(spec.key, checked.toString())
                                    }
                                )
                            } else {
                                Text(localizedTitle, style = MaterialTheme.typography.titleSmall)
                                Text(localizedDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (spec.allowedValues.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(spec.allowedValues) { value ->
                                            FilterChip(
                                                selected = current == value,
                                                onClick = { ruleset = ruleset.withHouseRule(spec.key, value) },
                                                label = { Text(HouseRuleFormatter.formatOptionLabel(spec, value, activeLocale.code)) },
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = { onLaunchTable(ruleset) },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${strings.startTable} • ${timeEstimate.formattedRange(activeLocale.code)} (${fairPlay.shortBadge})")
                    }
                }
            }
        }
    }
}
