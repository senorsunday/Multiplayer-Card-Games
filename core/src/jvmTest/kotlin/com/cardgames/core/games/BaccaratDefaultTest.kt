package com.cardgames.core.games

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.HouseRuleAdvisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Baccarat starts as the Punto Banco that its lesson teaches; Chemin de Fer is a house rule away. */
class BaccaratDefaultTest {

    private val id = "baccarat-punto-banco"
    private val preset = requireNotNull(DefaultFamilyRegistry.create().getPreset(id))

    @Test
    fun everyoneBetsOnASideAgainstTheHouse() {
        for (n in listOf(2, 5, 14)) {
            val g = deal(id, n, 1)
            val asked = mutableSetOf<Int>()
            g.playOut(1) { seat, options, opt ->
                if (opt.id.startsWith("SIDE")) {
                    asked += seat
                    assertEquals(listOf("SIDE:PLAYER", "SIDE:BANKER", "SIDE:TIE"), options.map { it.id })
                }
                assertFalse("the draws are fixed", opt.id == "DRAW" || opt.id == "STAND")
            }
            assertEquals("every Seat bets", (0 until n).toSet(), asked)
        }
    }

    @Test
    fun cheminDeFerCanStillBeChosen() {
        val rule = HouseRuleAdvisor.visibleSpecs(preset).single { it.key == "rotatingPlayerBanker" }
        assertEquals("false", rule.defaultValue)
        assertTrue("true" in rule.allowedValues)
        var choices = 0
        for (seed in 1..40) {
            val g = deal(id, 4, seed, mapOf(rule.key to "true"))
            val staked = mutableSetOf<Int>()
            g.playOut(seed) { seat, _, opt ->
                assertFalse("no side to pick", opt.id.startsWith("SIDE"))
                if (opt.id.startsWith("STAKE")) staked += seat else choices++
            }
            assertEquals("all but the bank stake", 3, staked.size)
            assertEquals("the bank pays and collects everything", 0, g.points.sum())
        }
        assertTrue("the hands were played by choice $choices times", choices > 10)
    }

    @Test
    fun theTextsDescribeTheDefault() {
        assertEquals("false", preset.defaultRuleset.houseRules["rotatingPlayerBanker"])
        assertEquals("Baccarat (Punto Banco)", preset.displayName)
        assertTrue(preset.summary, "against the house" in preset.summary)
        for (lang in listOf("en", "es", "fr", "de", "pt", "it", "uk", "ar", "hi", "tl", "ja", "ko", "zh", "yue")) {
            val scoring = requireNotNull(CatalogLocalizationRegistry.resolvePreset(id, lang)).scoringSummary
            assertTrue("$lang leaves out the commission: $scoring", Regex("5\\s?%").containsMatchIn(scoring))
        }
    }
}
