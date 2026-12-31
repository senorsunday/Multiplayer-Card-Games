package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Kings in the Corner: draw one, then play any number of cards onto alternating-colour descending piles, move
 * whole piles, refill empty sides and open the corners with Kings.
 */
class KingsCornerGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    /** 0 to 3 are the sides, 4 to 7 the corners. */
    private val piles = List(8) { mutableListOf<Card>() }
    private var quiet = 0
    private var played = false

    init {
        dealFrom(stock, 7)
        for (i in 0..3) lay(i, listOf(stock.removeAt(stock.size - 1)))
        start(nextSeat(dealer))
    }

    /** A King turned up on a side goes straight to a corner. */
    private fun lay(i: Int, cards: List<Card>) { piles[i] += cards }

    private fun start(x: Int) {
        turn = x
        played = false
        if (stock.isNotEmpty()) { hands[x] += stock.removeAt(stock.size - 1); quiet = 0 }
    }

    private fun fits(c: Card, i: Int) = piles[i].let { p -> if (p.isEmpty()) (i < 4 || c.rank == 13) else isRed(c) != isRed(p.last()) && low(c) == low(p.last()) - 1 }

    override fun options(seat: Int): List<Opt> = buildList {
        for (c in hands[seat]) {
            val open = piles.indices.filter { fits(c, it) }
            // Empty places of one kind are all alike.
            for (i in open.filter { piles[it].isNotEmpty() } + listOfNotNull(open.firstOrNull { it < 4 && piles[it].isEmpty() }, open.firstOrNull { it >= 4 && piles[it].isEmpty() }))
                add(Opt("PLAY:${c.id}:$i", if (piles[i].isEmpty()) Msg(if (i < 4) "toEmptyPile" else "toCorner", c) else Msg("playOnCard", c, piles[i].last()), listOf(c), button = false))
        }
        for (i in 0..3) if (piles[i].isNotEmpty()) for (j in 0..7) if (j != i && fits(piles[i][0], j) && (piles[j].isNotEmpty() || (j >= 4 && (4 until j).none { piles[it].isEmpty() })))
            add(Opt("MOVE:$i:$j", if (piles[j].isEmpty()) Msg("toCorner", piles[i][0]) else Msg("movePileOnto", piles[i][0], piles[j].last())))
        add(Opt("END", Msg("endTurn"), strong = true))
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "PLAY" -> {
                take(seat, opt.cards)
                lay(p[2].toInt(), opt.cards)
                played = true
                log("playsCard", SeatRef(seat), opt.cards[0])
                if (hands[seat].isEmpty()) return finish(seat)
            }
            "MOVE" -> {
                val from = piles[p[1].toInt()]
                lay(p[2].toInt(), from.toList())
                from.clear()
                log("movesPile", SeatRef(seat))
            }
            else -> {
                quiet = if (played) 0 else quiet + 1
                // With the stock out and nobody able to play, the lightest hand wins.
                if (stock.isEmpty() && quiet >= n) return finish((0 until n).minBy { load(it) })
                start(nextSeat(seat))
            }
        }
    }

    private fun load(x: Int) = hands[x].sumOf { if (it.rank == 13) 10L else 1L }.toInt()

    private fun finish(seat: Int) {
        points[seat] = (0 until n).filter { it != seat }.sumOf { load(it) } - load(seat)
        log("goesOut", SeatRef(seat))
        over = true
    }

    override val target: Int? get() = rule("matchTarget", 50)
    /** Whole piles: what may be moved onto another depends on the first card of a pile, what fits on it on the last. */
    override fun table(viewer: Int) = piles.flatMap { it }
    override fun piles(viewer: Int) = piles.mapIndexedNotNull { i, p -> if (p.isEmpty()) null else CardPile(p.toList(), if (i < 4) null else Msg("pileCorner")) }
    override fun status(viewer: Int) = Msg("kingsStatus", SeatRef(turn), stock.size)
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random) = when (opt.id.substringBefore(':')) {
        "PLAY" -> 5.0 + (if (opt.cards[0].rank == 13) 5 else 0) + low(opt.cards[0]) * 0.1
        "MOVE" -> 12.0
        else -> 0.0
    }
}

