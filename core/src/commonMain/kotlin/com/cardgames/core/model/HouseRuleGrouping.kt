package com.cardgames.core.model

import com.cardgames.core.games.MatchRules

/**
 * Logical grouping of related [HouseRuleSpec] entries for cleaner lobby presentation (Issue #38).
 * When [useNamedToggleButtons] is true, boolean rules in the group are rendered as compact
 * named toggle chips (e.g., card names for Wild Cards, pattern names for Slap Rules).
 */
data class HouseRuleGroup(
    val id: String,
    val title: String,
    val subtitle: String,
    val useNamedToggleButtons: Boolean,
    val specs: List<HouseRuleSpec>
)

object HouseRuleGrouper {

    private val WILD_CARD_KEYS = setOf("deucesWild", "jokersWild", "oneEyedJacksWild")
    private val SLAP_PATTERN_KEYS = setOf("slapDoubles", "slapSandwich", "slapTopBottom", "slapTens", "slapMarriage")
    private val ACTION_RULE_KEYS = setOf(
        "stackDrawPenalties", "jumpInEnabled", "sevenSwapHands", "zeroRotateHands",
        "revolutionEnabled", "durakPassingEnabled"
    )
    private val TRUMP_TRICK_KEYS = setOf("trumpMode", "mustFollowSuit", "mustBreakTrump", "bowersEnabled", "aceTenPointOrder")
    private val BETTING_KEYS = setOf("bettingLimit", "rankingSystem", "bankruptcyMode", "straddleEnabled", "runItTwice", "blackjackPayout")
    private val SCORING_KEYS = setOf(
        "screwTheDealer", "shootTheMoonMode", "knockThreshold", "ginBonus", "undercutBonus",
        "requirePureSequence", "viewingYakuEnabled", "doubleAtSevenPoints", "scopaSweepBonus",
        "cribbageTarget", "mugginsEnabled", "skunkScoringEnabled",
        "cancelMatchingColumns", "redKingsNegativeOne"
    )

    private val MATCH_KEYS = setOf(
        "matchTarget", "dealsPerMatch", "roundsPerMatch", MatchRules.DEAL_LIMIT, MatchRules.GOLDEN_DEAL, MatchRules.CATCH_UP, MatchRules.MERCY
    )

    private val SHORT_BUTTON_LABELS: Map<String, String> = mapOf(
        "deucesWild" to "Deuces (2s)",
        "jokersWild" to "Jokers",
        "oneEyedJacksWild" to "One-Eyed Jacks (J♠ J♥)",
        "slapDoubles" to "Doubles",
        "slapSandwich" to "Sandwich",
        "slapTopBottom" to "Top-Bottom",
        "slapTens" to "Adds to 10",
        "slapMarriage" to "Marriage (K+Q)",
        "stackDrawPenalties" to "Stack +2 / +4",
        "jumpInEnabled" to "Jump-In",
        "sevenSwapHands" to "7 Swap Hands",
        "zeroRotateHands" to "0 Rotate All",
        "revolutionEnabled" to "4-of-a-Kind Revolution",
        "durakPassingEnabled" to "Durak Passing",
        "mustFollowSuit" to "Follow Suit",
        "mustBreakTrump" to "Break Trump",
        "bowersEnabled" to "Right & Left Bowers",
        "aceTenPointOrder" to "Ace-Ten Order",
        "straddleEnabled" to "UTG Straddle",
        "runItTwice" to "Run It Twice",
        "requirePureSequence" to "Pure Sequence",
        "viewingYakuEnabled" to "Viewing Yaku",
        "doubleAtSevenPoints" to "7+ Double",
        "mugginsEnabled" to "Muggins",
        "skunkScoringEnabled" to "Skunk 2×/4×",
        "cancelMatchingColumns" to "Matching Cols = 0",
        "redKingsNegativeOne" to "Red Kings = -1",
        "snapDiscardEnabled" to "Snap Match",
        "speedWrapAround" to "A↔2 Wrap",
        "autoBurnFourOfAKind" to "Auto-Burn Quads",
        "challengePenaltyWholePile" to "Whole-Pile Penalty",
        "dealerChoosesContract" to "Dealer Picks Contract",
        "doublingEnabled" to "Doubling & Redoubling"
    )

    fun shortButtonLabel(spec: HouseRuleSpec): String =
        SHORT_BUTTON_LABELS[spec.key] ?: spec.label

    fun isBooleanSpec(spec: HouseRuleSpec): Boolean =
        spec.allowedValues == listOf("true", "false")

    /**
     * Groups [specs] into cohesive themed sections preserving deterministic display order.
     */
    fun group(specs: List<HouseRuleSpec>): List<HouseRuleGroup> {
        if (specs.isEmpty()) return emptyList()

        val wilds = specs.filter { it.key in WILD_CARD_KEYS }
        val slaps = specs.filter { it.key in SLAP_PATTERN_KEYS }
        val actions = specs.filter { it.key in ACTION_RULE_KEYS }
        val trumpTrick = specs.filter { it.key in TRUMP_TRICK_KEYS }
        val betting = specs.filter { it.key in BETTING_KEYS }
        val scoring = specs.filter { it.key in SCORING_KEYS }

        // A lone match length stays with the table rules; it only gets a section with others to sit beside.
        val match = specs.filter { it.key in MATCH_KEYS }.takeIf { it.size >= 2 }.orEmpty()

        val groupedKeys = (wilds + slaps + actions + trumpTrick + betting + scoring + match).map { it.key }.toSet()
        val other = specs.filterNot { it.key in groupedKeys }

        val result = mutableListOf<HouseRuleGroup>()
        if (betting.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "betting",
                title = "Betting & Hand Rules",
                subtitle = "Configure wagering limits, hand rankings, and table options.",
                useNamedToggleButtons = false,
                specs = betting
            )
        }
        if (wilds.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "wild-cards",
                title = "Wild Cards",
                subtitle = "Tap card names to toggle which cards act as wild substitutes.",
                useNamedToggleButtons = true,
                specs = wilds
            )
        }
        if (slaps.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "slap-patterns",
                title = "Slap Patterns",
                subtitle = "Tap pattern buttons to toggle which card combinations can be slapped.",
                useNamedToggleButtons = true,
                specs = slaps
            )
        }
        if (actions.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "action-rules",
                title = "Special Action Rules",
                subtitle = "Tap rules to enable party twists, stacking, and rank reversals.",
                useNamedToggleButtons = true,
                specs = actions
            )
        }
        if (trumpTrick.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "trump-trick",
                title = "Trumps & Trick Play",
                subtitle = "Control trump selection, follow-suit rules, and card hierarchy.",
                useNamedToggleButtons = false,
                specs = trumpTrick
            )
        }
        if (scoring.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "scoring",
                title = "Scoring & Bonuses",
                subtitle = "Customize round thresholds, penalties, and bonus multipliers.",
                useNamedToggleButtons = false,
                specs = scoring
            )
        }
        if (other.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "table-rules",
                title = "Table Rules",
                subtitle = "Additional house rules for this game.",
                useNamedToggleButtons = other.size >= 2 && other.all(::isBooleanSpec),
                specs = other
            )
        }
        if (match.isNotEmpty()) {
            result += HouseRuleGroup(
                id = "match-rules",
                title = "Match Rules",
                subtitle = "How the Match ends and how Deals add up.",
                useNamedToggleButtons = false,
                specs = match
            )
        }
        return result
    }
}
