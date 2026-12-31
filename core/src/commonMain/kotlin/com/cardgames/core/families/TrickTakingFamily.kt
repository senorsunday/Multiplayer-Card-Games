package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*
import kotlin.random.Random

enum class TrumpMode { FIXED, TURNED_UP, NO_TRUMP }
enum class ScoringMode { PLAIN_TRICKS, HEARTS_AVOIDANCE, CARD_POINTS_BRISCOLA, EXACT_BID_OH_HELL }

data class TrickPlay(val seatIndex: Int, val card: Card)

data class TrickTakingDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val trumpSuit: String?,
    val trumpBroken: Boolean,
    val hands: Map<Int, List<Card>>,
    val currentTrick: List<TrickPlay>,
    val activeSeatIndex: Int,
    val tricksWon: Map<Int, Int>,
    val capturedCards: Map<Int, List<Card>>,
    val bids: Map<Int, Int>,
    val completedTricks: Int,
    val totalTricks: Int,
    val trickWinnerOrder: List<Int> = emptyList()
) {
    val isDealComplete: Boolean get() = completedTricks >= totalTricks
}

/**
 * Parameterized Trick-Taking Family Engine.
 * Powers Spades, Hearts, Oh Hell, Briscola (Latin 40), Euchre (Stripped 24), and custom Rulesets.
 */
object TrickTakingEngine {
    const val FAMILY_ID = "trick-taking"

