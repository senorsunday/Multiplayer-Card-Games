package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*

data class CompendiumContract(
    val id: String,
    val label: String,
    val delegateFamilyId: String,
    val baseMultiplier: Int = 1,
    val isPositiveContract: Boolean = false,
    /** Finishing-order payouts for layout (domino) contracts, best finisher first. */
    val placementPayouts: List<Int> = emptyList()
)

data class CompendiumMatchState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val availableContractsPerDealer: Map<Int, List<CompendiumContract>>,
    val completedDeals: Int = 0,
    val activeDealerSeat: Int = 0,
    val activeContract: CompendiumContract? = null,
    val doubles: Map<Pair<Int, Int>, Int> = emptyMap(), // (doubler, target) -> 2 or 4 (redouble)
    val cumulativeScores: Map<Int, Int> = emptyMap()
) {
    val isMatchComplete: Boolean
        get() = availableContractsPerDealer.values.all { it.isEmpty() } && activeContract == null
}

/**
 * Parameterized Compendium / Multi-Contract Family Engine.
 * Composes rotating sub-contracts (Barbu, King, Custom Medley) delegating to Trick-Taking and Layout engines.
 */
object CompendiumEngine {
    const val FAMILY_ID = "compendium"

    val BARBU_CONTRACTS: List<CompendiumContract> = listOf(
        CompendiumContract("no-tricks", "No Tricks (-2/trick)", TrickTakingEngine.FAMILY_ID, -2, false),
        CompendiumContract("no-hearts", "No Hearts (-2/Heart, -6 A♥)", TrickTakingEngine.FAMILY_ID, -2, false),
        CompendiumContract("no-queens", "No Queens (-6/Queen)", TrickTakingEngine.FAMILY_ID, -6, false),
        CompendiumContract("no-king-hearts", "No King of Hearts (-20)", TrickTakingEngine.FAMILY_ID, -20, false),
        CompendiumContract("no-last-two", "No Last Two Tricks (-10/-20)", TrickTakingEngine.FAMILY_ID, -10, false),
        CompendiumContract("trumps", "Trumps (+5/trick)", TrickTakingEngine.FAMILY_ID, +5, true),
        CompendiumContract("domino-sevens", "Domino / Sevens (+45/+20/+5/-5)", LayoutAddingEngine.FAMILY_ID, +1, true, listOf(45, 20, 5, -5))
    )

    val KING_CONTRACTS: List<CompendiumContract> = listOf(
        CompendiumContract("no-tricks", "No Tricks (-20/trick)", TrickTakingEngine.FAMILY_ID, -20, false),
        CompendiumContract("no-hearts", "No Hearts (-20/Heart)", TrickTakingEngine.FAMILY_ID, -20, false),
        CompendiumContract("no-men", "No Boys / Jacks & Kings (-30 each)", TrickTakingEngine.FAMILY_ID, -30, false),
        CompendiumContract("no-queens", "No Queens (-50/Queen)", TrickTakingEngine.FAMILY_ID, -50, false),
        CompendiumContract("no-king-hearts", "No King of Hearts (-160)", TrickTakingEngine.FAMILY_ID, -160, false),
        CompendiumContract("no-last-two", "No Last Two Tricks (-90 each)", TrickTakingEngine.FAMILY_ID, -90, false),
        CompendiumContract("trumps-1", "Trumps Round 1 (+25/trick)", TrickTakingEngine.FAMILY_ID, +25, true),
        CompendiumContract("trumps-2", "Trumps Round 2 (+25/trick)", TrickTakingEngine.FAMILY_ID, +25, true),
        CompendiumContract("trumps-3", "Trumps Round 3 (+25/trick)", TrickTakingEngine.FAMILY_ID, +25, true),
        CompendiumContract("trumps-4", "Trumps Round 4 (+25/trick)", TrickTakingEngine.FAMILY_ID, +25, true)
    )

    /** Trix: four avoidance contracts plus the Trix layout, five per dealer (20 deals at four seats). */
    val TRIX_CONTRACTS: List<CompendiumContract> = listOf(
        CompendiumContract("no-king-hearts", "King of Hearts (-75)", TrickTakingEngine.FAMILY_ID, -75, false),
        CompendiumContract("no-diamonds", "Diamonds (-10/Diamond)", TrickTakingEngine.FAMILY_ID, -10, false),
        CompendiumContract("no-queens", "Queens (-25/Queen)", TrickTakingEngine.FAMILY_ID, -25, false),
        CompendiumContract("no-tricks", "Collections (-15/trick)", TrickTakingEngine.FAMILY_ID, -15, false),
        CompendiumContract("trix", "Trix (+200/+150/+100/+50)", LayoutAddingEngine.FAMILY_ID, +1, true, listOf(200, 150, 100, 50))
    )

