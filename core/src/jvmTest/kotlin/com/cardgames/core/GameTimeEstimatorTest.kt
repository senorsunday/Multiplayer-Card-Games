package com.cardgames.core

import com.cardgames.core.catalog.GameTimeEstimator
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.MatchMode
import com.cardgames.core.model.TurnTimerConfig
import org.junit.Assert.*
import org.junit.Test

class GameTimeEstimatorTest {

    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun defaultRulesetMatchesPresetBaselineExactlyAcrossAllPresets() {
        for (preset in registry.allPresets()) {
            val est = GameTimeEstimator.estimate(preset)
            assertFalse("${preset.id} default should not be marked adjusted", est.isAdjusted)
            assertEquals(preset.estimatedDuration.minMinutes, est.adjustedMinMinutes)
            assertEquals(preset.estimatedDuration.maxMinutes, est.adjustedMaxMinutes)
            assertEquals(0, est.deltaMinutes)
            assertTrue(est.factors.isEmpty())
        }
    }

    @Test
    fun deckCopiesDeckSwapsAndCustomSuitsAdjustEstimateDirectionally() {
        val spades = requireNotNull(registry.getPreset("spades"))
        val base = GameTimeEstimator.estimate(spades)

        // Extra decks lengthen game
        val twoDecks = GameTimeEstimator.estimate(spades, spades.defaultRuleset.copy(deckCopiesOverride = 2))
        assertTrue(twoDecks.isAdjusted)
        assertTrue(twoDecks.adjustedMaxMinutes > base.adjustedMaxMinutes)
        assertTrue(twoDecks.deltaMinutes > 0)
        assertTrue(twoDecks.factors.any { it.contains("2 decks") })

        // Smaller deck shortens game
        val stripped = GameTimeEstimator.estimate(spades, spades.defaultRuleset.copy(deckSystemId = DeckSystemIds.STRIPPED_24))
        assertTrue(stripped.isAdjusted)
        assertTrue(stripped.adjustedMaxMinutes < base.adjustedMaxMinutes)
        assertTrue(stripped.deltaMinutes < 0)

        // Custom suits (8 suits and all 17 suits) lengthen game proportionally
        val eightSuitsRules = AdventurousHouseRules.toggleSuitGroup(spades.defaultRuleset, AdventurousHouseRules.LATIN_SUIT_IDS)
        val eightSuits = GameTimeEstimator.estimate(spades, eightSuitsRules)
        assertTrue(eightSuits.isAdjusted)
        assertTrue(eightSuits.adjustedMaxMinutes > base.adjustedMaxMinutes)
        assertTrue(eightSuits.factors.any { it.contains("8 custom suits") })

        val allSeventeenRules = AdventurousHouseRules.withCustomSuits(
            spades.defaultRuleset,
            AdventurousHouseRules.ALL_SUIT_OPTIONS.map { it.id }
        )
        val allSeventeen = GameTimeEstimator.estimate(spades, allSeventeenRules)
        assertTrue(allSeventeen.adjustedMaxMinutes > eightSuits.adjustedMaxMinutes)
    }

