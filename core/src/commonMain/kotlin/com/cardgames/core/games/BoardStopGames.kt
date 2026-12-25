package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import kotlin.random.Random

/** Chips on the pools of a board, kept from Deal to Deal. */
private fun boardFrom(carry: String, size: Int) = carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == size }?.toIntArray() ?: IntArray(size)

/**
 * Nain Jaune: play upwards from any card without minding suits for as long as you can, sweep the boxes of the five honours and
 * be the first to run out of cards.
 */
class YellowDwarfGame(s: GameSetup) : TableGame(s) {
    private val boxes = listOf("DIAMONDS" to 10, "CLUBS" to 11, "SPADES" to 12, "HEARTS" to 13, "DIAMONDS" to 7)
    private val board = boardFrom(s.carry, 5)
    private val row = mutableListOf<Card>()
    /** The last card's rank; 0 when a new row may start anywhere. */
    private var top = 0
    private var skipped = 0
    private val played = BooleanArray(n)
    private var firstTurn = true

    init {
        for (b in 0..4) { board[b] += (b + 1) * n; for (x in 0 until n) points[x] -= b + 1 }
        dealFrom(s.deck.toMutableList(), listOf(15, 12, 9, 8, 7, 6)[n - 3])
        turn = nextSeat(dealer)
    }

    private fun boxOf(c: Card) = boxes.indexOf(c.suit to c.rank)

    override fun options(seat: Int): List<Opt> =
        hands[seat].filter { top == 0 || low(it) == top + 1 }.map { Opt("CARD:${it.id}", Msg("playCard", it), listOf(it), button = false) } +
            if (top > 0) listOf(Opt("STOP", Msg("goWithout", RankRef(top + 1)))) else emptyList()

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "STOP") return stop(seat)
        val c = opt.cards.single()
        take(seat, opt.cards)
        if (top == 0) row.clear()
        row += c
        top = low(c)
        skipped = 0
        played[seat] = true
        log("playsCard", SeatRef(seat), c)
        val b = boxOf(c)
        if (b >= 0 && board[b] > 0) { points[seat] += board[b]; log("sweepsBox", SeatRef(seat), c, board[b]); board[b] = 0 }
        if (hands[seat].isEmpty()) return finish(seat)
        if (c.rank == 13) {
            for (x in 0 until n) if (x != seat) { points[x]--; points[seat]++ }
            log("kingPays", SeatRef(seat))
            top = 0
        } else if (hands[seat].none { low(it) == top + 1 }) stop(seat)
    }

    /** Hands the row to the next Player who can carry it on; if nobody can, whoever played last starts again. */
    private fun stop(seat: Int) {
        firstTurn = false
        log("goesWithout", SeatRef(seat), RankRef(top + 1))
        var x = seat
        while (++skipped < n) {
            x = nextSeat(x)
            if (hands[x].any { low(it) == top + 1 }) { turn = x; return }
        }
        // Everybody has been asked, so the row belongs to the last one who added to it.
        turn = nextSeat(x)
        top = 0
        skipped = 0
    }

    private fun finish(w: Int) {
        log("goesOut", SeatRef(w))
        val opera = firstTurn && played.count { it } == 1
        for (x in 0 until n) if (x != w) {
            val k = hands[x].sumOf { pips(it) } * if (rule("dwarfDoubles", true) && hands[x].any { boxOf(it) == 4 }) 2 else 1
            points[x] -= k
            points[w] += k
        }
        if (opera && rule("grandOpera", true)) { val all = board.sum(); points[w] += all; board.fill(0); log("grandOpera", SeatRef(w), all) }
        // An honour still held doubles what lies on its box.
        for (x in 0 until n) for (c in hands[x]) boxOf(c).let { b -> if (b >= 0 && board[b] > 0) { points[x] -= board[b]; log("doublesBox", SeatRef(x), c, board[b]); board[b] *= 2 } }
        over = true
        if (rule("dealsPerMatch", 5).let { it > 0 && s.dealNumber >= it }) champion = (0 until n).maxBy { s.scores[it] + points[it] }
    }

    override fun carryOut() = board.joinToString(",")
    override val target: Int? get() = null
    override fun table(viewer: Int) = row.takeLast(8)
    override fun status(viewer: Int) = Msg("dwarfStatus", SeatRef(turn), boxes.mapIndexed { i, b -> Msg("bonusScored", s.deck.first { it.suit == b.first && it.rank == b.second }, board[i]) })
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.singleOrNull() ?: return -5.0
        val rest = hands[seat] - c
        // How far the row runs in one's own hand, King bonus included.
        val run = generateSequence(low(c) + 1) { it + 1 }.takeWhile { r -> r <= 13 && rest.any { low(it) == r } }.count()
        return run * 2.0 + (if (low(c) + run == 13) 3.0 else 0.0) + (boxOf(c).let { if (it >= 0) 2.0 + board[it] * 0.5 else 0.0 }) + pips(c) * 0.1 - rest.count { low(it) == low(c) } * 0.3
    }
}