    /** Rıfkı's six penalty contracts; each is played twice over the 20-deal match. */
    val RIFKI_PENALTY_CONTRACTS: List<CompendiumContract> = listOf(
        CompendiumContract("no-tricks", "No Tricks (-50/trick)", TrickTakingEngine.FAMILY_ID, -50, false),
        CompendiumContract("no-hearts", "No Hearts (-30/Heart)", TrickTakingEngine.FAMILY_ID, -30, false),
        CompendiumContract("no-men", "No Kings & Jacks (-60 each)", TrickTakingEngine.FAMILY_ID, -60, false),
        CompendiumContract("no-queens", "No Queens (-100/Queen)", TrickTakingEngine.FAMILY_ID, -100, false),
        CompendiumContract("no-last-two", "No Last Two Tricks (-180 each)", TrickTakingEngine.FAMILY_ID, -180, false),
        CompendiumContract("no-king-hearts", "Rıfkı / King of Hearts (-320)", TrickTakingEngine.FAMILY_ID, -320, false)
    )

    val RIFKI_TRUMP_CONTRACTS: List<CompendiumContract> = listOf(
        CompendiumContract("trumps-1", "Trumps Round 1 (+50/trick)", TrickTakingEngine.FAMILY_ID, +50, true),
        CompendiumContract("trumps-2", "Trumps Round 2 (+50/trick)", TrickTakingEngine.FAMILY_ID, +50, true)
    )

    /**
     * Rıfkı dealer schedule: every dealer plays two trump rounds and three penalty contracts, with the
     * penalties spread over the dealers so each one is played twice in a four-seat, 20-deal match.
     */
    fun rifkiContractsForDealer(dealerSeat: Int): List<CompendiumContract> {
        val penalties = RIFKI_PENALTY_CONTRACTS.size
        val perDealer = penalties / 2
        val start = (dealerSeat * perDealer) % penalties
        return (0 until perDealer).map { RIFKI_PENALTY_CONTRACTS[(start + it) % penalties] } + RIFKI_TRUMP_CONTRACTS
    }

    fun defaultContractsForPreset(presetId: String): List<CompendiumContract> = when (presetId) {
        "king" -> KING_CONTRACTS
        "king-rifki-turkish" -> RIFKI_PENALTY_CONTRACTS + RIFKI_TRUMP_CONTRACTS
        "trix" -> TRIX_CONTRACTS
        else -> BARBU_CONTRACTS
    }

    /** Per-dealer contract pools for [presetId]'s default match. */
    fun defaultScheduleForPreset(presetId: String, seatCount: Int): Map<Int, List<CompendiumContract>> = when (presetId) {
        "king-rifki-turkish" -> (0 until seatCount).associateWith { rifkiContractsForDealer(it) }
        else -> defaultContractsForPreset(presetId).let { contracts -> (0 until seatCount).associateWith { contracts } }
    }

    fun createMatch(
        ruleset: Ruleset,
        seatCount: Int = 4,
        contracts: List<CompendiumContract>? = null
    ): CompendiumMatchState =
        CompendiumMatchState(
            ruleset = ruleset,
            seatCount = seatCount,
            availableContractsPerDealer = contracts?.let { list -> (0 until seatCount).associateWith { list } }
                ?: defaultScheduleForPreset(ruleset.presetId, seatCount),
            cumulativeScores = (0 until seatCount).associateWith { 0 }
        )

    fun selectContract(state: CompendiumMatchState, dealerSeat: Int, contractId: String): CompendiumMatchState {
        require(state.activeContract == null) { "Active contract ${state.activeContract?.id} must be scored before selecting another" }
        require(dealerSeat == state.activeDealerSeat) { "Only active Dealer may pick contract" }
        val pool = state.availableContractsPerDealer.getValue(dealerSeat)
        val chosen = requireNotNull(pool.firstOrNull { it.id == contractId }) { "Contract $contractId unavailable for Seat $dealerSeat" }
        return state.copy(
            availableContractsPerDealer = state.availableContractsPerDealer + (dealerSeat to (pool - chosen)),
            activeContract = chosen,
            doubles = emptyMap()
        )
    }

