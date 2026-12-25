package com.cardgames.core.model

import com.cardgames.core.platform.Synchronized
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.games.MatchRules

/**
 * Formats House Rule titles, descriptions, option identifiers (never showing raw `CAPS_WITH_UNDERSCORE`),
 * and deep plain-English / localized explanations for every selectable choice across all 10 families.
 */
object HouseRuleFormatter {

    private data class LocalizedHouseRuleBundle(
        val titles: Map<String, String>,
        val descriptions: Map<String, String>,
        val optionLabels: Map<String, String>,
        val keyOptionLabels: Map<String, Map<String, String>>,
        val explanations: Map<String, Map<String, String>>,
        val groupTitles: Map<String, String> = emptyMap(),
        val groupSubtitles: Map<String, String> = emptyMap(),
        val shortLabels: Map<String, String> = emptyMap(),
        /** Translations by English text, for games that use a shared rule key in a sense of their own. */
        val texts: Map<String, String> = emptyMap()
    )

    private val bundleCache = HashMap<String, LocalizedHouseRuleBundle>()

    private val legacyOptionAliases: Map<String, String> = mapOf(
        "ACE_TO_FIVE_LOWBALL" to "LOWBALL_A_TO_5",
        "DEUCE_TO_SEVEN_LOWBALL" to "LOWBALL_2_TO_7",
        "HI_LO_EIGHT_OR_BETTER" to "HI_LO_8_OR_BETTER",
        "TEEN_PATTI" to "THREE_CARD_TEEN_PATTI"
    )

    private fun canonicalOptionKey(rawValue: String): String =
        legacyOptionAliases[rawValue] ?: rawValue

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    private fun loadLocalizedBundle(localeTag: String): LocalizedHouseRuleBundle? {
        val lang = CatalogLocalizationRegistry.resolveEffectiveLocale(localeTag).code
        if (lang == "en") return null
        bundleCache[lang]?.let { return it }
        val root = CatalogLocalizationRegistry.loadJsonObjectResource("catalog/i18n/houserules/$lang.json") ?: return null
        fun stringMap(key: String): Map<String, String> =
            (root[key] as? Map<String, Any?>)?.mapValues { it.value?.toString().orEmpty() } ?: emptyMap()
        fun nestedStringMap(key: String): Map<String, Map<String, String>> =
            (root[key] as? Map<String, Any?>)?.mapValues { (_, v) ->
                (v as? Map<String, Any?>)?.mapValues { it.value?.toString().orEmpty() } ?: emptyMap()
            } ?: emptyMap()
        val parsed = LocalizedHouseRuleBundle(
            titles = stringMap("titles"),
            descriptions = stringMap("descriptions"),
            optionLabels = stringMap("optionLabels"),
            keyOptionLabels = nestedStringMap("keyOptionLabels"),
            explanations = nestedStringMap("explanations"),
            groupTitles = stringMap("groupTitles"),
            groupSubtitles = stringMap("groupSubtitles"),
            shortLabels = stringMap("shortLabels"),
            texts = stringMap("texts")
        )
        bundleCache[lang] = parsed
        return parsed
    }

    private val exactOptionLabels: Map<String, String> = mapOf(
        // Trick-Taking
        "FIXED" to "Fixed Suit",
        "TURNED_UP" to "Turned-Up Card",
        "NO_TRUMP" to "No Trump",
        "ADD_OTHERS" to "Add +26 to Opponents",
        "SUBTRACT_SELF" to "Subtract -26 from Shooter",
        // Poker Betting Limits
        "NO_LIMIT" to "No-Limit",
        "POT_LIMIT" to "Pot-Limit",
        "FIXED_LIMIT" to "Fixed-Limit",
        // Poker Hand Ranking Systems
        "STANDARD_HIGH" to "Standard High",
        "SHORT_DECK_6_PLUS" to "Short Deck (6+)",
        "LOWBALL_A_TO_5" to "Ace-to-5 Lowball",
        "ACE_TO_FIVE_LOWBALL" to "Ace-to-5 Lowball",
        "LOWBALL_2_TO_7" to "2-to-7 Lowball",
        "DEUCE_TO_SEVEN_LOWBALL" to "2-to-7 Lowball",
        "HI_LO_8_OR_BETTER" to "Hi-Lo Split (8 or Better)",
        "HI_LO_EIGHT_OR_BETTER" to "Hi-Lo Split (8 or Better)",
        "THREE_CARD_TEEN_PATTI" to "Teen Patti (3-Card)",
        "TEEN_PATTI" to "Teen Patti (3-Card)",
        "BADUGI" to "Badugi (4-Suit Low)",
        // Bankruptcy & Borrowing Modes
        "ELIMINATE" to "Eliminate on Bust",
        "BANK_LOAN" to "Borrow from Bank",
        "PEER_OR_BANK_LOAN" to "Borrow from Players / Bank",
        "UNLIMITED_REBUY" to "Free Rebuy",
        // Booleans
        "true" to "On",
        "false" to "Off"
    )

