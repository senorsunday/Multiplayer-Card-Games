package com.cardgames.core.catalog

import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.games.MatchRules
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.HouseRuleFormatter
import com.cardgames.core.model.MatchMode
import com.cardgames.core.model.Ruleset
import kotlin.math.roundToInt

/**
 * Dynamic session duration estimate adjusted from a preset's baseline [EstimatedDuration]
 * based on active house rules, deck swaps/copies, custom suits, match mode, turn timer, and seat count.
 */
data class AdjustedTimeEstimate(
    val baseDuration: EstimatedDuration,
    val adjustedMinMinutes: Int,
    val adjustedMaxMinutes: Int,
    val adjustedBucket: EstimatedDuration,
    val isAdjusted: Boolean,
    val deltaMinutes: Int,
    val factors: List<String>
) {
    val formattedRange: String
        get() = formattedRange("en")

    fun formattedRange(localeTag: String): String = when {
        adjustedMaxMinutes <= 10 && adjustedMinMinutes <= 5 ->
            GameplayLocalization.time("underTenMin", localeTag)
        adjustedMinMinutes >= 90 ->
            GameplayLocalization.time("plusMinFormat", localeTag, adjustedMinMinutes)
        adjustedMinMinutes == adjustedMaxMinutes ->
            GameplayLocalization.time("approxMinFormat", localeTag, adjustedMinMinutes)
        else ->
            GameplayLocalization.time("rangeMinFormat", localeTag, adjustedMinMinutes, adjustedMaxMinutes)
    }

    val deltaSummary: String?
        get() = deltaSummary("en")

    fun deltaSummary(localeTag: String): String? = when {
        !isAdjusted || deltaMinutes == 0 -> null
        deltaMinutes > 0 -> GameplayLocalization.time("deltaPlusFormat", localeTag, deltaMinutes)
        else -> GameplayLocalization.time("deltaMinusFormat", localeTag, deltaMinutes)
    }
}

/**
 * Pure-Kotlin estimator computing how house rule changes, deck adjustments, custom suits,
 * match mode, turn timers, and seat counts shift a game's estimated play time.
 */
object GameTimeEstimator {

