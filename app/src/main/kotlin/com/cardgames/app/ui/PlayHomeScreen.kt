package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cardgames.app.ui.theme.DisplayFontFamily
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.*
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset
import com.cardgames.core.storage.PausedMatchSnapshot

/**
 * Redesigned Play (Home) screen focused on immediate tabletop actions:
 * Resume hero carousel (or First-Launch tutorial hero), 4-tile Quick-Action grid,
 * Lobby-aware "For your table" row, Game Families with procedural card art,
 * Favorites, Recently Played, and a bottom Surprise Me card.
 */
@Composable
fun PlayHomeScreen(
    registry: FamilyRegistry,
    profile: PlayerProfile,
    favoritePresetIds: Set<String>,
    pausedMatches: List<PausedMatchSnapshot>,
    recentPresetIds: List<String>,
    customGameNames: Map<String, String>,
    currentLobbySeatCount: Int?,
    hasActiveNotification: Boolean,
    preferredSkin: RegionalSuitSkin,
    isExpandedWidth: Boolean,
    onResumePausedMatch: (PausedMatchSnapshot) -> Unit,
    onDeletePausedMatch: (String) -> Unit,
    onOpenHostPicker: () -> Unit,
    onOpenJoinLobby: () -> Unit,
    onOpenAiPicker: () -> Unit,
    onOpenGameNightPicker: () -> Unit,
    onSurpriseMe: () -> Unit,
    onOpenBrowseFamily: (String?) -> Unit,
    onOpenBrowseForLobby: () -> Unit,
    onOpenProfileTab: () -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onSelectPreset: (PresetMetadata, Ruleset) -> Unit,
    onOpenTutorial: (PresetMetadata, Ruleset) -> Unit,
    onOpenGlossary: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    pausedMatchRestoreError: String? = null,
    onDismissPausedMatchRestoreError: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    var confirmDeleteMatch by remember { mutableStateOf<PausedMatchSnapshot?>(null) }

    val sortedPaused = remember(pausedMatches) {
        pausedMatches.sortedWith(
            compareByDescending<PausedMatchSnapshot> {
                it.playMode != PlayMode.SOLO_AI || it.seats.count { s -> !s.isAi } > 1
            }.thenByDescending { it.savedAtEpochMs }
        )
    }

    val families = remember(registry) { registry.allFamilies() }
    val totalCatalogCount = remember(registry) { registry.allPresets().size }

    val favoritePresets = remember(registry, favoritePresetIds) {
        favoritePresetIds.mapNotNull { registry.getPreset(it) }
    }

    val recentPresets = remember(registry, recentPresetIds, pausedMatches) {
        val pausedIds = pausedMatches.mapTo(hashSetOf()) { it.presetId }
        recentPresetIds
            .filterNot { it in pausedIds }
            .mapNotNull { registry.getPreset(it) }
            .take(8)
    }

    val lobbyFitsPresets = remember(registry, currentLobbySeatCount) {
        val seats = currentLobbySeatCount ?: return@remember emptyList()
        registry.allPresets()
            .filter { it.supportsSeatCount(seats) }
            .sortedByDescending { seats in it.recommendedPlayers }
            .take(8)
    }

    val starterTutorialPreset = remember(registry) {
        registry.getPreset("hearts")
            ?: registry.getPreset("crazy-eights")
            ?: registry.allPresets().firstOrNull { it.difficultyLevel == DifficultyLevel.EASY }
            ?: registry.allPresets().first()
    }

    val isFirstLaunch = sortedPaused.isEmpty() && recentPresetIds.isEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        // Slim editorial top bar: serif wordmark + circular avatar button
        PlayTopBar(
            appTitle = strings.appTitle,
            profileName = profile.displayName,
            hasActiveNotification = hasActiveNotification,
            onOpenProfileTab = onOpenProfileTab
        )

        if (isExpandedWidth) {
            // Tablet / landscape 2-column layout
            TwoPaneRow(
                modifier = Modifier.padding(horizontal = 20.dp),
                first = { paneModifier ->
                LazyColumn(
                    modifier = paneModifier,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item(key = "greeting") {
                        GreetingRow(
                            profileName = profile.displayName,
                            showFirstLaunchLanguageShortcut = isFirstLaunch,
                            activeLocaleLabel = activeLocale.nativeLabel,
                            onOpenLanguagePicker = onOpenLanguagePicker
                        )
                    }
                    if (pausedMatchRestoreError != null) {
                        item(key = "restore-error") {
                            PausedMatchRestoreErrorBanner(
                                message = pausedMatchRestoreError,
                                onDismiss = onDismissPausedMatchRestoreError
                            )
                        }
                    }
                    item(key = "hero") {
                        if (sortedPaused.isNotEmpty()) {
                            ContinueHeroCarousel(
                                pausedMatches = sortedPaused,
                                registry = registry,
                                customGameNames = customGameNames,
                                preferredSkin = preferredSkin,
                                onResume = onResumePausedMatch,
                                onRequestDelete = { confirmDeleteMatch = it }
                            )
                        } else {
                            FirstLaunchTutorialHero(
                                starterPreset = starterTutorialPreset,
                                preferredSkin = preferredSkin,
                                onStartTutorial = {
                                    onOpenTutorial(starterTutorialPreset, starterTutorialPreset.defaultRuleset)
                                }
                            )
                        }
                    }
                    item(key = "quick-actions") {
                        QuickActionGrid(
                            onHostTable = onOpenHostPicker,
                            onJoinCode = onOpenJoinLobby,
                            onPlayVsAi = onOpenAiPicker,
                            onGameNightPicker = onOpenGameNightPicker
                        )
                    }
                    item(key = "surprise-me") {
                        SurpriseMeCard(onClick = onSurpriseMe)
                    }
                    item(key = "glossary-shortcut") {
                        GlossaryShortcutCard(onClick = onOpenGlossary)
                    }
                }
                },
                second = { paneModifier ->
                LazyColumn(
                    modifier = paneModifier,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    if (currentLobbySeatCount != null && lobbyFitsPresets.isNotEmpty()) {
                        item(key = "for-your-table") {
                            HorizontalPresetSection(
                                title = "${strings.forYourTable} ($currentLobbySeatCount)",
                                actionLabel = GameplayLocalization.formatPattern(strings.seeAllFormat, activeLocale.code, lobbyFitsPresets.size),
                                onAction = onOpenBrowseForLobby,
                                presets = lobbyFitsPresets,
                                favoritePresetIds = favoritePresetIds,
                                preferredSkin = preferredSkin,
                                customGameNames = customGameNames,
                                onSelectPreset = onSelectPreset,
                                onToggleFavorite = onToggleFavorite
                            )
                        }
                    }
                    item(key = "families") {
                        GameFamiliesSection(
                            families = families,
                            totalCatalogCount = totalCatalogCount,
                            preferredSkin = preferredSkin,
                            onSeeAll = { onOpenBrowseFamily(null) },
                            onSelectFamily = { onOpenBrowseFamily(it) },
                            asGrid = true
                        )
                    }
                    if (favoritePresets.isNotEmpty()) {
                        item(key = "favorites") {
                            HorizontalPresetSection(
                                title = strings.yourFavorites,
                                actionLabel = null,
                                onAction = null,
                                presets = favoritePresets,
                                favoritePresetIds = favoritePresetIds,
                                preferredSkin = preferredSkin,
                                customGameNames = customGameNames,
                                onSelectPreset = onSelectPreset,
                                onToggleFavorite = onToggleFavorite
                            )
                        }
                    }
                    if (recentPresets.isNotEmpty()) {
                        item(key = "recent") {
                            HorizontalPresetSection(
                                title = strings.recentlyPlayed,
                                actionLabel = null,
                                onAction = null,
                                presets = recentPresets,
                                favoritePresetIds = favoritePresetIds,
                                preferredSkin = preferredSkin,
                                customGameNames = customGameNames,
                                onSelectPreset = onSelectPreset,
                                onToggleFavorite = onToggleFavorite
                            )
                        }
                    }
                }
                }
            )
        } else {
            // Compact phone single-column layout
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                item(key = "greeting") {
                    GreetingRow(
                        profileName = profile.displayName,
                        showFirstLaunchLanguageShortcut = isFirstLaunch,
                        activeLocaleLabel = activeLocale.nativeLabel,
                        onOpenLanguagePicker = onOpenLanguagePicker
                    )
                }

                if (pausedMatchRestoreError != null) {
                    item(key = "restore-error") {
                        PausedMatchRestoreErrorBanner(
                            message = pausedMatchRestoreError,
                            onDismiss = onDismissPausedMatchRestoreError
                        )
                    }
                }

                item(key = "hero") {
                    if (sortedPaused.isNotEmpty()) {
                        ContinueHeroCarousel(
                            pausedMatches = sortedPaused,
                            registry = registry,
                            customGameNames = customGameNames,
                            preferredSkin = preferredSkin,
                            onResume = onResumePausedMatch,
                            onRequestDelete = { confirmDeleteMatch = it }
                        )
                    } else {
                        FirstLaunchTutorialHero(
                            starterPreset = starterTutorialPreset,
                            preferredSkin = preferredSkin,
                            onStartTutorial = {
                                onOpenTutorial(starterTutorialPreset, starterTutorialPreset.defaultRuleset)
                            }
                        )
                    }
                }

                item(key = "quick-actions") {
                    QuickActionGrid(
                        onHostTable = onOpenHostPicker,
                        onJoinCode = onOpenJoinLobby,
                        onPlayVsAi = onOpenAiPicker,
                        onGameNightPicker = onOpenGameNightPicker
                    )
                }

                if (currentLobbySeatCount != null && lobbyFitsPresets.isNotEmpty()) {
                    item(key = "for-your-table") {
                        HorizontalPresetSection(
                            title = "${strings.forYourTable} ($currentLobbySeatCount)",
                            actionLabel = GameplayLocalization.formatPattern(strings.seeAllFormat, activeLocale.code, lobbyFitsPresets.size),
                            onAction = onOpenBrowseForLobby,
                            presets = lobbyFitsPresets,
                            favoritePresetIds = favoritePresetIds,
                            preferredSkin = preferredSkin,
                            customGameNames = customGameNames,
                            onSelectPreset = onSelectPreset,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }

                item(key = "families") {
                    GameFamiliesSection(
                        families = families,
                        totalCatalogCount = totalCatalogCount,
                        preferredSkin = preferredSkin,
                        onSeeAll = { onOpenBrowseFamily(null) },
                        onSelectFamily = { onOpenBrowseFamily(it) }
                    )
                }

                if (favoritePresets.isNotEmpty()) {
                    item(key = "favorites") {
                        HorizontalPresetSection(
                            title = strings.yourFavorites,
                            actionLabel = null,
                            onAction = null,
                            presets = favoritePresets,
                            favoritePresetIds = favoritePresetIds,
                            preferredSkin = preferredSkin,
                            customGameNames = customGameNames,
                            onSelectPreset = onSelectPreset,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }

                if (recentPresets.isNotEmpty()) {
                    item(key = "recent") {
                        HorizontalPresetSection(
                            title = strings.recentlyPlayed,
                            actionLabel = null,
                            onAction = null,
                            presets = recentPresets,
                            favoritePresetIds = favoritePresetIds,
                            preferredSkin = preferredSkin,
                            customGameNames = customGameNames,
                            onSelectPreset = onSelectPreset,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }

                item(key = "surprise-me") {
                    SurpriseMeCard(onClick = onSurpriseMe)
                }
                item(key = "glossary-shortcut") {
                    GlossaryShortcutCard(onClick = onOpenGlossary)
                }
            }
        }
    }

    confirmDeleteMatch?.let { toDelete ->
        val delTitle = customGameNames[toDelete.presetId]
            ?: CatalogLocalizationRegistry.resolvePreset(toDelete.presetId, activeLocale.code)?.displayName
            ?: registry.getPreset(toDelete.presetId)?.displayName
            ?: toDelete.presetId
        AlertDialog(
            modifier = Modifier.keyboardFocusRing(),
            onDismissRequest = { confirmDeleteMatch = null },
            title = { Text(GameplayLocalization.ui("removeUnfinishedTitle", activeLocale.code)) },
            text = {
                Text(GameplayLocalization.ui("removeUnfinishedBodyFormat", activeLocale.code, delTitle, toDelete.dealNumber))
            },
            confirmButton = {
                Button(onClick = {
                    onDeletePausedMatch(toDelete.matchId)
                    confirmDeleteMatch = null
                }) { Text(GameplayLocalization.ui("remove", activeLocale.code)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteMatch = null }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun PlayTopBar(
    appTitle: String,
    profileName: String,
    hasActiveNotification: Boolean,
    onOpenProfileTab: () -> Unit
) {
    val strings = LocalAppStrings.current
    val windowLayout = LocalWindowLayout.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // Lines up with the width-capped columns below on very wide screens.
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = windowLayout.readableContentWidth + 40.dp)
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = appTitle,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = DisplayFontFamily,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "${strings.navProfile}: $profileName",
                    onClick = onOpenProfileTab
                ),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = cardBorderStroke()
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = "${strings.navProfile}: $profileName",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            if (hasActiveNotification) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 5.dp, end = 5.dp)
                        .size(10.dp)
                        .background(MaterialTheme.colorScheme.tertiary, CircleShape)
                )
            }
        }
    }
}

@Composable
private fun GreetingRow(
    profileName: String,
    showFirstLaunchLanguageShortcut: Boolean,
    activeLocaleLabel: String,
    onOpenLanguagePicker: () -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = GameplayLocalization.formatPattern(strings.welcomeBackFormat, activeLocale.code, profileName),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (showFirstLaunchLanguageShortcut) {
            AssistChip(
                onClick = onOpenLanguagePicker,
                leadingIcon = {
                    Icon(
                        imageVector = AppIcons.Language,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(activeLocaleLabel) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            )
        }
    }
}

@Composable
private fun PausedMatchRestoreErrorBanner(
    message: String,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(
                    text = strings.close,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ContinueHeroCarousel(
    pausedMatches: List<PausedMatchSnapshot>,
    registry: FamilyRegistry,
    customGameNames: Map<String, String>,
    preferredSkin: RegionalSuitSkin,
    onResume: (PausedMatchSnapshot) -> Unit,
    onRequestDelete: (PausedMatchSnapshot) -> Unit
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val pagerState = rememberPagerState(pageCount = { pausedMatches.size })

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            contentPadding = if (pausedMatches.size > 1) PaddingValues(end = 18.dp) else PaddingValues(0.dp),
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val paused = pausedMatches[page]
            val preset = registry.getPreset(paused.presetId)
            val baseTitle = preset?.let {
                CatalogLocalizationRegistry.resolvePreset(it.id, activeLocale.code)?.displayName ?: it.displayName
            } ?: paused.presetId
            val title = customGameNames[paused.presetId] ?: baseTitle
            val humanSeats = paused.seats.count { !it.isAi }
            val isMultiplayer = paused.playMode != PlayMode.SOLO_AI || humanSeats > 1
            val deckSystemId = preset?.defaultRuleset?.deckSystemId ?: DeckSystemIds.FRENCH_52
            var menuExpanded by remember { mutableStateOf(false) }

            val feltGradient = Brush.linearGradient(
                colors = if (isMultiplayer) {
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.secondaryContainer
                    )
                } else {
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainer
                    )
                }
            )
            val contentColor = if (isMultiplayer) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }

            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                border = cardBorderStroke(emphasized = isMultiplayer),
                shadowElevation = 3.dp,
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .background(feltGradient)
                        .padding(18.dp)
                ) {
                    // Top-right overflow menu (replaces tiny 40dp close button)
                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Options for $title",
                                tint = contentColor.copy(alpha = 0.85f)
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(GameplayLocalization.ui("removeUnfinishedOption", activeLocale.code)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Delete, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRequestDelete(paused)
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = strings.continuePlaying,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = DisplayFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = contentColor.copy(alpha = 0.90f),
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = if (isMultiplayer) {
                                    GameplayLocalization.ui("yourTurnMultiplayer", activeLocale.code)
                                } else {
                                    GameplayLocalization.ui("soloTable", activeLocale.code)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = contentColor.copy(alpha = 0.92f)
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isMultiplayer) {
                                    GameplayLocalization.ui("dealPlayersFormat", activeLocale.code, paused.dealNumber, paused.seats.size)
                                } else {
                                    GameplayLocalization.ui("dealSeatsFormat", activeLocale.code, paused.dealNumber, paused.seats.size)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = contentColor.copy(alpha = 0.82f)
                            )
                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = { onResume(paused) },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.resume,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        DeckArtworkFan(
                            deckSystemId = deckSystemId,
                            preferredSkin = preferredSkin,
                            cardWidth = 58.dp,
                            cardHeight = 82.dp,
                            modifier = Modifier.padding(top = 20.dp, end = 4.dp)
                        )
                    }
                }
            }
        }

        if (pausedMatches.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(pausedMatches.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(if (selected) 8.dp else 6.dp)
                            .background(
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun FirstLaunchTutorialHero(
    starterPreset: PresetMetadata,
    preferredSkin: RegionalSuitSkin,
    onStartTutorial: () -> Unit
) {
    val strings = LocalAppStrings.current
    val feltGradient = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.secondaryContainer
        )
    )
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        border = cardBorderStroke(emphasized = true),
        shadowElevation = 3.dp,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .background(feltGradient)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = strings.learnFirstGameTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 23.sp, lineHeight = 30.sp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = strings.learnFirstGameSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.86f)
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onStartTutorial,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.School,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.startTutorial,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            DeckArtworkFan(
                deckSystemId = starterPreset.defaultRuleset.deckSystemId,
                preferredSkin = preferredSkin,
                cardWidth = 54.dp,
                cardHeight = 76.dp
            )
        }
    }
}

