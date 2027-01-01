@file:OptIn(ExperimentalLayoutApi::class)

package com.cardgames.app.ui

import androidx.compose.foundation.text.selection.DisableSelection
import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CardGameGlossary
import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GlossaryCategory
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.Ruleset

internal fun GlossaryCategory.localizedLabel(strings: AppStrings): String = when (this) {
    GlossaryCategory.TRICK_TAKING -> strings.catTrickTaking
    GlossaryCategory.POKER_BETTING -> strings.catPokerBetting
    GlossaryCategory.RUMMY_MELDING -> strings.catRummyMelding
    GlossaryCategory.CRIBBAGE_FISHING_SHEDDING -> strings.catCribbageFishingShedding
}

/**
 * Shared History, Cultural Fun Facts & Clickable Cited Sources dialog used across
 * Home, each game's Lobby page, Tutorials, and Active Table screens.
 * Displays localized title, history & fun facts when available with clean English fallback.
 */
@Composable
fun GameHistoryAndFactsDialog(
    preset: PresetMetadata,
    /** The rules on the table, which are all there is to tell about a game a Player built. */
    ruleset: Ruleset = preset.defaultRuleset,
    similarPresets: List<PresetMetadata> = emptyList(),
    onSelectSimilarPreset: ((PresetMetadata) -> Unit)? = null,
    onOpenTutorial: (() -> Unit)? = null,
    onOpenGlossary: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val uriHandler = LocalUriHandler.current
    val lore = preset.historyAndLore
    val localized = remember(preset.id, activeLocale.code) {
        CatalogLocalizationRegistry.resolvePreset(preset.id, activeLocale.code)
    }
    val localizedName = GameBuilder.gameName(preset, ruleset, activeLocale.code)
    if (GameBuilder.isBuilt(preset.id)) {
        BuiltGameRulesDialog(localizedName, localized?.summary ?: preset.summary, ruleset, onOpenTutorial, onOpenGlossary, onDismiss)
        return
    }
    val localizedRegion = remember(lore.originRegion, activeLocale.code) {
        CatalogLocalizationRegistry.resolveFacetValue(CatalogFacets.REGION, lore.originRegion, activeLocale.code)
    }
    val displayHistory = if (activeLocale.code != "en" && !localized?.history.isNullOrBlank()) {
        localized.history
    } else {
        lore.history
    }
    val displayFunFacts = if (activeLocale.code != "en" && !localized?.funFact.isNullOrBlank()) {
        listOf(localized.funFact)
    } else {
        lore.funFacts
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text("$localizedName • ${strings.historyAndFacts}") },
        text = {
            SelectableText {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "$localizedRegion • ${lore.originPeriod}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(displayHistory, style = MaterialTheme.typography.bodyMedium)

                    if (displayFunFacts.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            text = strings.culturalFunFacts,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() }
                        )
                        displayFunFacts.forEach { fact ->
                            Text("• $fact", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    if (lore.sources.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            text = strings.sources,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() }
                        )
                        lore.sources.forEach { src ->
                            val yearPart = src.year?.let { " ($it)" } ?: ""
                            val clickableUrl = src.url?.trim()?.takeIf {
                                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
                            }
                            if (clickableUrl != null) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable(
                                            role = Role.Button,
                                            onClickLabel = "${strings.opensExternalLink}: ${src.title}"
                                        ) {
                                            runCatching { uriHandler.openUri(clickableUrl) }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "${src.title} — ${src.authorOrOrg}$yearPart",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = clickableUrl,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    textDecoration = TextDecoration.Underline
                                                ),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Icon(
                                            imageVector = AppIcons.OpenInNew,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp).spokenAsText(strings.opensExternalLink)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "• ${src.title} — ${src.authorOrOrg}$yearPart",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (similarPresets.isNotEmpty() && onSelectSimilarPreset != null) {
                        HorizontalDivider()
                        Text(strings.similarGames, style = MaterialTheme.typography.labelLarge)
                        DisableSelection {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(similarPresets, key = { it.id }) { sim ->
                                    val simName = CatalogLocalizationRegistry.resolvePreset(sim.id, activeLocale.code)?.displayName
                                        ?: sim.displayName
                                    AssistChip(
                                        onClick = { onSelectSimilarPreset(sim) },
                                        label = { Text(simName) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (onOpenTutorial != null || onOpenGlossary != null) {
                        HorizontalDivider()
                        DisableSelection {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (onOpenTutorial != null) {
                                    FilledTonalButton(
                                        onClick = {
                                            onDismiss()
                                            onOpenTutorial()
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(AppIcons.School, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(strings.tutorial)
                                    }
                                }
                                if (onOpenGlossary != null) {
                                    OutlinedButton(
                                        onClick = {
                                            onDismiss()
                                            onOpenGlossary()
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

/** Every rule a Player put into their own game, in place of the history a catalog game has. */
@Composable
private fun BuiltGameRulesDialog(
    name: String,
    summary: String,
    ruleset: Ruleset,
    onOpenTutorial: (() -> Unit)?,
    onOpenGlossary: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val loc = LocalAppLocale.current.code
    val parts = remember(ruleset, loc) { GameBuilder.describe(ruleset, loc) }
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text("$name • ${strings.houseRules}") },
        text = {
            SelectableText {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(summary, style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider()
                    parts.forEach { part ->
                        Column(Modifier.semantics(mergeDescendants = true) {}) {
                            Text("${part.title}: ${part.value}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(part.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    DisableSelection {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            onOpenTutorial?.let { open ->
                                FilledTonalButton(onClick = { onDismiss(); open() }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(strings.tutorial) }
                            }
                            onOpenGlossary?.let { open ->
                                OutlinedButton(onClick = { onDismiss(); open() }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(strings.glossary) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(strings.close) }
        }
    )
}

/**
 * Searchable, categorized, 10-language Card Game Glossary dialog explaining common terms such as
 * tricks, trump, shoot the moon, bowers, meld, deadwood, crib, yaku, and more.
 */
@Composable
fun CardGlossaryDialog(
    initialQuery: String = "",
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    var query by remember { mutableStateOf(initialQuery) }
    var selectedCategory by remember { mutableStateOf<GlossaryCategory?>(null) }

    val matchingEntries = remember(query, selectedCategory, activeLocale.code) {
        CardGameGlossary.search(query = query, category = selectedCategory, localeTag = activeLocale.code)
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        icon = { Icon(AppIcons.MenuBook, contentDescription = null) },
        title = { Text(strings.cardGameGlossary) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(strings.glossarySearchHint) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { query = "" },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = strings.clearFilters)
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item(key = "cat-all") {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("${strings.allLabel} (${CardGameGlossary.entries.size})") },
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp).spokenAsToggle(selectedCategory == null)
                        )
                    }
                    items(GlossaryCategory.entries, key = { it.name }) { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = {
                                selectedCategory = if (selectedCategory == category) null else category
                            },
                            label = { Text(category.localizedLabel(strings)) },
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp).spokenAsToggle(selectedCategory == category)
                        )
                    }
                }

                if (matchingEntries.isEmpty()) {
                    Text(
                        text = strings.noGlossaryMatches,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(matchingEntries, key = { it.id }) { entry ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = cardBorderStroke()
                            ) {
                                SelectableText {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = entry.term,
                                                style = MaterialTheme.typography.titleSmall,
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
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            text = "${strings.examplePrefix}: ${entry.example}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontStyle = FontStyle.Italic,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (entry.relatedTermIds.isNotEmpty()) {
                                            DisableSelection {
                                                LazyRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.padding(top = 4.dp)
                                                ) {
                                                    items(entry.relatedTermIds, key = { "${entry.id}-rel-$it" }) { relId ->
                                                        val rel = CardGameGlossary.getById(relId, activeLocale.code)
                                                        if (rel != null) {
                                                            AssistChip(
                                                                onClick = {
                                                                    selectedCategory = null
                                                                    query = rel.term
                                                                },
                                                                label = { Text(rel.term) },
                                                                modifier = Modifier.semantics {
                                                                    contentDescription = rel.term
                                                                }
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
