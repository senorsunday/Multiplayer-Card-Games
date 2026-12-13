package com.cardgames.core.engine

import com.cardgames.core.deck.Card
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.Ruleset

/**
 * Interactive multi-seat Blackjack (21 / Pontoon / Spanish 21 / Ochko) sub-engine
 * supporting Hit, Stand, Double Down, Split, natural 3:2 / 6:5 payouts, and automatic dealer play to 17.
 */
data class BlackjackSeatHand(
    val cards: List<Card>,
    val wager: Long,
    val stood: Boolean = false,
    val doubled: Boolean = false,
    val busted: Boolean = false,
    val surrendered: Boolean = false
)

data class BlackjackTableDealState(
    val ruleset: Ruleset,
    val dealerCards: List<Card>,
    val dealerHoleRevealed: Boolean = false,
    val seatHands: Map<Int, List<BlackjackSeatHand>>,
    val activeSeatIndex: Int,
    val activeSubHandIndex: Int = 0,
    val remainingDeck: List<Card>,
    val isDealComplete: Boolean = false,
    val bankerSeatIndex: Int? = null,
    val seatStacks: Map<Int, Long> = emptyMap()
)

object BlackjackTableSubEngine {

    fun isBlackjackPreset(presetId: String): Boolean =
        presetId in setOf("blackjack", "pontoon", "spanish-21", "ochko", "ochko-twenty-one")

    fun evaluateTotal(cards: List<Card>): Pair<Int, Boolean> {
        var total = 0
        var aces = 0
        for (c in cards) {
            when {
                c.rank == 14 || c.rank == 1 -> { total += 11; aces++ }
                c.rank >= 10 -> total += 10
                else -> total += c.rank
            }
        }
        while (total > 21 && aces > 0) {
            total -= 10
            aces--
        }
        return total to (aces > 0)
    }

    fun isNaturalBlackjack(cards: List<Card>): Boolean =
        cards.size == 2 && evaluateTotal(cards).first == 21

    private fun availableFundsForExtraWager(state: BlackjackTableDealState, seatIndex: Int): Long {
        val stack = state.seatStacks[seatIndex] ?: return Long.MAX_VALUE
        val committed = state.seatHands[seatIndex].orEmpty().sumOf { it.wager }
        return (stack - committed).coerceAtLeast(0L)
    }

    fun canSplit(state: BlackjackTableDealState, seatIndex: Int): Boolean {
        if (state.isDealComplete || state.activeSeatIndex != seatIndex) return false
        val hands = state.seatHands[seatIndex].orEmpty()
        if (hands.size >= 2) return false
        val current = hands.getOrNull(state.activeSubHandIndex) ?: return false
        return current.cards.size == 2 &&
            !current.stood &&
            !current.busted &&
            cardBlackjackRankValue(current.cards[0]) == cardBlackjackRankValue(current.cards[1]) &&
            state.remainingDeck.size >= 2 &&
            availableFundsForExtraWager(state, seatIndex) >= current.wager
    }

    fun canDoubleDown(state: BlackjackTableDealState, seatIndex: Int): Boolean {
        if (state.isDealComplete || state.activeSeatIndex != seatIndex) return false
        val current = state.seatHands[seatIndex]?.getOrNull(state.activeSubHandIndex) ?: return false
        return current.cards.size == 2 &&
            !current.stood &&
            !current.busted &&
            state.remainingDeck.isNotEmpty() &&
            availableFundsForExtraWager(state, seatIndex) >= current.wager
    }

    fun canSurrender(state: BlackjackTableDealState, seatIndex: Int): Boolean {
        if (!state.ruleset.boolRule("surrenderEnabled", false)) return false
        if (state.isDealComplete || state.activeSeatIndex != seatIndex) return false
        val hands = state.seatHands[seatIndex].orEmpty()
        if (hands.size != 1) return false
        val current = hands.first()
        return current.cards.size == 2 && !current.stood && !current.busted && !current.surrendered
    }

    private fun cardBlackjackRankValue(c: Card): Int = when {
        c.rank == 14 || c.rank == 1 -> 11
        c.rank >= 10 -> 10
        else -> c.rank
    }