@Composable
private fun QuickActionGrid(
    onHostTable: () -> Unit,
    onJoinCode: () -> Unit,
    onPlayVsAi: () -> Unit,
    onGameNightPicker: () -> Unit
) {
    val strings = LocalAppStrings.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        QuickActionTile(
            label = strings.hostTable,
            icon = AppIcons.Groups,
            accentContainer = MaterialTheme.colorScheme.primaryContainer,
            accentContent = MaterialTheme.colorScheme.onPrimaryContainer,
            onClick = onHostTable,
            modifier = Modifier.weight(1f)
        )
        QuickActionTile(
            label = strings.joinCode,
            icon = AppIcons.Link,
            accentContainer = MaterialTheme.colorScheme.primaryContainer,
            accentContent = MaterialTheme.colorScheme.onPrimaryContainer,
            onClick = onJoinCode,
            modifier = Modifier.weight(1f)
        )
        QuickActionTile(
            label = strings.playVsAi,
            icon = AppIcons.SmartToy,
            accentContainer = MaterialTheme.colorScheme.secondaryContainer,
            accentContent = MaterialTheme.colorScheme.onSecondaryContainer,
            onClick = onPlayVsAi,
            modifier = Modifier.weight(1f)
        )
        QuickActionTile(
            label = strings.gameNightPicker,
            icon = AppIcons.AutoAwesome,
            accentContainer = MaterialTheme.colorScheme.tertiaryContainer,
            accentContent = MaterialTheme.colorScheme.onTertiaryContainer,
            onClick = onGameNightPicker,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    accentContainer: Color,
    accentContent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 96.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(accentContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentContent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GameFamiliesSection(
    families: List<GameFamilyEngine>,
    totalCatalogCount: Int,
    preferredSkin: RegionalSuitSkin,
    onSeeAll: () -> Unit,
    onSelectFamily: (String) -> Unit,
    asGrid: Boolean = false
) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.gameFamilies,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() }
            )
            TextButton(
                onClick = onSeeAll,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(GameplayLocalization.formatPattern(strings.seeAllFormat, activeLocale.code, totalCatalogCount))
            }
        }

        if (asGrid) {
            // Wide screens: every family visible at once, in as many columns as fit.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val tileWidth = widthForTextScale(150.dp)
                // One column when large text leaves no room for two tiles; up to six when there's space.
                val columns = ((maxWidth + 10.dp) / (tileWidth + 10.dp)).toInt().coerceIn(1, 6)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    families.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { family ->
                                FamilyTile(family, preferredSkin, onSelectFamily, Modifier.weight(1f))
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(families, key = { "fam-hub-${it.familyId}" }) { family ->
                    FamilyTile(family, preferredSkin, onSelectFamily, Modifier.width(widthForTextScale(138.dp)))
                }
            }
        }
    }
}

