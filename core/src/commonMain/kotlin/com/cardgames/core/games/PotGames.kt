package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.families.EvaluatedHand
import com.cardgames.core.families.PokerVyingEngine
import kotlin.random.Random

/** Chip games with a shared pot: antes, betting rounds with side pots, and a showdown. */
abstract class PotGame(s: GameSetup) : TableGame(s) {
    protected val ante = rule("ante", 5)
    /** Chips each Seat has put in this Deal. */
    protected val paid = IntArray(n)
    protected val folded = BooleanArray(n) { !inPlay(it) }
    private val street = IntArray(n)
    protected var toCall = 0
        private set
    private var minRaise = ante
    private var raises = 0
    private val acted = BooleanArray(n)
    protected var betting = false
        private set

    /** Chips left in the pot by an earlier round of this Deal; everyone still in plays for them. */
    protected var dead = 0
        private set
    /** The smallest opening bet. */
    protected open val betUnit get() = ante * 2
    /** Whether anyone has bet or raised in this round. */
    protected val raised get() = raises > 0

    protected fun stack(x: Int) = (s.stacks[x] + points[x] - paid[x]).toInt()
    protected val pot get() = dead + paid.sum()

    /** Leaves the whole pot on the table for a new round between the Players still in. */
    protected fun bankPot() {
        for (x in 0 until n) { points[x] -= paid[x]; dead += paid[x]; paid[x] = 0 }
    }

    /** A forced or blind bet that opens the round; [counts] is what it is worth towards calling. */
    protected fun post(x: Int, amount: Int, counts: Int = amount) {
        val k = pay(x, amount)
        street[x] += counts - amount
        toCall = maxOf(toCall, counts)
        minRaise = maxOf(minRaise, amount)
        log("postsBlind", SeatRef(x), k)
    }
    protected fun standing() = (0 until n).filter { !folded[it] }

    protected fun pay(x: Int, amount: Int): Int {
        val k = minOf(amount, stack(x)).coerceAtLeast(0)
        paid[x] += k
        street[x] += k
        return k
    }

    protected fun takeAntes() {
        for (x in liveSeats) pay(x, ante)
        street.fill(0)
        log("anteEach", ante)
    }

    private fun open(x: Int) = !folded[x] && stack(x) > 0
    private fun owes(x: Int) = open(x) && (!acted[x] || street[x] < toCall)

    /** Starts a betting round with [first] to speak; false when no two Players can still bet. */
    protected fun startBetting(first: Int): Boolean {
        street.fill(0)
        acted.fill(false)
        toCall = 0
        raises = 0
        minRaise = betUnit
        if ((0 until n).count { open(it) } < 2) return false
        betting = true
        turn = if (open(first)) first else nextSeat(first) { open(it) }
        return true
    }

    protected fun bettingOptions(x: Int): List<Opt> = buildList {
        val owed = toCall - street[x]
        val have = stack(x)
        if (owed > 0) add(Opt("FOLD", Msg("fold")))
        add(Opt("CALL", if (owed <= 0) Msg("check") else Msg("callFor", minOf(owed, have)), strong = true))
        val others = (0 until n).any { it != x && open(it) }
        if (have > owed && raises < rule("maxRaises", 4) && others) {
            val after = pot + owed
            val limit = rule("bettingLimit", "NO_LIMIT")
            val sizes = when (limit) {
                "FIXED_LIMIT" -> listOf(minRaise)
                "POT_LIMIT" -> listOf(minRaise, after / 2, after)
                else -> listOf(minRaise, after / 2, after, have - owed)
            }
            for (r in sizes.map { minOf(maxOf(it, minOf(minRaise, have - owed)), have - owed) }.distinct().sorted())
                add(Opt("RAISE:$r", if (r == have - owed) Msg("allInFor", owed + r) else if (toCall == 0) Msg("betAmount", r) else Msg("raiseBy", r)))
        }
    }

    protected fun applyBet(x: Int, opt: Opt) {
        acted[x] = true
        val owed = toCall - street[x]
        when (opt.id.substringBefore(':')) {
            "FOLD" -> { folded[x] = true; log("folds", SeatRef(x)) }
            "CALL" -> if (owed > 0) log("callsBet", SeatRef(x), pay(x, owed)) else log("checks", SeatRef(x))
            else -> {
                val r = opt.id.substringAfter(':').toInt()
                pay(x, owed + r)
                if (rule("bettingLimit", "NO_LIMIT") != "FIXED_LIMIT") minRaise = maxOf(minRaise, r)
                toCall = street[x]
                raises++
                log("raisesTo", SeatRef(x), toCall)
            }
        }
        val next = (1..n).map { (x + it) % n }.firstOrNull { owes(it) }
        if (standing().size < 2 || next == null) {
            betting = false
            street.fill(0)
            bettingDone()
        } else turn = next
    }

    protected abstract fun bettingDone()

