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

enum class SheddingMode { MATCHING_SHEDDING, COMBO_CLIMBING, ATTACK_DEFEND_DURAK }

enum class ComboKind(val weight: Int) {
    SINGLE(1),
    PAIR(2),
    TRIPLE(3),
    STRAIGHT(4),
    CONSECUTIVE_PAIRS(4),
    FLUSH(5),
    FULL_HOUSE(6),
    FOUR_PLUS_ONE(7),
    STRAIGHT_FLUSH(8),
    BOMB_FOUR_OF_A_KIND(10),
    BOMB_JOKER_ROCKET(11)
}

data class ClimbingCombo(
    val kind: ComboKind,
    val cards: List<Card>,
    val primaryRankOrder: Int,
    val tiebreakerSuitOrder: Int = 0
)

data class MatchingSheddingState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val discardPile: List<Card>,
    val drawPile: List<Card>,
    val activeColorOrSuit: String,
    val activeSeatIndex: Int,
    val direction: Int = 1, // +1 clockwise, -1 counter-clockwise
    val pendingDrawPenalty: Int = 0,
    val lastCardCalledSeats: Set<Int> = emptySet(),
    val winnerSeat: Int? = null,
    val pendingTargetPickSeat: Int? = null
)

data class ClimbingDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val activeSeatIndex: Int,
    val lastPlay: ClimbingCombo? = null,
    val lastPlaySeat: Int? = null,
    val consecutivePasses: Int = 0,
    val revolutionActive: Boolean = false,
    val finishOrder: List<Int> = emptyList(),
    val mustIncludeStarterCard: Boolean = false,
    /** Suit of the 3 that must open the deal when [mustIncludeStarterCard] is set (3♦ in Big Two, 3♣ in Pusoy Dos). */
    val starterSuit: String = "DIAMONDS"
) {
    val isDealComplete: Boolean get() = finishOrder.size >= seatCount - 1
}

data class DurakBoutPair(val attack: Card, val defense: Card? = null)

data class DurakDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val trumpSuit: String,
    val hands: Map<Int, List<Card>>,
    val stock: List<Card>,
    val attackerSeat: Int,
    val defenderSeat: Int,
    val tableBouts: List<DurakBoutPair> = emptyList(),
    val loserSeat: Int? = null,
    val trumpCard: Card? = null,
    val discardPile: List<Card> = emptyList(),
    val finishOrder: List<Int> = emptyList(),
    val defendingPhase: Boolean = false
) {
    val activeSeatIndex: Int get() = if (defendingPhase) defenderSeat else attackerSeat
    val hasOpenBout: Boolean get() = tableBouts.any { it.defense == null }
    val isDealComplete: Boolean get() = loserSeat != null || (!hasOpenBout && hands.values.count { it.isNotEmpty() } <= 1 && stock.isEmpty())
    val winnerSeat: Int?
        get() = finishOrder.firstOrNull()
            ?: if (isDealComplete) hands.entries.firstOrNull { it.value.isEmpty() }?.key else null
}

/**
 * Parameterized Shedding & Climbing Family Engine.
 * Covers Matching Shedding (Crazy Eights, Color Shift 108, Whot!), Combo Climbing (Big Two, President/Daifugo,
 * Tien Len, Dou Dizhu, Four-Seasons Climbing), and Attack-Defend Beating (Durak).
 */
object SheddingClimbingEngine {
    const val FAMILY_ID = "shedding-climbing"

    // --- Matching Shedding (Crazy Eights / Mau-Mau / Color Shift 108 / Whot!) ---

    fun createMatchingDeal(
        ruleset: Ruleset,
        seatCount: Int,
        rng: Random = Random.Default,
        preShuffledCards: List<Card>? = null
    ): MatchingSheddingState {
        require(seatCount >= 1) { "seatCount must be >= 1" }
        // The Cards Dealt house rule stores 0 for the usual number.
        val handSize = ruleset.intRule("initialHandSize", 7).let { if (it == 0) 7 else it }
        require(handSize >= 1) { "initialHandSize must be >= 1" }
        val minRequired = seatCount * handSize + 1
        val deck = if (preShuffledCards != null) {
            require(preShuffledCards.size >= minRequired) {
                "Pre-shuffled deck (${preShuffledCards.size}) cannot supply $seatCount seats × $handSize cards + starter (need $minRequired)"
            }
            preShuffledCards.toMutableList()
        } else {
            val scaled = DeckScaler.buildScaledDeck(
                deckSystemId = ruleset.deckSystemId,
                seatCount = seatCount,
                cardsPerSeat = handSize,
                reserveCards = maxOf(10, seatCount * 2),
                explicitCopies = ruleset.deckCopiesOverride,
                customSuits = AdventurousHouseRules.parseCustomSuits(ruleset)
            )
            require(scaled.cards.size >= minRequired) {
                "Deck (${scaled.cards.size}) cannot supply $seatCount seats × $handSize cards + starter (need $minRequired)"
            }
            scaled.cards.shuffled(rng).toMutableList()
        }
        val hands = linkedMapOf<Int, MutableList<Card>>()
        for (s in 0 until seatCount) {
            hands[s] = deck.take(handSize).toMutableList()
            repeat(handSize) { deck.removeAt(0) }
        }
        val starterIdx = deck.indexOfFirst { it.suit != "WILD" && it.suit != "WILD_SYMBOL" }.coerceAtLeast(0)
        val starter = deck.removeAt(starterIdx)
        // Sampen: whoever holds the starter's exact twin moves first; otherwise seat 0 flips from stock.
        val opener = if (ruleset.boolRule("exactDuplicateMatch", false)) {
            sampenTwinHolder(hands, starter, seatCount - 1, 1, seatCount) ?: 0
        } else 0
        return MatchingSheddingState(
            ruleset = ruleset,
            seatCount = seatCount,
            hands = hands,
            discardPile = listOf(starter),
            drawPile = deck,
            activeColorOrSuit = starter.suit,
            activeSeatIndex = opener
        )
    }

    /** First seat after [fromSeat] (in [direction], wrapping to [fromSeat] itself last) holding the exact twin of [target]. */
    private fun sampenTwinHolder(hands: Map<Int, List<Card>>, target: Card, fromSeat: Int, direction: Int, seatCount: Int): Int? =
        (1..seatCount)
            .map { (fromSeat + it * direction).mod(seatCount) }
            .firstOrNull { s -> hands[s].orEmpty().any { it.suit == target.suit && it.rank == target.rank } }

    fun isWildMatchingCard(card: Card, ruleset: Ruleset): Boolean {
        if (card.suit == "WILD" || card.suit == "WILD_SYMBOL" ||
            card.attr("action") in setOf("WILD", "WILD_DRAW_4", "WILD_SYMBOL") ||
            card.attr("wild") == "true"
        ) return true
        if (card.deckSystemId == DeckSystemIds.FOUR_COLOR_ACTION_108 ||
            card.deckSystemId == DeckSystemIds.FIVE_SYMBOL_54
        ) return false
        if (ruleset.boolRule("exactDuplicateMatch", false)) return false
        val wildRank = ruleset.intRule("wildRank", 8)
        return card.rank == wildRank
    }

    fun drawPenaltyValue(card: Card, ruleset: Ruleset): Int = when (card.attr("action")) {
        "DRAW_2", "PICK_TWO" -> 2
        "PICK_THREE" -> 3
        "WILD_DRAW_4" -> 4
        else -> if (card.deckSystemId != DeckSystemIds.FOUR_COLOR_ACTION_108 &&
            card.deckSystemId != DeckSystemIds.FIVE_SYMBOL_54
        ) {
            when {
                card.rank == 2 && ruleset.boolRule("twosDrawTwo", true) -> 2
                card.rank == 7 && ruleset.boolRule("sevensDrawTwo", false) -> 2
                card.rank == 3 && ruleset.boolRule("threesDrawThree", false) -> 3
                card.rank == 13 && card.suit == "SPADES" && ruleset.boolRule("kingOfSpadesDrawFour", false) -> 4
                card.suit == "JOKER" && ruleset.boolRule("jokersDrawFive", false) -> 5
                else -> 0
            }
        } else 0
    }

    fun legalMatchingPlays(state: MatchingSheddingState, seatIndex: Int): List<Card> {
        val hand = state.hands.getValue(seatIndex)
        val top = state.discardPile.last()
        if (state.ruleset.boolRule("exactDuplicateMatch", false)) {
            if (state.pendingTargetPickSeat == seatIndex) return hand
            return hand.filter { it.suit == top.suit && it.rank == top.rank }
        }
        if (state.pendingDrawPenalty > 0) {
            if (!state.ruleset.boolRule("stackDrawPenalties", true)) return emptyList()
            val topPen = drawPenaltyValue(top, state.ruleset)
            return hand.filter { drawPenaltyValue(it, state.ruleset) >= topPen && drawPenaltyValue(it, state.ruleset) > 0 }
        }
        return hand.filter { card ->
            isWildMatchingCard(card, state.ruleset) ||
                card.suit == state.activeColorOrSuit ||
                card.rank == top.rank
        }
    }

    fun canJumpIn(state: MatchingSheddingState, card: Card): Boolean {
        if (!state.ruleset.boolRule("jumpInEnabled", false)) return false
        // A pending draw penalty may only be answered by stacking when stacking is enabled.
        if (state.pendingDrawPenalty > 0 && !state.ruleset.boolRule("stackDrawPenalties", true)) return false
        val top = state.discardPile.last()
        return card.suit == top.suit && card.rank == top.rank && card.attr("action") == top.attr("action")
    }

