package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Noddy, the two-handed ancestor of Cribbage: three cards and the turn-up are counted first, then the hands are played out once
 * towards 31. Every point is pegged as it is made, and the first to reach the target wins there and then.
 */
class NoddyGame(s: GameSetup) : TableGame(s) {
    private val turnUp: Card
    private val pile = mutableListOf<Card>()
    private var count = 0
    private var last = -1

    init {
        val d = s.deck.toMutableList()
        dealFrom(d, 3)
        turnUp = d.removeAt(d.size - 1)
        log("trumpTurned", turnUp)
        turn = nextSeat(dealer)
        if (turnUp.rank == 11) peg(turn, 2, Msg("noddyKnave"))
        for (x in listOf(turn, dealer)) if (!over) {
            if (hands[x].any { it.rank == 11 && it.suit == turnUp.suit }) peg(x, 1, Msg("noddyKnave"))
            val k = show(hands[x] + turnUp)
            if (k > 0) peg(x, k, Msg("noddyHand"))
        }
    }

    private fun peg(x: Int, k: Int, why: Msg) {
        if (over) return
        points[x] += k
        log("scoresFor", SeatRef(x), k, why)
        if (target.let { it != null && s.scores[x] + points[x] >= it }) { champion = x; over = true }
    }

    private fun total(sum: Int, size: Int) = when {
        sum == 15 && size >= 2 -> 2
        sum == 25 && size >= 3 -> size
        sum == 31 && size >= 4 -> size
        else -> 0
    }
    private fun run(size: Int) = when (size) { 3 -> 2; 4 -> 4; in 5..13 -> size; else -> 0 }

    /** The hand with the turn-up: totals, pairs, runs and a flush, each different set of cards counting for itself. */
    private fun show(h: List<Card>): Int {
        var k = 0
        for (m in 1 until (1 shl h.size)) h.filterIndexed { i, _ -> m shr i and 1 == 1 }.let { g -> k += total(g.sumOf { pips(it) }, g.size) }
        k += h.groupBy { it.rank }.values.sumOf { it.size * (it.size - 1) }
        val by = h.groupBy { low(it) }.mapValues { it.value.size }
        for (len in h.size downTo 3) {
            val starts = (1..13).filter { r -> (0 until len).all { by.containsKey(r + it) } }
            if (starts.isEmpty()) continue
            k += starts.sumOf { r -> (0 until len).fold(1) { a, i -> a * by.getValue(r + i) } * run(len) }
            break
        }
        h.groupBy { it.suit }.values.maxOf { it.size }.let { if (it >= 3) k += it }
        return k
    }

    /** What the newest card makes with the ones just before it. */
    private fun pegging(p: List<Card>, sum: Int): Int {
        var k = total(sum, p.size)
        val same = p.asReversed().takeWhile { it.rank == p.last().rank }.size
        k += same * (same - 1)
        (p.size downTo 3).firstOrNull { len -> p.takeLast(len).map { low(it) }.sorted().let { r -> r.zipWithNext().all { (a, b) -> b == a + 1 } } }?.let { k += run(it) }
        val flush = p.asReversed().takeWhile { it.suit == p.last().suit }.size
        if (flush >= 3) k += flush
        return k
    }

    private fun can(x: Int) = hands[x].any { count + pips(it) <= 31 }
    override fun options(seat: Int) = hands[seat].filter { count + pips(it) <= 31 }.map { Opt("CARD:${it.id}", Msg("playCard", it), listOf(it), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        val c = opt.cards.single()
        take(seat, opt.cards)
        pile += c
        count += pips(c)
        last = seat
        log("playsCard", SeatRef(seat), c)
        val k = pegging(pile, count)
        if (k > 0) peg(seat, k, Msg("noddyPlay"))
        if (over) return
        turn = nextSeat(seat)
        if (can(turn)) return
        if (can(seat)) { log("saysGo", SeatRef(turn)); turn = seat; return }
        peg(seat, if (count == 31) 2 else 1, Msg(if (count == 31) "noddyHitter" else "noddyLast"))
        over = true
    }

    override val target: Int? get() = rule("matchTarget", 31).takeIf { it > 0 }
    override val trump get() = turnUp.suit
    override fun table(viewer: Int) = listOf(turnUp) + pile
    override fun piles(viewer: Int) = listOf(CardPile(listOf(turnUp), Msg("pileTurnedUp")))
    override fun status(viewer: Int) = Msg("noddyStatus", SeatRef(turn), count)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun handView(viewer: Int) = hands[viewer].sortedBy { low(it) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to Msg("pointsNote", points[seat])
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards[0]
        val sum = count + pips(c)
        val gift = (1..13).maxOf { r -> val v = minOf(r, 10); if (sum + v > 31) 0 else total(sum + v, pile.size + 2) + if (r == low(c)) 2 else 0 }
        return pegging(pile + c, sum) * 1.5 - gift * 0.35 + (if (sum == 31) 2.0 else 0.0) + pips(c) * 0.03
    }
}

internal val noddyGames: Map<String, GameSpec> = mapOf(
    "noddy" to GameSpec(houseRules = listOf(GameRules.target(31, 31, 61, 0))) { NoddyGame(it) }
)