    /** Hands every pot to its best hands; with several [scores] the pot is split between them. */
    protected fun settlePots(scores: List<(Int) -> Comparable<*>?>) {
        for (x in 0 until n) points[x] -= paid[x]
        val levels = standing().map { paid[it] }.distinct().sorted()
        var below = 0
        for ((i, level) in levels.withIndex()) {
            // Folded chips above the last standing level belong to the last pot.
            val upTo = if (i == levels.size - 1) Int.MAX_VALUE else level
            val amount = paid.sumOf { (minOf(it, upTo) - below).coerceAtLeast(0) } + if (i == 0) dead else 0
            below = level
            val rivals = standing().filter { paid[it] >= level }
            val winners = scores.map { score -> best(rivals, score) }.filter { it.isNotEmpty() }
            var share = amount
            for ((k, w) in winners.withIndex()) {
                val part = if (k == winners.size - 1) share else (amount + 1) / winners.size
                share -= part
                // Odd chips go to the first winners left of the dealer.
                val order = (1..n).map { (dealer + it) % n }.filter { it in w }
                for ((j, x) in order.withIndex()) points[x] += part / w.size + if (j < part % w.size) 1 else 0
                log("winsPotOf", order.map { SeatRef(it) }, part)
            }
        }
        over = true
    }

    @Suppress("UNCHECKED_CAST")
    private fun best(rivals: List<Int>, score: (Int) -> Comparable<*>?): List<Int> {
        val got = rivals.mapNotNull { x -> score(x)?.let { x to it as Comparable<Any> } }
        val top = got.maxWithOrNull { a, b -> a.second.compareTo(b.second) } ?: return emptyList()
        return got.filter { it.second.compareTo(top.second) == 0 }.map { it.first }
    }

    override val unit get() = "chips"
    override val target: Int? get() = null

    /** [strength] from 0 to 1 is how good the hand looks for this street. */
    protected fun betValue(x: Int, opt: Opt, strength: Double, rng: Random): Double {
        val owed = (toCall - street[x]).coerceAtMost(stack(x)).coerceAtLeast(0)
        val bluff = if (rng.nextInt(12) == 0) 0.35 else 0.0
        val p = (strength + bluff).coerceIn(0.0, 0.98)
        val rivals = standing().size - 1
        // More rivals, less chance that a middling hand holds up.
        val win = kotlin.math.exp(kotlin.math.ln(p.coerceAtLeast(0.001)) * (0.7 + 0.3 * rivals))
        return when (opt.id.substringBefore(':')) {
            "FOLD" -> 0.0
            "CALL" -> win * (pot + owed) - owed
            else -> {
                val r = opt.id.substringAfter(':').toInt()
                win * (pot + owed) - owed + (win - 0.62) * minOf(r, pot) * 1.4 - (if (win < 0.93) (r - pot).coerceAtLeast(0) * 0.4 else 0.0)
            }
        } / (ante * 4.0)
    }
}

/** What happens in turn during a poker Deal. */
sealed interface Beat {
    data class Deal(val down: Int, val up: Int = 0) : Beat
    /** Turns up these places of the board. */
    data class Board(val places: List<Int>) : Beat
    data object Bet : Beat
    data class Pass(val count: Int) : Beat
    /** Players fix the order in which [keep] cards will be turned up; the others are thrown away. */
    data class Order(val keep: Int) : Beat
    data object Roll : Beat
    data object Draw : Beat
    /** Everybody throws away one hole card. */
    data object Shed : Beat
}

enum class PokerKind { ANACONDA, BULL, FOLLOW_QUEEN, BASEBALL, IRON_CROSS, CINCINNATI, SVITEN, MANILA, PINEAPPLE, COURCHEVEL }

/** Poker games with their own streets: passing, rolling, wild ranks that change, crossed boards and split pots. */
class StreetPokerGame(s: GameSetup, private val kind: PokerKind) : PotGame(s) {
    private val stock = s.deck.toMutableList()
    private val thrown = mutableListOf<Card>()
    private val board = mutableListOf<Card>()
    private val shown = mutableSetOf<Int>()
    private val up = mutableSetOf<Int>()
    private val order = List(n) { mutableListOf<Card>() }
    private val passing = List(n) { mutableListOf<Card>() }
    private val script: List<Beat>
    private var at = -1
    private val pending = mutableListOf<Int>()
    /** Sviten: the face-up replacement a one-card draw may still refuse. */
    private var offer: Card? = null
    /** Baseball: Seats that must match the pot for a face-up 3 or fold. */
    private val price = mutableListOf<Int>()
    private var wildRanks = setOf<Int>()
    private var lastUpWasQueen = false
    private val hiLo = rule("hiLoSplit", kind == PokerKind.BULL)
    private val blinds get() = kind == PokerKind.PINEAPPLE || kind == PokerKind.COURCHEVEL
    private val eightLow get() = blinds
    private var beforeFirstBet = true
    override val betUnit get() = if (blinds) rule("bigBlind", 10) else super.betUnit

