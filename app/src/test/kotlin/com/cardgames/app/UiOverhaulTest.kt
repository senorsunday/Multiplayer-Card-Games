package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.data.UiPreferences
import com.cardgames.app.ui.changedHouseRuleCount
import com.cardgames.app.ui.lobbyHouseRules
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.AdventurousHouseRules
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Settings and lobby grouping behind the UI overhaul (Issue #19). */
class UiOverhaulTest {
    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun descriptionsStartHiddenAndTheChoiceIsRemembered() {
        val dir = Files.createTempDirectory("mcg_descriptions_test").toFile()
        try {
            assertFalse(LocalPersistenceRepository(dir).loadUiPreferences().showDescriptions)
            LocalPersistenceRepository(dir).saveUiPreferences(UiPreferences(showDescriptions = true))
            assertTrue(LocalPersistenceRepository(dir).loadUiPreferences().showDescriptions)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun maximumAccessibilityIsItsThreeSwitchesTogether() {
        val on = UiPreferences(defaultAiTier = 3).withMaxAccessibility(true)
        assertTrue(on.highContrast && on.reduceMotion && on.showDescriptions && on.maxAccessibility)
        assertEquals("Other settings stay put", 3, on.defaultAiTier)
        assertFalse("Turning one off turns the summary off", on.copy(reduceMotion = false).maxAccessibility)
        assertEquals(UiPreferences(defaultAiTier = 3), on.withMaxAccessibility(false))
    }

    @Test
    fun houseRuleCountOnlyCountsRulesThatDifferFromThePreset() {
        var checked = 0
        for (preset in registry.allPresets()) {
            val specs = lobbyHouseRules(preset)
            assertEquals(preset.id, 0, changedHouseRuleCount(preset, specs, preset.defaultRuleset))
            val spec = specs.firstOrNull { it.allowedValues.size > 1 } ?: continue
            val current = preset.defaultRuleset.stringRule(spec.key, spec.defaultValue)
            val other = spec.allowedValues.first { it != current }
            val changed = preset.defaultRuleset.withHouseRule(spec.key, other)
            assertEquals("${preset.id} ${spec.key}", 1, changedHouseRuleCount(preset, listOf(spec), changed))
            checked++
        }
        assertTrue("No preset had a house rule to change", checked > 0)
    }

    @Test
    fun pokerBankruptcyRuleIsNotRepeatedAmongTheHouseRules() {
        val poker = registry.allPresets().filter { it.familyId == PokerVyingEngine.FAMILY_ID }
        assertTrue(poker.isNotEmpty())
        poker.forEach { preset -> assertTrue(preset.id, lobbyHouseRules(preset).none { it.key == "bankruptcyMode" }) }
    }

    @Test
    fun choosingASuitSetKeepsScoringSuitsAndTreatsTheDecksOwnSuitsAsDefault() {
        val hearts = registry.getPreset("hearts")!!.defaultRuleset
            .withHouseRule("scoringMode", "HEARTS_AVOIDANCE")
        val own = AdventurousHouseRules.effectiveSuits(hearts)

        val picked = AdventurousHouseRules.effectiveSuits(AdventurousHouseRules.withSuitSet(hearts, listOf("clubs")))
        assertTrue("$picked", picked.containsAll(listOf("CLUBS", "HEARTS", "SPADES")))
        assertFalse("$picked", "DIAMONDS" in picked)

        val changed = AdventurousHouseRules.withSuitSet(hearts, listOf("CLUBS"))
        for (reset in listOf(emptyList(), own.reversed())) {
            assertEquals(own, AdventurousHouseRules.effectiveSuits(AdventurousHouseRules.withSuitSet(changed, reset)))
        }
    }

    @Test
    fun newLabelsAreTranslatedInEveryLanguage() {
        val ui = listOf(
            "hintForFormat", "aboutThisGame", "moreOptions", "changedCountFormat", "matchModeLabel",
            "fewerPlayers", "morePlayers", "tableOptions", "connectionLabel", "suitsLabel"
        )
        val settings = listOf(
            "maxAccessibility", "maxAccessibilitySub", "showDescriptions", "showDescriptionsSub",
            "appearanceGroup", "atTheTable"
        )
        for (code in CatalogLocalizationRegistry.supportedLocales.map { it.code }) {
            val text = javaClass.classLoader!!.getResource("catalog/i18n/gameplay/$code.json")!!.readText()
            val json = org.json.JSONObject(text)
            for (key in ui) assertTrue("$code ui.$key", json.getJSONObject("ui").optString(key).isNotBlank())
            for (key in settings) assertTrue("$code settings.$key", json.getJSONObject("settings").optString(key).isNotBlank())
            assertTrue(code, "Hearts" in GameplayLocalization.ui("hintForFormat", code, "Hearts"))
        }
    }
}