    fun formatRuleTitle(spec: HouseRuleSpec, localeTag: String = "en"): String =
        loadLocalizedBundle(localeTag)?.let { b -> b.texts[spec.label] ?: b.titles[spec.key] }?.takeIf { it.isNotBlank() } ?: spec.label

    fun formatRuleKeyTitle(key: String, fallback: String, localeTag: String = "en"): String =
        loadLocalizedBundle(localeTag)?.titles?.get(key)?.takeIf { it.isNotBlank() } ?: fallback

    fun formatRuleDescription(spec: HouseRuleSpec, localeTag: String = "en"): String =
        loadLocalizedBundle(localeTag)?.let { b -> b.texts[spec.description] ?: b.descriptions[spec.key] }?.takeIf { it.isNotBlank() } ?: spec.description

    fun formatGroupTitle(group: HouseRuleGroup, localeTag: String = "en"): String =
        loadLocalizedBundle(localeTag)?.groupTitles?.get(group.id)?.takeIf { it.isNotBlank() } ?: group.title

    fun formatGroupIdTitle(groupId: String, fallback: String, localeTag: String = "en"): String =
        loadLocalizedBundle(localeTag)?.groupTitles?.get(groupId)?.takeIf { it.isNotBlank() } ?: fallback

    fun formatGroupSubtitle(group: HouseRuleGroup, localeTag: String = "en"): String =
        loadLocalizedBundle(localeTag)?.groupSubtitles?.get(group.id)?.takeIf { it.isNotBlank() } ?: group.subtitle

    fun formatShortButtonLabel(spec: HouseRuleSpec, localeTag: String = "en"): String {
        val bundle = loadLocalizedBundle(localeTag)
        bundle?.shortLabels?.get(spec.key)?.takeIf { it.isNotBlank() }?.let { return it }
        bundle?.titles?.get(spec.key)?.takeIf { it.isNotBlank() }?.let { return it }
        return HouseRuleGrouper.shortButtonLabel(spec)
    }

    fun formatShortLabelByKey(key: String, fallback: String, localeTag: String = "en"): String {
        val bundle = loadLocalizedBundle(localeTag)
        bundle?.shortLabels?.get(key)?.takeIf { it.isNotBlank() }?.let { return it }
        bundle?.titles?.get(key)?.takeIf { it.isNotBlank() }?.let { return it }
        return fallback
    }