    fun playMatchingCard(
        state: MatchingSheddingState,
        seatIndex: Int,
        card: Card,
        chosenWildSuitOrColor: String? = null,
        swapTargetSeat: Int? = null,
        isJumpIn: Boolean = false
    ): MatchingSheddingState {
        require(state.winnerSeat == null) { "Deal already won" }
        val hand = state.hands.getValue(seatIndex)
        require(card in hand) { "Card ${card.code} not in Seat $seatIndex hand" }
        if (isJumpIn) {
            require(canJumpIn(state, card)) { "Card ${card.code} cannot Jump-In on ${state.discardPile.last().code}" }
        } else {
            require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
            require(card in legalMatchingPlays(state, seatIndex)) { "Illegal play ${card.code}" }
        }

        val hands = state.hands.toMutableMap()
        val remaining = hand - card
        hands[seatIndex] = remaining

        // Sampen exact-duplicate match: after slamming the exact twin, same player chooses any next target card
        if (state.ruleset.boolRule("exactDuplicateMatch", false)) {
            val discard = state.discardPile + card
            val winner = if (remaining.isEmpty()) seatIndex else null
            val enteringTargetPick = winner == null && state.pendingTargetPickSeat != seatIndex
            val nextSeat = when {
                winner != null -> winner
                enteringTargetPick -> seatIndex
                // A new target was placed: its twin holder moves next; if nobody holds it, the next seat flips from stock.
                else -> sampenTwinHolder(hands, card, seatIndex, state.direction, state.seatCount)
                    ?: (seatIndex + state.direction).mod(state.seatCount)
            }
            return state.copy(
                hands = hands,
                discardPile = discard,
                activeColorOrSuit = card.suit,
                activeSeatIndex = nextSeat,
                pendingTargetPickSeat = if (enteringTargetPick) seatIndex else null,
                winnerSeat = winner
            )
        }

        // House Rule: 7-Swap-Hands & 0-Rotate-All-Hands
        if (remaining.isNotEmpty()) {
            if (state.ruleset.boolRule("sevenSwapHands", false) && card.rank == 7 && swapTargetSeat != null && swapTargetSeat != seatIndex) {
                val targetHand = hands.getValue(swapTargetSeat)
                hands[swapTargetSeat] = remaining
                hands[seatIndex] = targetHand
            } else if (state.ruleset.boolRule("zeroRotateHands", false) && card.rank == 0) {
                val snapshot = (0 until state.seatCount).associateWith { hands.getValue(it) }
                for (s in 0 until state.seatCount) {
                    val dest = (s + state.direction).mod(state.seatCount)
                    hands[dest] = snapshot.getValue(s)
                }
            }
        }

        var drawPile = state.drawPile.toMutableList()
        var discard = (state.discardPile + card).toMutableList()
        // Whot! General Market (rank 14): every other player draws 1 card
        if (card.attr("action") == "GENERAL_MARKET" && remaining.isNotEmpty()) {
            for (other in 0 until state.seatCount) {
                if (other == seatIndex) continue
                if (drawPile.isEmpty() && discard.size > 1) {
                    val topCard = discard.removeAt(discard.size - 1)
                    val seed = discard.fold(13L) { acc, c -> acc * 31L + c.id }
                    drawPile.addAll(discard.shuffled(Random(seed)))
                    discard = mutableListOf(topCard)
                }
                if (drawPile.isNotEmpty()) {
                    hands[other] = hands.getValue(other) + drawPile.removeAt(0)
                }
            }
        }

        val winner = if (hands.getValue(seatIndex).isEmpty()) seatIndex else null
        var dir = state.direction
        var step = 1
        val penalty = state.pendingDrawPenalty + drawPenaltyValue(card, state.ruleset)

        when (card.attr("action")) {
            "SKIP", "SUSPENSION" -> step = 2
            "HOLD_ON" -> step = 0 // Player goes again
            "REVERSE" -> if (state.seatCount == 2) step = 2 else dir = -dir
        }
        if (card.deckSystemId != DeckSystemIds.FOUR_COLOR_ACTION_108 && card.deckSystemId != DeckSystemIds.FIVE_SYMBOL_54) {
            if (card.rank == 4 && state.ruleset.boolRule("foursSkipTurn", false)) step = 2
            if (card.rank == 8 && state.ruleset.boolRule("eightsSkip", false)) step = 2
            if (card.rank == 8 && state.ruleset.boolRule("eightsPlayAgain", false)) step = 0
            if (card.rank == 9 && state.ruleset.boolRule("ninesSkip", false)) step = 2
            if (card.rank == 10 && state.ruleset.boolRule("tensReverse", false)) {
                if (state.seatCount == 2) step = 2 else dir = -dir
            }
            if (card.rank == 11 && state.ruleset.boolRule("jacksSkip", false)) step = 2
            if (card.rank == 12 && state.ruleset.boolRule("queensReverse", false)) {
                if (state.seatCount == 2) step = 2 else dir = -dir
            }
            if (card.rank == 13 && state.ruleset.boolRule("kingPlaysAgain", false)) step = 0
            // Latin decks (Hez2) encode the Ace as rank 1; French decks use 14.
            val isAce = card.rank == 14 ||
                (card.rank == 1 && card.deckSystemId in setOf(DeckSystemIds.LATIN_40, DeckSystemIds.LATIN_48))
            if (isAce && state.ruleset.boolRule("acesSkip", false)) step = 2
            if (card.rank == 14 && state.ruleset.boolRule("acesReverse", false)) {
                if (state.seatCount == 2) step = 2 else dir = -dir
            }
        }

        val nextSuit = if (isWildMatchingCard(card, state.ruleset)) {
            chosenWildSuitOrColor ?: state.activeColorOrSuit
        } else {
            card.suit
        }

        val nextSeat = (seatIndex + dir * step).mod(state.seatCount)
        return state.copy(
            hands = hands,
            discardPile = discard,
            drawPile = drawPile,
            activeColorOrSuit = nextSuit,
            activeSeatIndex = nextSeat,
            direction = dir,
            pendingDrawPenalty = penalty,
            pendingTargetPickSeat = null,
            winnerSeat = winner
        )
    }

    fun drawOrAcceptPenalty(state: MatchingSheddingState, seatIndex: Int): MatchingSheddingState {
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        val repeatDraw = state.pendingDrawPenalty == 0 && (
            state.ruleset.presetId in setOf("go-boom", "page-one") ||
                state.ruleset.boolRule("drawUntilPlayable", false)
            )
        var drawPile = state.drawPile.toMutableList()
        var discard = state.discardPile.toMutableList()

        fun drawOneFromStock(): Card? {
            if (drawPile.isEmpty() && discard.size > 1) {
                val top = discard.removeAt(discard.size - 1)
                val seed = discard.fold(19L) { acc, c -> acc * 31L + c.id } + seatIndex
                drawPile.addAll(discard.shuffled(Random(seed)))
                discard = mutableListOf(top)
            }
            return if (drawPile.isNotEmpty()) drawPile.removeAt(0) else null
        }

        // Sampen (exactDuplicateMatch): if another seat holds the exact twin, pass turn to them;
        // otherwise flip a fresh card from Stock onto the discard pile as the new target!
        if (state.ruleset.boolRule("exactDuplicateMatch", false)) {
            require(state.pendingTargetPickSeat != seatIndex) {
                "Seat $seatIndex must pick the next target card before drawing"
            }
            val top = discard.last()
            val holder = (1..state.seatCount)
                .map { (seatIndex + it * state.direction).mod(state.seatCount) }
                .firstOrNull { s -> state.hands[s].orEmpty().any { it.suit == top.suit && it.rank == top.rank } }
            if (holder != null && holder != seatIndex) {
                return state.copy(activeSeatIndex = holder, pendingTargetPickSeat = null)
            }
            require(holder == null) {
                "Seat $seatIndex holds the twin of ${top.code} and must match it instead of flipping"
            }
            // Sampen does not reshuffle dead matched pairs back into Stock; once Stock runs dry, fewest cards wins.
            val flipped = if (drawPile.isNotEmpty()) drawPile.removeAt(0) else null
            if (flipped != null) {
                discard.add(flipped)
                val nextHolder = (0 until state.seatCount)
                    .map { (seatIndex + (it + 1) * state.direction).mod(state.seatCount) }
                    .firstOrNull { s -> state.hands[s].orEmpty().any { it.suit == flipped.suit && it.rank == flipped.rank } }
                    ?: (seatIndex + state.direction).mod(state.seatCount)
                return state.copy(
                    drawPile = drawPile,
                    discardPile = discard,
                    activeColorOrSuit = flipped.suit,
                    activeSeatIndex = nextHolder,
                    pendingTargetPickSeat = null
                )
            }
            // No cards left to flip and no exact twin in any hand -> fewest cards wins
            val winner = state.hands.minByOrNull { it.value.size }?.key ?: seatIndex
            return state.copy(winnerSeat = winner, pendingTargetPickSeat = null)
        }

        if (repeatDraw) {
            val currentHand = state.hands.getValue(seatIndex).toMutableList()
            var candidateState = state
            while (true) {
                val card = drawOneFromStock() ?: break
                currentHand += card
                candidateState = state.copy(
                    hands = state.hands + (seatIndex to currentHand.toList()),
                    drawPile = drawPile.toList(),
                    discardPile = discard.toList(),
                    pendingDrawPenalty = 0
                )
                if (legalMatchingPlays(candidateState, seatIndex).isNotEmpty()) {
                    // Stay on the same seat so the newly drawn playable card can be played this turn
                    return candidateState.copy(activeSeatIndex = seatIndex)
                }
            }
            val nextSeat = (seatIndex + state.direction).mod(state.seatCount)
            return state.copy(
                hands = state.hands + (seatIndex to currentHand.toList()),
                drawPile = drawPile,
                discardPile = discard,
                pendingDrawPenalty = 0,
                activeSeatIndex = nextSeat
            )
        }

        val drawCount = if (state.pendingDrawPenalty > 0) state.pendingDrawPenalty else 1
        val drawn = mutableListOf<Card>()
        repeat(drawCount) {
            drawOneFromStock()?.let { drawn += it }
        }
        val updatedHands = state.hands + (seatIndex to (state.hands.getValue(seatIndex) + drawn))
        val nextSeat = (seatIndex + state.direction).mod(state.seatCount)
        return state.copy(
            hands = updatedHands,
            drawPile = drawPile,
            discardPile = discard,
            pendingDrawPenalty = 0,
            activeSeatIndex = nextSeat
        )
    }

    // --- Combo Climbing (Big Two, President/Daifugo, Tien Len, Dou Dizhu, Four-Seasons Climbing) ---

    fun climbingRankOrder(card: Card, ruleset: Ruleset, revolution: Boolean): Int {
        val twoHigh = ruleset.boolRule("twoIsHighest", true)
        val raw = when {
            card.suit == "JOKER" && card.attr("color") == "RED" -> 17
            card.suit == "JOKER" -> 16
            card.suit == "SPECIAL" -> card.rank
            twoHigh && card.rank == 2 -> 15
            else -> card.rank
        }
        val inverted = revolution xor ruleset.boolRule("reverseRankOrder", false)
        return if (inverted && raw in 2..15) 17 - raw else raw
    }

    fun climbingSuitOrder(card: Card, ruleset: Ruleset): Int {
        val order = ruleset.stringRule("suitTiebreakerOrder", "SPADES_HIGH")
        return when (order) {
            "HEARTS_HIGH" -> when (card.suit) { "HEARTS" -> 4; "DIAMONDS" -> 3; "CLUBS" -> 2; else -> 1 } // Tien Len
            "DIAMONDS_HIGH" -> when (card.suit) { "DIAMONDS" -> 4; "HEARTS" -> 3; "SPADES" -> 2; else -> 1 } // Pusoy Dos (♣ < ♠ < ♥ < ♦)
            else -> when (card.suit) { "SPADES" -> 4; "HEARTS" -> 3; "CLUBS" -> 2; else -> 1 } // Big Two
        }
    }