    fun createDeal(
        ruleset: Ruleset,
        seatIndices: List<Int>,
        shuffledCards: List<Card>,
        wagerAmount: Long,
        dealerSeatIndex: Int? = null,
        seatStacks: Map<Int, Long> = emptyMap()
    ): BlackjackTableDealState {
        val ordered = seatIndices.sorted()
        val bankerSeat = if (ruleset.boolRule("rotatingPlayerBanker", false) && ordered.size >= 2) {
            if (dealerSeatIndex != null && dealerSeatIndex in ordered) dealerSeatIndex else ordered.first()
        } else {
            null
        }
        // A seat with a known empty stack cannot cover even a one-chip wager, so it sits this deal out.
        val playerSeats = (if (bankerSeat != null) ordered.filter { it != bankerSeat } else ordered)
            .filter { s -> seatStacks[s]?.let { it > 0L } ?: true }
        var cursor = 0
        val hands = linkedMapOf<Int, List<BlackjackSeatHand>>()
        for (s in playerSeats) {
            val c1 = shuffledCards[cursor++]
            val c2 = shuffledCards[cursor++]
            val cards = listOf(c1, c2)
            val natural = isNaturalBlackjack(cards)
            val effectiveWager = seatStacks[s]?.let { minOf(wagerAmount, it).coerceAtLeast(1L) } ?: wagerAmount
            hands[s] = listOf(
                BlackjackSeatHand(
                    cards = cards,
                    wager = effectiveWager,
                    stood = natural
                )
            )
        }
        val d1 = shuffledCards[cursor++]
        val d2 = shuffledCards[cursor++]
        val initial = BlackjackTableDealState(
            ruleset = ruleset,
            dealerCards = listOf(d1, d2),
            dealerHoleRevealed = false,
            seatHands = hands,
            activeSeatIndex = playerSeats.first(),
            activeSubHandIndex = 0,
            remainingDeck = shuffledCards.drop(cursor),
            isDealComplete = false,
            bankerSeatIndex = bankerSeat,
            seatStacks = seatStacks
        )
        return advanceToNextActionableSeatOrFinish(initial)
    }

    fun hit(state: BlackjackTableDealState, seatIndex: Int): BlackjackTableDealState {
        require(!state.isDealComplete && state.activeSeatIndex == seatIndex) { "Not Seat $seatIndex's turn" }
        val deck = state.remainingDeck
        if (deck.isEmpty()) return stand(state, seatIndex)
        val drawn = deck.first()
        val hands = state.seatHands.getValue(seatIndex).toMutableList()
        val cur = hands[state.activeSubHandIndex]
        val updatedCards = cur.cards + drawn
        val total = evaluateTotal(updatedCards).first
        hands[state.activeSubHandIndex] = cur.copy(
            cards = updatedCards,
            busted = total > 21,
            stood = total >= 21
        )
        val nextMap = state.seatHands.toMutableMap().apply { put(seatIndex, hands) }
        val next = state.copy(seatHands = nextMap, remainingDeck = deck.drop(1))
        return if (total >= 21) advanceToNextActionableSeatOrFinish(next) else next
    }

    fun stand(state: BlackjackTableDealState, seatIndex: Int): BlackjackTableDealState {
        require(!state.isDealComplete && state.activeSeatIndex == seatIndex) { "Not Seat $seatIndex's turn" }
        val hands = state.seatHands.getValue(seatIndex).toMutableList()
        val cur = hands[state.activeSubHandIndex]
        hands[state.activeSubHandIndex] = cur.copy(stood = true)
        val nextMap = state.seatHands.toMutableMap().apply { put(seatIndex, hands) }
        return advanceToNextActionableSeatOrFinish(state.copy(seatHands = nextMap))
    }

    fun surrender(state: BlackjackTableDealState, seatIndex: Int): BlackjackTableDealState {
        require(canSurrender(state, seatIndex)) { "Cannot surrender right now" }
        val hands = state.seatHands.getValue(seatIndex).toMutableList()
        val cur = hands[0]
        hands[0] = cur.copy(stood = true, surrendered = true)
        val nextMap = state.seatHands.toMutableMap().apply { put(seatIndex, hands) }
        return advanceToNextActionableSeatOrFinish(state.copy(seatHands = nextMap))
    }

