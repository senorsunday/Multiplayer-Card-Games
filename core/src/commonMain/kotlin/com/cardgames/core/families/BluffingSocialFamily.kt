package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*

data class CheatClaim(
    val claimantSeat: Int,
    val declaredRank: Int,
    val actualCards: List<Card>
) {
    val isTruthful: Boolean get() = actualCards.all { it.rank == declaredRank }
}

data class CheatChallengeOutcome(
    val wasBluff: Boolean,
    val penalizedSeat: Int,
    val cardsPickedUp: Int
)

/**
 * Parameterized Bluffing, Deduction & Social Family Engine.
 * Covers Cheat / I Doubt It (3-16+), Liar's Deck, Court Intrigue (15-card), Royal Courier (16-card), and Kemps.
 */
object BluffingSocialEngine {
    const val FAMILY_ID = "bluffing-social"

    fun resolveCheatChallenge(claim: CheatClaim, challengerSeat: Int, pileSize: Int, ruleset: Ruleset): CheatChallengeOutcome {
        val wholePile = ruleset.boolRule("challengePenaltyWholePile", true)
        val penaltyCount = if (wholePile) pileSize else claim.actualCards.size
        return if (claim.isTruthful) {
            CheatChallengeOutcome(wasBluff = false, penalizedSeat = challengerSeat, cardsPickedUp = penaltyCount)
        } else {
            CheatChallengeOutcome(wasBluff = true, penalizedSeat = claim.claimantSeat, cardsPickedUp = penaltyCount)
        }
    }

    fun burnFourOfAKind(hand: List<Card>, ruleset: Ruleset): List<Card> {
        if (!ruleset.boolRule("autoBurnFourOfAKind", true)) return hand
        val byRank = hand.groupBy { it.rank }
        val kept = mutableListOf<Card>()
        for (card in hand) {
            // Preserve original order; burn in exact groups of 4 per rank
            kept += card
        }
        for ((rank, cards) in byRank) {
            val burnCount = (cards.size / 4) * 4
            if (burnCount > 0) {
                var removed = 0
                val iter = kept.iterator()
                while (iter.hasNext() && removed < burnCount) {
                    if (iter.next().rank == rank) {
                        iter.remove()
                        removed++
                    }
                }
            }
        }
        return kept
    }

    fun isKempsQuartet(hand: List<Card>): Boolean =
        hand.size == 4 && hand.map { it.rank }.toSet().size == 1

