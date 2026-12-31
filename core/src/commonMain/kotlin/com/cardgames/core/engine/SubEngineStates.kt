package com.cardgames.core.engine

import com.cardgames.core.deck.Card
import com.cardgames.core.families.*
import com.cardgames.core.model.Ruleset
import kotlin.random.Random

/**
 * High-level phase of the active Deal inside [TableMatchController].
 */
enum class TablePhase {
    BIDDING,
    PASSING,
    CONTRACT_SELECTION,
    PLAYING,
    DEAL_COMPLETE
}

/**
 * Pre-trick 3-card passing phase for 4-player Hearts (Deal 1 Left, Deal 2 Right, Deal 3 Across, Deal 4 Keep).
 */
data class HeartsPassState(
    val ruleset: Ruleset,
    val hands: Map<Int, List<Card>>,
    val directionLabel: String, // "Left", "Right", "Across"
    val offset: Int,            // +1 Left, +3 Right, +2 Across
    val submittedBySeat: Map<Int, List<Card>> = emptyMap(),
    val activeSeatIndex: Int = 0
) {
    val allSubmitted: Boolean get() = submittedBySeat.size == hands.size
}

object HeartsPassSubEngine {
    fun requiresPassing(presetId: String, ruleset: Ruleset, seatCount: Int, dealNumber: Int): Boolean =
        presetId == "hearts" &&
            seatCount == 4 &&
            ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name &&
            passDirectionForDeal(dealNumber) != null

    fun passDirectionForDeal(dealNumber: Int): Pair<String, Int>? = when (dealNumber % 4) {
        1 -> "Left" to 1
        2 -> "Right" to 3
        3 -> "Across" to 2
        else -> null // Deal 4 = Keep (no pass)
    }

    fun chooseAiPassCards(hand: List<Card>): List<Card> {
        // Classic Hearts pass strategy: pass Queen of Spades, A/K of Spades, and highest Hearts/cards
        return hand.sortedByDescending { card ->
            when {
                card.suit == "SPADES" && card.rank == 12 -> 1000
                card.suit == "SPADES" && card.rank >= 13 -> 900 + card.rank
                card.suit == "HEARTS" -> 500 + card.rank
                else -> card.rank
            }
        }.take(3)
    }

    fun submitPass(state: HeartsPassState, seatIndex: Int, cards: List<Card>): HeartsPassState {
        require(cards.size == 3) { "Select exactly 3 cards to pass ${state.directionLabel}." }
        val hand = state.hands.getValue(seatIndex)
        require(cards.all { c -> hand.any { it.id == c.id } } && cards.map { it.id }.toSet().size == 3) {
            "All 3 passed cards must be distinct cards in your hand."
        }
        val nextSubmitted = state.submittedBySeat + (seatIndex to cards)
        val remaining = state.hands.keys.sorted().filter { it !in nextSubmitted }
        return state.copy(
            submittedBySeat = nextSubmitted,
            activeSeatIndex = remaining.firstOrNull() ?: state.activeSeatIndex
        )
    }

    fun executePassToTrickDeal(state: HeartsPassState): TrickTakingDealState {
        require(state.allSubmitted) { "Not all seats have submitted their 3 pass cards." }
        val n = state.hands.size
        val updatedHands = linkedMapOf<Int, List<Card>>()
        for (s in 0 until n) {
            val sent = state.submittedBySeat.getValue(s).map { it.id }.toSet()
            val giver = (s - state.offset + n) % n
            val received = state.submittedBySeat.getValue(giver)
            updatedHands[s] = state.hands.getValue(s).filter { it.id !in sent } + received
        }
        val leadSeat = (0 until n).firstOrNull { s ->
            updatedHands.getValue(s).any { it.suit == "CLUBS" && it.rank == 2 }
        } ?: 0
        return TrickTakingDealState(
            ruleset = state.ruleset,
            seatCount = n,
            trumpSuit = null,
            trumpBroken = !state.ruleset.boolRule("mustBreakTrump", false),
            hands = updatedHands,
            currentTrick = emptyList(),
            activeSeatIndex = leadSeat,
            tricksWon = (0 until n).associateWith { 0 },
            capturedCards = (0 until n).associateWith { emptyList() },
            bids = emptyMap(),
            completedTricks = 0,
            totalTricks = updatedHands.values.minOfOrNull { it.size } ?: 13
        )
    }
}

/**
 * Interactive pre-play bidding & optional trump-calling state for Trick-Taking games (Issue #11).
 */
data class TrickBiddingState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val dealerSeat: Int,
    val hands: Map<Int, List<Card>>,
    val stock: List<Card>,
    val totalTricks: Int,
    val allowNil: Boolean,
    val screwTheDealer: Boolean,
    val needsTrumpCall: Boolean,
    val defaultTrumpSuit: String?,
    val bids: Map<Int, Int> = emptyMap(),
    val activeBidderSeat: Int = (dealerSeat + 1) % seatCount,
    val chosenTrumpSuit: String? = null
) {
    val allBidsPlaced: Boolean get() = bids.size >= seatCount
    val readyToPlay: Boolean get() = allBidsPlaced && (!needsTrumpCall || chosenTrumpSuit != null)
    val highestBidderSeat: Int
        get() = bids.entries.maxByOrNull { it.value }?.key ?: ((dealerSeat + 1) % seatCount)
}

object TrickBiddingSubEngine {
    val BIDDING_PRESET_IDS: Set<String> = setOf(
        "spades", "spades-with-jokers", "oh-hell", "judgement-kachuful", "estimation-egypt",
        "call-break", "tarneeb", "bid-whist", "euchre", "pepper-bid-euchre", "buck-euchre",
        "five-hundred", "contract-bridge", "skat", "belote", "coinche", "pinochle",
        "double-deck-pinochle", "batak-turkish", "napoleon-nap", "peep-nap", "sir-garnet",
        "pitch-setback", "cinch-double-pedro", "twenty-nine", "baloot", "shelem-persian",
        "kaiser", "tysiac-1000"
    )

    val TRUMP_CALL_PRESET_IDS: Set<String> = setOf(
        "tarneeb", "bid-whist", "euchre", "pepper-bid-euchre", "five-hundred",
        "contract-bridge", "skat", "belote", "coinche", "pinochle", "double-deck-pinochle",
        "batak-turkish", "napoleon-nap", "peep-nap", "sir-garnet", "pitch-setback",
        "cinch-double-pedro", "twenty-nine", "baloot", "shelem-persian", "kaiser"
    )

    fun requiresInteractiveBidding(presetId: String, ruleset: Ruleset): Boolean =
        presetId in BIDDING_PRESET_IDS || ruleset.boolRule("biddingEnabled", false)