    fun doubleDown(state: BlackjackTableDealState, seatIndex: Int): BlackjackTableDealState {
        require(canDoubleDown(state, seatIndex)) { "Cannot double down right now" }
        val drawn = state.remainingDeck.first()
        val hands = state.seatHands.getValue(seatIndex).toMutableList()
        val cur = hands[state.activeSubHandIndex]
        val updatedCards = cur.cards + drawn
        val total = evaluateTotal(updatedCards).first
        hands[state.activeSubHandIndex] = cur.copy(
            cards = updatedCards,
            wager = cur.wager * 2L,
            doubled = true,
            busted = total > 21,
            stood = true
        )
        val nextMap = state.seatHands.toMutableMap().apply { put(seatIndex, hands) }
        return advanceToNextActionableSeatOrFinish(state.copy(seatHands = nextMap, remainingDeck = state.remainingDeck.drop(1)))
    }

    fun split(state: BlackjackTableDealState, seatIndex: Int): BlackjackTableDealState {
        require(canSplit(state, seatIndex)) { "Cannot split this hand" }
        val cur = state.seatHands.getValue(seatIndex)[state.activeSubHandIndex]
        val draw1 = state.remainingDeck[0]
        val draw2 = state.remainingDeck[1]
        val h1Cards = listOf(cur.cards[0], draw1)
        val h2Cards = listOf(cur.cards[1], draw2)
        val splitHands = listOf(
            BlackjackSeatHand(h1Cards, cur.wager, stood = evaluateTotal(h1Cards).first >= 21),
            BlackjackSeatHand(h2Cards, cur.wager, stood = evaluateTotal(h2Cards).first >= 21)
        )
        val nextMap = state.seatHands.toMutableMap().apply { put(seatIndex, splitHands) }
        return advanceToNextActionableSeatOrFinish(
            state.copy(seatHands = nextMap, activeSubHandIndex = 0, remainingDeck = state.remainingDeck.drop(2))
        )
    }

    private fun advanceToNextActionableSeatOrFinish(state: BlackjackTableDealState): BlackjackTableDealState {
        val ordered = state.seatHands.keys.sorted()
        val startSeatIdx = ordered.indexOf(state.activeSeatIndex).coerceAtLeast(0)
        for (offset in 0 until ordered.size) {
            val s = ordered[(startSeatIdx + offset) % ordered.size]
            val hands = state.seatHands.getValue(s)
            val startSub = if (offset == 0) state.activeSubHandIndex else 0
            for (subIdx in startSub until hands.size) {
                val h = hands[subIdx]
                if (!h.stood && !h.busted) {
                    return state.copy(activeSeatIndex = s, activeSubHandIndex = subIdx)
                }
            }
        }
        // All seats done -> Dealer reveals hole card and draws until >= 17 (or hits soft 17 when configured)
        var dealerCards = state.dealerCards
        var deck = state.remainingDeck
        val hitSoft17 = state.ruleset.boolRule("dealerHitsSoft17", false)
        val anyLivePlayer = state.seatHands.values.flatten().any { !it.busted && !it.surrendered }
        if (anyLivePlayer) {
            while (deck.isNotEmpty()) {
                val (total, isSoft) = evaluateTotal(dealerCards)
                if (total < 17 || (hitSoft17 && total == 17 && isSoft)) {
                    dealerCards = dealerCards + deck.first()
                    deck = deck.drop(1)
                } else {
                    break
                }
            }
        }
        return state.copy(
            dealerCards = dealerCards,
            dealerHoleRevealed = true,
            remainingDeck = deck,
            isDealComplete = true
        )
    }