/**
 * Spite and Malice: race a personal pay-off pile onto shared Ace-to-Queen piles, with a hand of five and four side
 * piles. Kings are wild. Cards sit in the hand row in the order pay-off, hand, side piles.
 */
class SpiteMaliceGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val goal: List<MutableList<Card>>
    private val side = List(n) { List(4) { mutableListOf<Card>() } }
    private val center = List(4) { mutableListOf<Card>() }
    private val wilds = rule("kingsAreWild", true)
    private var idle = 0

    init {
        val size = rule("payoffStackSize", 20)
        goal = List(n) { MutableList(size) { stock.removeAt(stock.size - 1) } }
        start(nextSeat(dealer))
    }

    private fun start(x: Int) { turn = x; refill(x) }
    private fun refill(x: Int) { while (hands[x].size < 5 && stock.isNotEmpty()) hands[x] += stock.removeAt(stock.size - 1) }
    private fun wild(c: Card) = wilds && c.rank == 13
    private val top = if (wilds) 12 else 13
    private fun fits(c: Card, i: Int) = wild(c) || low(c) == center[i].size + 1

    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = listOfNotNull(goal[viewer].lastOrNull()) + hands[viewer] + side[viewer].mapNotNull { it.lastOrNull() }

    override fun options(seat: Int): List<Opt> = buildList {
        for (c in handView(seat)) {
            // Piles standing at the same height are interchangeable.
            for (i in center.indices.filter { fits(c, it) }.distinctBy { center[it].size }) add(Opt("PLAY:${c.id}:$i", Msg("playAsNumber", c, center[i].size + 1), listOf(c), button = false))
        }
        for (c in hands[seat]) for (i in 0..3) add(Opt("SIDE:${c.id}:$i", side[seat][i].lastOrNull()?.let { Msg("toSidePile", it) } ?: Msg("toEmptySide", i + 1), listOf(c), button = false))
        if (hands[seat].isEmpty()) add(Opt("END", Msg("endTurn")))
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "PLAY" -> {
                val c = opt.cards.single()
                val i = p[2].toInt()
                val fromGoal = goal[seat].lastOrNull() == c
                if (fromGoal) goal[seat].removeAt(goal[seat].size - 1)
                else if (!hands[seat].remove(c)) side[seat].first { it.lastOrNull() == c }.let { it.removeAt(it.size - 1) }
                center[i] += c
                idle = 0
                log(if (fromGoal) "playsPayoff" else "playsCard", SeatRef(seat), c)
                if (center[i].size == top) {
                    stock.addAll(0, center[i])
                    center[i].clear()
                    stock.shuffle(s.rng)
                }
                if (goal[seat].isEmpty()) { points[seat] = if (rule("scoreLeftovers", false)) goal.sumOf { it.size } else 1; log("goesOut", SeatRef(seat)); over = true; return }
                if (hands[seat].isEmpty()) refill(seat)
            }
            "SIDE" -> { take(seat, opt.cards); side[seat][p[2].toInt()] += opt.cards; next(seat) }
            else -> next(seat)
        }
    }

    private fun next(seat: Int) {
        if (stock.isEmpty() && ++idle >= n * 6) {
            // The pack has run dry and nobody can move: the shortest pay-off pile wins.
            val best = goal.minOf { it.size }
            for (x in 0 until n) if (goal[x].size == best) points[x] = 1
            log("raceBlocked")
            over = true
            return
        }
        start(nextSeat(seat))
    }

    override val unit get() = if (rule("scoreLeftovers", false)) "pts" else "wins"
    override val target: Int? get() = rule("matchTarget", 1)
    override fun table(viewer: Int) = center.mapNotNull { it.lastOrNull() }
    override fun piles(viewer: Int) = center.filter { it.isNotEmpty() }.map { CardPile(listOf(it.last()), Msg("pileNeeds", RankRef(it.size + 1))) }
    override fun status(viewer: Int) = Msg("spiteStatus", SeatRef(turn), center.map { if (it.isEmpty()) "–" else "${it.size}" }.joinToString(" "))
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, listOfNotNull(goal[x].lastOrNull()) + side[x].mapNotNull { it.lastOrNull() }, Msg("payoffNote", goal[x].size)) }
    override fun reveal(seat: Int) = emptyList<Card>() to Msg("payoffNote", goal[seat].size)

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.firstOrNull() ?: return 0.0
        val next = goal[seat].lastOrNull()
        if (opt.id.startsWith("PLAY")) {
            if (c == next) return 100.0
            val h = center[opt.id.substringAfterLast(':').toInt()].size + 1
            val want = if (next == null) 0 else low(next)
            // Going towards the own pay-off card is good; feeding the next Player's is not.
            val rival = goal[nextSeat(seat)].lastOrNull()?.let { low(it) } ?: 0
            return when {
                wild(c) -> if (h < want) 20.0 - (want - h) else -6.0
                h < want -> 30.0 + h
                h + 1 == rival -> -4.0
                else -> 8.0
            }
        }
        val onto = side[seat][opt.id.substringAfterLast(':').toInt()].lastOrNull()
        return (if (wild(c)) -12.0 else 0.0) + when { onto == null -> 1.0; onto.rank == c.rank -> 3.0; low(onto) == low(c) + 1 -> 2.5; low(onto) < low(c) -> -2.0; else -> 0.0 } + low(c) * 0.05
    }
}