    fun classifyCombo(cards: List<Card>, ruleset: Ruleset, revolution: Boolean): ClimbingCombo? {
        if (cards.isEmpty()) return null
        val sorted = cards.sortedWith(
            compareBy<Card> { climbingRankOrder(it, ruleset, revolution) }
                .thenBy { climbingSuitOrder(it, ruleset) }
        )
        val top = sorted.last()
        val topRank = climbingRankOrder(top, ruleset, revolution)
        val topSuit = climbingSuitOrder(top, ruleset)
        val minStraight = ruleset.intRule("minStraightLength", 5)

        fun isStraightCards(): Boolean {
            val ranks = cards.map { it.rank }.sorted()
            return ranks.size >= minStraight &&
                ranks.toSet().size == ranks.size &&
                ranks.none { it == 2 || it >= 15 } &&
                ranks.last() - ranks.first() == ranks.size - 1
        }

        return when (cards.size) {
            1 -> ClimbingCombo(ComboKind.SINGLE, sorted, topRank, topSuit)
            2 -> {
                // The two-Joker Rocket is a Dou Dizhu bomb; Guan Dan has no two-Joker bomb.
                if (cards.all { it.suit == "JOKER" } && ruleset.presetId != "guan-dan") {
                    ClimbingCombo(ComboKind.BOMB_JOKER_ROCKET, sorted, 999, 9)
                } else if (cards[0].rank == cards[1].rank) {
                    ClimbingCombo(ComboKind.PAIR, sorted, topRank, topSuit)
                } else null
            }
            3 -> when {
                cards.map { it.rank }.toSet().size == 1 -> ClimbingCombo(ComboKind.TRIPLE, sorted, topRank, topSuit)
                isStraightCards() -> ClimbingCombo(ComboKind.STRAIGHT, sorted, topRank, topSuit)
                else -> null
            }
            4 -> when {
                cards.map { it.rank }.toSet().size == 1 -> ClimbingCombo(ComboKind.BOMB_FOUR_OF_A_KIND, sorted, topRank, topSuit)
                isStraightCards() -> ClimbingCombo(ComboKind.STRAIGHT, sorted, topRank, topSuit)
                else -> null
            }
            else -> {
                val counts = cards.groupingBy { it.rank }.eachCount()
                val sameSuit = cards.size == 5 && cards.map { it.suit }.toSet().size == 1
                val isConsecutive = isStraightCards()
                when {
                    cards.size == 5 && sameSuit && isConsecutive ->
                        ClimbingCombo(ComboKind.STRAIGHT_FLUSH, sorted, topRank, topSuit)
                    cards.size == 5 && counts.values.sorted() == listOf(1, 4) -> {
                        val quadRank = counts.entries.first { it.value == 4 }.key
                        val quadCard = sorted.last { it.rank == quadRank }
                        ClimbingCombo(ComboKind.FOUR_PLUS_ONE, sorted, climbingRankOrder(quadCard, ruleset, revolution), climbingSuitOrder(quadCard, ruleset))
                    }
                    cards.size == 5 && counts.values.sorted() == listOf(2, 3) -> {
                        val tripleRank = counts.entries.first { it.value == 3 }.key
                        val tripleCard = sorted.last { it.rank == tripleRank }
                        ClimbingCombo(ComboKind.FULL_HOUSE, sorted, climbingRankOrder(tripleCard, ruleset, revolution), climbingSuitOrder(tripleCard, ruleset))
                    }
                    cards.size == 5 && sameSuit ->
                        ClimbingCombo(ComboKind.FLUSH, sorted, topRank, topSuit)
                    ruleset.presetId == "guan-dan" && guanDanTubeTopRank(cards) != null ->
                        ClimbingCombo(ComboKind.CONSECUTIVE_PAIRS, sorted, guanDanTubeTopRank(cards)!!, topSuit)
                    isConsecutive ->
                        ClimbingCombo(ComboKind.STRAIGHT, sorted, topRank, topSuit)
                    else -> null
                }
            }
        }
    }

    /**
     * Guan Dan "tube": three pairs of consecutive ranks (e.g. 5-5-6-6-7-7; Ace may also play low as A-A-2-2-3-3).
     * Returns the top rank of the run (3 for an Ace-low tube), or null when [cards] is not a tube.
     */
    private fun guanDanTubeTopRank(cards: List<Card>): Int? {
        if (cards.size != 6 || cards.any { it.suit == "JOKER" }) return null
        val counts = cards.groupingBy { it.rank }.eachCount()
        if (counts.size != 3 || counts.values.any { it != 2 }) return null
        fun consecutive(ranks: List<Int>) = ranks.zipWithNext().all { (a, b) -> b == a + 1 }
        val high = counts.keys.sorted()
        if (consecutive(high)) return high.last()
        val aceLow = counts.keys.map { if (it == 14) 1 else it }.sorted()
        return if (consecutive(aceLow)) aceLow.last() else null
    }

    fun canBeatClimbingPlay(candidate: ClimbingCombo, previous: ClimbingCombo?, ruleset: Ruleset): Boolean {
        if (previous == null) return true
        if (candidate.kind == ComboKind.BOMB_JOKER_ROCKET) return true
        // Daifugō: a lone 3♠ is the only card that beats a lone Joker.
        if (candidate.kind == ComboKind.SINGLE && previous.kind == ComboKind.SINGLE &&
            previous.cards.single().suit == "JOKER" && ruleset.boolRule("threeSpadesBeatsJoker", false)
        ) {
            val c = candidate.cards.single()
            return c.suit == "SPADES" && c.rank == 3
        }
        if (candidate.kind == ComboKind.BOMB_FOUR_OF_A_KIND && previous.kind.weight < ComboKind.BOMB_FOUR_OF_A_KIND.weight) {
            return ruleset.boolRule("fourOfAKindIsBomb", false)
        }
        // Straight-flush bombs (Capsa Banting, Guan Dan) beat any smaller-size, non-bomb play.
        if (candidate.kind == ComboKind.STRAIGHT_FLUSH && previous.cards.size < 5 &&
            previous.kind.weight < ComboKind.BOMB_FOUR_OF_A_KIND.weight
        ) {
            return ruleset.boolRule("straightFlushIsBomb", false)
        }
        // In 5-card climbing (Big Two), higher 5-card hand categories beat lower 5-card categories
        val fiveCardKinds = setOf(
            ComboKind.STRAIGHT, ComboKind.FLUSH, ComboKind.FULL_HOUSE,
            ComboKind.FOUR_PLUS_ONE, ComboKind.STRAIGHT_FLUSH
        )
        if (candidate.cards.size == 5 && previous.cards.size == 5 &&
            candidate.kind in fiveCardKinds && previous.kind in fiveCardKinds &&
            candidate.kind != previous.kind
        ) {
            return candidate.kind.weight > previous.kind.weight
        }
        if (candidate.kind != previous.kind || candidate.cards.size != previous.cards.size) return false
        if (candidate.primaryRankOrder != previous.primaryRankOrder) {
            return candidate.primaryRankOrder > previous.primaryRankOrder
        }
        return ruleset.boolRule("useSuitTiebreaker", true) && candidate.tiebreakerSuitOrder > previous.tiebreakerSuitOrder
    }

    /**
     * All [size]-card subsets of a same-rank group, cheapest first. The group is
     * already sorted by suit strength, so the lowest-suit subset is tried first,
     * but higher-suit subsets are still considered when it cannot beat the table.
     */
    private fun sameRankSubsets(group: List<Card>, size: Int): List<List<Card>> {
        val result = mutableListOf<List<Card>>()
        fun walk(start: Int, acc: List<Card>) {
            if (acc.size == size) { result += acc; return }
            for (i in start until group.size) walk(i + 1, acc + group[i])
        }
        walk(0, emptyList())
        return result
    }

    fun findFirstLegalClimbingResponse(state: ClimbingDealState, seatIndex: Int): List<Card>? {
        val prev = state.lastPlay ?: return state.hands[seatIndex].orEmpty().firstOrNull()?.let { listOf(it) }
        val hand = state.hands[seatIndex].orEmpty().sortedWith(
            compareBy<Card> { climbingRankOrder(it, state.ruleset, state.revolutionActive) }
                .thenBy { climbingSuitOrder(it, state.ruleset) }
        )
        if (hand.isEmpty()) return null
        val ruleset = state.ruleset
        val rev = state.revolutionActive
        // 1. Same-size matching combo (cheapest beating play first)
        when (prev.kind) {
            ComboKind.SINGLE -> hand.firstOrNull { c ->
                classifyCombo(listOf(c), ruleset, rev)?.let { canBeatClimbingPlay(it, prev, ruleset) } == true
            }?.let { return listOf(it) }
            ComboKind.PAIR -> hand.groupBy { it.rank }.values
                .filter { it.size >= 2 }
                .flatMap { sameRankSubsets(it, 2) }
                .firstOrNull { pair ->
                    classifyCombo(pair, ruleset, rev)?.let { canBeatClimbingPlay(it, prev, ruleset) } == true
                }?.let { return it }
            ComboKind.TRIPLE -> hand.groupBy { it.rank }.values
                .filter { it.size >= 3 }
                .flatMap { sameRankSubsets(it, 3) }
                .firstOrNull { tri ->
                    classifyCombo(tri, ruleset, rev)?.let { canBeatClimbingPlay(it, prev, ruleset) } == true
                }?.let { return it }
            ComboKind.STRAIGHT -> {
                val len = prev.cards.size
                val byRank = hand.filter { it.rank != 2 && it.rank < 15 }.groupBy { it.rank }
                val ranks = byRank.keys.sorted()
                for (i in 0..ranks.size - len) {
                    val slice = ranks.subList(i, i + len)
                    if (slice.last() - slice.first() == len - 1) {
                        val pick = slice.map { r -> byRank.getValue(r).maxBy { climbingSuitOrder(it, ruleset) } }
                        val combo = classifyCombo(pick, ruleset, rev)
                        if (combo != null && canBeatClimbingPlay(combo, prev, ruleset)) return pick
                    }
                }
            }
            ComboKind.CONSECUTIVE_PAIRS -> {
                val pairsByRank = hand.filter { it.suit != "JOKER" }.groupBy { it.rank }.filterValues { it.size >= 2 }
                for (low in 1..12) {
                    val ranks = (low..low + 2).map { if (it == 1) 14 else it }
                    if (ranks.all { it in pairsByRank }) {
                        val pick = ranks.flatMap { pairsByRank.getValue(it).take(2) }
                        val combo = classifyCombo(pick, ruleset, rev)
                        if (combo != null && canBeatClimbingPlay(combo, prev, ruleset)) return pick
                    }
                }
            }
            else -> Unit
        }
        // 1b. Structured five-card combination search (straight, flush, full house, four-plus-one,
        // straight flush). Constructs candidates directly by category instead of enumerating all
        // C(n, 5) subsets so large multi-pack hands (e.g. 78 cards) stay sub-millisecond.
        if (prev.cards.size == 5 && hand.size >= 5) {
            var best: ClimbingCombo? = null
            fun consider(pick: List<Card>) {
                val combo = classifyCombo(pick, ruleset, rev) ?: return
                if (combo.cards.size != 5 || !canBeatClimbingPlay(combo, prev, ruleset)) return
                val current = best
                if (current == null ||
                    compareValuesBy(combo, current, { it.kind.weight }, { it.primaryRankOrder }, { it.tiebreakerSuitOrder }) < 0
                ) {
                    best = combo
                }
            }

            // 1b-i. Five-card Straights (cheapest bottom 4 ranks + each distinct suit of top rank).
            val minStraight = ruleset.intRule("minStraightLength", 5)
            if (minStraight <= 5) {
                val straightByRank = hand.filter { it.rank != 2 && it.rank < 15 }.groupBy { it.rank }
                val sRanks = straightByRank.keys.sorted()
                for (i in 0..sRanks.size - 5) {
                    val slice = sRanks.subList(i, i + 5)
                    if (slice.last() - slice.first() == 4) {
                        val low4 = slice.subList(0, 4).map { r -> straightByRank.getValue(r).first() }
                        for (topCard in straightByRank.getValue(slice.last()).distinctBy { it.suit }) {
                            consider(low4 + topCard)
                        }
                    }
                }
            }

            // 1b-ii. Five-card Flushes & Straight Flushes (grouped by suit; hand is already sorted
            // ascending by climbingRankOrder, so s[0..3] + s[k] gives the cheapest flush for top s[k]).
            for ((_, allSuited) in hand.groupBy { it.suit }) {
                if (allSuited.size < 5) continue
                // With several packs a suit can hold repeated ranks. Four alike make the cheapest five a
                // four-plus-one, and three alike with a pair a full house, not the cheaper ordinary flush,
                // so also try the suit with at most three, then at most two, of each rank.
                fun capped(perRank: Int) = allSuited.groupBy { it.rank }.values.flatMap { it.take(perRank) }
                    .sortedBy { allSuited.indexOf(it) }
                for (suited in listOf(allSuited, capped(3), capped(2)).distinct()) {
                    if (suited.size < 5) continue
                    val base4 = suited.subList(0, 4)
                    for (k in 4 until suited.size) {
                        consider(base4 + suited[k])
                        // If base4 + suited[k] accidentally formed a straight flush and we have extra
                        // cards in this suit, also try swapping one base card to yield an ordinary flush.
                        if (k > 4) {
                            consider(listOf(suited[0], suited[1], suited[2], suited[4], suited[k]))
                        }
                    }
                }
                val suited = allSuited
                if (minStraight <= 5) {
                    val sfByRank = suited.filter { it.rank != 2 && it.rank < 15 }.groupBy { it.rank }
                    val sfRanks = sfByRank.keys.sorted()
                    for (i in 0..sfRanks.size - 5) {
                        val slice = sfRanks.subList(i, i + 5)
                        if (slice.last() - slice.first() == 4) {
                            consider(slice.map { r -> sfByRank.getValue(r).first() })
                        }
                    }
                }
            }

            // 1b-iii. Full Houses & Four-Plus-One (grouped by rank; for each triple/quad rank,
            // pairing the cheapest cards with each distinct top suit covers every tiebreaker).
            val byRank = hand.groupBy { it.rank }
            val pairsByRank = byRank.filterValues { it.size >= 2 }
            for ((tripleRank, tripleGrp) in byRank) {
                if (tripleGrp.size < 3) continue
                val cheapestPair = pairsByRank.entries.firstOrNull { it.key != tripleRank }?.value?.take(2)
                    ?: continue
                val seenSuits = HashSet<String>()
                for (topIdx in 2 until tripleGrp.size) {
                    val topCard = tripleGrp[topIdx]
                    if (seenSuits.add(topCard.suit)) {
                        consider(listOf(tripleGrp[0], tripleGrp[1], topCard) + cheapestPair)
                    }
                }
            }
            for ((quadRank, quadGrp) in byRank) {
                if (quadGrp.size < 4) continue
                val kicker = hand.firstOrNull { it.rank != quadRank } ?: continue
                val seenSuits = HashSet<String>()
                for (topIdx in 3 until quadGrp.size) {
                    val topCard = quadGrp[topIdx]
                    if (seenSuits.add(topCard.suit)) {
                        consider(listOf(quadGrp[0], quadGrp[1], quadGrp[2], topCard, kicker))
                    }
                }
            }

            best?.let { return it.cards }
        }
        // 1c. Straight-flush bomb against a smaller play: try each same-suit run of five ranks.
        if (prev.cards.size != 5 && ruleset.boolRule("straightFlushIsBomb", false)) {
            for ((_, suited) in hand.filter { it.suit != "JOKER" }.groupBy { it.suit }) {
                val byRank = suited.associateBy { it.rank }
                for (low in byRank.keys.sorted()) {
                    // A missing rank only rules out this window; a later low card can still start a run.
                    val run = (low until low + 5).mapNotNull { byRank[it] }
                    if (run.size < 5) continue
                    val combo = classifyCombo(run, ruleset, rev)
                    if (combo != null && canBeatClimbingPlay(combo, prev, ruleset)) return run
                }
            }
        }
        // 2. Four-of-a-kind bomb
        for ((_, grp) in hand.groupBy { it.rank }) {
            if (grp.size >= 4) {
                val quad = grp.take(4)
                val combo = classifyCombo(quad, ruleset, rev)
                if (combo != null && canBeatClimbingPlay(combo, prev, ruleset)) return quad
            }
        }
        // 3. Joker Rocket bomb
        val jokers = hand.filter { it.suit == "JOKER" }
        if (jokers.size >= 2) {
            val rocket = jokers.take(2)
            val combo = classifyCombo(rocket, ruleset, rev)
            if (combo != null && canBeatClimbingPlay(combo, prev, ruleset)) return rocket
        }
        return null
    }