    fun createDeal(
        ruleset: Ruleset,
        seatCount: Int,
        shuffledCards: List<Card>,
        dealerSeatIndex: Int = 0,
        bids: Map<Int, Int> = emptyMap(),
        cardsPerSeatOverride: Int? = null
    ): TrickTakingDealState {
        val trumpMode = TrumpMode.valueOf(ruleset.stringRule("trumpMode", TrumpMode.FIXED.name))
        val maxCardsPerSeat = if (trumpMode == TrumpMode.TURNED_UP) {
            (shuffledCards.size - 1) / seatCount
        } else {
            shuffledCards.size / seatCount
        }
        val cardsPerSeat = (cardsPerSeatOverride ?: ruleset.intRule("cardsPerSeat", maxCardsPerSeat))
            .coerceIn(1, maxCardsPerSeat)

        val hands = linkedMapOf<Int, MutableList<Card>>()
        for (s in 0 until seatCount) hands[s] = mutableListOf()
        var cursor = 0
        repeat(cardsPerSeat) {
            for (s in 0 until seatCount) {
                hands.getValue(s) += shuffledCards[cursor++]
            }
        }

        val trumpSuit = when (trumpMode) {
            TrumpMode.FIXED -> ruleset.stringRule("fixedTrumpSuit", "SPADES")
            TrumpMode.TURNED_UP -> shuffledCards.getOrNull(cursor)?.suit
            TrumpMode.NO_TRUMP -> null
        }

        val defaultLeadSeat = (dealerSeatIndex + 1) % seatCount
        val isHearts = ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name
        val leadSeat = if (isHearts) {
            hands.entries.firstOrNull { (_, h) -> h.any { it.suit == "CLUBS" && it.rank == 2 } }?.key ?: defaultLeadSeat
        } else {
            defaultLeadSeat
        }
        return TrickTakingDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            trumpSuit = trumpSuit,
            trumpBroken = !ruleset.boolRule("mustBreakTrump", false),
            hands = hands,
            currentTrick = emptyList(),
            activeSeatIndex = leadSeat,
            tricksWon = (0 until seatCount).associateWith { 0 },
            capturedCards = (0 until seatCount).associateWith { emptyList() },
            bids = bids,
            completedTricks = 0,
            totalTricks = cardsPerSeat
        )
    }

    fun isBidLegalForDealer(
        ruleset: Ruleset,
        existingBidsSum: Int,
        candidateBid: Int,
        totalTricks: Int
    ): Boolean {
        if (candidateBid !in 0..totalTricks) return false
        val screwDealer = ruleset.boolRule("screwTheDealer", false)
        return !(screwDealer && existingBidsSum + candidateBid == totalTricks)
    }

    fun effectiveSuit(card: Card, trumpSuit: String?, bowersEnabled: Boolean): String {
        if (card.attr("wildTrump") == "true" && trumpSuit != null) return trumpSuit
        if (card.deckSystemId == DeckSystemIds.TAROCK_54 && card.suit == "EXCUSE") return "TRUMP"
        if (bowersEnabled && trumpSuit != null && card.rank == 11) {
            val sameColorSuit = when (trumpSuit) {
                "SPADES" -> "CLUBS"
                "CLUBS" -> "SPADES"
                "HEARTS" -> "DIAMONDS"
                "DIAMONDS" -> "HEARTS"
                else -> null
            }
            if (card.suit == sameColorSuit) return trumpSuit
        }
        return card.suit
    }

    fun cardPower(card: Card, leadSuit: String, trumpSuit: String?, ruleset: Ruleset): Int {
        // French Tarot Fool (Excuse) never wins a trick
        if (card.deckSystemId == DeckSystemIds.TAROT_78 && card.suit == "EXCUSE") return 0

        val bowers = ruleset.boolRule("bowersEnabled", false)
        val aceTenOrder = ruleset.boolRule("aceTenPointOrder", false)
        val reverseRank = ruleset.boolRule("reverseRankOrder", false)
        val effSuit = effectiveSuit(card, trumpSuit, bowers)

        val isLatinDeck = card.deckSystemId == DeckSystemIds.LATIN_40 || card.deckSystemId == DeckSystemIds.LATIN_48
        val rawRank = when {
            card.attr("wildTrump") == "true" -> 101 // High Crown / Rook Bird
            card.deckSystemId == DeckSystemIds.TAROCK_54 && card.suit == "EXCUSE" -> 102 // Sküs (highest Tarock)
            ruleset.presetId == "doppelkopf" && isDoppelkopfTrump(card) -> when {
                card.suit == "HEARTS" && card.rank == 10 -> 105 // Dulle
                card.rank == 12 -> 90 + when (card.suit) { "CLUBS" -> 4; "SPADES" -> 3; "HEARTS" -> 2; else -> 1 }
                card.rank == 11 -> 80 + when (card.suit) { "CLUBS" -> 4; "SPADES" -> 3; "HEARTS" -> 2; else -> 1 }
                else -> 60 + when (card.rank) { 14 -> 20; 10 -> 19; 13 -> 18; else -> card.rank }
            }
            bowers && trumpSuit != null && card.rank == 11 && card.suit == trumpSuit -> 100 // Right Bower
            bowers && trumpSuit != null && card.rank == 11 && effSuit == trumpSuit -> 99   // Left Bower
            aceTenOrder && isLatinDeck -> when (card.rank) {
                1 -> 20  // Latin Ace (11 pts)
                3 -> 19  // Latin Three (10 pts)
                10 -> 18 // Latin King (4 pts)
                9 -> 17  // Latin Knight (3 pts)
                8 -> 16  // Latin Knave (2 pts)
                else -> card.rank
            }
            aceTenOrder -> when (card.rank) {
                14 -> 20 // French/German/Swiss Ace (11 pts)
                10 -> 19 // Ten (10 pts)
                13 -> 18 // King (4 pts)
                12 -> 17 // Queen / Ober (3 pts)
                11 -> 16 // Jack / Under (2 pts)
                else -> card.rank
            }
            else -> card.rank
        }
        val baseRank = if (reverseRank && rawRank < 80) 30 - rawRank else rawRank

        val isTrump = (trumpSuit != null && effSuit == trumpSuit) ||
            (ruleset.presetId == "doppelkopf" && isDoppelkopfTrump(card)) ||
            (card.deckSystemId in setOf(DeckSystemIds.TAROT_78, DeckSystemIds.TAROCK_54) && effSuit == "TRUMP")

        return when {
            isTrump -> 1000 + baseRank
            effSuit == leadSuit -> 500 + baseRank
            else -> baseRank
        }
    }

    fun briscolaCardPoints(card: Card): Int = when (card.rank) {
        1 -> 11
        3 -> 10
        10 -> 4
        9 -> 3
        8 -> 2
        else -> 0
    }

    /**
     * French Tarot 78-card point values in half-points (total deck = 182 half-points = 91.0 points).
     */
    fun tarotHalfPoints(card: Card): Int = when {
        card.attr("oudler") == "true" -> 9 // 4.5 pts (Excuse, Trump 1, Trump 21)
        card.suit != "TRUMP" && card.suit != "EXCUSE" && card.rank == 14 -> 9 // King = 4.5
        card.suit != "TRUMP" && card.suit != "EXCUSE" && card.rank == 13 -> 7 // Queen = 3.5
        card.suit != "TRUMP" && card.suit != "EXCUSE" && card.rank == 12 -> 5 // Knight = 2.5
        card.suit != "TRUMP" && card.suit != "EXCUSE" && card.rank == 11 -> 3 // Jack = 1.5
        else -> 1 // 0.5 pt
    }

    fun tarotTargetPoints(oudlersWon: Int): Int = when (oudlersWon.coerceIn(0, 3)) {
        3 -> 36
        2 -> 41
        1 -> 51
        else -> 56
    }

    fun hasTrumpMarriage(hand: List<Card>, trumpSuit: String?): Boolean {
        if (trumpSuit == null) return false
        return hand.any { it.suit == trumpSuit && it.rank == 13 } && hand.any { it.suit == trumpSuit && it.rank == 12 }
    }

    fun pinochleMeldPoints(hand: List<Card>, trumpSuit: String): Int {
        var pts = 0
        val qsCount = hand.count { it.suit == "SPADES" && it.rank == 12 }
        val jdCount = hand.count { it.suit == "DIAMONDS" && it.rank == 11 }
        val pinochles = minOf(qsCount, jdCount)
        pts += when {
            pinochles >= 2 -> 300
            pinochles == 1 -> 40
            else -> 0
        }
        val suits = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")
        for (suit in suits) {
            val marriages = minOf(hand.count { it.suit == suit && it.rank == 13 }, hand.count { it.suit == suit && it.rank == 12 })
            pts += marriages * if (suit == trumpSuit) 40 else 20
        }
        if (suits.all { s -> hand.any { it.suit == s && it.rank == 14 } }) pts += 100 // Aces Around
        return pts
    }

    /**
     * Swiss Jass (Schieber, 36 cards): total card points = 152 (+5 last trick = 157).
     */
    fun jassCardPoints(card: Card, trumpSuit: String?): Int = when {
        card.suit == trumpSuit && card.rank == 11 -> 20 // Puur / Trump Under
        card.suit == trumpSuit && card.rank == 9 -> 14  // Nell / Trump 9
        card.rank == 14 -> 11
        card.rank == 10 -> 10
        card.rank == 13 -> 4
        card.rank == 12 -> 3
        card.rank == 11 -> 2
        else -> 0
    }

    /**
     * South Asian 28 / 29 (32 cards): J=3, 9=2, A=1, 10=1 (total = 28 points).
     */
    fun twentyNineCardPoints(card: Card): Int = when (card.rank) {
        11 -> 3
        9 -> 2
        14, 10 -> 1
        else -> 0
    }

    private fun isHeartsPenaltyCard(card: Card): Boolean =
        card.suit == "HEARTS" || (card.suit == "SPADES" && card.rank == 12)

    fun legalPlays(state: TrickTakingDealState, seatIndex: Int): List<Card> {
        val hand = state.hands[seatIndex].orEmpty()
        if (hand.isEmpty()) return emptyList()
        val mustFollow = state.ruleset.boolRule("mustFollowSuit", true)
        val bowers = state.ruleset.boolRule("bowersEnabled", false)
        val isHeartsMode = state.ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name

        if (state.currentTrick.isEmpty()) {
            // Hearts Trick 1: holder of 2♣ must lead 2♣
            if (isHeartsMode && state.completedTricks == 0) {
                val twoClubs = hand.firstOrNull { it.suit == "CLUBS" && it.rank == 2 }
                if (twoClubs != null) return listOf(twoClubs)
            }
            // Leading a trick
            if (state.ruleset.boolRule("mustBreakTrump", false) && !state.trumpBroken && state.trumpSuit != null) {
                val nonTrump = hand.filter { effectiveSuit(it, state.trumpSuit, bowers) != state.trumpSuit }
                if (nonTrump.isNotEmpty()) return nonTrump
            }
            if (isHeartsMode && !state.trumpBroken) {
                val nonHearts = hand.filter { it.suit != "HEARTS" }
                if (nonHearts.isNotEmpty()) return nonHearts
            }
            return hand
        }

        if (!mustFollow) return hand // Free-play (e.g., Briscola)

        val leadCard = state.currentTrick.first().card
        val leadSuit = effectiveSuit(leadCard, state.trumpSuit, bowers)
        val excuseCards = hand.filter { it.deckSystemId == DeckSystemIds.TAROT_78 && it.suit == "EXCUSE" }
        val matching = hand.filter { effectiveSuit(it, state.trumpSuit, bowers) == leadSuit }
        if (matching.isNotEmpty()) {
            // Belote / Tarot / Klaverjas: must overtrump even when trump itself is led
            if (state.trumpSuit != null && leadSuit == state.trumpSuit && state.ruleset.boolRule("mustOvertrump", false)) {
                val highestPlayedTrump = state.currentTrick
                    .filter { effectiveSuit(it.card, state.trumpSuit, bowers) == state.trumpSuit }
                    .maxOfOrNull { cardPower(it.card, leadSuit, state.trumpSuit, state.ruleset) }
                if (highestPlayedTrump != null) {
                    val higher = matching.filter {
                        cardPower(it, leadSuit, state.trumpSuit, state.ruleset) > highestPlayedTrump
                    }
                    if (higher.isNotEmpty()) return (higher + excuseCards).distinctBy { it.id }
                }
            }
            return (matching + excuseCards).distinctBy { it.id }
        }

        // Hearts Trick 1: cannot dump Hearts or Queen of Spades on Trick 1 unless holding only penalty cards
        if (isHeartsMode && state.completedTricks == 0) {
            val nonPenalty = hand.filterNot(::isHeartsPenaltyCard)
            if (nonPenalty.isNotEmpty()) return nonPenalty
        }

        // Belote / Tarot: must-trump-when-void & must-overtrump
        if (state.ruleset.boolRule("mustTrumpWhenVoid", false) && state.trumpSuit != null) {
            val trumpsInHand = hand.filter { effectiveSuit(it, state.trumpSuit, bowers) == state.trumpSuit }
            if (trumpsInHand.isNotEmpty()) {
                if (state.ruleset.boolRule("mustOvertrump", false)) {
                    val highestPlayedTrump = state.currentTrick
                        .filter { effectiveSuit(it.card, state.trumpSuit, bowers) == state.trumpSuit }
                        .maxOfOrNull { cardPower(it.card, leadSuit, state.trumpSuit, state.ruleset) }
                    if (highestPlayedTrump != null) {
                        val higher = trumpsInHand.filter {
                            cardPower(it, leadSuit, state.trumpSuit, state.ruleset) > highestPlayedTrump
                        }
                        if (higher.isNotEmpty()) return (higher + excuseCards).distinctBy { it.id }
                    }
                }
                return (trumpsInHand + excuseCards).distinctBy { it.id }
            }
        }
        return hand
    }

    fun playCard(state: TrickTakingDealState, seatIndex: Int, card: Card): TrickTakingDealState {
        require(!state.isDealComplete) { "Deal is already complete" }
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        val legal = legalPlays(state, seatIndex)
        require(card in legal) { "Illegal play ${card.code} for Seat $seatIndex" }

        val updatedHands = state.hands.toMutableMap()
        updatedHands[seatIndex] = updatedHands.getValue(seatIndex) - card
        val updatedTrick = state.currentTrick + TrickPlay(seatIndex, card)

        val bowers = state.ruleset.boolRule("bowersEnabled", false)
        val brokeNow = state.trumpBroken ||
            (state.trumpSuit != null && effectiveSuit(card, state.trumpSuit, bowers) == state.trumpSuit) ||
            (state.ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name && card.suit == "HEARTS")

        if (updatedTrick.size < state.seatCount) {
            return state.copy(
                trumpBroken = brokeNow,
                hands = updatedHands,
                currentTrick = updatedTrick,
                activeSeatIndex = (seatIndex + 1) % state.seatCount
            )
        }

        // In French Tarot, if the Excuse was led, the second card defines the led suit
        val effectiveLeadCard = updatedTrick.firstOrNull {
            !(it.card.deckSystemId == DeckSystemIds.TAROT_78 && it.card.suit == "EXCUSE")
        }?.card ?: updatedTrick.first().card
        val leadSuit = effectiveSuit(effectiveLeadCard, state.trumpSuit, bowers)
        val winnerPlay = updatedTrick.maxBy { cardPower(it.card, leadSuit, state.trumpSuit, state.ruleset) }
        val winner = winnerPlay.seatIndex

        val updatedWins = state.tricksWon.toMutableMap()
        updatedWins[winner] = updatedWins.getValue(winner) + 1

        val updatedCaptured = state.capturedCards.toMutableMap()
        // In French Tarot, the Excuse returns to its owner's captured pile
        val excusePlay = updatedTrick.firstOrNull { it.card.deckSystemId == DeckSystemIds.TAROT_78 && it.card.suit == "EXCUSE" }
        if (excusePlay != null && excusePlay.seatIndex != winner) {
            updatedCaptured[excusePlay.seatIndex] = updatedCaptured.getValue(excusePlay.seatIndex) + excusePlay.card
            updatedCaptured[winner] = updatedCaptured.getValue(winner) + updatedTrick.filter { it.card.id != excusePlay.card.id }.map { it.card }
        } else {
            updatedCaptured[winner] = updatedCaptured.getValue(winner) + updatedTrick.map { it.card }
        }

        return state.copy(
            trumpBroken = brokeNow,
            hands = updatedHands,
            currentTrick = emptyList(),
            activeSeatIndex = winner,
            tricksWon = updatedWins,
            capturedCards = updatedCaptured,
            completedTricks = state.completedTricks + 1,
            trickWinnerOrder = state.trickWinnerOrder + winner
        )
    }

    /**
     * Computes Spades partnership bags earned this deal (Team A = seats 0&2, Team B = seats 1&3).
     * Returns map of teamIndex (0 or 1) -> overtrick bags earned this deal.
     */
    fun computeSpadesPartnershipBags(state: TrickTakingDealState): Map<Int, Int> {
        if (state.seatCount != 4 || state.bids.size < 4) return emptyMap()
        val out = linkedMapOf<Int, Int>()
        for ((teamIdx, teamSeats) in listOf(0 to listOf(0, 2), 1 to listOf(1, 3))) {
            val nonNilSeats = teamSeats.filter { (state.bids[it] ?: 0) > 0 }
            val teamBid = nonNilSeats.sumOf { state.bids[it] ?: 0 }
            val teamWon = nonNilSeats.sumOf { state.tricksWon[it] ?: 0 }
            out[teamIdx] = if (teamBid > 0 && teamWon > teamBid) teamWon - teamBid else 0
        }
        return out
    }

    fun scoreDeal(state: TrickTakingDealState): Map<Int, Int> {
        val presetId = state.ruleset.presetId

        // Authentic specialized Trick-Taking game scorers
        when {
            presetId == "french-tarot" || state.ruleset.deckSystemId == DeckSystemIds.TAROT_78 -> {
                val taker = state.bids.maxByOrNull { it.value }?.key ?: 0
                val takerCards = state.capturedCards[taker].orEmpty()
                val oudlers = takerCards.count { it.attr("oudler") == "true" }
                val target = tarotTargetPoints(oudlers)
                val takerPts = takerCards.sumOf { tarotHalfPoints(it) } / 2
                val diff = takerPts - target
                val baseDelta = (if (diff >= 0) 25 + diff else -(25 - diff))
                val defenderCount = (state.seatCount - 1).coerceAtLeast(1)
                return (0 until state.seatCount).associateWith { seat ->
                    if (seat == taker) baseDelta * defenderCount else -baseDelta
                }
            }
            presetId == "swiss-jass" || state.ruleset.deckSystemId == DeckSystemIds.SWISS_36 -> {
                return (0 until state.seatCount).associateWith { seat ->
                    val cardPts = state.capturedCards[seat].orEmpty().sumOf { jassCardPoints(it, state.trumpSuit) }
                    val lastTrickBonus = if (seat == state.activeSeatIndex) 5 else 0
                    cardPts + lastTrickBonus
                }
            }
            presetId == "doppelkopf" -> {
                return (0 until state.seatCount).associateWith { seat ->
                    state.capturedCards[seat].orEmpty().sumOf { doppelkopfCardPoints(it) }
                }
            }
            presetId == "klaverjas" || presetId == "klawerjas-sa" -> {
                val trump = state.trumpSuit ?: "SPADES"
                return (0 until state.seatCount).associateWith { seat ->
                    val cardPts = state.capturedCards[seat].orEmpty().sumOf { klaverjasCardPoints(it, trump) }
                    val lastTrickBonus = if (seat == state.activeSeatIndex) 10 else 0
                    cardPts + lastTrickBonus
                }
            }
            presetId == "twenty-nine" || presetId == "twenty-eight" -> {
                return (0 until state.seatCount).associateWith { seat ->
                    state.capturedCards[seat].orEmpty().sumOf { twentyNineCardPoints(it) }
                }
            }
            presetId == "contract-bridge" && state.seatCount == 4 && state.bids.isNotEmpty() -> {
                val declarer = state.bids.maxByOrNull { it.value }?.key ?: 0
                val rawBid = (state.bids[declarer] ?: 1).coerceIn(1, 13)
                val level = if (rawBid > 6) (rawBid - 6).coerceIn(1, 7) else rawBid.coerceIn(1, 7)
                val declarerTeam = if (declarer % 2 == 0) setOf(0, 2) else setOf(1, 3)
                val teamTricks = declarerTeam.sumOf { state.tricksWon[it] ?: 0 }
                val strain = state.trumpSuit ?: "NT"
                val contractScore = evaluateBridgeContractScore(level, strain, teamTricks, vulnerable = false)
                return (0 until state.seatCount).associateWith { seat ->
                    val inDeclarer = seat in declarerTeam
                    if (contractScore >= 0) {
                        if (inDeclarer) contractScore / 2 else 0
                    } else {
                        if (inDeclarer) 0 else (-contractScore) / 2
                    }
                }
            }
            presetId == "euchre" && state.seatCount == 4 -> {
                val maker = state.bids.maxByOrNull { it.value }?.key ?: 0
                val makerTeam = if (maker % 2 == 0) setOf(0, 2) else setOf(1, 3)
                val makerTricks = makerTeam.sumOf { state.tricksWon[it] ?: 0 }
                val (makerTeamPts, defTeamPts) = when {
                    makerTricks >= state.totalTricks -> 2 to 0 // March (all tricks)
                    makerTricks > state.totalTricks / 2 -> 1 to 0
                    else -> 0 to 2 // Euchred!
                }
                return (0 until state.seatCount).associateWith { seat ->
                    val inMaker = seat in makerTeam
                    val pts = if (inMaker) makerTeamPts else defTeamPts
                    // Split across team so computePartnershipScores (sum of both seats) matches exact Euchre pts
                    if (seat == 0 || seat == 1) pts else 0
                }
            }
            state.ruleset.boolRule("aceTenPointOrder", false) &&
                state.ruleset.deckSystemId !in setOf(DeckSystemIds.LATIN_40, DeckSystemIds.LATIN_48) -> {
                return (0 until state.seatCount).associateWith { seat ->
                    state.capturedCards[seat].orEmpty().sumOf { doppelkopfCardPoints(it) }
                }
            }
        }

        val mode = ScoringMode.valueOf(state.ruleset.stringRule("scoringMode", ScoringMode.PLAIN_TRICKS.name))
        return when (mode) {
            ScoringMode.PLAIN_TRICKS -> {
                // Authentic 4-player Spades partnership scoring: combine non-Nil partner bids & tricks
                if (presetId == "spades" && state.seatCount == 4 && state.bids.size == 4) {
                    val result = (0 until 4).associateWith { 0 }.toMutableMap()
                    for (teamSeats in listOf(listOf(0, 2), listOf(1, 3))) {
                        var teamBid = 0
                        var teamWon = 0
                        val nonNilSeats = mutableListOf<Int>()
                        for (s in teamSeats) {
                            val b = state.bids[s] ?: 0
                            val w = state.tricksWon[s] ?: 0
                            if (b == 0) {
                                result[s] = result.getValue(s) + if (w == 0) 100 else -100
                            } else {
                                nonNilSeats += s
                                teamBid += b
                                teamWon += w
                            }
                        }
                        if (teamBid > 0 && nonNilSeats.isNotEmpty()) {
                            val teamContractPts = if (teamWon >= teamBid) teamBid * 10 + (teamWon - teamBid) else -teamBid * 10
                            if (nonNilSeats.size == 1) {
                                val partner = nonNilSeats.single()
                                result[partner] = result.getValue(partner) + teamContractPts
                            } else {
                                val firstShare = teamContractPts / 2
                                val secondShare = teamContractPts - firstShare
                                result[nonNilSeats[0]] = result.getValue(nonNilSeats[0]) + firstShare
                                result[nonNilSeats[1]] = result.getValue(nonNilSeats[1]) + secondShare
                            }
                        }
                    }
                    result
                } else {
                    state.tricksWon.mapValues { (seat, won) ->
                        val bid = state.bids[seat]
                        if (bid == null) won
                        else if (bid == 0) if (won == 0) 100 else -100 // Spades Nil
                        else if (won >= bid) bid * 10 + (won - bid) // Spades contract + bags
                        else -bid * 10
                    }
                }
            }

            ScoringMode.HEARTS_AVOIDANCE -> {
                val rawPenalties: Map<Int, Int> = (0 until state.seatCount).associateWith { seat ->
                    state.capturedCards[seat].orEmpty().sumOf { c ->
                        val pts: Int = when {
                            c.suit == "HEARTS" -> 1
                            c.suit == "SPADES" && c.rank == 12 -> 13 // Queen of Spades
                            else -> 0
                        }
                        pts
                    }
                }
                val totalPenaltyInDeal = rawPenalties.values.sum()
                val moonShooter = if (totalPenaltyInDeal >= 14) {
                    rawPenalties.entries.firstOrNull { it.value == totalPenaltyInDeal }?.key
                } else null
                if (moonShooter != null) {
                    val moonMode = state.ruleset.stringRule("shootTheMoonMode", "ADD_OTHERS")
                    (0 until state.seatCount).associateWith { seat ->
                        when (moonMode) {
                            "SUBTRACT_SELF" -> if (seat == moonShooter) -totalPenaltyInDeal else 0
                            else -> if (seat == moonShooter) 0 else totalPenaltyInDeal
                        }
                    }
                } else {
                    rawPenalties
                }
            }

            ScoringMode.CARD_POINTS_BRISCOLA -> (0 until state.seatCount).associateWith { seat ->
                state.capturedCards[seat].orEmpty().sumOf { briscolaCardPoints(it) }
            }

            ScoringMode.EXACT_BID_OH_HELL -> (0 until state.seatCount).associateWith { seat ->
                val won = state.tricksWon.getValue(seat)
                val bid = state.bids[seat] ?: 0
                if (won == bid) 10 + won else 0
            }
        }
    }

    /**
     * Duplicate / Rubber Contract Bridge declarer score (strain: "CLUBS", "DIAMONDS", "HEARTS", "SPADES", "NT").
     */
    fun evaluateBridgeContractScore(
        level: Int,
        strain: String,
        tricksWon: Int,
        vulnerable: Boolean,
        doubled: Boolean = false,
        redoubled: Boolean = false
    ): Int {
        require(level in 1..7) { "Bridge contract level must be 1..7" }
        val target = 6 + level
        val mult = when { redoubled -> 4; doubled -> 2; else -> 1 }
        if (tricksWon < target) {
            val down = target - tricksWon
            return -when {
                mult == 1 -> down * (if (vulnerable) 100 else 50)
                else -> {
                    val baseDoubled = if (vulnerable) 200 + (down - 1) * 300
                    else when (down) {
                        1 -> 100
                        2 -> 300
                        3 -> 500
                        else -> 500 + (down - 3) * 300
                    }
                    if (redoubled) baseDoubled * 2 else baseDoubled
                }
            }
        }
        val trickBase = when (strain.uppercase()) {
            "CLUBS", "DIAMONDS" -> level * 20
            "HEARTS", "SPADES" -> level * 30
            else -> 40 + (level - 1) * 30 // NT
        } * mult
        val gameOrPartBonus = if (trickBase >= 100) (if (vulnerable) 500 else 300) else 50
        val slamBonus = when (level) {
            6 -> if (vulnerable) 750 else 500
            7 -> if (vulnerable) 1500 else 1000
            else -> 0
        }
        val insultBonus = when { redoubled -> 100; doubled -> 50; else -> 0 }
        val overtricks = tricksWon - target
        val overtrickPts = when {
            redoubled -> overtricks * (if (vulnerable) 400 else 200)
            doubled -> overtricks * (if (vulnerable) 200 else 100)
            else -> overtricks * (if (strain.uppercase() in setOf("CLUBS", "DIAMONDS")) 20 else 30)
        }
        return trickBase + gameOrPartBonus + slamBonus + insultBonus + overtrickPts
    }

    /** German Doppelkopf card point values (48-card doubled pack = 240 total points). */
    fun doppelkopfCardPoints(card: Card): Int = when (card.rank) {
        14 -> 11; 10 -> 10; 13 -> 4; 12 -> 3; 11 -> 2; else -> 0
    }

    /** Standard Doppelkopf trumps: Ten of Hearts (Dulle), all Queens, all Jacks, all Diamonds. */
    fun isDoppelkopfTrump(card: Card): Boolean =
        (card.suit == "HEARTS" && card.rank == 10) || card.rank == 12 || card.rank == 11 || card.suit == "DIAMONDS"

    /** Dutch Klaverjas card points (32-card pack = 152 card points + 10 last trick = 162). */
    fun klaverjasCardPoints(card: Card, trumpSuit: String): Int = when {
        card.suit == trumpSuit && card.rank == 11 -> 20
        card.suit == trumpSuit && card.rank == 9 -> 14
        card.rank == 14 -> 11
        card.rank == 10 -> 10
        card.rank == 13 -> 4
        card.rank == 12 -> 3
        card.rank == 11 -> 2
        else -> 0
    }

    /** David Parlett's 99 secret 3-card bid decoder: Clubs=3, Hearts=2, Spades=1, Diamonds=0. */
    fun decodeParlettNinetyNineBid(discardedThree: List<Card>): Int {
        require(discardedThree.size == 3) { "Parlett 99 bid requires exactly 3 discarded cards" }
        return discardedThree.sumOf { card ->
            val v: Int = when (card.suit) {
                "CLUBS" -> 3
                "HEARTS" -> 2
                "SPADES" -> 1
                else -> 0
            }
            v
        }
    }

    /** Piquet: Carte Blanche (+10) when a 12-card hand contains zero court cards (J, Q, K). */
    fun isPiquetCarteBlanche(hand: List<Card>): Boolean = hand.none { it.rank in 11..13 }

    /** Piquet Point: returns (longest suit length, pip tiebreaker where A=11, K/Q/J/10=10, 7-9=face). */
    fun piquetPointStrength(hand: List<Card>): Pair<Int, Int> {
        fun pVal(r: Int) = when { r == 14 -> 11; r >= 10 -> 10; else -> r }
        return hand.groupBy { it.suit }.values
            .map { cards -> cards.size to cards.sumOf { pVal(it.rank) } }
            .maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second }) ?: (0 to 0)
    }

    /** Bézique meld scorer (Double Bézique=500, Royal Sequence=250, 4 Aces=100, 4K=80, 4Q=60, 4J=40, Bézique=40, Marriages=40/20). */
    fun evaluateBeziqueMeldPoints(cards: List<Card>, trumpSuit: String): Int {
        val qs = cards.count { it.suit == "SPADES" && it.rank == 12 }
        val jd = cards.count { it.suit == "DIAMONDS" && it.rank == 11 }
        if (cards.size == 4 && qs == 2 && jd == 2) return 500
        if (cards.size == 2 && qs == 1 && jd == 1) return 40
        if (cards.size == 5 && cards.all { it.suit == trumpSuit } && cards.map { it.rank }.toSet() == setOf(10, 11, 12, 13, 14)) return 250
        if (cards.size == 4 && cards.map { it.rank }.toSet().size == 1 && cards.map { it.suit }.toSet().size == 4) {
            return when (cards.first().rank) { 14 -> 100; 13 -> 80; 12 -> 60; 11 -> 40; else -> 0 }
        }
        if (cards.size == 2 && cards.map { it.suit }.toSet().size == 1 && cards.map { it.rank }.toSet() == setOf(12, 13)) {
            return if (cards.first().suit == trumpSuit) 40 else 20
        }
        return 0
    }
}