/**
 * Pope Joan: no 8 of diamonds, a dead hand, and eight pools on the board. Play the suit upwards until it stops;
 * whoever stopped it starts a new suit with their lowest card.
 */
class PopeJoanGame(s: GameSetup) : TableGame(s) {
    private enum class Pool { POPE, ACE, KING, QUEEN, JACK, MATRIMONY, INTRIGUE, GAME }

    private val pools = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 8 }?.toIntArray() ?: IntArray(8)
    private val turned: Card
    private var up: Card? = null
    private var last: Pair<Int, Card>? = null
    private val showing = mutableListOf<Card>()

    init {
        val d = s.deck.filterNot { it.suit == "DIAMONDS" && it.rank == 8 }.toMutableList()
        // One more hand than Players: the dead hand, whose last card is turned for trumps.
        val dead = mutableListOf<Card>()
        var i = 0
        while (d.isNotEmpty()) {
            val c = d.removeAt(d.size - 1)
            val at = i++ % (n + 1)
            if (at == n) dead += c else hands[(dealer + 1 + at) % n] += c
        }
        turned = dead.last()
        // The dealer dresses the board.
        for (p in Pool.entries) {
            val k = when (p) { Pool.POPE -> 6; Pool.MATRIMONY, Pool.INTRIGUE -> 2; else -> 1 }
            pools[p.ordinal] += k
            points[dealer] -= k
        }
        log("trumpTurned", turned)
        poolFor(turned)?.let { claim(dealer, it) }
        turn = nextSeat(dealer)
    }

    override val trump get() = turned.suit
    private fun poolFor(c: Card): Pool? = when {
        c.suit == "DIAMONDS" && c.rank == 9 -> Pool.POPE
        c.suit != turned.suit -> null
        else -> when (c.rank) { 14 -> Pool.ACE; 13 -> Pool.KING; 12 -> Pool.QUEEN; 11 -> Pool.JACK; else -> null }
    }

    private fun claim(x: Int, p: Pool) {
        if (pools[p.ordinal] == 0) return
        points[x] += pools[p.ordinal]
        log("winsPool", SeatRef(x), Msg("pool${p.name}"), pools[p.ordinal])
        pools[p.ordinal] = 0
    }

    /** Aces are low: the lowest card of each suit held may start a run. */
    override fun options(seat: Int): List<Opt> =
        hands[seat].groupBy { it.suit }.values.map { g -> g.minBy { low(it) } }.map { Opt("LEAD:${it.id}", Msg("playCard", it), listOf(it), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        up = opt.cards.single()
        showing.clear()
        var who = seat
        var c = up!!
        while (true) {
            take(who, listOf(c))
            showing += c
            poolFor(c)?.let { claim(who, it) }
            last?.let { (x, prev) ->
                if (x == who && prev.suit == turned.suit && c.suit == prev.suit && prev.rank + 1 == c.rank) {
                    if (c.rank == 13) claim(who, Pool.MATRIMONY)
                    if (c.rank == 12) claim(who, Pool.INTRIGUE)
                }
            }
            last = who to c
            log("playsCard", SeatRef(who), c)
            if (hands[who].isEmpty()) return finish(who)
            // The holder of the next card must play it; nobody holds it when the run is stopped.
            val next = low(c) + 1
            val holder = (0 until n).firstOrNull { x -> hands[x].any { it.suit == c.suit && low(it) == next } } ?: break
            c = hands[holder].first { it.suit == c.suit && low(it) == next }
            who = holder
        }
        log("runStops", c)
        turn = who
    }

    private fun finish(w: Int) {
        claim(w, Pool.GAME)
        for (x in 0 until n) if (x != w && hands[x].none { it.suit == "DIAMONDS" && it.rank == 9 }) {
            points[x] -= hands[x].size
            points[w] += hands[x].size
        }
        log("goesOut", SeatRef(w))
        over = true
    }

    override fun carryOut() = pools.joinToString(",")
    override val target: Int? get() = null
    override fun table(viewer: Int) = showing.toList()
    override fun status(viewer: Int) = Msg("popeStatus", SeatRef(turn), pools[0], pools[5], pools[6], pools[7])
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards[0]
        return hands[seat].count { it.suit == c.suit } * 1.0 + (if (hands[seat].any { it.suit == c.suit && low(it) == low(c) + 1 }) 2 else 0) - low(c) * 0.1
    }
}