    fun createBiddingState(
        presetId: String,
        ruleset: Ruleset,
        seatCount: Int,
        shuffledCards: List<Card>,
        dealerSeat: Int
    ): TrickBiddingState {
        require(seatCount >= 1) { "seatCount must be >= 1" }
        val needsTrump = presetId in TRUMP_CALL_PRESET_IDS
        val trumpModeStr = ruleset.stringRule("trumpMode", "FIXED")
        val needsTurnUp = trumpModeStr !in setOf(TrumpMode.NO_TRUMP.name, "NONE") &&
            ruleset.stringRule("fixedTrumpSuit", "").isBlank() &&
            !needsTrump
        val reserve = if (needsTurnUp) 1 else 0
        val maxPerSeat = (shuffledCards.size - reserve) / seatCount
        require(maxPerSeat >= 1) {
            "Insufficient cards (${shuffledCards.size}) to deal to $seatCount seats (reserve=$reserve)"
        }
        val defaultPerSeat = maxPerSeat.coerceAtMost(13)
        val requestedPerSeat = ruleset.intRule("cardsPerSeat", defaultPerSeat)
        require(requestedPerSeat in 1..maxPerSeat) {
            "Invalid cardsPerSeat=$requestedPerSeat for $seatCount seats with ${shuffledCards.size} cards (max=$maxPerSeat)"
        }
        val cardsPerSeat = requestedPerSeat
        val hands = linkedMapOf<Int, List<Card>>()
        var cursor = 0
        for (s in 0 until seatCount) {
            hands[s] = shuffledCards.subList(cursor, cursor + cardsPerSeat).toList()
            cursor += cardsPerSeat
        }
        val stock = shuffledCards.drop(cursor)
        // Nil defaults on, but an explicit allowNil=false must still disable it.
        val allowNil = ruleset.boolRule("allowNil", true)
        val screw = ruleset.boolRule("screwTheDealer", presetId in setOf("oh-hell", "judgement-kachuful", "estimation-egypt"))
        val defaultTrump = when {
            trumpModeStr in setOf(TrumpMode.NO_TRUMP.name, "NONE") -> null
            ruleset.stringRule("fixedTrumpSuit", "").isNotBlank() -> ruleset.stringRule("fixedTrumpSuit", "SPADES")
            else -> stock.firstOrNull()?.suit ?: "SPADES"
        }
        return TrickBiddingState(
            ruleset = ruleset,
            seatCount = seatCount,
            dealerSeat = dealerSeat,
            hands = hands,
            stock = stock,
            totalTricks = cardsPerSeat,
            allowNil = allowNil,
            screwTheDealer = screw,
            needsTrumpCall = needsTrump,
            defaultTrumpSuit = defaultTrump
        )
    }

    fun legalBids(state: TrickBiddingState, seatIndex: Int): List<Int> {
        if (state.allBidsPlaced || seatIndex != state.activeBidderSeat) return emptyList()
        val minBid = if (state.allowNil) 0 else 1
        val maxBid = state.totalTricks.coerceAtMost(13)
        val isDealer = state.bids.size == state.seatCount - 1
        val existingSum = state.bids.values.sum()
        return (minBid..maxBid).filter { cand ->
            !isDealer || !state.screwTheDealer ||
                TrickTakingEngine.isBidLegalForDealer(state.ruleset.withHouseRule("screwTheDealer", "true"), existingSum, cand, state.totalTricks)
        }
    }

    fun submitBid(state: TrickBiddingState, seatIndex: Int, bid: Int): TrickBiddingState {
        val legal = legalBids(state, seatIndex)
        require(bid in legal) { "Illegal bid $bid for Seat $seatIndex (legal=$legal)" }
        val nextBids = state.bids + (seatIndex to bid)
        val nextBidder = if (nextBids.size >= state.seatCount) {
            nextBids.entries.maxByOrNull { it.value }?.key ?: state.activeBidderSeat
        } else {
            (seatIndex + 1) % state.seatCount
        }
        return state.copy(bids = nextBids, activeBidderSeat = nextBidder)
    }

    fun chooseTrump(state: TrickBiddingState, seatIndex: Int, trumpSuitOrNt: String): TrickBiddingState {
        require(state.allBidsPlaced && state.needsTrumpCall && seatIndex == state.highestBidderSeat)
        val resolved = if (trumpSuitOrNt == "NT") "NONE" else trumpSuitOrNt
        return state.copy(chosenTrumpSuit = resolved)
    }

    fun chooseAiBid(state: TrickBiddingState, seatIndex: Int, tier: Int, rng: Random): Int {
        val legal = legalBids(state, seatIndex)
        if (legal.isEmpty()) return 0
        val hand = state.hands[seatIndex].orEmpty()
        val trump = state.defaultTrumpSuit
        val highCards = hand.count { it.rank >= 13 || (trump != null && it.suit == trump && it.rank >= 11) }
        val noise = if (tier >= 7) 0 else rng.nextInt(-1, 2)
        val target = (highCards + noise).coerceIn(legal.first(), legal.last())
        return legal.minByOrNull { kotlin.math.abs(it - target) } ?: legal.first()
    }

    fun chooseAiTrump(state: TrickBiddingState, seatIndex: Int): String {
        val hand = state.hands[seatIndex].orEmpty()
        val bestSuit = hand.groupBy { it.suit }
            .maxByOrNull { (_, cards) -> cards.size * 10 + cards.sumOf { it.rank } }
            ?.key
        return bestSuit ?: "SPADES"
    }

    fun toTrickTakingDeal(state: TrickBiddingState): TrickTakingDealState {
        val trump = when (val chosen = state.chosenTrumpSuit) {
            "NONE" -> null
            null -> state.defaultTrumpSuit
            else -> chosen
        }
        val effectiveRules = if (trump == null) {
            state.ruleset.withHouseRule("trumpMode", TrumpMode.NO_TRUMP.name)
        } else {
            state.ruleset.withHouseRule("trumpMode", TrumpMode.FIXED.name).withHouseRule("fixedTrumpSuit", trump)
        }
        // Interleave hands in round-robin order so TrickTakingEngine.createDeal preserves the exact bid hands
        val orderedCards = buildList(state.seatCount * state.totalTricks + state.stock.size) {
            for (r in 0 until state.totalTricks) {
                for (s in 0 until state.seatCount) {
                    state.hands[s]?.getOrNull(r)?.let { add(it) }
                }
            }
            addAll(state.stock)
        }
        return TrickTakingEngine.createDeal(
            ruleset = effectiveRules,
            seatCount = state.seatCount,
            shuffledCards = orderedCards,
            dealerSeatIndex = state.dealerSeat,
            bids = state.bids,
            cardsPerSeatOverride = state.totalTricks
        )
    }
}

// ============================================================
// ISSUE #12 DEDICATED SUB-ENGINES
// ============================================================

/**
 * 1. Sevens / Fan Tan / Cinquillo / Satte Pe Satta / Devyatka / Stops layout sub-engine.
 */
data class SevensDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val layoutBySuit: Map<String, IntRange> = emptyMap(),
    val playedCards: List<Card> = emptyList(),
    val activeSeatIndex: Int = 0,
    val consecutivePasses: Int = 0,
    val passCounts: Map<Int, Int> = emptyMap(),
    val winnerSeat: Int? = null
) {
    val isDealComplete: Boolean get() = winnerSeat != null
}

object SevensSubEngine {
    val PRESET_IDS = setOf(
        "sevens", "fan-tan-parliament", "satte-pe-satta", "cinquillo-spanish",
        "devyatka-ukrainian-nine", "pope-joan-stops", "play-or-pay", "snip-snap-snorem"
    )

    private fun parseConfiguredStarter(ruleset: Ruleset): Pair<Int, String>? {
        val raw = ruleset.stringRule("starterCard", "").trim()
        if (raw.isEmpty()) return null
        val parts = raw.split("_")
        if (parts.size != 2) return null
        val rank = parts[0].toIntOrNull() ?: return null
        return rank to parts[1].uppercase()
    }