    fun applyDouble(state: CompendiumMatchState, doublerSeat: Int, targetSeat: Int, isRedouble: Boolean = false): CompendiumMatchState {
        require(state.ruleset.boolRule("doublingEnabled", true)) { "Doubling disabled by House Rules" }
        require(doublerSeat in 0 until state.seatCount && targetSeat in 0 until state.seatCount) {
            "Double names a seat outside the match: $doublerSeat -> $targetSeat"
        }
        require(doublerSeat != targetSeat) { "A seat cannot double itself" }
        val mult = if (isRedouble) 4 else 2
        return state.copy(doubles = state.doubles + ((doublerSeat to targetSeat) to mult))
    }

    fun recordDealScores(state: CompendiumMatchState, rawDealScores: Map<Int, Int>): CompendiumMatchState {
        require(state.activeContract != null) { "No active Compendium contract to score" }
        val updated = state.cumulativeScores.toMutableMap()
        for ((seat, delta) in rawDealScores) {
            updated[seat] = updated.getValue(seat) + delta
        }
        // Apply pairwise Barbu doubles/redoubles
        for ((pair, mult) in state.doubles) {
            val (doubler, target) = pair
            val diff = (rawDealScores[doubler] ?: 0) - (rawDealScores[target] ?: 0)
            val swing = diff * (mult - 1)
            updated[doubler] = updated.getValue(doubler) + swing
            updated[target] = updated.getValue(target) - swing
        }
        val nextDealer = if (state.availableContractsPerDealer.getValue(state.activeDealerSeat).isEmpty()) {
            (state.activeDealerSeat + 1) % state.seatCount
        } else {
            state.activeDealerSeat
        }
        return state.copy(
            completedDeals = state.completedDeals + 1,
            activeDealerSeat = nextDealer,
            activeContract = null,
            doubles = emptyMap(),
            cumulativeScores = updated
        )
    }
}

