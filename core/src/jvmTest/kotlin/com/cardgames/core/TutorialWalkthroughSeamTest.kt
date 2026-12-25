package com.cardgames.core

import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.tutorial.GameTutorialCatalog
import com.cardgames.core.tutorial.TutorialSessionController
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Exhaustive seam test verifying that all 300 Curated Presets have tailored,
 * valid 5-step interactive tutorial walkthroughs, accurate Learner Overlays,
 * and working Guided Practice + live Coach Hints across all 10 Game Families.
 */
class TutorialWalkthroughSeamTest {

    @Test
    fun `every preset in registry has an exact bespoke tutorial blueprint with 1-to-1 parity`() {
        val registry = DefaultFamilyRegistry.create()
        val allPresets = registry.allPresets()
        val presetIds = allPresets.map { it.id }.toSet()
        val tutorialIds = GameTutorialCatalog.registeredPresetIds()

        val missing = presetIds - tutorialIds
        val extra = tutorialIds - presetIds

        assertTrue("Presets missing bespoke tutorial blueprints: $missing", missing.isEmpty())
        assertTrue("Orphan tutorial blueprints not in registry: $extra", extra.isEmpty())
        assertEquals("Expected 300 presets with 100% tutorial coverage", allPresets.size, tutorialIds.size)
        assertTrue("Expected at least 300 presets", allPresets.size >= 300)
    }

    @Test
    fun `every preset produces a rich 5-step walkthrough with concrete examples and overlays`() {
        val registry = DefaultFamilyRegistry.create()
        val allPresets = registry.allPresets()

        for (preset in allPresets) {
            val wt = preset.tutorialWalkthrough
            assertEquals(preset.id, wt.presetId)
            assertTrue("${preset.id}: estimatedMinutes should be positive", wt.estimatedMinutes in 1..15)
            assertTrue("${preset.id}: difficultyLabel blank", wt.difficultyLabel.isNotBlank())
            assertTrue("${preset.id}: deckAndSetupOverview blank", wt.deckAndSetupOverview.isNotBlank())
            assertEquals("${preset.id}: expected 5 structured tutorial steps", 5, wt.steps.size)
            assertTrue("${preset.id}: expected at least 2 common mistakes", wt.commonMistakes.size >= 2)
            assertTrue("${preset.id}: common mistakes must be non-blank", wt.commonMistakes.all { it.isNotBlank() })

            wt.steps.forEachIndexed { idx, step ->
                assertEquals("${preset.id}: stepNumber mismatch", idx + 1, step.stepNumber)
                assertTrue("${preset.id} step ${idx + 1}: title blank", step.title.isNotBlank())
                assertTrue("${preset.id} step ${idx + 1}: headline blank", step.headline.isNotBlank())
                assertTrue("${preset.id} step ${idx + 1}: explanation blank", step.explanation.isNotBlank())
                assertTrue("${preset.id} step ${idx + 1}: exampleScenario blank", step.exampleScenario.isNotBlank())
                assertTrue("${preset.id} step ${idx + 1}: coachTip blank", step.coachTip.isNotBlank())
            }
            assertNotNull("${preset.id}: final step should carry a practicePrompt", wt.steps.last().practicePrompt)

            // Verify Hanafuda presets automatically enable Hanafuda month/tier Learner Overlay
            if (preset.defaultRuleset.deckSystemId == DeckSystemIds.HANAFUDA_48) {
                assertTrue(
                    "${preset.id}: Hanafuda tutorial must recommend Hanafuda month/tier overlay",
                    wt.recommendedLearnerOverlay.showHanafudaMonthAndTier
                )
            }
        }
    }

    @Test
    fun `tutorial session controller steps cleanly and drives live coached practice across all 10 families`() {
        val registry = DefaultFamilyRegistry.create()
        val families = registry.allFamilies()
        assertEquals(10, families.size)

        for (family in families) {
            val preset = family.presets.first()
            val session = TutorialSessionController(preset)

            // Verify step progression state machine
            assertEquals(0, session.currentStepIndex)
            assertTrue(session.isFirstStep)
            assertFalse(session.isLastStep)
            assertEquals(1, session.completedStepsCount)
            assertFalse(session.previousStep())

            for (expectedIndex in 1..4) {
                assertTrue("${preset.id}: advance to step $expectedIndex", session.nextStep())
                assertEquals(expectedIndex, session.currentStepIndex)
                assertTrue(session.progressFraction in 0.2f..1.0f)
            }
            assertTrue(session.isLastStep)
            assertEquals(5, session.completedStepsCount)
            assertEquals(1.0f, session.progressFraction, 0.001f)
            assertFalse(session.nextStep())

            session.jumpToStep(2)
            assertEquals(2, session.currentStepIndex)
            assertTrue(session.previousStep())
            assertEquals(1, session.currentStepIndex)

            // Verify live Guided Practice match creation & Coach Hint generation
            val practiceController = session.createGuidedPracticeController(
                localDisplayName = "Learner",
                localPeerId = "learner-1",
                rng = Random(42)
            )
            val snap = practiceController.snapshot()
            assertTrue("${preset.id}: practice match should have at least 2 seats", snap.seats.size >= 2)
            assertTrue("${preset.id}: AI opponents should be tier-2 friendly bots", snap.seats.drop(1).all { it.isAi && it.aiDifficultyTier == 2 })

            val hint = TutorialSessionController.generateLiveCoachHint(snap)
            assertTrue("${preset.id}: live coach hint should start with Coach:", hint.startsWith("Coach:"))
            assertTrue("${preset.id}: live coach hint should be informative", hint.length > 25)
        }
    }

    @Test
    fun `blackjack coach hint advises a legal blackjack action on the learner turn`() {
        val blackjack = requireNotNull(DefaultFamilyRegistry.create().getPreset("blackjack"))
        val session = TutorialSessionController(blackjack)
        var checked = false
        for (seed in 1..20) {
            val practice = session.createGuidedPracticeController(localDisplayName = "Learner", rng = Random(seed))
            practice.stepAllPendingAiTurns()
            assertTrue("The learner bets first", practice.triggerAction(0, "STAKE:5"))
            practice.stepAllPendingAiTurns()
            val snap = practice.snapshot(defaultViewerSeat = 0)
            if (snap.dealComplete || snap.actionButtons.none { it.id == "HIT" }) continue // natural or insurance offer; try another deal
            assertTrue(snap.actionButtons.any { it.id == "STAND" })
            val hint = TutorialSessionController.generateLiveCoachHint(snap)
            assertTrue("Blackjack hint must name Hit or Stand: $hint", hint.contains("Hit") && hint.contains("Stand"))
            assertFalse("Blackjack hint must not give poker advice: $hint", hint.contains("pot odds") || hint.contains("board"))
            checked = true
            break
        }
        assertTrue("Fixture must reach the learner's Blackjack turn", checked)
    }
}