    fun hasLegalClimbingResponse(state: ClimbingDealState, seatIndex: Int): Boolean =
        findFirstLegalClimbingResponse(state, seatIndex) != null

    fun playClimbingCombo(state: ClimbingDealState, seatIndex: Int, cards: List<Card>): ClimbingDealState {
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        require(cards.map { it.id }.toSet().size == cards.size) { "Duplicate card IDs in climbing play" }
        val hand = state.hands.getValue(seatIndex)
        require(cards.all { it in hand }) { "Cards not in hand" }
        if (state.mustIncludeStarterCard && state.lastPlay == null) {
            val starter = hand.firstOrNull { it.suit == state.starterSuit && it.rank == 3 }
            if (starter != null) {
                require(cards.any { it.id == starter.id }) { "Opening play must include the 3 of ${state.starterSuit}" }
            }
        }
        val combo = requireNotNull(classifyCombo(cards, state.ruleset, state.revolutionActive)) { "Invalid combo" }
        val comparablePrev = state.lastPlay?.let { classifyCombo(it.cards, state.ruleset, state.revolutionActive) ?: it }
        require(canBeatClimbingPlay(combo, comparablePrev, state.ruleset)) { "Combo does not beat previous play" }

        val newHand = hand - cards.toSet()
        val updatedHands = state.hands + (seatIndex to newHand)
        val updatedFinish = if (newHand.isEmpty() && seatIndex !in state.finishOrder) state.finishOrder + seatIndex else state.finishOrder
        val flippedRevolution = if (combo.kind == ComboKind.BOMB_FOUR_OF_A_KIND && state.ruleset.boolRule("revolutionEnabled", false)) {
            !state.revolutionActive
        } else {
            state.revolutionActive
        }
        val storedCombo = if (flippedRevolution != state.revolutionActive) {
            classifyCombo(cards, state.ruleset, flippedRevolution) ?: combo
        } else {
            combo
        }

        val nextSeat = nextActiveClimbingSeat(updatedHands, seatIndex, state.seatCount)
        // Daifugō Eight Stop: a play containing an 8 clears the trick immediately and the
        // same player leads again (or the next active seat leads if they just went out).
        if (state.ruleset.boolRule("eightStopsTrick", false) && cards.any { it.rank == 8 }) {
            return state.copy(
                hands = updatedHands,
                activeSeatIndex = if (newHand.isNotEmpty()) seatIndex else nextSeat,
                lastPlay = null,
                lastPlaySeat = null,
                consecutivePasses = 0,
                revolutionActive = flippedRevolution,
                finishOrder = updatedFinish,
                mustIncludeStarterCard = false
            )
        }
        return state.copy(
            hands = updatedHands,
            activeSeatIndex = nextSeat,
            lastPlay = storedCombo,
            lastPlaySeat = seatIndex,
            consecutivePasses = 0,
            revolutionActive = flippedRevolution,
            finishOrder = updatedFinish,
            mustIncludeStarterCard = false
        )
    }

    fun passClimbingTurn(state: ClimbingDealState, seatIndex: Int): ClimbingDealState {
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        require(state.lastPlay != null) { "Cannot pass when leading a fresh climbing trick" }
        if (state.ruleset.boolRule("mustBeatIfAble", false)) {
            require(!hasLegalClimbingResponse(state, seatIndex)) {
                "Must beat the active play when able"
            }
        }
        val activeCount = state.hands.values.count { it.isNotEmpty() }
        val lastPlaySeat = state.lastPlaySeat
        val lastSeatActive = lastPlaySeat != null && state.hands[lastPlaySeat].orEmpty().isNotEmpty()
        val requiredPasses = if (lastSeatActive) (activeCount - 1).coerceAtLeast(1) else activeCount.coerceAtLeast(1)
        val passes = state.consecutivePasses + 1
        val nextSeat = nextActiveClimbingSeat(state.hands, seatIndex, state.seatCount)
        return if (passes >= requiredPasses) {
            // Trick clears; lastPlaySeat (or next active if finished) leads fresh
            val leader = if (lastSeatActive) lastPlaySeat else nextSeat
            state.copy(activeSeatIndex = leader, lastPlay = null, lastPlaySeat = null, consecutivePasses = 0)
        } else {
            state.copy(activeSeatIndex = nextSeat, consecutivePasses = passes)
        }
    }

    private fun nextActiveClimbingSeat(hands: Map<Int, List<Card>>, current: Int, seatCount: Int): Int {
        for (offset in 1..seatCount) {
            val cand = (current + offset) % seatCount
            if (hands[cand].orEmpty().isNotEmpty()) return cand
        }
        return current
    }

    // --- Durak (Attack-Defend Beating, Stripped 36) ---

    fun canDurakBeat(attack: Card, defense: Card, trumpSuit: String): Boolean = when {
        defense.suit == attack.suit -> defense.rank > attack.rank
        defense.suit == trumpSuit && attack.suit != trumpSuit -> true
        else -> false
    }

    fun canDurakPassAttack(state: DurakDealState, card: Card): Boolean {
        if (!state.ruleset.boolRule("durakPassingEnabled", true)) return false
        val kyivMidBout = state.ruleset.boolRule("kyivMidBoutTransfer", false)
        if (!kyivMidBout && state.tableBouts.any { it.defense != null }) return false
        val openAttacks = state.tableBouts.filter { it.defense == null }
        if (openAttacks.isEmpty()) return false
        return if (kyivMidBout) {
            openAttacks.any { it.attack.rank == card.rank }
        } else {
            card.rank == openAttacks.first().attack.rank
        }
    }