    init {
        script = when (kind) {
            PokerKind.ANACONDA -> listOf(Beat.Deal(7), Beat.Bet, Beat.Pass(3), Beat.Bet, Beat.Pass(2), Beat.Bet, Beat.Pass(1), Beat.Order(5)) + List(4) { listOf(Beat.Roll, Beat.Bet) }.flatten()
            PokerKind.BULL -> listOf(Beat.Deal(3), Beat.Order(3), Beat.Bet) + List(4) { listOf(Beat.Deal(0, 1), Beat.Bet) }.flatten() + List(2) { listOf(Beat.Roll, Beat.Bet) }.flatten() + Beat.Roll
            PokerKind.FOLLOW_QUEEN, PokerKind.BASEBALL -> listOf(Beat.Deal(2, 1), Beat.Bet) + List(3) { listOf(Beat.Deal(0, 1), Beat.Bet) }.flatten() + Beat.Deal(1) + Beat.Bet
            // Board places: 0 left, 1 right, 2 top, 3 bottom, 4 the shared centre.
            PokerKind.IRON_CROSS -> listOf(Beat.Deal(rule("holeCardsPerSeat", 4)), Beat.Bet) + (0..4).flatMap { listOf(Beat.Board(listOf(it)), Beat.Bet) }
            PokerKind.CINCINNATI -> listOf(Beat.Deal(5), Beat.Bet) + (0..4).flatMap { listOf(Beat.Board(listOf(it)), Beat.Bet) }
            PokerKind.SVITEN -> listOf(Beat.Deal(5), Beat.Bet, Beat.Board(listOf(0, 1, 2)), Beat.Bet, Beat.Draw, Beat.Bet, Beat.Board(listOf(3)), Beat.Bet, Beat.Board(listOf(4)), Beat.Bet)
            PokerKind.MANILA -> listOf(Beat.Deal(2)) + (0..4).flatMap { listOf(Beat.Board(listOf(it)), Beat.Bet) }
            PokerKind.PINEAPPLE -> {
                val shed = rule("pineappleDiscard", "AFTER_FLOP")
                listOf(Beat.Deal(3)) + (if (shed == "BEFORE_FLOP") listOf(Beat.Shed) else emptyList()) + Beat.Bet + Beat.Board(listOf(0, 1, 2)) + Beat.Bet +
                    (if (shed == "AFTER_FLOP") listOf(Beat.Shed) else emptyList()) + listOf(Beat.Board(listOf(3)), Beat.Bet, Beat.Board(listOf(4)), Beat.Bet)
            }
            // Courchevel turns up the first card of the flop before anybody bets.
            PokerKind.COURCHEVEL -> (if (rule("courchevelSpitCard", true)) listOf(Beat.Deal(5), Beat.Board(listOf(0)), Beat.Bet, Beat.Board(listOf(1, 2))) else listOf(Beat.Deal(5), Beat.Bet, Beat.Board(listOf(0, 1, 2)))) +
                listOf(Beat.Bet, Beat.Board(listOf(3)), Beat.Bet, Beat.Board(listOf(4)), Beat.Bet)
        }
        if (!blinds) takeAntes()
        if (kind in setOf(PokerKind.IRON_CROSS, PokerKind.CINCINNATI, PokerKind.SVITEN, PokerKind.MANILA, PokerKind.PINEAPPLE, PokerKind.COURCHEVEL)) repeat(5) { board += stock.removeAt(stock.size - 1) }
        if (kind == PokerKind.BASEBALL) wildRanks = setOf(3, 9)
        if (kind == PokerKind.FOLLOW_QUEEN) wildRanks = setOf(12)
        advance()
    }

    private val beat get() = script[at]
    private fun first() = nextSeat(dealer) { !folded[it] }

    private fun advance() {
        while (!over) {
            if (standing().size < 2 || ++at >= script.size) return showdown()
            when (val b = beat) {
                is Beat.Deal -> if (deal(b)) return
                is Beat.Board -> {
                    shown += b.places
                    for (i in b.places) log("boardCard", board[i])
                    setBoardWilds()
                }
                Beat.Bet -> if (blinds && beforeFirstBet) { beforeFirstBet = false; if (openWithBlinds()) return } else if (startBetting(leader())) return
                Beat.Roll -> for (x in standing()) order[x].firstOrNull { it.id !in up }?.let { up += it.id; log("turnsUp", SeatRef(x), it) }
                else -> {
                    pending.clear()
                    pending += (1..n).map { (dealer + it) % n }.filter { !folded[it] }
                    turn = pending[0]
                    return
                }
            }
        }
    }

    /** Small and big blind left of the dealer; with two Players the dealer posts the small one. */
    private fun openWithBlinds(): Boolean {
        val small = if (standing().size == 2) nextSeat(dealer - 1 + n) { !folded[it] } else first()
        val big = nextSeat(small) { !folded[it] }
        val go = startBetting(nextSeat(big) { !folded[it] })
        post(small, betUnit / 2)
        post(big, betUnit)
        if (go && stack(turn) == 0) turn = nextSeat(turn) { !folded[it] && stack(it) > 0 }
        return go
    }

    private fun setBoardWilds() {
        wildRanks = when (kind) {
            PokerKind.CINCINNATI -> if (rule("cincinnatiWild", "MIDDLE") == "LOWEST") setOf(board.filterIndexed { i, _ -> i in shown }.minOf { it.rank }) else if (2 in shown) setOf(board[2].rank) else emptySet()
            PokerKind.IRON_CROSS -> if (rule("wildCenter", false) && 4 in shown) setOf(board[4].rank) else emptySet()
            else -> wildRanks
        }
    }

    /** The best cards showing speak first once any are up. */
    private fun leader(): Int {
        val open = standing().filter { x -> hands[x].any { it.id in up } }
        if (open.isEmpty()) return first()
        return (1..n).map { (dealer + it) % n }.filter { it in open }.maxBy { x -> showing(hands[x].filter { it.id in up }) }
    }

    private fun showing(cards: List<Card>) = cards.groupBy { it.rank }.entries.sortedWith(compareByDescending<Map.Entry<Int, List<Card>>> { it.value.size }.thenByDescending { it.key })
        .take(2).fold(0) { a, e -> a * 100 + e.value.size * 20 + e.key }