    /**
     * Net chip delta per seat (positive = won, negative = lost, 0 = push).
     */
    fun settleNetDeltas(state: BlackjackTableDealState): Map<Int, Long> {
        val dealerTotal = evaluateTotal(state.dealerCards).first
        val dealerBust = dealerTotal > 21
        val dealerNatural = isNaturalBlackjack(state.dealerCards)
        val isSixToFive = state.ruleset.stringRule("blackjackPayout", "3:2") == "6:5"

        val deltas = state.seatHands.mapValuesTo(linkedMapOf()) { (_, hands) ->
            var net = 0L
            for (h in hands) {
                val playerTotal = evaluateTotal(h.cards).first
                val playerNatural = hands.size == 1 && isNaturalBlackjack(h.cards)
                net += when {
                    h.surrendered -> -(h.wager / 2L)
                    h.busted -> -h.wager
                    playerNatural && !dealerNatural -> if (isSixToFive) (h.wager * 6L) / 5L else (h.wager * 3L) / 2L
                    dealerNatural && !playerNatural -> -h.wager
                    dealerBust || playerTotal > dealerTotal -> h.wager
                    playerTotal < dealerTotal -> -h.wager
                    else -> 0L // Push
                }
            }
            net
        }
        val banker = state.bankerSeatIndex
        if (banker != null) {
            // A player-banker can only pay out its stack plus what the losing seats hand over:
            // when winners are owed more, each winner gets a proportional share of what is there.
            val bankerStack = state.seatStacks[banker]
            if (bankerStack != null) {
                val owed = deltas.filterKeys { it != banker }.values.filter { it > 0L }.sum()
                val collected = -deltas.filterKeys { it != banker }.values.filter { it < 0L }.sum()
                val available = bankerStack.coerceAtLeast(0L) + collected
                if (owed > available) {
                    for ((seat, d) in deltas.entries.toList()) {
                        if (seat != banker && d > 0L) deltas[seat] = d * available / owed
                    }
                }
            }
            deltas[banker] = -deltas.filterKeys { it != banker }.values.sum()
        }
        return deltas
    }

    fun chooseAiAction(state: BlackjackTableDealState, seatIndex: Int): String {
        val cur = state.seatHands[seatIndex]?.getOrNull(state.activeSubHandIndex) ?: return "BJ_STAND"
        val (total, isSoft) = evaluateTotal(cur.cards)
        val dealerUp = cardBlackjackRankValue(state.dealerCards.first())
        if (canDoubleDown(state, seatIndex) && !isSoft && (total == 11 || (total == 10 && dealerUp <= 9))) {
            return "BJ_DOUBLE"
        }
        if (isSoft) {
            return if (total <= 17 || (total == 18 && dealerUp >= 9)) "BJ_HIT" else "BJ_STAND"
        }
        return when {
            total <= 11 -> "BJ_HIT"
            total in 12..16 && dealerUp >= 7 -> "BJ_HIT"
            else -> "BJ_STAND"
        }
    }
}

/**
 * Interactive Latin-40 Truco sub-engine with 3-trick vying, Envido Quiero/No Quiero, and Truco/Retruco/Vale Cuatro escalation.
 */
sealed class TrucoEvent {
    data class TrickWon(val winnerSeat: Int, val trickNumber: Int) : TrucoEvent()
    data class TrickTied(val trickNumber: Int) : TrucoEvent()
    data class EnvidoCalled(val actorSeat: Int) : TrucoEvent()
    data class TrucoRaised(val actorSeat: Int, val currentLevel: Int) : TrucoEvent()
    data class EnvidoAccepted(val actorSeat: Int, val winnerSeat: Int, val score: Int) : TrucoEvent()
    data class EnvidoDeclined(val actorSeat: Int) : TrucoEvent()
    data class TrucoAccepted(val actorSeat: Int, val newLevel: Int) : TrucoEvent()
    data class TrucoDeclined(val actorSeat: Int, val points: Int) : TrucoEvent()
}

data class TrucoTableDealState(
    val ruleset: Ruleset,
    val hands: Map<Int, List<Card>>,
    val currentTrickPlays: List<Pair<Int, Card>> = emptyList(),
    val trickWinners: List<Int> = emptyList(), // -1 indicates tied trick (parda)
    val activeSeatIndex: Int = 0,
    val trucoLevel: Int = 1, // 1=Normal(1pt), 2=Truco(2pt), 3=Retruco(3pt), 4=Vale Cuatro(4pt)
    val pendingTrucoCaller: Int? = null,
    val envidoPlayed: Boolean = false,
    val bonusPointsBySeat: Map<Int, Int> = emptyMap(),
    val winnerSeat: Int? = null,
    val lastNote: String = "",
    val lastEvent: TrucoEvent? = null,
    val manoSeat: Int = 0,
    val lastTrucoCallerSeat: Int? = null,
    val pendingEnvidoCaller: Int? = null,
    val resumeSeatAfterCall: Int? = null
) {
    val isDealComplete: Boolean get() = winnerSeat != null
    val hasPendingCall: Boolean get() = pendingTrucoCaller != null || pendingEnvidoCaller != null
}

