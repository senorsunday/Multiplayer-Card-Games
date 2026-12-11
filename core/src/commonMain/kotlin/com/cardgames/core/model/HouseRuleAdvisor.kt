package com.cardgames.core.model

import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import kotlin.random.Random

/** One lobby notice about the chosen rules: [blocking] notices stop the table from starting. */
data class RuleAdvice(
    val id: String,
    val blocking: Boolean,
    val message: String
)

/**
 * Reviews a lobby's chosen rules before the deal (rules review, December 2026).
 *
 * - [visibleSpecs] drops family-wide house rules that do nothing for this preset (slap rules on
 *   Speed, Blackjack payouts on Hold'em, Muggins with no claim step), so every toggle shown changes play.
 * - [review] returns blocking problems (the table cannot be dealt, or the game cannot finish)
 *   and warnings that say how a rule tilts the game when it only unbalances it.
 */
object HouseRuleAdvisor {

    private const val SECTION = "ruleAdvice"

    /** Engine a preset runs, mirroring TableMatchController's dispatch. */
    internal enum class EngineKind {
        TRICK, POKER, BLACKJACK, TRUCO, MATCHING, CLIMBING, DURAK, FISHING, RATSCREW, SPEED, WAR,
        RUMMY, CHEAT, GO_FISH, GOLF, THIRTY_ONE, CUCKOO, CRIBBAGE, SEVENS, NINETY_NINE, COMPENDIUM
    }

    internal fun engineKind(preset: PresetMetadata): EngineKind {
        val id = preset.id
        val rules = preset.defaultRuleset
        return when (preset.familyId) {
            PokerVyingEngine.FAMILY_ID -> when {
                BlackjackTableSubEngine.isBlackjackPreset(id) -> EngineKind.BLACKJACK
                TrucoTableSubEngine.isTrucoPreset(id) -> EngineKind.TRUCO
                else -> EngineKind.POKER
            }
            SheddingClimbingEngine.FAMILY_ID -> {
                val mode = rules.stringRule("mode", "MATCHING_SHEDDING")
                when {
                    mode == "ATTACK_DEFEND_DURAK" || id.contains("durak") -> EngineKind.DURAK
                    mode == "COMBO_CLIMBING" -> EngineKind.CLIMBING
                    else -> EngineKind.MATCHING
                }
            }
            FishingEngine.FAMILY_ID -> EngineKind.FISHING
            RealTimeReflexEngine.FAMILY_ID -> when (id) {
                in SpeedSubEngine.PRESET_IDS -> EngineKind.SPEED
                in WarSubEngine.PRESET_IDS -> EngineKind.WAR
                else -> EngineKind.RATSCREW
            }
            RummyMeldingEngine.FAMILY_ID -> EngineKind.RUMMY
            BluffingSocialEngine.FAMILY_ID -> if (id in GoFishSubEngine.PRESET_IDS) EngineKind.GO_FISH else EngineKind.CHEAT
            MemoryGridEngine.FAMILY_ID -> when (id) {
                in ThirtyOneSubEngine.PRESET_IDS -> EngineKind.THIRTY_ONE
                in CuckooSubEngine.PRESET_IDS -> EngineKind.CUCKOO
                else -> EngineKind.GOLF
            }
            LayoutAddingEngine.FAMILY_ID -> when (id) {
                in CribbageSubEngine.PRESET_IDS -> EngineKind.CRIBBAGE
                in SevensSubEngine.PRESET_IDS -> EngineKind.SEVENS
                else -> EngineKind.NINETY_NINE
            }
            CompendiumEngine.FAMILY_ID -> EngineKind.COMPENDIUM
            else -> EngineKind.TRICK
        }
    }

    /** House rules that no engine applies yet; showing them would promise a change that never happens. */
    private val NON_FUNCTIONAL_KEYS = setOf("mugginsEnabled")

    private val SLAP_KEYS = setOf("slapDoubles", "slapSandwich", "slapTopBottom", "slapTens", "slapMarriage", "falseSlapBurn")
    private val MATCHING_KEYS = setOf("stackDrawPenalties", "jumpInEnabled", "sevenSwapHands", "zeroRotateHands")
    private val POKER_ONLY_KEYS = setOf("bettingLimit", "rankingSystem", "straddleEnabled", "runItTwice", "deucesWild", "jokersWild", "oneEyedJacksWild")
    private val HANAFUDA_KEYS = setOf("viewingYakuEnabled", "doubleAtSevenPoints")