    /** Deals a street; true when a Player has to decide something before going on. */
    private fun deal(b: Beat.Deal): Boolean {
        repeat(b.down) { for (i in 1..n) give((dealer + i) % n, false) }
        repeat(b.up) { for (i in 1..n) give((dealer + i) % n, true) }
        if (price.isEmpty()) return false
        turn = price[0]
        return true
    }

    private fun give(x: Int, faceUp: Boolean) {
        if (folded[x] || stock.isEmpty()) return
        val c = stock.removeAt(stock.size - 1)
        hands[x] += c
        if (!faceUp) return
        up += c.id
        log("dealtUp", SeatRef(x), c)
        when (kind) {
            PokerKind.FOLLOW_QUEEN -> {
                // The card after a face-up Queen names the wild rank; a Queen that comes last leaves only Queens wild.
                if (c.rank == 12) { lastUpWasQueen = true; wildRanks = if (rule("lastQueenKillsWilds", true)) emptySet() else setOf(12) }
                else if (lastUpWasQueen) { lastUpWasQueen = false; wildRanks = setOf(12, c.rank); log("nowWild", RankRef(c.rank)) }
            }
            PokerKind.BASEBALL -> when (c.rank) {
                3 -> if (rule("payForThrees", true)) price += x
                4 -> if (stock.isNotEmpty()) { hands[x] += stock.removeAt(stock.size - 1); log("bonusCard", SeatRef(x)) }
            }
            else -> {}
        }
    }

    override fun bettingDone() = advance()

    override fun options(seat: Int): List<Opt> {
        if (betting) return bettingOptions(seat)
        if (price.isNotEmpty()) return listOf(Opt("MATCH", Msg("matchPot", minOf(pot, stack(seat))), strong = true), Opt("QUIT", Msg("fold")))
        return when (val b = beat) {
            is Beat.Pass -> hands[seat].filter { it !in passing[seat] }.map { Opt("GIVE:${it.id}", Msg("passCard", it), listOf(it), button = false) }
            is Beat.Shed -> hands[seat].map { Opt("SHED:${it.id}", Msg("discardCard", it), listOf(it), button = false) }
            is Beat.Order -> hands[seat].filter { it !in order[seat] }.map { Opt("NEXT:${it.id}", Msg("turnUpNth", it, order[seat].size + 1), listOf(it), button = false) }
            else -> offer?.let { listOf(Opt("ACCEPT", Msg("keepCard", it), strong = true), Opt("REFUSE", Msg("refuseCard", it))) }
                ?: (listOf(Opt("STAND", Msg("standPat"), strong = true)) + hands[seat].map { exchange(listOf(it)) })
        }
    }

    private fun exchange(cards: List<Card>) = Opt("DRAW", Msg("exchangeCards", cards.size), cards, button = false)

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = when {
        betting || price.isNotEmpty() || offer != null -> super.pickSizes(seat, listed)
        beat == Beat.Draw -> (1..5).toSet()
        else -> super.pickSizes(seat, listed) + setOfNotNull((beat as? Beat.Pass)?.count?.takeIf { passing[seat].isEmpty() })
    }
    override fun match(seat: Int, cards: List<Card>): List<Opt> = when {
        !betting && price.isEmpty() && beat == Beat.Draw && offer == null -> if (cards.size in 1..5) listOf(exchange(cards)) else emptyList()
        // Several cards may be picked at once for a pass.
        !betting && price.isEmpty() && beat is Beat.Pass && cards.size > 1 -> if (cards.size == (beat as Beat.Pass).count && passing[seat].isEmpty()) listOf(Opt("GIVEALL", Msg("passCards", cards.size), cards, button = false)) else emptyList()
        else -> super.match(seat, cards)
    }

    override fun apply(seat: Int, opt: Opt) {
        if (betting) return applyBet(seat, opt)
        if (price.isNotEmpty()) {
            price.removeAt(0)
            if (opt.id == "MATCH") log("matchesPot", SeatRef(seat), pay(seat, pot)) else { folded[seat] = true; log("folds", SeatRef(seat)) }
            if (price.isNotEmpty()) turn = price[0] else advance()
            return
        }
        when (val b = beat) {
            is Beat.Pass -> {
                passing[seat] += opt.cards
                if (passing[seat].size == b.count) nextPending {
                    for (x in standing()) hands[x].removeAll(passing[x])
                    for (x in standing()) hands[nextSeat(x) { !folded[it] }] += passing[x]
                    passing.forEach { it.clear() }
                    log("cardsPassed", b.count)
                }
            }
            is Beat.Order -> {
                order[seat] += opt.cards
                if (order[seat].size == b.keep || order[seat].size == hands[seat].size - 1 && b.keep == hands[seat].size) {
                    if (order[seat].size < b.keep) order[seat] += hands[seat].first { it !in order[seat] }
                    if (hands[seat].size > b.keep) hands[seat].retainAll(order[seat])
                    nextPending { }
                }
            }
            is Beat.Shed -> { take(seat, opt.cards); thrown += opt.cards; log("throwsOne", SeatRef(seat)); nextPending { } }
            else -> when (opt.id) {
                "DRAW" -> {
                    take(seat, opt.cards)
                    log("exchanges", SeatRef(seat), opt.cards.size)
                    // A single card comes face up and may be refused once for the next, unseen one.
                    if (opt.cards.size == 1) { offer = replacement(); log("dealtUp", SeatRef(seat), offer!!) }
                    else { repeat(opt.cards.size) { hands[seat] += replacement() }; thrown += opt.cards; nextPending { } }
                }
                "ACCEPT", "REFUSE" -> {
                    hands[seat] += if (opt.id == "ACCEPT") offer!!.also { up += it.id } else { val no = offer!!; replacement().also { thrown += no } }
                    offer = null
                    nextPending { }
                }
                else -> { log("standsPat", SeatRef(seat)); nextPending { } }
            }
        }
    }