object TrucoTableSubEngine {

    fun isTrucoPreset(presetId: String): Boolean =
        presetId == "truco" || presetId.startsWith("truco-")

    /**
     * Authentic Argentine Truco card hierarchy (higher = stronger).
     */
    fun trucoRankPower(card: Card): Int {
        val r = card.rank
        val s = card.suit
        return when {
            r == 1 && s == "SWORDS" -> 14 // Ancho de Espadas
            r == 1 && s == "BATONS" -> 13 // Ancho de Bastos
            r == 7 && s == "SWORDS" -> 12
            r == 7 && s == "COINS" -> 11
            r == 3 -> 10
            r == 2 -> 9
            r == 1 -> 8
            r == 10 -> 7 // King
            r == 9 -> 6  // Knight
            r == 8 -> 5  // Knave
            r == 7 -> 4
            r == 6 -> 3
            r == 5 -> 2
            else -> 1    // 4
        }
    }

    fun nextTrucoCallName(currentLevel: Int): String = when (currentLevel) {
        1 -> "Truco! (2 pts)"
        2 -> "Retruco! (3 pts)"
        3 -> "Vale Cuatro! (4 pts)"
        else -> "Vale Cuatro!"
    }

    /**
     * Truco side of a seat. With an even seat count, alternating seats are partners
     * (seats at even positions vs odd positions). With an odd seat count there are no
     * partnerships, so every seat is its own side.
     */
    fun trucoSideOf(state: TrucoTableDealState, seat: Int): Int {
        val ordered = state.hands.keys.sorted()
        val idx = ordered.indexOf(seat)
        return if (ordered.size % 2 == 0) idx % 2 else idx
    }

    fun canCallTrucoRaise(state: TrucoTableDealState, callerSeat: Int): Boolean {
        if (state.isDealComplete || state.trucoLevel >= 4 || state.hasPendingCall) return false
        val lastCaller = state.lastTrucoCallerSeat
        return if (lastCaller == null) {
            callerSeat == state.activeSeatIndex
        } else {
            callerSeat != lastCaller && trucoSideOf(state, callerSeat) != trucoSideOf(state, lastCaller)
        }
    }

    fun createDeal(
        ruleset: Ruleset,
        seatIndices: List<Int>,
        shuffledCards: List<Card>,
        dealerSeat: Int = 0
    ): TrucoTableDealState {
        val ordered = seatIndices.sorted()
        val hands = linkedMapOf<Int, List<Card>>()
        var cursor = 0
        for (s in ordered) {
            hands[s] = shuffledCards.subList(cursor, cursor + 3).toList()
            cursor += 3
        }
        val mano = ordered[(ordered.indexOf(dealerSeat).coerceAtLeast(0) + 1) % ordered.size]
        return TrucoTableDealState(
            ruleset = ruleset,
            hands = hands,
            activeSeatIndex = mano,
            bonusPointsBySeat = ordered.associateWith { 0 },
            manoSeat = mano
        )
    }