    private fun matchesStarter(card: Card, starter: Pair<Int, String>): Boolean {
        val (rank, suit) = starter
        if (card.rank != rank) return false
        return card.suit == suit || (suit == "DIAMONDS" && card.suit == "COINS")
    }

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): SevensDealState {
        val hands = (0 until seatCount).associateWith { mutableListOf<Card>() }
        shuffledCards.forEachIndexed { idx, card -> hands.getValue(idx % seatCount) += card }
        val anchor = ruleset.intRule("anchorRank", 7)
        val starter = parseConfiguredStarter(ruleset)
        val opener = if (starter != null) {
            hands.entries.firstOrNull { (_, h) -> h.any { matchesStarter(it, starter) } }?.key
        } else {
            null
        } ?: hands.entries.firstOrNull { (_, h) ->
            h.any { it.rank == anchor && (it.suit == "HEARTS" || it.suit == "DIAMONDS" || it.suit == "COINS") }
        }?.key ?: hands.entries.firstOrNull { (_, h) -> h.any { it.rank == anchor } }?.key ?: 0
        return SevensDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            hands = hands.mapValues { it.value.toList() },
            activeSeatIndex = opener,
            passCounts = (0 until seatCount).associateWith { 0 }
        )
    }

    fun legalPlays(state: SevensDealState, seatIndex: Int): List<Card> {
        if (state.isDealComplete || seatIndex != state.activeSeatIndex) return emptyList()
        val hand = state.hands[seatIndex].orEmpty()
        if (state.playedCards.isEmpty()) {
            val starter = parseConfiguredStarter(state.ruleset)
            if (starter != null) {
                val matching = hand.filter { matchesStarter(it, starter) }
                if (matching.isNotEmpty()) return matching
            }
        }
        return hand.filter { LayoutAddingEngine.isLegalSevensPlay(it, state.layoutBySuit, state.ruleset) }
    }

    fun playCard(state: SevensDealState, seatIndex: Int, card: Card): SevensDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex)
        val legal = legalPlays(state, seatIndex)
        require(card in legal) { "Card ${card.code} is not adjacent to an open suit or anchor rank" }
        val nextHand = state.hands.getValue(seatIndex) - card
        val curRange = state.layoutBySuit[card.suit]
        val rank = LayoutAddingEngine.sevensLayoutRank(card, state.ruleset)
        val nextRange = if (curRange == null) rank..rank else minOf(curRange.first, rank)..maxOf(curRange.last, rank)
        val winner = if (nextHand.isEmpty()) seatIndex else null
        return state.copy(
            hands = state.hands + (seatIndex to nextHand),
            layoutBySuit = state.layoutBySuit + (card.suit to nextRange),
            playedCards = state.playedCards + card,
            activeSeatIndex = if (winner != null) winner else (seatIndex + 1) % state.seatCount,
            consecutivePasses = 0,
            winnerSeat = winner
        )
    }

    fun passTurn(state: SevensDealState, seatIndex: Int): SevensDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex)
        require(legalPlays(state, seatIndex).isEmpty()) { "Cannot pass in Sevens when a legal play exists" }
        val nextPasses = state.consecutivePasses + 1
        val nextPassMap = state.passCounts + (seatIndex to ((state.passCounts[seatIndex] ?: 0) + 1))
        val deadlockedWinner = if (nextPasses >= state.seatCount * 2) {
            state.hands.minByOrNull { it.value.size }?.key ?: 0
        } else null
        return state.copy(
            activeSeatIndex = deadlockedWinner ?: ((seatIndex + 1) % state.seatCount),
            consecutivePasses = nextPasses,
            passCounts = nextPassMap,
            winnerSeat = deadlockedWinner
        )
    }

    fun scoreDeal(state: SevensDealState): Map<Int, Int> {
        val winner = state.winnerSeat ?: return emptyMap()
        val bonus = state.hands.filterKeys { it != winner }.values.sumOf { it.size }
        return (0 until state.seatCount).associateWith { s ->
            if (s == winner) bonus.coerceAtLeast(1) else -state.hands.getValue(s).size
        }
    }
}

/**
 * 2. Cribbage sub-engine (Crib discard -> Starter cut -> Pegging to 31 with runs/pairs/15s/Go -> Exact Show + Crib scoring).
 */
enum class CribbageStage { CRIB_DISCARD, PEGGING, COMPLETE }

data class CribbageDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val dealerSeat: Int,
    val stage: CribbageStage,
    val hands: Map<Int, List<Card>>,
    val originalFourCardHands: Map<Int, List<Card>> = emptyMap(),
    val crib: List<Card> = emptyList(),
    val starter: Card? = null,
    val stock: List<Card>,
    val pegPile: List<Card> = emptyList(),
    val pegTotal: Int = 0,
    val pegScores: Map<Int, Int> = emptyMap(),
    val showScores: Map<Int, Int> = emptyMap(),
    val activeSeatIndex: Int = (dealerSeat + 1) % seatCount,
    val passedSeatsInPegRun: Set<Int> = emptySet(),
    val lastPegPlayerSeat: Int? = null,
    /** Seat that received the +1 last-card pegging point, if awarded on the final card of pegging. */
    /** Match totals before this deal; with [matchTarget] they end the deal as soon as a seat counts out. */
    val matchScoresBefore: Map<Int, Int> = emptyMap(),
    val matchTarget: Int? = null
) {
    val isDealComplete: Boolean get() = stage == CribbageStage.COMPLETE
}

object CribbageSubEngine {
    val PRESET_IDS = setOf("cribbage", "cribbage-three-hand")

