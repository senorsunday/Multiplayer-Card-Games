package com.cardgames.core

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.Ruleset

/**
 * The switches the shared family engines read for presets that now play their own game (see
 * `com.cardgames.core.games`), so those engines can still be tested on their own.
 */
internal fun familyEngineRules(preset: PresetMetadata): Ruleset =
    preset.defaultRuleset.copy(houseRules = preset.defaultRuleset.houseRules + switches[preset.id].orEmpty())

private val switches: Map<String, Map<String, String>> = mapOf(
    "hearts" to mapOf("scoringMode" to "HEARTS_AVOIDANCE", "trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "mustBreakTrump" to "true"),
    "euchre" to mapOf("bowersEnabled" to "true"),
    "skat" to mapOf("aceTenPointOrder" to "true"),
    "belote" to mapOf("aceTenPointOrder" to "true"),
    "briscola" to mapOf("mustFollowSuit" to "false", "aceTenPointOrder" to "true", "scoringMode" to "CARD_POINTS_BRISCOLA"),
    "pusoy-dos" to mapOf("mode" to "COMBO_CLIMBING", "suitTiebreakerOrder" to "DIAMONDS_HIGH"),
    "tonk" to mapOf("tonkAutoWin" to "49"),
    "canasta" to mapOf("deucesWild" to "true", "jokersWild" to "true", "frozenPileEnabled" to "true"),
    "oklahoma-gin" to mapOf("upcardSetsKnockLimit" to "true", "spadeUpcardDoublesScore" to "true"),
    "color-shift" to mapOf("mode" to "MATCHING_SHEDDING"),
    "west-african-shapes" to mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "20", "twosDrawTwo" to "true", "fivesDrawThree" to "true"),
    "big-two" to mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "suitTiebreakerOrder" to "SPADES_HIGH", "minStraightLength" to "5"),
    "tien-len" to mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "suitTiebreakerOrder" to "HEARTS_HIGH", "minStraightLength" to "3", "fourOfAKindIsBomb" to "true"),
    "money-floos" to mapOf("pictureCardBank" to "true", "sevenDiamondsSweeps" to "true")
)