/**
 * Russian Bank and Pishe Pasha: two Players, a private stock each, and shared foundations that must be fed first.
 * Break that order and the rival may call "Stop!", which ends the turn.
 */
abstract class BankGame(s: GameSetup) : TableGame(s) {
    override val collecting get() = true
    protected val stock = List(2) { mutableListOf<Card>() }
    protected val waste = List(2) { mutableListOf<Card>() }
    protected val foundations = mutableListOf<MutableList<Card>>()
    override val handOrder get() = HandOrder.FIXED
    protected var flipped: Card? = null
    /** Set while the rival decides whether to call out a missed foundation play. */
    private var offender = -1
    protected var idle = 0

    protected fun home(c: Card): Int = if (low(c) == 1) foundations.size else foundations.indexOfFirst { it.last().suit == c.suit && low(it.last()) == low(c) - 1 }
    protected abstract fun sources(x: Int): List<Card>
    protected abstract fun moves(x: Int): List<Opt>
    protected abstract fun move(x: Int, opt: Opt)
    protected fun homeward(x: Int) = sources(x).filter { home(it) >= 0 }

    override fun options(seat: Int): List<Opt> = if (offender >= 0) listOf(Opt("STOP", Msg("callStop"), strong = true), Opt("LET", Msg("letItGo")))
    else homeward(seat).map { Opt("HOME:${it.id}", Msg("toFoundation", it), listOf(it), button = false) } + moves(seat)

    override fun apply(seat: Int, opt: Opt) {
        if (offender >= 0) {
            val x = offender
            offender = -1
            turn = x
            if (opt.id == "STOP") {
                log("stopCalled", SeatRef(seat), SeatRef(x))
                endTurn(x)
            }
            return
        }
        val missed = homeward(seat).isNotEmpty() && !opt.id.startsWith("HOME")
        if (opt.id.startsWith("HOME")) {
            val c = opt.cards.single()
            lift(seat, c)
            home(c).let { i -> if (i == foundations.size) foundations += mutableListOf(c) else foundations[i] += c }
            log("toFoundationBy", SeatRef(seat), c)
            idle = 0
            settle(seat)
        } else move(seat, opt)
        if (!over && missed && turn == seat && rule("stopCalls", true)) {
            offender = seat
            turn = 1 - seat
        }
    }