class TrickTakingAiPlayer(private val tier: Int, private val rng: Random = Random.Default) {
    fun chooseCard(state: TrickTakingDealState, seatIndex: Int): Card {
        val legal = TrickTakingEngine.legalPlays(state, seatIndex)
        require(legal.isNotEmpty()) { "No legal plays for AI Seat $seatIndex" }
        if (legal.size == 1 || tier <= 2) return legal[rng.nextInt(legal.size)]

        val isAvoidance = state.ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name
        val bowers = state.ruleset.boolRule("bowersEnabled", false)
        val playedCards = state.capturedCards.values.flatten() + state.currentTrick.map { it.card }
        val playedKeys = playedCards.map { it.suit to it.rank }.toSet()

        if (state.currentTrick.isEmpty()) {
            if (isAvoidance) {
                if (tier >= 8) {
                    // Lead lowest card from shortest safe non-Hearts suit to create voids early
                    val nonHearts = legal.filter { it.suit != "HEARTS" && !(it.suit == "SPADES" && it.rank == 12) }
                    val pool = nonHearts.ifEmpty { legal }
                    val bySuit = pool.groupBy { it.suit }
                    return pool.minWith(compareBy<Card> { it.rank }.thenBy { bySuit[it.suit]?.size ?: 13 })
                }
                return legal.minBy { it.rank }
            }
            if (tier >= 8) {
                // High-tier lead: cash unplayed master cards (no higher rank remaining in suit) first
                val handKeys = state.hands[seatIndex].orEmpty().map { it.suit to it.rank }.toSet()
                val masterWinner = legal.firstOrNull { c ->
                    c.suit != state.trumpSuit && isMasterCardInSuit(c, playedKeys, handKeys)
                }
                if (masterWinner != null) return masterWinner
                // Otherwise draw trumps if holding strong trump length (>= 3 trumps)
                val trumps = legal.filter { TrickTakingEngine.effectiveSuit(it, state.trumpSuit, bowers) == state.trumpSuit }
                if (trumps.size >= 3) {
                    return trumps.maxBy { TrickTakingEngine.cardPower(it, it.suit, state.trumpSuit, state.ruleset) }
                }
                // Otherwise lead highest non-trump winner or safest low card
                return legal.maxBy { TrickTakingEngine.cardPower(it, it.suit, state.trumpSuit, state.ruleset) }
            }
            return if (tier >= 7) {
                legal.maxBy { TrickTakingEngine.cardPower(it, it.suit, state.trumpSuit, state.ruleset) }
            } else {
                legal[legal.size / 2]
            }
        }

        val leadSuit = TrickTakingEngine.effectiveSuit(state.currentTrick.first().card, state.trumpSuit, bowers)
        val bestEntry = state.currentTrick.maxBy {
            TrickTakingEngine.cardPower(it.card, leadSuit, state.trumpSuit, state.ruleset)
        }
        val currentBest = TrickTakingEngine.cardPower(bestEntry.card, leadSuit, state.trumpSuit, state.ruleset)
        val winners = legal.filter {
            TrickTakingEngine.cardPower(it, leadSuit, state.trumpSuit, state.ruleset) > currentBest
        }
        val losers = legal - winners.toSet()

        if (isAvoidance) {
            if (tier >= 8) {
                // If void in lead suit, dump highest penalty card (Q♠ first, then highest Heart, then highest card)
                val canFollow = legal.any { TrickTakingEngine.effectiveSuit(it, state.trumpSuit, bowers) == leadSuit }
                if (!canFollow) {
                    return legal.maxBy { avoidanceDangerScore(it) }
                }
                // If last to act and trick has 0 penalty points, safely take with highest card to clear danger
                val isLastSeat = state.currentTrick.size == state.seatCount - 1
                val trickHasPenalty = state.currentTrick.any { avoidanceDangerScore(it.card) >= 50 }
                if (isLastSeat && !trickHasPenalty) {
                    return legal.maxBy { it.rank }
                }
            }
            // Duck under current winning card when possible
            return losers.maxByOrNull { it.rank } ?: legal.minBy { it.rank }
        }

        // High-tier partnership awareness (4-seat fixed partnerships: partner is (seatIndex + 2) % 4)
        if (tier >= 8 && state.seatCount == 4) {
            val partnerSeat = (seatIndex + 2) % 4
            val partnerIsWinning = bestEntry.seatIndex == partnerSeat
            val isLastSeat = state.currentTrick.size == state.seatCount - 1
            val partnerPlayedHigh = bestEntry.card.rank >= 13 ||
                TrickTakingEngine.effectiveSuit(bestEntry.card, state.trumpSuit, bowers) == state.trumpSuit
            if (partnerIsWinning && (isLastSeat || partnerPlayedHigh)) {
                // Save trumps & high winners when partner already holds the trick!
                return legal.minBy { TrickTakingEngine.cardPower(it, leadSuit, state.trumpSuit, state.ruleset) }
            }
        }

        // Win as cheaply as possible at high tiers, or dump lowest loser
        return if (winners.isNotEmpty()) {
            winners.minBy { TrickTakingEngine.cardPower(it, leadSuit, state.trumpSuit, state.ruleset) }
        } else {
            legal.minBy { TrickTakingEngine.cardPower(it, leadSuit, state.trumpSuit, state.ruleset) }
        }
    }

    private fun isMasterCardInSuit(card: Card, playedKeys: Set<Pair<String, Int>>, handKeys: Set<Pair<String, Int>>): Boolean {
        if (card.rank >= 14) return true
        for (higherRank in (card.rank + 1)..14) {
            val key = card.suit to higherRank
            if (key !in playedKeys && key !in handKeys) return false
        }
        return true
    }

    private fun avoidanceDangerScore(card: Card): Int = when {
        card.suit == "SPADES" && card.rank == 12 -> 1000
        card.suit == "HEARTS" -> 100 + card.rank
        else -> card.rank
    }
}