    /** Discards come back in once the stock runs out. */
    private fun replacement(): Card {
        if (stock.isEmpty()) { stock += thrown.shuffled(s.rng); thrown.clear() }
        return stock.removeAt(stock.size - 1)
    }

    private fun nextPending(done: () -> Unit) {
        pending.removeAt(0)
        if (pending.isNotEmpty()) turn = pending[0] else { done(); advance() }
    }

    private fun wildly(cards: List<Card>) = cards.map { if (it.rank in wildRanks) it.copy(suit = "JOKER", rank = 15) else it }
    private fun high(cards: List<Card>): EvaluatedHand = pokerRank(wildly(cards), rules = mapOf("jokersWild" to "true"))
    private fun open() = board.filterIndexed { i, _ -> i in shown }

    private fun highOf(x: Int): EvaluatedHand = when (kind) {
        PokerKind.IRON_CROSS -> maxOf(high(hands[x] + board[0] + board[4] + board[1]), high(hands[x] + board[2] + board[4] + board[3]))
        PokerKind.CINCINNATI -> high(hands[x] + board)
        PokerKind.MANILA -> pokerRank(hands[x], board, mapOf("exactHoleCards" to "2", "rankingSystem" to "SHORT_DECK_6_PLUS"))
        PokerKind.PINEAPPLE -> twos(x).maxOf { pokerRank(it, board) }
        PokerKind.COURCHEVEL -> omaha(x)
        else -> high(hands[x])
    }

    /** Low hands compare the other way round: Aces low, straights and flushes ignored. */
    private class Low(val v: List<Int>) : Comparable<Low> {
        override fun compareTo(other: Low): Int {
            for (i in 0 until minOf(v.size, other.v.size)) if (v[i] != other.v[i]) return other.v[i].compareTo(v[i])
            return other.v.size.compareTo(v.size)
        }
    }

    private fun lowOf(x: Int): Low = when (kind) {
        PokerKind.IRON_CROSS -> maxOf(Low(PokerVyingEngine.evaluateAceToFiveLow(hands[x] + board[0] + board[4] + board[1])), Low(PokerVyingEngine.evaluateAceToFiveLow(hands[x] + board[2] + board[4] + board[3])))
        else -> Low(PokerVyingEngine.evaluateAceToFiveLow(hands[x] + board))
    }

    /** Tahoe keeps all three hole cards but plays at most two of them. */
    private fun twos(x: Int) = if (hands[x].size <= 2) listOf(hands[x].toList()) else hands[x].map { hands[x] - it }

    private fun lowEight(x: Int): EvaluatedHand? = if (kind == PokerKind.COURCHEVEL) PokerVyingEngine.evaluateHiLoLowQualifier(hands[x], board, 2)
        else twos(x).mapNotNull { PokerVyingEngine.evaluateHiLoLowQualifier(it, board) }.maxOrNull()

    private fun omaha(x: Int) = pokerRank(hands[x], board, mapOf("exactHoleCards" to "2"))

    private fun showdown() {
        if (standing().size == 1) return settlePots(listOf { _: Int -> 0 })
        shown += board.indices
        setBoardWilds()
        settlePots(when {
            kind == PokerKind.SVITEN -> listOf({ x: Int -> pokerRank(hands[x]) }, { x: Int -> omaha(x) })
            hiLo && eightLow -> listOf({ x: Int -> highOf(x) }, { x: Int -> lowEight(x) })
            hiLo -> listOf({ x: Int -> highOf(x) }, { x: Int -> lowOf(x) })
            else -> listOf { x: Int -> highOf(x) }
        })
        for (x in standing()) log("showsHand", SeatRef(x), Msg("poker${highOf(x).category.name}"))
    }

    override fun table(viewer: Int) = board.mapIndexed { i, c -> if (i in shown) c else faceDown(i, c) } + listOfNotNull(offer)
    override fun piles(viewer: Int) = listOfNotNull(offer?.let { CardPile(listOf(it), Msg("pileTurnedUp")) })
    override fun status(viewer: Int): Msg {
        val wild = wildRanks.sorted().map { RankRef(it) }
        val base = when {
            betting -> Msg("betStatus", SeatRef(turn), pot)
            price.isNotEmpty() -> Msg("matchStatus", SeatRef(turn), pot)
            else -> when (val b = script[at.coerceIn(script.indices)]) {
                is Beat.Pass -> Msg("passStatus", SeatRef(turn), b.count - (if (turn == viewer) passing[viewer].size else 0))
                is Beat.Order -> Msg("orderStatus", SeatRef(turn))
                is Beat.Shed -> Msg("shedStatus", SeatRef(turn))
                else -> Msg("drawStatus", SeatRef(turn))
            }
        }
        return if (wild.isEmpty()) base else Msg("withWild", base, wild)
    }