    @Test
    fun familyHouseRulesMatchModeTimerAndSeatsAdjustEstimates() {
        // Cribbage 61-pt short game is much faster than 121-pt default
        val cribbage = requireNotNull(registry.getPreset("cribbage"))
        val cribBase = GameTimeEstimator.estimate(cribbage)
        val cribShort = GameTimeEstimator.estimate(cribbage, cribbage.defaultRuleset.withHouseRule("cribbageTarget", "61"))
        assertTrue(cribShort.isAdjusted)
        assertTrue(cribShort.adjustedMaxMinutes < cribBase.adjustedMaxMinutes)
        assertTrue(cribShort.factors.any { it.contains("61-pt") })

        // Gin Rummy Gin-only knocks lengthen play
        val gin = requireNotNull(registry.getPreset("gin-rummy"))
        val ginBase = GameTimeEstimator.estimate(gin)
        val ginOnly = GameTimeEstimator.estimate(gin, gin.defaultRuleset.withHouseRule("knockThreshold", "0"))
        assertTrue(ginOnly.isAdjusted)
        assertTrue(ginOnly.adjustedMaxMinutes > ginBase.adjustedMaxMinutes)

        // Crazy Eights: 7-Swap-Hands lengthens play; disabling draw stacking or Drop-In + fast timer speeds up play
        val crazy = requireNotNull(registry.getPreset("crazy-eights"))
        val crazyBase = GameTimeEstimator.estimate(crazy)
        val shift = requireNotNull(registry.getPreset("color-shift"))
        val swapHands = GameTimeEstimator.estimate(shift, shift.defaultRuleset.withHouseRule("sevenSwapHands", "true"))
        assertTrue(swapHands.adjustedMaxMinutes > GameTimeEstimator.estimate(shift).adjustedMaxMinutes)

        // A Match to a higher total lasts longer; one without an end has no length to compare.
        val longer = GameTimeEstimator.estimate(crazy, crazy.defaultRuleset.withHouseRule("matchTarget", "200"))
        assertTrue(longer.adjustedMaxMinutes > crazyBase.adjustedMaxMinutes)
        assertFalse(GameTimeEstimator.estimate(crazy, crazy.defaultRuleset.withHouseRule("matchTarget", "0")).isAdjusted)

        // Classic Crazy Eights does not stack draw penalties; turning stacking on lengthens play.
        val stacked = GameTimeEstimator.estimate(crazy, crazy.defaultRuleset.withHouseRule("stackDrawPenalties", "true"))
        assertTrue(stacked.adjustedMaxMinutes > crazyBase.adjustedMaxMinutes)

        val dropInNoTimer = GameTimeEstimator.estimate(
            crazy,
            crazy.defaultRuleset.copy(
                matchMode = MatchMode.DROP_IN,
                turnTimer = TurnTimerConfig(enabled = false, secondsPerTurn = 15)
            )
        )
        val fastDropIn = GameTimeEstimator.estimate(
            crazy,
            crazy.defaultRuleset.copy(
                matchMode = MatchMode.DROP_IN,
                turnTimer = TurnTimerConfig(enabled = true, secondsPerTurn = 15)
            )
        )
        assertTrue("A 15-second turn timer alone must shorten Drop-In play", fastDropIn.adjustedMaxMinutes < dropInNoTimer.adjustedMaxMinutes)
        assertTrue(fastDropIn.adjustedMaxMinutes < crazyBase.adjustedMaxMinutes)

        // Adding more seats lengthens play
        val moreSeats = GameTimeEstimator.estimate(crazy, crazy.defaultRuleset, seatCount = crazy.maxPlayers.coerceAtMost(8))
        assertTrue(moreSeats.adjustedMaxMinutes > crazyBase.adjustedMaxMinutes)

        // Poker: deep stacks lengthen play, elimination shortens play
        val holdem = requireNotNull(registry.getPreset("texas-holdem"))
        val holdemBase = GameTimeEstimator.estimate(holdem)
        val deepStacks = GameTimeEstimator.estimate(
            holdem,
            holdem.defaultRuleset.copy(startingPlayChips = 5000L)
        )
        assertTrue(deepStacks.adjustedMaxMinutes > holdemBase.adjustedMaxMinutes)

        val elimination = GameTimeEstimator.estimate(
            holdem,
            holdem.defaultRuleset.withHouseRule("bankruptcyMode", "ELIMINATE")
        )
        assertTrue(elimination.adjustedMaxMinutes < holdemBase.adjustedMaxMinutes)
    }

    /** Rule, value, a game that has it, and whether the estimate should grow (+1) or shrink (-1). */
    private val ruleEffects = listOf(
        RuleEffect("ninety-nine", "bustCeiling", "150", +1),
        RuleEffect("gin-rummy", "knockThreshold", "5", +1),
        RuleEffect("gin-rummy", "knockThreshold", "20", -1),
        RuleEffect("texas-holdem", "bettingLimit", "FIXED_LIMIT", +1),
        RuleEffect("texas-holdem", "bettingLimit", "POT_LIMIT", +1),
        RuleEffect("texas-holdem", "runItTwice", "true", +1),
        RuleEffect("texas-holdem", "straddleEnabled", "true", -1),
        RuleEffect("texas-holdem", "deucesWild", "true", -1),
        RuleEffect("cribbage", "skunkScoringEnabled", null, null),
        RuleEffect("hanafuda-koi-koi", "doubleAtSevenPoints", null, null),
        RuleEffect("color-shift", "jumpInEnabled", "true", -1),
        RuleEffect("durak", "durakPassingEnabled", null, null),
        RuleEffect("hearts", "matchTarget", "50", -1),
        RuleEffect("preferans", "poolSize", "20", +1),
        RuleEffect("sweep-seep", "winningLead", "50", -1)
    )