    protected abstract fun lift(x: Int, c: Card)
    protected abstract fun finished(x: Int): Boolean
    protected abstract fun bonus(w: Int): Int

    protected fun settle(x: Int) {
        if (!finished(x)) return
        points[x] = bonus(x)
        log("goesOut", SeatRef(x))
        over = true
    }

    protected fun endTurn(x: Int) {
        flipped?.let { waste[x] += it }
        flipped = null
        if (++idle > 160) {
            log("raceBlocked")
            val left = List(2) { stock[it].size + waste[it].size }
            if (left[0] != left[1]) points[if (left[0] < left[1]) 0 else 1] = kotlin.math.abs(left[0] - left[1])
            over = true
            return
        }
        turn = 1 - x
    }

    protected fun flip(x: Int): Boolean {
        if (stock[x].isEmpty()) { stock[x] += waste[x].reversed(); waste[x].clear() }
        if (stock[x].isEmpty()) return false
        flipped = stock[x].removeAt(stock[x].size - 1)
        log("flips", SeatRef(x), flipped!!)
        return true
    }

    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = emptyList<Card>() to null
    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        if (offender >= 0) return options(seat)[if (rng.nextInt(10) < tier) 0 else 1]
        return super.choose(seat, tier, rng)
    }
}

class CrapetteGame(s: GameSetup) : BankGame(s) {
    private val reserve: List<MutableList<Card>>
    private val columns = List(8) { mutableListOf<Card>() }

    init {
        val own = List(2) { p -> s.deck.filter { it.copyIndex == p }.toMutableList() }
        reserve = own.map { d -> MutableList(rule("reserveSize", 12)) { d.removeAt(0) } }
        for (p in 0..1) {
            for (i in 0..3) columns[p * 4 + i] += own[p].removeAt(0)
            stock[p] += own[p]
        }
        // The lower reserve card leads.
        turn = if (low(reserve[0].last()) <= low(reserve[1].last())) 0 else 1
    }

    override fun sources(x: Int) = listOfNotNull(reserve[x].lastOrNull(), flipped) + columns.mapNotNull { it.lastOrNull() }
    override fun handView(viewer: Int) = listOfNotNull(reserve[viewer].lastOrNull(), flipped.takeIf { viewer == turn }) + columns.mapNotNull { it.lastOrNull() }

    override fun moves(x: Int): List<Opt> = buildList {
        val r = 1 - x
        for (c in sources(x)) {
            for (j in columns.indices) if (columns[j].lastOrNull() != c && (columns[j].isEmpty() && !(columns.any { it.size == 1 && it[0] == c }) && (0 until j).none { columns[it].isEmpty() } || columns[j].isNotEmpty() && isRed(c) != isRed(columns[j].last()) && low(c) == low(columns[j].last()) - 1))
                add(Opt("COL:${c.id}:$j", columns[j].lastOrNull()?.let { Msg("playOnCard", c, it) } ?: Msg("toEmptyPile", c), listOf(c), button = false))
            for ((k, pile) in listOf(reserve[r], waste[r]).withIndex()) pile.lastOrNull()?.let { t ->
                if (t.suit == c.suit && kotlin.math.abs(low(t) - low(c)) == 1) add(Opt("LOAD:${c.id}:$k", Msg("loadRival", c, t), listOf(c), button = false))
            }
        }
        if (flipped == null) add(Opt("FLIP", Msg("flipStock"))) else add(Opt("END", Msg("endTurn")))
    }

    override fun lift(x: Int, c: Card) {
        if (flipped == c) flipped = null else (listOf(reserve[x]) + columns).first { it.lastOrNull() == c }.let { it.removeAt(it.size - 1) }
    }

