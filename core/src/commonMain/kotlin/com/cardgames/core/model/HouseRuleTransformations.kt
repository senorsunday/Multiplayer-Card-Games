package com.cardgames.core.model

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckSystemIds

/**
 * Describes when a house rule (or combination of house rules / deck overrides) effectively
 * transforms the selected game into another recognized game in the catalog (Issue #30).
 */
data class GameTransformation(
    val targetPresetId: String?,
    val targetGameName: String,
    val reason: String,
    val triggerRuleKey: String
)

/**
 * Evaluates per-rule transformation subtexts and overall active game transformations (Issue #30).
 */
object HouseRuleTransformationCatalog {

    private data class RuleTransformSpec(
        val sourcePresetIds: Set<String>, // empty = matches any preset in sourceFamilyId (except targetPresetId)
        val sourceFamilyId: String?,
        val ruleKey: String,
        val triggerValue: String,
        val targetPresetId: String?,
        val targetGameName: String,
        val reason: String
    )

    private val specs: List<RuleTransformSpec> = listOf(
        // Shedding & Climbing
        RuleTransformSpec(
            sourcePresetIds = setOf("durak"),
            sourceFamilyId = "shedding-climbing",
            ruleKey = "durakPassingEnabled",
            triggerValue = "false",
            targetPresetId = null,
            targetGameName = "Classic Podkidnoy Durak",
            reason = "Disabling attack transfers converts Durak into strict classic Podkidnoy Durak (no passing)."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("perevodnoy-durak-kyiv"),
            sourceFamilyId = "shedding-climbing",
            ruleKey = "durakPassingEnabled",
            triggerValue = "false",
            targetPresetId = "durak",
            targetGameName = "Podkidnoy Durak",
            reason = "Disabling attack transfers converts Perevodnoy Durak back into classic Podkidnoy Durak."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("scum-warlords"),
            sourceFamilyId = "shedding-climbing",
            ruleKey = "revolutionEnabled",
            triggerValue = "true",
            targetPresetId = "daifugo-tycoon",
            targetGameName = "Daifugō / Tycoon",
            reason = "Enabling 4-of-a-kind Revolutions turns Warlords & Scumbags into Japanese Daifugō (Tycoon)."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("president", "daifugo-tycoon"),
            sourceFamilyId = "shedding-climbing",
            ruleKey = "revolutionEnabled",
            triggerValue = "false",
            targetPresetId = "scum-warlords",
            targetGameName = "Classic President / Warlords",
            reason = "Disabling 4-of-a-kind Revolutions turns Daifugō into Classic Western President / Warlords."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("crazy-eights"),
            sourceFamilyId = "shedding-climbing",
            ruleKey = "stackDrawPenalties",
            triggerValue = "true",
            targetPresetId = "mau-mau",
            targetGameName = "Mau-Mau / Switch",
            reason = "Stacking draw penalties turns classic Crazy Eights into Mau-Mau / Switch."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("color-shift"),
            sourceFamilyId = "shedding-climbing",
            ruleKey = "sevenSwapHands",
            triggerValue = "true",
            targetPresetId = null,
            targetGameName = "7-0 Chaos Rules",
            reason = "7-Swap-Hands plays by party 7-0 rules."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("color-shift"),
            sourceFamilyId = "shedding-climbing",
            ruleKey = "zeroRotateHands",
            triggerValue = "true",
            targetPresetId = null,
            targetGameName = "7-0 Chaos Rules",
            reason = "0-Rotate-All-Hands plays by party 7-0 rules."
        ),

        // Poker & Vying
        RuleTransformSpec(
            sourcePresetIds = setOf("texas-holdem"),
            sourceFamilyId = "poker-vying",
            ruleKey = "rankingSystem",
            triggerValue = "SHORT_DECK_6_PLUS",
            targetPresetId = "short-deck-6-plus",
            targetGameName = "Short-Deck 6+ Hold'em",
            reason = "Short-Deck (6+) ranking turns Texas Hold'em into Short-Deck 6+ Hold'em rankings; pick the 36-card deck too for the full Short-Deck game."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("texas-holdem"),
            sourceFamilyId = "poker-vying",
            ruleKey = "deckSystemId",
            triggerValue = DeckSystemIds.STRIPPED_36,
            targetPresetId = "short-deck-6-plus",
            targetGameName = "Short-Deck 6+ Hold'em",
            reason = "Using a 36-card stripped deck turns Texas Hold'em into Short-Deck 6+ Hold'em."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("texas-holdem"),
            sourceFamilyId = "poker-vying",
            ruleKey = "deckSystemId",
            triggerValue = DeckSystemIds.STRIPPED_32,
            targetPresetId = "manila-holdem",
            targetGameName = "Manila Hold 'Em",
            reason = "Using a 32-card stripped deck turns Texas Hold'em into Manila Hold 'Em."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("omaha"),
            sourceFamilyId = "poker-vying",
            ruleKey = "rankingSystem",
            triggerValue = "HI_LO_8_OR_BETTER",
            targetPresetId = "omaha-hi-lo",
            targetGameName = "Omaha Hi-Lo (Eight-or-Better)",
            reason = "Hi-Lo Split (8+) turns Omaha High into Omaha Hi-Lo (O8)."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("omaha-hi-lo"),
            sourceFamilyId = "poker-vying",
            ruleKey = "rankingSystem",
            triggerValue = "STANDARD_HIGH",
            targetPresetId = "omaha",
            targetGameName = "Omaha High",
            reason = "Standard High ranking turns Omaha Hi-Lo into standard Omaha High."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("seven-card-stud"),
            sourceFamilyId = "poker-vying",
            ruleKey = "rankingSystem",
            triggerValue = "HI_LO_8_OR_BETTER",
            targetPresetId = "seven-card-stud-hi-lo",
            targetGameName = "Seven-Card Stud Hi-Lo (8-or-Better)",
            reason = "Hi-Lo Split (8+) turns 7-Card Stud into 7-Card Stud Hi-Lo."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("seven-card-stud"),
            sourceFamilyId = "poker-vying",
            ruleKey = "rankingSystem",
            triggerValue = "LOWBALL_A_TO_5",
            targetPresetId = "razz",
            targetGameName = "Razz (7-Card Stud Low)",
            reason = "Ace-to-5 Lowball ranking turns 7-Card Stud into Razz."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("five-card-draw"),
            sourceFamilyId = "poker-vying",
            ruleKey = "rankingSystem",
            triggerValue = "LOWBALL_2_TO_7",
            targetPresetId = "deuce-to-seven-triple-draw",
            targetGameName = "2-7 Lowball Draw",
            reason = "2-to-7 Lowball ranking turns 5-Card Draw into Kansas City 2-7 Lowball."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("blackjack"),
            sourceFamilyId = "poker-vying",
            ruleKey = "deckSystemId",
            triggerValue = DeckSystemIds.STRIPPED_36,
            targetPresetId = "ochko-twenty-one",
            targetGameName = "Ochko (36-Card Twenty-One)",
            reason = "Playing 21 with a 36-card stripped deck turns Blackjack into Eastern European Ochko."
        ),

        // Rummy & Melding
        RuleTransformSpec(
            sourcePresetIds = setOf("gin-rummy"),
            sourceFamilyId = "rummy-melding",
            ruleKey = "knockThreshold",
            triggerValue = "0",
            targetPresetId = null,
            targetGameName = "Straight Gin",
            reason = "Knock threshold 0 (Gin Only) turns classic Gin Rummy into Straight Gin."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("gin-rummy", "classic-rummy-500"),
            sourceFamilyId = "rummy-melding",
            ruleKey = "requirePureSequence",
            triggerValue = "true",
            targetPresetId = "indian-rummy",
            targetGameName = "Indian Rummy (Paplu)",
            reason = "Requiring a natural pure sequence plays by Indian Rummy (Paplu) rules."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("classic-rummy-500"),
            sourceFamilyId = "rummy-melding",
            ruleKey = "deucesWild",
            triggerValue = "true",
            targetPresetId = "canasta",
            targetGameName = "Canasta-Style Wild Rummy",
            reason = "Making Twos wild brings Canasta-style wild melding to Classic Rummy."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("canasta"),
            sourceFamilyId = "rummy-melding",
            ruleKey = "deckCopiesOverride",
            triggerValue = "3",
            targetPresetId = "samba-canasta",
            targetGameName = "Samba (Triple-Deck Canasta)",
            reason = "Playing Canasta with 3 decks converts it into Samba (Triple-Deck Canasta)."
        ),

        // Trick-Taking
        RuleTransformSpec(
            sourcePresetIds = setOf("whist"),
            sourceFamilyId = "trick-taking",
            ruleKey = "bowersEnabled",
            triggerValue = "true",
            targetPresetId = "euchre",
            targetGameName = "Euchre",
            reason = "Enabling Right & Left Bowers turns Whist into Euchre-style trick-taking."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("whist"),
            sourceFamilyId = "trick-taking",
            ruleKey = "trumpMode",
            triggerValue = "FIXED",
            targetPresetId = "spades",
            targetGameName = "Spades",
            reason = "Fixing a permanent trump suit converts Whist into Spades-style play."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("briscola"),
            sourceFamilyId = "trick-taking",
            ruleKey = "mustFollowSuit",
            triggerValue = "true",
            targetPresetId = "tressette",
            targetGameName = "Tressette",
            reason = "Enforcing follow-suit on a Latin 40-card pack shifts Briscola toward Tressette."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("spades", "hearts", "whist"),
            sourceFamilyId = "trick-taking",
            ruleKey = "mustFollowSuit",
            triggerValue = "false",
            targetPresetId = "briscola",
            targetGameName = "Briscola-Style Free Play",
            reason = "Disabling follow-suit lets players trump or slough freely like Briscola."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("pinochle"),
            sourceFamilyId = "trick-taking",
            ruleKey = "deckSystemId",
            triggerValue = DeckSystemIds.DOUBLE_PINOCHLE_80,
            targetPresetId = "double-deck-pinochle",
            targetGameName = "Double-Deck Pinochle (80-Card)",
            reason = "Switching to the 80-card pack converts Pinochle into Double-Deck Pinochle."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("pinochle"),
            sourceFamilyId = "trick-taking",
            ruleKey = "deckCopiesOverride",
            triggerValue = "2",
            targetPresetId = "double-deck-pinochle",
            targetGameName = "Double-Deck Pinochle",
            reason = "Doubling the deck converts single-deck Pinochle into Double-Deck Pinochle."
        ),

        // Real-Time & Reflex
        RuleTransformSpec(
            sourcePresetIds = setOf("war-battle"),
            sourceFamilyId = "real-time-reflex",
            ruleKey = "warFaceDownCount",
            triggerValue = "4",
            targetPresetId = null,
            targetGameName = "Quadruple War",
            reason = "4 face-down tie cards converts classic War into Quadruple War."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("speed"),
            sourceFamilyId = "real-time-reflex",
            ruleKey = "speedWrapAround",
            triggerValue = "false",
            targetPresetId = "spit",
            targetGameName = "Strict-Adjacent Spit",
            reason = "Disabling A↔2 wrap-around plays by strict-adjacent Spit rules."
        ),

        // Layout & Adding
        RuleTransformSpec(
            sourcePresetIds = setOf("sevens"),
            sourceFamilyId = "layout-adding",
            ruleKey = "anchorRank",
            triggerValue = "6",
            targetPresetId = null,
            targetGameName = "Sixes (Variant Domino Layout)",
            reason = "Starting on 6s shifts Sevens into the Sixes domino variant."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("sevens"),
            sourceFamilyId = "layout-adding",
            ruleKey = "deckSystemId",
            triggerValue = DeckSystemIds.LATIN_40,
            // Only the deck changes; suits still open on the 7s (Cinquillo opens on the 5♦), so this is a deck variant.
            targetPresetId = null,
            targetGameName = "Sevens (40-Card Latin Deck)",
            reason = "Playing the Sevens layout with a 40-card Latin deck; rows still open on the 7s."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("sevens"),
            sourceFamilyId = "layout-adding",
            ruleKey = "deckSystemId",
            triggerValue = DeckSystemIds.STRIPPED_36,
            // Only the deck changes; rows still open on the 7s (Devyatka opens on the 9♦), so this is a deck variant.
            targetPresetId = null,
            targetGameName = "Sevens (36-Card Stripped Deck)",
            reason = "Playing the Sevens layout with a 36-card stripped deck; rows still open on the 7s."
        ),
        RuleTransformSpec(
            sourcePresetIds = setOf("ninety-nine"),
            sourceFamilyId = "layout-adding",
            ruleKey = "bustCeiling",
            triggerValue = "100",
            targetPresetId = null,
            targetGameName = "One Hundred (Century 99)",
            reason = "Raising the bust ceiling to 100 converts 99 into Century / 100."
        )
    )