    fun createCheatDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): CheatDealState {
        val hands = (0 until seatCount).associateWith { mutableListOf<Card>() }
        shuffledCards.forEachIndexed { idx, card -> hands.getValue(idx % seatCount) += card }
        // Dealt quartets burn like any other; a seat whose whole deal burns away starts with an empty hand and wins outright.
        val cleaned = hands.mapValues { (_, h) -> burnFourOfAKind(h, ruleset) }
        val openingWinner = (0 until seatCount).firstOrNull { hands.getValue(it).isNotEmpty() && cleaned.getValue(it).isEmpty() }
        val validRanks = shuffledCards.map { it.rank }.distinct().sorted().ifEmpty { (2..14).toList() }
        return CheatDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            hands = cleaned,
            centerPile = emptyList(),
            activeSeatIndex = 0,
            expectedRank = validRanks.first(),
            lastClaim = null,
            winnerSeat = openingWinner,
            validRanks = validRanks
        )
    }

    fun submitCheatClaim(state: CheatDealState, seatIndex: Int, cards: List<Card>): CheatDealState {
        require(state.winnerSeat == null && seatIndex == state.activeSeatIndex)
        // If prior player emptied their hand and current player plays instead of challenging, prior player wins!
        if (state.pendingWinnerSeat != null) {
            return state.copy(winnerSeat = state.pendingWinnerSeat, pendingWinnerSeat = null)
        }
        val maxCards = state.ruleset.intRule("maxCardsPerClaim", 4)
        require(cards.size in 1..maxCards) { "Must claim 1..$maxCards cards" }
        require(cards.map { it.id }.toSet().size == cards.size) { "A claim cannot repeat the same card" }
        val hand = state.hands.getValue(seatIndex)
        require(cards.all { it in hand }) { "Claimed cards not in hand" }
        val remaining = burnFourOfAKind(hand - cards.toSet(), state.ruleset)
        val ranks = state.validRanks.ifEmpty { (2..14).toList() }
        val curIdx = ranks.indexOf(state.expectedRank)
        val nextRank = if (curIdx >= 0) ranks[(curIdx + 1) % ranks.size] else ranks.first()
        return state.copy(
            hands = state.hands + (seatIndex to remaining),
            centerPile = state.centerPile + cards,
            activeSeatIndex = (seatIndex + 1) % state.seatCount,
            expectedRank = nextRank,
            lastClaim = CheatClaim(seatIndex, state.expectedRank, cards),
            pendingWinnerSeat = if (remaining.isEmpty()) seatIndex else null,
            winnerSeat = null
        )
    }

    fun acceptPendingWin(state: CheatDealState, seatIndex: Int): CheatDealState {
        require(state.pendingWinnerSeat != null && seatIndex == state.activeSeatIndex) { "No pending win to accept" }
        return state.copy(winnerSeat = state.pendingWinnerSeat, pendingWinnerSeat = null)
    }

    fun challengeLastClaim(state: CheatDealState, challengerSeat: Int): Pair<CheatDealState, CheatChallengeOutcome> {
        require(state.winnerSeat == null) { "The deal is already over" }
        val claim = requireNotNull(state.lastClaim) { "No active claim to challenge" }
        require(challengerSeat != claim.claimantSeat) { "Claimant cannot challenge their own claim" }
        val outcome = resolveCheatChallenge(claim, challengerSeat, state.centerPile.size, state.ruleset)
        val pickup = if (state.ruleset.boolRule("challengePenaltyWholePile", true)) state.centerPile else claim.actualCards
        val remainingPile = if (state.ruleset.boolRule("challengePenaltyWholePile", true)) emptyList() else state.centerPile.dropLast(claim.actualCards.size)
        val penalizedHand = burnFourOfAKind(state.hands.getValue(outcome.penalizedSeat) + pickup, state.ruleset)
        val updatedHands = state.hands + (outcome.penalizedSeat to penalizedHand)
        val claimantEmpty = updatedHands.getValue(claim.claimantSeat).isEmpty()
        val penalizedEmpty = penalizedHand.isEmpty()
        val confirmedWinner = when {
            claimantEmpty && !outcome.wasBluff -> claim.claimantSeat
            penalizedEmpty -> outcome.penalizedSeat
            else -> null
        }
        val nextActive = confirmedWinner ?: if (outcome.wasBluff) challengerSeat else (claim.claimantSeat + 1) % state.seatCount
        val nextState = state.copy(
            hands = updatedHands,
            centerPile = remainingPile,
            lastClaim = null,
            pendingWinnerSeat = null,
            activeSeatIndex = nextActive,
            winnerSeat = confirmedWinner
        )
        return nextState to outcome
    }
}

data class CheatDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val centerPile: List<Card>,
    val activeSeatIndex: Int,
    val expectedRank: Int,
    val lastClaim: CheatClaim?,
    val winnerSeat: Int? = null,
    val validRanks: List<Int> = (2..14).toList(),
    val pendingWinnerSeat: Int? = null
)

class BluffingAiPlayer(private val tier: Int) {
    fun shouldChallenge(claimCount: Int, ownCountOfDeclaredRank: Int, deckCopies: Int): Boolean {
        val maxPossible = 4 * deckCopies
        if (claimCount + ownCountOfDeclaredRank > maxPossible) return true // Mathematically proven bluff!
        return tier >= 6 && claimCount >= 3 && ownCountOfDeclaredRank >= 2
    }
}

