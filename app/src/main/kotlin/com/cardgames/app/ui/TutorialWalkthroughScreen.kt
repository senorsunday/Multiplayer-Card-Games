package com.cardgames.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.Ruleset
import com.cardgames.core.tutorial.TutorialSessionController

/**
 * Interactive 5-step Tutorial Walkthrough screen tailored for every Curated Preset,
 * with direct one-tap launch into a Guided Practice Deal with live AI Coach Hints
 * and recommended Learner Overlays (WCAG 2.2 AA/AAA accessible).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TutorialWalkthroughScreen(
    preset: PresetMetadata,
    ruleset: Ruleset,
    onBack: () -> Unit,
    /** Null when a practice game would take the place of a running one: the button is left out. */
    onStartGuidedPractice: ((PresetMetadata, Ruleset, LearnerOverlayConfig) -> Unit)?,
    /** Null when the lobby, or a game that came from it, is already open under this screen. */
    onOpenLobby: ((PresetMetadata, Ruleset) -> Unit)?
) {
    val uiLoc = LocalAppLocale.current.code
    val strings = LocalAppStrings.current
    val activeLocale = LocalAppLocale.current
    val loc = activeLocale.code
    val localizedPreset = remember(preset.id, loc) {
        CatalogLocalizationRegistry.resolvePreset(preset.id, loc)
    }
    val localizedPresetName = GameBuilder.gameName(preset, ruleset, activeLocale.code)
    // Another language, or lessons that the browser has only just fetched, rewrites the step that is open.
    var currentIndex by remember(preset.id) { mutableStateOf(0) }
    val session = remember(preset.id, loc, LocalCatalogRevision.current) {
        TutorialSessionController(preset, localeTag = loc).apply { jumpToStep(currentIndex) }
    }
    var visitedCount by remember(session) { mutableStateOf(session.completedStepsCount) }
    var showGlossary by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    val walkthrough = session.walkthrough
    val step = walkthrough.steps[currentIndex]
    val localizedStepTitles = localizedPreset?.tutorialStepTitles.orEmpty()
    val stepTitle = localizedStepTitles.getOrNull(currentIndex)?.takeIf { it.isNotBlank() } ?: step.title
    val localizedDifficulty = remember(walkthrough.difficultyLabel, loc) {
        CatalogLocalizationRegistry.resolveFacetValue(CatalogFacets.DIFFICULTY, walkthrough.difficultyLabel, loc)
    }
    val progress = (currentIndex + 1f) / walkthrough.steps.size.coerceAtLeast(1)

    val overlayLabels = remember(walkthrough.recommendedLearnerOverlay, loc) {
        buildList {
            val cfg = walkthrough.recommendedLearnerOverlay
            if (cfg.showCardPointValues) add(GameplayLocalization.settings("cardPointOverlay", loc))
            if (cfg.showHanafudaMonthAndTier) add(GameplayLocalization.settings("hanafudaOverlay", loc))
            if (cfg.showTrumpAndRankBadges) add(GameplayLocalization.app("trumpAndRankBadges", loc))
            if (cfg.showHandRankHelper) add(GameplayLocalization.settings("liveHandPreview", loc))
        }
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
                        text = "$localizedPresetName • ${strings.tutorial}",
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
                            contentDescription = GameplayLocalization.app("backToCatalog", uiLoc)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showHistory = true },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.HistoryEdu, contentDescription = strings.historyAndFacts)
                    }
                    TextButton(
                        onClick = { showGlossary = true },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(strings.glossary)
                    }
                }
            )
        }
    ) { padding ->
        if (showGlossary) {
            CardGlossaryDialog(onDismiss = { showGlossary = false })
        }
        if (showHistory) {
            GameHistoryAndFactsDialog(
                preset = preset,
                ruleset = ruleset,
                onOpenGlossary = { showGlossary = true },
                onDismiss = { showHistory = false }
            )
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
                // Progress & Quick Facts Header (polite live region announces step updates)
                item {
                    val stepHeader = GameplayLocalization.ui("tutorialStepOfFormat", loc, step.stepNumber, walkthrough.steps.size, localizedDifficulty)
                    SelectableText {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stepHeader,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = GameplayLocalization.ui("tutorialMinViewedFormat", loc, walkthrough.estimatedMinutes, visitedCount, walkthrough.steps.size),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .semantics {
                                        contentDescription = stepHeader
                                    }
                            )
                            Text(
                                text = walkthrough.deckAndSetupOverview,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Step Jump Strip
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(walkthrough.steps) { idx, s ->
                            val chipTitle = localizedStepTitles.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: s.title
                            FilterChip(
                                selected = idx == currentIndex,
                                onClick = {
                                    session.jumpToStep(idx)
                                    currentIndex = session.currentStepIndex
                                    visitedCount = session.completedStepsCount
                                },
                                label = { Text("${s.stepNumber}. $chipTitle") },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp).spokenAsToggle(idx == currentIndex)
                            )
                        }
                    }
                }

                // Active Step Content Card
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke(emphasized = true)
                    ) {
                        SelectableText {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = GameplayLocalization.ui("tutorialStepPrefixFormat", loc, step.stepNumber, stepTitle),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Text(
                                    text = step.headline,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = step.explanation,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                // Concrete Example Scenario
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    border = cardBorderStroke(),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.Lightbulb,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = if (currentIndex == walkthrough.steps.lastIndex) {
                                                    GameplayLocalization.ui("tutorialCommonMistakes", loc)
                                                } else {
                                                    GameplayLocalization.ui("tutorialExampleScenario", loc)
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                        Text(
                                            text = step.exampleScenario,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }

                                // Coach Tip
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    border = cardBorderStroke(),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.TipsAndUpdates,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = GameplayLocalization.ui("tutorialCoachTip", loc),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                        Text(
                                            text = step.coachTip,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }

                                step.practicePrompt?.let { prompt ->
                                    HorizontalDivider()
                                    Text(
                                        text = prompt,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // Step Back / Next Navigation Row (48dp+ touch targets)
                item {
                    val isFirst = currentIndex == 0
                    val isLast = currentIndex == walkthrough.steps.lastIndex
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (session.previousStep()) {
                                    currentIndex = session.currentStepIndex
                                    visitedCount = session.completedStepsCount
                                }
                            },
                            enabled = !isFirst,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(GameplayLocalization.ui("tutorialPrevStep", loc))
                        }
                        Button(
                            onClick = {
                                if (session.nextStep()) {
                                    currentIndex = session.currentStepIndex
                                    visitedCount = session.completedStepsCount
                                } else if (onStartGuidedPractice != null) {
                                    onStartGuidedPractice(preset, ruleset, walkthrough.recommendedLearnerOverlay)
                                } else {
                                    onBack()
                                }
                            },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp)
                        ) {
                            Text(
                                if (isLast && onStartGuidedPractice == null) strings.close
                                else if (isLast) GameplayLocalization.ui("tutorialStartPractice", loc)
                                else GameplayLocalization.ui("tutorialNextStep", loc)
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = if (isLast && onStartGuidedPractice == null) Icons.Rounded.Close else if (isLast) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Recommended Learner Overlays & Direct Launch Actions
                if (onStartGuidedPractice != null || onOpenLobby != null) item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = cardBorderStroke()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (onStartGuidedPractice != null) SectionHeading(text = GameplayLocalization.ui("tutorialStartPractice", loc))
                            if (overlayLabels.isNotEmpty()) {
                                SelectableText {
                                    Text(
                                        text = overlayLabels.joinToString(" • "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (onStartGuidedPractice != null) Button(
                                onClick = {
                                    onStartGuidedPractice(preset, ruleset, walkthrough.recommendedLearnerOverlay)
                                },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${GameplayLocalization.ui("tutorialStartPractice", loc)} (${strings.playVsAi})")
                            }
                            if (onOpenLobby != null) OutlinedButton(
                                onClick = { onOpenLobby(preset, ruleset) },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(AppIcons.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${strings.lobby} & ${strings.houseRules}")
                            }
                        }
                    }
                }
            }
        }
    }
}