    /**
     * Returns a concise subtext explaining what other game a specific house rule option transforms
     * [preset] into, or null if that option does not change the game identity.
     */
    fun ruleSubtextForValue(
        preset: PresetMetadata,
        ruleKey: String,
        value: String
    ): GameTransformation? {
        val defaultVal = when (ruleKey) {
            "deckSystemId" -> preset.defaultRuleset.deckSystemId
            "deckCopiesOverride" -> preset.defaultRuleset.deckCopiesOverride?.toString().orEmpty()
            else -> preset.defaultRuleset.houseRules[ruleKey]
                ?: preset.houseRuleSpecs.firstOrNull { it.key == ruleKey }?.defaultValue
                ?: ""
        }
        // Only flag as a transformation when the value differs from the preset's own default
        if (value == defaultVal) return null

        val match = specs.firstOrNull { spec ->
            spec.ruleKey == ruleKey &&
                spec.triggerValue == value &&
                spec.targetPresetId != preset.id &&
                (spec.sourcePresetIds.isEmpty() || preset.id in spec.sourcePresetIds) &&
                (spec.sourceFamilyId == null || spec.sourceFamilyId == preset.familyId)
        } ?: return null

        return GameTransformation(
            targetPresetId = match.targetPresetId,
            targetGameName = match.targetGameName,
            reason = match.reason,
            triggerRuleKey = ruleKey
        )
    }