    fun createDeal(
        ruleset: Ruleset,
        seatCount: Int,
        shuffledCards: List<Card>,
        dealerSeat: Int = 0,
        matchScoresBefore: Map<Int, Int> = emptyMap(),
        matchTarget: Int? = null
    ): CribbageDealState {
        val dealCount = if (seatCount == 2) 6 else 5
        var cursor = 0
        val hands = linkedMapOf<Int, List<Card>>()
        for (s in 0 until seatCount) {
            hands[s] = shuffledCards.subList(cursor, cursor + dealCount).toList()
            cursor += dealCount
        }
        val initialCrib = if (seatCount == 3) listOf(shuffledCards[cursor++]) else emptyList()
        return CribbageDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            dealerSeat = dealerSeat,
            stage = CribbageStage.CRIB_DISCARD,
            hands = hands,
            crib = initialCrib,
            stock = shuffledCards.drop(cursor),
            pegScores = (0 until seatCount).associateWith { 0 },
            activeSeatIndex = (dealerSeat + 1) % seatCount,
            matchScoresBefore = matchScoresBefore,
            matchTarget = matchTarget
        )
    }

    /** True when [seat] has reached the match target with [dealPoints] scored so far this deal. */
    private fun reachesTarget(state: CribbageDealState, seat: Int, dealPoints: Int): Boolean {
        val target = state.matchTarget ?: return false
        return (state.matchScoresBefore[seat] ?: 0) + dealPoints >= target
    }

    /** Ends the deal at once when a pegging award (including Go, last card or His Heels) reaches the match target. */
    private fun endIfPeggedOut(state: CribbageDealState): CribbageDealState =
        if (!state.isDealComplete && state.pegScores.any { (seat, pts) -> reachesTarget(state, seat, pts) }) {
            state.copy(stage = CribbageStage.COMPLETE, showScores = emptyMap())
        } else {
            state
        }

    fun legalPlays(state: CribbageDealState, seatIndex: Int): List<Card> {
        if (state.isDealComplete || seatIndex != state.activeSeatIndex) return emptyList()
        val hand = state.hands[seatIndex].orEmpty()
        return when (state.stage) {
            CribbageStage.CRIB_DISCARD -> hand
            CribbageStage.PEGGING -> hand.filter { state.pegTotal + LayoutAddingEngine.cribbageCardVal(it) <= 31 }
            CribbageStage.COMPLETE -> emptyList()
        }
    }

    /**
     * Scores longest Cribbage pegging run ending at the most recently played card (e.g., 4-6-5 -> +3 pts).
     */
    fun peggingRunPoints(pegPile: List<Card>): Int {
        if (pegPile.size < 3) return 0
        for (len in pegPile.size downTo 3) {
            val tail = pegPile.subList(pegPile.size - len, pegPile.size)
            val ranks = tail.map { LayoutAddingEngine.cribbageRankOrder(it) }
            if (ranks.toSet().size == len && ranks.max() - ranks.min() == len - 1) {
                return len
            }
        }
        return 0
    }

    /** Points for the last card of [pegPile] when it brings the count to [total]: 15, 31, pairs and runs. */
    internal fun peggingPoints(pegPile: List<Card>, total: Int): Int {
        val pairs = when (pegPile.asReversed().takeWhile { it.rank == pegPile.last().rank }.size) {
            2 -> 2
            3 -> 6
            4 -> 12
            else -> 0
        }
        return (if (total == 15 || total == 31) 2 else 0) + pairs + peggingRunPoints(pegPile)
    }

    /** The card an AI plays, or lays away while the crib is being filled. The AI only counts cards it can't see, never where they are. */
    fun chooseAiCard(state: CribbageDealState, seatIndex: Int): Card? {
        val legal = legalPlays(state, seatIndex)
        if (legal.size <= 1) return legal.firstOrNull()
        val hand = state.hands.getValue(seatIndex)
        val unseen = state.hands.filterKeys { it != seatIndex }.values.flatten() + state.stock +
            if (state.stage == CribbageStage.CRIB_DISCARD) state.crib else emptyList()
        if (state.stage == CribbageStage.CRIB_DISCARD) {
            val cribSign = if (seatIndex == state.dealerSeat) 1.0 else -1.0
            fun toCrib(away: List<Card>): Double {
                val values = away.map { LayoutAddingEngine.cribbageCardVal(it) }
                val pair = away.size == 2 && away[0].rank == away[1].rank
                return (if (pair) 2.0 else 0.0) + (if (away.size == 2 && values.sum() == 15) 2.0 else 0.0) + values.count { it == 5 } * 1.5
            }
            val away = hand.indices.flatMap { a -> if (hand.size == 5) listOf(listOf(hand[a])) else (a + 1 until hand.size).map { b -> listOf(hand[a], hand[b]) } }
            return away.maxBy { out ->
                val keep = hand - out.toSet()
                unseen.sumOf { LayoutAddingEngine.scoreCribbageHand(keep, it) }.toDouble() / unseen.size + cribSign * toCrib(out)
            }.first()
        }
        return legal.maxBy { card ->
            val pile = state.pegPile + card
            val total = state.pegTotal + LayoutAddingEngine.cribbageCardVal(card)
            // What the next Player could make of it, for each rank they may hold.
            val risk = if (total == 31) 0.0 else unseen.distinctBy { it.rank }.sumOf { reply ->
                val next = total + LayoutAddingEngine.cribbageCardVal(reply)
                if (next > 31) 0.0 else peggingPoints(pile + reply, next) * unseen.count { it.rank == reply.rank } / unseen.size.toDouble()
            } * state.hands.filterKeys { it != seatIndex }.values.maxOf { it.size }
            // Small cards are kept to come nearer to 31 with.
            peggingPoints(pile, total) - risk + LayoutAddingEngine.cribbageCardVal(card) * 0.05
        }
    }

    fun playOrDiscardCard(state: CribbageDealState, seatIndex: Int, card: Card): CribbageDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex)
        val hand = state.hands.getValue(seatIndex)
        require(card in hand)
        return endIfPeggedOut(when (state.stage) {
            CribbageStage.CRIB_DISCARD -> {
                val nextHand = hand - card
                val nextHands = state.hands + (seatIndex to nextHand)
                val nextCrib = state.crib + card
                val allAtFour = nextHands.values.all { it.size <= 4 }
                if (allAtFour) {
                    val starter = state.stock.first()
                    val pegBonus = if (starter.rank == 11) {
                        state.pegScores + (state.dealerSeat to (state.pegScores.getValue(state.dealerSeat) + 2))
                    } else state.pegScores
                    state.copy(
                        stage = CribbageStage.PEGGING,
                        hands = nextHands,
                        originalFourCardHands = nextHands,
                        crib = nextCrib.take(4),
                        starter = starter,
                        stock = state.stock.drop(1),
                        pegScores = pegBonus,
                        activeSeatIndex = (state.dealerSeat + 1) % state.seatCount
                    )
                } else {
                    val nextSeat = if (nextHand.size > 4) seatIndex else {
                        (1..state.seatCount).map { (seatIndex + it) % state.seatCount }
                            .firstOrNull { nextHands.getValue(it).size > 4 } ?: ((seatIndex + 1) % state.seatCount)
                    }
                    state.copy(hands = nextHands, crib = nextCrib, activeSeatIndex = nextSeat)
                }
            }
            CribbageStage.PEGGING -> {
                val valPts = LayoutAddingEngine.cribbageCardVal(card)
                require(state.pegTotal + valPts <= 31) { "Exceeds 31 during pegging" }
                val nextTotal = state.pegTotal + valPts
                val nextPile = state.pegPile + card
                val earned = peggingPoints(nextPile, nextTotal)

                val nextHand = hand - card
                val nextHands = state.hands + (seatIndex to nextHand)
                val nextPegScores = state.pegScores + (seatIndex to (state.pegScores.getValue(seatIndex) + earned))
                val resetPeg = nextTotal == 31
                val allEmpty = nextHands.values.all { it.isEmpty() }
                if (allEmpty) {
                    // A play that already counts out ends the game before the last-card point is added.
                    val countedOut = nextPegScores.any { (seat, pts) -> reachesTarget(state, seat, pts) }
                    val awardedLastCard = !resetPeg && !countedOut
                    val lastBonus = if (awardedLastCard) nextPegScores + (seatIndex to (nextPegScores.getValue(seatIndex) + 1)) else nextPegScores
                    val pegged = state.copy(
                        hands = nextHands,
                        pegPile = nextPile,
                        pegTotal = nextTotal,
                        pegScores = lastBonus,
                        lastPegPlayerSeat = seatIndex
                    )
                    if (lastBonus.any { (seat, pts) -> reachesTarget(state, seat, pts) }) pegged else finishShow(pegged)
                } else if (resetPeg) {
                    val nextSeat = nextSeatWithCards(nextHands, seatIndex, state.seatCount)
                    state.copy(
                        hands = nextHands,
                        pegPile = emptyList(),
                        pegTotal = 0,
                        pegScores = nextPegScores,
                        passedSeatsInPegRun = emptySet(),
                        lastPegPlayerSeat = seatIndex,
                        activeSeatIndex = nextSeat
                    )
                } else {
                    // Respect passedSeatsInPegRun: skip seats that already said Go during this peg run!
                    val passed = state.passedSeatsInPegRun
                    val nextActiveUnpassed = (1..state.seatCount)
                        .map { (seatIndex + it) % state.seatCount }
                        .firstOrNull { nextHands[it].orEmpty().isNotEmpty() && it !in passed }
                    if (nextActiveUnpassed == null) {
                        // Nobody with cards remains unpassed -> award Go (+1) to seatIndex and reset peg pile
                        val goScores = nextPegScores + (seatIndex to (nextPegScores.getValue(seatIndex) + 1))
                        val freshSeat = nextSeatWithCards(nextHands, seatIndex, state.seatCount)
                        state.copy(
                            hands = nextHands,
                            pegPile = emptyList(),
                            pegTotal = 0,
                            pegScores = goScores,
                            passedSeatsInPegRun = emptySet(),
                            lastPegPlayerSeat = seatIndex,
                            activeSeatIndex = freshSeat
                        )
                    } else {
                        state.copy(
                            hands = nextHands,
                            pegPile = nextPile,
                            pegTotal = nextTotal,
                            pegScores = nextPegScores,
                            passedSeatsInPegRun = passed,
                            lastPegPlayerSeat = seatIndex,
                            activeSeatIndex = nextActiveUnpassed
                        )
                    }
                }
            }
            CribbageStage.COMPLETE -> state
        })
    }

    fun sayGo(state: CribbageDealState, seatIndex: Int): CribbageDealState {
        require(state.stage == CribbageStage.PEGGING && seatIndex == state.activeSeatIndex)
        require(legalPlays(state, seatIndex).isEmpty()) { "Cannot say Go while holding a legal pegging card" }
        val passed = state.passedSeatsInPegRun + seatIndex
        val withCards = state.hands.filterValues { it.isNotEmpty() }.keys
        if (withCards.all { it in passed }) {
            val lastPlayer = state.lastPegPlayerSeat ?: seatIndex
            val scores = state.pegScores + (lastPlayer to (state.pegScores.getValue(lastPlayer) + 1))
            val nextSeat = nextSeatWithCards(state.hands, lastPlayer, state.seatCount)
            return endIfPeggedOut(state.copy(
                pegPile = emptyList(),
                pegTotal = 0,
                pegScores = scores,
                passedSeatsInPegRun = emptySet(),
                activeSeatIndex = nextSeat
            ))
        }
        val nextSeat = (1..state.seatCount).map { (seatIndex + it) % state.seatCount }
            .firstOrNull { it in withCards && it !in passed } ?: nextSeatWithCards(state.hands, seatIndex, state.seatCount)
        return state.copy(passedSeatsInPegRun = passed, activeSeatIndex = nextSeat)
    }

    private fun finishShow(state: CribbageDealState): CribbageDealState {
        val starter = state.starter ?: return state.copy(stage = CribbageStage.COMPLETE)
        val show = linkedMapOf<Int, Int>()
        // Count in show order (left of the dealer around to the dealer, then the crib) and stop at the first seat
        // that reaches the match target: later hands are never counted once the match is decided.
        fun award(seat: Int, pts: Int): Boolean {
            show[seat] = (show[seat] ?: 0) + pts
            return reachesTarget(state, seat, (state.pegScores[seat] ?: 0) + show.getValue(seat))
        }
        for (offset in 1..state.seatCount) {
            val s = (state.dealerSeat + offset) % state.seatCount
            val h4 = state.originalFourCardHands[s] ?: continue
            val pts = if (h4.size == 4) LayoutAddingEngine.scoreCribbageHand(h4, starter, isCrib = false) else 0
            if (award(s, pts)) return state.copy(stage = CribbageStage.COMPLETE, showScores = show)
        }
        if (state.crib.size == 4) {
            award(state.dealerSeat, LayoutAddingEngine.scoreCribbageHand(state.crib, starter, isCrib = true))
        }
        return state.copy(stage = CribbageStage.COMPLETE, showScores = show)
    }

    fun totalDealScores(state: CribbageDealState): Map<Int, Int> =
        (0 until state.seatCount).associateWith { s ->
            (state.pegScores[s] ?: 0) + (state.showScores[s] ?: 0)
        }

    private fun nextSeatWithCards(hands: Map<Int, List<Card>>, current: Int, seatCount: Int): Int =
        (1..seatCount).map { (current + it) % seatCount }.firstOrNull { hands[it].orEmpty().isNotEmpty() } ?: current
}

