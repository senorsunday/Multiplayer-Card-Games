package com.cardgames.core.engine

import com.cardgames.core.deck.Card
import com.cardgames.core.families.CheatDealState
import com.cardgames.core.families.LayoutAddingEngine
import com.cardgames.core.families.PokerDealState
import com.cardgames.core.families.PokerRankingSystem
import com.cardgames.core.families.PokerVyingAiPlayer
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.games.TableGame
import com.cardgames.core.games.cribbageShow
import kotlin.random.Random

/**
 * What a hint suggests in the games that don't play their own [TableGame]. Everything here may only look at the
 * Seat's own cards and what lies open, never at a card its Player can't see.
 */
internal object MoveAdvice {

    // ---- Poker ----

    private fun lowGame(st: PokerDealState): PokerRankingSystem? =
        PokerRankingSystem.entries.firstOrNull { it.name == st.ruleset.stringRule("rankingSystem", "") }
            ?.takeIf { it == PokerRankingSystem.LOWBALL_A_TO_5 || it == PokerRankingSystem.LOWBALL_2_TO_7 || it == PokerRankingSystem.BADUGI }

    private fun low(c: Card, system: PokerRankingSystem) = if (c.rank == 14 && system != PokerRankingSystem.LOWBALL_2_TO_7) 1 else c.rank

    /** The cards worth keeping for a low hand: no pairs, nothing high, and in Badugi one of each suit. */
    private fun lowKeep(cards: List<Card>, system: PokerRankingSystem): List<Card> {
        val kept = mutableListOf<Card>()
        for (c in cards.sortedBy { low(it, system) }) {
            if (low(c, system) > 9 || kept.any { it.rank == c.rank || system == PokerRankingSystem.BADUGI && it.suit == c.suit }) continue
            kept += c
        }
        return kept
    }

    /** CHECK, CALL, RAISE or FOLD, from the share of the pot this hand would win against hands dealt at random. */
    fun pokerBet(st: PokerDealState, seat: Int): String {
        val me = st.seats.getValue(seat)
        val toCall = (st.currentBet - me.committedThisStreet).coerceAtLeast(0L)
        val rivals = st.activeUnfoldedSeats.count { it != seat }
        val share = pokerShare(st, seat)
        val fair = 1.0 / (rivals + 1)
        val mayRaise = st.raisesThisStreet < minOf(2, PokerVyingEngine.maxRaisesPerStreet(st.ruleset)) && me.stack > toCall
        return when {
            mayRaise && share > fair + (1 - fair) * 0.3 -> "RAISE"
            toCall == 0L -> "CHECK"
            // Whoever bets holds something better than random cards.
            share >= toCall.toDouble() / (st.totalPot + toCall) + 0.03 -> "CALL"
            else -> "FOLD"
        }
    }

    /** Deals the unseen cards out at random a few times and counts how much of the pot [seat] wins. */
    private fun pokerShare(st: PokerDealState, seat: Int): Double {
        val me = st.seats.getValue(seat)
        val rivals = st.activeUnfoldedSeats.filter { it != seat }.map { st.seats.getValue(it) }
        // In order of their ids, so that nothing of where they really lie is left.
        val unseen = (st.seats.values.filter { it.seatIndex != seat }.flatMap { it.holeCards } + st.remainingDeck + st.discardedMuck).sortedBy { it.id }
        val board = if (st.ruleset.stringRule("communitySchedule", "3,1,1").isBlank()) 0 else 5
        val own = st.ruleset.intRule("holeCardsPerSeat", 2) + st.ruleset.intRule("upCardsPerSeat", 0)
        val split = st.ruleset.stringRule("rankingSystem", "") == PokerRankingSystem.HI_LO_8_OR_BETTER.name
        val exact = PokerVyingEngine.effectiveExactHoleCards(st.ruleset)
        val random = Random(unseen.size)
        val rounds = 240 / (rivals.size + 1)
        var won = 0.0
        repeat(rounds) {
            val deck = unseen.shuffled(random).iterator()
            fun fill(cards: List<Card>, size: Int) = cards + List((size - cards.size).coerceAtLeast(0)) { deck.next() }
            val table = fill(st.communityCards, board)
            val hands = listOf(fill(me.holeCards + me.upCards, own)) + rivals.map { fill(it.upCards, own) }
            fun <T : Comparable<T>> mine(ranks: List<T?>): Double {
                val best = ranks.filterNotNull().max()
                val winners = ranks.count { it != null && it.compareTo(best) == 0 }
                return if (ranks[0]?.compareTo(best) == 0) 1.0 / winners else 0.0
            }
            val high = mine(hands.map { PokerVyingEngine.evaluateHand(it, table, st.ruleset) })
            val lows = if (split) hands.map { PokerVyingEngine.evaluateHiLoLowQualifier(it, table, exact) } else emptyList()
            won += if (lows.all { it == null }) high else (high + mine(lows)) / 2
        }
        return won / rounds
    }