    override fun move(x: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "FLIP" -> if (!flip(x)) endTurn(x)
            "END" -> endTurn(x)
            else -> {
                val c = opt.cards.single()
                lift(x, c)
                if (p[0] == "COL") columns[p[2].toInt()] += c else listOf(reserve[1 - x], waste[1 - x])[p[2].toInt()] += c
                log(if (p[0] == "COL") "playsCard" else "loadsRival", SeatRef(x), c)
                settle(x)
            }
        }
    }

    override fun finished(x: Int) = reserve[x].isEmpty() && stock[x].isEmpty() && waste[x].isEmpty() && flipped == null
    override fun bonus(w: Int) = 30 + reserve[1 - w].size * 2 + stock[1 - w].size + waste[1 - w].size
    override val target: Int? get() = rule("matchTarget", 0).takeIf { it > 0 }
    override fun table(viewer: Int) = foundations.map { it.last() } + listOfNotNull(flipped)
    override fun piles(viewer: Int) = listOfNotNull(flipped?.let { CardPile(listOf(it), Msg("pileTurnedUp")) })
    override fun status(viewer: Int) = Msg("bankStatus", SeatRef(turn))
    override fun rows(viewer: Int) = (0..1).map { SeatRow(it, listOfNotNull(reserve[it].lastOrNull(), waste[it].lastOrNull()), Msg("bankNote", reserve[it].size, stock[it].size, waste[it].size)) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.firstOrNull()
        val own = c != null && (c == reserve[seat].lastOrNull() || c == flipped)
        return when (opt.id.substringBefore(':')) {
            "HOME" -> 100.0
            "LOAD" -> if (own) 60.0 else 20.0
            "COL" -> {
                val to = columns[opt.id.substringAfterLast(':').toInt()]
                if (own) (if (to.isEmpty()) 25.0 else 50.0)
                // Shifting table cards only helps when it frees a column.
                else if (to.isNotEmpty() && columns.any { it.size == 1 && it[0] == c }) 15.0 else -50.0
            }
            else -> 0.0
        }
    }
}

class PishePashaGame(s: GameSetup) : BankGame(s) {
    init {
        for ((i, c) in s.deck.withIndex()) stock[i % 2] += c
        turn = nextSeat(dealer)
        flip(turn)
    }

    override fun sources(x: Int) = listOfNotNull(flipped, waste[x].lastOrNull())
    override fun handView(viewer: Int) = listOfNotNull(flipped.takeIf { viewer == turn }, waste[viewer].lastOrNull())
    override fun moves(x: Int): List<Opt> = buildList {
        val t = waste[1 - x].lastOrNull()
        if (t != null && rule("offloadOnOpponentPile", true)) for (c in sources(x)) if (kotlin.math.abs(low(t) - low(c)) == 1) add(Opt("LOAD:${c.id}", Msg("loadRival", c, t), listOf(c), button = false))
        flipped?.let { add(Opt("KEEP", Msg("discardCard", it), listOf(it), button = true)) } ?: add(Opt("FLIP", Msg("flipStock")))
    }