    override fun rows(viewer: Int) = (0 until n).filter { inPlay(it) }.map { x -> SeatRow(x, hands[x].filter { it.id in up }, if (folded[x]) Msg("foldedNote") else Msg("stackNote", stack(x), paid[x])) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = when {
        folded[seat] -> emptyList<Card>() to Msg("foldedNote")
        standing().size == 1 -> emptyList<Card>() to null
        else -> hands[seat] to Msg("poker${highOf(seat).category.name}")
    }

    /** Rough chance of a good showdown from what this Seat can see. */
    private fun strength(x: Int): Double {
        val cards = hands[x] + open()
        val e = if (cards.size < 5) null else if (kind == PokerKind.COURCHEVEL && open().size >= 3) pokerRank(hands[x], open(), mapOf("exactHoleCards" to "2")) else high(cards)
        val pairs = cards.groupBy { it.rank }.values.maxOf { it.size }
        val wilds = cards.count { it.rank in wildRanks }
        val par = when (kind) { PokerKind.ANACONDA -> 5.0; PokerKind.BASEBALL -> 6.0; PokerKind.CINCINNATI -> 5.5; PokerKind.FOLLOW_QUEEN -> 4.0; PokerKind.SVITEN, PokerKind.COURCHEVEL -> 2.2; PokerKind.PINEAPPLE -> 1.4; else -> 2.6 }
        val seen = cards.size / 7.0
        val v = if (e != null) e.category.ordinal + (e.scoreVector.getOrNull(1) ?: 0) / 16.0 else pairs - 1 + wilds * 1.5 + cards.maxOf { it.rank } / 20.0
        val p = 1 / (1 + kotlin.math.exp(-(v - par * minOf(1.0, seen)) * 0.9))
        if (!hiLo) return p
        val low = cards.map { low(it) }.distinct().sorted().take(5)
        return maxOf(p, if (low.size == 5 && low.last() <= 8) 1.0 - (low.last() - 5) * 0.12 else 0.2)
    }

    private fun keepValue(cards: List<Card>): Double {
        val g = cards.groupBy { it.rank }.values.sumOf { it.size * it.size * 3.0 }
        val suited = cards.groupBy { it.suit }.values.maxOf { it.size }
        return g + (if (suited >= 4) suited * suited * 0.9 else 0.0) + cards.sumOf { it.rank } * 0.05
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (betting) return betValue(seat, opt, strength(seat), rng)
        return when (opt.id.substringBefore(':')) {
            "MATCH" -> strength(seat) - 0.35
            "QUIT" -> 0.0
            "SHED" -> (hands[seat] - opt.cards[0]).let { k -> if (open().isEmpty()) keepValue(k) else high(k + open()).let { e -> e.category.ordinal * 20.0 + (e.scoreVector.getOrNull(1) ?: 0) } + keepValue(k + open()) * 0.1 }
            "GIVE" -> keepValue(hands[seat] - passing[seat].toSet() - opt.cards[0])
            "NEXT" -> {
                if (kind == PokerKind.BULL) return -opt.cards[0].rank.toDouble()
                // Keep the best five and show the least telling of them first.
                val five = pokerRank(hands[seat]).selectedCards.map { it.id }
                if (opt.cards[0].id in five || order[seat].size + five.size > 7) 20.0 - hands[seat].count { it.rank == opt.cards[0].rank } * 2 else 0.0
            }
            "ACCEPT" -> keepValue(hands[seat] + offer!!)
            "REFUSE" -> keepValue(hands[seat]) + 4.0
            else -> 0.0
        }
    }

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        if (!betting && price.isEmpty() && beat == Beat.Draw && offer == null) {
            val hand = hands[seat]
            val e = pokerRank(hand)
            if (e.category.ordinal >= 4) return options(seat)[0]
            val suited = hand.groupBy { it.suit }.values.maxBy { it.size }
            val keep = if (e.category.ordinal == 0) (if (suited.size == 4) suited else hand.sortedByDescending { it.rank }.take(2)) else hand.groupBy { it.rank }.values.filter { it.size > 1 }.flatten()
            return exchange(hand - keep.toSet())
        }
        return super.choose(seat, tier, rng)
    }
}

/** Guts: two or three cards, everyone secretly holds or drops, and every beaten holder matches the pot. */
class GutsGame(s: GameSetup) : TableGame(s) {
    private val ante = rule("ante", 5)
    private val size = rule("holeCardsPerSeat", 2)
    private var pot = s.carry.toIntOrNull() ?: 0
    private val holds = arrayOfNulls<Boolean>(n)

    init {
        dealFrom(s.deck.toMutableList(), size)
        // A matched pot rides on; only an empty one is anted.
        if (pot == 0) for (x in liveSeats) minOf(ante, s.stacks[x].toInt()).let { points[x] -= it; pot += it }
        turn = nextSeat(dealer)
    }

    override fun options(seat: Int) = listOf(Opt("HOLD", Msg("holdIn"), strong = true), Opt("DROP", Msg("dropOut")))

    private fun rank(x: Int): List<Int> {
        val h = hands[x].sortedByDescending { it.rank }
        val g = h.groupBy { it.rank }.entries.sortedWith(compareByDescending<Map.Entry<Int, List<Card>>> { it.value.size }.thenByDescending { it.key })
        val best = g[0].value.size
        val run = size == 3 && best == 1 && (h[0].rank - h[2].rank == 2 || h.map { it.rank } == listOf(14, 3, 2))
        val suited = size == 3 && h.map { it.suit }.distinct().size == 1
        // With three cards: straight flush, three of a kind, straight, flush, pair.
        val kind = when { run && suited -> 5; best == 3 -> 4; run -> 3; suited -> 2; best == 2 -> 1; else -> 0 }
        return listOf(kind) + if (run && h[0].rank == 14 && h[1].rank == 3) listOf(3) else g.map { it.key }
    }