    private class RuleEffect(val presetId: String, val key: String, val value: String?, val direction: Int?)

    @Test
    fun eachHouseRuleMovesTheEstimateTheWayItMovesPlay() {
        for (effect in ruleEffects) {
            val preset = requireNotNull(registry.getPreset(effect.presetId)) { effect.presetId }
            val base = GameTimeEstimator.estimate(preset)
            val current = preset.defaultRuleset.houseRules[effect.key]
                ?: preset.houseRuleSpecs.firstOrNull { it.key == effect.key }?.defaultValue
            // On/off rules without a listed value are switched from whatever the game starts with:
            // doubling ends a Match sooner, passing an attack on makes it longer.
            val value = effect.value ?: (current != "true").toString()
            val direction = effect.direction ?: when (effect.key) {
                "durakPassingEnabled" -> if (value == "true") +1 else -1
                else -> if (value == "true") -1 else +1
            }
            val changed = GameTimeEstimator.estimate(preset, preset.defaultRuleset.withHouseRule(effect.key, value))
            val where = "${effect.presetId} ${effect.key}: $current to $value"
            assertTrue("$where should change the estimate", changed.isAdjusted)
            assertEquals(where, direction, (changed.adjustedMaxMinutes - base.adjustedMaxMinutes).coerceIn(-1, 1))
        }
    }

    @Test
    fun everyHouseRuleOptionOfEveryGameGivesAUsableEstimate() {
        for (preset in registry.allPresets()) {
            for (spec in preset.houseRuleSpecs) for (value in spec.allowedValues) {
                val est = GameTimeEstimator.estimate(preset, preset.defaultRuleset.withHouseRule(spec.key, value))
                val where = "${preset.id} ${spec.key}=$value"
                assertTrue("$where: ${est.adjustedMinMinutes}-${est.adjustedMaxMinutes}", est.adjustedMinMinutes in 2 until est.adjustedMaxMinutes)
                assertTrue("$where: factors ${est.factors}", est.factors.all { it.isNotBlank() } && est.factors.size <= 4)
                assertEquals("$where: only a change of length is explained by a delta", est.deltaMinutes != 0, est.deltaSummary != null)
                if (!est.isAdjusted) assertEquals(where, preset.estimatedDuration.maxMinutes, est.adjustedMaxMinutes)
            }
        }
    }

    @Test
    fun slowerTimersStructuredMatchesFewerSeatsAndShallowStacksCount() {
        val crazy = registry.getPreset("crazy-eights")!!
        fun max(rules: com.cardgames.core.model.Ruleset, seats: Int? = null) =
            GameTimeEstimator.estimate(crazy, rules, seats).adjustedMaxMinutes
        fun timer(seconds: Int) = crazy.defaultRuleset.copy(turnTimer = TurnTimerConfig(enabled = true, secondsPerTurn = seconds))
        assertTrue("15 s beats 30 s", max(timer(15)) < max(timer(30)))
        assertTrue("30 s beats no timer", max(timer(30)) < max(crazy.defaultRuleset))
        assertEquals("a slow timer changes nothing", max(crazy.defaultRuleset), max(timer(90)))
        assertTrue("fewer seats", max(crazy.defaultRuleset, seats = 2) < max(crazy.defaultRuleset))

        val holdem = registry.getPreset("texas-holdem")!!
        val shallow = GameTimeEstimator.estimate(holdem, holdem.defaultRuleset.copy(startingPlayChips = 20L))
        assertTrue(shallow.adjustedMaxMinutes < holdem.estimatedDuration.maxMinutes)
        assertTrue("shown as a shorter game: ${shallow.deltaSummary}", shallow.deltaMinutes < 0 && shallow.deltaSummary != null)
    }

    @Test
    fun theRangeIsWordedForShortExactAndOpenEndedGames() {
        fun worded(min: Int, max: Int) = GameTimeEstimator.estimate(registry.getPreset("hearts")!!)
            .copy(adjustedMinMinutes = min, adjustedMaxMinutes = max).formattedRange
        val texts = listOf(worded(3, 9), worded(20, 20), worded(20, 35), worded(95, 130))
        assertEquals("each kind has its own wording: $texts", 4, texts.toSet().size)
        assertTrue(texts[1], "20" in texts[1])
        assertTrue(texts[2], "20" in texts[2] && "35" in texts[2])
        assertTrue(texts[3], "95" in texts[3] && "130" !in texts[3])
    }
}