    override fun lift(x: Int, c: Card) { if (flipped == c) flipped = null else waste[x].removeAt(waste[x].size - 1) }
    override fun move(x: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "LOAD" -> { lift(x, opt.cards[0]); waste[1 - x] += opt.cards[0]; log("loadsRival", SeatRef(x), opt.cards[0]); settle(x) }
            "FLIP" -> flip(x)
            else -> { endTurn(x); if (!over) flip(turn) }
        }
        if (!over && flipped == null && turn == x && stock[x].isEmpty() && waste[x].isEmpty()) settle(x)
    }

    override fun finished(x: Int) = stock[x].isEmpty() && waste[x].isEmpty() && flipped == null
    override fun bonus(w: Int) = stock[1 - w].size + waste[1 - w].size
    override val target: Int? get() = rule("matchTarget", 50)
    override fun table(viewer: Int) = foundations.map { it.last() } + listOfNotNull(flipped)
    override fun piles(viewer: Int) = listOfNotNull(flipped?.let { CardPile(listOf(it), Msg("pileTurnedUp")) })
    override fun status(viewer: Int) = Msg("bankStatus", SeatRef(turn))
    override fun rows(viewer: Int) = (0..1).map { SeatRow(it, listOfNotNull(waste[it].lastOrNull()), Msg("stockNote", stock[it].size, waste[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random) = when (opt.id.substringBefore(':')) { "HOME" -> 100.0; "LOAD" -> 50.0; "FLIP" -> 10.0; else -> 0.0 }
}

/**
 * Clockwork Race: four face-down cards at every hour and in the hub. Turn a card, set it at its own hour and go on
 * from there until a King or a used-up hour ends the turn; the fourth King ends the Deal.
 */
class ClockworkGame(s: GameSetup) : TableGame(s) {
    private val down = List(14) { mutableListOf<Card>() }
    private val up = IntArray(14)
    /** The card turned last at each hour; the hour that was reached last shows it, the others once they are used up. */
    private val faces = arrayOfNulls<Card>(14)
    private var last = 0

    init {
        s.deck.forEachIndexed { i, c -> down[i % 13 + 1] += c }
        turn = nextSeat(dealer)
    }

    override fun options(seat: Int) = (1..13).filter { down[it].isNotEmpty() }.map { Opt("HOUR:$it", if (it == 13) Msg("turnHub") else Msg("turnHour", it)) }

    override fun apply(seat: Int, opt: Opt) {
        var at = opt.id.substringAfter(':').toInt()
        while (true) {
            val c = down[at].removeAt(down[at].size - 1)
            at = low(c)
            up[at]++
            faces[at] = c
            last = at
            log("flips", SeatRef(seat), c)
            if (at == 13) {
                log("kingLocks", up[13])
                if (up[13] == 4) { over = true; return }
                break
            }
            points[seat]++
            if (up[at] == 4) { points[seat] += rule("fullHourBonus", 5); log("fullHour", SeatRef(seat), at) }
            if (down[at].isEmpty()) break
        }
        turn = nextSeat(seat)
    }

    override val target: Int? get() = rule("matchTarget", 100)
    private fun top(hour: Int): Card = if (hour == last || down[hour].isEmpty()) faces[hour]!! else faceDown(hour, down[hour].last())
    override fun table(viewer: Int) = (1..13).map { top(it) }
    override fun piles(viewer: Int) = (1..13).map { CardPile(listOf(top(it)), if (it == 13) Msg("hubNote", down[it].size) else Msg("hourNote", it, down[it].size)) }
    override fun status(viewer: Int) = Msg("clockStatus", SeatRef(turn), up[13])
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("pointsNote", points[it])) }
    override fun reveal(seat: Int) = emptyList<Card>() to null
    override fun value(seat: Int, opt: Opt, rng: Random) = opt.id.substringAfter(':').toInt().let { h -> if (h == 13) -5.0 else down[h].size.toDouble() }
}

/** Play or Pay runs one suit at a time around the corner; Snip Snap Snorem collects the four cards of a rank. */
class PayPotGame(s: GameSetup, private val sameRank: Boolean) : TableGame(s) {
    private var last: Card? = null
    private var count = 0
    private var pot = n
    private val fine = rule("passChipFine", 1)
    private val laid = mutableListOf<Card>()

    init {
        dealAll(s.deck.toMutableList())
        // Whoever was dealt a card less than the others pays one more to begin with.
        val most = hands.maxOf { it.size }
        for (x in 0 until n) { points[x] = if (!sameRank && hands[x].size < most) -2 else -1 }
        pot = -points.sum()
        turn = nextSeat(dealer)
    }

    private fun fits(c: Card): Boolean {
        val l = last ?: return true
        return if (sameRank) c.rank == l.rank else c.suit == l.suit && low(c) == low(l) % 13 + 1
    }