    /**
     * Returns the potential transformation note to display under a rule row even before it is toggled
     * (if toggling/selecting a non-default option on this rule transforms the game), or the active one if selected.
     */
    fun hintForRuleRow(preset: PresetMetadata, spec: HouseRuleSpec, currentValue: String): GameTransformation? {
        // Prefer active transformation first
        ruleSubtextForValue(preset, spec.key, currentValue)?.let { return it }
        // Otherwise check if any allowed non-default option transforms the game
        for (opt in spec.allowedValues) {
            ruleSubtextForValue(preset, spec.key, opt)?.let { return it }
        }
        return null
    }

    /**
     * Evaluates the full active [ruleset] (house rules + deck overrides + compound rules) against
     * [preset] and returns the primary [GameTransformation] if the game has effectively changed
     * into another game.
     */
    fun activeTransformation(preset: PresetMetadata, ruleset: Ruleset): GameTransformation? {
        // Compound check: Egyptian Ratscrew with both slapDoubles=false and slapSandwich=false -> Beggar-My-Neighbor
        if (preset.id == "egyptian-ratscrew" &&
            !ruleset.boolRule("slapDoubles", true) &&
            !ruleset.boolRule("slapSandwich", true) &&
            !ruleset.boolRule("slapTopBottom", false) &&
            !ruleset.boolRule("slapTens", false) &&
            !ruleset.boolRule("slapMarriage", false)
        ) {
            return GameTransformation(
                targetPresetId = "beggar-my-neighbor",
                targetGameName = "Beggar-My-Neighbor",
                reason = "Turning off all slap rules converts Egyptian Ratscrew into classic Beggar-My-Neighbor.",
                triggerRuleKey = "slapDoubles"
            )
        }

        // Check deck type override
        if (ruleset.deckSystemId != preset.defaultRuleset.deckSystemId) {
            ruleSubtextForValue(preset, "deckSystemId", ruleset.deckSystemId)?.let { return it }
        }
        // Check deck copies override
        val copiesStr = ruleset.deckCopiesOverride?.toString().orEmpty()
        if (copiesStr.isNotBlank() && copiesStr != preset.defaultRuleset.deckCopiesOverride?.toString().orEmpty()) {
            ruleSubtextForValue(preset, "deckCopiesOverride", copiesStr)?.let { return it }
        }
        // Check each active house rule
        for ((k, v) in ruleset.houseRules) {
            ruleSubtextForValue(preset, k, v)?.let { return it }
        }
        return null
    }
}
