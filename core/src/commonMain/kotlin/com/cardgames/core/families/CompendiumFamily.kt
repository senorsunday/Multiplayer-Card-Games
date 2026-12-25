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

    /** Every evening of contracts has its own menu, order and scoring. */
    private val eveningRules: Map<String, QuickRules> = mapOf(
        "barbu" to QuickRules(
            "Finish the 28 Deals with the highest total. Penalties count against you, Trumps and Dominoes count for you.",
            "The declarer names one contract they have not played yet, the others may double, and then the trick game or the Domino layout is played. Aces are high, and a player who cannot follow must trump if there are trumps.",
            "No Tricks -2 each; No Hearts -2 each and -6 for the Ace; No Queens -6 each; No King of Hearts -20; No Last Two -10 and -20; Trumps +5 a trick; Dominoes +45, +20, +5 and -5."
        ),
        "king" to QuickRules(
            "Have the highest total after ten Deals.",
            "The contract is fixed by the Deal. In the first six Deals you follow suit and try not to win what it penalises. In the last four each player in turn names a trump suit, or No Trump, and every trick is good.",
            "No Tricks -20 each; No Hearts -20 each; No Men -30 for each Jack and King; No Queens -50 each; No Last Two -90 each; No King of Hearts -160; Trumps +25 a trick."
        ),
        "king-rifki-turkish" to QuickRules(
            "Finish the 20 Deals above zero, or at least with the highest total.",
            "The declarer names a contract and everyone plays 13 tricks. In a penalty Deal you must throw a penalty card as soon as you cannot follow suit, and slip one under a higher card when you can. In a trump Deal you must trump when you cannot follow.",
            "No Tricks -50 each; No Hearts -30 each; No Men -60 for each Jack and King; No Queens -100 each; No Last Two -180 each; Rıfkı -320; Trumps +50 a trick."
        ),
        "trix" to QuickRules(
            "Have the highest total after 20 Deals.",
            "The king of the kingdom names one of the contracts they have left. Holders of the King of Hearts or of Queens may expose them before the first lead. Follow suit; there are no trumps. In Trix, cards are laid out in suits from the Jacks.",
            "King of Hearts -75; Diamonds -10 each; Queens -25 each; Collections -15 a trick; Trix +200, +150, +100 and +50 in the order players finish."
        ),
        "herzeln" to QuickRules(
            "Have the highest total after eight Deals.",
            "The contract is fixed by the Deal. Follow suit, no trumps. The Ten ranks between the Ace and the King.",
            "Hearts cost their card values (Ace 11, Ten 10, King 4, Queen 3, Jack 2, others 1); Tricks +10 each; No Tricks -10 each; No Queens -20 each; No King of Hearts -40; Last Trick +40; No Last Trick -40; Dominoes 0, -10, -20 and -30."
        ),
        "lora-balkan" to QuickRules(
            "Have the lowest total after 28 Deals.",
            "The dealer names one of their contracts and you follow suit without trumps. In Lora the first card sets the starting rank, and each suit is then built upwards, passing from the Ace to the 7.",
            "No Tricks 1 each; Most Tricks takes 1 off for each; No Queens 2 each; No Hearts 1 each, but 8 off for taking all of them; No Jack of Clubs 8; King of Hearts 4 and last trick 4; Lora takes 8 off for the winner and adds 1 for each card left in the other hands."
        ),
        "rentz-romanian" to QuickRules(
            "Have the highest total when every player has declared all eight contracts.",
            "The declarer names a contract they have not played. Follow suit, no trumps. In Rentz, suits are laid out from a middle rank, an Ace lets you play again and the lowest card makes the next player miss a turn.",
            "King of Hearts -200; Queens -40 each; Diamonds -30 each; Tricks -50 each; Totals counts all four at once; Ten of Clubs +200; Whist +50 a trick; Rentz +400, +200, +100 and nothing for the rest."
        ),
        "bismarck-swedish" to QuickRules(
            "Beat your quota of tricks by more than your rivals over all the Deals.",
            "The dealer picks up the four table cards. With three players the dealer then throws away four; with four players cards are passed on until everybody holds 13. Then the Deal is played in the contract named, following suit, without having to trump.",
            "For three, one point for each trick above your quota and minus one for each below: 8 for the dealer, 4 for the others. In Misère the quota is 4 for the dealer and 6 for the others, and each trick below it is a point. For four, partners need 8 tricks against 5, or in Misère at most 5 against 8."
        ),
        "canadian-salad" to QuickRules(
            "Have the lowest total after six Deals.",
            "Follow suit, no trumps, and avoid whatever the Deal penalises.",
            "Tricks 10 each; Hearts 10 each; Queens 25 each; King of Spades 100; last trick 100. The sixth Deal, the Salad, counts all five together."
        ),
        "custom-medley" to QuickRules(
            "Have the highest total when every player has dealt all seven dishes.",
            "The dealer picks a dish they have not served yet and names trumps if it is Trumps. Follow suit; in Dominoes add cards beside those laid out, starting from the Eights.",
            "No Tricks -2 each; No Hearts -2 each and -6 for the Ace; No Queens -6 each; No King of Hearts -20; No Last Two -10 and -20; Trumps +5 a trick; Dominoes +45, +20, +5 and -5 for the last."
        ),
        "coiffeur-jass" to QuickRules(
            "Have the higher total once both sides have filled all ten lines.",
            "The first player names a contract their side still has open or leaves it to the next. Then nine tricks are played by the rules of that contract. Trumping is always allowed, but not below a trump already played.",
            "The side that chose counts its card points out of 157, or 257 for all nine tricks, drops the last digit and multiplies by the line: Roses 1, Shields 2, Acorns 3, Bells 4, Tops-Down 5, Bottoms-Up 6, Slalom 7, Gusti 8, Misère 9, Joker 10."
        ),
        "loba-carioca" to QuickRules(
            "Have the lowest total of leftover cards after seven Deals.",
            "Draw a card, lay down the whole contract of the Deal once you have it, add to melds on the table and throw one card.",
            "Whoever goes out scores nothing. The others count what is left in their hands: face value, 10 for court cards, 20 for an Ace and 50 for a Joker."
        ),
        "telefunken" to QuickRules(
            "Have the lowest total after seven Deals.",
            "Draw a card, lay down the contract when you hold it, add to other melds and throw one card. Out of turn you may buy the discard, which costs a token and an extra card.",
            "The first out scores nothing, the others count the cards left in their hands."
        )
    )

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
            quickRules = eveningRules.getValue(id),
            houseRuleSpecs = familyHouseRuleSpecs
        )

    override val presets: List<PresetMetadata> = listOf(
        compPreset("barbu", "Barbu", "French compendium for four: every player deals seven times and plays five avoidance contracts, Trumps and Dominoes once each, with doubling between players.", "Western Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "true")),
        compPreset("king", "King", "Ten-Deal contract game for four: six Deals of avoiding tricks, Hearts, Jacks and Kings, Queens, the last two tricks and the King of Hearts, then four trump Deals to win it all back.", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false")),
        compPreset("trix", "Trix (Trex)", "Favourite of the Levant and the Gulf: four kingdoms of five Deals in which the king plays King of Hearts, Diamonds, Queens, Collections and Trix once each.", "Middle East", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "true")),
        compPreset("coiffeur-jass", "Coiffeur Jass", "The long Jass of Switzerland: two partnerships play the same ten contracts, each once, and every contract multiplies its points by one to ten.", "Western Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false"), deckId = DeckSystemIds.SWISS_36),
        compPreset("herzeln", "Herzeln (Austrian Compendium)", "Austrian compendium of eight fixed Deals with the 32-card pack: avoid Hearts, tricks, Queens and the King of Hearts, fight over the last trick, and finish with a Domino layout.", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false"), deckId = DeckSystemIds.STRIPPED_32),
        compPreset("loba-carioca", "Carioca (Chilean Multi-Contract Rummy)", "Chile's contract rummy: seven Deals that ask for more and more, from two trios to three runs, with Jokers wild.", "Latin America", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false", "jokersWild" to "true"), deckId = DeckSystemIds.FRENCH_54_JOKERS),
        compPreset("telefunken", "Telefunken (Ecuadorian 7-Contract Compendium)", "Seven-Deal contract rummy from Ecuador with a purse of seven buying tokens for the whole match.", "Latin America", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false", "jokersWild" to "true", "buyTokensPerMatch" to "7"), deckId = DeckSystemIds.FRENCH_54_JOKERS),
        compPreset("king-rifki-turkish", "Rıfkı / Turkish King (20-Deal Compendium)", "Turkey's 20-Deal King for four: every player declares five times, three penalty contracts and two trump contracts, and the King of Hearts is the dreaded Rıfkı.", "Middle East", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false")),
        compPreset("custom-medley", "Custom Medley", "A menu for your own card night: each dealer picks one of seven dishes, five of them avoidance Deals, one with trumps and one Domino layout, and plays each dish once.", "Global", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "true")),
        // Batch 11 Low-Count Tag Boosters (Compendium + Extended + Expert + Africa/Europe/7+P)
        compPreset("lora-balkan", "Lora (Balkan & Libyan 32-Card Compendium)", "Balkan and Libyan compendium with 32 cards: each dealer has seven contracts, from No Tricks to the Lora layout, and every point is a bad point.", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false", "contractCount" to "7"), deckId = DeckSystemIds.STRIPPED_32, extraRegions = setOf("Africa", "Mediterranean")),
        compPreset("rentz-romanian", "Rentz (Romanian 8-Contract Compendium)", "Romania's contract evening for three to six players: each player declares eight contracts once, from King of Hearts to Totals, the Ten of Clubs and Rentz.", "Central/Eastern Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false", "contractCount" to "8"), deckId = DeckSystemIds.STRIPPED_32, minP = 3, maxP = 6, rec = setOf(4)),
        compPreset("canadian-salad", "Canadian Salad (6-Hand Avoidance Compendium)", "Canadian avoidance evening in six Deals: no tricks, no Hearts, no Queens, no King of Spades, no last trick, and finally all of them at once.", "North America", mapOf("dealerChoosesContract" to "false", "doublingEnabled" to "false", "contractCount" to "6"), deckId = DeckSystemIds.FRENCH_52, minP = 3, maxP = 8, rec = setOf(4, 6)),
        compPreset("bismarck-swedish", "Bismarck (Nordic Trick-Quota Compendium)", "Scandinavian quota game for three or four: the dealer takes four extra cards and has to win eight tricks, in No Trumps, Misère, a trump suit of their choice and fixed trumps: Spades for three, a turned-up suit for four.", "Western Europe", mapOf("dealerChoosesContract" to "true", "doublingEnabled" to "false", "contractCount" to "4"), deckId = DeckSystemIds.FRENCH_52, minP = 3, maxP = 4, rec = setOf(3, 4), extraRegions = setOf("Central/Eastern Europe"))
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