    fun createDurakDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): DurakDealState {
        val handSize = ruleset.intRule("initialHandSize", 6).coerceAtLeast(1)
        val hands = linkedMapOf<Int, MutableList<Card>>()
        var cursor = 0
        for (s in 0 until seatCount) {
            val takeCount = minOf(handSize, shuffledCards.size - cursor)
            hands[s] = shuffledCards.subList(cursor, cursor + takeCount).toMutableList()
            cursor += takeCount
        }
        val remaining = shuffledCards.drop(cursor)
        val trumpCard = remaining.lastOrNull() ?: shuffledCards.last()
        val trumpSuit = trumpCard.suit
        // Player holding the lowest trump opens the first attack
        val opener = (0 until seatCount)
            .mapNotNull { s -> hands[s]?.filter { it.suit == trumpSuit }?.minByOrNull { it.rank }?.let { s to it.rank } }
            .minByOrNull { it.second }?.first ?: 0
        val defender = (opener + 1) % seatCount
        return DurakDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            trumpSuit = trumpSuit,
            hands = hands,
            stock = remaining,
            attackerSeat = opener,
            defenderSeat = defender,
            trumpCard = trumpCard,
            defendingPhase = false
        )
    }

    fun legalDurakPlays(state: DurakDealState, seatIndex: Int): List<Card> {
        if (state.isDealComplete || seatIndex != state.activeSeatIndex) return emptyList()
        val hand = state.hands[seatIndex].orEmpty()
        if (!state.defendingPhase) {
            if (state.tableBouts.isEmpty()) return hand
            val defHandSize = state.hands[state.defenderSeat].orEmpty().size
            val undefended = state.tableBouts.count { it.defense == null }
            if (state.tableBouts.size >= 6 || undefended >= defHandSize) return emptyList()
            val tableRanks = state.tableBouts.flatMap { listOfNotNull(it.attack.rank, it.defense?.rank) }.toSet()
            return hand.filter { it.rank in tableRanks }
        } else {
            val target = state.tableBouts.firstOrNull { it.defense == null }?.attack ?: return emptyList()
            val beaters = hand.filter { canDurakBeat(target, it, state.trumpSuit) }
            val nextDef = nextActiveClimbingSeat(state.hands, state.defenderSeat, state.seatCount)
            val undefendedAfterPass = state.tableBouts.count { it.defense == null } + 1
            val canPass = nextDef != state.defenderSeat && state.tableBouts.size < 6 &&
                state.hands[nextDef].orEmpty().size >= undefendedAfterPass
            val passers = if (canPass) hand.filter { canDurakPassAttack(state, it) } else emptyList()
            return (beaters + passers).distinctBy { it.id }
        }
    }

    fun playDurakCard(state: DurakDealState, seatIndex: Int, card: Card): DurakDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn in Durak" }
        val hand = state.hands.getValue(seatIndex)
        require(card in hand) { "Card not in hand" }
        val remaining = hand - card
        val updatedHands = state.hands.toMutableMap().apply { put(seatIndex, remaining) }
        val updatedFinish = if (remaining.isEmpty() && state.stock.isEmpty() && seatIndex !in state.finishOrder) {
            state.finishOrder + seatIndex
        } else state.finishOrder

        if (!state.defendingPhase) {
            require(card in legalDurakPlays(state, seatIndex)) { "Attack card must match a rank already on the table" }
            val nextBouts = state.tableBouts + DurakBoutPair(card, defense = null)
            return checkDurakEnd(
                state.copy(
                    hands = updatedHands,
                    tableBouts = nextBouts,
                    finishOrder = updatedFinish,
                    defendingPhase = true
                )
            )
        } else {
            // Check transfer/passing first when enabled and defender cannot beat or chooses pass-only card
            val openIdx = state.tableBouts.indexOfFirst { it.defense == null }
            require(openIdx >= 0) { "No open attack to defend" }
            val target = state.tableBouts[openIdx].attack
            val canBeat = canDurakBeat(target, card, state.trumpSuit)
            val nextDef = nextActiveClimbingSeat(updatedHands, state.defenderSeat, state.seatCount)
            val undefendedAfterPass = state.tableBouts.count { it.defense == null } + 1
            val canPassNow = nextDef != state.defenderSeat &&
                state.tableBouts.size < 6 &&
                canDurakPassAttack(state, card) &&
                updatedHands[nextDef].orEmpty().size >= undefendedAfterPass
            if (canPassNow && !canBeat) {
                return checkDurakEnd(
                    state.copy(
                        hands = updatedHands,
                        attackerSeat = state.defenderSeat,
                        defenderSeat = nextDef,
                        tableBouts = state.tableBouts + DurakBoutPair(card, defense = null),
                        finishOrder = updatedFinish,
                        defendingPhase = true
                    )
                )
            }
            require(canBeat) { "${card.displayName} cannot beat ${target.displayName}" }
            val nextBouts = state.tableBouts.toMutableList()
            nextBouts[openIdx] = nextBouts[openIdx].copy(defense = card)
            val stillOpen = nextBouts.any { it.defense == null }
            val base = state.copy(
                hands = updatedHands,
                tableBouts = nextBouts,
                finishOrder = updatedFinish,
                defendingPhase = stillOpen
            )
            // If defender emptied hand or 6 attacks defended, bout ends cleanly
            return if (!stillOpen && (remaining.isEmpty() || nextBouts.size >= 6 || legalDurakPlays(base, state.attackerSeat).isEmpty())) {
                finishDurakBout(base, defenderTook = false)
            } else {
                checkDurakEnd(base)
            }
        }
    }

    fun finishDurakBout(state: DurakDealState, defenderTook: Boolean): DurakDealState {
        val tableCards = state.tableBouts.flatMap { listOfNotNull(it.attack, it.defense) }
        val updatedHands = state.hands.toMutableMap()
        val updatedDiscard = state.discardPile.toMutableList()
        if (defenderTook) {
            updatedHands[state.defenderSeat] = updatedHands.getValue(state.defenderSeat) + tableCards
        } else {
            updatedDiscard += tableCards
        }

        // Refill hands up to 6 from stock (attacker first, then other seats, defender last)
        var stock = state.stock
        val refillOrder = buildList {
            add(state.attackerSeat)
            for (s in 0 until state.seatCount) {
                if (s != state.attackerSeat && s != state.defenderSeat) add(s)
            }
            if (state.defenderSeat != state.attackerSeat) add(state.defenderSeat)
        }
        val handTarget = state.ruleset.intRule("initialHandSize", 6).coerceAtLeast(1)
        for (s in refillOrder) {
            val h = updatedHands.getValue(s).toMutableList()
            while (h.size < handTarget && stock.isNotEmpty()) {
                h += stock.first()
                stock = stock.drop(1)
            }
            updatedHands[s] = h
        }

        val updatedFinish = state.finishOrder.toMutableList()
        if (stock.isEmpty()) {
            for (s in 0 until state.seatCount) {
                if (updatedHands.getValue(s).isEmpty() && s !in updatedFinish) updatedFinish += s
            }
        }

        val nextAttacker = if (defenderTook) {
            nextActiveClimbingSeat(updatedHands, state.defenderSeat, state.seatCount)
        } else {
            if (updatedHands[state.defenderSeat].orEmpty().isNotEmpty()) state.defenderSeat
            else nextActiveClimbingSeat(updatedHands, state.defenderSeat, state.seatCount)
        }
        val nextDefender = nextActiveClimbingSeat(updatedHands, nextAttacker, state.seatCount)

        return checkDurakEnd(
            state.copy(
                hands = updatedHands,
                stock = stock,
                discardPile = updatedDiscard,
                tableBouts = emptyList(),
                attackerSeat = nextAttacker,
                defenderSeat = nextDefender,
                finishOrder = updatedFinish,
                defendingPhase = false
            )
        )
    }

    private fun checkDurakEnd(state: DurakDealState): DurakDealState {
        if (state.stock.isNotEmpty() || state.hasOpenBout) return state
        val remainingSeats = state.hands.filterValues { it.isNotEmpty() }.keys.sorted()
        // Exactly one seat still holding cards is the Durak. When every hand is empty
        // the deal is still over (see isDealComplete) but it is a draw with no loser.
        return if (remainingSeats.size <= 1) {
            state.copy(loserSeat = remainingSeats.singleOrNull())
        } else {
            state
        }
    }

    // --- Palace / Castle & Yaniv Helpers ---

    fun isPalaceCardLegal(card: Card, topCard: Card?): Boolean {
        if (topCard == null) return true
        if (card.rank == 2 || card.rank == 10) return true // 2 resets, 10 burns pile
        if (topCard.rank == 7) return card.rank <= 7
        return card.rank >= topCard.rank
    }

    data class YanivOutcome(val callerSeat: Int, val isAssaf: Boolean, val winnerSeat: Int, val penaltyAppliedToCaller: Int)

    fun evaluateYanivCall(callerSeat: Int, hands: Map<Int, List<Card>>, ruleset: Ruleset): YanivOutcome {
        fun yanivVal(c: Card) = when { c.suit == "JOKER" -> 0; c.rank == 14 -> 1; c.rank >= 10 -> 10; else -> c.rank }
        val totals = hands.mapValues { (_, h) -> h.sumOf(::yanivVal) }
        val callerSum = totals.getValue(callerSeat)
        val threshold = ruleset.intRule("yanivThreshold", 7)
        require(callerSum <= threshold) { "Hand total $callerSum exceeds Yaniv call limit $threshold" }
        val assafChallenger = totals.entries.firstOrNull { it.key != callerSeat && it.value <= callerSum }?.key
        return if (assafChallenger != null) {
            YanivOutcome(callerSeat, isAssaf = true, winnerSeat = assafChallenger, penaltyAppliedToCaller = callerSum + 30)
        } else {
            YanivOutcome(callerSeat, isAssaf = false, winnerSeat = callerSeat, penaltyAppliedToCaller = 0)
        }
    }
}

class SheddingClimbingAiPlayer(private val tier: Int, private val rng: Random = Random.Default) {
    fun chooseMatchingPlay(state: MatchingSheddingState, seatIndex: Int): Pair<Card?, String?> {
        val legal = SheddingClimbingEngine.legalMatchingPlays(state, seatIndex)
        if (legal.isEmpty()) return null to null
        val hand = state.hands.getValue(seatIndex)
        val suitCounts = hand.filter { it.suit != "WILD" && it.suit != "WILD_SYMBOL" }
            .groupingBy { it.suit }.eachCount()
        val minOppCards = state.hands.filterKeys { it != seatIndex }.values.minOfOrNull { it.size } ?: 7
        val chosen = if (tier <= 2) legal[rng.nextInt(legal.size)]
        else legal.maxBy { card ->
            val pen = SheddingClimbingEngine.drawPenaltyValue(card, state.ruleset)
            val isWild = SheddingClimbingEngine.isWildMatchingCard(card, state.ruleset)
            val attackBonus = if (state.pendingDrawPenalty > 0 || minOppCards <= 3) pen * 10 else if (pen > 0) -2 else 4
            val generalMarketBias = if (card.attr("action") == "GENERAL_MARKET" && minOppCards > 3) -4 else 0
            val nonWildBonus = if (isWild) -6 else (suitCounts[card.suit] ?: 0) * 2
            attackBonus + generalMarketBias + nonWildBonus
        }
        val handAfter = hand - chosen
        val bestColor = handAfter
            .filter { it.suit != "WILD" && it.suit != "WILD_SYMBOL" }
            .groupingBy { it.suit }.eachCount().maxByOrNull { it.value }?.key
            ?: state.activeColorOrSuit
        return chosen to bestColor
    }

    fun chooseClimbingPlay(state: ClimbingDealState, seatIndex: Int): List<Card>? {
        val hand = state.hands.getValue(seatIndex).sortedWith(
            compareBy<Card> { SheddingClimbingEngine.climbingRankOrder(it, state.ruleset, state.revolutionActive) }
                .thenBy { SheddingClimbingEngine.climbingSuitOrder(it, state.ruleset) }
        )
        if (hand.isEmpty()) return null
        val prev = state.lastPlay
        if (prev == null) {
            if (state.mustIncludeStarterCard) {
                val starter = hand.firstOrNull { it.suit == state.starterSuit && it.rank == 3 }
                if (starter != null) return listOf(starter)
            }
            return listOf(hand.first())
        }
        return SheddingClimbingEngine.findFirstLegalClimbingResponse(state, seatIndex)
    }
}