    fun playCard(state: TrucoTableDealState, seatIndex: Int, card: Card): TrucoTableDealState {
        require(!state.isDealComplete && !state.hasPendingCall) { "Cannot play card right now" }
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        require(state.currentTrickPlays.none { it.first == seatIndex }) { "Seat $seatIndex already played in this trick" }
        val hand = state.hands.getValue(seatIndex)
        require(hand.any { it.id == card.id }) { "Card not in hand" }

        val updatedHands = state.hands.toMutableMap().apply { put(seatIndex, hand.filter { it.id != card.id }) }
        val plays = state.currentTrickPlays + (seatIndex to card)
        val ordered = state.hands.keys.sorted()

        if (plays.size < ordered.size) {
            val next = ordered[(ordered.indexOf(seatIndex) + 1) % ordered.size]
            return state.copy(hands = updatedHands, currentTrickPlays = plays, activeSeatIndex = next)
        }

        // Resolve completed trick
        val maxPow = plays.maxOf { trucoRankPower(it.second) }
        val topSeats = plays.filter { trucoRankPower(it.second) == maxPow }.map { it.first }
        // A parda only happens when the top rank is shared across opposing sides; if every
        // top card belongs to one side, the trick goes to that side (first such card played).
        val topSides = topSeats.map { trucoSideOf(state, it) }.toSet()
        val trickWinner = if (topSides.size == 1) topSeats.first() else -1
        val nextWinners = state.trickWinners + trickWinner
        val overallWinner = resolveTrucoWinner(nextWinners, state.manoSeat) { trucoSideOf(state, it) }
        val nextLeader = if (trickWinner >= 0) trickWinner else state.manoSeat

        return state.copy(
            hands = updatedHands,
            currentTrickPlays = emptyList(),
            trickWinners = nextWinners,
            activeSeatIndex = nextLeader,
            winnerSeat = overallWinner,
            lastNote = if (trickWinner >= 0) "Seat ${trickWinner + 1} won trick #${nextWinners.size}" else "Trick #${nextWinners.size} tied (Parda)",
            lastEvent = if (trickWinner >= 0) TrucoEvent.TrickWon(trickWinner, nextWinners.size) else TrucoEvent.TrickTied(nextWinners.size)
        )
    }

    fun callEnvido(state: TrucoTableDealState, seatIndex: Int): TrucoTableDealState {
        require(state.ruleset.boolRule("envidoEnabled", true)) { "Envido is disabled by House Rules" }
        require(!state.isDealComplete && !state.envidoPlayed && state.trickWinners.isEmpty() && !state.hasPendingCall) {
            "Envido only allowed on Trick 1"
        }
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        val ordered = state.hands.keys.sorted()
        val responder = ordered[(ordered.indexOf(seatIndex) + 1) % ordered.size]
        return state.copy(
            pendingEnvidoCaller = seatIndex,
            resumeSeatAfterCall = state.activeSeatIndex,
            activeSeatIndex = responder,
            lastNote = "Envido! (2 pts)",
            lastEvent = TrucoEvent.EnvidoCalled(seatIndex)
        )
    }

    fun callTrucoRaise(state: TrucoTableDealState, callerSeat: Int): TrucoTableDealState {
        require(canCallTrucoRaise(state, callerSeat)) { "Cannot raise Truco now" }
        val ordered = state.hands.keys.sorted()
        val responder = ordered[(ordered.indexOf(callerSeat) + 1) % ordered.size]
        return state.copy(
            pendingTrucoCaller = callerSeat,
            resumeSeatAfterCall = state.activeSeatIndex,
            activeSeatIndex = responder,
            lastNote = nextTrucoCallName(state.trucoLevel),
            lastEvent = TrucoEvent.TrucoRaised(callerSeat, state.trucoLevel)
        )
    }