    override fun options(seat: Int): List<Opt> = hands[seat].filter { fits(it) }.map { Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false) }
        .ifEmpty { listOf(Opt("PAY", Msg("payAndPass", fine), strong = true)) }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "PAY") {
            points[seat] -= fine
            pot += fine
            log("paysPot", SeatRef(seat), fine)
            turn = nextSeat(seat)
            return
        }
        val c = opt.cards.single()
        take(seat, opt.cards)
        if (last == null) laid.clear()
        laid += c
        count++
        log(if (!sameRank || count == 1) "playsCard" else listOf("", "", "saysSnip", "saysSnap", "saysSnorem")[count], SeatRef(seat), c)
        if (hands[seat].isEmpty()) {
            if (rule("payPerCard", true)) for (x in 0 until n) if (x != seat) { points[x] -= hands[x].size; pot += hands[x].size }
            points[seat] += pot
            log("winsPot", SeatRef(seat), pot)
            over = true
            return
        }
        last = c
        if (count == (if (sameRank) 4 else 13)) {
            last = null
            count = 0
        } else turn = nextSeat(seat)
    }

    override val target: Int? get() = null
    override fun table(viewer: Int) = laid.toList()
    override fun status(viewer: Int) = Msg("potStatus", SeatRef(turn), pot)
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.firstOrNull() ?: return 0.0
        if (last != null) return 1.0
        // Start where this hand holds the cards that follow.
        return if (sameRank) hands[seat].count { it.rank == c.rank }.toDouble()
        else generateSequence(1) { it + 1 }.takeWhile { k -> k < 13 && hands[seat].any { it.suit == c.suit && low(it) == (low(c) + k - 1) % 13 + 1 } }.count() + hands[seat].count { it.suit == c.suit } * 0.5
    }
}

private val potRules = listOf(
    GameRules.pick("passChipFine", 1, listOf(0, 1, 2), "Pass Fine", "Paid into the pot for every pass."),
    GameRules.flag("payPerCard", true, "Pay For Leftovers", "When somebody goes out, everyone else pays one for each card still held.")
)

internal val layoutGames: Map<String, GameSpec> = mapOf(
    "kings-in-the-corner" to GameSpec(drops = setOf("initialHandSize"), houseRules = listOf(GameRules.target(50, 25, 50, 100))) { KingsCornerGame(it) },
    "spite-and-malice" to GameSpec(packs = { _, n -> if (n == 2) 2 else n }, houseRules = listOf(
        GameRules.pick("payoffStackSize", 20, listOf(13, 20, 26), "Pay-Off Pile", "Cards each Player must clear to win."),
        GameRules.flag("kingsAreWild", true, "Kings Wild", "Kings stand for any card and piles end at the Queen. Off: piles run up to the King."),
        GameRules.flag("scoreLeftovers", false, "Score Leftovers", "The winner scores one point for each card left in the rivals' pay-off piles instead of one win."),
        GameRules.target(1, 1, 3, 5, 50)
    )) { SpiteMaliceGame(it) },
    "pope-joan-stops" to GameSpec(drops = setOf("anchorRank", "nineOfDiamondsWild")) { PopeJoanGame(it) },
    "russian-bank-crapette" to GameSpec(packs = { _, _ -> 2 }, drops = setOf("deckCopies"), houseRules = listOf(
        GameRules.pick("reserveSize", 12, listOf(11, 12, 13), "Reserve", "Cards in each Player's reserve."),
        GameRules.flag("stopCalls", true, "Stop Calls", "Skip a card that belongs on the foundations and your rival may end your turn."),
        GameRules.target(0, 0, 50, 100)
    )) { CrapetteGame(it) },
    "clockwork-race" to GameSpec(drops = setOf("anchorRank", "clockPositions"), houseRules = listOf(
        GameRules.pick("fullHourBonus", 5, listOf(0, 3, 5), "Full Hour Bonus", "Extra points for the fourth card at an hour."),
        GameRules.target(100, 50, 100, 200)
    )) { ClockworkGame(it) },
    "play-or-pay" to GameSpec(drops = setOf("wrapSuitSequence"), houseRules = potRules) { PayPotGame(it, sameRank = false) },
    "snip-snap-snorem" to GameSpec(drops = setOf("matchRankQuartet"), houseRules = potRules) { PayPotGame(it, sameRank = true) },
    "pishe-pasha" to GameSpec(drops = setOf("anchorRank"), houseRules = listOf(
        GameRules.flag("offloadOnOpponentPile", true, "Load Your Rival", "You may put a card one rank away onto your rival's discard pile."),
        GameRules.flag("stopCalls", true, "Stop Calls", "Skip a card that belongs on the foundations and your rival may end your turn."),
        GameRules.target(50, 25, 50, 100)
    )) { PishePashaGame(it) }
)
