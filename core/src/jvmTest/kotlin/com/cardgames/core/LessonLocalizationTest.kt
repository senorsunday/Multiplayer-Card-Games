package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.TutorialStep
import com.cardgames.core.tutorial.GameTutorialCatalog
import com.cardgames.core.tutorial.LessonLocalization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every game's lesson is complete in all 14 languages, and says the same cards as the English one. */
class LessonLocalizationTest {
    private val presets = DefaultFamilyRegistry.create().allPresets()
    private val languages = CatalogLocalizationRegistry.supportedLocales.map { it.code }.filter { it != "en" }
    private val fields = setOf("turnExample", "signatureRuleDetail", "signatureExample", "scoringExample", "strategyTip", "commonMistakes")

    private fun shown(step: TutorialStep) = listOf(step.headline, step.explanation, step.exampleScenario, step.coachTip) + listOfNotNull(step.practicePrompt)

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `every language has every lesson`() {
        assertNull("English is built in", LessonLocalization.resourcePath("en"))
        for (lang in languages) {
            val path = LessonLocalization.resourcePath(lang)!!
            val root = CatalogLocalizationRegistry.loadJsonObjectResource(path)
            assertNotNull("Missing $path", root)
            assertEquals(lang, root!!["locale"])
            val games = root["games"] as Map<String, Map<String, Any?>>
            assertEquals("Games in $path", presets.map { it.id }.toSet(), games.keys)
            for ((id, game) in games) {
                assertEquals("$path: $id", fields, game.keys)
                val mistakes = game["commonMistakes"] as List<String>
                val texts = (game - "commonMistakes").values.map { it as String } + mistakes
                assertTrue("$path: $id has an empty text", texts.none { it.isBlank() })
                assertEquals("$path: mistakes of $id", GameTutorialCatalog.forPreset(presets.first { it.id == id }).commonMistakes.size, mistakes.size)
            }
        }
    }

    @Test
    fun `no part of a lesson stays in English`() {
        for (preset in presets) {
            val english = GameTutorialCatalog.forPreset(preset)
            for (lang in languages) {
                val lesson = GameTutorialCatalog.forPreset(preset, lang)
                assertFalse("${preset.id} in $lang", lesson.deckAndSetupOverview == english.deckAndSetupOverview)
                for ((step, original) in lesson.steps.zip(english.steps)) {
                    // A paragraph at a time: a step can be put together from several texts.
                    val before = shown(original).flatMap { it.split('\n') }.filter { it.isNotBlank() }.toSet()
                    val same = shown(step).flatMap { it.split('\n') }.filter { it in before }
                    assertTrue("${preset.id} in $lang, step ${step.stepNumber}, is still English: $same", same.isEmpty())
                }
            }
        }
    }

    @Test
    fun `examples keep their cards`() {
        val card = Regex("(?:10|[2-9AKQJ])[♠♥♦♣]")
        fun cards(text: String) = card.findAll(text).map { it.value }.toSet()
        for (preset in presets) {
            val english = GameTutorialCatalog.forPreset(preset)
            for (lang in languages) {
                val lesson = GameTutorialCatalog.forPreset(preset, lang)
                // The rule's own text is followed by a fun fact that comes from the catalog's translations.
                for (i in 1..4) {
                    assertEquals("${preset.id} in $lang, example ${i + 1}", cards(english.steps[i].exampleScenario), cards(lesson.steps[i].exampleScenario))
                }
                assertEquals("${preset.id} in $lang, tip", cards(english.steps[4].explanation), cards(lesson.steps[4].explanation))
            }
        }
    }

    @Test
    fun `a game from the Game Builder has its lesson in every language`() {
        val ruleset = GameBuilder.kinds.first().defaultRuleset
        val preset = GameBuilder.kinds.first().copy(defaultRuleset = ruleset)
        val english = GameTutorialCatalog.forPreset(preset)
        assertEquals(5, english.steps.size)
        for (lang in languages) {
            val lesson = GameTutorialCatalog.forPreset(preset, lang)
            for ((step, original) in lesson.steps.zip(english.steps)) {
                assertTrue("$lang, step ${step.stepNumber}", (shown(step) + step.title).none { it.isBlank() || it in shown(original) || it == original.title })
            }
        }
    }

    @Test
    fun `cards and sums keep their order in Arabic`() {
        fun arabic(text: String) = LessonLocalization.isolateLtr(text, "ar")
        assertEquals("و\u2066+26\u2069 نقطة", arabic("و+26 نقطة"))
        assertEquals("العب \u2066Q♠\u2069 ثم \u206610♦\u2069", arabic("العب Q♠ ثم 10♦"))
        assertEquals("\u20663 > 2 > A > K\u2069", arabic("3 > 2 > A > K"))
        assertEquals("\u2066J(20)-9(14)-A(11)\u2069", arabic("J(20)-9(14)-A(11)"))
        assertEquals("\u206610 + 2 = 12\u2069 نقطة", arabic("10 + 2 = 12 نقطة"))
        assertEquals("2–10 لاعبين و1,000 نقطة", arabic("2–10 لاعبين و1,000 نقطة"))
        assertEquals("+26 Q♠", LessonLocalization.isolateLtr("+26 Q♠", "de"))
    }
}