object TrickTakingFamily : GameFamilyEngine {
    override val familyId: String = TrickTakingEngine.FAMILY_ID
    override val displayName: String = "Trick-Taking"
    override val description: String = "Play one card per turn to win or avoid tricks across classic 52-card, Stripped, Latin 40, and Tarot decks."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("trumpMode", "Trump Selection", "How trump suit is determined each Deal.", "FIXED", listOf("FIXED", "TURNED_UP", "NO_TRUMP")),
        HouseRuleSpec("mustFollowSuit", "Must Follow Suit", "Disable for Briscola-style free play.", "true", listOf("true", "false")),
        HouseRuleSpec("mustBreakTrump", "Must Break Trump", "Require trump/Hearts to be broken before leading.", "true", listOf("true", "false")),
        HouseRuleSpec("aceTenPointOrder", "Ace-Ten Rank Order", "Rank Ace (11 pts) and Ten/Three (10 pts) highest.", "false", listOf("true", "false")),
        HouseRuleSpec("bowersEnabled", "Right & Left Bowers", "Promote Trump Jack and same-color Jack to top trumps.", "false", listOf("true", "false")),
        HouseRuleSpec("screwTheDealer", "Screw the Dealer (Hook)", "Prevent total bids from equaling total tricks.", "false", listOf("true", "false")),
        HouseRuleSpec("shootTheMoonMode", "Shoot the Moon", "Add 26 to opponents or subtract 26 from shooter.", "ADD_OTHERS", listOf("ADD_OTHERS", "SUBTRACT_SELF"))
    )

    private val turnBasedModes = setOf(
        PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P
    )

    override val presets: List<PresetMetadata> = listOf(
        PresetMetadata(
            id = "spades",
            familyId = familyId,
            displayName = "Spades",
            summary = "Classic 4-player partnership trick-taking with Spades permanently trump, Nil bids, and sandbagging.",
            minPlayers = 2,
            maxPlayers = 6,
            recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED,
            supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset(
                id = "preset-spades",
                familyId = familyId,
                presetId = "spades",
                displayName = "Spades",
                deckSystemId = DeckSystemIds.FRENCH_52,
                houseRules = mapOf(
                    "trumpMode" to TrumpMode.FIXED.name,
                    "fixedTrumpSuit" to "SPADES",
                    "mustFollowSuit" to "true",
                    "mustBreakTrump" to "true",
                    "scoringMode" to ScoringMode.PLAIN_TRICKS.name
                )
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52),
                CatalogFacets.REGION to setOf("North America"),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"),
                CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"),
                CatalogFacets.COMPLEXITY to setOf("Medium"),
                CatalogFacets.SKILL_LUCK to setOf("High Strategy"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Color-Independent"),
                CatalogFacets.RELATED_GAMES to setOf("hearts", "oh-hell", "euchre")
            ),
            quickRules = QuickRules(
                objective = "Bid the number of tricks your Partnership will win and reach 500 points first.",
                turnFlow = "Follow lead suit if able; Spades are always trump and cannot be led until broken.",
                scoringSummary = "10 points per bid trick, +1 per overtrick (bag), +100/-100 for Nil."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "hearts",
            familyId = familyId,
            displayName = "Hearts",
            summary = "Penalty-avoidance trick-taking where Hearts and the Queen of Spades hurt—unless you Shoot the Moon.",
            minPlayers = 3,
            maxPlayers = 6,
            recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED,
            supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset(
                id = "preset-hearts",
                familyId = familyId,
                presetId = "hearts",
                displayName = "Hearts",
                deckSystemId = DeckSystemIds.FRENCH_52,
                houseRules = mapOf(
                    "trumpMode" to TrumpMode.NO_TRUMP.name,
                    "mustFollowSuit" to "true",
                    "mustBreakTrump" to "true",
                    "scoringMode" to ScoringMode.HEARTS_AVOIDANCE.name,
                    "shootTheMoonMode" to "ADD_OTHERS"
                )
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52),
                CatalogFacets.REGION to setOf("Global"),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Card Passing"),
                CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"),
                CatalogFacets.COMPLEXITY to setOf("Medium"),
                CatalogFacets.SKILL_LUCK to setOf("High Strategy"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Color-Independent"),
                CatalogFacets.RELATED_GAMES to setOf("spades", "oh-hell")
            ),
            quickRules = QuickRules(
                objective = "Have the lowest score when someone reaches 100 penalty points.",
                turnFlow = "Pass 3 cards before play; follow suit with no trump; Hearts cannot be led until broken.",
                scoringSummary = "1 pt per Heart, 13 pts for Q♠; taking all 26 Shoots the Moon."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "oh-hell",
            familyId = familyId,
            displayName = "Oh Hell",
            summary = "Exact-bid trick-taking with a turned-up trump and optional Screw-the-Dealer hook.",
            minPlayers = 3,
            maxPlayers = 7,
            recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED,
            supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset(
                id = "preset-oh-hell",
                familyId = familyId,
                presetId = "oh-hell",
                displayName = "Oh Hell",
                deckSystemId = DeckSystemIds.FRENCH_52,
                houseRules = mapOf(
                    "trumpMode" to TrumpMode.TURNED_UP.name,
                    "mustFollowSuit" to "true",
                    "scoringMode" to ScoringMode.EXACT_BID_OH_HELL.name,
                    "screwTheDealer" to "true"
                )
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52),
                CatalogFacets.REGION to setOf("Global"),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"),
                CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"),
                CatalogFacets.COMPLEXITY to setOf("Easy"),
                CatalogFacets.SKILL_LUCK to setOf("Balanced"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Color-Independent"),
                CatalogFacets.RELATED_GAMES to setOf("spades", "hearts")
            ),
            quickRules = QuickRules(
                objective = "Win the exact number of tricks you bid each Deal.",
                turnFlow = "Turn up trump, bid in order (Dealer may not make bids equal tricks), then play tricks.",
                scoringSummary = "10 + bid points for exact bid; 0 points if over or under."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "briscola",
            familyId = familyId,
            displayName = "Briscola",
            summary = "Traditional Mediterranean 40-card Latin trick-taking with Ace-Ten point values and free-play tactics.",
            minPlayers = 2,
            maxPlayers = 4,
            recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED,
            supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset(
                id = "preset-briscola",
                familyId = familyId,
                presetId = "briscola",
                displayName = "Briscola",
                deckSystemId = DeckSystemIds.LATIN_40,
                houseRules = mapOf(
                    "trumpMode" to TrumpMode.TURNED_UP.name,
                    "mustFollowSuit" to "false",
                    "aceTenPointOrder" to "true",
                    "scoringMode" to ScoringMode.CARD_POINTS_BRISCOLA.name
                )
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40),
                CatalogFacets.REGION to setOf("Mediterranean"),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Trump Suit"),
                CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
                CatalogFacets.COMPLEXITY to setOf("Easy"),
                CatalogFacets.SKILL_LUCK to setOf("Balanced"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"),
                CatalogFacets.RELATED_GAMES to setOf("scopa", "spades")
            ),
            quickRules = QuickRules(
                objective = "Capture at least 61 of the 120 card points in the 40-card Latin deck.",
                turnFlow = "No requirement to follow suit! Highest trump or highest card of led suit wins the trick.",
                scoringSummary = "Ace = 11, Three = 10, King = 4, Knight = 3, Knave = 2 (total 120 points)."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "euchre",
            familyId = familyId,
            displayName = "Euchre",
            summary = "Fast 24-card Stripped-deck partnership trick-taking featuring Right and Left Bowers.",
            minPlayers = 4,
            maxPlayers = 4,
            recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED,
            supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset(
                id = "preset-euchre",
                familyId = familyId,
                presetId = "euchre",
                displayName = "Euchre",
                deckSystemId = DeckSystemIds.STRIPPED_24,
                houseRules = mapOf(
                    "trumpMode" to TrumpMode.TURNED_UP.name,
                    "mustFollowSuit" to "true",
                    "bowersEnabled" to "true",
                    "cardsPerSeat" to "5",
                    "scoringMode" to ScoringMode.PLAIN_TRICKS.name
                )
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24),
                CatalogFacets.REGION to setOf("North America"),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Trump Suit", "Bidding"),
                CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
                CatalogFacets.COMPLEXITY to setOf("Medium"),
                CatalogFacets.SKILL_LUCK to setOf("Balanced"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"),
                CatalogFacets.RELATED_GAMES to setOf("spades", "oh-hell")
            ),
            quickRules = QuickRules(
                objective = "Win at least 3 of 5 tricks after naming trump to reach 10 points.",
                turnFlow = "Right Bower (Trump Jack) and Left Bower (same-color Jack) are the two highest trumps.",
                scoringSummary = "1 pt for 3–4 tricks, 2 pts for all 5 (march) or euchring the makers."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "whist",
            familyId = familyId,
            displayName = "Whist",
            summary = "Classic 4-player partnership plain-trick game with turned-up trump and no bidding.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-whist", familyId, "whist", "Whist", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "oh-hell")),
            quickRules = QuickRules("Win more than 6 of the 13 tricks (the book) with your Partner.", "Follow suit if able; Dealer's last card determines trump.", "1 point per trick won above 6."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "tressette",
            familyId = familyId,
            displayName = "Tressette",
            summary = "No-trump Italian 40-card partnership point-trick classic where 3s and 2s outrank Aces.",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tressette", familyId, "tressette", "Tressette", DeckSystemIds.LATIN_40, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("briscola", "scopa")),
            quickRules = QuickRules("Score 21 points first by capturing Aces, figures, and the last trick.", "No trump; always follow suit. Rank order: 3 > 2 > A > K > Knight > Knave > 7..4.", "Ace = 1 pt; 3, 2, K, Knight, Knave = 1/3 pt; Last trick = 1 pt."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "skat",
            familyId = familyId,
            displayName = "Skat",
            summary = "Germany's premier 3-player 32-card auction trick-taking game with four Jacks as permanent top trumps and a 2-card Skat kitty.",
            minPlayers = 3, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-skat", familyId, "skat", "Skat", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "aceTenPointOrder" to "true", "bowersEnabled" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("belote", "french-tarot")),
            quickRules = QuickRules("Win the auction to become Soloist, exchange with the 2-card Skat, and capture 61+ of 120 card points against two defenders.", "Jacks (♣ > ♠ > ♥ > ♦) are always top trumps.", "A=11, 10=10, K=4, Q=3, J=2 (120 total points)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "belote",
            familyId = familyId,
            displayName = "Belote",
            summary = "France's beloved 32-card 2v2 point-trick game with must-overtrump rules and Belote-Rebelote (K+Q) bonuses.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-belote", familyId, "belote", "Belote", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("skat", "euchre")),
            quickRules = QuickRules("Score 501+ points by winning tricks, Last-Trick bonus (+10), and Trump K+Q (+20).", "Must follow suit; if void and opponent is winning, must trump and overtrump if able.", "Trump J=20, 9=14, A=11, 10=10, K=4, Q=3 (162 total points)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "pinochle",
            familyId = familyId,
            displayName = "Pinochle",
            summary = "Doubled 48-card (2× 9–A) melding and trick-taking classic featuring Marriages, Pinochles, and Runs.",
            minPlayers = 3, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-pinochle", familyId, "pinochle", "Pinochle", DeckSystemIds.DOUBLED_48, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.DOUBLED_48), CatalogFacets.REGION to setOf("North America", "Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("skat", "belote")),
            quickRules = QuickRules("Bid your combined Meld + Trick points, meld combinations, then win counters in trick play.", "Follow suit; must beat trump when trumping; duplicate identical cards resolve to first played.", "Aces/Tens/Kings score counters; Q♠+J♦ Pinochle = 40 (300 doubled), Royal Marriage = 40."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "french-tarot",
            familyId = familyId,
            displayName = "French Tarot",
            summary = "Iconic 78-card Tarot trick-taking game with 21 Trumps, The Fool (Excuse), 3 Oudlers, Chien kitty, and Call-a-King in 5-player.",
            minPlayers = 3, maxPlayers = 5, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-french-tarot", familyId, "french-tarot", "French Tarot", DeckSystemIds.TAROT_78, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "TRUMP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many", "Calling / Dynamic Partners"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.TAROT_78), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("skat", "belote")),
            quickRules = QuickRules("Taker bids to beat the defenders by hitting a point target set by Oudlers won (56/51/41/36).", "Must follow suit, trump when void, and overtrump; The Fool excuses you from following.", "91 total points; Oudlers & Kings = 4.5, Queens = 3.5, Knights = 2.5, Jacks = 1.5."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "swiss-jass", familyId = familyId, displayName = "Swiss Jass (Schieber)",
            summary = "Switzerland's national 36-card 2v2 point-trick game with Swiss Roses/Shields/Acorns/Bells, Puur (20), Nell (14), and Schieben partner pass.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-swiss-jass", familyId, "swiss-jass", "Swiss Jass (Schieber)", DeckSystemIds.SWISS_36, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "ROSES", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.SWISS_36), CatalogFacets.REGION to setOf("Western Europe", "Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("belote", "skat")),
            quickRules = QuickRules("Reach 2,500 Partnership points by winning card points and in-hand Weis melds.", "Choose trump or 'Schiebe' (pass) the trump choice to your Partner.", "Trump Under=20, Trump 9=14, A=11, 10=10, K=4, Ober=3, Under=2 (+5 last trick = 157)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "schafkopf", familyId = familyId, displayName = "Schafkopf",
            summary = "Bavaria's iconic 32-card German-suit calling-partner trick-taking game where all 4 Obers and 4 Unters are permanent trumps.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-schafkopf", familyId, "schafkopf", "Schafkopf", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "HEARTS", "mustFollowSuit" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Calling / Dynamic Partners", "1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("skat", "swiss-jass")),
            quickRules = QuickRules("Call an Ace to find your secret Partner (or declare Solo) and score 61+ of 120 card points.", "All 4 Queens (Obers), all 4 Jacks (Unters), and Hearts are trumps.", "Queens 3, Jacks 2, Kings 4, Tens 10, Aces 11: 61 of 120 win. A called game is worth 1 chip and a Solo or Wenz 5 from each opponent, with 1 more for Schneider, 1 for Schwarz and 1 for each top trump in an unbroken row."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "baloot", familyId = familyId, displayName = "Baloot",
            summary = "Saudi Arabia & Gulf's premier 32-card 2v2 bidding and trick-taking game choosing between Hokom (trump) and Sun (no-trump).",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-baloot", familyId, "baloot", "Baloot", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Middle East"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("belote", "trix")),
            quickRules = QuickRules("Reach 152 Match points first by winning Hokom or Sun contracts and declaring Projects (Sira, 50, 100, 400).", "Bid Hokom (turned-up trump) or Sun (no trump); must overtrump in Hokom.", "Hokom = 16 game pts/deal; Sun = 26 game pts/deal."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "call-break", familyId = familyId, displayName = "Call Break",
            summary = "South Asia's game of exact ambition: Spades are always trumps and each player calls the tricks they will win.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-call-break", familyId, "call-break", "Call Break", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "SPADES", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "twenty-nine")),
            quickRules = QuickRules("Have the most points after five Deals.", "Call at least one trick. Follow suit and play higher than the best card if you can; without the suit you have to trump if that can win.", "A made call scores ten for each trick called and one for each trick more. A failed call loses ten for each trick called."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "twenty-nine", familyId = familyId, displayName = "28 / 29",
            summary = "South Asian 32-card 2v2 hidden-trump trick-taking game where Jacks (3) and Nines (2) rule the table.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-29", familyId, "twenty-nine", "28 / 29", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Bluffing"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("call-break", "swiss-jass")),
            quickRules = QuickRules("Bid 16–28 (or 29), hide your chosen trump card face-down, and capture your bid points.", "Trump stays secret until a void player asks to reveal it; J > 9 > A > 10 > K > Q > 8 > 7.", "J=3, 9=2, A=1, 10=1 (28 card points + optional Marriage pair)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "five-hundred", familyId = familyId, displayName = "500 (Five Hundred)",
            summary = "Australia & New Zealand's national 4-player auction trick-taking game with Kitty, Bowers, High Joker, and Misère.",
            minPlayers = 3, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-500", familyId, "five-hundred", "500 (Five Hundred)", DeckSystemIds.FRENCH_54_JOKERS, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "bowersEnabled" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_54_JOKERS), CatalogFacets.REGION to setOf("Global", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Wild Cards"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("euchre", "spades")),
            quickRules = QuickRules("Reach +500 points (or push rivals to -500) by winning auction contracts with the 3-card Kitty.", "Joker > Right Bower > Left Bower > A > K > Q; Misère bids aim to win zero tricks.", "6-trick bids start at 40–120 pts; 10-trick slam = 440–520 pts; Misère = 250."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sheng-ji", familyId = familyId, displayName = "Sheng Ji (Tractor)",
            summary = "China's epic double-deck 108-card 2v2 upgrading trick-taking game with pairs, consecutive Tractors, and rotating trump ranks.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-sheng-ji", familyId, "sheng-ji", "Sheng Ji (Tractor)", DeckSystemIds.FRENCH_54_JOKERS, deckCopiesOverride = 2, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_54_JOKERS), CatalogFacets.REGION to setOf("East Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("dou-dizhu", "pinochle")),
            quickRules = QuickRules("Level your team's trump rank from 2 all the way up to Ace by capturing 5s, 10s, and Kings.", "Lead singles, pairs, or consecutive-pair Tractors; Jokers and current level rank are permanent trumps.", "5=5 pts, 10/K=10 pts (200 total); attackers scoring 80+ take over the deck, and from 120 they also level up."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "crown-57", familyId = familyId, displayName = "Crown 57",
            summary = "Original 57-card 4-color auction trick-taking game with a 5-card Nest and a single High Wild Crown worth 20 points.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-crown-57", familyId, "crown-57", "Crown 57", DeckSystemIds.FOUR_SUIT_ROOK_57, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "CRIMSON", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FOUR_SUIT_ROOK_57), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Wild Cards"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("spades", "five-hundred")),
            quickRules = QuickRules("Bid to capture points out of 200 using the 5-card Nest and reach 500 first.", "Follow color if able; the Wild Crown beats every trump and scores 20 points.", "5=5 pts, 10/14=10 pts, 1=15 pts, Wild Crown=20 pts, most tricks=20 pts."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "schnapsen", familyId = familyId, displayName = "Schnapsen / 66",
            summary = "Austria & Central Europe's razor-sharp 2-player 20/24-card point-trick duel with K+Q marriages and closing the stock.",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-schnapsen", familyId, "schnapsen", "Schnapsen / 66", DeckSystemIds.STRIPPED_24, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "aceTenPointOrder" to "true", "cardsPerSeat" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("briscola", "skat")),
            quickRules = QuickRules("Be first to reach 66 card + marriage points to win 1–3 Match points (first to 7 wins the Bummerl).", "Free-play while stock is open; once stock empties or is closed, strict follow-suit & overtrump apply!", "A=11, 10=10, K=4, Q=3, J=2; Trump Marriage=40, Plain Marriage=20."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "contract-bridge", familyId = familyId, displayName = "Contract Bridge",
            summary = "The world's deepest 4-player partnership auction trick-taking game with Dummy hand play, vulnerability, and Grand Slams.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-bridge", familyId, "contract-bridge", "Contract Bridge", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Global"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "whist", "five-hundred")),
            quickRules = QuickRules("Win the 1♣–7NT auction and make your contracted tricks (6 + bid level) playing both your Hand and Dummy.", "After the opening lead, Dummy lays down face-up; follow suit strictly.", "Minors 20/trick, Majors 30/trick, NT 40+30; Game bonus 300/500, Slam 500–1500."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "doppelkopf", familyId = familyId, displayName = "Doppelkopf",
            summary = "Germany's beloved 48-card double-deck 4-player secret-partner classic where Queens of Clubs form the hidden Re team!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-doppelkopf", familyId, "doppelkopf", "Doppelkopf", DeckSystemIds.DOUBLED_48, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "DIAMONDS", "mustFollowSuit" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Calling / Dynamic Partners", "1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.DOUBLED_48), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Bidding"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("schafkopf", "skat")),
            quickRules = QuickRules("Score 121+ of 240 card points with your hidden Re partner (holders of Q♣) or beat them as Kontra.", "10♥ (Dulle) > all Queens > all Jacks > Diamonds are trumps; identical card played first wins!", "A=11, 10=10, K=4, Q=3, J=2; special bonuses for Fox capture, Karlchen, and Doppelkopf (40+ trick)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "klaverjas", familyId = familyId, displayName = "Klaverjas",
            summary = "The Netherlands' national 32-card 2v2 point-trick game with Jas (20), Nel (14), Roem table melds, and strict Wet play.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-klaverjas", familyId, "klaverjas", "Klaverjas", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("belote", "swiss-jass")),
            quickRules = QuickRules("Outscore opponents across 16 Deals by winning >50% of card + Roem points when your team calls trump.", "Must follow suit, trump when void, and overtrump (Rotterdam rules) or avoid undertrumping partner (Amsterdam).", "Trump J=20, Trump 9=14, A=11, 10=10, K=4, Q=3, J=2 (+10 last trick = 162); failing your call = Nat (0 pts)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "konigrufen-tarock", familyId = familyId, displayName = "Königrufen / Tarok",
            summary = "Austria & Central Europe's regal 54-card Tarock game with called-King hidden partnerships, Pagat Ultimo, and Valat slams!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tarock54", familyId, "konigrufen-tarock", "Königrufen / Tarok", DeckSystemIds.TAROCK_54, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "TRUMP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Calling / Dynamic Partners", "1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.TAROCK_54), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("french-tarot", "skat")),
            quickRules = QuickRules("Bid for the 6-card Talon, call a King to summon your secret Partner, and score 36+ of 70 points.", "22 permanent Tarocks trump all 4 suits; win the final trick with Tarock I for a Pagat Ultimo bonus!", "Sküs, Mond (XXI), Pagat (I) & Kings = 5 pts (counted in threes minus 2)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "preferans", familyId = familyId, displayName = "Preferans (Preference)",
            summary = "Russia, Balkans & Central Europe's classic 32-card 3-player bidding game featuring Suit Contracts, Misère, and Whist defense.",
            minPlayers = 3, maxPlayers = 4, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-preferans", familyId, "preferans", "Preferans (Preference)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("skat", "contract-bridge")),
            quickRules = QuickRules("Bid 6–10 tricks (or Misère to lose every trick), take the 2-card Widow, and balance Pool, Mountain, and Whists.", "Follow suit or trump; defenders may Whist or Pass based on contract strength.", "Made contracts fill your Pool; missed contracts add penalty Mountain points."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "pitch-setback", familyId = familyId, displayName = "Pitch / Setback (High-Low-Jack)",
            summary = "Classic American 6-card All-Fours auction game racing for 4 points per Deal: High, Low, Jack of Trump, and Game.",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-pitch", familyId, "pitch-setback", "Pitch / Setback (High-Low-Jack)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "cardsPerSeat" to "6")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("euchre", "spades")),
            quickRules = QuickRules("Bid 2–4 points, lead ('pitch') your chosen trump suit on Trick 1, and reach 11 points first.", "6 cards dealt; you may trump at any time even when holding lead suit!", "1 pt each for High trump, Low trump, Jack of trump, and Game (10=10, A=4, K=3, Q=2, J=1); missing bid sets you back."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "bid-whist", familyId = familyId, displayName = "Bid Whist",
            summary = "Iconic 54-card partnership trick-taking classic with 6-card Kitty, Uptown (Ace-high), Downtown (Ace-low), and No-Trump bids.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-bid-whist", familyId, "bid-whist", "Bid Whist", DeckSystemIds.FRENCH_54_JOKERS, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_54_JOKERS), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Wild Cards"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "whist", "five-hundred")),
            quickRules = QuickRules("Win the auction (4–7 books), claim the 6-card Kitty, call Uptown/Downtown/No-Trump, and reach +7 first!", "Big Joker > Little Joker > Trump suit; No-Trump bids score double.", "Making your bid scores 1 point for each book above 6; getting set deducts the bid (both ×2 for No-Trump)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "ninety-nine-trick", familyId = familyId, displayName = "99 (Parlett Trick-Taking)",
            summary = "David Parlett's modern 3-player 36-card masterpiece where you secretly bid 0–9 tricks by discarding 3 suit-coded cards!",
            minPlayers = 3, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-99-trick", familyId, "ninety-nine-trick", "99 (Parlett Trick-Taking)", DeckSystemIds.STRIPPED_36, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "scoringMode" to "EXACT_BID_OH_HELL")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_36), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Bluffing"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("oh-hell", "skat")),
            quickRules = QuickRules("Discard 3 of your 12 cards face-down to secretly encode your trick bid (♣=3, ♥=2, ♠=1, ♦=0) and hit it exactly!", "Play 9 tricks; reveal secret bids at Deal end. Bonus shrinks as more players succeed!", "1 pt/trick + 30 bonus if only 1 player makes bid (20 if two, 10 if all three)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "kaiser", familyId = familyId, displayName = "Kaiser (Troika)",
            summary = "Canadian prairie game with 32 cards: each trick is worth a point, the 5 of Hearts five more, and the 3 of Spades costs three.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-kaiser", familyId, "kaiser", "Kaiser (Troika)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "hearts", "euchre")),
            quickRules = QuickRules("Reach 52 points first. From 45 on a side can only finish on its own bid.", "Everybody bids once, at least six, with or without trumps. The dealer may take the bid by matching it. Follow suit if you can.", "One point a trick, +5 for the 5 of Hearts, -3 for the 3 of Spades: ten points in each Deal. Bidders score what they take or lose their bid, both doubled in No Trump. The other side scores what it takes."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "piquet", familyId = familyId, displayName = "Piquet",
            summary = "500-year-old French 32-card 2-player aristocratic duel blending Talon exchanges, Point/Sequence/Set declarations, and no-trump trick play!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-piquet", familyId, "piquet", "Piquet", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "cardsPerSeat" to "12")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("bezique", "schnapsen")),
            quickRules = QuickRules("Outscore your rival across 6 Deals via Point, Sequence, Set declarations, and 12 no-trump tricks!", "Exchange up to 5 cards with the 8-card Talon, compare declarations, then play 12 tricks.", "Carte Blanche +10, Pique +30, Repique +60, winning 7+ tricks +10 (Capot all 12 = +40)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "bezique", familyId = familyId, displayName = "Bézique",
            summary = "Classic 64-card 2-player French melding & trick-taking duel chasing the 40-pt Bézique (Q♠+J♦) and 500-pt Double Bézique!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-bezique", familyId, "bezique", "Bézique", DeckSystemIds.STRIPPED_32, deckCopiesOverride = 2, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "aceTenPointOrder" to "true", "cardsPerSeat" to "8")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("pinochle", "piquet", "schnapsen")),
            quickRules = QuickRules("Reach 1,000 points first by winning tricks to declare high-scoring melds and capturing Aces & Tens (Brisques)!", "Free-play while stock remains; each trick winner may declare 1 meld and draw back up to 8 cards.", "Double Bézique = 500, Royal Sequence = 250, 4 Aces = 100, Bézique = 40, each Brisque = 10."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "tute", familyId = familyId, displayName = "Tute (Subastado / Cabrón)",
            summary = "Spain's beloved 40-card Latin-deck Ace-Three point-trick classic with 40/20 Cantes marriages and instant 'Tute!' 4-King wins.",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tute", familyId, "tute", "Tute (Subastado / Cabrón)", DeckSystemIds.LATIN_40, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("briscola", "sueca")),
            quickRules = QuickRules("Score the most card + Cante points out of 130 (or declare 4 Kings / 4 Knights for instant Tute!).", "Must beat the led card in suit, or trump when void; winning a trick lets you sing 40 (trump K+Kn) or 20!", "Ace=11, Three=10, King=4, Knight=3, Knave=2 (+10 last trick = 130)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sueca", familyId = familyId, displayName = "Sueca",
            summary = "Portugal, Brazil & Lusophone Africa's iconic 40-card 2v2 silent-partner trick-taking classic where Aces (11) and Sevens (10) reign!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-sueca", familyId, "sueca", "Sueca", DeckSystemIds.LATIN_40, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean", "Latin America", "Africa"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("briscola", "tute")),
            quickRules = QuickRules("Capture 61+ of 120 card points with your Partner across 10 fast tricks—and score 91+ for double Match points!", "All 40 cards dealt (10 each); bottom card reveals trump; strict follow-suit.", "A=11, 7 (Bisca)=10, K=4, J=3, Q=2 (120 total; winning all 10 tricks = Bandeira instant match win!)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "napoleon-nap", familyId = familyId, displayName = "Napoleon (Nap)",
            summary = "Classic British 5-card single-round auction trick-taker calling 2–5 tricks, Misère (0 tricks), or bold Wellington doubles!",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-nap", familyId, "napoleon-nap", "Napoleon (Nap)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "cardsPerSeat" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("euchre", "pitch-setback")),
            quickRules = QuickRules("Outbid the table for 2–5 tricks (or Misère) and make your bid 1-vs-all in 5 crisp tricks!", "Highest bidder's first lead sets the trump suit; follow suit strictly.", "Making 2/3/4 wins 2/3/4 chips per opponent; Nap (5) pays +10, losing Nap pays -5 each."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sheepshead", familyId = familyId, displayName = "Sheepshead (American Schafkopf)",
            summary = "Wisconsin & Midwest's iconic 32-card 5-player trick-taking legend with the 2-card Blind, Jack-of-Diamonds partner, and permanent Q/J/♦ trumps!",
            minPlayers = 3, maxPlayers = 5, recommendedPlayers = setOf(5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-sheepshead", familyId, "sheepshead", "Sheepshead (American Schafkopf)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "DIAMONDS", "mustFollowSuit" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Calling / Dynamic Partners", "1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("schafkopf", "doppelkopf", "skat")),
            quickRules = QuickRules("Pick up the 2-card Blind, bury 2 point cards, team secretly with the Jack of Diamonds (or Called Ace), and capture 61+ of 120 pts!", "All 4 Queens > all 4 Jacks > all Diamonds are 14 permanent trumps!", "The picker's side needs 61 of 120 points. Everybody else pays or gets 1, 2 for Schneider (91) and 3 for every trick; the picker wins or loses twice what the partner does. When nobody picks, the fewest points win the Deal."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "double-deck-pinochle", familyId = familyId, displayName = "Double-Deck Pinochle (80-Card)",
            summary = "High-powered 80-card quadruple 10–A Partnership Pinochle with 20-card Hands, 150-point Double Runs, and zero 9s!",
            minPlayers = 4, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-double-pinochle", familyId, "double-deck-pinochle", "Double-Deck Pinochle (80-Card)", DeckSystemIds.DOUBLE_PINOCHLE_80, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.DOUBLE_PINOCHLE_80), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("pinochle", "bezique")),
            quickRules = QuickRules("Bid 50+, pass 4 cards with your Partner, declare massive melds, and win A/10/K counters across 20 tricks!", "Strictly follow suit, trump when void, and head the trick whenever possible.", "Double Run = 150, Double Pinochle = 30, 8 Aces = 100; A/10/K = 1 pt each + 2 last trick = 50."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "tarneeb", familyId = familyId, displayName = "Tarneeb",
            summary = "The Levant & Arab world's beloved 52-card 2v2 auction trick-taking classic bidding 7–13 tricks and naming the Tarneeb (trump) suit!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tarneeb", familyId, "tarneeb", "Tarneeb", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "baloot", "contract-bridge")),
            quickRules = QuickRules("Win the 7–13 trick auction, name the Tarneeb trump suit, and reach 31 (or 61) Partnership points first!", "Standard 13-card follow-suit trick play with Aces high.", "Making bid scores tricks won (13-trick Kaboot bonus!); missing bid loses the bid and awards defenders their tricks."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "ulti", familyId = familyId, displayName = "Ulti (Hungarian Point-Trick)",
            summary = "Hungary's great three-hander: take the talon, bid ever higher contracts from Simple to Durchmars, and win the last trick with the Seven of trumps.",
            minPlayers = 3, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-ulti", familyId, "ulti", "Ulti (Hungarian Point-Trick)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("skat", "schnapsen", "preferans")),
            quickRules = QuickRules("Win chips by making your contracts and beating those of others.", "Pick up the two talon cards, lay two away and bid. The next player may take the talon only for a higher bid. Then follow suit, beat the best card if you can, and trump or overtrump when you cannot follow.", "Aces, Tens and the last trick count 10 each, 90 in all, a King and Queen 20 or 40 in trumps. Bids are worth from 1 for Simple to 4 for forty-hundred, 5 for Betli and 6 for Durchmars, twice as much in Hearts. Each opponent pays or is paid."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sergeant-major-358", familyId = familyId, displayName = "3-5-8 (Sergeant Major)",
            summary = "Beloved 3-player 52-card British trick-taking game with rotating trick quotas (Dealer 8, Eldest 5, Third 3) and next-Deal card taxes!",
            minPlayers = 3, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-358", familyId, "sergeant-major-358", "3-5-8 (Sergeant Major)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("whist", "oh-hell", "president")),
            quickRules = QuickRules("Win more tricks than your quota of 8, 5 or 3. Twelve tricks in one Deal win the match on the spot.", "Dealer names trump and swaps 4 cards with the Kitty; surplus winners tax deficit losers with best cards next Deal!", "Score = tricks won minus your seat quota (+1 per surplus, -1 per shortfall)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "all-fours", familyId = familyId, displayName = "All Fours (Seven Up / High-Low-Jack)",
            summary = "Classic 17th-century English & Caribbean 52-card trick-taking game scoring 4 coveted points per Deal: High, Low, Jack, and Game!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-all-fours", familyId, "all-fours", "All Fours (Seven Up / High-Low-Jack)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe", "Latin America", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Bidding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("pitch-setback", "euchre", "whist")),
            quickRules = QuickRules("Be first to 7 (or 14) points by winning High, Low, Jack of Trumps, and Game (most card points)!", "6 cards dealt; eldest may Beg for a new trump or Stand. Follow suit or trump in to capture the Jack of Trumps!", "High (+1), Low (+1), Jack of Trumps captured (+1), Game (+1 via 10=10, A=4, K=3, Q=2, J=1)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "marjapussi", familyId = familyId, displayName = "Marjapussi (Finnish Bidding & Marriages)",
            summary = "Finland's partnership game of pairs: bid for the contract, pass three cards to your partner and back, and change trumps in mid-play by announcing King and Queen.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-marjapussi", familyId, "marjapussi", "Marjapussi (Finnish Bidding & Marriages)", DeckSystemIds.STRIPPED_36, houseRules = mapOf("trumpMode" to "NO_TRUMP", "dynamicMarriageTrump" to "true", "mustFollowSuit" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_36), CatalogFacets.REGION to setOf("Central/Eastern Europe", "Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("pinochle", "schnapsen", "skat")),
            quickRules = QuickRules("Reach 500 points before the other side does.", "Follow suit, beat the best card if you can, and trump or overtrump when you cannot follow. After winning a trick you led, you may declare a King and Queen, ask your partner for a pair, or ask for the other half of one.", "Aces and Tens 10, Kings, Queens and Jacks 5, last trick 20. Pairs: Hearts 100, Diamonds 80, Clubs 60, Spades 40. The bidders score or lose exactly their contract, the other side scores what it takes, or loses the bid if it wins no trick."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "manille", familyId = familyId, displayName = "Manille (Belgian & French Tens-High)",
            summary = "Classic 19th-century Franco-Belgian 32-card partnership game where Tens (Manilles) outrank Aces and Dealers choose Trump or No-Trump!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-manille", familyId, "manille", "Manille (Belgian & French Tens-High)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("belote", "klaverjas", "whist")),
            quickRules = QuickRules("Score more than 30 of the 60 card points per Deal using the 10-A-K-Q-J-9-8-7 rank order!", "Dealer chooses Trump (or En Face No-Trump for 2× points); you must beat an opponent's winning card if able.", "10 (Manille) = 5 pts, A = 4, K = 3, Q = 2, J = 1 (60 total); score surplus over 30 (doubled in No-Trump!)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "whist-solo", familyId = familyId, displayName = "Solo Whist",
            summary = "Whist with an auction for four single players: ask for a partner, go solo, promise nothing at all or claim abundance.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-whist-solo", familyId, "whist-solo", "Solo Whist", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many", "Dynamic Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("whist", "napoleon-nap", "contract-bridge")),
            quickRules = QuickRules("Win more chips than you lose by making your bids.", "Bid in turn: Proposal and Acceptance, Solo, Misère, Abundance, Royal Abundance, Open Misère, Declared Abundance. Follow suit if you can.", "Per opponent: Proposal and Acceptance 5, Solo 10, Misère 20, Abundance 30, Open Misère 40, Declared Abundance 60. Tricks over or under add 1 each in a Proposal and 2 each in the others."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "hokm", familyId = familyId, displayName = "Hokm (Persian Court Piece / Rung)",
            summary = "Iran & South Asia's wildly popular 52-card 2v2 trick-taking game where the Hakem declares trump after inspecting their first 5 cards!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-hokm", familyId, "hokm", "Hokm (Persian Court Piece / Rung)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East", "South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("tarneeb", "spades", "whist")),
            quickRules = QuickRules("Win 7 of the 13 tricks to claim the Deal—or sweep all 7 first tricks for a 2-point Kot (3-point Hakem Kot)!", "Hakem receives 5 cards and names trump (Hokm) before the remaining 8 cards are dealt; follow suit strictly.", "First team to 7 Deals wins the Match; a 7-0 sweep (Kot) scores double (or triple against the Hakem!)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "mighty", familyId = familyId, displayName = "Mighty (Korean 53-Card 5-Player)",
            summary = "South Korea's strategic 5-player 53-card trick-taking hit featuring the unbeatable Mighty (A♠), Joker Calls, and a hidden Friend partner!",
            minPlayers = 5, maxPlayers = 5, recommendedPlayers = setOf(5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-mighty", familyId, "mighty", "Mighty (Korean 53-Card 5-Player)", DeckSystemIds.FRENCH_54_JOKERS, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Dynamic Partnerships", "1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_54_JOKERS), CatalogFacets.REGION to setOf("East Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Hidden Roles"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("sheepshead", "skat", "contract-bridge")),
            quickRules = QuickRules("Win the auction (13–20 point cards), pick up the 3-card Kitty, secretly name a Friend card, and capture your bid in 10-A point cards!", "A♠ (or A♦ if Spades are trump) is the supreme Mighty; Joker wins tricks except Trick 1/10 or when beaten by Mighty.", "All 20 cards ranked 10–A count 1 point each; Declarer & Friend split positive points on success or pay the 3 defenders if set."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sixty-six", familyId = familyId, displayName = "Sixty-Six (Sechsundsechzig)",
            summary = "Germany's beloved 24-card 2-player point-trick classic with 6-card hands, 20/40 King-Queen Marriages, Trump-9 exchange, and stock closing!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-sixty-six", familyId, "sixty-six", "Sixty-Six (Sechsundsechzig)", DeckSystemIds.STRIPPED_24, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24), CatalogFacets.REGION to setOf("Western Europe", "Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("schnapsen", "marjapussi", "pinochle")),
            quickRules = QuickRules("Be first to reach 66 points from tricks and 20/40 Marriages (or close the stock early to win 1–3 Match points)!", "Free play while stock is open; once stock empties or is closed, strictly follow suit and head the trick!", "A=11, 10=10, K=4, Q=3, J=2 (+10 last trick); reaching 66 scores 1, 2 (under 33), or 3 (0 tricks) Match pts!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "ecarte", familyId = familyId, displayName = "Écarté",
            summary = "19th-century Paris's fashionable 32-card 2-player King-high trump duel featuring the tactical 'Propose / Discard' card-exchange phase!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-ecarte", familyId, "ecarte", "Écarté", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("piquet", "euchre", "napoleon-nap")),
            quickRules = QuickRules("Win 3 of the 5 tricks (or all 5 for a double Vole!) and reach 5 Match points first!", "5 cards dealt; Non-Dealer may 'Propose' discarding to draw fresh cards. Rank order is K-Q-J-A-10-9-8-7!", "King of Trumps = +1; winning 3–4 tricks = +1 (+2 if Dealer refused exchange), winning all 5 (Vole) = +2!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "ombre", familyId = familyId, displayName = "Ombre (Tresillo)",
            summary = "17th-century Spain's historic 40-card 3-player matriarch of ALL modern bidding & trump games—featuring Spadille (A♠), Manille, and Basto (A♣)!",
            minPlayers = 3, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-ombre", familyId, "ombre", "Ombre (Tresillo)", DeckSystemIds.LATIN_40, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean", "Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("skat", "preferans", "solo-whist")),
            quickRules = QuickRules("Become 'El Hombre' (The Man), name trump, draw from the 13-card stock, and win more tricks than either defender across 9 tricks!", "The three Matadors—Spadille (A♠), Manille (lowest pip of trump), and Basto (A♣)—are ALWAYS the top 3 trumps!", "Winning 5+ tricks (or 4-3-2) sweeps the Play-Chips pool; losing puts you 'Codille' or 'Bete' to match the pot!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "german-whist", familyId = familyId, displayName = "German Whist",
            summary = "Razor-sharp 2-player 52-card Whist duel: Phase 1 tricks compete for revealed face-up stock cards to build a powerhouse 13-trick Phase 2 endgame!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-german-whist", familyId, "german-whist", "German Whist", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe", "Global"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("whist", "piquet", "schnapsen")),
            quickRules = QuickRules("Win the majority of the final 13 tricks (Phase 2) after battling across 13 open-stock tricks (Phase 1) to sculpt your hand!", "Phase 1: winner of each trick takes the face-up top stock card (loser takes the next card blind). Phase 2: standard 13-trick Whist!", "Only Phase 2 tricks score: winner scores 1 point for each trick above 6 (e.g., 9 tricks = +3 pts)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "bisca", familyId = familyId, displayName = "Bisca (Portuguese & Brazilian Briscola)",
            summary = "Portugal & Brazil's universally loved 40-card Latin-deck cousin of Briscola where Aces (11) and Sevens (10, 'Biscas') drive every daring trick!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-bisca", familyId, "bisca", "Bisca (Portuguese & Brazilian Briscola)", DeckSystemIds.LATIN_40, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "scoringMode" to "CARD_POINTS_BRISCOLA", "sevenIsTenPoints" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean", "Latin America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("sueca", "briscola", "tute")),
            quickRules = QuickRules("Capture 61 or more of the 120 deck points—watching out for the deadly 10-point Sevens (Biscas)!", "Deal 3 (or 9) cards each with a turned-up trump under the stock; free play (no suit-following required) while drawing back up each trick.", "A=11, 7=10, K=4, J=3, Q=2 (120 total); 61+ wins 1 pt, 91+ wins 2 pts, 120 sweep wins 4 pts!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "coinche", familyId = familyId, displayName = "Coinche (Belote Contrée)",
            summary = "France's high-stakes competitive 32-card 2v2 auction Belote featuring numbered 80–160+ bids, All-Trump, No-Trump, and 'Coinche!' doubling!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-coinche", familyId, "coinche", "Coinche (Belote Contrée)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("belote", "klaverjas", "baloot")),
            quickRules = QuickRules("Outbid rivals (80 to 160, Capot, All-Trump, or No-Trump), survive any 'Coinche!' double, and hit 1,000 points first!", "All 8 cards dealt up front; Trump J=20 & 9=14 lead Belote point rankings with forced overtrumping.", "Making your bid scores the bid + captured points (a Coinche doubles the bid, a Surcoinche quadruples it!); failing hands 160 + bid to the defenders!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "tysiac-1000", familyId = familyId, displayName = "Tysiąc (Polish / Eastern European 1000)",
            summary = "Poland & Eastern Europe's thrilling 24-card 3-player bidding race to 1,000 points with a 3-card Musik kitty and 100/80/60/40 Marriages!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tysiac", familyId, "tysiac-1000", "Tysiąc (Polish / Eastern European 1000)", DeckSystemIds.STRIPPED_24, houseRules = mapOf("trumpMode" to "NO_TRUMP", "dynamicMarriageTrump" to "true", "mustFollowSuit" to "true", "aceTenPointOrder" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("1 vs. Many"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("marjapussi", "schnapsen", "skat")),
            quickRules = QuickRules("Be the first player to reach 1,000 points—carefully clearing the 800/900 'Barrel' where only your own successful bid can carry you across!", "Bid from 100 upward; winner takes the 3-card Musik, gifts 1 card to each rival, and declares ♥100/♦80/♣60/♠40 Marriages to set trump!", "A=11, 10=10, K=4, Q=3, J=2 (120 deck pts) + Marriages; meet your bid to score it or subtract your bid if short!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "teen-do-paanch", familyId = familyId, displayName = "3-2-5 (Teen Do Paanch)",
            summary = "India & Nepal's iconic 30-card 3-player trick-taking game with rotating 5/3/2 trick quotas, 5-card trump selection, and next-Deal card pulls!",
            minPlayers = 3, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-325", familyId, "teen-do-paanch", "3-2-5 (Teen Do Paanch)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("sergeant-major-358", "call-break", "hokm")),
            quickRules = QuickRules("Beat your rotating 10-trick quota (5 as Trump-Caller, 3 as Second, 2 as Dealer) and pull strong cards from deficit rivals next Deal!", "Trump-Caller names trump after seeing 5 cards; follow suit strictly across 10 tricks.", "Every trick above or below your quota is a point up or down. In the next Deal you may take as many cards from the players who fell short as you were above."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "mendikot", familyId = familyId, displayName = "Mendikot (Dehla Pakad / Ten-Capture)",
            summary = "India's thrilling 52-card 2v2 trick-taking classic where capturing the four 10s ('Mendis') decides the Deal—and sweeping all four scores a Mendikot!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-mendikot", familyId, "mendikot", "Mendikot (Dehla Pakad / Ten-Capture)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("hokm", "twenty-nine", "call-break")),
            quickRules = QuickRules("Capture 3 or 4 of the deck's four Tens ('Mendis')—or win 7+ tricks if Tens split 2–2!", "The first card thrown on another suit makes trumps, or, by house rule, one player hides a trump card face down before play. Follow suit strictly and protect your 10s.", "Three Tens win the Deal for 1 point, all four are a Mendikot for 2, and all 13 tricks score 3. With two Tens each, seven tricks decide."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "omi-sri-lanka", familyId = familyId, displayName = "Omi (Sri Lankan 32-Card Trump)",
            summary = "Sri Lanka's beloved national 32-card (7–A) 2v2 trick-taking game featuring 4-card trump selection and escalating carryover tokens on 4–4 ties!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-omi", familyId, "omi-sri-lanka", "Omi (Sri Lankan 32-Card Trump)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("hokm", "twenty-nine", "mendikot")),
            quickRules = QuickRules("Win 5+ of the 8 tricks to claim tokens and be the first team to collect 10 tokens!", "Trump-Caller names trump after seeing only 4 of their 8 cards; follow suit strictly.", "Winning with trump = +1 token, winning against rival's trump = +2, sweeping all 8 tricks ('Kapothi') = +3; 4–4 ties carry an extra bonus token to the next Deal!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "judgement-kachuful", familyId = familyId, displayName = "Kachuful (Gujarati Pyramid Judgement)",
            summary = "Gujarat & Western India's iconic 3–7 player trick-prediction pyramid whose name encodes the rotating trump cycle: Spades–Diamonds–Clubs–Hearts!",
            minPlayers = 3, maxPlayers = 7, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-kachuful", familyId, "judgement-kachuful", "Kachuful (Gujarati Pyramid Judgement)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "scoringMode" to "EXACT_BID_OH_HELL")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("oh-hell", "call-break", "spades")),
            quickRules = QuickRules("Predict your exact trick count across escalating and descending Deals (1→N→1) while the Dealer is barred from making bids sum to total tricks!", "Trump cycles Ka-Chu-Fu-Lal (♠→♦→♣→♥); follow suit strictly and hit your exact 'Judgement' bid!", "Exact bid = 10 + bid points (zero bid = 10 pts); missing by even 1 trick scores 0!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "klawerjas-sa", familyId = familyId, displayName = "Klawerjas (South African Cape Club)",
            summary = "Cape Town & South Africa's passionate 32-card 2v2 trick-taking classic featuring the Boertjie (Trump Jack=20), Nel (Trump 9=14), and 'Roem' melds!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-klawerjas-sa", familyId, "klawerjas-sa", "Klawerjas (South African Cape Club)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Africa"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("klaverjas", "belote", "thunee")),
            quickRules = QuickRules("Make more than half of the 162 card points + Roem melds (or trap opponents into a 'Nat' set!) across a 500-point Cape match!", "Boertjie (Trump J=20) & Nel (Trump 9=14) rule; declare Stuk (Trump K+Q=20) and 3/4-card Roem sequences!", "Making your call scores your team's points; failing ('Nat') hands all 162 + Roem straight to defenders!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "belote-algerian", familyId = familyId, displayName = "Belote Algérienne (Maghreb Café)",
            summary = "Algeria & North Africa's lively 32-card 2v2 café Belote celebrated for rapid bidding, Rebelote (+20), Capot (252) sweeps, and 1,000-point matches!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-belote-dz", familyId, "belote-algerian", "Belote Algérienne (Maghreb Café)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Africa", "Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("belote", "coinche", "baloot")),
            quickRules = QuickRules("Take the turned-up card (or name a second-round trump), score 82+ of 162 points, and race to 1,000!", "Deal 5 cards + 1 turned-up starter; taker receives the starter + 2 cards (others get 3). Trump J=20, 9=14, forced overtrump!", "Making contract scores both teams' points; failing ('Dedans') awards all 162 points to defenders (Capot = 252!)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "thunee", familyId = familyId, displayName = "Thunee (Durban 24-Card Trick-Taking)",
            summary = "Durban's 24-card game for partners: Jacks and Nines rule, the other side calls for the right to make trumps, and a Thunee promises every trick.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-thunee", familyId, "thunee", "Thunee (Durban 24-Card Trick-Taking)", DeckSystemIds.STRIPPED_24, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24), CatalogFacets.REGION to setOf("Africa", "South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("twenty-nine", "klawerjas-sa", "belote")),
            quickRules = QuickRules("Be the first side to win 12 balls.", "Call points to take over trumps, which are chosen from the first four cards. The last two cards follow. Follow suit; if you cannot, you may not play a trump lower than one already there unless nothing else is left.", "Jack 30, 9 20, Ace 11, 10 10, King 3, Queen 2, last trick 10. The side without trumps needs 105 with its Jodhis and the call. A Deal is worth 1 ball, or 2 against a call; Thunee 4, a failed Double or Khanak costs 4."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "konkian-ghana-spar", familyId = familyId, displayName = "Spa / Spar (West African 5-Trick)",
            summary = "West African five-trick game in which only the last trick counts, and winning it with a Six or Seven pays more.",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-spar", familyId, "konkian-ghana-spar", "Spa / Spar (West African 5-Trick)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Africa"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bluffing"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("sueca", "whist", "napoleon-nap")),
            quickRules = QuickRules("Reach 10 points by winning the last trick of a Deal.", "Follow suit if you can. There are no trumps, so only the suit led can win. The winner of each trick leads to the next.", "Winning the last trick scores 1 point, with a 7 it is 2 and with a 6 it is 3. Winning several tricks in a row with such cards at the end adds them up."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "estimation-egypt", familyId = familyId, displayName = "Estimation (Egyptian Bidding Whist)",
            summary = "Egypt & the Arab World's premier 52-card 4-player bidding classic featuring the 'Dash' (zero-trick) call, non-13 bid restrictions, and Risk bonuses!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-estimation", familyId, "estimation-egypt", "Estimation (Egyptian Bidding Whist)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "scoringMode" to "EXACT_BID_OH_HELL")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East", "Africa"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("tarneeb", "oh-hell", "spades")),
            quickRules = QuickRules("Win the trump auction (4+ tricks or Sans/No-Trump), hit your exact trick bid across 18 Deals, and outscore every opponent!", "Highest bidder names Trump; others bid exact tricks (total bids CANNOT equal 13, forcing Over or Under pressure!).", "An exact bid scores the bid plus 10; the caller, anyone level with the caller and the last bidder at risk get 20 to 40 instead of the 10. A miss costs the difference, and those Players pay a fine too. Dash is worth 23 to 33 either way, bids of eight or more count double."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "kout-bo-6", familyId = familyId, displayName = "Kout Bo 6 (Kuwaiti 6-Player 3v3)",
            summary = "Kuwait's national game for six in two teams: bid five to nine tricks, name trumps and mind the two Jokers.",
            minPlayers = 6, maxPlayers = 6, recommendedPlayers = setOf(6),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-kout-bo-6", familyId, "kout-bo-6", "Kout Bo 6 (Kuwaiti 6-Player 3v3)", DeckSystemIds.FRENCH_54_JOKERS, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_48), CatalogFacets.REGION to setOf("Middle East"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("tarneeb", "baloot", "hokm")),
            quickRules = QuickRules("Reach 101 points with your team of three.", "Bid higher than the last player or pass. The winner names trumps and is alone in charge of the contract. Follow suit if you can; a Joker may be played at any time.", "A made bid scores the tricks your team won, or 36 for Bawan, all nine. A failed bid gives the others twice the bid, or 5 when the last player was forced to take it."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "shelem-persian", familyId = familyId, displayName = "Shelem (Persian 165-Point Auction)",
            summary = "Iran's premier 52-card 2v2 auction trick-taking game bidding 100–165 points (A/10=10, 5=5) with a 4-card kitty and 330-point 'Shelem' sweeps!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-shelem", familyId, "shelem-persian", "Shelem (Persian 165-Point Auction)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Deep (30m+)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("hokm", "crown-57", "tarneeb")),
            quickRules = QuickRules("Win the auction (100–165 in steps of 5), exchange 4 cards with the center Kitty, and reach 1,165 Match points first!", "12 cards each + 4-card Kitty; bidding winner picks up the Kitty, discards 4, and names Trump by leading Trick 1!", "Each trick = 5 pts + Aces (10) + Tens (10) + Fives (5) = 165 total! Sweeping all 165 scores a 330-pt Shelem!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "batak-turkish", familyId = familyId, displayName = "Batak (Turkish Spades Bidding)",
            summary = "Turkey's four-player auction game: win the bid, choose trumps, always play higher if you can and never sink.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-batak", familyId, "batak-turkish", "Batak (Turkish Spades Bidding)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "mustOvertrump" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East", "Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "tarneeb", "call-break")),
            quickRules = QuickRules("Have the most points after eleven Deals.", "Bid from five tricks up or pass. The winner names trumps. You must beat the best card of the suit led if you can, trump when you cannot follow, and overtrump. Trumps may not be led before one has been played.", "The bidder scores the bid when it is made and loses it when it fails. The others score a point for each trick, but a player without any trick loses the amount of the bid."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "leekha-levant", familyId = familyId, displayName = "Leekha (Levantine Hearts Avoidance)",
            summary = "Lebanon & Syria's high-voltage 52-card 4-player avoidance game where Q♠ ('Leekha'=13), 10♦ ('Caro'=10), and Hearts (1 each) spell danger!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-leekha", familyId, "leekha-levant", "Leekha (Levantine Hearts Avoidance)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "scoringMode" to "HEARTS_AVOIDANCE")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("hearts", "trix", "barbu")),
            quickRules = QuickRules("Stay below 101 penalty points by dodging Q♠ (+13), 10♦ (+10), and all 13 Hearts (+1 each = 36 points per Deal)!", "Pass 3 cards right before Trick 1; follow suit strictly—and if you hold Q♠ or 10♦ when void in the led suit, you MUST dump them!", "Q♠ = +13, 10♦ = +10, each Heart = +1; first player to 101 points loses!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "cacho-brisca-puerto-rico", familyId = familyId, displayName = "Brisca Boricua (Caribbean Brisca)",
            summary = "Puerto Rico, Cuba & the Caribbean's spirited 40-card Spanish-deck Brisca with 3-card hands, 11-pt Aces, 10-pt Threes, and 7-of-Trump swaps!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-brisca-boricua", familyId, "cacho-brisca-puerto-rico", "Brisca Boricua (Caribbean Brisca)", DeckSystemIds.LATIN_40, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "scoringMode" to "CARD_POINTS_BRISCOLA")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Latin America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("briscola", "bisca", "tute")),
            quickRules = QuickRules("Capture 61+ of the 120 Spanish-deck points—and swap your 7 of Trumps for the face-up Life Card ('La Vida') beneath the Stock!", "3 cards in hand; free play (no suit-following required) while drawing 1 card after every trick; partners may play with classic Caribbean table signals!", "A=11, 3=10, K=4, Knight=3, Sota=2 (120 total); win 61+ to take the Deal (best of 3 or 5 Deals wins!)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "tute-cabrero", familyId = familyId, displayName = "Tute Cabrero (Cutthroat Highest-or-Lowest)",
            summary = "Argentina, Uruguay & Spain's diabolical 40-card 3–5 player Tute where ONLY the highest OR lowest score wins—putting everyone in the middle in danger!",
            minPlayers = 3, maxPlayers = 5, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tute-cabrero", familyId, "tute-cabrero", "Tute Cabrero (Cutthroat Highest-or-Lowest)", DeckSystemIds.LATIN_40, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Latin America", "Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("tute", "briscola", "truco")),
            quickRules = QuickRules("Go ALL-OUT for the single highest score OR duck every trick for the single lowest score—anyone caught in the middle loses!", "Strict Tute rules (must beat led card or trump when void) plus 20/40 Cantes (King+Knight); pivot mid-Deal between high and low!", "If 1+ players win 0 tricks, they win; otherwise ONLY the single highest and single lowest scores escape—all middle players take a strike!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "booray-bourre", familyId = familyId, displayName = "Booray (Bourré)",
            summary = "Louisiana Cajun 5-card trick-taking & Play-Chips draw classic where staying in and winning ZERO tricks gets you 'Boorayed'—forcing you to match the entire pot!",
            minPlayers = 2, maxPlayers = 7, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-booray", familyId, "booray-bourre", "Booray (Bourré)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustHeadTrick" to "true", "cardsPerSeat" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Betting / Vying"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("napoleon-nap", "euchre", "five-card-draw")),
            quickRules = QuickRules("Ante, decide whether to Fold or Stay & Draw back to 5 cards, then win the most tricks to sweep the pot—and NEVER take 0 tricks!", "Must follow suit, MUST beat the highest card played if able, and must trump when void; with three tricks that cannot be lost, you must lead your highest trump!", "Most tricks takes the Play-Chips pot; any active player taking 0 tricks is 'Boorayed' and must match the entire pot for the next Deal!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "forty-five", familyId = familyId, displayName = "Forty-Five (45s / Irish Trump)",
            summary = "Ireland & Atlantic Canada's legendary 5-card trick-taker where 5 of Trumps, Jack of Trumps, and the Ace of Hearts sit atop an inverted red/black rank ladder!",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-forty-five", familyId, "forty-five", "Forty-Five (45s / Irish Trump)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "robTheTrump" to "true", "cardsPerSeat" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("spoil-five", "euchre", "pitch-setback")),
            quickRules = QuickRules("Reach 45 points first by winning 3–4 tricks (+5 pts) or sweeping all 5 tricks (+10 pts) while mastering the 'Five-Jack-Ace of Hearts' trump ladder!", "Holder of the Ace of Trumps may 'Rob' the face-up trump card! Top 3 trumps (5, J, A♥) may legally renege when a lower trump is led!", "3–4 tricks = +5 pts, 5 tricks = +10 pts (plus optional +5 for Highest Trump); first side to 45 wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "spoil-five", familyId = familyId, displayName = "Spoil Five",
            summary = "Ireland's 17th-century national trick-taking classic where 3 tricks wins the pot, risking all 5 ('Jink') pays bonus chips—or nobody takes 3 and the Deal is Spoiled!",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-spoil-five", familyId, "spoil-five", "Spoil Five", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "robTheTrump" to "true", "cardsPerSeat" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Betting / Vying"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("forty-five", "napoleon-nap", "booray-bourre")),
            quickRules = QuickRules("Take 3 of the 5 tricks to claim the Play-Chips pot—or gamble on taking all 5 ('Jink') while opponents try to 'Spoil' the Deal!", "5 of Trumps > J of Trumps > A♥ > A of Trumps; red pip cards rank high (10→2) while black pip cards rank low (2→10)!", "3 tricks takes the pot; declaring Jink and sweeping 5 wins pot + 1 chip per rival (failing rolls the pot over!)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "cinch-double-pedro", familyId = familyId, displayName = "Cinch (High Five / Double Pedro)",
            summary = "19th-century America's grand 9-card All Fours partnership classic bidding up to 14 points with Right & Left Pedros (5s worth 5 pts each!) and discard-to-6 replenishment!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-cinch", familyId, "cinch-double-pedro", "Cinch (High Five / Double Pedro)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "cardsPerSeat" to "9")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("pitch-setback", "all-fours", "euchre")),
            quickRules = QuickRules("Win the single-round auction (up to 14 pts), discard non-trumps to draw back to 6 cards, protect both 5-point Pedros, and reach 51 first!", "14 points in play: High (1), Low (1), Jack (1), 10 of Trumps (1), Right Pedro 5 of Trump (5), and Left Pedro off-color 5 (5)!", "If bidders make their bid, the higher-scoring side nets the difference; if set, defenders score 14 + shortfall!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "california-jack", familyId = familyId, displayName = "California Jack",
            summary = "Gold-Rush 2-player All Fours classic where the entire 40-card Stock sits FACE UP—turning every trick into a duel to win (or lose!) the visible top card!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-california-jack", familyId, "california-jack", "California Jack", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "faceUpStock" to "true", "cardsPerSeat" to "6")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("shasta-sam", "all-fours", "german-whist")),
            quickRules = QuickRules("Score 10 points first across High, Low, Jack, and Game by timing when to WIN a visible Stock treasure—and when to DUCK a weak card!", "Deal 6 cards each and flip the entire remaining 40-card Stock FACE UP (top suit is Trump!); trick winner takes the visible card, loser takes the next!", "1 pt each for High trump, Low trump, Jack of trump, and Game (10=10, A=4, K=3, Q=2, J=1); first to 10 wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "shasta-sam", familyId = familyId, displayName = "Shasta Sam",
            summary = "California Jack's suspenseful blind-stock twin: 2-player All Fours where the Stock stays FACE DOWN so every replenishment draw is a thrilling unknown!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-shasta-sam", familyId, "shasta-sam", "Shasta Sam", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "faceUpStock" to "false", "cardsPerSeat" to "6")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("california-jack", "all-fours", "sixty-six")),
            quickRules = QuickRules("First to 10 points wins in this fast 2-player All Fours draw-and-trick duel with a face-down Stock!", "Deal 6 cards each and turn 1 card for Trump; after each trick, winner draws the top face-down Stock card first, then loser draws!", "Score High (A of trump), Low (2 of trump), Jack of trump, and Game (10=10, A=4, K=3, Q=2, J=1) to 10 points!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "pepper-bid-euchre", familyId = familyId, displayName = "Pepper (Bid Euchre)",
            summary = "Midwest America's turbo-charged 24-card partnership Bid Euchre featuring 6-card hands, No-Trump bids, and bold 'Little Pepper' & 'Big Pepper' sweep calls!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-pepper", familyId, "pepper-bid-euchre", "Pepper (Bid Euchre)", DeckSystemIds.STRIPPED_24, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "bowersEnabled" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("euchre", "five-hundred", "pitch-setback")),
            quickRules = QuickRules("Outbid opponents (1–5, Little Pepper, or Big Pepper) using all 24 Euchre cards, call Trump or No-Trump, and reach 42 points first!", "All 24 cards (9–A) dealt (6 each!); Right & Left Bowers top the trump suit unless No-Trump is called!", "A made bid scores the bid itself (Little Pepper 7, Big Pepper 14) and a missed one loses as much. Against bids of 1 to 5 the defenders score 1 point for every trick they take."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "spades-with-jokers", familyId = familyId, displayName = "Spades with Jokers (Joker-Joker-Deuce-Deuce)",
            summary = "America's beloved tournament & house-party Spades configuration where Big Joker, Little Joker, 2♦, and 2♠ sit above the Ace of Spades!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-spades-jokers", familyId, "spades-with-jokers", "Spades with Jokers (Joker-Joker-Deuce-Deuce)", DeckSystemIds.FRENCH_54_JOKERS, houseRules = mapOf("trumpMode" to "FIXED", "fixedTrumpSuit" to "SPADES", "mustFollowSuit" to "true", "jokerJokerDeuceDeuce" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_54_JOKERS), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Wild Cards"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("spades", "bid-whist", "euchre")),
            quickRules = QuickRules("Bid your combined team books and reach 500 first while wielding the four supreme trumps: Big Joker > Little Joker > 2♦ > 2♠!", "Remove 2♣ and 2♥ so 52 cards (13 each) remain; Spades are always trump and cannot be led until broken!", "10 pts per bid book + 1 per bag (-100 at 10 bags); Big/Little Jokers count as top Spades!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "peep-nap", familyId = familyId, displayName = "Peep Nap",
            summary = "Classic British Napoleon with a tantalizing 1-card face-down Widow—pay 1 chip to secretly 'Peep' at it before deciding your bid!",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-peep-nap", familyId, "peep-nap", "Peep Nap", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "peepWidowSize" to "1", "cardsPerSeat" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Betting / Vying"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("napoleon-nap", "sir-garnet", "booray-bourre")),
            quickRules = QuickRules("Pay 1 Play-Chip to secretly peek at the 1-card Widow, outbid rivals (2–5 or Nap!), swap the Widow into your Hand, and sweep the Pool!", "Highest bidder claims the Widow, discards 1 card, and leads a card of their chosen Trump suit on Trick 1!", "Making bid collects from every opponent; making Nap (all 5 tricks) wins the entire accumulated Pool (failing Nap doubles the Pool!)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sir-garnet", familyId = familyId, displayName = "Sir Garnet (Widow Napoleon)",
            summary = "Victorian Britain's high-stakes Napoleon variant featuring a full 5-card Extra Hand—pick it up to build a monster 5-card Hand, but you MUST bid Nap at double penalty!",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-sir-garnet", familyId, "sir-garnet", "Sir Garnet (Widow Napoleon)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "extraHandSize" to "5", "cardsPerSeat" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding", "Trump Suit", "Betting / Vying"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("napoleon-nap", "peep-nap", "spoil-five")),
            quickRules = QuickRules("Either make a normal Nap bid OR grab the 5-card 'Sir Garnet' dummy hand, cherry-pick your best 5 of 10 cards, and sweep all 5 tricks!", "Claiming Sir Garnet obligates you to bid Nap (all 5 tricks) and lead Trump on Trick 1!", "Making Nap pays huge from every opponent; failing a Sir Garnet Nap costs DOUBLE the normal penalty to every player!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "linger-longer", familyId = familyId, displayName = "Linger Longer",
            summary = "Bicycle's clever reverse-shedding trick-taker where winning a trick lets you DRAW a card from the Stock—and the LAST player still holding cards wins!",
            minPlayers = 3, maxPlayers = 8, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-linger-longer", familyId, "linger-longer", "Linger Longer", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "winnerDrawsFromStock" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America", "Global"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("rolling-stone", "go-boom", "whist")),
            quickRules = QuickRules("Outlast every other player by winning tricks to replenish your Hand—running out of cards eliminates you!", "Deal N cards each (matching player count) and flash the dealer's last card as Trump; every trick winner draws 1 card from the Stock!", "The last player with cards wins the Deal and scores one point for each card still in hand."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "rolling-stone", familyId = familyId, displayName = "Rolling Stone (Enflé)",
            summary = "Classic European 32/40/48-card trick-shedding game where failing to follow suit forces you to PICK UP the entire trick into your Hand!",
            minPlayers = 4, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-rolling-stone", familyId, "rolling-stone", "Rolling Stone (Enflé)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "pickupTrickOnVoid" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Hand Management"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("linger-longer", "bhabhi-thulla", "go-boom")),
            quickRules = QuickRules("Empty your 8-card Hand first by attacking rivals' void suits—if someone can't follow suit, they absorb the whole trick!", "No trumps; if everyone follows suit, the trick is discarded and the highest card leads next. If a Seat is void, they pick up every played card and lead next!", "First player to shed their final card wins immediately!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "knockout-whist", familyId = familyId, displayName = "Knock-Out Whist (Scrounge / Trumps)",
            summary = "Britain & North America's punchy 7-to-1 diminishing-hand survival Whist—win at least 1 trick per Deal or get knocked out (with 1 heroic 'Dog's Life' save!)!",
            minPlayers = 2, maxPlayers = 7, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-knockout-whist", familyId, "knockout-whist", "Knock-Out Whist (Scrounge / Trumps)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "dogsLifeEnabled" to "true", "cardsPerSeat" to "7")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit"), CatalogFacets.SESSION_LENGTH to setOf("Short (10–20 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("whist", "oh-hell", "linger-longer")),
            quickRules = QuickRules("Survive escalating 7→6→5→4→3→2→1 card Deals by winning at least 1 trick every round—last survivor wins!", "Top trick-winner chooses Trump on subsequent Deals; first player eliminated receives a 1-card 'Dog's Life' comeback chance!", "Zero tricks eliminates you immediately once Dog's Life is spent; last player standing wins the Match!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "toepen", familyId = familyId, displayName = "Toepen (Dutch Last-Trick Bluff)",
            summary = "The Netherlands' electric 32-card 4-card bluffing classic where 10 > 9 > 8 > 7 > A > K > Q > J, ONLY the 4th trick matters, and any player can Knock to raise the stakes!",
            minPlayers = 3, maxPlayers = 8, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-toepen", familyId, "toepen", "Toepen (Dutch Last-Trick Bluff)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "cardsPerSeat" to "4", "tenHighJackLow" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bluffing", "Betting / Vying"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("konkian-ghana-spar", "cucumber-agurk", "klaverjas")),
            quickRules = QuickRules("Win the 4th and FINAL trick—or Knock ('Toepen!') to bluff everyone else into folding—while avoiding 15 penalty points!", "No trumps; suit order is 10 (high) > 9 > 8 > 7 > A > K > Q > J (low)! Any player may Knock before playing to increase the Deal's penalty by +1!", "Winner of Trick 4 takes 0 penalties; folders take the current stake; losers at Trick 4 take the full raised stake!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "buck-euchre", familyId = familyId, displayName = "Buck Euchre / Dirty Clubs",
            summary = "Every player for themselves in Euchre: stay in and win a trick, or drop out before the cards are played.",
            minPlayers = 3, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-buck-euchre", familyId, "buck-euchre", "Buck Euchre / Dirty Clubs", DeckSystemIds.STRIPPED_24, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "bowersEnabled" to "true", "dirtyClubsForcedStay" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24), CatalogFacets.REGION to setOf("North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Push-Your-Luck"), CatalogFacets.SESSION_LENGTH to setOf("Short (10–20 min)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("euchre", "pepper-bid-euchre", "booray-bourre")),
            quickRules = QuickRules("Reach 25 points first, or win all five tricks against at least one other player.", "Order up the turned card or name another suit. The others then stay in or drop out. Follow suit; the Jack of trumps and the other Jack of its colour are the highest trumps.", "Whoever plays scores a point a trick. The maker without three tricks, or anyone else without a single one, is bucked and loses 5."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "calypso", familyId = familyId, displayName = "Calypso (Trinidadian Personal-Trump Classic)",
            summary = "Trinidad & New England's dazzling 4-deck (208-card!) 2v2 masterpiece where EVERY player has their OWN personal trump suit and builds complete 13-card A–K Calypsos!",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-calypso", familyId, "calypso", "Calypso (Trinidadian Personal-Trump Classic)", DeckSystemIds.FRENCH_52, deckCopiesOverride = 4, houseRules = mapOf("trumpMode" to "FIXED", "mustFollowSuit" to "true", "personalTrumpPerSeat" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Latin America", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Extended (60+ min)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("contract-bridge", "canasta", "pinochle")),
            quickRules = QuickRules("Across 4 full 52-card Deals from a giant 208-card shoe, capture every card (2–A) of YOUR personal trump suit to complete escalating Calypso bonuses!", "Each seat owns 1 of the 4 suits as their PERSONAL trump (if multiple trumps clash, the FIRST-played highest trump wins—or the player's own trump beats off-suits!).", "1st Calypso = +500, 2nd = +750, 3rd = +1,000, 4th = +1,000, plus +20 per card in an unfinished Calypso and +10 for every other card you win!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "cucumber-agurk", familyId = familyId, displayName = "Cucumber / Agurk (Nordic Last-Trick Avoidance)",
            summary = "Denmark, Norway, Poland (Ogórek) & Finland's (Rassi) beloved 7-card avoidance game: beat or match the highest card played, OR dump your lowest card—just NEVER win Trick 7!",
            minPlayers = 2, maxPlayers = 7, recommendedPlayers = setOf(4, 5),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-cucumber", familyId, "cucumber-agurk", "Cucumber / Agurk (Nordic Last-Trick Avoidance)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "false", "avoidLastTrick" to "true", "cardsPerSeat" to "7")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe", "Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Hand Management"), CatalogFacets.SESSION_LENGTH to setOf("Short (10–20 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("toepen", "hearts", "knockout-whist")),
            quickRules = QuickRules("Stay under 21 penalty points by not winning the seventh and last trick. The first time you reach 21 you get a cucumber and a second chance, the second time you are out.", "Suits don't matter (2 low → A high)! On each trick either play a card ≥ the current highest card OR play your single LOWEST card; highest (or last tied) leads next!", "The winner of the last trick adds the rank of the winning card, 2 to 14. Anyone who matched that card takes the same number off. With 21 or more you drop back to the highest score still in play, once."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "reverse-hearts", familyId = familyId, displayName = "Reverse & Omnibus Hearts (Pagat Variant)",
            summary = "Pagat's celebrated twist on Hearts where Hearts (+1) and the Queen of Spades (+13) are POSITIVE treasures (plus optional Omnibus 10♦/J♦ bonus!)—until someone flips the Moon!",
            minPlayers = 3, maxPlayers = 6, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-reverse-hearts", familyId, "reverse-hearts", "Reverse & Omnibus Hearts (Pagat Variant)", DeckSystemIds.FRENCH_52, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "reverseHeartsPositive" to "true", "jackOfDiamondsBonus" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America", "Global"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Card Passing"), CatalogFacets.SESSION_LENGTH to setOf("Medium (20–30 min)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("hearts", "leekha-levant", "spades")),
            quickRules = QuickRules("Flip classic Hearts upside down: HUNT Hearts (+1 each), the Queen of Spades (+13), and optional J♦ (+10) to race to 100 points first!", "Pass 3 cards before Trick 1; lead 2♣, break Hearts, and battle to CAPTURE penalty cards instead of dodging them!", "Hearts = +1, Q♠ = +13, optional J♦ = +10; taking ZERO points shoots the 'Reverse Moon' for +26!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "polish-bezique", familyId = familyId, displayName = "Polish Bézique (Capture-to-Meld)",
            summary = "Sid Sackson's favorite Bézique twist from Card Games Around the World: you CANNOT meld from your hand—every Marriage, Bézique, and Sequence must be forged solely from cards CAPTURED in tricks!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-polish-bezique", familyId, "polish-bezique", "Polish Bézique (Capture-to-Meld)", DeckSystemIds.STRIPPED_32, deckCopiesOverride = 2, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "aceTenPointOrder" to "true", "cardsPerSeat" to "8", "meldFromCapturedTricksOnly" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Central/Eastern Europe", "Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Medium (20–30 min)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("bezique", "rubicon-bezique", "pinochle")),
            quickRules = QuickRules("Be first to 2,000 points by winning the cards you need for your melds.", "Play 2-deck Bézique (A-10-K-Q-J-9-8-7), leaving won tricks face-up; after winning a trick you may declare up to 2 melds using the 2 newly captured cards plus earlier captures—even after the Stock closes!", "Double Bézique = 500, Royal Sequence = 250, 4 Aces = 100, 4 Kings = 80, 4 Queens = 60, Bézique = 40, Brisques (A/10) = 10!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "rubicon-bezique", familyId = familyId, displayName = "Rubicon Bézique (4-Deck Churchill Classic)",
            summary = "Winston Churchill's legendary 128-card (4-deck!) Bézique duel featuring 9-card hands, 4,500-point Quadruple Bézique, Carte Blanche, and the ruthless 1,000-point Rubicon penalty!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-rubicon-bezique", familyId, "rubicon-bezique", "Rubicon Bézique (4-Deck Churchill Classic)", DeckSystemIds.STRIPPED_32, deckCopiesOverride = 4, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "aceTenPointOrder" to "true", "cardsPerSeat" to "9", "rubiconThreshold" to "1000")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Long (30–60 min)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("bezique", "polish-bezique", "pinochle")),
            quickRules = QuickRules("Win each single-Deal 4-deck duel by building colossal multi-Bézique & Sequence melds—and cross 1,000 points so you aren't 'Rubiconed'!", "Deal 9 cards each from four 32-card packs (128 cards); no trump is turned up—the FIRST Marriage declared sets Trump! Re-declare melds by swapping fresh cards!", "Bézique = 40 / 500 / 1,500 / 4,500 (Quadruple!), Carte Blanche = 50, Non-Trump Sequence = 150, Royal = 250; falling short of 1,000 adds BOTH scores + 1,000 to the winner!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "mate-capellen", familyId = familyId, displayName = "Mate (Capellen's 1915 Card Chess)",
            summary = "G. Capellen's 1915 perfect-information 2-player 'card chess' duel revived in Sid Sackson's A Gamut of Games: trap your opponent with a card they can match in NEITHER suit NOR rank!",
            minPlayers = 2, maxPlayers = 2, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-mate-capellen", familyId, "mate-capellen", "Mate (Capellen's 1915 Card Chess)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "followRankWhenVoid" to "true", "cardsPerSeat" to "10", "foreplacingEnabled" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Hand Management"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("german-whist", "gops-goofspiel", "piquet")),
            quickRules = QuickRules("Outscore your rival across 4 swapped-hand games by delivering 'Mate!'—leading a card they cannot answer in suit OR rank!", "20-card pack (A-10-K-Q-7; suits rank ♣ > ♠ > ♥ > ♦), 10 cards each; follow suit if able, else follow rank—higher card (or higher suit on rank match) leads next! Optional 'Foreplace' removes 1 card for multiplied stakes!", "Delivering Mate scores mating card value (A=11, 10=10, K=4, Q=3, 7=7) × moves (+1 or ×22 Overmate if Foreplaced!); surviving all 10 moves is a Draw!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        // Batch 12: Kalabrias & Ukrainian Traditional Classics
        PresetMetadata(
            id = "kalabrias", familyId = familyId, displayName = "Kalabrias (Clobyosh / Bela)",
            summary = "Central & Eastern Europe's celebrated Jack-Nine point-trick & melding masterpiece—also known as Klaberjass, Clobyosh, and Bela—with Trump Jass (20) & Menel (14), 20/50 runs, Bela K+Q, and 501 mid-hand claims!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-kalabrias", familyId, "kalabrias", "Kalabrias (Clobyosh / Bela)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true", "aceTenPointOrder" to "true", "cardsPerSeat" to "9", "targetScore" to "501")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Central/Eastern Europe", "Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding", "Bidding / Auctions"), CatalogFacets.SESSION_LENGTH to setOf("Medium (20–30 min)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("deberts-kharkiv", "klaverjas", "belote")),
            quickRules = QuickRules("Race to 501 points first by choosing Trump wisely, declaring the strongest 3- or 4-card sequences, and outscoring your opponent across 162 card points!", "Deal 6 cards each + 1 turned-up trump proposal; accept or bid another suit, deal 3 more (9 each; holder of Trump 7 may swap for the turn-up!), declare sequences before Trick 2, and follow suit with mandatory trumping & overtrumping!", "Trump Jass (J)=20, Menel (9)=14, A=11, 10=10, K=4, Q=3, plain J=2, Last Trick (Shtoch)=10; 3-card run=+20, 4-card=+50 (best holder only), Trump K+Q ('Bela')=+20! Maker must outscore rival or forfeit ALL points ('Bête')!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "deberts-kharkiv", familyId = familyId, displayName = "Deberts (Kharkiv / Odesa Klabor)",
            summary = "Ukraine's iconic city-club trick-and-meld duel—called Deberts in Kharkiv & Kyiv and Klabor in Odesa—with 32-card Jass/Menel trumps, Terz & Poltina runs, Bela, Posled (+10), and ruthless 'Bite' & 3-Bolt penalties!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-deberts-kharkiv", familyId, "deberts-kharkiv", "Deberts (Kharkiv / Odesa Klabor)", DeckSystemIds.STRIPPED_32, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "true", "mustTrumpWhenVoid" to "true", "mustOvertrump" to "true", "aceTenPointOrder" to "true", "cardsPerSeat" to "9", "targetScore" to "501")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_32), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Melding", "Bidding / Auctions"), CatalogFacets.SESSION_LENGTH to setOf("Medium (20–30 min)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("kalabrias", "belote", "klaverjas")),
            quickRules = QuickRules("Outsmart your table to 301, 501, or 1,001 points while dodging the dreaded Kharkiv 'Bite' (forfeiting the whole Deal!) and 3-Bolt (-100) penalty!", "Deal 6 cards + flipped trump proposal (2 rounds of calling, then deal to 9 in 2P or 8 in 4P); mandatory follow-suit, mandatory trump, and mandatory overtrumping—declare Terz (3-run, +20), Poltina/Bertz (4-run, +50), and Bela (Trump K+Q, +20)!", "162 card pts in all (J=20, 9=14 in trump; A=11, 10=10, K=4, Q=3, J=2, and 10 for Last Trick, 'Posled'); if the Trump caller fails to beat the defender's score, they take a 'Bite' (defender scores EVERY point!) and winning zero tricks marks a 'Bolt' (3 Bolts = -100)!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "bura-thirty-one", familyId = familyId, displayName = "Bura (Ukrainian 31-Point Multi-Card Ace-Ten)",
            summary = "High-wire 36-card Ukrainian & Eastern European 3-card trick-taker: lead 1, 2, or 3 cards of the same suit simultaneously, call instant-win 'Bura' (3 trumps), and claim 31+ captured points purely from memory!",
            minPlayers = 2, maxPlayers = 3, recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-bura-thirty-one", familyId, "bura-thirty-one", "Bura (Ukrainian 31-Point Multi-Card Ace-Ten)", DeckSystemIds.STRIPPED_36, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "aceTenPointOrder" to "true", "cardsPerSeat" to "3", "targetScore" to "31")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_36), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Memory", "Push-Your-Luck"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("kozel-ukrainian", "schnapsen", "briscola")),
            quickRules = QuickRules("Win the Deal instantly with 'Bura' (3 trumps), OR be first to mentally track and claim 31+ Ace-Ten points in your face-down trick pile!", "Hold 3 cards from a 36-card deck (6–A); lead 1, 2, or 3 cards of ONE suit at once! Opponents must beat EVERY led card (higher same-suit or trump) to win the trick—or discard equal cards face-down without peeking—then refill back to 3 from Stock!", "A=11, 10=10, K=4, Q=3, J=2 (120 pts total); calling 31+ accurately wins the Deal, while a premature miscount (≤30) hands a double penalty to your opponent!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "kozel-ukrainian", familyId = familyId, displayName = "Kozel (Ukrainian 4-Card Multi-Trick)",
            summary = "Beloved Ukrainian courtyard, train, and café 36-card Ace-Ten battle for 2–4 players (including 2v2 teams!): play 4-card multi-suit volleys, keep discards face-down, and avoid crossing 12 penalty marks as the 'Kozel'!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-kozel-ukrainian", familyId, "kozel-ukrainian", "Kozel (Ukrainian 4-Card Multi-Trick)", DeckSystemIds.STRIPPED_36, houseRules = mapOf("trumpMode" to "TURNED_UP", "mustFollowSuit" to "false", "aceTenPointOrder" to "true", "cardsPerSeat" to "4", "targetScore" to "61")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_36), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Trump Suit", "Hand Management"), CatalogFacets.SESSION_LENGTH to setOf("Short (10–20 min)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("bura-thirty-one", "durak", "briscola")),
            quickRules = QuickRules("Capture 61+ of the 120 Ace-Ten points each Deal (2v2 or solo) so your rivals accumulate 12 penalty marks first and become the 'Kozel'!", "Deal 4 cards each from a 36-card deck with 1 turned-up trump; lead 1 to 4 same-suit cards at once! Each player beats every card to claim the pile or dumps equal cards face-down, then refills back to 4 from the Talon!", "A=11, 10=10, K=4, Q=3, J=2 (120 pts total): losers with 31–59 pts take +2 marks, ≤30 pts take +4 marks, and zero tricks ('Eggs') takes +6 marks—first to 12 marks loses the Match!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "tysiacha-lviv", familyId = familyId, displayName = "Lviv Tysiacha (Galician 900-Barrel 1000)",
            summary = "Western Ukraine's celebrated Lviv ruleset for 3-player 24-card Tysiacha (1000): 3-card Prykup auction, mid-hand suit-switching Marriages (40–100), and Lviv's tense 900-point indefinite Barrel where marriages go silent!",
            minPlayers = 3, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tysiacha-lviv", familyId, "tysiacha-lviv", "Lviv Tysiacha (Galician 900-Barrel 1000)", DeckSystemIds.STRIPPED_24, houseRules = mapOf("trumpMode" to "NO_TRUMP", "mustFollowSuit" to "true", "aceTenPointOrder" to "true", "cardsPerSeat" to "7", "barrelThreshold" to "900", "targetScore" to "1000")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.STRIPPED_24), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Bidding / Auctions", "Trump Suit", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Long (30–60 min)"), CatalogFacets.COMPLEXITY to setOf("Complex"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("tysiac-1000", "preferans", "skat")),
            quickRules = QuickRules("Cross 1,000 points first by winning the 3-card Prykup auction, declaring trump-switching Marriages, and conquering Lviv's strict 900-point Barrel!", "24-card pack (9–A): deal 7 each + 3 face-down Prykup. Bid from 100 upward; winner absorbs the Prykup, gifts 1 card to each rival, and leads tricks—leading K or Q of a Marriage switches Trump live!", "A=11, 10=10, K=4, Q=3, J=2 (120 pts) + Marriages (♥=100, ♦=80, ♣=60, ♠=40). At 900+ ('On the Barrel'), players may stay indefinitely, CANNOT score Marriages, and must make 100+ raw card points to finish past 1,000!"),
            houseRuleSpecs = familyHouseRuleSpecs
        )
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
