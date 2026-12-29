package com.cardgames.core.model

import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.games.MatchRules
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

    /** House rules that no engine applies yet; showing them would promise a change that never happens. */
    private val NON_FUNCTIONAL_KEYS = setOf("mugginsEnabled")

    private val SLAP_KEYS = setOf("slapDoubles", "slapSandwich", "slapTopBottom", "slapTens", "slapMarriage", "falseSlapBurn")
    private val MATCHING_KEYS = setOf("stackDrawPenalties", "jumpInEnabled", "sevenSwapHands", "zeroRotateHands")
    private val POKER_ONLY_KEYS = setOf("bettingLimit", "rankingSystem", "straddleEnabled", "runItTwice", "deucesWild", "jokersWild", "oneEyedJacksWild")
    private val HANAFUDA_KEYS = setOf("viewingYakuEnabled", "doubleAtSevenPoints")

    /** Whether [key] changes anything for [preset]; keys a family shares with presets on other engines are dropped. */
    fun isRelevant(preset: PresetMetadata, key: String): Boolean {
        if (key in NON_FUNCTIONAL_KEYS) return false
        GameRegistry.spec(preset.id)?.let { own -> return key in own.keeps || own.houseRules.any { it.key == key } }
        val kind = TableEngineRouting.engineFor(preset)
        val rules = preset.defaultRuleset
        return when (key) {
            in SLAP_KEYS -> kind == TableEngine.RATSCREW
            "speedWrapAround" -> kind == TableEngine.SPEED
            "warFaceDownCount" -> kind == TableEngine.WAR && !rules.boolRule("pictureCardBank", false)
            in MATCHING_KEYS -> kind == TableEngine.MATCHING && when (key) {
                // 0s only exist in the 4-color action pack.
                "zeroRotateHands" -> rules.deckSystemId == DeckSystemIds.FOUR_COLOR_ACTION_108
                else -> true
            }
            "revolutionEnabled" -> kind == TableEngine.CLIMBING
            "durakPassingEnabled" -> kind == TableEngine.DURAK
            "cribbageTarget", "skunkScoringEnabled" -> kind == TableEngine.CRIBBAGE
            "anchorRank" -> kind == TableEngine.SEVENS
            "bustCeiling" -> kind == TableEngine.NINETY_NINE
            "cancelMatchingColumns", "redKingsNegativeOne", "snapDiscardEnabled" -> kind == TableEngine.GOLF
            in HANAFUDA_KEYS -> rules.deckSystemId == DeckSystemIds.HANAFUDA_48
            "scopaSweepBonus" -> kind == TableEngine.FISHING && rules.deckSystemId != DeckSystemIds.HANAFUDA_48
            "blackjackPayout" -> kind == TableEngine.BLACKJACK
            in POKER_ONLY_KEYS -> preset.familyId != PokerVyingEngine.FAMILY_ID || kind == TableEngine.POKER && changesPoker(rules, key)
            "shootTheMoonMode" -> rules.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name
            "screwTheDealer" -> rules.stringRule("scoringMode", "") == ScoringMode.EXACT_BID_OH_HELL.name
            "autoBurnFourOfAKind", "challengePenaltyWholePile", "maxCardsPerClaim" -> kind == TableEngine.CHEAT
            else -> true
        }
    }

    /** Some rules of the poker family need blinds, a shared board or a high hand, which not every poker game has. */
    private fun changesPoker(rules: Ruleset, key: String): Boolean = when (key) {
        "straddleEnabled" -> !PokerVyingEngine.isStudRuleset(rules)
        "runItTwice" -> PokerVyingEngine.usesCommunityBoard(rules)
        "oneEyedJacksWild" -> PokerVyingEngine.playsWildCards(rules)
        // Short-Deck is played without deuces, and its pack has no Jokers to add.
        "deucesWild", "jokersWild" -> PokerVyingEngine.playsWildCards(rules) && rules.deckSystemId == DeckSystemIds.FRENCH_52
        else -> true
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
        Tilt("oneEyedJacksWild", "true", "wildCards"),
        Tilt(MatchRules.GOLDEN_DEAL, "3", "goldenDeal"),
        Tilt(MatchRules.GOLDEN_DEAL, "5", "goldenDeal"),
        Tilt(MatchRules.CATCH_UP, "true", "catchUp"),
        Tilt(MatchRules.DEAL_LIMIT, "4", "shortMatch")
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
        // A built game has no standard rules its parts could stray from.
        if (GameBuilder.isBuilt(preset.id)) return result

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
        if (TableEngineRouting.engineFor(preset) == TableEngine.GO_FISH && !goFishDeckMakesFullBooks(ruleset)) {
            result += warn("goFishFourSuits", localeTag)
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
        // Sevens rows hold one card per rank: a second copy of a card already on its row can never be played.
        val copies = ruleset.deckCopiesOverride ?: ruleset.houseRules["deckCopies"]?.toIntOrNull() ?: 1
        if (copies > 1 && TableEngineRouting.engineFor(preset, ruleset) == TableEngine.SEVENS) {
            return RuleAdvice("duplicateLayoutCards", blocking = true, message = GameplayLocalization.text(SECTION, "duplicateLayoutCards", localeTag))
        }
        GameBuilder.clash(ruleset)?.let { (a, b) ->
            return RuleAdvice("rankClash", blocking = true, message = GameplayLocalization.format(SECTION, "rankClash", localeTag,
                HouseRuleFormatter.formatRuleTitle(a, localeTag), HouseRuleFormatter.formatRuleTitle(b, localeTag)))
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

    /**
     * Whether every card can end up in a book, using the book size the engine itself picks for this
     * deck ([GoFishSubEngine.bookSizeFor]). Jokers never book, and a rank count that isn't a multiple
     * of the book size leaves cards over.
     */
    fun goFishDeckMakesFullBooks(ruleset: Ruleset): Boolean {
        if (ruleset.deckSystemId in setOf(DeckSystemIds.FRENCH_54_JOKERS, DeckSystemIds.FIVE_SUIT_65)) return false
        val suits = AdventurousHouseRules.effectiveSuits(ruleset).size
        if (suits <= 0) return false
        val bookSize = GoFishSubEngine.bookSizeFor(ruleset, mapOf(0 to suits))
        return suits % bookSize == 0
    }

    private fun warn(key: String, localeTag: String) =
        RuleAdvice(key, blocking = false, message = GameplayLocalization.text(SECTION, key, localeTag))
}
