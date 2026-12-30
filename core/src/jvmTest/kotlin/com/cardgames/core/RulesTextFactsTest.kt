package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.tutorial.GameTutorialCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Facts in the rules texts that the game itself knows better: names on the cards and the points that end a Match. */
class RulesTextFactsTest {
    private val registry = DefaultFamilyRegistry.create()
    private val languages = CatalogLocalizationRegistry.supportedLocales.map { it.code }

    /** Everything a Player can read about the rules of [id] in [lang]. */
    private fun texts(id: String, lang: String): String {
        val lesson = GameTutorialCatalog.forPreset(requireNotNull(registry.getPreset(id)), lang)
        val entry = requireNotNull(CatalogLocalizationRegistry.loadBundle(lang).presets[id])
        return (listOf(entry.objective, entry.turnFlow, entry.scoringSummary, entry.setupDetail) + lesson.commonMistakes +
            lesson.steps.flatMap { listOf(it.headline, it.explanation, it.exampleScenario, it.coachTip) }).joinToString("\n")
    }

    @Test
    fun `the rules of Court Intrigue name the roles as the cards do`() {
        for (lang in languages) {
            val words = GameplayLocalization.loadedSections(lang).values.fold(mapOf<String, String>()) { all, part -> all + part }
            val setup = requireNotNull(CatalogLocalizationRegistry.loadBundle(lang).presets["court-intrigue"]).setupDetail
            for (role in listOf("TREASURER", "ASSASSIN", "CAPTAIN", "ENVOY", "WARDEN")) {
                val name = words.getValue("role_$role")
                assertTrue("$lang: $name is missing in: $setup", name in setup)
            }
        }
    }

    @Test
    fun `the points that end a Match are the ones the game is set to`() {
        for ((id, target) in mapOf("zetema" to 200, "toepen" to 15, "ninety-nine-trick" to 100, "coinche" to 1000, "pepper-bid-euchre" to 42)) {
            assertEquals(id, "$target", requireNotNull(registry.getPreset(id)).defaultRuleset.houseRules["matchTarget"])
            for (lang in languages) {
                // Thousands may be written 1,000 or 1.000 or 1 000.
                val numbers = Regex("\\d+").findAll(texts(id, lang).replace(Regex("(?<=\\d)[.,\\u00a0\\u202f ](?=\\d{3})"), "")).map { it.value }.toSet()
                assertTrue("$id in $lang never says $target", "$target" in numbers)
            }
        }
    }
}