/** Poch: collect the pay suit's honours from the board, bet on the best set in hand, then race to be the first out of cards. */
class PochGame(s: GameSetup) : TableGame(s) {
    private enum class Pool { ACE, KING, QUEEN, JACK, TEN, MATRIMONY, SEQUENCE, POCH, CENTRE }

    private val board = boardFrom(s.carry, Pool.entries.size)
    private val turned: Card
    private val bets = IntArray(n)
    private val inBet = BooleanArray(n) { true }
    private var high = 0
    private var raises = 0
    private var waiting = 0
    private var betting = true
    private val row = mutableListOf<Card>()

    init {
        for (p in board.indices) board[p] += n
        for (x in 0 until n) points[x] -= board.size
        val d = s.deck.toMutableList()
        turned = d.removeAt(0)
        dealAll(d)
        log("trumpTurned", turned)
        collect()
        waiting = n
        turn = nextSeat(dealer)
    }

    override val trump get() = turned.suit
    override val phase get() = if (betting) GamePhase.BIDDING else GamePhase.PLAYING

    private fun win(x: Int, p: Pool) {
        if (board[p.ordinal] == 0) return
        points[x] += board[p.ordinal]
        log("winsPool", SeatRef(x), Msg("pool${p.name}"), board[p.ordinal])
        board[p.ordinal] = 0
    }

    private fun collect() {
        fun has(x: Int, r: Int) = hands[x].any { it.suit == turned.suit && it.rank == r }
        for (x in 0 until n) {
            for ((r, p) in listOf(14 to Pool.ACE, 13 to Pool.KING, 12 to Pool.QUEEN, 11 to Pool.JACK, 10 to Pool.TEN)) if (has(x, r)) win(x, p)
            if (has(x, 13) && has(x, 12)) win(x, Pool.MATRIMONY)
            if ((7..9).all { has(x, it) }) win(x, Pool.SEQUENCE)
        }
        if (turned.rank >= 10 && rule("turnedPaysDealer", false)) win(dealer, Pool.entries[14 - turned.rank])
    }

    /** The best set: more cards first, then the rank, then the pay suit among equal pairs. */
    private fun best(x: Int): Int = hands[x].groupBy { it.rank }.filter { it.value.size > 1 }.maxOfOrNull { (r, g) -> g.size * 100 + r * 2 + if (g.any { it.suit == turned.suit }) 1 else 0 } ?: 0

    override fun options(seat: Int): List<Opt> = when {
        !betting -> hands[seat].map { Opt("LEAD:${it.id}", Msg("playCard", it), listOf(it), button = false) }
        best(seat) == 0 -> listOf(Opt("PASS", Msg("pass"), strong = true))
        high == 0 -> listOf(Opt("PASS", Msg("pass"), strong = true)) + (1..3).map { Opt("BET:$it", Msg("betAmount", it)) }
        else -> listOf(Opt("FOLD", Msg("fold")), Opt("CALL", Msg("stayFor", high - bets[seat]), strong = true)) + if (raises < 3) (1..3).map { Opt("BET:${high + it}", Msg("raiseTo", high + it)) } else emptyList()
    }

    override fun apply(seat: Int, opt: Opt) {
        if (!betting) return lead(seat, opt.cards.single())
        when (opt.id.substringBefore(':')) {
            // Passing before any bet still leaves a pair in the running; without one there is nothing to come back for.
            "PASS" -> { if (best(seat) == 0) inBet[seat] = false; log("passes", SeatRef(seat)) }
            "FOLD" -> { inBet[seat] = false; log("folds", SeatRef(seat)) }
            "CALL" -> { pay(seat, high); log("callsBet", SeatRef(seat), high) }
            else -> {
                if (high > 0) raises++
                val to = opt.id.substringAfter(':').toInt()
                pay(seat, to)
                high = to
                log(if (raises == 0) "stakes" else "raisesTo", SeatRef(seat), to)
                waiting = inBet.count { it }
            }
        }
        waiting--
        if (waiting > 0 && (high == 0 || inBet.count { it } > 1)) { turn = nextSeat(seat) { inBet[it] }; return }
        settle()
    }
    private fun pay(x: Int, to: Int) { points[x] -= to - bets[x]; bets[x] = to }