/**
 * 3. Thirty-One / Knock-31 / 51 / Whisky Poker sub-engine.
 */
data class ThirtyOneDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val stock: List<Card>,
    val discardPile: List<Card>,
    val activeSeatIndex: Int = 0,
    val hasDrawnThisTurn: Boolean = false,
    val knockerSeat: Int? = null,
    val turnsRemainingAfterKnock: Int = 0,
    val dealComplete: Boolean = false,
    val blitzWinnerSeat: Int? = null,
    val drawnFromDiscardCardId: Int? = null
) {
    val targetTotal: Double get() = ruleset.intRule("targetSuitSum", 31).toDouble()
}

object ThirtyOneSubEngine {
    val PRESET_IDS = setOf("thirty-one", "knock-thirty-one", "fifty-one-commerce", "whisky-poker")

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): ThirtyOneDealState {
        val handSize = ruleset.intRule("handSize", 3)
        var cursor = 0
        val hands = linkedMapOf<Int, List<Card>>()
        for (s in 0 until seatCount) {
            hands[s] = shuffledCards.subList(cursor, cursor + handSize).toList()
            cursor += handSize
        }
        val firstDiscard = shuffledCards[cursor++]
        val target = ruleset.intRule("targetSuitSum", 31).toDouble()
        // A simultaneous dealt blitz is a shared result: the deal ends, scoreDeal ranks the hands,
        // and no single seat is named the blitz winner.
        val dealtBlitzSeats = hands.entries.filter { (_, h) -> evaluateHand(h, ruleset) >= target }.map { it.key }
        return ThirtyOneDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            hands = hands,
            stock = shuffledCards.drop(cursor),
            discardPile = listOf(firstDiscard),
            dealComplete = dealtBlitzSeats.isNotEmpty(),
            blitzWinnerSeat = dealtBlitzSeats.singleOrNull()
        )
    }

    fun evaluateHand(hand: List<Card>, ruleset: Ruleset): Double {
        if (hand.size == 3) return MemoryGridEngine.scoreThirtyOneHand(hand)
        fun cardVal(c: Card) = when {
            c.rank == 14 -> 11
            c.rank >= 10 -> 10
            else -> c.rank
        }
        return hand.groupBy { it.suit }.values.maxOfOrNull { suited -> suited.sumOf(::cardVal) }?.toDouble() ?: 0.0
    }

    fun drawCard(state: ThirtyOneDealState, seatIndex: Int, fromDiscard: Boolean): ThirtyOneDealState {
        require(!state.dealComplete && seatIndex == state.activeSeatIndex && !state.hasDrawnThisTurn)
        // While seats are answering a knock, an empty stock must not end the deal early: the
        // responding seat takes the discard instead so every seat still gets its final turn.
        val takeDiscard = state.discardPile.isNotEmpty() &&
            (fromDiscard || (state.stock.isEmpty() && state.knockerSeat != null))
        return if (takeDiscard) {
            val taken = state.discardPile.last()
            state.copy(
                hands = state.hands + (seatIndex to (state.hands.getValue(seatIndex) + taken)),
                discardPile = state.discardPile.dropLast(1),
                hasDrawnThisTurn = true,
                drawnFromDiscardCardId = taken.id
            )
        } else {
            if (state.stock.isEmpty()) return state.copy(dealComplete = true)
            val taken = state.stock.first()
            state.copy(
                hands = state.hands + (seatIndex to (state.hands.getValue(seatIndex) + taken)),
                stock = state.stock.drop(1),
                hasDrawnThisTurn = true,
                drawnFromDiscardCardId = null
            )
        }
    }

    fun discardCard(state: ThirtyOneDealState, seatIndex: Int, card: Card): ThirtyOneDealState {
        require(!state.dealComplete && seatIndex == state.activeSeatIndex && state.hasDrawnThisTurn)
        val hand = state.hands.getValue(seatIndex)
        require(card in hand)
        require(card.id != state.drawnFromDiscardCardId || hand.size <= 1) {
            "Cannot immediately discard the exact card just drawn from the discard pile"
        }
        val nextHand = hand - card
        val score = evaluateHand(nextHand, state.ruleset)
        val hitBlitz = score >= state.targetTotal
        val remAfterKnock = if (state.knockerSeat != null) state.turnsRemainingAfterKnock - 1 else 0
        // After a knock, every other seat gets its final turn even if the stock has run out
        // (they can still take the discard). Without a knock, an empty stock ends the deal.
        val finished = hitBlitz ||
            (state.knockerSeat != null && remAfterKnock <= 0) ||
            (state.knockerSeat == null && state.stock.isEmpty())
        return state.copy(
            hands = state.hands + (seatIndex to nextHand),
            discardPile = state.discardPile + card,
            hasDrawnThisTurn = false,
            drawnFromDiscardCardId = null,
            activeSeatIndex = if (finished) seatIndex else (seatIndex + 1) % state.seatCount,
            turnsRemainingAfterKnock = remAfterKnock.coerceAtLeast(0),
            dealComplete = finished,
            blitzWinnerSeat = if (hitBlitz) seatIndex else null
        )
    }

    fun knock(state: ThirtyOneDealState, seatIndex: Int): ThirtyOneDealState {
        require(!state.dealComplete && seatIndex == state.activeSeatIndex && !state.hasDrawnThisTurn && state.knockerSeat == null)
        return state.copy(
            knockerSeat = seatIndex,
            turnsRemainingAfterKnock = state.seatCount - 1,
            activeSeatIndex = (seatIndex + 1) % state.seatCount
        )
    }

    fun scoreDeal(state: ThirtyOneDealState): Map<Int, Int> {
        val values = state.hands.mapValues { (_, h) -> evaluateHand(h, state.ruleset) }
        val maxVal = values.values.maxOrNull() ?: 0.0
        val minVal = values.values.minOrNull() ?: 0.0
        if (maxVal == minVal) return values.mapValues { 0 }
        return values.mapValues { (_, v) ->
            when {
                v == maxVal -> +1
                v == minVal -> -1
                else -> 0
            }
        }
    }
}