@Composable
private fun HorizontalPresetSection(
    title: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    presets: List<PresetMetadata>,
    favoritePresetIds: Set<String>,
    preferredSkin: RegionalSuitSkin,
    customGameNames: Map<String, String>,
    onSelectPreset: (PresetMetadata, Ruleset) -> Unit,
    onToggleFavorite: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() }
            )
            if (actionLabel != null && onAction != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(presets, key = { "strip-${title}-${it.id}" }) { preset ->
                CompactGameCard(
                    preset = preset,
                    isFavorite = preset.id in favoritePresetIds,
                    preferredSkin = preferredSkin,
                    customGameNames = customGameNames,
                    onSelect = { onSelectPreset(preset, preset.defaultRuleset) },
                    onToggleFavorite = { onToggleFavorite(preset.id) }
                )
            }
        }
    }
}

@Composable
private fun SurpriseMeCard(onClick: () -> Unit) {
    val strings = LocalAppStrings.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.Shuffle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.surpriseMe,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.surpriseMeSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GlossaryShortcutCard(onClick: () -> Unit) {
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.cardGameGlossary,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = GameplayLocalization.ui("glossaryCardSubtitleFormat", activeLocale.code, CardGameGlossary.entries.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FamilyTile(
    family: GameFamilyEngine,
    preferredSkin: RegionalSuitSkin,
    onSelectFamily: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeLocale = LocalAppLocale.current
    val sampleDeck = remember(family.familyId) {
        family.presets.firstOrNull()?.defaultRuleset?.deckSystemId ?: DeckSystemIds.FRENCH_52
    }
    val familyTitle = GameplayLocalization.familyName(family.familyId, activeLocale.code, family.displayName)
    Surface(
        modifier = modifier
            .clickable(
                role = Role.Button,
                onClickLabel = "$familyTitle (${family.presets.size})",
                onClick = { onSelectFamily(family.familyId) }
            ),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = cardBorderStroke()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(86.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                MaterialTheme.colorScheme.surfaceContainer
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                DeckArtworkFan(
                    deckSystemId = sampleDeck,
                    preferredSkin = preferredSkin,
                    cardWidth = 42.dp,
                    cardHeight = 60.dp
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = familyTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${family.presets.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