    private fun compare(a: List<Int>, b: List<Int>): Int { for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i] - b[i]; return 0 }

    override fun apply(seat: Int, opt: Opt) {
        holds[seat] = opt.id == "HOLD"
        val next = nextSeat(seat) { inPlay(it) && holds[it] == null }
        if (holds[next] == null && next != seat) { turn = next; return }
        val inn = liveSeats.filter { holds[it] == true }
        for (x in liveSeats) log(if (holds[x] == true) "holdsIn" else "dropsOut", SeatRef(x))
        if (inn.isNotEmpty()) {
            val top = inn.map { rank(it) }.maxWith { a, b -> compare(a, b) }
            val best = inn.filter { compare(rank(it), top) == 0 }
            val won = pot
            pot = 0
            for ((i, x) in best.withIndex()) points[x] += won / best.size + if (i < won % best.size) 1 else 0
            log("winsPotOf", best.map { SeatRef(it) }, won)
            for (x in inn - best.toSet()) {
                val k = minOf(won, (s.stacks[x] + points[x]).toInt())
                points[x] -= k
                pot += k
                log("matchesPot", SeatRef(x), k)
            }
        } else log("potRides", pot)
        over = true
    }

    override fun carryOut() = pot.toString()
    override val unit get() = "chips"
    override val target: Int? get() = null
    override fun status(viewer: Int) = Msg("decidePot", SeatRef(turn), pot)
    override fun reveal(seat: Int) = if (holds[seat] == true) hands[seat] to null else emptyList<Card>() to Msg("dropped")
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val r = rank(seat)
        val need = (if (size == 2) 9.0 else 11.5) + liveSeats.size * 0.45
        return if (opt.id == "HOLD") (if (r[0] > 0) 5.0 else r[1] + r[2] * 0.1 - need) else 0.0
    }
}

/** In-Between: two posts each, bet any part of the pot that the third card falls between them; a post costs double. */
class InBetweenGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val ante = rule("ante", 5)
    private var pot = s.carry.toIntOrNull() ?: 0
    private var posts = mutableListOf<Card>()
    private var aceLow = false
    private var askAce = false
    private var third: Card? = null
    private var left = liveSeats.size * rule("turnsPerDeal", 2)

    init {
        turn = dealer
        next()
    }

    private fun money(x: Int) = (s.stacks[x] + points[x]).toInt()
    private fun fillPot() {
        if (pot > 0) return
        for (x in liveSeats) minOf(ante, money(x)).let { points[x] -= it; pot += it }
        log("anteEach", ante)
    }

    private fun next() {
        if (left-- <= 0 || liveSeats.none { money(it) > 0 }) { over = true; return }
        fillPot()
        turn = nextSeat(turn) { inPlay(it) && money(it) > 0 }
        if (stock.size < 3) { stock.clear(); stock += s.deck.shuffled(s.rng) }
        posts = MutableList(2) { stock.removeAt(stock.size - 1) }
        aceLow = false
        // An Ace on the first post may be called low before betting.
        askAce = posts[0].rank == 14 && posts[1].rank != 14
        log("postsUp", SeatRef(turn), posts.toList())
    }

    private fun v(c: Card, i: Int) = if (c.rank == 14 && i == 0 && aceLow) 1 else c.rank
    private fun gap() = kotlin.math.abs(v(posts[0], 0) - v(posts[1], 1)) - 1

    override fun options(seat: Int): List<Opt> {
        if (askAce) return listOf(Opt("ACE:LOW", Msg("aceLow")), Opt("ACE:HIGH", Msg("aceHigh")))
        val most = minOf(pot, money(seat) / (if (rule("postHitDoublePenalty", true)) 2 else 1)).coerceAtLeast(minOf(pot, money(seat), 1))
        return listOf(Opt("PASS", Msg("pass"))) + (if (gap() <= 0) emptyList() else listOf(ante, most / 4, most / 2, most).map { it.coerceIn(1, most) }.distinct().sorted().map { Opt("BET:$it", if (it == pot) Msg("betWholePot", it) else Msg("betAmount", it)) })
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "ACE" -> { aceLow = p[1] == "LOW"; askAce = false; return }
            "PASS" -> log("passes", SeatRef(seat))
            else -> {
                val bet = p[1].toInt()
                val c = stock.removeAt(stock.size - 1)
                third = c
                val a = v(posts[0], 0)
                val b = v(posts[1], 1)
                val x = c.rank
                if (x in minOf(a, b) + 1 until maxOf(a, b)) {
                    points[seat] += bet
                    pot -= bet
                    log("fallsBetween", SeatRef(seat), c, bet)
                } else {
                    val hit = posts.any { it.rank == x } && rule("postHitDoublePenalty", true)
                    val k = minOf(if (hit) bet * 2 else bet, money(seat))
                    points[seat] -= k
                    pot += k
                    log(if (hit) "hitsPost" else "fallsOutside", SeatRef(seat), c, k)
                }
            }
        }
        next()
    }

    override fun carryOut() = pot.toString()
    override val unit get() = "chips"
    override val target: Int? get() = null
    override fun table(viewer: Int) = posts.toList()
    override fun status(viewer: Int) = Msg("potStatus", SeatRef(turn), pot)
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), Msg("chipsNote", money(it))) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when {
        opt.id == "ACE:LOW" -> posts[1].rank - 7.5
        opt.id.startsWith("BET") -> (gap() - 6.8) * (1 + opt.id.substringAfter(':').toInt() / 60.0)
        else -> 0.0
    }
}

