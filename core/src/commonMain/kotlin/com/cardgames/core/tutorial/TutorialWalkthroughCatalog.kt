package com.cardgames.core.tutorial

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import kotlin.random.Random

internal data class PresetTutorialBlueprint(
    val setupDetail: String,
    val turnExample: String,
    val signatureRuleTitle: String,
    val signatureRuleDetail: String,
    val signatureExample: String,
    val scoringExample: String,
    val strategyTip: String,
    val commonMistakes: List<String>,
    val estimatedMinutes: Int = 3
)

/**
 * Generates tailored 5-step interactive tutorial walkthroughs for all Curated Presets.
 */
object GameTutorialCatalog {
    private val blueprints: Map<String, PresetTutorialBlueprint> by lazy {
        buildMap {
            putAll(trickTakingTutorialBlueprints())
            putAll(pokerSheddingRummyTutorialBlueprints())
            putAll(fishingReflexSocialMemoryLayoutCompendiumTutorialBlueprints())
            putAll(moreGamesTutorialBlueprints())
        }
    }

    fun registeredPresetIds(): Set<String> = blueprints.keys

    internal fun setupDetailFor(preset: PresetMetadata): String =
        (blueprints[preset.id] ?: fallbackBlueprint(preset)).setupDetail

    fun recommendedOverlayFor(preset: PresetMetadata): LearnerOverlayConfig {
        val deckId = preset.defaultRuleset.deckSystemId
        val isHanafuda = deckId == DeckSystemIds.HANAFUDA_48
        val hasPointDeck = deckId in setOf(
            DeckSystemIds.LATIN_40, DeckSystemIds.TAROT_78, DeckSystemIds.TAROCK_54,
            DeckSystemIds.SWISS_36, DeckSystemIds.KABUFUDA_40, DeckSystemIds.FOUR_SUIT_ROOK_57
        )
        val isTrick = preset.familyId == TrickTakingEngine.FAMILY_ID || preset.familyId == CompendiumEngine.FAMILY_ID
        val isPoker = preset.familyId == PokerVyingEngine.FAMILY_ID
        return LearnerOverlayConfig(
            showCardPointValues = hasPointDeck || isTrick,
            showHanafudaMonthAndTier = isHanafuda,
            showTrumpAndRankBadges = isTrick || preset.familyId == SheddingClimbingEngine.FAMILY_ID,
            showHandRankHelper = isPoker || preset.familyId == RummyMeldingEngine.FAMILY_ID
        )
    }

    fun forPreset(preset: PresetMetadata, localeTag: String = "en"): GameTutorialWalkthrough {
        val bp = blueprints[preset.id] ?: fallbackBlueprint(preset)
        val deck = DeckSystems.get(preset.defaultRuleset.deckSystemId)
        val recSeats = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
        val fairPlay = preset.fairPlayForSeatCount(recSeats)
        val difficulty = preset.difficultyLabel
        val localized = if (localeTag.isNotBlank() && !localeTag.equals("en", ignoreCase = true)) {
            com.cardgames.core.catalog.CatalogLocalizationRegistry.resolvePreset(preset.id, localeTag)
        } else null
        val displayName = localized?.displayName?.takeIf { it.isNotBlank() } ?: preset.displayName
        val localizedTitles = localized?.tutorialStepTitles.orEmpty()
        val localizedSummary = localized?.summary?.takeIf { it.isNotBlank() }
        val localizedSetup = localized?.setupDetail?.takeIf { it.isNotBlank() } ?: bp.setupDetail
        val localizedTurnFlow = localized?.turnFlow?.takeIf { it.isNotBlank() } ?: preset.quickRules.turnFlow
        val localizedObjective = localized?.objective?.takeIf { it.isNotBlank() } ?: preset.quickRules.objective
        val localizedScoring = localized?.scoringSummary?.takeIf { it.isNotBlank() } ?: preset.quickRules.scoringSummary
        val deckOverview = "${deck.displayName} (${deck.singlePackSize} cards/pack) • " +
            "${preset.minPlayers}–${preset.maxPlayers} players (best with ${preset.recommendedPlayers.sorted().joinToString("/")}) • " +
            "${fairPlay.shortBadge}"

        val steps = listOf(
            TutorialStep(
                stepNumber = 1,
                title = localizedTitles.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "Deck & Table Setup",
                headline = localizedTitles.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { "$displayName — $it" }
                    ?: "How $displayName sets up before Turn 1",
                explanation = if (localizedSummary != null) {
                        "$localizedSummary\n\n$deckOverview.\n\n$localizedSetup"
                    } else {
                        "$deckOverview.\n\n$localizedSetup"
                    },
                exampleScenario = "Fair-Play Mode for $recSeats seats: ${fairPlay.title} — ${fairPlay.plainEnglishExplanation}",
                coachTip = "Learner Overlays can be toggled anytime to show card points, suit badges, or month tiers while you learn."
            ),
            TutorialStep(
                stepNumber = 2,
                title = localizedTitles.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Core Turn Flow",
                headline = localizedTitles.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "What you do on every turn",
                explanation = localizedTurnFlow,
                exampleScenario = bp.turnExample,
                coachTip = "Legal cards are automatically highlighted in your hand fan—tap a card to select it, then tap Play."
            ),
            TutorialStep(
                stepNumber = 3,
                title = localizedTitles.getOrNull(2)?.takeIf { it.isNotBlank() } ?: bp.signatureRuleTitle,
                headline = localizedTitles.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { "$displayName — $it" }
                    ?: "The signature rule that defines $displayName",
                explanation = if (localized != null && localized.funFact.isNotBlank()) {
                    "${bp.signatureRuleDetail}\n\n${localized.funFact}"
                } else {
                    bp.signatureRuleDetail
                },
                exampleScenario = bp.signatureExample,
                coachTip = "Watch for this rule first—mastering it separates casual players from strong regulars."
            ),
            TutorialStep(
                stepNumber = 4,
                title = localizedTitles.getOrNull(3)?.takeIf { it.isNotBlank() } ?: "Scoring & Winning",
                headline = localizedTitles.getOrNull(3)?.takeIf { it.isNotBlank() } ?: "How points add up and how you win",
                explanation = if (localized != null) {
                    "$localizedObjective\n\n$localizedScoring"
                } else {
                    "Goal: $localizedObjective\n\nScoring: $localizedScoring"
                },
                exampleScenario = bp.scoringExample,
                coachTip = "Open the Rules & History sheet anytime mid-Deal if you want a quick reminder of point values."
            ),
            TutorialStep(
                stepNumber = 5,
                title = localizedTitles.getOrNull(4)?.takeIf { it.isNotBlank() } ?: "Strategy & Live Practice",
                headline = localizedTitles.getOrNull(4)?.takeIf { it.isNotBlank() } ?: "Winning habits & mistakes to avoid",
                explanation = bp.strategyTip,
                exampleScenario = "Watch out for:\n" + bp.commonMistakes.joinToString("\n") { "• $it" },
                coachTip = "Ready to try it live? Launch a Guided Practice Deal against friendly Tier-2 AI with live move-by-move Coach Hints!",
                practicePrompt = "Tap 'Practice Live with Coach' to play a guided Deal of $displayName right now."
            )
        )

        return GameTutorialWalkthrough(
            presetId = preset.id,
            estimatedMinutes = bp.estimatedMinutes,
            difficultyLabel = difficulty,
            deckAndSetupOverview = deckOverview,
            steps = steps,
            commonMistakes = bp.commonMistakes,
            recommendedLearnerOverlay = recommendedOverlayFor(preset)
        )
    }

