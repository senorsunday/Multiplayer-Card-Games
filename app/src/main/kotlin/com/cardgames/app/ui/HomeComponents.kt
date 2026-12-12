package com.cardgames.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cardgames.app.CatalogSortOrder
import com.cardgames.app.ui.theme.DisplayFontFamily
import com.cardgames.app.ui.theme.LocalHighContrast
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.*
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset

/**
 * Pure-Kotlin sorting helper for Browse catalog cards (unit-testable).
 */
object CatalogSorting {
    private val signaturePopularIds = listOf(
        "hearts", "spades", "texas-holdem", "gin-rummy", "crazy-eights",
        "euchre", "cribbage", "scopa", "hanafuda-koi-koi", "color-shift",
        "go-fish", "president", "blackjack", "canasta", "pinochle",
        "bridge", "oh-hell", "rummy-500", "egyptian-ratscrew", "cheat"
    ).withIndex().associate { (idx, id) -> id to idx }

    fun sort(
        cards: List<PresetDiscoveryCard>,
        sortOrder: CatalogSortOrder,
        recentPresetIds: List<String> = emptyList(),
        customGameNames: Map<String, String> = emptyMap(),
        localeCode: String = "en"
    ): List<PresetDiscoveryCard> {
        fun resolvedTitle(card: PresetDiscoveryCard): String {
            return customGameNames[card.preset.id]
                ?: CatalogLocalizationRegistry.resolvePreset(card.preset.id, localeCode)?.displayName
                ?: card.preset.displayName
        }

        val recentRank = recentPresetIds.withIndex().associate { (idx, id) -> id to idx }

        return when (sortOrder) {
            CatalogSortOrder.POPULAR -> cards.sortedWith(
                compareByDescending<PresetDiscoveryCard> { it.isFavorite }
                    .thenBy { recentRank[it.preset.id] ?: Int.MAX_VALUE }
                    .thenBy { signaturePopularIds[it.preset.id] ?: Int.MAX_VALUE }
                    .thenBy { it.preset.difficultyLevel.ordinal }
                    .thenBy { resolvedTitle(it).lowercase() }
            )
            CatalogSortOrder.A_TO_Z -> cards.sortedBy { resolvedTitle(it).lowercase() }
            CatalogSortOrder.SHORTEST -> cards.sortedWith(
                compareBy<PresetDiscoveryCard> { it.preset.estimatedDuration.maxMinutes }
                    .thenBy { it.preset.estimatedDuration.minMinutes }
                    .thenBy { resolvedTitle(it).lowercase() }
            )
            CatalogSortOrder.EASIEST -> cards.sortedWith(
                compareBy<PresetDiscoveryCard> { it.preset.difficultyLevel.ordinal }
                    .thenBy { it.preset.suggestedMinAge.years }
                    .thenBy { resolvedTitle(it).lowercase() }
            )
        }
    }
}

/**
 * Memoizes representative sample cards and resolved [CardVisualSpec] per DeckSystem so
 * scrolling 300+ preset cards does zero deck allocations on the main thread.
 */
object DeckPreviewCache {
    private val samplePairByDeck = HashMap<String, Pair<Card, Card>>()
    private val visualCache = HashMap<String, Pair<CardVisualSpec, CardVisualSpec>>()

    @Synchronized
    fun signatureCards(deckSystemId: String): Pair<Card, Card> {
        return samplePairByDeck.getOrPut(deckSystemId) {
            val id = deckSystemId
            val system = DeckSystems.get(id)
            val pack = system.buildSinglePack(0, 1)
            val primary = pack.lastOrNull { it.suit == "HEARTS" || it.suit == "CUPS" || it.suit == "ROSES" || it.attr("tier") == "BRIGHT" }
                ?: pack.lastOrNull()
                ?: Card(1, id, 0, "HEARTS", 14, "HA", "Ace of Hearts")
            val secondary = pack.lastOrNull { it.suit != primary.suit && it.suit != "JOKER" }
                ?: pack.firstOrNull { it.id != primary.id }
                ?: primary
            primary to secondary
        }
    }

    @Synchronized
    fun visualPair(deckSystemId: String, preferredSkin: RegionalSuitSkin): Pair<CardVisualSpec, CardVisualSpec> {
        val system = DeckSystems.get(deckSystemId)
        val effectiveSkin = if (preferredSkin in system.supportedSkins) preferredSkin else system.defaultSkin
        val cacheKey = "$deckSystemId:${effectiveSkin.name}"
        return visualCache.getOrPut(cacheKey) {
            val (c1, c2) = signatureCards(deckSystemId)
            val overlay = LearnerOverlayConfig()
            CardVisualMapper.resolve(c1, effectiveSkin, overlay) to CardVisualMapper.resolve(c2, effectiveSkin, overlay)
        }
    }
}