object SheddingClimbingFamily : GameFamilyEngine {
    override val familyId: String = SheddingClimbingEngine.FAMILY_ID
    override val displayName: String = "Shedding & Climbing"
    override val description: String = "Race to empty your Hand through suit/color matching, Asian combo-climbing, or Russian attack-defend beating."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("stackDrawPenalties", "Stack Draw Penalties", "Allow stacking +2 on +2 and +4 on +4.", "true", listOf("true", "false")),
        HouseRuleSpec("jumpInEnabled", "Jump-In Play", "Play an exact matching card out of turn.", "false", listOf("true", "false")),
        HouseRuleSpec("sevenSwapHands", "7-Swap-Hands", "Playing a 7 swaps your Hand with a chosen opponent.", "false", listOf("true", "false")),
        HouseRuleSpec("zeroRotateHands", "0-Rotate-All-Hands", "Playing a 0 passes every Hand in turn direction.", "false", listOf("true", "false")),
        HouseRuleSpec("revolutionEnabled", "Revolution (4-of-a-Kind Flip)", "Playing 4-of-a-kind reverses rank strength order.", "false", listOf("true", "false")),
        HouseRuleSpec("durakPassingEnabled", "Durak Passing Attacks", "Allow defenders to forward an undefended attack with a matching rank.", "true", listOf("true", "false"))
    )

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private fun sheddingPreset(
        id: String, name: String, summary: String, deckId: String, minP: Int, maxP: Int, rec: Set<Int>,
        region: String, partnership: Set<String>, mechanics: Set<String>, hr: Map<String, String>,
        obj: String, flow: String, score: String, related: Set<String>
    ) = PresetMetadata(
        id = id, familyId = familyId, displayName = name, summary = summary,
        minPlayers = minP, maxPlayers = maxP, recommendedPlayers = rec,
        playTempo = PlayTempo.TURN_BASED, supportedPlayModes = modes,
        defaultRuleset = Ruleset("preset-$id", familyId, id, name, deckId, houseRules = hr),
        tags = mapOf(
            CatalogFacets.FAMILY to setOf(familyId),
            CatalogFacets.PARTNERSHIP to partnership,
            CatalogFacets.DECK_SYSTEM to setOf(deckId),
            CatalogFacets.REGION to setOf(region),
            CatalogFacets.TEMPO to setOf("Turn-Based"),
            CatalogFacets.MECHANICS to mechanics,
            CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
            CatalogFacets.COMPLEXITY to setOf("Easy"),
            CatalogFacets.SKILL_LUCK to setOf("Balanced"),
            CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
            CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Color-Independent"),
            CatalogFacets.RELATED_GAMES to related
        ),
        quickRules = QuickRules(obj, flow, score),
        houseRuleSpecs = familyHouseRuleSpecs
    )

    override val presets: List<PresetMetadata> = listOf(
        sheddingPreset(
            "crazy-eights", "Crazy Eights / Mau-Mau", "Classic 52-card matching shedding where 8s are wild and House Rules turn face cards into action cards.",
            DeckSystemIds.FRENCH_52, 2, 16, setOf(3, 4, 6), "Global", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "8", "twosDrawTwo" to "false", "stackDrawPenalties" to "false"),
            "Be the first player to empty your Hand.", "Match the top card's suit or rank, or play an 8 to change suit.", "Winner scores points for cards left in opponents' Hands.",
            setOf("color-shift", "durak")
        ),
        sheddingPreset(
            "color-shift", "Color Shift (4-Color Action)", "Original 108-card 4-color action shedding deck with Skip, Reverse, +2, Wild +4, Stacking, Jump-In, and 7-0 swaps.",
            DeckSystemIds.FOUR_COLOR_ACTION_108, 2, 16, setOf(4, 6, 8), "Global", setOf("Free-for-All"), setOf("Wild Cards", "Card Passing"),
            mapOf("mode" to "MATCHING_SHEDDING", "stackDrawPenalties" to "true", "jumpInEnabled" to "false", "sevenSwapHands" to "false", "zeroRotateHands" to "false"),
            "Empty your Hand first using color/number matches and action cards.", "Match color, number, or symbol; call Last Card when down to 1.", "Score points from opponents' leftover cards or play single Deals.",
            setOf("crazy-eights", "president")
        ),
        sheddingPreset(
            "big-two", "Big Two (Pusoy Dos)", "East & Southeast Asian climbing classic where 2s are highest and 5-card poker combos dominate.",
            DeckSystemIds.FRENCH_52, 2, 4, setOf(4), "East Asia", setOf("Free-for-All"), setOf("Melding"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "suitTiebreakerOrder" to "SPADES_HIGH", "minStraightLength" to "5"),
            "Shed all 13 cards first by beating previous singles, pairs, or 5-card combos.", "Play a higher combo of the same size or pass until the table clears.", "The first out collects from everybody according to the cards they still hold, more for ten and most for all thirteen.",
            setOf("tien-len", "president", "dou-dizhu")
        ),
        sheddingPreset(
            "president", "President / Daifugō", "Climbing game with a pecking order: whoever is out first becomes President and is given the last player's best cards in the next Deal.",
            DeckSystemIds.FRENCH_52, 3, 12, setOf(4, 5, 6), "East Asia", setOf("Free-for-All"), setOf("Card Passing"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "revolutionEnabled" to "true", "useSuitTiebreaker" to "false"),
            "Finish first to become President and claim the Scum's best cards next Deal.", "Beat the previous play with equal count of a higher rank, or pass.", "First out scores 2, second 1 in a larger game, and 11 points win the match. The order also decides who hands the best cards to whom in the next Deal.",
            setOf("big-two", "dou-dizhu")
        ),
        sheddingPreset(
            "tien-len", "Tiến Lên", "Fast Vietnamese climbing game with 3+ card straights, Hearts-high suit order, and consecutive-pair bombs.",
            DeckSystemIds.FRENCH_52, 2, 4, setOf(4), "East Asia", setOf("Free-for-All"), setOf("Melding"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "suitTiebreakerOrder" to "HEARTS_HIGH", "minStraightLength" to "3", "fourOfAKindIsBomb" to "true"),
            "Be first to empty your Hand using singles, pairs, triples, and 3+ straights.", "Beat the prior play by rank or Hearts-high suit tiebreaker.", "2 of Hearts is highest single; 4-of-a-kind bombs chop 2s.",
            setOf("big-two", "dou-dizhu")
        ),
        sheddingPreset(
            "dou-dizhu", "Dou Dizhu (Landlord)", "China's iconic 3-player 54-card 1-vs-2 climbing game with Joker Rocket bombs.",
            DeckSystemIds.FRENCH_54_JOKERS, 3, 3, setOf(3), "East Asia", setOf("1 vs. Many"), setOf("Bidding", "Melding"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "fourOfAKindIsBomb" to "true"),
            "Landlord races to empty their 20-card Hand before either Peasant partner empties theirs.", "Bid to take the 3-card kitty as Landlord, then climb with combos and Bombs.", "Double Joker Rocket beats everything and doubles Deal stakes.",
            setOf("big-two", "president", "four-seasons-climbing")
        ),
        sheddingPreset(
            "durak", "Durak", "Beloved Russian 36-card attack-and-defend beating game where the last player left holding cards loses.",
            DeckSystemIds.STRIPPED_36, 2, 6, setOf(2, 4), "Central/Eastern Europe", setOf("Free-for-All", "Fixed Partnerships"), setOf("Trump Suit"),
            mapOf("mode" to "ATTACK_DEFEND_DURAK", "durakPassingEnabled" to "true"),
            "Don't be the last player left with cards (the Durak) after the stock runs out.", "Attack the defender with cards; defender beats each with higher same-suit or trump, or picks up the table.", "There are no points: the last player with cards when the stock is empty is the Durak, the fool, and loses the Deal.",
            setOf("crazy-eights", "big-two")
        ),
        sheddingPreset(
            "four-seasons-climbing", "Four-Seasons Climbing", "Partnership 56-card climbing game featuring 4 special cards (Start-1, Partner Relay, Wild Phoenix, High Dragon).",
            DeckSystemIds.SPECIAL_CLIMBING_56, 4, 4, setOf(4), "East Asia", setOf("Fixed Partnerships"), setOf("Bidding", "Wild Cards", "Card Passing"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "false", "fourOfAKindIsBomb" to "true", "minStraightLength" to "5"),
            "Score 1000 Partnership points by winning card points (5s, 10s, Ks) and bold first-out declarations.", "Pass 1 card to each player, then climb with combos, Bombs, and 4 special cards.", "5=5 pts, 10/K=10 pts, Dragon=+25, Phoenix=-25; double-out scores 200.",
            setOf("dou-dizhu", "big-two")
        ),
        sheddingPreset(
            "palace-castle", "Palace / Castle", "Globally beloved 2–8 player table-castle shedding game with 3 blind + 3 face-up cards, 2s reset, and 10s burning the pile.",
            DeckSystemIds.FRENCH_52, 2, 8, setOf(3, 4, 5), "Global", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "palaceResetTwo" to "true", "palaceBurnTen" to "true"),
            "Clear your Hand, your 3 face-up Castle cards, and finally your 3 blind face-down cards!", "Play equal or higher rank (2 resets, 10 burns, 7 forces ≤7) or pick up the pile.", "Last player remaining with cards loses the round.",
            setOf("crazy-eights", "durak")
        ),
        sheddingPreset(
            "yaniv", "Yaniv", "Fast Middle Eastern 5-card low-hand shedding game: drop sets or runs, call Yaniv at ≤7, and beware the +30 Assaf undercut!",
            DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(3, 4), "Middle East", setOf("Free-for-All"), setOf("Melding", "Wild Cards", "Push-Your-Luck"),
            mapOf("mode" to "MATCHING_SHEDDING", "yanivThreshold" to "7", "initialHandSize" to "5"),
            "Hold the lowest Hand total (≤7) and call Yaniv before an opponent ties or beats you (Assaf!).", "Discard a single card, pair/set, or 3+ run, then draw 1 from stock or previous discard.", "Assaf penalizes the caller +30 pts; landing on 100/200 halves your score!",
            setOf("gin-rummy", "tonk", "cabo-cambio")
        ),
        sheddingPreset(
            "switch-last-card", "Switch (Last Card)", "The British pub game: match suit or rank, switch suits with an Ace, and never forget to say last card.",
            DeckSystemIds.FRENCH_52, 2, 10, setOf(4, 6), "Western Europe", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "11", "twosDrawTwo" to "true", "jacksSkip" to "false", "queensReverse" to "false", "stackDrawPenalties" to "true"),
            "Be the first to win five Deals.", "Play a card of the same suit or rank, or an Ace on anything to name a suit. If you cannot play, draw one card.", "The first player without cards wins the Deal.",
            setOf("crazy-eights", "color-shift")
        ),
        sheddingPreset(
            "mau-mau", "Mau-Mau", "Central Europe's classic 32-card matching-shedding ancestor of Crazy Eights: 7s draw 2, 8s skip, and Jacks choose suit!",
            DeckSystemIds.STRIPPED_32, 2, 8, setOf(3, 4), "Central/Eastern Europe", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "11", "twosDrawTwo" to "false", "sevensDrawTwo" to "true", "eightsSkip" to "true", "stackDrawPenalties" to "true"),
            "Shed every card first and declare 'Mau' on your final card (and 'Mau-Mau' on winning with a Jack)!", "Play matching suit/rank on a 32-card pack; 7s stack +2 penalties, 8s skip, Jacks are wild.", "The others count what they still hold: Jack 20, Ace 11, Ten 10, King 4, Queen 3 and nothing for the rest. Going out with a Jack is a Mau-Mau and doubles it. The match ends at 100 and the lowest total wins.",
            setOf("crazy-eights", "switch-last-card", "color-shift")
        ),
        sheddingPreset(
            "mao", "Mao (Secret-Rule Shedding)", "The shedding game whose rules nobody explains: laws with spoken phrases and penalties apply from the start, and every winner secretly adds another.",
            DeckSystemIds.FRENCH_52, 3, 10, setOf(5, 6), "Global", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "11"),
            "Get rid of your cards, notice the laws, and be the first to win five Deals.", "Play a card of the same suit or rank as the last one, or a Jack to name a suit, and then say what the laws demand, or say nothing. If you cannot play, draw a card.", "The first out wins the Deal and makes a new law. Five wins take the match.",
            setOf("crazy-eights", "mau-mau")
        ),
        sheddingPreset(
            "guan-dan", "Guan Dan (Throwing Eggs)", "China's wildly popular 108-card 2v2 level-up climbing game with wildcard Level-rank Hearts and Straight-Flush bombs!",
            DeckSystemIds.FRENCH_54_JOKERS, 4, 4, setOf(4), "East Asia", setOf("Fixed Partnerships"), setOf("Melding", "Wild Cards"),
            mapOf("mode" to "COMBO_CLIMBING", "deckCopies" to "2", "twoIsHighest" to "false", "fourOfAKindIsBomb" to "true", "straightFlushIsBomb" to "true"),
            "Climb your Partnership's level rank from 2 through Ace by finishing 1st & 2nd across double-deck Deals!", "Play singles, pairs, triples, tube pairs, plates, full houses, straights, and 4–8 card Bombs; both Heart level cards are wild!", "1st+2nd finish jumps +3 levels; 1st+3rd jumps +2; 1st+4th jumps +1.",
            setOf("dou-dizhu", "sheng-ji", "four-seasons-climbing")
        ),
        sheddingPreset(
            "west-african-shapes", "Five-Symbol Shedding (54-Card)", "West Africa's beloved 54-card Circle/Triangle/Cross/Square/Star shedding classic with Pick-2, Pick-3, Hold-On, General Market, and Wild 20s!",
            DeckSystemIds.FIVE_SYMBOL_54, 2, 8, setOf(4, 5), "Africa", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "initialHandSize" to "5", "wildRank" to "20", "twosDrawTwo" to "true", "fivesDrawThree" to "true", "stackDrawPenalties" to "true"),
            "Shed every symbol card first and call 'Last Card!' before your final play!", "Match symbol or number; 1=Hold On, 2=Pick Two, 5=Pick Three, 8=Suspension, 14=General Market, 20=Wild!", "Leftover cards count face value (Stars count double!).",
            setOf("kenyan-kadi", "crazy-eights", "color-shift")
        ),
        sheddingPreset(
            "kenyan-kadi", "Kadi (East African Shedding)", "Kenya's wildly popular strategic 54-card shedding game with stacked 2/3/Joker penalties, Question 8s/Qs, Jump Jacks, and Kickback Kings!",
            DeckSystemIds.FRENCH_54_JOKERS, 2, 10, setOf(4, 6), "Africa", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "14", "twosDrawTwo" to "true", "threesDrawThree" to "true", "stackDrawPenalties" to "true", "jokersDrawFive" to "true"),
            "Declare 'Niko Kadi!' one turn early and finish cleanly on a non-power answer card!", "2=+2, 3=+3, Joker=+5 (deflect with Ace!); J=Jump, K=Reverse, Q/8=Question (must pair with Answer), A=Suit Lock.", "First player to legally clear their Hand wins the Deal.",
            setOf("west-african-shapes", "switch-last-card", "crazy-eights")
        ),
        sheddingPreset(
            "skitgubbe", "Skitgubbe / Vändtia", "Scandinavia's legendary two-phase 52-card classic: duel 1v1 to build a strong Hand, then battle in trick-beating shedding so you aren't stuck last!",
            DeckSystemIds.FRENCH_52, 2, 6, setOf(3, 4), "Western Europe", setOf("Free-for-All"), setOf("Trump Suit"),
            mapOf("mode" to "MATCHING_SHEDDING", "twoPhaseDuel" to "true"),
            "Avoid being the final player holding cards ('Skitgubbe') at the end of Phase 2!", "Phase 1: win 3-card stock clashes (or draw blind). Phase 2: beat led cards in suit or trump, or pick up the trick!", "All players who shed their Hand escape; last holder loses.",
            setOf("durak", "palace-castle")
        ),
        sheddingPreset(
            "capsa-banting", "Capsa Banting (Indonesian Big Two)", "Indonesia's energetic 4-player climbing game with Diamond-low/Spade-high or Spade-low suit rules, Dragon 13-card instant-wins, and 4-of-a-kind Bombs!",
            DeckSystemIds.FRENCH_52, 2, 4, setOf(4), "East Asia", setOf("Free-for-All"), setOf("Melding"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "suitTiebreakerOrder" to "SPADES_HIGH", "minStraightLength" to "5", "fourOfAKindIsBomb" to "true", "straightFlushIsBomb" to "true"),
            "Shed all 13 cards first by slamming down higher singles, pairs, triples, or 5-card Poker combos!", "3♦ leads Trick 1; beat prior play with same combo size or bomb a 2 with Four-of-a-Kind / Straight Flush!", "Leftover cards count 1× (or 2×/3× if holding 10+ cards or stuck with a 2!).",
            setOf("big-two", "tien-len", "chinese-poker")
        ),
        sheddingPreset(
            "zheng-shangyou", "Zheng Shangyou (Run Fast / Pao De Kuai)", "China's ultra-fast 52-card climbing classic where 3♦ starts, bombs clear the table with instant bonuses, and every player races to go out first!",
            DeckSystemIds.FRENCH_52, 3, 4, setOf(3, 4), "East Asia", setOf("Free-for-All"), setOf("Melding"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "fourOfAKindIsBomb" to "true", "mustBeatIfAble" to "true"),
            "Shed your entire Hand first—and avoid getting 'Spring-locked' without playing a single card!", "Lead singles, pairs, 5+ straights, consecutive pairs, triples+wings, or 4-of-a-kind Bombs; you must beat if able!", "Winner collects 1 pt per rival leftover card (doubled on Spring if a rival never played!).",
            setOf("dou-dizhu", "big-two", "guan-dan")
        ),
        sheddingPreset(
            "agonia-greek", "Agonia (Greek Action Shedding)", "Greece & Cyprus's beloved 52-card shedding favorite where 7s force +2 draws, 8s grant a repeat turn, 9s skip, and Aces change the suit!",
            DeckSystemIds.FRENCH_52, 2, 6, setOf(4), "Mediterranean", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "14", "twosDrawTwo" to "false", "sevensDrawTwo" to "true", "eightsPlayAgain" to "true", "ninesSkip" to "true"),
            "Reach 0 cards first and keep your cumulative penalty score under 50 points!", "Match rank or suit on the center discard; 7=+2 (stackable!), 8=play again, 9=skip next, Ace=wild suit call.", "Leftover hand penalties: Ace=11, face=10, 2–10=face value; lowest total wins.",
            setOf("mau-mau", "crazy-eights", "switch-last-card")
        ),
        sheddingPreset(
            "pusoy-dos", "Pusoy Dos (Filipino Big Two)", "The Philippines' national 4-player 52-card climbing classic where 3♣ leads first and the 2 of Diamonds (2♦) reigns as the supreme card!",
            DeckSystemIds.FRENCH_52, 2, 4, setOf(4), "East Asia", setOf("Free-for-All"), setOf("Melding"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "suitTiebreakerOrder" to "DIAMONDS_HIGH", "minStraightLength" to "5", "starterSuit" to "CLUBS"),
            "Empty all 13 cards first using singles, pairs, triples, and 5-card Poker hands ranked ♣ < ♠ < ♥ < ♦!", "Holder of 3♣ leads Turn 1; beat the active combo in rank or Filipino suit order (♦ highest!), or Pass.", "First player out wins the Deal; rivals count remaining cards (2s & high hands double penalties).",
            setOf("big-two", "capsa-banting", "tien-len")
        ),
        sheddingPreset(
            "daifugo-tycoon", "Daifugō / Daihinmin (Japanese Tycoon)", "Japan's beloved 54-card climbing phenomenon featuring 4-of-a-kind Revolutions (flipping 3s to top!), 8-Stops, and 3♠ Joker-Killers!",
            DeckSystemIds.FRENCH_54_JOKERS, 3, 8, setOf(4, 5), "East Asia", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "revolutionEnabled" to "true", "eightStopsTrick" to "true", "threeSpadesBeatsJoker" to "true"),
            "Climb to Daifugō (Tycoon) by shedding your entire Hand first—and use Revolutions to topple the reigning Tycoon!", "Play higher singles/pairs/triples/runs (3 low → 2 high → Joker); playing 4-of-a-kind triggers Revolution (reversing all ranks!), 8 clears the pile!", "Finishing order assigns Tycoon → Rich → Poor → Beggar with 2-card tax swaps next Deal.",
            setOf("president", "big-two", "dou-dizhu")
        ),
        sheddingPreset(
            "ocho-loco", "Ocho Loco (Latin American Crazy Eights)", "Latin America & Spain's lively 52-card action shedding classic where 8s change suit, 2s stack +2 draws, Jacks skip, and Aces reverse direction!",
            DeckSystemIds.FRENCH_52, 2, 8, setOf(4, 5), "Latin America", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "8", "twosDrawTwo" to "true", "jacksSkip" to "true", "acesReverse" to "true"),
            "Declare 'Última Carta!' on your penultimate card and empty your Hand first!", "Match suit or rank; 8=wild suit change, 2=+2 stackable draw, J=skip next seat, A=reverse play direction.", "Winner scores sum of rivals' remaining cards (8=50, face=10, pip=face); first to 200 wins (or lowest penalty wins).",
            setOf("crazy-eights", "mau-mau", "agonia-greek")
        ),
        sheddingPreset(
            "macau-polish", "Makao (Polish Action Shedding)", "Poland & Central Europe's supercharged 52-card shedding favorite with 2/3/K♥/K♠ draw chains, 4 Stop-Turns, Jack rank-demands, and Ace suit calls!",
            DeckSystemIds.FRENCH_52, 2, 6, setOf(4), "Central/Eastern Europe", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "14", "twosDrawTwo" to "true", "threesDrawThree" to "true", "foursSkipTurn" to "true", "jacksDemandRank" to "true"),
            "Shout 'Makao!' with 1 card left and finish cleanly to escape the table!", "2=+2, 3=+3, K♥=+5 forward, K♠=+5 backward (all stackable!), 4=skip turn, J=demand any 5–10 rank, A=wild suit!", "First player to shed their final card wins the Deal (forgetting 'Makao!' costs +5 penalty cards!).",
            setOf("mau-mau", "agonia-greek", "kenyan-kadi")
        ),
        sheddingPreset(
            "scum-warlords", "Warlords & Scumbags (Bomb Climbing)", "Energetic 3–8 player campus climbing favorite featuring instant 4-of-a-kind Clears, Burn-on-Match doubles, and dramatic seat-rank climbs!",
            DeckSystemIds.FRENCH_52, 3, 8, setOf(5, 6), "North America", setOf("Free-for-All"), setOf("Card Passing"),
            mapOf("mode" to "COMBO_CLIMBING", "twoIsHighest" to "true", "fourOfAKindClearsPile" to "true", "matchRankSkipsNext" to "true"),
            "Empty your Hand first to seize the Warlord throne and collect the best 2 cards from last place next Deal!", "Beat the active single/pair/triple with higher rank (2 clears immediately!); completing 4-of-a-kind burns the pile and lets you lead again!", "Finishing order sets Warlord → Vice-Warlord → Neutral → Scumbag for next Deal's card tax.",
            setOf("president", "daifugo-tycoon", "big-two")
        ),
        sheddingPreset(
            "dhumbal-jhyap", "Dhumbal / Jhyap (Nepali Low-Hand Showdown)", "Nepal & Himalayan South Asia's brisk 5-card shedding & low-total showdown where calling 'Jhyap!' at ≤5 points risks a double-penalty undercut!",
            DeckSystemIds.FRENCH_52, 2, 6, setOf(4, 5), "South Asia", setOf("Free-for-All"), setOf("Melding"),
            mapOf("mode" to "COMBO_CLIMBING", "jhyapThreshold" to "5"),
            "Trim your 5-card Hand down to ≤5 points by shedding pairs/runs, call 'Jhyap!', and hold the strictly lowest total!", "Discard 1 card, a pair/set, or a 3+ same-suit run, then draw 1 card from Stock or the previous discard—or call 'Jhyap!' when at ≤5 pts!", "Lowest total scores 0; if someone ties or beats your Jhyap call, YOU take the whole table's sum as penalty!",
            setOf("yaniv", "gin-rummy", "cabo-cambio")
        ),
        sheddingPreset(
            "matatu-uganda", "Matatu (Ugandan Seven-Card Shedding)", "Uganda & East Africa's national 52-card shedding favorite with 7-card hands, a face-up 'Kikopo' Cutter trump card, +2 Twos, Jump Jacks, and Ace suit calls!",
            DeckSystemIds.FRENCH_52, 2, 6, setOf(2, 4), "Africa", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "14", "twosDrawTwo" to "true", "jacksSkip" to "true", "cutterTrumpEnabled" to "true"),
            "Empty your 7-card Hand first—or hold the lowest point count when the 7 Cutter card ends the round!", "Match suit or rank; 2=+2 draw, J/8=Jump, A=change suit, and 7 of the Cutter suit ('Kikopo') ends the round on the spot! When the Stock runs dry, the discard pile is reshuffled into a new Stock.", "First to 0 cards wins (or lowest leftover hand points if ended via the 7 Cutter card!).",
            setOf("kenyan-kadi", "west-african-shapes", "crazy-eights")
        ),
        sheddingPreset(
            "inter-cameroon", "Inter / 151 (Cameroonian Shedding)", "Cameroon & Central Africa's vibrant 52-card shedding classic featuring stackable 7 (+2) chains, Skip Aces, Wild Jacks, and 151-point elimination!",
            DeckSystemIds.FRENCH_52, 2, 7, setOf(4, 5), "Africa", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "11", "sevensDrawTwo" to "true", "acesSkip" to "true"),
            "Shed your Hand cleanly and stay under 151 cumulative penalty points across Deals!", "Match suit or rank; 7=+2 (stackable!), Ace=skip next Seat, Jack=wild suit change (even onto any suit!).", "Winner scores 0; rivals sum leftover cards (J=20, A=11, K/Q/10=10, 2–9=face). Crossing 151 eliminates you!",
            setOf("matatu-uganda", "kenyan-kadi", "mau-mau")
        ),
        sheddingPreset(
            "tuta-moroccan", "Hez2 (Moroccan 40-Card Action Shedding)", "Morocco's universally played 40-card Spanish-deck shedding hit—literally 'Draw Two!'—where 2s stack +2, Aces skip, and 7s change the suit!",
            DeckSystemIds.LATIN_40, 2, 6, setOf(4), "Africa", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "7", "twosDrawTwo" to "true", "acesSkip" to "true"),
            "Empty your Hand first—and don't get buried under a stacked +6 or +8 chain of Twos!", "Match suit or rank on a 40-card Spanish deck: 2=Hez2 (+2 stackable!), 1 (Ace)=skip next Seat, 7=wild suit call!", "First player to shed their final card wins the Deal.",
            setOf("ocho-loco", "agonia-greek", "ronda")
        ),
        sheddingPreset(
            "chahar-barg-persian", "Haft Khaj (Persian Seven-of-Clubs Shedding)", "Iran's fast-paced 52-card action shedding classic where 7s stack +2 draws, 8s repeat turns, Aces skip, 10s reverse, and Jacks call any suit!",
            DeckSystemIds.FRENCH_52, 2, 7, setOf(4, 5), "Middle East", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "11", "sevensDrawTwo" to "true", "eightsPlayAgain" to "true", "tensReverse" to "true"),
            "Shout 'Tak Kart!' on your penultimate card and empty your Hand before anyone else!", "Match suit or rank: a 7 makes the next player draw two and can be answered with another 7, an 8 plays again, an Ace skips, a 10 turns the direction round and a Jack names a suit.", "The first player without cards wins the Deal, and five wins take the match. Forgetting to announce your last card costs two cards.",
            setOf("agonia-greek", "mau-mau", "macau-polish")
        ),
        sheddingPreset(
            "go-boom", "Go Boom", "Bicycle's zippy 7-card trick-shedding classic where you must match the led card's suit OR rank—drawing from Stock until you can play!",
            DeckSystemIds.FRENCH_52, 2, 6, setOf(4), "North America", setOf("Free-for-All"), setOf("Hand Management"),
            mapOf("mode" to "MATCHING_SHEDDING", "initialHandSize" to "7", "trickLeadWinner" to "true"),
            "Empty your 7-card Hand first to collect the pip value of every card left in opponents' Hands!", "Lead any card; each Seat must play the same suit OR same rank (or draw from Stock until able!). Highest card of the led suit leads the next trick!", "Winner scores all leftover rival cards (Face=10, Ace=1, 2–10=pip value)!",
            setOf("crazy-eights", "page-one", "rolling-stone")
        ),
        sheddingPreset(
            "page-one", "Page One", "Bicycle's snappy 53-card (52 + Joker) trick-shedding classic—follow suit or draw until you find it, and shout 'Page One!' on your final card!",
            DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(4), "North America", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "initialHandSize" to "4", "jokerBeatsAll" to "true"),
            "Shed all 4 starting cards first by winning leads with Aces and the unbeatable Joker!", "Each Seat gets 4 cards; follow the led suit or draw from Stock until you draw that suit (Joker beats every card!). Highest card wins the trick and leads next!", "First player to play their last card wins the Deal (forgetting to call 'Page One!' at 1 card draws penalty cards!).",
            setOf("go-boom", "crazy-eights", "rolling-stone")
        ),
        sheddingPreset(
            "hollywood-eights", "Hollywood Eights", "Bicycle's multi-column club scoring edition of Crazy Eights where winning streaks cascade simultaneously across THREE parallel 100-point games!",
            DeckSystemIds.FRENCH_52, 2, 6, setOf(4), "North America", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "8", "hollywoodThreeColumnScoring" to "true"),
            "Shed your 5-card Hand with Wild 8s and rack up wins across 3 staggered 100-point Hollywood score columns!", "Standard Crazy Eights play (match suit or rank; 8s are wild suit-changers!); your 1st win scores in Game 1, 2nd in Games 1 & 2, 3rd+ in all 3 games!", "8s = 20 pts, Aces = 15, Face cards = 10, pip cards = face value; first to 100 wins each open column!",
            setOf("crazy-eights", "hollywood-gin", "go-boom")
        ),
        sheddingPreset(
            "swoop", "Swoop (Multi-Deck Equal-or-Lower Shedder)", "North American relative of Palace in which you may always play, but going higher means picking up the pile.",
            DeckSystemIds.FRENCH_54_JOKERS, 3, 8, setOf(4, 6), "North America", setOf("Free-for-All"), setOf("Wild Cards", "Push-Your-Luck"),
            mapOf("mode" to "COMBO_CLIMBING", "deckCopies" to "2", "equalOrLowerPlay" to "true", "mysteryCardsCount" to "4"),
            "Shed your hand, your four open cards and your four mystery cards. When somebody reaches 500 points the lowest total wins.", "Play one or more cards of a rank. Equal to or lower than the top of the pile is free; a higher card makes you take the whole pile. A Ten, a Joker or four of a kind on top swoops the pile away and gives you another turn.", "The player who goes out scores nothing. The others count their cards: face value, 10 for court cards, 1 for an Ace and 50 for each Ten and Joker.",
            setOf("palace-castle", "president", "crazy-eights")
        ),
        sheddingPreset(
            "one-card-korean", "One Card (Korean Action Shedding)", "South Korea's wildly popular 54-card action shedding classic featuring stackable Ace/2/Joker attacks, Shield 3s, Reverse Queens, Skip Jacks, and Repeat-Turn Kings!",
            DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(3, 4), "East Asia", setOf("Free-for-All"), setOf("Wild Cards"),
            mapOf("mode" to "MATCHING_SHEDDING", "jokersAttack" to "true", "threeShieldsAttack" to "true", "kingPlaysAgain" to "true"),
            "Shout 'One Card!' on your penultimate card and empty your Hand before attack chains bankrupt you!", "Match suit or rank: 2=+2, A=+3 (A♠=+5!), B&W Joker=+5, Color Joker=+7 (stackable—or block with a 3 Shield!), J=skip, Q=reverse, K=play again, 7=change suit!", "First player to 0 cards wins (reaching 20 cards in hand auto-busts you out of the round!).",
            setOf("crazy-eights", "mau-mau", "macau-polish")
        ),
        sheddingPreset(
            "sampen", "Sampen (Asian Duplicate-Match Shedder)", "Featured in Sid Sackson's Card Games Around the World: breezy 2–8 player double-deck Chinese/Javanese shedding game where holding the EXACT duplicate of the upcard lets you slam it down and pick the next target!",
            DeckSystemIds.FRENCH_52, 2, 8, setOf(4, 6), "East Asia", setOf("Free-for-All"), setOf("Hand Management"),
            mapOf("mode" to "MATCHING_SHEDDING", "deckCopies" to "2", "exactDuplicateMatch" to "true"),
            "Be the first player to empty your Hand by spotting exact rank-and-suit duplicates!", "Flip 1 card from the double-deck Stock; whoever holds its EXACT twin (same rank & suit!) discards it and chooses ANY card from their hand as the next target (if nobody holds it, flip a fresh Stock card!).", "First player to discard their final card wins the Deal immediately!",
            setOf("crazy-eights", "snip-snap-snorem", "go-boom")
        ),
        // Batch 12: Ukrainian Traditional Classics
        sheddingPreset(
            "perevodnoy-durak-kyiv", "Perevodnoy Durak (Kyiv Transfer Fool)", "Ukraine's razor-sharp Transfer Durak—including Kyiv's famous mid-bout throw-in transfer twist and optional 'Proyiznyi' trump-show pass—where a single matching card redirects an entire attack onto the next player!",
            DeckSystemIds.STRIPPED_36, 2, 6, setOf(3, 4), "Central/Eastern Europe", setOf("Free-for-All", "Fixed Partnerships"), setOf("Trump Suit", "Hand Management"),
            mapOf("mode" to "DURAK_BEATING", "durakPassingEnabled" to "true", "kyivMidBoutTransfer" to "true", "proyiznyiTrumpPass" to "true"),
            "Empty your 6-card Hand once the 36-card Talon runs dry so you aren't left holding the last cards as the 'Duren'!",
            "Attacker leads 1+ cards of one rank; Defender either beats every card (higher same-suit or Trump) OR plays a matching rank to TRANSFER the entire attack clockwise (or flashes a matching-rank Trump under Proyiznyi!)—provided the next Seat holds enough cards!",
            "No single winner—only the last player stranded with cards is crowned the Durak (Fool) and deals next!",
            setOf("durak", "sto-odyn-bridge", "kozel-ukrainian")
        ),
        sheddingPreset(
            "sto-odyn-bridge", "Sto Odyn (Ukrainian 101 / Czech Bridge)", "Ukraine's beloved 36-card family & overnight-train shedding classic: cover 6s, stack +2 Sevens & +4 King of Spades, bend suits with Wild Queens, and hit EXACTLY 101 points to reset your score back to 0!",
            DeckSystemIds.STRIPPED_36, 2, 6, setOf(4), "Central/Eastern Europe", setOf("Free-for-All"), setOf("Wild Cards", "Hand Management"),
            mapOf("mode" to "MATCHING_SHEDDING", "wildRank" to "12", "sevensDrawTwo" to "true", "sixMustBeCovered" to "true", "kingOfSpadesDrawFour" to "true", "exact101ResetsZero" to "true"),
            "Stay at or below 101 penalty points across Deals by emptying your Hand fast—or nail EXACTLY 101 to reset your tally to 0!",
            "Deal 4–5 cards from a 36-card pack (6–A); match suit or rank: 6 must be covered immediately, 7=+2 draw, 8=+1 & skip, Ace=skip, King of Spades=+4, and any Queen changes suit!",
            "Leftover cards score penalty points (6–9=0, 10=10, J=2, Q=20 [Q♠=40!], K=4, A=11); finishing on a Queen SUBTRACTS 20 (-40 for Q♠!), and exceeding 101 eliminates you!",
            setOf("mau-mau", "macau-polish", "crazy-eights", "perevodnoy-durak-kyiv")
        )
    ).map { it.withOwnRules() }
}