/**
 * 4. Cuckoo / Screw Your Neighbor 1-card swap sub-engine.
 */
data class CuckooDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val dealerSeat: Int,
    val cards: Map<Int, Card>,
    val stock: List<Card>,
    val activeSeatIndex: Int = (dealerSeat + 1) % seatCount,
    val actedCount: Int = 0,
    val revealedKings: Set<Int> = emptySet(),
    val dealComplete: Boolean = false
)

object CuckooSubEngine {
    val PRESET_IDS = setOf("cuckoo", "screw-your-neighbor")

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>, dealerSeat: Int = 0): CuckooDealState {
        val dealt = (0 until seatCount).associateWith { shuffledCards[it] }
        return CuckooDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            dealerSeat = dealerSeat,
            cards = dealt,
            stock = shuffledCards.drop(seatCount),
            activeSeatIndex = (dealerSeat + 1) % seatCount
        )
    }

    fun cuckooRankValue(card: Card): Int = if (card.rank == 14) 1 else card.rank // Ace is LOW (1), King is HIGH (13)!

    fun applyDecision(state: CuckooDealState, seatIndex: Int, swap: Boolean): CuckooDealState {
        require(!state.dealComplete && seatIndex == state.activeSeatIndex)
        val nextCards = state.cards.toMutableMap()
        var nextStock = state.stock
        val kings = state.revealedKings.toMutableSet()
        if (swap) {
            if (seatIndex == state.dealerSeat) {
                if (nextStock.isNotEmpty()) {
                    val cut = nextStock.first()
                    nextStock = nextStock.drop(1)
                    if (cut.rank != 13) nextCards[seatIndex] = cut
                }
            } else {
                val neighbor = (seatIndex + 1) % state.seatCount
                val neighborCard = nextCards.getValue(neighbor)
                if (neighborCard.rank == 13 && state.ruleset.boolRule("kingsBlockSwap", true)) {
                    kings += neighbor
                } else {
                    val mine = nextCards.getValue(seatIndex)
                    nextCards[seatIndex] = neighborCard
                    nextCards[neighbor] = mine
                }
            }
        }
        val nextActed = state.actedCount + 1
        val done = nextActed >= state.seatCount
        return state.copy(
            cards = nextCards,
            stock = nextStock,
            revealedKings = kings,
            actedCount = nextActed,
            activeSeatIndex = if (done) seatIndex else (seatIndex + 1) % state.seatCount,
            dealComplete = done
        )
    }

    fun scoreDeal(state: CuckooDealState): Map<Int, Int> {
        val ranks = state.cards.mapValues { (_, c) -> cuckooRankValue(c) }
        val lowest = ranks.values.minOrNull() ?: 1
        return ranks.mapValues { (_, r) -> if (r == lowest) -1 else +1 }
    }
}

/**
 * 5. Speed / Spit / California Speed ±1 center-pile racing sub-engine.
 */
data class SpeedDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val drawStacks: Map<Int, List<Card>>,
    val leftPile: List<Card>,
    val rightPile: List<Card>,
    val sideReserve: List<Card>,
    val activeSeatIndex: Int = 0,
    val winnerSeat: Int? = null
) {
    val isDealComplete: Boolean get() = winnerSeat != null
}

object SpeedSubEngine {
    val PRESET_IDS = setOf("speed", "spit", "california-speed")

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): SpeedDealState {
        val wrap = ruleset.boolRule("speedWrapAround", true)
        val left = listOf(shuffledCards[0])
        val right = listOf(shuffledCards[1])
        val side = shuffledCards.subList(2, 12).toList()
        val remaining = shuffledCards.drop(12)
        val perSeat = remaining.size / seatCount
        val hands = linkedMapOf<Int, List<Card>>()
        val stacks = linkedMapOf<Int, List<Card>>()
        for (s in 0 until seatCount) {
            val slice = remaining.subList(s * perSeat, (s + 1) * perSeat)
            hands[s] = slice.take(5)
            stacks[s] = slice.drop(5)
        }
        val base = SpeedDealState(
            ruleset = ruleset.withHouseRule("speedWrapAround", wrap.toString()),
            seatCount = seatCount,
            hands = hands,
            drawStacks = stacks,
            leftPile = left,
            rightPile = right,
            sideReserve = side
        )
        val firstPlayable = (0 until seatCount).firstOrNull { legalPlays(base, it).isNotEmpty() } ?: 0
        return base.copy(activeSeatIndex = firstPlayable)
    }

    fun legalPlays(state: SpeedDealState, seatIndex: Int): List<Card> {
        if (state.isDealComplete) return emptyList()
        val wrap = state.ruleset.boolRule("speedWrapAround", true)
        val leftTop = state.leftPile.lastOrNull()
        val rightTop = state.rightPile.lastOrNull()
        return state.hands[seatIndex].orEmpty().filter { c ->
            (leftTop != null && RealTimeReflexEngine.isSpeedPlayLegal(c, leftTop, wrap)) ||
                (rightTop != null && RealTimeReflexEngine.isSpeedPlayLegal(c, rightTop, wrap))
        }
    }

    fun playCard(state: SpeedDealState, seatIndex: Int, card: Card): SpeedDealState {
        require(!state.isDealComplete)
        val wrap = state.ruleset.boolRule("speedWrapAround", true)
        val hand = state.hands.getValue(seatIndex)
        require(card in hand)
        val fitsLeft = state.leftPile.lastOrNull()?.let { RealTimeReflexEngine.isSpeedPlayLegal(card, it, wrap) } == true
        val fitsRight = state.rightPile.lastOrNull()?.let { RealTimeReflexEngine.isSpeedPlayLegal(card, it, wrap) } == true
        require(fitsLeft || fitsRight) { "Card ${card.code} is not ±1 from either center pile" }

        val nextLeft = if (fitsLeft) state.leftPile + card else state.leftPile
        val nextRight = if (!fitsLeft && fitsRight) state.rightPile + card else state.rightPile
        var nextHand = hand - card
        var nextStack = state.drawStacks.getValue(seatIndex)
        if (nextHand.size < 5 && nextStack.isNotEmpty()) {
            nextHand = nextHand + nextStack.first()
            nextStack = nextStack.drop(1)
        }
        val winner = if (nextHand.isEmpty() && nextStack.isEmpty()) seatIndex else null
        val updated = state.copy(
            hands = state.hands + (seatIndex to nextHand),
            drawStacks = state.drawStacks + (seatIndex to nextStack),
            leftPile = nextLeft,
            rightPile = nextRight,
            winnerSeat = winner
        )
        val nextSeat = winner ?: (1..state.seatCount)
            .map { (seatIndex + it) % state.seatCount }
            .firstOrNull { legalPlays(updated, it).isNotEmpty() }
            ?: ((seatIndex + 1) % state.seatCount)
        return updated.copy(activeSeatIndex = nextSeat)
    }

    fun anySeatHasLegalPlay(state: SpeedDealState): Boolean =
        (0 until state.seatCount).any { legalPlays(state, it).isNotEmpty() }

    fun flipCenterPiles(state: SpeedDealState): SpeedDealState {
        if (state.isDealComplete || anySeatHasLegalPlay(state)) return state
        val flipped = if (state.sideReserve.size >= 2) {
            state.copy(
                leftPile = state.leftPile + state.sideReserve[0],
                rightPile = state.rightPile + state.sideReserve[1],
                sideReserve = state.sideReserve.drop(2)
            )
        } else {
            val recyclable = (state.sideReserve + state.leftPile + state.rightPile).reversed()
            // Hands only change through plays, so if no hand card fits any center card,
            // recycling just reshuffles the same cards forever: settle the stalemate now.
            val wrap = state.ruleset.boolRule("speedWrapAround", true)
            val canReopen = state.hands.values.flatten().any { c ->
                recyclable.any { top -> RealTimeReflexEngine.isSpeedPlayLegal(c, top, wrap) }
            }
            if (recyclable.size < 2 || !canReopen) {
                val winner = state.hands.keys.minByOrNull { state.hands.getValue(it).size + state.drawStacks.getValue(it).size } ?: 0
                return state.copy(winnerSeat = winner)
            }
            // Turn a card that reopens play face up first, so an odd leftover card can never
            // stay buried at the bottom of every recycle.
            val hands = state.hands.values.flatten()
            val opener = recyclable.first { top -> hands.any { c -> RealTimeReflexEngine.isSpeedPlayLegal(c, top, wrap) } }
            val ordered = listOf(opener) + (recyclable - opener)
            state.copy(
                leftPile = listOf(ordered[0]),
                rightPile = listOf(ordered[1]),
                sideReserve = ordered.drop(2)
            )
        }
        val nextSeat = (1..state.seatCount)
            .map { (state.activeSeatIndex + it) % state.seatCount }
            .firstOrNull { legalPlays(flipped, it).isNotEmpty() }
            ?: ((state.activeSeatIndex + 1) % state.seatCount)
        return flipped.copy(activeSeatIndex = nextSeat)
    }
}