    private fun settle() {
        betting = false
        turn = nextSeat(dealer)
        if (high == 0) { log("nobodyBets"); return }
        val left = (0 until n).filter { inBet[it] && bets[it] == high }
        val w = left.maxBy { best(it) }
        if (left.size > 1) for (x in left) log("showsHand", SeatRef(x), setName(x))
        points[w] += bets.sum()
        log("winsPot", SeatRef(w), bets.sum() + board[Pool.POCH.ordinal])
        win(w, Pool.POCH)
        turn = w
    }
    private fun setName(x: Int): Msg = best(x).let { Msg(when (it / 100) { 2 -> "pairOf"; 3 -> "threeKindOf"; else -> "fourKindOf" }, RankRef(it % 100 / 2)) }

    /** The next higher card of the suit follows by itself; the last one to add to the row leads again. */
    private fun lead(seat: Int, first: Card) {
        row.clear()
        var who = seat
        var c = first
        while (true) {
            take(who, listOf(c))
            row += c
            log("playsCard", SeatRef(who), c)
            if (hands[who].isEmpty()) return finish(who)
            val x = (0 until n).firstOrNull { y -> hands[y].any { it.suit == c.suit && it.rank == c.rank + 1 } } ?: break
            c = hands[x].first { it.suit == c.suit && it.rank == c.rank + 1 }
            who = x
        }
        log("runStops", c)
        turn = who
    }

    private fun finish(w: Int) {
        log("goesOut", SeatRef(w))
        win(w, Pool.CENTRE)
        for (x in 0 until n) if (x != w) { points[x] -= hands[x].size; points[w] += hands[x].size }
        over = true
        if (rule("dealsPerMatch", 5).let { it > 0 && s.dealNumber >= it }) champion = (0 until n).maxBy { s.scores[it] + points[it] }
    }

    override fun carryOut() = board.joinToString(",")
    override val target: Int? get() = null
    override fun table(viewer: Int) = row.ifEmpty { listOf(turned) }
    override fun status(viewer: Int) = if (betting) Msg("pochBetStatus", SeatRef(turn), board[Pool.POCH.ordinal], high) else Msg("pochStatus", SeatRef(turn), SuitRef(turned.suit), board[Pool.CENTRE.ordinal])
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), if (betting && high > 0) (if (inBet[it]) Msg("bonusScored", Msg("cardCount", hands[it].size), bets[it]) else Msg("foldedNote")) else Msg("cardCount", hands[it].size)) }
    override fun handView(viewer: Int) = hands[viewer].sortedWith(compareBy({ it.suit }, { it.rank }))
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val b = best(seat)
        val power = if (b >= 300) 4.0 else if (b >= 226) 2.2 else if (b >= 220) 1.0 else -0.5
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "FOLD" -> (high - bets[seat]) * 0.6
            "CALL" -> power + board[Pool.POCH.ordinal] * 0.08
            "BET" -> power * 1.2 - (opt.id.substringAfter(':').toInt() - high) * 0.4 * (if (b >= 300) -0.5 else 1.0) - (if (high > 0) 1.5 else 0.0)
            else -> opt.cards[0].let { c ->
                // Aces, and cards just below one already out, keep the lead at home; a long suit at home empties the hand.
                val own = generateSequence(c.rank + 1) { it + 1 }.takeWhile { r -> hands[seat].any { it.suit == c.suit && it.rank == r } }.count()
                own * 2.0 + (if (c.rank + own == 14 || c.suit == turned.suit && c.rank + own + 1 == turned.rank) 2.0 else 0.0) - (if (hands[seat].any { it.suit == c.suit && it.rank == c.rank - 1 }) 1.0 else 0.0)
            }
        }
    }
}

private val boardDeals = GameRules.pick("dealsPerMatch", 5, listOf(3, 5, 8, 0), "Deals per Match", "Deals before the Match ends. 0 plays on until you stop.")

internal val boardStopGames: Map<String, GameSpec> = mapOf(
    "yellow-dwarf" to GameSpec(houseRules = listOf(boardDeals,
        GameRules.flag("dwarfDoubles", true, "Dwarf Pays Double", "Whoever still holds the 7 of Diamonds at the end pays the winner twice."),
        GameRules.flag("grandOpera", true, "Grand Opera", "Going out on the very first turn also sweeps every box on the board."))) { YellowDwarfGame(it) },
    "poch" to GameSpec(deck = { _, _ -> DeckSystemIds.STRIPPED_32 }, houseRules = listOf(boardDeals,
        GameRules.flag("turnedPaysDealer", false, "Turned Card Pays the Dealer", "If the turned-up card is an honour, the dealer takes its pool."))) { PochGame(it) }
)