object CompendiumFamily : GameFamilyEngine {
    override val familyId: String = CompendiumEngine.FAMILY_ID
    override val displayName: String = "Compendium / Multi-Contract"
    override val description: String = "Rotating multi-contract marathons (Barbu, King, Custom Medley) composing sub-Deals from other Game Families."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("dealerChoosesContract", "Dealer Chooses Contract", "Dealer selects from remaining contracts vs. fixed rotation.", "true", listOf("true", "false")),
        HouseRuleSpec("doublingEnabled", "Doubling & Redoubling", "Allow pairwise doubling of Deal score differences.", "true", listOf("true", "false"))
    )

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private fun compPreset(
        id: String,
        name: String,
        summary: String,
        region: String,
        hr: Map<String, String>,
        deckId: String = DeckSystemIds.FRENCH_52,
        minP: Int = 4,
        maxP: Int = 4,
        rec: Set<Int> = setOf(4),
        extraRegions: Set<String> = emptySet()
    ) =
        PresetMetadata(
            id = id, familyId = familyId, displayName = name, summary = summary,
            minPlayers = minP, maxPlayers = maxP, recommendedPlayers = rec,
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = modes,
            defaultRuleset = Ruleset("preset-$id", familyId, id, name, deckId, houseRules = hr),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"),
                CatalogFacets.DECK_SYSTEM to setOf(deckId),
                CatalogFacets.REGION to (setOf(region) + extraRegions),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"),
                CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"),
                CatalogFacets.COMPLEXITY to setOf("Complex"),
                CatalogFacets.SKILL_LUCK to setOf("High Strategy"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"),
                CatalogFacets.RELATED_GAMES to setOf("hearts", "spades", "sevens", "swiss-jass")
            ),
            quickRules = QuickRules(
                objective = "Achieve the highest net score across all positive and negative sub-contracts.",
                turnFlow = "Each Dealer selects each of the sub-contracts once (with optional doubling or multipliers).",
                scoringSummary = "Sub-contracts combine positive, avoidance, or weighted-multiplier Deals across a full table cycle."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        )

    override val presets: List<PresetMetadata> = listOf(
        compPreset("barbu", "Barbu", "French 28-deal 4-player compendium blending 5 avoidance contracts, Trumps, Domino/Sevens, and strategic doubling.", "Western Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "true")),
        compPreset("king", "King", "Eastern European multi-contract marathon rotating through 6 negative contracts followed by 4 positive trump rounds.", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false")),
        compPreset("trix", "Trix (Trex)", "Beloved Middle Eastern / Levantine 20-deal compendium choosing 4 avoidance contracts (King of Hearts, Diamonds, Queens, Collections) plus the positive Trix/Sevens layout!", "Middle East", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "true")),
        compPreset("coiffeur-jass", "Coiffeur Jass", "Switzerland's celebrated 10-contract weighted-multiplier 2v2 Jass compendium (4 Trumps, Obenabe, Undeufe, Slalom, Gusti, Misère)!", "Western Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false"), deckId = DeckSystemIds.SWISS_36),
        compPreset("herzeln", "Herzeln (Austrian Compendium)", "Austria & Alpine Europe's lively 32-card 8-contract compendium rotating through No Tricks, No Hearts, No Obers, No King of Hearts, Trumps, and Domino/Sevens!", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false"), deckId = DeckSystemIds.STRIPPED_32),
        compPreset("loba-carioca", "Carioca (Chilean Multi-Contract Rummy)", "Chile & South America's iconic 108-card 10-Deal progressive contract compendium advancing from 2 Trios all the way to the dazzling 13-card Royal Scale!", "Latin America", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false", "jokersWild" to "true"), deckId = DeckSystemIds.FRENCH_54_JOKERS),
        compPreset("telefunken", "Telefunken (Ecuadorian 7-Contract Compendium)", "Ecuador & Andean South America's beloved 108-card 7-Deal progressive Rummy compendium featuring 7 limited 'Buy' tokens and escalating Trios/Quartets/Scales!", "Latin America", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false", "jokersWild" to "true", "buyTokensPerMatch" to "7"), deckId = DeckSystemIds.FRENCH_54_JOKERS),
        compPreset("king-rifki-turkish", "Rıfkı / Turkish King (20-Deal Compendium)", "Turkey's celebrated 20-Deal 4-player compendium balancing 6 negative avoidance rounds (led by the -320 King of Hearts 'Rıfkı'!) against 8 positive Trump rounds!", "Middle East", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false")),
        compPreset("custom-medley", "Custom Medley", "A dealer's-choice contract night: each deal the dealer picks a contract from the Barbu set (custom playlists are planned).", "Global", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "true")),
        // Batch 11 Low-Count Tag Boosters (Compendium + Extended + Expert + Africa/Europe/7+P)
        compPreset("lora-balkan", "Lora (Balkan & Libyan 32-Card Compendium)", "Serbia, Croatia, Bosnia & Libya's celebrated 32-card 24-to-28-Deal compendium blending Hearts, Queens, King of Hearts, Jack of Clubs, Tricks, and the iconic variable-anchor Lora domino layout!", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false", "contractCount" to "7"), deckId = DeckSystemIds.STRIPPED_32, extraRegions = setOf("Africa", "Mediterranean")),
        compPreset("rentz-romanian", "Rentz (Romanian 8-Contract Compendium)", "Romania's national 8-contract café compendium (8 cards per player, up to 48 Deals!) combining King of Hearts, Queens, Diamonds, Tricks, 10♣, Whist, all-in Totale, and the domino Rentz layout!", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false", "contractCount" to "8"), deckId = DeckSystemIds.STRIPPED_32, minP = 3, maxP = 6, rec = setOf(4)),
        compPreset("canadian-salad", "Canadian Salad (6-Hand Avoidance Compendium)", "North America's beloved 3–8 player progressive avoidance compendium: No Tricks, No Hearts, No Queens, No King of Spades, No Last Trick, and the explosive 560-point 'Salad' finale combining all five!", "North America", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false", "contractCount" to "6"), deckId = DeckSystemIds.FRENCH_52, minP = 3, maxP = 8, rec = setOf(4, 6)),
        compPreset("bismarck-swedish", "Bismarck (Nordic Trick-Quota Compendium)", "Sweden & Finland's storied 3–4 player 16-to-24-Deal trick compendium rotating Trumps (with Kitty exchange), No-Trump, Misère, and Dealer's Choice against asymmetric trick quotas!", "Western Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false", "contractCount" to "4"), deckId = DeckSystemIds.FRENCH_52, minP = 3, maxP = 4, rec = setOf(3, 4), extraRegions = setOf("Central/Eastern Europe"))
    ).map { it.withOwnRules() }
}