    /** Whether [key] changes anything for [preset]; keys a family shares with presets on other engines are dropped. */
    fun isRelevant(preset: PresetMetadata, key: String): Boolean {
        if (key in NON_FUNCTIONAL_KEYS) return false
        val kind = engineKind(preset)
        val rules = preset.defaultRuleset
        return when (key) {
            in SLAP_KEYS -> kind == EngineKind.RATSCREW
            "speedWrapAround" -> kind == EngineKind.SPEED
            "warFaceDownCount" -> kind == EngineKind.WAR && !rules.boolRule("pictureCardBank", false)
            in MATCHING_KEYS -> kind == EngineKind.MATCHING && when (key) {
                // 0s only exist in the 4-color action pack.
                "zeroRotateHands" -> rules.deckSystemId == DeckSystemIds.FOUR_COLOR_ACTION_108
                else -> true
            }
            "revolutionEnabled" -> kind == EngineKind.CLIMBING
            "durakPassingEnabled" -> kind == EngineKind.DURAK
            "cribbageTarget", "skunkScoringEnabled" -> kind == EngineKind.CRIBBAGE
            "anchorRank" -> kind == EngineKind.SEVENS
            "bustCeiling" -> kind == EngineKind.NINETY_NINE
            "cancelMatchingColumns", "redKingsNegativeOne", "snapDiscardEnabled" -> kind == EngineKind.GOLF
            in HANAFUDA_KEYS -> rules.deckSystemId == DeckSystemIds.HANAFUDA_48
            "scopaSweepBonus" -> kind == EngineKind.FISHING && rules.deckSystemId != DeckSystemIds.HANAFUDA_48
            "blackjackPayout" -> kind == EngineKind.BLACKJACK
            in POKER_ONLY_KEYS -> if (preset.familyId == PokerVyingEngine.FAMILY_ID) kind == EngineKind.POKER else true
            "shootTheMoonMode" -> rules.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name
            "screwTheDealer" -> rules.stringRule("scoringMode", "") == ScoringMode.EXACT_BID_OH_HELL.name
            "autoBurnFourOfAKind", "challengePenaltyWholePile", "maxCardsPerClaim" -> kind == EngineKind.CHEAT
            else -> true
        }
    }

    /** The preset's house rules that actually change play, in their declared order. */
    fun visibleSpecs(preset: PresetMetadata): List<HouseRuleSpec> =
        preset.houseRuleSpecs.filter { isRelevant(preset, it.key) }

    /** Specific rule values that tilt a game, with the advice key that explains how. */
    private data class Tilt(val key: String, val value: String, val adviceKey: String)

    private val TILTS = listOf(
        Tilt("stackDrawPenalties", "true", "stackDrawPenalties"),
        Tilt("jumpInEnabled", "true", "jumpInEnabled"),
        Tilt("sevenSwapHands", "true", "sevenSwapHands"),
        Tilt("zeroRotateHands", "true", "zeroRotateHands"),
        Tilt("revolutionEnabled", "true", "revolutionOn"),
        Tilt("revolutionEnabled", "false", "revolutionOff"),
        Tilt("challengePenaltyWholePile", "false", "challengeLastPlayOnly"),
        Tilt("autoBurnFourOfAKind", "false", "noAutoBurn"),
        Tilt("maxCardsPerClaim", "2", "smallClaims"),
        Tilt("maxCardsPerClaim", "3", "smallClaims"),
        Tilt("goFishNoBluff", "false", "goFishBluff"),
        Tilt("goFishTwoCardBooks", "true", "goFishPairs"),
        Tilt("mustFollowSuit", "false", "noFollowSuit"),
        Tilt("mustBreakTrump", "false", "trumpAnytime"),
        Tilt("falseSlapBurn", "0", "noFalseSlapPenalty"),
        Tilt("bettingLimit", "NO_LIMIT", "noLimitBetting"),
        Tilt("deucesWild", "true", "wildCards"),
        Tilt("jokersWild", "true", "wildCards"),
        Tilt("oneEyedJacksWild", "true", "wildCards")
    )

    private fun ruleValue(preset: PresetMetadata, ruleset: Ruleset, key: String): String? =
        ruleset.houseRules[key]
            ?: preset.defaultRuleset.houseRules[key]
            ?: preset.houseRuleSpecs.firstOrNull { it.key == key }?.defaultValue