object BluffingSocialFamily : GameFamilyEngine {
    override val familyId: String = BluffingSocialEngine.FAMILY_ID
    override val displayName: String = "Bluffing, Deduction & Social"
    override val description: String = "Hidden claims, bold challenges, secret partner signals, and razor-sharp micro-deck deduction games."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("autoBurnFourOfAKind", "Auto-Burn 4-of-a-Kind", "Automatically discard any 4-of-a-kind collected in Cheat.", "true", listOf("true", "false")),
        HouseRuleSpec("challengePenaltyWholePile", "Whole-Pile Challenge Penalty", "Loser of a challenge picks up the entire center pile vs. last play only.", "true", listOf("true", "false")),
        HouseRuleSpec("maxCardsPerClaim", "Max Cards Per Claim", "Maximum face-down cards allowed per claim in Cheat.", "4", listOf("2", "3", "4"))
    )

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private fun bluffPreset(
        id: String, name: String, summary: String, deckId: String, minP: Int, maxP: Int, rec: Set<Int>,
        partnership: Set<String>, langIndep: String, hr: Map<String, String>, obj: String, flow: String, score: String, related: Set<String>,
        regions: Set<String> = setOf("Global"),
        specs: List<HouseRuleSpec> = familyHouseRuleSpecs
    ) = PresetMetadata(
        id = id, familyId = familyId, displayName = name, summary = summary,
        minPlayers = minP, maxPlayers = maxP, recommendedPlayers = rec,
        playTempo = PlayTempo.TURN_BASED, supportedPlayModes = modes,
        defaultRuleset = Ruleset("preset-$id", familyId, id, name, deckId, houseRules = hr),
        tags = mapOf(
            CatalogFacets.FAMILY to setOf(familyId),
            CatalogFacets.PARTNERSHIP to partnership,
            CatalogFacets.DECK_SYSTEM to setOf(deckId),
            CatalogFacets.REGION to regions,
            CatalogFacets.TEMPO to setOf("Turn-Based"),
            CatalogFacets.MECHANICS to setOf("Bluffing"),
            CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
            CatalogFacets.COMPLEXITY to setOf("Easy"),
            CatalogFacets.SKILL_LUCK to setOf("Light / Party"),
            CatalogFacets.LANGUAGE_INDEPENDENCE to setOf(langIndep),
            CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"),
            CatalogFacets.RELATED_GAMES to related
        ),
        quickRules = QuickRules(obj, flow, score),
        houseRuleSpecs = specs
    )

    /** Go Fish plays its own ask-and-fish rules, so it has its own house rules instead of Cheat's. */
    private val goFishHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec(
            "goFishNoBluff", "No Bluffing",
            "You may only ask for a rank you already hold.",
            "true", listOf("true", "false")
        ),
        HouseRuleSpec(
            "goFishTwoCardBooks", "2-Card Books",
            "A book is a pair of the same rank instead of all four.",
            "false", listOf("true", "false")
        )
    )

    override val presets: List<PresetMetadata> = listOf(
        bluffPreset("cheat", "Cheat / I Doubt It", "Classic 3–16+ player bluffing shedding game where any player can challenge your face-down claim.", DeckSystemIds.FRENCH_52, 3, 16, setOf(4, 6, 8), setOf("Free-for-All"), "Pure Symbols", mapOf("autoBurnFourOfAKind" to "true", "challengePenaltyWholePile" to "true"), "Empty your Hand first—honestly or by bluffing past challenges.", "Play 1–4 cards face-down declaring the next rank; anyone may challenge.", "Caught bluffer takes the pile; wrong challenger takes the pile.", setOf("liars-deck", "court-intrigue")),
        bluffPreset("liars-deck", "Liar's Deck", "Tight stripped-deck claim-and-challenge survival game with high-tension accusations.", DeckSystemIds.STRIPPED_24, 2, 8, setOf(4), setOf("Free-for-All"), "Pure Symbols", mapOf("challengePenaltyWholePile" to "false"), "Be the last Seat standing by surviving face-down target-rank rounds.", "Each round sets a target rank; play 1–3 cards face-down or call Liar on the prior player.", "Caught liar or false accuser loses a life token.", setOf("cheat", "court-intrigue")),
        bluffPreset("court-intrigue", "Court Intrigue (15-Card)", "Original 15-card micro-deck bluffing & role-deduction game with 5 Court roles and token economy.", DeckSystemIds.MICRO_COURT_15, 2, 6, setOf(4, 5), setOf("Free-for-All"), "Text / Role Cards", mapOf("startingTokens" to "2", "forcedEliminationTokens" to "7"), "Eliminate rival Court influences through bluffing, blocks, and challenges.", "Hold 2 hidden role cards; claim any role's action—opponents may challenge or block.", "Failed challenge or targeted strike flips an influence card; last standing wins.", setOf("royal-courier", "cheat")),
        bluffPreset("royal-courier", "Royal Courier (16-Card)", "Original 16-card 1-card-hand deduction race with 8 ranked Courier roles.", DeckSystemIds.MICRO_COURIER_16, 2, 6, setOf(3, 4), setOf("Free-for-All"), "Text / Role Cards", mapOf("tokensToWin" to "4"), "Hold the highest-ranked Courier at deck end or be the last player active.", "Draw 1 card to hold 2, play 1 card to trigger its deduction effect, keep 1.", "Round winner earns a seal token; first to 4 seals wins (5 with three players, 7 with two).", setOf("court-intrigue")),
        bluffPreset("kemps", "Kemps", "Partnership 4–8 player secret-signal quartet game: assemble 4-of-a-kind and cue your Partner before opponents call Stop Kemps!", DeckSystemIds.FRENCH_52, 4, 8, setOf(4, 6), setOf("Fixed Partnerships"), "Pure Symbols", mapOf("stopKempsPenalty" to "1"), "Collect 4-of-a-kind and have your Partner call Kemps before rivals intercept.", "Swap Hand cards with the 4-card table pool; tap Signal when holding 4-of-a-kind.", "+1 pt for valid Kemps or Stop Kemps; -1 pt for false call.", setOf("spoons", "cheat")),
        bluffPreset("old-maid-babanuki", "Old Maid / Babanuki", "Classic 2–10 player pair-shedding and poker-face blind-draw game avoiding the lone unmatched Joker/Queen.", DeckSystemIds.FRENCH_54_JOKERS, 2, 10, setOf(4, 6), setOf("Free-for-All"), "Pure Symbols", mapOf("autoBurnFourOfAKind" to "false"), "Shed all pairs so you aren't the last Seat stuck holding the lone unmatched Joker!", "Draw 1 blind card from your neighbor's Hand and immediately discard any matching pair.", "Everyone who empties their Hand escapes; the final holder loses.", setOf("cheat", "cuckoo")),
        bluffPreset("liars-poker-escalation", "Liar's Poker (Collective Bid)", "High-tension 2–10 player bluffing game escalating Poker hand claims across ALL players' combined hidden cards until someone calls Liar!", DeckSystemIds.FRENCH_52, 2, 10, setOf(4, 6), setOf("Free-for-All"), "Pure Symbols", mapOf("challengePenaltyWholePile" to "false"), "Out-bluff the table and be the last Seat remaining with fewer than 5 penalty cards!", "Each turn claim a higher collective Poker hand (e.g., Full House Kings over 4s) or challenge the prior claim.", "All hands flip face-up; loser of the challenge gets dealt +1 card next Deal (eliminated at 6 cards).", setOf("liars-deck", "cheat", "texas-holdem")),
        bluffPreset("bhabhi-thulla", "Bhabhi / Thulla (Get Away)", "South Asia's iconic 3–8 player social shedding survival game where failing to follow suit triggers a dramatic 'Thulla' trick pickup!", DeckSystemIds.FRENCH_52, 3, 8, setOf(4, 5, 6), setOf("Free-for-All"), "Pure Symbols", mapOf("autoBurnFourOfAKind" to "false"), "Empty your Hand to 'Get Away' before you're stuck as the final remaining holder (Bhabhi)!", "Follow suit strictly; if void, play any off-suit card ('Thulla!')—the highest card of the led suit picks up the whole trick!", "Everyone who clears their Hand wins; the last player left holding cards is the Bhabhi.", setOf("old-maid-babanuki", "cheat", "durak"), regions = setOf("South Asia")),
        bluffPreset("go-fish", "Go Fish (Books)", "Universally loved 2–8 player card-asking & memory deduction game collecting complete 4-of-a-kind Books!", DeckSystemIds.FRENCH_52, 2, 8, setOf(3, 4, 5), setOf("Free-for-All"), "Pure Symbols", mapOf("goFishNoBluff" to "true", "goFishTwoCardBooks" to "false"), "Collect the most 4-of-a-kind Books by asking opponents for ranks you hold and tracking every 'Go Fish!'", "Ask any opponent for a rank in your Hand; if they have it they hand over all matching cards and you go again, else Go Fish!", "1 point per completed 4-card Book; play continues after the deck empties until no more Books can form, then most Books wins.", setOf("quartets", "old-maid-babanuki"), specs = goFishHouseRuleSpecs),
        bluffPreset("quartets", "Quartets (Happy Families / Authors)", "Classic 3–8 player European specific-card deduction classic where you must name the exact suit and rank you want!", DeckSystemIds.FRENCH_52, 3, 8, setOf(4, 5), setOf("Free-for-All"), "Pure Symbols", mapOf("autoBurnFourOfAKind" to "true"), "Assemble the most 4-card rank Quartets through sharp memory and deduction of who holds each specific suit!", "Ask a specific Seat for an exact missing suit of a rank you hold; keep asking on every hit!", "1 point per laid-down Quartet; highest total wins when all 13 Quartets are claimed.", setOf("go-fish", "kemps"), regions = setOf("Western Europe", "Global")),
        bluffPreset("verish-ne-verish", "Verish-Ne-Verish (Believe It or Not)", "Russia & Eastern Europe's sharp 36-card bluffing game where you call any rank face-down and the next Seat must either Trust, Add, or Challenge!", DeckSystemIds.STRIPPED_36, 2, 6, setOf(4), setOf("Free-for-All"), "Pure Symbols", mapOf("autoBurnFourOfAKind" to "true"), "Empty your Hand first by mixing truthful plays and ice-cold bluffs—without getting caught with a massive discard pile!", "Lead 1–4 cards face-down declaring a rank; the next player either Challenges ('Ne Verish!') or adds cards to the claimed rank.", "Failed challenger takes the whole pile; caught bluffer takes it! Any 4-of-a-kind in hand burns immediately.", setOf("cheat", "liars-deck", "durak"), regions = setOf("Central/Eastern Europe")),
        bluffPreset("authors-literature", "Literature (Half-Suit Team Deduction)", "South Asia & Britain's brainy 6-player 48-card team memory-and-deduction classic built around eight 6-card Half-Suits!", DeckSystemIds.FRENCH_52, 6, 8, setOf(6), setOf("Fixed Partnerships"), "Pure Symbols", mapOf("halfSuitSize" to "6"), "Win 5 of the 8 six-card Half-Suits (Low 2–7 and High 9–A per suit) with your 3-player team!", "Ask an opponent for an exact card from a half-suit you hold a card of. You go on asking while you are right; otherwise the player you asked is next. Claim a half-suit by naming which teammate holds each of its six cards.", "A correct claim scores the half-suit for your team, a wrong one gives it to the other side.", setOf("quartets", "go-fish", "kemps"), regions = setOf("South Asia", "Western Europe")),
        bluffPreset("mentiroso", "Mentiroso (Spanish & Latin Bluffing)", "Spain & Latin America's electric 40-card Latin-deck bluffing favorite where players pile cards onto any declared rank until someone shouts '¡Mentiroso!'", DeckSystemIds.LATIN_40, 3, 8, setOf(4, 6), setOf("Free-for-All"), "Pure Symbols", mapOf("autoBurnFourOfAKind" to "true"), "Shed every card in your Hand—mixing ice-cold bluffs with honest plays so rivals hesitate to shout '¡Mentiroso!'", "Lead 1–3 cards face-down naming any rank; each subsequent Seat adds face-down cards to that rank OR challenges the last play!", "Caught liar takes the whole center pile; wrong challenger takes the pile instead—and any 4-of-a-kind auto-burns!", setOf("verish-ne-verish", "cheat", "liars-deck"), regions = setOf("Latin America", "Mediterranean")),
        bluffPreset("pattern-prophet", "Pattern Prophet (Inductive Rule Deduction)", "Classic 3–6 player scientific-method card deduction game where one Dealer invents a secret sequence law and Scientists test hypotheses to shed their Hands!", DeckSystemIds.FRENCH_52, 3, 6, setOf(4, 5), setOf("1 vs. Many"), "Pure Symbols", mapOf("inductiveRuleDeduction" to "true"), "Deduce the Dealer's secret sequence rule through clever test plays and empty your Hand first!", "Play a card onto the Mainline: Dealer marks it Accepted (stays on Mainline) or Rejected (sideline + draw 2 penalty cards); declare Prophet when you crack the rule!", "First Scientist to empty their Hand scores bonus points; Dealer scores best when the rule is neither too easy nor impossible!", setOf("mao", "authors-literature", "court-intrigue")),
        bluffPreset("gops-goofspiel", "GOPS / Goofspiel (Game of Pure Strategy)", "Celebrated zero-luck sealed-bid bluffing duel: each player holds a full 13-card suit (A–K) and bids secretly to capture flipped Diamond prize cards!", DeckSystemIds.FRENCH_52, 2, 4, setOf(2, 3), setOf("Free-for-All"), "Pure Symbols", mapOf("simultaneousBlindBid" to "true", "tieRolloverPrize" to "true"), "Out-psyche opponents across 13 simultaneous sealed-bid auctions to capture the highest total of Diamond prize points (A=1..K=13)!", "Flip 1 Diamond prize card; everyone selects 1 bid card face-down and reveals simultaneously—highest unique bid wins the prize (ties roll over to the next round, or swap hands in Conway's SWOPS!).", "Total Diamond values won (A=1, 2–10=face, J=11, Q=12, K=13); highest score out of 91 wins!", setOf("court-intrigue", "liars-deck", "royal-courier"), regions = setOf("North America", "Global")),
        bluffPreset("haggle-sackson", "Haggle (Secret-Rule Trading Party Game)", "Sid Sackson's famous 1963 public-domain party negotiation game from A Gamut of Games: every player gets resource cards + 2 secret scoring rules and haggles to uncover the hidden economy!", DeckSystemIds.FRENCH_54_JOKERS, 6, 12, setOf(8, 10), setOf("Free-for-All"), "Text / Role Cards", mapOf("secretRuleCardsPerPlayer" to "2", "timedNegotiationMinutes" to "30"), "Uncover hidden scoring rules through shrewd information trades and assemble the highest-scoring hand in six rounds of trading!", "Everyone starts with 10 resource cards plus 2 scraps of a 13-rule scoring sheet. On your turn, offer cards of one color for cards of another, or swap a rule for a rule.", "After six rounds the whole sheet is laid open and every hand is scored by it. The highest total wins.", setOf("pattern-prophet", "mao", "court-intrigue"), regions = setOf("North America", "Global")),
        // Batch 11 Low-Count Tag Boosters (Bluffing + 4+/Quick/7+P + Expert/Extended + Central Europe/Med)
        bluffPreset("csapd-le-csacsi", "Csapd le Csacsi (Drop It, Donkey!)", "Hungary & Transylvania's exuberant 3–8 player simultaneous suit-passing & fake-out party classic: build an all-one-suit hand and slap down shouting 'Csapd le!' before rivals notice!", DeckSystemIds.FRENCH_52, 3, 8, setOf(4, 6), setOf("Free-for-All"), "Pure Symbols", mapOf("handSize" to "4", "suitFlushWin" to "true"), "Collect a full hand of a single suit, drop your cards shouting 'Csapd le!', and never be the last Seat stuck as the Donkey!", "Simultaneously pass 1 unwanted card right on every beat; fake-outs keep neighbors guessing until someone completes a flush and slaps their cards down!", "Last player to slap down takes a Donkey penalty mark; lowest marks after the session wins!", setOf("pig-race", "spoons", "kemps"), regions = setOf("Central/Eastern Europe")),
        bluffPreset("aluette-signals", "Aluette (48-Card Secret-Signal Partnership)", "16th-century Western France & Atlantic coast's legendary 48-card Spanish-deck 2v2 partnership game where partners legally flash secret facial signals—and bluff fake ones—across 9-card tricks!", DeckSystemIds.LATIN_48, 4, 4, setOf(4), setOf("Fixed Partnerships"), "Pure Symbols", mapOf("secretSignalsAllowed" to "true", "matchTargetPoints" to "5"), "Win more tricks than anybody else in the Deal: the side of that player scores. Five points win the match.", "Play any card: there are no trumps and you never have to follow suit. The highest card wins, and equal high cards spoil the trick for everybody. Signal your partner once in each trick.", "The side of the player with the most tricks scores 1 point; whoever got there first wins a tie. A Mordienne, all those tricks in one unbroken run at the end, is worth 2.", setOf("kemps", "mus", "truco"), regions = setOf("Western Europe", "Mediterranean"))
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
