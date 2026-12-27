package com.cardgames.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.*
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset

/**
 * Full-page searchable, categorized Card Game Glossary index (Issue #35).
 * Tapping any entry navigates to its dedicated [GlossaryDetailScreen] with visuals and clickable game links.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryIndexScreen(
    registry: FamilyRegistry,
    onOpenEntry: (String) -> Unit,
    onBack: () -> Unit,
    // Hoisted by the caller so filters survive opening an entry and coming back.
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    selectedCategory: GlossaryCategory? = null,
    onCategoryChange: (GlossaryCategory?) -> Unit = {}
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current

    val matchingEntries = remember(query, selectedCategory, activeLocale.code) {
        CardGameGlossary.search(query = query, category = selectedCategory, localeTag = activeLocale.code)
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
                        text = strings.cardGameGlossary,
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
                            contentDescription = GameplayLocalization.app("back", uiLoc)
                        )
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "glossary-search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        label = { Text(strings.glossarySearchHint) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = { onQueryChange("") },
                                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = strings.clearFilters)
                                }
                            }
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item(key = "glossary-categories") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "cat-all") {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { onCategoryChange(null) },
                                label = { Text("${strings.allLabel} (${CardGameGlossary.entries.size})") },
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp).spokenAsToggle(selectedCategory == null)
                            )
                        }
                        items(GlossaryCategory.entries, key = { it.name }) { category ->
                            FilterChip(
                                selected = selectedCategory == category,
                                onClick = {
                                    onCategoryChange(if (selectedCategory == category) null else category)
                                },
                                label = { Text(category.localizedLabel(strings)) },
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp).spokenAsToggle(selectedCategory == category)
                            )
                        }
                    }
                }

                if (matchingEntries.isEmpty()) {
                    item(key = "glossary-empty") {
                        Text(
                            text = strings.noGlossaryMatches,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    }
                } else {
                    items(matchingEntries, key = { it.id }) { entry ->
                        val linkedCount = remember(entry.id) {
                            GlossaryLinksAndVisuals.linkedPresetsFor(entry.id, registry).size
                        }
                        val hasVisual = remember(entry.id) {
                            GlossaryLinksAndVisuals.visualFor(entry.id) != null
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = GameplayLocalization.app("openGlossaryPageFormat", uiLoc, entry.term)
                                ) { onOpenEntry(entry.id) },
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = cardBorderStroke()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.term,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f).semantics { heading() }
                                    )
                                    Text(
                                        text = entry.category.localizedLabel(strings),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = entry.definition,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val metaParts = buildList {
                                    if (hasVisual) add(GameplayLocalization.ui("visualExample", activeLocale.code))
                                    if (linkedCount > 0) add(GameplayLocalization.ui("gamesUsingConceptFormat", activeLocale.code, linkedCount))
                                    if (entry.relatedTermIds.isNotEmpty()) add("${GameplayLocalization.ui("relatedTerms", activeLocale.code)} (${entry.relatedTermIds.size})")
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = metaParts.joinToString(" • "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.tertiary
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

/**
 * Dedicated Glossary Entry Detail Page (Issue #35):
 * Displays full definition, visual card diagram (when applicable), clickable links to catalog games
 * that use the concept, and navigable related-term chips.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryDetailScreen(
    entryId: String,
    registry: FamilyRegistry,
    customGameNames: Map<String, String> = emptyMap(),
    preferredSkin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC,
    onSelectPreset: (PresetMetadata, Ruleset) -> Unit,
    onOpenRelatedTerm: (String) -> Unit,
    onBack: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val entry = remember(entryId, activeLocale.code) {
        CardGameGlossary.getById(entryId, activeLocale.code)
    }
    val visual = remember(entryId) { GlossaryLinksAndVisuals.visualFor(entryId) }
    val linkedPresets = remember(entryId, registry) {
        GlossaryLinksAndVisuals.linkedPresetsFor(entryId, registry)
    }
    val relatedEntries = remember(entry, activeLocale.code) {
        entry?.relatedTermIds.orEmpty().mapNotNull { CardGameGlossary.getById(it, activeLocale.code) }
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
                        text = entry?.term ?: strings.cardGameGlossary,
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
                            contentDescription = GameplayLocalization.app("backToGlossary", uiLoc)
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (entry == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                SelectableText {
                    Text(GameplayLocalization.ui("glossaryNotFound", activeLocale.code))
                }
            }
            return@Scaffold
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
                // Definition & In-Game Example
                item(key = "glossary-def") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        SelectableText {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = entry.category.localizedLabel(strings),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = entry.term,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Text(
                                    text = entry.definition,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = "${strings.examplePrefix}: ${entry.example}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Visual Card Diagram (when available for this concept)
                if (visual != null) {
                    item(key = "glossary-visual") {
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
                                SelectableText {
                                    Text(
                                        text = visual.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.semantics { heading() }
                                    )
                                }
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    items(visual.cards, key = { it.card.id }) { item ->
                                        val deck = DeckSystems.get(item.card.deckSystemId)
                                        val cardSkin = if (preferredSkin in deck.supportedSkins) {
                                            preferredSkin
                                        } else {
                                            deck.defaultSkin
                                        }
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            ProceduralCardView(
                                                card = item.card,
                                                skin = cardSkin,
                                                selected = item.emphasized,
                                                width = 68.dp,
                                                height = 96.dp
                                            )
                                            item.badge?.let { badge ->
                                                Surface(
                                                    shape = MaterialTheme.shapes.small,
                                                    color = if (item.emphasized) {
                                                        MaterialTheme.colorScheme.tertiaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceContainerLow
                                                    }
                                                ) {
                                                    Text(
                                                        text = badge,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = if (item.emphasized) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (item.emphasized) {
                                                            MaterialTheme.colorScheme.onTertiaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                SelectableText {
                                    Text(
                                        text = visual.caption,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Linked Games featuring this term
                if (linkedPresets.isNotEmpty()) {
                    item(key = "glossary-games-heading") {
                        Text(
                            text = GameplayLocalization.ui("gamesUsingConceptFormat", activeLocale.code, linkedPresets.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    items(linkedPresets, key = { "game-${it.id}" }) { preset ->
                        val locPreset = CatalogLocalizationRegistry.resolvePreset(preset.id, activeLocale.code)
                        val baseTitle = locPreset?.displayName ?: preset.displayName
                        val shownTitle = customGameNames[preset.id] ?: baseTitle
                        val diffLabel = CatalogLocalizationRegistry.resolveFacetValue(CatalogFacets.DIFFICULTY, preset.difficultyLabel, activeLocale.code)
                        val durLabel = GameplayLocalization.shortDuration(preset.estimatedDuration, activeLocale.code)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = shownTitle
                                ) { onSelectPreset(preset, preset.defaultRuleset) },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = cardBorderStroke()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = shownTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${preset.minPlayers}–${preset.maxPlayers} ${strings.playersFilter} • $diffLabel • $durLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = locPreset?.summary?.takeIf { it.isNotBlank() } ?: preset.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Related Glossary Terms
                if (relatedEntries.isNotEmpty()) {
                    item(key = "glossary-related") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = GameplayLocalization.ui("relatedTerms", activeLocale.code),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { heading() }
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(relatedEntries, key = { "rel-${it.id}" }) { rel ->
                                    AssistChip(
                                        onClick = { onOpenRelatedTerm(rel.id) },
                                        label = { Text(rel.term) },
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp)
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