private val chipKeeps = setOf("bankruptcyMode")
private val limitRule = GameRules.pick("bettingLimit", "NO_LIMIT", listOf("NO_LIMIT", "POT_LIMIT", "FIXED_LIMIT"), "Betting Structure", "How much a Player may bet or raise.")
private fun anteRule(vararg values: Int) = GameRules.pick("ante", values[0], values.toList().sorted(), "Ante", "Play-Chips each Player pays in before the Deal.")
private fun poker(kind: PokerKind, vararg extra: com.cardgames.core.model.HouseRuleSpec, drops: Set<String> = emptySet()) =
    GameSpec(chips = true, keeps = chipKeeps, drops = drops, houseRules = listOf(limitRule, anteRule(5, 1, 10, 25)) + extra) { StreetPokerGame(it, kind) }
private fun blindPoker(kind: PokerKind, limit: String, extra: com.cardgames.core.model.HouseRuleSpec) = GameSpec(chips = true, keeps = chipKeeps,
    drops = setOf("holeCardsPerSeat", "communitySchedule", "exactHoleCards", "discardAfterFlop", "ante"),
    houseRules = listOf(limitRule.copy(defaultValue = limit), GameRules.pick("bigBlind", 10, listOf(2, 10, 20, 50), "Big Blind", "The forced bet two places left of the dealer. The small blind is half."), extra, hiLoRule)) { StreetPokerGame(it, kind) }
private val hiLoRule = GameRules.flag("hiLoSplit", false, "High-Low Split", "The best low hand takes half the pot.")

internal val potGames: Map<String, GameSpec> = mapOf(
    "anaconda-poker" to poker(PokerKind.ANACONDA, hiLoRule, drops = setOf("passSequence", "rollYourOwnShowdown")),
    "bull-poker" to poker(PokerKind.BULL, GameRules.flag("hiLoSplit", true, "High-Low Split", "The best low hand takes half the pot."), drops = setOf("orderedDownCardReveal")),
    "follow-the-queen" to poker(PokerKind.FOLLOW_QUEEN, GameRules.flag("lastQueenKillsWilds", true, "Last Queen Kills Wilds", "If the last face-up card is a Queen, nothing is wild. Off: Queens stay wild."), hiLoRule, drops = setOf("followTheQueenWild")),
    "baseball-poker" to poker(PokerKind.BASEBALL, GameRules.flag("payForThrees", true, "Pay For Threes", "A face-up 3 must match the pot or fold."), drops = setOf("threesAndNinesWild", "faceUpFourExtraCard")),
    "iron-cross-poker" to poker(PokerKind.IRON_CROSS, GameRules.pick("holeCardsPerSeat", 4, listOf(4, 5), "Hole Cards", "Private cards dealt to each Player."), GameRules.flag("wildCenter", false, "Wild Centre", "The centre card and its rank are wild."), hiLoRule, drops = setOf("crossBoardLines", "communityCards")),
    "cincinnati-liz" to poker(PokerKind.CINCINNATI, GameRules.pick("cincinnatiWild", "MIDDLE", listOf("MIDDLE", "LOWEST"), "Wild Table Card", "Which table card makes its rank wild: the middle one, or the lowest one showing."), drops = setOf("middleCommunityWild", "communityCards")),
    "sviten-special" to poker(PokerKind.SVITEN, drops = setOf("postFlopDraw", "splitDrawAndOmaha", "communityCards")),
    "manila-holdem" to poker(PokerKind.MANILA, drops = setOf("holeCardsPerSeat", "communityCards", "mustUseTwoHoleCards", "flushBeatsFullHouse")),
    "crazy-pineapple" to blindPoker(PokerKind.PINEAPPLE, "NO_LIMIT", GameRules.pick("pineappleDiscard", "AFTER_FLOP", listOf("AFTER_FLOP", "BEFORE_FLOP", "NEVER"), "Discard", "When the third hole card goes. Never: keep all three and play at most two of them (Tahoe).")),
    "plo5-courchevel" to blindPoker(PokerKind.COURCHEVEL, "POT_LIMIT", GameRules.flag("courchevelSpitCard", true, "Courchevel Card", "The first card of the flop is turned up before the first bets. Off: plain five-card Omaha.")),
    "guts-poker" to GameSpec(chips = true, keeps = chipKeeps, drops = setOf("simultaneousHoldDrop"), houseRules = listOf(anteRule(5, 1, 10, 25), GameRules.pick("holeCardsPerSeat", 2, listOf(2, 3), "Hole Cards", "Private cards dealt to each Player."))) { GutsGame(it) },
    "in-between-yablon" to GameSpec(chips = true, keeps = chipKeeps, houseRules = listOf(anteRule(5, 1, 10, 25),
        GameRules.flag("postHitDoublePenalty", true, "Posts Cost Double", "Matching a post pays twice the bet into the pot."),
        GameRules.pick("turnsPerDeal", 2, listOf(1, 2, 3), "Turns Per Deal", "Chances each Player gets before the Deal is settled."))) { InBetweenGame(it) }
)