    /**
     * Converts any raw House Rule option value into a clean localized human-readable label.
     * Guarantees no raw `CAPS_WITH_UNDERSCORE` tokens are surfaced to players in any locale.
     */
    fun formatOptionLabel(spec: HouseRuleSpec, rawValue: String, localeTag: String = "en"): String {
        when (spec.key) {
            MatchRules.DEAL_LIMIT, MatchRules.GOLDEN_DEAL -> if (rawValue == "0") return GameplayLocalization.ui("timerOff", localeTag)
            MatchRules.MERCY -> return if (rawValue == "0") GameplayLocalization.ui("timerOff", localeTag) else "$rawValue%"
        }
        val canonical = canonicalOptionKey(rawValue)
        val bundle = loadLocalizedBundle(localeTag)
        GameBuilder.optionLabel(spec.key, rawValue, localeTag) { text -> bundle?.texts?.get(text)?.takeIf { it.isNotBlank() } ?: text }?.let { return it }
        bundle?.keyOptionLabels?.get(spec.key)?.get(canonical)?.takeIf { it.isNotBlank() }?.let { return it }
        bundle?.keyOptionLabels?.get(spec.key)?.get(rawValue)?.takeIf { it.isNotBlank() }?.let { return it }
        bundle?.optionLabels?.get(canonical)?.takeIf { it.isNotBlank() }?.let { return it }
        bundle?.optionLabels?.get(rawValue)?.takeIf { it.isNotBlank() }?.let { return it }

        val keySpecific = when (spec.key) {
            "cribbageTarget" -> when (rawValue) {
                "61" -> "61 pts (Short)"
                "121" -> "121 pts (Full Board)"
                else -> "$rawValue pts"
            }
            "knockThreshold" -> when (rawValue) {
                "0" -> "0 (Gin Only)"
                else -> "≤ $rawValue Deadwood"
            }
            "ginBonus", "undercutBonus" -> "+$rawValue pts"
            "scopaSweepBonus" -> "+$rawValue pt${if (rawValue == "1") "" else "s"}"
            "falseSlapBurn" -> "$rawValue card${if (rawValue == "1") "" else "s"}"
            "warFaceDownCount" -> when (rawValue) {
                "1" -> "1 Face-Down (Classic)"
                "3" -> "3 Face-Down (Standard)"
                "4" -> "4 Face-Down (Quadruple)"
                else -> "$rawValue Face-Down"
            }
            "maxCardsPerClaim" -> "Up to $rawValue cards"
            "anchorRank" -> "Start on ${rawValue}s"
            "bustCeiling" -> "Bust over $rawValue"
            "blackjackPayout" -> when (rawValue) {
                "3:2" -> "3:2 (Classic)"
                "6:5" -> "6:5 (House)"
                else -> rawValue
            }
            else -> null
        }
        if (keySpecific != null) return keySpecific
        exactOptionLabels[canonical]?.let { return it }
        exactOptionLabels[rawValue]?.let { return it }

        // Generic fallback: convert SNAKE_CASE and single CAPS words into readable Title Case
        if (rawValue.contains('_') || rawValue.length > 2 && rawValue.all { it in 'A'..'Z' }) {
            return rawValue.split('_')
                .filter { it.isNotBlank() }
                .joinToString(" ") { word ->
                    word.lowercase().replaceFirstChar { it.uppercase() }
                }
        }
        return rawValue
    }

