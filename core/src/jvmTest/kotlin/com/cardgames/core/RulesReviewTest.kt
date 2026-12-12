package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.RulesFidelityCatalog
import com.cardgames.core.engine.TableEngineRouting
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.HouseRuleAdvisor
import com.cardgames.core.model.HouseRuleTransformationCatalog
import com.cardgames.core.deck.DeckSystemIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules review (December 2026): defaults play the standard game, and the lobby blocks or explains risky rules. */
class RulesReviewTest {
    private val registry = DefaultFamilyRegistry.create()
    private fun preset(id: String) = requireNotNull(registry.getPreset(id)) { id }

    @Test
    fun everySimplifiedPresetExistsAndPointsAtAStandardPreset() {
        for (id in RulesFidelityCatalog.simplifiedPresetIds) {
            assertNotNull("unknown simplified preset $id", registry.getPreset(id))
            val target = RulesFidelityCatalog.forPreset(id).playsLikePresetId!!
            assertNotNull("unknown plays-like target $target", registry.getPreset(target))
            assertFalse("$id points at another simplified preset $target", RulesFidelityCatalog.isSimplified(target))
            // The game it "plays like" must be the one whose engine actually runs it.
            assertEquals("$id engine", TableEngineRouting.engineFor(registry.getPreset(id)!!), TableEngineRouting.engineFor(registry.getPreset(target)!!))
        }
    }

    @Test
    fun noPresetsDefaultRulesClaimToTurnItIntoAnotherGame() {
        val offenders = registry.allPresets().filter { HouseRuleTransformationCatalog.activeTransformation(it, it.defaultRuleset) != null }
        assertTrue("Default rules show a 'changed into another game' banner: ${offenders.map { it.id }}", offenders.isEmpty())
    }