/**
 * 6. War / Pianytsia / Rang Milanti / Money (Floos) flip-battle sub-engine.
 */
sealed class WarEvent {
    data class BankBoughtCenter(val seatIndex: Int, val spentCode: String, val count: Int) : WarEvent()
    data class BankBoughtOpponent(val seatIndex: Int, val spentCode: String, val donorSeat: Int, val count: Int) : WarEvent()
    data class PlayedBanked(val seatIndex: Int, val spentCode: String) : WarEvent()
    data class MatchedPile(val cardCode: String, val sweptCount: Int) : WarEvent()
    data class FlippedCard(val cardCode: String) : WarEvent()
    data object WarUnresolved : WarEvent()
    data class WarWon(val winnerSeat: Int, val count: Int) : WarEvent()
    data class BattleWon(val winnerSeat: Int, val count: Int) : WarEvent()
}

data class WarDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val stacks: Map<Int, List<Card>>,
    val bankCards: Map<Int, List<Card>> = emptyMap(),
    val centerPile: List<Card> = emptyList(),
    val capturedCounts: Map<Int, Int> = emptyMap(),
    val activeSeatIndex: Int = 0,
    val roundsPlayed: Int = 0,
    val lastOutcomeNote: String = "",
    val lastEvent: WarEvent? = null,
    val winnerSeat: Int? = null
) {
    val isDealComplete: Boolean get() = winnerSeat != null
}