private fun DrawScope.drawMiniCardMotif(motif: String, color: Color) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.25f
    when (motif) {
        "HANA_SUN" -> {
            drawCircle(color = color.copy(alpha = 0.20f), radius = r * 1.4f, center = Offset(cx, cy))
            drawCircle(color = color.copy(alpha = 0.65f), radius = r * 0.85f, center = Offset(cx, cy))
        }
        "HANA_RIBBON" -> {
            drawRect(color = color.copy(alpha = 0.22f), topLeft = Offset(cx - r * 0.55f, cy - r), size = Size(r * 1.1f, r * 2.0f))
            drawRect(color = color, topLeft = Offset(cx - r * 0.55f, cy - r), size = Size(r * 1.1f, r * 2.0f), style = Stroke(width = 2f))
        }
        "CIRCLE" -> {
            drawCircle(color = color.copy(alpha = 0.16f), radius = r * 1.15f, center = Offset(cx, cy))
            drawCircle(color = color.copy(alpha = 0.55f), radius = r * 0.82f, center = Offset(cx, cy), style = Stroke(width = 2f))
        }
        "SQUARE" -> {
            drawRect(color = color.copy(alpha = 0.16f), topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f))
            drawRect(color = color.copy(alpha = 0.55f), topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f), style = Stroke(width = 2f))
        }
        "TRIANGLE" -> {
            val p = Path().apply {
                moveTo(cx, cy - r * 1.1f)
                lineTo(cx + r * 1.05f, cy + r * 0.85f)
                lineTo(cx - r * 1.05f, cy + r * 0.85f)
                close()
            }
            drawPath(p, color = color.copy(alpha = 0.16f))
            drawPath(p, color = color.copy(alpha = 0.55f), style = Stroke(width = 2f))
        }
        else -> {
            val p = Path().apply {
                moveTo(cx, cy - r * 1.15f)
                lineTo(cx + r * 0.95f, cy)
                lineTo(cx, cy + r * 1.15f)
                lineTo(cx - r * 0.95f, cy)
                close()
            }
            drawPath(p, color = color.copy(alpha = 0.16f))
            drawPath(p, color = color.copy(alpha = 0.52f), style = Stroke(width = 2f))
        }
    }
}

/**
 * Lightweight procedural mini card thumbnail used on Browse cards and Family tiles.
 */
@Composable
fun DeckThumbnailView(
    deckSystemId: String,
    preferredSkin: RegionalSuitSkin,
    modifier: Modifier = Modifier,
    width: Dp = 48.dp,
    height: Dp = 66.dp,
    useSecondaryCard: Boolean = false
) {
    val pair = remember(deckSystemId, preferredSkin) {
        DeckPreviewCache.visualPair(deckSystemId, preferredSkin)
    }
    val visual = if (useSecondaryCard) pair.second else pair.first
    val accent = Color(visual.accentColorHex)
    val highContrast = LocalHighContrast.current

    Surface(
        modifier = modifier
            .width(width)
            .height(height)
            .clearAndSetSemantics {},
        shape = RoundedCornerShape(9.dp),
        color = Color(0xFFFFFDF8),
        shadowElevation = 2.dp,
        border = BorderStroke(
            width = if (highContrast) 1.5.dp else 1.dp,
            color = if (highContrast) Color(0xFF000000) else accent.copy(alpha = 0.45f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawMiniCardMotif(visual.vectorMotif, accent)
            }
            Text(
                text = visual.cornerRank,
                color = accent,
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopStart)
            )
            SuitEmblemIcon(
                iconKey = visual.suitIconKey,
                tint = accent,
                size = (width * 0.42f).coerceIn(16.dp, 24.dp),
                modifier = Modifier.align(Alignment.Center)
            )
            SuitEmblemIcon(
                iconKey = visual.suitIconKey,
                tint = accent,
                size = 10.dp,
                modifier = Modifier.align(Alignment.BottomEnd)
            )
        }
    }
}

/**
 * Procedural two-card fan illustration for the Play hero card and Game Family tiles.
 */