    @Test
    fun defaultRulesNeverBlockOrWarnAtAnySupportedSeatCount() {
        val problems = mutableListOf<String>()
        for (p in registry.allPresets()) {
            for (n in p.minPlayers.coerceAtLeast(2)..p.maxPlayers.coerceAtLeast(2)) {
                val advice = HouseRuleAdvisor.review(p, p.defaultRuleset, n)
                if (advice.isNotEmpty()) problems += "${p.id}@$n: ${advice.map { it.id }}"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun everyListedPresetStaysInTheCatalogAndRoutesToAnEngine() {
        assertEquals(310, registry.allPresets().size)
        for (p in registry.allPresets()) assertNotNull(TableEngineRouting.engineFor(p))
    }

    @Test
    fun crazyEightsDefaultsToEightsWildOnly() {
        val rules = preset("crazy-eights").defaultRuleset
        assertEquals("8", rules.houseRules["wildRank"])
        assertFalse(rules.boolRule("twosDrawTwo", true))
        assertFalse(rules.boolRule("stackDrawPenalties", true))
    }

    @Test
    fun deckTooSmallForTheTableIsBlocked() {
        val p = preset("machiavelli-rummy")
        val oneSuit = AdventurousHouseRules.withCustomSuits(p.defaultRuleset, listOf("SPADES"))
        val issue = HouseRuleAdvisor.blockingIssue(p, oneSuit, 5)
        assertEquals("notEnoughCards", issue?.id)
        assertTrue(issue!!.message.contains("5"))
        assertNull(HouseRuleAdvisor.blockingIssue(p, p.defaultRuleset, 5))
    }

    @Test
    fun goFishWarnsAboutDecksThatLeaveUnbookableCards() {
        val p = preset("go-fish")
        assertTrue(AdventurousHouseRules.compatibleDeckSwaps(p).none {
            it.deckSystemId == DeckSystemIds.FRENCH_54_JOKERS || it.deckSystemId == DeckSystemIds.FIVE_SUIT_65
        })
        val jokers = p.defaultRuleset.copy(deckSystemId = DeckSystemIds.FRENCH_54_JOKERS)
        assertNull(HouseRuleAdvisor.blockingIssue(p, jokers, 4))
        assertTrue(HouseRuleAdvisor.review(p, jokers, 4).any { it.id == "goFishFourSuits" && !it.blocking })
        // Three suits play with three-card books, so every card can still book...
        val threeSuits = AdventurousHouseRules.withCustomSuits(p.defaultRuleset, listOf("SPADES", "HEARTS", "CLUBS"))
        assertFalse(HouseRuleAdvisor.review(p, threeSuits, 4).any { it.id == "goFishFourSuits" })
        // ...but pairs leave one card of every rank over.
        val threeSuitPairs = threeSuits.withHouseRule("goFishTwoCardBooks", "true")
        assertTrue(HouseRuleAdvisor.review(p, threeSuitPairs, 4).any { it.id == "goFishFourSuits" })
        val twoSuits = AdventurousHouseRules.withCustomSuits(p.defaultRuleset, listOf("SPADES", "HEARTS"))
        assertFalse(HouseRuleAdvisor.review(p, twoSuits, 4).any { it.id == "goFishFourSuits" })
    }

    @Test
    fun unbalancingRulesWarnInTheChosenLanguage() {
        val p = preset("crazy-eights")
        val stacked = p.defaultRuleset.withHouseRule("stackDrawPenalties", "true")
        val en = HouseRuleAdvisor.review(p, stacked, 4, "en")
        val de = HouseRuleAdvisor.review(p, stacked, 4, "de")
        assertEquals(listOf("stackDrawPenalties"), en.map { it.id })
        assertFalse(en.single().blocking)
        assertNotEquals(en.single().message, de.single().message)

        val cheat = preset("cheat")
        val cheap = cheat.defaultRuleset.withHouseRule("challengePenaltyWholePile", "false")
        assertEquals(listOf("challengeLastPlayOnly"), HouseRuleAdvisor.review(cheat, cheap, 4).map { it.id })
    }

    @Test
    fun houseRulesThatDoNothingAreHidden() {
        val speedKeys = HouseRuleAdvisor.visibleSpecs(preset("speed")).map { it.key }
        assertEquals(listOf("speedWrapAround"), speedKeys)
        assertFalse(HouseRuleAdvisor.visibleSpecs(preset("cribbage")).any { it.key == "mugginsEnabled" })
        assertFalse(HouseRuleAdvisor.visibleSpecs(preset("texas-holdem")).any { it.key == "blackjackPayout" })
        assertFalse(HouseRuleAdvisor.visibleSpecs(preset("durak")).any { it.key == "stackDrawPenalties" })
        assertTrue(HouseRuleAdvisor.visibleSpecs(preset("crazy-eights")).any { it.key == "stackDrawPenalties" })
    }

    @Test
    fun everyRuleAdviceStringIsTranslated() {
        val en = listOf(
            "blockedHeading", "warningsHeading", "simplifiedBadge", "simplifiedRulesFormat", "notEnoughCards", "cannotDeal",
            "goFishFourSuits", "deckSwap", "extraDecks", "moreSuits", "fewerSuits", "reverseRank", "stackDrawPenalties",
            "jumpInEnabled", "sevenSwapHands", "zeroRotateHands", "revolutionOn", "revolutionOff", "challengeLastPlayOnly",
            "noAutoBurn", "smallClaims", "goFishBluff", "goFishPairs", "noFollowSuit", "trumpAnytime", "noFalseSlapPenalty",
            "noLimitBetting", "wildCards"
        )
        for (locale in CatalogLocalizationRegistry.supportedLocales.map { it.code }.filter { it != "en" }) {
            for (key in en) {
                assertNotEquals("$locale ruleAdvice.$key", GameplayLocalization.text("ruleAdvice", key, "en"), GameplayLocalization.text("ruleAdvice", key, locale))
            }
        }
        assertTrue(RulesFidelityCatalog.notice("old-maid-babanuki", "en") { "Cheat" }!!.contains("Cheat"))
    }
}