object WarSubEngine {
    val PRESET_IDS = setOf("war-battle", "rang-milanti", "money-floos", "pianytsia-ukrainian")

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): WarDealState {
        val isMoney = ruleset.boolRule("pictureCardBank", false)
        if (isMoney) {
            val pictures = shuffledCards.filter { it.rank in 11..13 }
            val numerals = shuffledCards.filterNot { it.rank in 11..13 }
            // Deal each court rank round-robin on its own so every seat banks an even share of Kings, Queens, and Jacks.
            val banks = (0 until seatCount).associateWith { s ->
                (13 downTo 11).flatMap { rank -> pictures.filter { it.rank == rank }.filterIndexed { i, _ -> i % seatCount == s } }
            }
            val stacks = (0 until seatCount).associateWith { s -> numerals.filterIndexed { i, _ -> i % seatCount == s } }
            return WarDealState(
                ruleset = ruleset,
                seatCount = seatCount,
                stacks = stacks,
                bankCards = banks,
                capturedCounts = (0 until seatCount).associateWith { 0 }
            )
        }
        val stacks = (0 until seatCount).associateWith { mutableListOf<Card>() }
        shuffledCards.forEachIndexed { idx, card -> stacks.getValue(idx % seatCount) += card }
        return WarDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            stacks = stacks.mapValues { it.value.toList() },
            capturedCounts = (0 until seatCount).associateWith { 0 }
        )
    }

    fun flipNext(state: WarDealState, seatIndex: Int): WarDealState {
        require(!state.isDealComplete)
        val matchSuitOnly = state.ruleset.boolRule("matchSuitOnly", false)
        val isMoney = state.ruleset.boolRule("pictureCardBank", false)

        if (matchSuitOnly || isMoney) {
            val stacks = state.stacks.toMutableMap()
            val banks = state.bankCards.toMutableMap()
            val stack = stacks.getValue(seatIndex)
            if (stack.isEmpty() && isMoney && banks[seatIndex].orEmpty().isNotEmpty()) {
                // Spend 1 banked Court card to buy up to 5 cards from center (or opponent stack when center is empty)
                val spent = banks.getValue(seatIndex).first()
                banks[seatIndex] = banks.getValue(seatIndex).drop(1)
                // Only numeral cards can be bought: spent Court cards resting in the center never enter a numeral stack.
                val boughtFromCenter = state.centerPile.filterNot { it.rank in 11..13 }.take(5)
                if (boughtFromCenter.isNotEmpty()) {
                    stacks[seatIndex] = boughtFromCenter
                    val boughtSet = boughtFromCenter.toSet()
                    return state.copy(
                        stacks = stacks,
                        bankCards = banks,
                        centerPile = listOf(spent) + state.centerPile.filterNot { it in boughtSet },
                        roundsPlayed = state.roundsPlayed + 1,
                        lastOutcomeNote = "Seat ${seatIndex + 1} spent ${spent.code} from Bank to buy ${boughtFromCenter.size} cards!",
                        lastEvent = WarEvent.BankBoughtCenter(seatIndex, spent.code, boughtFromCenter.size)
                    )
                }
                val donorSeat = (0 until state.seatCount)
                    .filter { it != seatIndex && stacks[it].orEmpty().isNotEmpty() }
                    .maxByOrNull { stacks.getValue(it).size }
                if (donorSeat != null) {
                    val donorStack = stacks.getValue(donorSeat)
                    val bought = donorStack.take(5)
                    stacks[donorSeat] = donorStack.drop(bought.size)
                    stacks[seatIndex] = bought
                    banks[donorSeat] = banks[donorSeat].orEmpty() + spent
                    return state.copy(
                        stacks = stacks,
                        bankCards = banks,
                        roundsPlayed = state.roundsPlayed + 1,
                        lastOutcomeNote = "Seat ${seatIndex + 1} paid ${spent.code} to Seat ${donorSeat + 1} for ${bought.size} cards!",
                        lastEvent = WarEvent.BankBoughtOpponent(seatIndex, spent.code, donorSeat, bought.size)
                    )
                }
                val nextSeat = (seatIndex + 1) % state.seatCount
                val stillHasCards = stacks.values.any { it.isNotEmpty() } || banks.values.any { it.isNotEmpty() }
                val winner = if (!stillHasCards || state.roundsPlayed + 1 >= 60) {
                    (0 until state.seatCount).maxByOrNull { (state.capturedCounts[it] ?: 0) + (stacks[it]?.size ?: 0) + (banks[it]?.size ?: 0) } ?: 0
                } else null
                return state.copy(
                    stacks = stacks,
                    bankCards = banks,
                    centerPile = state.centerPile + spent,
                    activeSeatIndex = winner ?: nextSeat,
                    roundsPlayed = state.roundsPlayed + 1,
                    lastOutcomeNote = "Seat ${seatIndex + 1} played banked ${spent.code}",
                    lastEvent = WarEvent.PlayedBanked(seatIndex, spent.code),
                    winnerSeat = winner
                )
            }
            if (stack.isEmpty()) {
                val winner = (0 until state.seatCount).maxByOrNull { (stacks[it]?.size ?: 0) + (state.capturedCounts[it] ?: 0) } ?: 0
                return state.copy(winnerSeat = winner)
            }
            val flipped = stack.first()
            stacks[seatIndex] = stack.drop(1)
            val prevTop = state.centerPile.lastOrNull()
            val updatedPile = state.centerPile + flipped
            val matched = when {
                prevTop == null -> false
                matchSuitOnly -> flipped.suit == prevTop.suit
                else -> flipped.rank == prevTop.rank || (flipped.rank == 7 && flipped.suit == "DIAMONDS")
            }
            val nextCaptured = state.capturedCounts.toMutableMap()
            val finalPile: List<Card>
            val nextSeat: Int
            val note: String
            val warEvt: WarEvent
            if (matched) {
                nextCaptured[seatIndex] = (nextCaptured[seatIndex] ?: 0) + updatedPile.size
                if (!matchSuitOnly) {
                    // Money / Floos: swept Court cards return to the sweeper's bank, never to the numeral stack.
                    val (sweptCourts, sweptNumerals) = if (isMoney) updatedPile.partition { it.rank in 11..13 } else emptyList<Card>() to updatedPile
                    stacks[seatIndex] = stacks.getValue(seatIndex) + sweptNumerals
                    if (sweptCourts.isNotEmpty()) banks[seatIndex] = banks[seatIndex].orEmpty() + sweptCourts
                }
                finalPile = emptyList()
                nextSeat = if (matchSuitOnly && stacks.getValue(seatIndex).isNotEmpty()) seatIndex else (seatIndex + 1) % state.seatCount
                note = "MATCH (${flipped.code})! Swept ${updatedPile.size} cards!"
                warEvt = WarEvent.MatchedPile(flipped.code, updatedPile.size)
            } else {
                finalPile = updatedPile
                nextSeat = (seatIndex + 1) % state.seatCount
                note = "Flipped ${flipped.code}"
                warEvt = WarEvent.FlippedCard(flipped.code)
            }
            val anyBankCanBuy = isMoney && (0 until state.seatCount).any { s ->
                banks[s].orEmpty().isNotEmpty() && (finalPile.isNotEmpty() || stacks.any { (k, v) -> k != s && v.isNotEmpty() })
            }
            // Money / Floos ends as soon as the player who just flipped has neither numerals nor bank cards left.
            val flipperExhausted = isMoney && stacks.getValue(seatIndex).isEmpty() && banks[seatIndex].orEmpty().isEmpty()
            val allEmpty = (stacks.values.all { it.isEmpty() } && !anyBankCanBuy) || flipperExhausted || state.roundsPlayed >= 60
            val winner = if (allEmpty) {
                (0 until state.seatCount).maxByOrNull { (nextCaptured[it] ?: 0) + (stacks[it]?.size ?: 0) } ?: 0
            } else null
            return state.copy(
                stacks = stacks,
                bankCards = banks,
                centerPile = finalPile,
                capturedCounts = nextCaptured,
                activeSeatIndex = winner ?: nextSeat,
                roundsPlayed = state.roundsPlayed + 1,
                lastOutcomeNote = note,
                lastEvent = warEvt,
                winnerSeat = winner
            )
        }

        // Classic / Pianytsia / Quadruple War simultaneous battle!
        val stacks = state.stacks.toMutableMap()
        val flippedBySeat = linkedMapOf<Int, Card>()
        val pot = mutableListOf<Card>()
        val contributed = linkedMapOf<Int, MutableList<Card>>()
        for (s in 0 until state.seatCount) {
            val st = stacks.getValue(s)
            if (st.isNotEmpty()) {
                flippedBySeat[s] = st.first()
                pot += st.first()
                contributed.getOrPut(s) { mutableListOf() } += st.first()
                stacks[s] = st.drop(1)
            }
        }
        val reverseRank = state.ruleset.boolRule("reverseRankOrder", false)
        val sixBeatsAce = state.ruleset.boolRule("sixBeatsAce", false)
        fun warPower(card: Card, roundCards: Collection<Card>): Int {
            if (reverseRank) return 20 - card.rank
            if (sixBeatsAce && card.rank == 6 && roundCards.any { it.rank == 14 }) return 15
            return card.rank
        }
        val maxRank = flippedBySeat.values.maxOfOrNull { warPower(it, flippedBySeat.values) } ?: 0
        var contenders = flippedBySeat.filterValues { warPower(it, flippedBySeat.values) == maxRank }.keys.toList()
        val warDown = state.ruleset.intRule("warFaceDownCount", 1).coerceIn(1, 4)
        var warCount = 0
        // Keep resolving the tie while the tied seats still have cards to wager; every war spends at least one card per seat.
        while (contenders.size > 1) {
            val tieFlips = linkedMapOf<Int, Card>()
            for (s in contenders) {
                val st = stacks.getValue(s)
                if (st.isEmpty()) continue
                val down = st.take(warDown.coerceAtMost((st.size - 1).coerceAtLeast(0)))
                pot += down
                val rest = st.drop(down.size)
                contributed.getOrPut(s) { mutableListOf() } += down
                if (rest.isNotEmpty()) {
                    tieFlips[s] = rest.first()
                    pot += rest.first()
                    contributed.getOrPut(s) { mutableListOf() } += rest.first()
                    stacks[s] = rest.drop(1)
                }
            }
            val topTie = tieFlips.values.maxOfOrNull { warPower(it, tieFlips.values) } ?: break
            warCount++
            contenders = tieFlips.filterValues { warPower(it, tieFlips.values) == topTie }.keys.toList()
        }
        val battleWinner = contenders.singleOrNull()
        if (battleWinner != null) {
            stacks[battleWinner] = stacks.getValue(battleWinner) + pot
        } else {
            // Every tied seat ran out of cards before the war resolved: nobody wins the pot, so each seat takes back its own cards.
            for ((s, cards) in contributed) stacks[s] = stacks.getValue(s) + cards
        }
        val alive = stacks.filterValues { it.isNotEmpty() }.keys
        val matchWinner = when {
            alive.size == 1 -> alive.first()
            state.roundsPlayed >= 40 -> stacks.maxByOrNull { it.value.size }?.key ?: battleWinner
            else -> null
        }
        return state.copy(
            stacks = stacks,
            centerPile = pot.takeLast(state.seatCount),
            capturedCounts = stacks.mapValues { it.value.size },
            roundsPlayed = state.roundsPlayed + 1,
            lastOutcomeNote = when {
                battleWinner == null -> "WAR unresolved: every tied seat ran out of cards, so each took back its own cards"
                warCount > 0 -> "WAR! Seat ${battleWinner + 1} won ${pot.size} cards!"
                else -> "Seat ${battleWinner + 1} won battle (+${pot.size})"
            },
            lastEvent = when {
                battleWinner == null -> WarEvent.WarUnresolved
                warCount > 0 -> WarEvent.WarWon(battleWinner, pot.size)
                else -> WarEvent.BattleWon(battleWinner, pot.size)
            },
            winnerSeat = matchWinner
        )
    }
}