    /**
     * Explains in clear, deeper detail what the currently selected House Rule value does at the table.
     */
    fun explainSelection(spec: HouseRuleSpec, selectedValue: String, localeTag: String = "en"): String {
        val canonical = canonicalOptionKey(selectedValue)
        val bundle = loadLocalizedBundle(localeTag)
        bundle?.explanations?.get(spec.key)?.get(canonical)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        bundle?.explanations?.get(spec.key)?.get(selectedValue)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        val detailed: String? = when (spec.key) {
            // --- Go Fish ---
            "goFishNoBluff" -> if (selectedValue == "true") {
                "On: You may only ask for a rank you already hold, as in the standard rules."
            } else {
                "Off: You may ask for any rank still in play, even one you don't hold, so an ask can be a bluff."
            }
            "goFishTwoCardBooks" -> if (selectedValue == "true") {
                "On: A book is a pair of the same rank, laid down the moment you hold two."
            } else {
                "Off: A book needs all four cards of a rank."
            }
            // --- Trick-Taking ---
            "trumpMode" -> when (selectedValue) {
                "FIXED" -> "Fixed Suit: One permanent suit (such as Spades) stays trump for every Deal, so you can count trump strength right away without a separate trump-calling round."
                "TURNED_UP" -> "Turned-Up Card: After dealing, the top card of the remaining stock is flipped face up to set the trump suit for that Deal—shifting suit values every single hand."
                "NO_TRUMP" -> "No Trump: Every suit has equal standing; you can only win a trick by playing the highest card of the suit that was led."
                else -> null
            }
            "shootTheMoonMode" -> when (selectedValue) {
                "ADD_OTHERS" -> "Add +26 to Opponents: Capturing every single Heart and the Q♠ adds 26 penalty points to every opponent's score while you take 0—pushing rivals rapidly toward the losing target."
                "SUBTRACT_SELF" -> "Subtract -26 from Shooter: Capturing all penalty cards deducts 26 points directly from your own score instead, ideal for making a comeback without ending the game early."
                else -> null
            }
            "mustFollowSuit" -> if (selectedValue == "true") {
                "On: You must play a card of the led suit whenever you hold one. Only when void in that suit may you trump (ruff) or discard freely."
            } else {
                "Off (Free Play): Like Italian Briscola, you may play any card from your hand on any trick—even trumping or discarding while still holding the led suit."
            }
            "mustBreakTrump" -> if (selectedValue == "true") {
                "On: You cannot lead trump (or Hearts) until someone has already played one off-suit on an earlier trick, or until you have no other suits left."
            } else {
                "Off: Players may lead trump or Hearts from their first lead, making early aggressive control plays possible (in Hearts, the 2♣ still opens Trick 1)."
            }
            "aceTenPointOrder" -> if (selectedValue == "true") {
                "On: Uses traditional European Ace-Ten ranking where Aces (11 pts) and Tens/Threes (10 pts) outrank Kings (4), Queens (3), and Jacks (2)."
            } else {
                "Off: Uses standard Anglophone card order (Ace > King > Queen > Jack > 10 > ... > 2)."
            }
            "bowersEnabled" -> if (selectedValue == "true") {
                "On: Promotes the Jack of Trump to the Right Bower (#1 highest card) and the same-color Jack to the Left Bower (#2 highest trump, treated as part of the trump suit)."
            } else {
                "Off: Jacks keep their normal suit and rank below Queens and Kings."
            }
            "screwTheDealer" -> if (selectedValue == "true") {
                "On (Hook Active): The dealer cannot make a bid that causes total table bids to equal the number of tricks in the Deal—guaranteeing someone is set every round."
            } else {
                "Off: The dealer may bid freely, even if total table bids match the exact number of tricks."
            }

            // --- Poker & Vying ---
            "bettingLimit" -> when (selectedValue) {
                "NO_LIMIT" -> "No-Limit: On any turn you may wager up to your entire remaining chip stack (All-In), rewarding bold bluffs and maximum pressure."
                "POT_LIMIT" -> "Pot-Limit: Your maximum raise is capped at the current total size of the pot (after calling), creating big late-street action without preflop all-in shoves."
                "FIXED_LIMIT" -> "Fixed-Limit: Bets and raises are locked to preset small/big increments (with a cap per round), emphasizing pot odds and drawing math."
                else -> null
            }
            "rankingSystem" -> when (selectedValue) {
                "STANDARD_HIGH" -> "Standard High: Classic 5-card poker hierarchy from High Card up to Royal Flush; the highest hand wins the pot."
                "SHORT_DECK_6_PLUS" -> "Short Deck (6+) ranking: a Flush beats a Full House and A-6-7-8-9 plays as the lowest straight. This changes hand ranking only; pick the 36-card deck as well to remove the 2s through 5s."
                "LOWBALL_A_TO_5", "ACE_TO_FIVE_LOWBALL" -> "Ace-to-5 Lowball: The lowest unpaired hand wins; Aces count low and straights/flushes do NOT hurt you, making A-2-3-4-5 ('The Wheel') unbeatable."
                "LOWBALL_2_TO_7", "DEUCE_TO_SEVEN_LOWBALL" -> "2-to-7 Lowball: Strict lowest-hand poker where Aces are always high and straights/flushes count against you, making 7-5-4-3-2 offsuit the best possible hand."
                "HI_LO_8_OR_BETTER", "HI_LO_EIGHT_OR_BETTER" -> "Hi-Lo Split (8+): Half the pot goes to the best High hand and half to the best unpaired Low hand of 8-or-lower (A–5). If nobody qualifies for Low, High scoops the entire pot."
                "THREE_CARD_TEEN_PATTI", "TEEN_PATTI" -> "Teen Patti (3-Card): Classic South Asian 3-card rankings where Trail (Three of a Kind) > Pure Sequence (Straight Flush) > Sequence (Straight) > Color (Flush) > Pair > High Card."
                "BADUGI" -> "Badugi (4-Suit Low): A 4-card draw format aiming for four low cards of four DIFFERENT suits (best hand: A-2-3-4 rainbow). Duplicate suits or ranks are ignored, reducing hand size."
                else -> null
            }
            "straddleEnabled" -> if (selectedValue == "true") {
                "On: With 3+ players, the seat left of the Big Blind automatically posts a 2× blind straddle before seeing cards, boosting pot sizes and acting last preflop."
            } else {
                "Off: Standard Small Blind and Big Blind structure only."
            }
            "runItTwice" -> if (selectedValue == "true") {
                "On: When all active players are all-in before the river, the remaining community cards are dealt twice—each board awarding half the pot to smooth out luck."
            } else {
                "Off: A single community board decides 100% of the pot."
            }
            "blackjackPayout" -> when (selectedValue) {
                "3:2" -> "3:2 (Classic): A natural two-card 21 (Ace + 10-value) pays 1.5× your wager (e.g., 15 chips on a 10-chip bet)—the traditional player-friendly casino standard."
                "6:5" -> "6:5 (House): A natural 21 pays 1.2× your wager (12 chips on a 10-chip bet), increasing the house edge."
                else -> null
            }
            "bankruptcyMode" -> when (selectedValue) {
                "ELIMINATE" -> "Eliminate on Bust: When Starting Chips > 0, any player who drops to 0 chips is knocked out of future deals until one table champion remains."
                "BANK_LOAN" -> "Borrow from Bank: Busted players may borrow fresh chips from the Bank to stay in the game, with total debt tracked on the scoreboard."
                "PEER_OR_BANK_LOAN" -> "Borrow from Players / Bank: Busted players may borrow chips from another player with surplus stacks (recording a peer IOU) or from the Bank."
                "UNLIMITED_REBUY" -> "Free Rebuy: Casual home-game rules—any busted seat automatically tops back up to the starting chip stack on the next deal."
                else -> null
            }

            // --- Shedding & Climbing ---
            "stackDrawPenalties" -> if (selectedValue == "true") {
                "On: When hit with a +2 or +4 penalty, you can play another matching Draw card to pass the combined total (+4, +6, +8...) onto the next player."
            } else {
                "Off: Draw penalties must be taken immediately—no chaining +2s or +4s."
            }
            "jumpInEnabled" -> if (selectedValue == "true") {
                "On: Holding an exact duplicate card (same suit/color AND rank) lets you jump in out of turn, immediately shifting play order to the seat after you."
            } else {
                "Off: Players always play strictly in turn order."
            }
            "sevenSwapHands" -> if (selectedValue == "true") {
                "On: Playing any 7 lets you swap your entire hand with another player—a wild late-game twist."
            } else {
                "Off: 7s act as ordinary number cards with no hand swap."
            }
            "zeroRotateHands" -> if (selectedValue == "true") {
                "On: Playing any 0 shifts every player's entire hand one seat around the table in the direction of play."
            } else {
                "Off: 0s act as ordinary number cards with no table rotation."
            }
            "revolutionEnabled" -> if (selectedValue == "true") {
                "On: Playing four cards of the same rank triggers a Revolution, inverting card strength so 3s beat 2s until another 4-of-a-kind flips ranks back."
            } else {
                "Off: Card rank order stays fixed throughout the Deal."
            }
            "durakPassingEnabled" -> if (selectedValue == "true") {
                "On (Perevodnoy Durak): Before defending an attack, the defender may add a matching-rank card to forward the entire attack to the next player."
            } else {
                "Off (Classic Podkidnoy Durak): The defender must beat every attacking card or pick up the pile."
            }

            // --- Rummy & Melding ---
            "knockThreshold" -> when (selectedValue) {
                "0" -> "0 (Gin Only): Straight Gin—you cannot knock with unmatched cards and must meld your entire hand (0 deadwood) to end the Deal."
                "5" -> "≤ 5 Deadwood: Tighter knocking threshold that pushes Deals deeper and rewards building longer melds."
                "10" -> "≤ 10 Deadwood: Standard classic Gin Rummy knocking limit, balancing quick tactical knocks against going for Gin."
                else -> null
            }
            "ginBonus" -> "Awards +$selectedValue bonus points (on top of your opponent's deadwood) whenever you go out with zero unmatched cards."
            "undercutBonus" -> "Awards +$selectedValue bonus points to the defender whenever they match or beat the knocker's deadwood count."
            "requirePureSequence" -> if (selectedValue == "true") {
                "On (Indian Rummy): Every valid declaration must contain at least one natural same-suit run built without any Jokers or wild cards."
            } else {
                "Off: Any combination of valid sets and runs (with or without wilds) can go out."
            }

            // --- Layout & Cribbage ---
            "cribbageTarget" -> when (selectedValue) {
                "61" -> "61 pts (Short): Plays once around a traditional 60-hole board—fast 10-minute games."
                "121" -> "121 pts (Full Board): Standard championship Cribbage target (twice around a 60-hole board), enabling full Skunk (<91) and Double Skunk (<61) scoring."
                else -> null
            }
            "mugginsEnabled" -> if (selectedValue == "true") {
                "On: Opponents can call 'Muggins!' to claim any scoring combinations you overlook while counting your hand or crib."
            } else {
                "Off: All valid hand and crib points are scored automatically with no missed-point steals."
            }
            "skunkScoringEnabled" -> if (selectedValue == "true") {
                "On: Winning a 121-point game while your opponent is below 91 awards a Skunk (2× win); below 61 awards a Double Skunk (4× win). In a 61-point game, finishing below 31 is a Skunk (2× win)."
            } else {
                "Off: Every win counts as 1 standard match point regardless of margin."
            }
            "anchorRank" -> "Each suit row opens with a $selectedValue (build upward toward King and downward toward Ace). Shifting the anchor changes which cards act as blockers."
            "bustCeiling" -> "Playing a card that pushes the shared running total above $selectedValue costs a life token and resets the round."

            // --- Fishing ---
            "viewingYakuEnabled" -> if (selectedValue == "true") {
                "On: Enables the popular 5-point Moon Viewing (Tsukimi-zake) and Cherry Viewing (Hanami-zake) 2-card Yaku pairs in Koi-Koi for faster, swingier hands."
            } else {
                "Off: Disables 2-card viewing Yaku, favoring traditional longer Bright/Animal/Ribbon builds."
            }
            "doubleAtSevenPoints" -> if (selectedValue == "true") {
                "On: Any Koi-Koi hand reaching 7+ base Yaku points automatically doubles—raising the stakes when pushing big combinations."
            } else {
                "Off: Yaku points score at face value without the 7+ point doubler (the doubling after an opponent's Koi-Koi call still applies)."
            }
            "scopaSweepBonus" -> "Awards +$selectedValue bonus point${if (selectedValue == "1") "" else "s"} every time a capture clears all remaining cards from the center table (the final capture of the deal does not count as a sweep)."

            // --- Real-Time / War ---
            "falseSlapBurn" -> "A false slap burns $selectedValue card${if (selectedValue == "1") "" else "s"} from the top of your deck to the bottom of the center pile."
            "warFaceDownCount" -> when (selectedValue) {
                "1" -> "1 Face-Down (Classic): On a tie, each player lays 1 card face down and 1 face up—longer, gentler battles."
                "3" -> "3 Face-Down (Standard): Each player spells 'I-De-Clare' with 3 face-down cards and flips the 4th—classic high-stakes US War."
                "4" -> "4 Face-Down (Quadruple): Huge 10-card swings on every tie for ultra-fast decisive finishes."
                else -> null
            }

            // --- Bluffing / Social ---
            "maxCardsPerClaim" -> "Players may place between 1 and $selectedValue face-down cards in a single rank claim during Cheat/Bullshit."

            // --- Memory Grid ---
            "cancelMatchingColumns" -> if (selectedValue == "true") {
                "On: Any vertical column holding matching ranks cancels out to 0 points—even high Queens or Kings."
            } else {
                "Off: Every card scores its full face value even when paired vertically."
            }
            "redKingsNegativeOne" -> if (selectedValue == "true") {
                "On: Red Kings (K♥, K♦) score -1 point instead of the usual 0, making them prized Cabo/Cambio cards to keep."
            } else {
                "Off: All Kings score the standard Golf King value (0 points)."
            }

            else -> null
        }

        // Fallbacks still use the requested locale's description and option label.
        val description = formatRuleDescription(spec, localeTag)
        val isEnglish = localeTag.substringBefore('-').equals("en", ignoreCase = true)
        return detailed ?: if (selectedValue == "true") {
            "${if (isEnglish) "Enabled" else formatOptionLabel(spec, "true", localeTag)} — $description"
        } else if (selectedValue == "false") {
            "${if (isEnglish) "Disabled" else formatOptionLabel(spec, "false", localeTag)} — $description"
        } else {
            "${formatOptionLabel(spec, selectedValue, localeTag)} — $description"
        }
    }
}