    private fun fallbackBlueprint(preset: PresetMetadata) = PresetTutorialBlueprint(
        setupDetail = "Deal cards evenly using ${DeckSystems.get(preset.defaultRuleset.deckSystemId).displayName} according to your active Ruleset.",
        turnExample = "On your turn, pick any highlighted legal card from your hand fan or tap one of the contextual table actions.",
        signatureRuleTitle = "House Rules & Customization",
        signatureRuleDetail = "Use the House-Rule Editor to tune deck rules, scoring targets, and wild cards, then share your Ruleset via an MCG1 code.",
        signatureExample = "Every connected player automatically syncs the exact same Ruleset before Deal #1 begins.",
        scoringExample = preset.quickRules.scoringSummary,
        strategyTip = "Track cards played to the table and pace your strongest cards for decisive late-Deal turns.",
        commonMistakes = listOf("Forgetting to check active House Rules before your first turn.")
    )
}

/**
 * Interactive tutorial walkthrough state machine + live Guided Practice Coach Hint generator.
 */
class TutorialSessionController(
    val preset: PresetMetadata,
    val localeTag: String = "en"
) {
    val walkthrough: GameTutorialWalkthrough = GameTutorialCatalog.forPreset(preset, localeTag)

    var currentStepIndex: Int = 0
        private set

    private val visited = mutableSetOf(0)

    val totalSteps: Int get() = walkthrough.steps.size
    val currentStep: TutorialStep get() = walkthrough.steps[currentStepIndex]
    val isFirstStep: Boolean get() = currentStepIndex == 0
    val isLastStep: Boolean get() = currentStepIndex == walkthrough.steps.lastIndex
    val progressFraction: Float get() = (currentStepIndex + 1).toFloat() / totalSteps.coerceAtLeast(1)
    val completedStepsCount: Int get() = visited.size

    fun nextStep(): Boolean {
        if (currentStepIndex >= walkthrough.steps.lastIndex) return false
        currentStepIndex++
        visited += currentStepIndex
        return true
    }

    fun previousStep(): Boolean {
        if (currentStepIndex <= 0) return false
        currentStepIndex--
        visited += currentStepIndex
        return true
    }

    fun jumpToStep(index: Int) {
        require(index in walkthrough.steps.indices) { "Step index $index out of range" }
        currentStepIndex = index
        visited += index
    }

    /**
     * Spawns a friendly Solo vs. Tier-2 AI [TableMatchController] for live coached practice.
     */
    fun createGuidedPracticeController(
        localDisplayName: String = "You",
        localPeerId: String = "local-learner",
        ruleset: Ruleset = preset.defaultRuleset,
        rng: Random = Random.Default
    ): TableMatchController {
        val seatCount = (preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers).coerceAtLeast(2)
        val botNames = com.cardgames.core.model.BotIdentityCatalog.generateBotNames(
            count = (seatCount - 1).coerceAtLeast(0),
            rng = rng
        )
        val cleanHuman = com.cardgames.core.model.BotIdentityCatalog.sanitizeHumanName(localDisplayName, "You")
        val seats = (0 until seatCount).map { idx ->
            if (idx == 0) Seat(0, localPeerId, cleanHuman, isAi = false)
            else Seat(idx, "coach-ai-$idx", botNames[idx - 1], isAi = true, aiDifficultyTier = 2, aiRunnerPeerId = localPeerId)
        }
        return TableMatchController(
            // Unique per practice so a second practice of the same preset never overwrites a paused one.
            matchId = "$PRACTICE_MATCH_PREFIX${preset.id}-${kotlin.uuid.Uuid.random().toString().take(8)}",
            preset = preset,
            ruleset = ruleset,
            playMode = PlayMode.SOLO_AI,
            seats = seats,
            rng = rng
        )
    }

    companion object {
        /** What the ids of practice games start with. */
        const val PRACTICE_MATCH_PREFIX = "tutorial-"
    }
}