    fun estimate(
        preset: PresetMetadata,
        ruleset: Ruleset = preset.defaultRuleset,
        seatCount: Int? = null,
        localeTag: String = "en"
    ): AdjustedTimeEstimate {
        val base = preset.estimatedDuration
        val defaultRuleset = preset.defaultRuleset
        var multiplier = 1.0
        val factors = mutableListOf<String>()

        // 1. Seat count relative to preset's typical default seat count
        val defaultSeats = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
        if (seatCount != null && seatCount != defaultSeats) {
            val seatDiff = seatCount - defaultSeats
            val seatFactor = if (seatDiff > 0) {
                (1.0 + seatDiff * 0.08).coerceAtMost(1.65)
            } else {
                (1.0 + seatDiff * 0.06).coerceAtLeast(0.75)
            }
            multiplier *= seatFactor
            factors += GameplayLocalization.time("seatsFormat", localeTag, seatCount)
        }

        // 2. Match mode (Structured vs Drop-In)
        if (ruleset.matchMode != defaultRuleset.matchMode) {
            if (ruleset.matchMode == MatchMode.DROP_IN) {
                multiplier *= 0.75
                factors += GameplayLocalization.time("dropInTable", localeTag)
            } else {
                multiplier *= 1.25
                factors += GameplayLocalization.time("structuredMatch", localeTag)
            }
        }

        // 3. Turn timer
        if (ruleset.turnTimer.enabled) {
            val sec = ruleset.turnTimer.secondsPerTurn
            when {
                sec <= 15 -> {
                    multiplier *= 0.80
                    factors += GameplayLocalization.time("fastTimerFormat", localeTag, sec)
                }
                sec <= 30 -> {
                    multiplier *= 0.90
                    factors += GameplayLocalization.time("timerFormat", localeTag, sec)
                }
            }
        }

        // 4. Deck copies override (multi-deck chaos)
        // Same precedence as the controller: explicit override, then the preset's deckCopies house rule, then one pack.
        // Auto copies resolve the way the deal sizes them, so picking the count Auto would use changes nothing.
        val sizingSeats = seatCount ?: preset.recommendedPlayers.minOrNull() ?: preset.minPlayers
        fun copiesOf(r: Ruleset): Int = r.deckCopiesOverride ?: r.houseRules["deckCopies"]?.toIntOrNull()
            ?: runCatching {
                val (perSeat, reserve, _) = com.cardgames.core.engine.TableMatchController.deckSizingFor(preset, r, sizingSeats)
                com.cardgames.core.deck.DeckScaler.buildScaledDeck(
                    r.deckSystemId, sizingSeats, perSeat, reserve, null, AdventurousHouseRules.parseCustomSuits(r)
                ).copies
            }.getOrDefault(1)
        val defaultCopies = copiesOf(defaultRuleset)
        val activeCopies = copiesOf(ruleset)
        if (activeCopies != defaultCopies) {
            val copyFactor = (1.0 + (activeCopies - defaultCopies) * 0.35).coerceIn(0.65, 2.40)
            multiplier *= copyFactor
            factors += if (activeCopies == 1) {
                GameplayLocalization.time("oneDeck", localeTag)
            } else {
                GameplayLocalization.time("multiDecksFormat", localeTag, activeCopies)
            }
        }

        // 5. Deck type swap (pack size ratio damped to avoid extreme swings)
        if (ruleset.deckSystemId != defaultRuleset.deckSystemId) {
            val basePack = runCatching { DeckSystems.get(defaultRuleset.deckSystemId).singlePackSize }.getOrDefault(52)
            val newPack = runCatching { DeckSystems.get(ruleset.deckSystemId).singlePackSize }.getOrDefault(basePack)
            if (basePack > 0 && newPack != basePack) {
                val ratio = newPack.toDouble() / basePack.toDouble()
                val deckFactor = (1.0 + (ratio - 1.0) * 0.50).coerceIn(0.65, 1.50)
                multiplier *= deckFactor
                factors += GameplayLocalization.time("cardDeckFormat", localeTag, newPack)
            }
        }

        // 6. Custom suits override (up to 17 suits)
        val customSuits = AdventurousHouseRules.parseCustomSuits(ruleset)
        if (customSuits.isNotEmpty()) {
            val baseSuitCount = AdventurousHouseRules.defaultSuitsForDeck(ruleset.deckSystemId)
                .size.takeIf { it > 0 } ?: 4
            if (customSuits.size != baseSuitCount) {
                val suitRatio = customSuits.size.toDouble() / baseSuitCount.toDouble()
                val suitFactor = (1.0 + (suitRatio - 1.0) * 0.40).coerceIn(0.65, 2.35)
                multiplier *= suitFactor
                factors += GameplayLocalization.time("customSuitsFormat", localeTag, customSuits.size)
            }
        }

        // 7. Poker / Betting bankroll depth & bankruptcy mode
        if (preset.familyId == PokerVyingEngine.FAMILY_ID) {
            val defaultChips = defaultRuleset.startingPlayChips
            val activeChips = ruleset.startingPlayChips
            val betChanged = PokerVyingEngine.effectiveStartingBet(ruleset) != PokerVyingEngine.effectiveStartingBet(defaultRuleset)
            if ((activeChips != defaultChips || betChanged) && activeChips > 0L) {
                val startingBet = PokerVyingEngine.effectiveStartingBet(ruleset).coerceAtLeast(1L)
                val stackMultiple = activeChips.toDouble() / startingBet.toDouble()
                val defaultBet = PokerVyingEngine.effectiveStartingBet(defaultRuleset).coerceAtLeast(1L)
                val defaultMultiple = defaultChips.toDouble() / defaultBet.toDouble()
                // Only a stack deeper (or shallower) than the preset's own default changes the estimate.
                when {
                    stackMultiple >= 100.0 && stackMultiple > defaultMultiple -> {
                        multiplier *= 1.25
                        factors += GameplayLocalization.time("deepStacks", localeTag)
                    }
                    stackMultiple <= 20.0 && stackMultiple < defaultMultiple -> {
                        multiplier *= 0.78
                        factors += GameplayLocalization.time("shortStacks", localeTag)
                    }
                }
            }
            val defaultBankruptcy = defaultRuleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
            val activeBankruptcy = ruleset.stringRule("bankruptcyMode", defaultBankruptcy)
            if (activeBankruptcy != defaultBankruptcy) {
                when (activeBankruptcy) {
                    "ELIMINATE" -> {
                        multiplier *= 0.88
                        factors += GameplayLocalization.time("elimination", localeTag)
                    }
                    "UNLIMITED_REBUY", "BANK_LOAN", "PEER_LOAN", "PEER_OR_BANK_LOAN" -> {
                        multiplier *= 1.15
                        factors += GameplayLocalization.time("rebuysLoans", localeTag)
                    }
                }
            }
        }

        // 8. Individual house rules differing from the preset's defaults
        val allRuleKeys = (defaultRuleset.houseRules.keys + ruleset.houseRules.keys + preset.houseRuleSpecs.map { it.key }).distinct()
        var slapDelta = 0
        for (key in allRuleKeys) {
            if (key == AdventurousHouseRules.CUSTOM_SUITS_RULE_KEY || key == "bankruptcyMode") continue
            val specDefault = preset.houseRuleSpecs.firstOrNull { it.key == key }?.defaultValue
            val baseVal = defaultRuleset.houseRules[key] ?: specDefault ?: continue
            val curVal = ruleset.houseRules[key] ?: specDefault ?: continue
            if (curVal == baseVal) continue

            when (key) {
                "cribbageTarget" -> {
                    val b = baseVal.toDoubleOrNull() ?: 121.0
                    val c = curVal.toDoubleOrNull() ?: b
                    if (b > 0 && c > 0) {
                        val f = (0.15 + 0.85 * (c / b)).coerceIn(0.45, 1.80)
                        multiplier *= f
                        factors += GameplayLocalization.time("ptTargetFormat", localeTag, c.roundToInt())
                    }
                }
                // Matches played to a total, a number of Deals, or until the lives run out. 0 plays on until the
                // Players stop, so it has no length of its own to compare.
                "matchTarget", "matchTargetPoints", "winningLead", "poolSize", "tokensToWin", "cucumberLimit",
                "lives", "dealsPerMatch", "roundsPerMatch" -> {
                    val b = baseVal.toDoubleOrNull() ?: 0.0
                    val c = curVal.toDoubleOrNull() ?: 0.0
                    if (b > 0 && c > 0) {
                        multiplier *= (0.15 + 0.85 * (c / b)).coerceIn(0.45, 1.80)
                        factors += GameplayLocalization.time("targetFormat", localeTag, c.roundToInt())
                    }
                }
                // Shares of a full Match measured over simulated Matches of the games that offer these rules.
                MatchRules.DEAL_LIMIT -> {
                    val most = curVal.toIntOrNull() ?: 0
                    if (most > 0) {
                        multiplier *= when {
                            most <= 4 -> 0.60
                            most <= 8 -> 0.80
                            most <= 12 -> 0.92
                            else -> 1.0
                        }
                        factors += "${HouseRuleFormatter.formatRuleKeyTitle(key, "Deal Limit", localeTag)}: $most"
                    }
                }
                MatchRules.GOLDEN_DEAL -> {
                    val every = curVal.toIntOrNull() ?: 0
                    if (every > 0) {
                        multiplier *= if (every <= 3) 0.78 else 0.87
                        factors += HouseRuleFormatter.formatRuleKeyTitle(key, "Golden Deal", localeTag)
                    }
                }
                MatchRules.CATCH_UP -> {
                    if (curVal.equals("true", true)) {
                        // Extra points end a race sooner; lighter penalties keep everyone in it for longer.
                        multiplier *= if (MatchRules.isPenaltyRace(preset.id)) 1.30 else 0.87
                        factors += HouseRuleFormatter.formatRuleKeyTitle(key, "Catch-Up Bonus", localeTag)
                    }
                }
                MatchRules.MERCY -> {
                    val share = curVal.toIntOrNull() ?: 0
                    if (share > 0) {
                        multiplier *= if (share <= 50) 0.85 else 0.95
                        factors += HouseRuleFormatter.formatRuleKeyTitle(key, "Mercy Rule", localeTag)
                    }
                }
                "contractsEach", "finalLevel" -> {
                    // Levels are counted from 2, so 14 is thirteen of them.
                    val from = if (key == "finalLevel") 1.0 else 0.0
                    val b = (baseVal.toDoubleOrNull() ?: 0.0) - from
                    val c = (curVal.toDoubleOrNull() ?: 0.0) - from
                    if (b > 0 && c > 0) {
                        multiplier *= (0.15 + 0.85 * (c / b)).coerceIn(0.45, 1.80)
                        factors += "${HouseRuleFormatter.formatRuleKeyTitle(key, key, localeTag)}: $curVal"
                    }
                }
                "bustCeiling" -> {
                    val b = baseVal.toDoubleOrNull() ?: 21.0
                    val c = curVal.toDoubleOrNull() ?: b
                    if (b > 0 && c > 0) {
                        val f = (1.0 + ((c / b) - 1.0) * 0.40).coerceIn(0.75, 1.40)
                        multiplier *= f
                        factors += GameplayLocalization.time("targetFormat", localeTag, c.roundToInt())
                    }
                }
                "knockThreshold" -> {
                    val b = baseVal.toIntOrNull() ?: 10
                    val c = curVal.toIntOrNull() ?: b
                    if (c < b) {
                        multiplier *= if (c == 0) 1.25 else 1.12
                        val spec = preset.houseRuleSpecs.firstOrNull { it.key == key }
                        factors += if (spec != null) {
                            HouseRuleFormatter.formatOptionLabel(spec, c.toString(), localeTag)
                        } else if (c == 0) {
                            "0 (Gin Only)"
                        } else {
                            "≤ $c"
                        }
                    } else if (c > b) {
                        multiplier *= 0.90
                        factors += GameplayLocalization.time("higherKnockFormat", localeTag, c)
                    }
                }
                "bettingLimit" -> {
                    when (curVal.uppercase()) {
                        "NO_LIMIT" -> {
                            multiplier *= 0.85
                            factors += GameplayLocalization.time("noLimitPace", localeTag)
                        }
                        "FIXED_LIMIT" -> {
                            multiplier *= 1.18
                            factors += GameplayLocalization.time("fixedLimitPace", localeTag)
                        }
                        "POT_LIMIT" -> {
                            multiplier *= 1.04
                            factors += GameplayLocalization.time("potLimitPace", localeTag)
                        }
                    }
                }
                "warFaceDownCount" -> {
                    val b = baseVal.toIntOrNull() ?: 3
                    val c = curVal.toIntOrNull() ?: b
                    if (c > b) {
                        multiplier *= 0.82
                        factors += GameplayLocalization.time("cardWarsFormat", localeTag, c)
                    } else if (c < b) {
                        multiplier *= 1.25
                        factors += GameplayLocalization.time("cardWarsFormat", localeTag, c)
                    }
                }
                "stackDrawPenalties" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 1.20
                        factors += GameplayLocalization.time("stackedDraws", localeTag)
                    } else {
                        multiplier *= 0.88
                        factors += GameplayLocalization.time("noDrawStacking", localeTag)
                    }
                }
                "jumpInEnabled" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 0.85
                        factors += GameplayLocalization.time("jumpIn", localeTag)
                    } else {
                        multiplier *= 1.10
                    }
                }
                "sevenSwapHands", "zeroRotateHands" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 1.12
                        factors += HouseRuleFormatter.formatShortLabelByKey(
                            key,
                            if (key == "sevenSwapHands") "7-Swap hands" else "0-Rotate hands",
                            localeTag
                        )
                    }
                }
                "durakPassingEnabled" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 1.15
                        factors += GameplayLocalization.time("attackPassing", localeTag)
                    } else {
                        multiplier *= 0.90
                        factors += GameplayLocalization.time("noPassing", localeTag)
                    }
                }
                "runItTwice" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 1.10
                        factors += GameplayLocalization.time("runItTwice", localeTag)
                    }
                }
                "straddleEnabled" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 0.90
                        factors += GameplayLocalization.time("straddle", localeTag)
                    }
                }
                "doublingEnabled", "doubleAtSevenPoints", "skunkScoringEnabled" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 0.88
                        factors += GameplayLocalization.time("doublingSkunk", localeTag)
                    } else {
                        multiplier *= 1.12
                    }
                }
                "challengePenaltyWholePile" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 1.20
                        factors += GameplayLocalization.time("wholePilePenalty", localeTag)
                    } else {
                        multiplier *= 0.88
                    }
                }
                "deucesWild", "jokersWild", "oneEyedJacksWild" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 0.92
                        factors += GameplayLocalization.time("wildCards", localeTag)
                    } else {
                        multiplier *= 1.06
                    }
                }
                "revolutionEnabled", "dealerChoosesContract", "reverseRankOrder" -> {
                    if (curVal.equals("true", true)) {
                        multiplier *= 1.08
                        factors += when (key) {
                            "revolutionEnabled" -> HouseRuleFormatter.formatRuleKeyTitle("revolutionEnabled", "Revolutions", localeTag)
                            "dealerChoosesContract" -> HouseRuleFormatter.formatRuleKeyTitle("dealerChoosesContract", "Dealer contract", localeTag)
                            else -> GameplayLocalization.tableUi("reverseRankLabel", localeTag)
                        }
                    }
                }
                "slapDoubles", "slapSandwich", "slapTens", "slapMarriage", "slapTopBottom" -> {
                    if (curVal.equals("true", true)) slapDelta++ else slapDelta--
                }
            }
        }
        if (slapDelta != 0) {
            val slapFactor = (1.0 - slapDelta * 0.06).coerceIn(0.75, 1.25)
            multiplier *= slapFactor
            factors += HouseRuleFormatter.formatGroupIdTitle("slap", "Slap Rules", localeTag)
        }

        val clampedMultiplier = multiplier.coerceIn(0.40, 3.0)
        // Every multiplier change counts, even from a rule branch that adds no explanation factor.
        val hasChange = kotlin.math.abs(clampedMultiplier - 1.0) >= 0.03

        val adjMin: Int
        val adjMax: Int
        if (!hasChange) {
            adjMin = base.minMinutes
            adjMax = base.maxMinutes
        } else {
            val rawMin = (base.minMinutes * clampedMultiplier).roundToInt().coerceAtLeast(2)
            val rawMax = (base.maxMinutes * clampedMultiplier).roundToInt().coerceAtLeast(rawMin + 2)
            val snappedMin = if (rawMin >= 45) ((rawMin + 2) / 5) * 5 else rawMin
            var snappedMax = if (rawMax >= 45) ((rawMax + 2) / 5) * 5 else rawMax
            if (clampedMultiplier > 1.0 && snappedMax <= base.maxMinutes) {
                snappedMax = base.maxMinutes + 1
            } else if (clampedMultiplier < 1.0 && base.maxMinutes > 4 && snappedMax >= base.maxMinutes) {
                snappedMax = (base.maxMinutes - 1).coerceAtLeast(snappedMin + 1)
            }
            adjMin = snappedMin.coerceAtLeast(2)
            adjMax = snappedMax.coerceAtLeast(adjMin + 2)
        }

        val baseMid = (base.minMinutes + base.maxMinutes) / 2.0
        val adjMid = (adjMin + adjMax) / 2.0
        val deltaMinutes = if (!hasChange) 0 else (adjMid - baseMid).roundToInt()

        val adjustedBucket = when {
            adjMax <= 10 -> EstimatedDuration.QUICK
            adjMax <= 20 -> EstimatedDuration.SHORT
            adjMax <= 35 -> EstimatedDuration.MEDIUM
            adjMax <= 65 -> EstimatedDuration.LONG
            else -> EstimatedDuration.EXTENDED
        }

        return AdjustedTimeEstimate(
            baseDuration = base,
            adjustedMinMinutes = adjMin,
            adjustedMaxMinutes = adjMax,
            adjustedBucket = adjustedBucket,
            isAdjusted = hasChange,
            deltaMinutes = deltaMinutes,
            factors = factors.distinct().take(4)
        )
    }
}
