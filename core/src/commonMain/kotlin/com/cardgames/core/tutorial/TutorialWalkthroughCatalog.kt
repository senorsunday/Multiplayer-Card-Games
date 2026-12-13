package com.cardgames.core.tutorial

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.BlackjackTableSubEngine
import com.cardgames.core.engine.TableEngine
import com.cardgames.core.engine.TableEngineRouting
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TablePhase
import com.cardgames.core.engine.TableUiSnapshot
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
 * Generates tailored 5-step interactive tutorial walkthroughs for all 145 Curated Presets.
 */
object GameTutorialCatalog {
    private val blueprints: Map<String, PresetTutorialBlueprint> by lazy {
        buildMap {
            putAll(trickTakingTutorialBlueprints())
            putAll(pokerSheddingRummyTutorialBlueprints())
            putAll(fishingReflexSocialMemoryLayoutCompendiumTutorialBlueprints())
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
        // A stand-in preset practises on a related game's engine: say so up front so the steps below
        // (which describe the native game) aren't mistaken for the practice table's controls.
        val practiceNotice = com.cardgames.core.catalog.RulesFidelityCatalog.notice(preset.id, localeTag.ifBlank { "en" }) { targetId ->
            com.cardgames.core.catalog.CatalogLocalizationRegistry.resolvePreset(targetId, localeTag.ifBlank { "en" })?.displayName ?: targetId
        }
        val deckOverview = "${deck.displayName} (${deck.singlePackSize} cards/pack) • " +
            "${preset.minPlayers}–${preset.maxPlayers} players (best with ${preset.recommendedPlayers.sorted().joinToString("/")}) • " +
            "${fairPlay.shortBadge}"

        val steps = listOf(
            TutorialStep(
                stepNumber = 1,
                title = localizedTitles.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "Deck & Table Setup",
                headline = localizedTitles.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { "$displayName — $it" }
                    ?: "How $displayName sets up before Turn 1",
                explanation = (practiceNotice?.let { "$it\n\n" } ?: "") +
                    if (localizedSummary != null) {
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
            // For a stand-in, the rule steps describe the native game for reference; every later step repeats
            // which game the practice table (and the guided deal) actually plays like.
            steps = if (practiceNotice == null) steps else steps.map { st ->
                if (st.stepNumber == 1) st else st.copy(
                    coachTip = "$practiceNotice\n\n${st.coachTip}",
                    practicePrompt = st.practicePrompt?.let { "$it\n$practiceNotice" }
                )
            },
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
            matchId = "tutorial-${preset.id}-${kotlin.uuid.Uuid.random().toString().take(8)}",
            preset = preset,
            ruleset = ruleset,
            playMode = PlayMode.SOLO_AI,
            seats = seats,
            rng = rng
        )
    }

    companion object {
        /** True when playing [card] captures at least one card from [pool] under the active preset's capture rule. */
        private fun capturesFromPool(card: Card, pool: List<Card>, ruleset: Ruleset): Boolean {
            if (pool.isEmpty()) return false
            if (ruleset.deckSystemId == DeckSystemIds.HANAFUDA_48) return pool.any { it.rank == card.rank }
            val presetId = ruleset.presetId
            val targetSum = ruleset.intRule("captureTargetSum", 0)
            return when {
                presetId == "pisti" -> FishingEngine.evaluatePistiCapture(card, pool) > 0
                presetId == "basra" && FishingEngine.isBasraUniversalSweeper(card) -> true
                ruleset.boolRule("aceSweepsTable", false) && (card.rank == 1 || card.rank == 14) -> true
                presetId == "ronda" -> pool.any { it.rank == card.rank }
                presetId == "escoba" || targetSum == 15 -> FishingEngine.findEscobaSum15Captures(card, pool).isNotEmpty()
                presetId == "pasur" || targetSum == 11 -> FishingEngine.findPasurCaptures(card, pool).isNotEmpty()
                else -> FishingEngine.findScopaCaptureOptions(card, pool).isNotEmpty()
            }
        }

        /**
         * Produces a concrete, jargon-free live Coach Hint for the current [TableUiSnapshot].
         */
        fun generateLiveCoachHint(snapshot: TableUiSnapshot): String {
            if (snapshot.dealComplete) {
                return "Coach: Deal complete! Review the score strip and tap 'Next Deal' to practice another round or try a higher AI tier."
            }
            val activeSeat = snapshot.seats.firstOrNull { it.seatIndex == snapshot.activeSeatIndex }
            if (activeSeat?.isAi == true) {
                return "Coach: ${activeSeat.displayName} is taking their turn—watch what cards hit the table to track remaining suits and ranks."
            }

            // An empty legal set means no card can be played right now (draw / pass instead), never "all cards".
            val legalCards = snapshot.handCards.filter { it.id in snapshot.legalCardIds }
            val sampleLegal = legalCards.firstOrNull()

            when (snapshot.phase) {
                TablePhase.PASSING ->
                    return "Coach: Choose the cards to pass before play begins—hand off high cards and dangerous penalty cards you don't want to keep."
                TablePhase.BIDDING ->
                    return "Coach: Count your likely winners (Aces, high trumps, long suits) and bid or pass using the action buttons before play starts."
                TablePhase.CONTRACT_SELECTION ->
                    return "Coach: Pick this Deal's contract with the action buttons—choose one that suits the cards in your hand."
                else -> Unit
            }

            val presetId = snapshot.preset.id
            return when (snapshot.ruleset.familyId) {
                TrickTakingEngine.FAMILY_ID, CompendiumEngine.FAMILY_ID -> {
                    val isAvoidance = snapshot.ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name
                    if (snapshot.tableCards.isEmpty()) {
                        if (isAvoidance) {
                            val low = legalCards.minByOrNull { it.rank } ?: sampleLegal
                            "Coach: You lead this trick! In avoidance play, leading a low safe card like ${low?.displayName ?: "your lowest card"} helps dodge penalty points."
                        } else {
                            val high = legalCards.maxByOrNull { it.rank } ?: sampleLegal
                            "Coach: You have the opening lead! Try leading ${high?.displayName ?: "a strong card"} to control the trick—or a low card to probe opponents' suits."
                        }
                    } else {
                        val leadSuit = snapshot.tableCards.first().suit
                        val followCount = legalCards.count { it.suit == leadSuit }
                        if (followCount > 0) {
                            "Coach: Follow the led suit ($leadSuit). Pick ${sampleLegal?.displayName ?: "a highlighted card"} to stay legal and decide whether to win or duck."
                        } else {
                            "Coach: You're void in $leadSuit! You can trump in (if trumps are active) or slough an unhelpful card like ${sampleLegal?.displayName ?: "a highlighted card"}."
                        }
                    }
                }
                PokerVyingEngine.FAMILY_ID -> {
                    val actionLabels = snapshot.actionButtons.joinToString(" / ") { it.label }
                    if (TableEngineRouting.engineFor(snapshot.preset, snapshot.ruleset) == TableEngine.BLACKJACK) {
                        val (total, soft) = BlackjackTableSubEngine.evaluateTotal(snapshot.handCards)
                        val handLabel = if (soft) "a soft $total" else "$total"
                        return "Coach: Your hand totals $handLabel. Hit to draw another card or Stand to keep it and let the dealer play. Available actions: ${actionLabels.ifBlank { "Hit / Stand" }}."
                    }
                    "Coach: Check your pot odds and compare your hole cards against the board. Available actions: ${actionLabels.ifBlank { "Check / Call / Fold" }}."
                }
                SheddingClimbingEngine.FAMILY_ID -> {
                    if (legalCards.isNotEmpty()) {
                        "Coach: You have ${legalCards.size} playable card(s)! Try shedding ${sampleLegal?.displayName}—saving wilds or power cards for tight spots."
                    } else {
                        "Coach: No card in hand beats or matches the pile right now. Tap the Draw / Pass button to keep the turn moving."
                    }
                }
                RummyMeldingEngine.FAMILY_ID -> {
                    // Detect the draw stage by action ID: button labels are localized.
                    if (snapshot.actionButtons.any { it.id == "DRAW" || it.id == "DRAW_DISCARD" }) {
                        "Coach: Start your turn by drawing from the Stock—or take the Discard pile only if that card helps complete a 3+ card Set or Run!"
                    } else {
                        val highDeadwood = snapshot.handCards.maxByOrNull { it.rank }
                        "Coach: Discard a high unmatched card like ${highDeadwood?.displayName ?: "an extra card"} to shrink your deadwood toward Knocking or going Gin."
                    }
                }
                FishingEngine.FAMILY_ID -> {
                    // Koi-Koi / Go-Stop: a new yaku pauses card play until the seat decides to continue or stop.
                    if (snapshot.actionButtons.any { it.id == "KOI_KOI" || it.id == "STOP_YAKU" }) {
                        return "Coach: You just made a scoring set! Stop to bank your points now, or call Koi-Koi to keep playing for a bigger score—if an opponent scores first, you get nothing."
                    }
                    val capturing = snapshot.handCards.firstOrNull { capturesFromPool(it, snapshot.tableCards, snapshot.ruleset) }
                    if (capturing != null) {
                        "Coach: Great capture available! Play ${capturing.displayName} to capture from the table pool."
                    } else {
                        "Coach: No capture is available this turn—trail a low card like ${sampleLegal?.displayName ?: "a safe card"} that doesn't hand opponents an easy sweep."
                    }
                }
                RealTimeReflexEngine.FAMILY_ID -> {
                    "Coach: Stay sharp! Watch the top two center cards—tap Slap the instant a legal pattern lands, or Flip quickly to keep pressure on!"
                }
                BluffingSocialEngine.FAMILY_ID -> if (TableEngineRouting.engineFor(snapshot.preset, snapshot.ruleset) == TableEngine.GO_FISH) {
                    "Coach: Pick a rank you already hold, then pick an opponent to ask. If they have it you take every matching card and ask again; collect all four of a rank to lay down a Book."
                } else {
                    "Coach: Play truthful cards when you have the target rank, or mix in an occasional face-down bluff—tap Challenge if an opponent's claim looks suspicious!"
                }
                MemoryGridEngine.FAMILY_ID -> when (TableEngineRouting.engineFor(snapshot.preset, snapshot.ruleset)) {
                    TableEngine.THIRTY_ONE ->
                        "Coach: Draw from the stock or take the discard, then discard a card that doesn't help your best single-suit total—knock when you're confident it beats the table!"
                    TableEngine.CUCKOO ->
                        "Coach: Keep a high card, or swap a low one with your neighbor so you aren't left holding the lowest card when everyone reveals."
                    else ->
                        "Coach: Replace high-value cards in your grid with low draws (Aces, 2s, Kings=0) and line up matching columns to cancel them to zero!"
                }
                LayoutAddingEngine.FAMILY_ID -> when (TableEngineRouting.engineFor(snapshot.preset, snapshot.ruleset)) {
                    TableEngine.SEVENS ->
                        "Coach: Build each suit outward from its starting card—play cards that open new spots for you, and hold back ones that only help opponents."
                    TableEngine.CRIBBAGE ->
                        "Coach: Keep cards that make fifteens, pairs and runs together; while pegging, avoid leaving the count at 5 or 21 for your opponent."
                    // Every other layout preset runs the shared running-total (Ninety-Nine) sub-engine.
                    else ->
                        "Coach: Play a card that keeps the shared running total safely at or under the ceiling—save protective reversal/hold cards (4, 9, 10, K) for totals above 85!"
                }
                else -> "Coach: Tap any highlighted card (${sampleLegal?.displayName ?: "in your hand"}) or action button to take your turn."
            }
        }
    }
}