@Composable
fun DeckArtworkFan(
    deckSystemId: String,
    preferredSkin: RegionalSuitSkin,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 52.dp,
    cardHeight: Dp = 72.dp
) {
    Box(
        modifier = modifier
            .width(cardWidth * 1.55f)
            .height(cardHeight * 1.12f)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center
    ) {
        DeckThumbnailView(
            deckSystemId = deckSystemId,
            preferredSkin = preferredSkin,
            width = cardWidth,
            height = cardHeight,
            useSecondaryCard = true,
            modifier = Modifier
                .offset(x = (-cardWidth * 0.22f), y = 2.dp)
                .graphicsLayer { rotationZ = -9f }
        )
        DeckThumbnailView(
            deckSystemId = deckSystemId,
            preferredSkin = preferredSkin,
            width = cardWidth,
            height = cardHeight,
            useSecondaryCard = false,
            modifier = Modifier
                .offset(x = cardWidth * 0.20f, y = (-1).dp)
                .graphicsLayer { rotationZ = 7f }
        )
    }
}

@Composable
fun MetadataPill(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Redesigned Game Card v2 with deck thumbnail, uppercase family badge, serif title,
 * single-line summary, icon metadata pills, and 48dp favorite star.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GamePresetCardV2(
    card: PresetDiscoveryCard,
    familyLabel: String,
    preferredSkin: RegionalSuitSkin,
    customGameNames: Map<String, String>,
    onSelect: () -> Unit,
    onToggleFavorite: (() -> Unit)? = null,
    reasonBadge: String? = null,
    showBalance: Boolean = true,
    modifier: Modifier = Modifier
) {
    val activeLocale = LocalAppLocale.current
    val localizedPreset = remember(card.preset.id, activeLocale.code) {
        CatalogLocalizationRegistry.resolvePreset(card.preset.id, activeLocale.code)
    }
    val baseTitle = localizedPreset?.displayName ?: card.preset.displayName
    val customTitle = customGameNames[card.preset.id]
    val cardTitle = customTitle ?: baseTitle
    val cardSummary = localizedPreset?.summary ?: card.preset.summary
    val localizedDiff = CatalogLocalizationRegistry.resolveFacetValue(
        CatalogFacets.DIFFICULTY, card.preset.difficultyLabel, activeLocale.code
    )
    val playerSpan = if (card.preset.minPlayers == card.preset.maxPlayers) {
        "${card.preset.minPlayers}"
    } else {
        "${card.preset.minPlayers}–${card.preset.maxPlayers}"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                role = Role.Button,
                onClickLabel = "Open $cardTitle lobby and rules",
                onClick = onSelect
            ),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(),
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DeckThumbnailView(
                deckSystemId = card.preset.defaultRuleset.deckSystemId,
                preferredSkin = preferredSkin,
                width = 48.dp,
                height = 68.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = familyLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = cardTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = DisplayFontFamily,
                        fontSize = 19.sp,
                        lineHeight = 24.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (customTitle != null && !customTitle.equals(baseTitle, ignoreCase = true)) {
                    Text(
                        text = baseTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (reasonBadge != null) {
                    Text(
                        text = reasonBadge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (card.matchedAlias != null) {
                    Text(
                        text = GameplayLocalization.ui("alsoKnownAsFormat", activeLocale.code, card.matchedAlias),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = cardSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Wraps to a second line on narrow cards so no pill is cut off.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    MetadataPill(text = playerSpan, icon = AppIcons.Groups)
                    MetadataPill(
                        text = GameplayLocalization.shortDuration(card.preset.estimatedDuration, activeLocale.code),
                        icon = AppIcons.Schedule
                    )
                    MetadataPill(text = localizedDiff)
                    MetadataPill(
                        text = CatalogLocalizationRegistry.resolveFacetValue(
                            CatalogFacets.MIN_AGE, card.preset.suggestedMinAgeLabel, activeLocale.code
                        )
                    )
                }
            }

            if (showBalance) {
                val balance = remember(card.preset.id) { GameBalanceCatalog.baseProfile(card.preset) }
                BalanceMiniRadar(profile = balance, modifier = Modifier.size(40.dp), describe = true)
            }

            if (onToggleFavorite != null) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics {
                            stateDescription = if (card.isFavorite) "Saved to favorites" else "Not saved"
                        }
                ) {
                    Icon(
                        imageVector = if (card.isFavorite) Icons.Rounded.Star else AppIcons.StarBorder,
                        contentDescription = if (card.isFavorite) {
                            "Remove $cardTitle from saved games"
                        } else {
                            "Save $cardTitle to favorites"
                        },
                        tint = if (card.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Compact horizontal game card used in Favorites, Recently Played, and For Your Table rows on Play.
 */
@Composable
fun CompactGameCard(
    preset: PresetMetadata,
    isFavorite: Boolean,
    preferredSkin: RegionalSuitSkin,
    customGameNames: Map<String, String>,
    onSelect: () -> Unit,
    onToggleFavorite: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val activeLocale = LocalAppLocale.current
    val localizedPreset = remember(preset.id, activeLocale.code) {
        CatalogLocalizationRegistry.resolvePreset(preset.id, activeLocale.code)
    }
    val cardTitle = customGameNames[preset.id] ?: localizedPreset?.displayName ?: preset.displayName
    val localizedDiff = CatalogLocalizationRegistry.resolveFacetValue(
        CatalogFacets.DIFFICULTY, preset.difficultyLabel, activeLocale.code
    )
    val playerSpan = if (preset.minPlayers == preset.maxPlayers) {
        "${preset.minPlayers}"
    } else {
        "${preset.minPlayers}–${preset.maxPlayers}"
    }

    Surface(
        modifier = modifier
            .width(widthForTextScale(204.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = "Open $cardTitle",
                onClick = onSelect
            ),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DeckThumbnailView(
                deckSystemId = preset.defaultRuleset.deckSystemId,
                preferredSkin = preferredSkin,
                width = 40.dp,
                height = 56.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = cardTitle,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = DisplayFontFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (onToggleFavorite != null) {
                        // Its own labelled button, so tapping the star saves instead of opening the game.
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics {
                                    stateDescription = if (isFavorite) "Saved to favorites" else "Not saved"
                                }
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Star else AppIcons.StarBorder,
                                contentDescription = if (isFavorite) {
                                    "Remove $cardTitle from saved games"
                                } else {
                                    "Save $cardTitle to favorites"
                                },
                                tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "$playerSpan • ${GameplayLocalization.shortDuration(preset.estimatedDuration, activeLocale.code)} • $localizedDiff",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Full-height stepped ModalBottomSheet for the 3-Tap Game Night Picker (replaces the cramped AlertDialog).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameNightPickerSheet(
    registry: FamilyRegistry,
    favoritePresetIds: Set<String>,
    customGameNames: Map<String, String>,
    preferredSkin: RegionalSuitSkin,
    initialPlayerCount: Int = 4,
    onToggleFavorite: (String) -> Unit,
    onSelectPreset: (PresetMetadata, Ruleset, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val recommender = remember(registry) { GameNightRecommender(registry) }
    val familyDisplayNames = remember(registry, activeLocale.code) {
        registry.allFamilies().associate {
            it.familyId to GameplayLocalization.familyName(it.familyId, activeLocale.code, it.displayName)
        }
    }
    var pickerPlayers by remember(initialPlayerCount) { mutableStateOf(initialPlayerCount.coerceIn(2, 8)) }
    var pickerMaxMinutes by remember { mutableStateOf(30) }
    var pickerVibe by remember { mutableStateOf(GameNightVibe.FAMILY) }

    val recs = remember(pickerPlayers, pickerMaxMinutes, pickerVibe) {
        recommender.recommend(GameNightQuery(pickerPlayers, pickerMaxMinutes, pickerVibe), limit = 6)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "gn-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = strings.gameNightPicker,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.close)
                    }
                }
            }

            item(key = "gn-steps") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StepBadge(number = "1", label = strings.playersFilter, active = true)
                    StepBadge(number = "2", label = strings.durationFilter, active = true)
                    StepBadge(number = "3", label = pickerVibe.label, active = true)
                }
            }

            item(key = "gn-players") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "1. ${strings.playersFilter}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(2, 3, 4, 5, 6, 7, 8), key = { "gn-p-$it" }) { count ->
                            FilterChip(
                                selected = pickerPlayers == count,
                                onClick = { pickerPlayers = count },
                                label = { Text("$count") },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                }
            }

            item(key = "gn-time") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "2. ${strings.durationFilter}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val anyLabel = GameplayLocalization.ui("anyDuration", activeLocale.code)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            listOf(10 to "<10m", 20 to "≤20m", 30 to "≤30m", 60 to "≤60m", 120 to anyLabel),
                            key = { "gn-t-${it.first}" }
                        ) { (mins, lbl) ->
                            FilterChip(
                                selected = pickerMaxMinutes == mins,
                                onClick = { pickerMaxMinutes = mins },
                                label = { Text(lbl) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                }
            }

            item(key = "gn-vibe") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = GameplayLocalization.ui("vibeStepLabel", activeLocale.code),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(GameNightVibe.entries, key = { "gn-v-${it.name}" }) { vibe ->
                            FilterChip(
                                selected = pickerVibe == vibe,
                                onClick = { pickerVibe = vibe },
                                label = { Text(GameplayLocalization.vibeTitle(vibe.name, activeLocale.code, vibe.label)) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    Text(
                        text = GameplayLocalization.vibeSubtitle(pickerVibe.name, activeLocale.code, pickerVibe.subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item(key = "gn-divider") {
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                Text(
                    text = GameplayLocalization.ui("topPicksFormat", activeLocale.code, recs.size),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
            }

            if (recs.isEmpty()) {
                item(key = "gn-empty") {
                    Text(
                        text = GameplayLocalization.ui("noVibeMatch", activeLocale.code),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(recs, key = { "gn-rec-${it.preset.id}" }) { rec ->
                    val discoveryCard = PresetDiscoveryCard(
                        preset = rec.preset,
                        fairPlayMode = rec.preset.fairPlayForSeatCount(pickerPlayers),
                        isFavorite = rec.preset.id in favoritePresetIds
                    )
                    GamePresetCardV2(
                        card = discoveryCard,
                        familyLabel = familyDisplayNames[rec.preset.familyId] ?: rec.preset.familyId,
                        preferredSkin = preferredSkin,
                        customGameNames = customGameNames,
                        reasonBadge = rec.reason,
                        onSelect = {
                            onDismiss()
                            // The group's chosen player count carries into the lobby.
                            onSelectPreset(rec.preset, rec.preset.defaultRuleset, pickerPlayers)
                        },
                        onToggleFavorite = { onToggleFavorite(rec.preset.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StepBadge(number: String, label: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 10.sp
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Short game picker sheet launched from "Host table" or "Play vs AI" quick-action tiles.
 * Defaults to Favorites + Recently Played + popular classics, with an inline search field
 * and a shortcut to Browse all games.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickStartGamePickerSheet(
    targetMode: PlayMode,
    registry: FamilyRegistry,
    favoritePresetIds: Set<String>,
    recentPresetIds: List<String>,
    customGameNames: Map<String, String>,
    preferredSkin: RegionalSuitSkin,
    onSelectPreset: (PresetMetadata, Ruleset, PlayMode) -> Unit,
    onBrowseAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val browser = remember(registry) { CatalogBrowser(registry) }
    val totalCatalogCount = remember(registry) { registry.allPresets().size }
    val familyDisplayNames = remember(registry, activeLocale.code) {
        registry.allFamilies().associate {
            it.familyId to GameplayLocalization.familyName(it.familyId, activeLocale.code, it.displayName)
        }
    }
    var query by remember { mutableStateOf("") }

    val sheetTitle = if (targetMode == PlayMode.SOLO_AI) strings.chooseGameVsAi else strings.chooseGameToHost

    val results = remember(query, favoritePresetIds, recentPresetIds, activeLocale.code, customGameNames) {
        val raw = browser.browse(
            filter = CatalogFilter(
                query = query,
                localeTag = activeLocale.code,
                customNamesByPreset = customGameNames
            ),
            favoritePresetIds = favoritePresetIds
        )
        CatalogSorting.sort(
            cards = raw,
            sortOrder = CatalogSortOrder.POPULAR,
            recentPresetIds = recentPresetIds,
            customGameNames = customGameNames,
            localeCode = activeLocale.code
        ).take(if (query.isBlank()) 12 else 24)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "qs-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = sheetTitle,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() }
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.close)
                    }
                }
            }

            item(key = "qs-search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(GameplayLocalization.formatPattern(strings.searchPlaceholder, activeLocale.code, totalCatalogCount))
                    },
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
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            items(results, key = { "qs-${it.preset.id}" }) { card ->
                GamePresetCardV2(
                    card = card,
                    familyLabel = familyDisplayNames[card.preset.familyId] ?: card.preset.familyId,
                    preferredSkin = preferredSkin,
                    customGameNames = customGameNames,
                    onSelect = {
                        onDismiss()
                        onSelectPreset(card.preset, card.preset.defaultRuleset, targetMode)
                    }
                )
            }

            item(key = "qs-browse-all") {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onBrowseAll()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(GameplayLocalization.formatPattern(strings.seeAllFormat, activeLocale.code, totalCatalogCount))
                }
            }
        }
    }
}