    fun respondToTruco(state: TrucoTableDealState, responderSeat: Int, accept: Boolean): TrucoTableDealState {
        // Also resolve pending Envido Quiero / No Quiero via the same response buttons
        val envidoCaller = state.pendingEnvidoCaller
        if (envidoCaller != null) {
            require(responderSeat == state.activeSeatIndex) { "Not responder's turn" }
            val updatedBonus = state.bonusPointsBySeat.toMutableMap()
            val resumeSeat = state.resumeSeatAfterCall ?: envidoCaller
            return if (accept) {
                val ordered = state.hands.keys.sorted()
                val manoIdx = ordered.indexOf(state.manoSeat).coerceAtLeast(0)
                val manoPriorityOrder = ordered.indices.map { ordered[(manoIdx + it) % ordered.size] }
                val scores = manoPriorityOrder.associateWith { s ->
                    val cards = state.hands.getValue(s)
                    val played = state.currentTrickPlays.filter { it.first == s }.map { it.second }
                    PokerVyingEngine.trucoEnvidoScore(cards + played)
                }
                val maxScore = scores.values.max()
                // Ties go strictly to mano (earliest in manoPriorityOrder)
                val envidoWinner = manoPriorityOrder.first { scores.getValue(it) == maxScore }
                updatedBonus[envidoWinner] = (updatedBonus[envidoWinner] ?: 0) + 2
                state.copy(
                    envidoPlayed = true,
                    pendingEnvidoCaller = null,
                    resumeSeatAfterCall = null,
                    activeSeatIndex = resumeSeat,
                    bonusPointsBySeat = updatedBonus,
                    lastNote = "Quiero Envido! Seat ${envidoWinner + 1} wins with $maxScore (+2 pts)",
                    lastEvent = TrucoEvent.EnvidoAccepted(responderSeat, envidoWinner, maxScore)
                )
            } else {
                updatedBonus[envidoCaller] = (updatedBonus[envidoCaller] ?: 0) + 1
                state.copy(
                    envidoPlayed = true,
                    pendingEnvidoCaller = null,
                    resumeSeatAfterCall = null,
                    activeSeatIndex = resumeSeat,
                    bonusPointsBySeat = updatedBonus,
                    lastNote = "No Quiero Envido! Caller wins +1 pt",
                    lastEvent = TrucoEvent.EnvidoDeclined(responderSeat)
                )
            }
        }

        val caller = requireNotNull(state.pendingTrucoCaller) { "No pending Truco call" }
        require(responderSeat == state.activeSeatIndex) { "Not responder's turn" }
        val resumeSeat = state.resumeSeatAfterCall ?: caller
        return if (accept) {
            state.copy(
                trucoLevel = (state.trucoLevel + 1).coerceAtMost(4),
                pendingTrucoCaller = null,
                resumeSeatAfterCall = null,
                lastTrucoCallerSeat = caller,
                activeSeatIndex = resumeSeat,
                lastNote = "Quiero! Stakes raised to ${state.trucoLevel + 1} pts",
                lastEvent = TrucoEvent.TrucoAccepted(responderSeat, (state.trucoLevel + 1).coerceAtMost(4))
            )
        } else {
            state.copy(
                pendingTrucoCaller = null,
                resumeSeatAfterCall = null,
                winnerSeat = caller,
                lastNote = "No Quiero! Caller wins ${state.trucoLevel} pt(s)",
                lastEvent = TrucoEvent.TrucoDeclined(responderSeat, state.trucoLevel)
            )
        }
    }

    fun totalDealScores(state: TrucoTableDealState): Map<Int, Int> =
        state.hands.keys.associateWith { seat ->
            val winner = state.winnerSeat
            val onWinningSide = winner != null && trucoSideOf(state, seat) == trucoSideOf(state, winner)
            val trickPts = if (onWinningSide) state.trucoLevel else 0
            trickPts + (state.bonusPointsBySeat[seat] ?: 0)
        }

    /**
     * Returns a seat of the side that won the deal (the first seat of that side to win a
     * trick), counting trick wins by side so partners' tricks add up.
     */
    private fun resolveTrucoWinner(winners: List<Int>, manoSeat: Int, sideOf: (Int) -> Int): Int? {
        val counts = winners.filter { it >= 0 }.groupingBy(sideOf).eachCount()
        counts.entries.firstOrNull { it.value >= 2 }?.let { (side, _) ->
            return winners.first { it >= 0 && sideOf(it) == side }
        }
        if (winners.size >= 2) {
            if (winners[0] == -1 && winners[1] >= 0) return winners[1]
            if (winners[0] >= 0 && winners[1] == -1) return winners[0]
        }
        if (winners.size >= 3) {
            return winners.firstOrNull { it >= 0 } ?: manoSeat
        }
        return null
    }

    fun chooseAiCard(state: TrucoTableDealState, seatIndex: Int): Card {
        val hand = state.hands.getValue(seatIndex)
        val highestOnTable = state.currentTrickPlays.maxOfOrNull { trucoRankPower(it.second) } ?: -1
        val beaters = hand.filter { trucoRankPower(it) > highestOnTable }.sortedBy { trucoRankPower(it) }
        return beaters.firstOrNull() ?: hand.minBy { trucoRankPower(it) }
    }
}