    private fun defaultValue(preset: PresetMetadata, key: String): String? =
        preset.defaultRuleset.houseRules[key] ?: preset.houseRuleSpecs.firstOrNull { it.key == key }?.defaultValue

    /** Blocking problems first, then warnings; empty when the rules play as the game was balanced. */
    fun review(preset: PresetMetadata, ruleset: Ruleset, seatCount: Int, localeTag: String = "en"): List<RuleAdvice> {
        val result = mutableListOf<RuleAdvice>()
        blockingIssue(preset, ruleset, seatCount, localeTag)?.let { result += it }

        val defaults = preset.defaultRuleset
        val nativeSuits = AdventurousHouseRules.defaultSuitsForDeck(ruleset.deckSystemId)
        val activeSuits = AdventurousHouseRules.effectiveSuits(ruleset)
        if (ruleset.deckSystemId != defaults.deckSystemId) {
            result += warn("deckSwap", localeTag)
        }
        val extraCopies = ruleset.deckCopiesOverride
        if (extraCopies != null && extraCopies > (defaults.deckCopiesOverride ?: defaults.houseRules["deckCopies"]?.toIntOrNull() ?: 1)) {
            result += warn("extraDecks", localeTag)
        }
        if (nativeSuits.isNotEmpty() && AdventurousHouseRules.parseCustomSuits(ruleset).isNotEmpty()) {
            when {
                activeSuits.size > nativeSuits.size -> result += warn("moreSuits", localeTag)
                activeSuits.size < nativeSuits.size -> result += warn("fewerSuits", localeTag)
            }
        }
        if (ruleset.boolRule("reverseRankOrder", false) && !defaults.boolRule("reverseRankOrder", false)) {
            result += warn("reverseRank", localeTag)
        }
        val seen = mutableSetOf<String>()
        for (tilt in TILTS) {
            if (!isRelevant(preset, tilt.key)) continue
            // Only rules the preset actually offers, or already sets, can tilt it.
            if (preset.houseRuleSpecs.none { it.key == tilt.key } && tilt.key !in defaults.houseRules) continue
            val current = ruleValue(preset, ruleset, tilt.key) ?: continue
            if (current == defaultValue(preset, tilt.key)) continue
            if (current == tilt.value && seen.add(tilt.adviceKey)) result += warn(tilt.adviceKey, localeTag)
        }
        return result
    }

    /** The first reason this table cannot be played, or null when it can. */
    fun blockingIssue(preset: PresetMetadata, ruleset: Ruleset, seatCount: Int, localeTag: String = "en"): RuleAdvice? {
        if (engineKind(preset) == EngineKind.GO_FISH && !goFishDeckWorks(ruleset)) {
            return RuleAdvice("goFishFourSuits", blocking = true, message = GameplayLocalization.text(SECTION, "goFishFourSuits", localeTag))
        }
        val dealError = runCatching {
            TableMatchController(
                matchId = "rules-check",
                preset = preset,
                ruleset = ruleset,
                playMode = PlayMode.SOLO_AI,
                seats = (0 until seatCount).map { Seat(it, "check-$it", "Player ${it + 1}", isAi = true) },
                rng = Random(seatCount.toLong() * 7919L + preset.id.hashCode())
            )
        }.exceptionOrNull() ?: return null
        val message = dealError.message.orEmpty()
        val adviceKey = if ("fewer than" in message || "cannot supply" in message || "not enough" in message.lowercase()) {
            "notEnoughCards"
        } else {
            "cannotDeal"
        }
        return RuleAdvice(adviceKey, blocking = true, message = GameplayLocalization.format(SECTION, adviceKey, localeTag, seatCount))
    }

    /** Go Fish books need every rank in a full set of suits and no unmatched Jokers. */
    fun goFishDeckWorks(ruleset: Ruleset): Boolean {
        if (ruleset.deckSystemId in setOf(DeckSystemIds.FRENCH_54_JOKERS, DeckSystemIds.FIVE_SUIT_65)) return false
        val suits = AdventurousHouseRules.effectiveSuits(ruleset).size
        return if (ruleset.boolRule("goFishTwoCardBooks", false)) suits >= 2 && suits % 2 == 0 else suits == 4
    }

    private fun warn(key: String, localeTag: String) =
        RuleAdvice(key, blocking = false, message = GameplayLocalization.text(SECTION, key, localeTag))
}