    /** The cards to change, none to keep them all. */
    fun pokerDraw(st: PokerDealState, seat: Int): List<Card> {
        val system = lowGame(st) ?: return PokerVyingAiPlayer(10, Random(1)).chooseDrawDiscards(st, seat)
        val hand = st.seats.getValue(seat).holeCards
        return (hand - lowKeep(hand, system).toSet()).sortedByDescending { low(it, system) }.take(PokerVyingEngine.maxDrawDiscards(st.ruleset))
    }

    // ---- Cheat ----

    /** Whether [seat] should doubt the last claim: it can't be true, or it would win the Deal. */
    fun cheatDoubt(st: CheatDealState, seat: Int): Boolean {
        val claim = st.lastClaim ?: return false
        if (claim.claimantSeat == seat) return false
        if (st.pendingWinnerSeat != null) return true
        val packs = (st.hands.values.sumOf { it.size } + st.centerPile.size + 51) / 52
        return claim.actualCards.size + st.hands[seat].orEmpty().count { it.rank == claim.declaredRank } > 4 * packs
    }

    /** Every card of the rank asked for, or else a single card that is no use as part of a set. */
    fun cheatPlay(st: CheatDealState, seat: Int, max: Int): List<Card> {
        val hand = st.hands[seat].orEmpty()
        return hand.filter { it.rank == st.expectedRank }.take(max)
            .ifEmpty { listOfNotNull(hand.minByOrNull { c -> hand.count { it.rank == c.rank } }) }
    }

    // ---- Cribbage ----

    /** The card to lay away or peg; null when only "Go" is left. */
    fun cribbageCard(st: CribbageDealState, seat: Int): Card? {
        val hand = st.hands[seat].orEmpty()
        if (st.stage == CribbageStage.CRIB_DISCARD) {
            val unseen = (st.hands.values.flatten() + st.stock + st.crib).filter { it !in hand }.distinctBy { it.suit to it.rank }
            val keep = fours(hand).maxByOrNull { four -> unseen.sumOf { cribbageShow(four, it) } } ?: return hand.firstOrNull()
            return hand.firstOrNull { it !in keep }
        }
        return CribbageSubEngine.legalPlays(st, seat).maxByOrNull { c ->
            val total = st.pegTotal + LayoutAddingEngine.cribbageCardVal(c)
            val pile = st.pegPile + c
            val twins = pile.reversed().takeWhile { it.rank == c.rank }.size
            val points = (if (total == 15 || total == 31) 2 else 0) + twins * (twins - 1) + CribbageSubEngine.peggingRunPoints(pile)
            // Five and twenty-one leave the next Player an easy fifteen or thirty-one.
            points * 10.0 - (if (total == 5 || total == 21) 5.0 else 0.0) + LayoutAddingEngine.cribbageCardVal(c) * 0.1
        }
    }

    private fun fours(hand: List<Card>): List<List<Card>> =
        (0 until (1 shl hand.size)).filter { it.countOneBits() == 4 }.map { m -> hand.filterIndexed { i, _ -> m shr i and 1 == 1 } }

    // ---- Go Fish ----

    /** The rank to ask for and whom. */
    fun goFishAsk(st: GoFishDealState, seat: Int): Pair<Int, Int>? {
        val whom = GoFishSubEngine.askableSeats(st, seat)
        // Somebody who asked for a rank holds one; otherwise the biggest hand is the likeliest.
        fun target(rank: Int) = st.askedBy[rank]?.takeIf { it in whom } ?: whom.maxByOrNull { st.hands[it].orEmpty().size }
        val rank = st.pendingRank ?: GoFishSubEngine.chooseAiAsk(st, seat, 10, Random(1))?.first ?: return null
        return target(rank)?.let { rank to it }
    }
}
