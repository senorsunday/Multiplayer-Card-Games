package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import kotlin.random.Random

internal fun isRed(c: Card) = c.suit == "HEARTS" || c.suit == "DIAMONDS"

/** Ace low: 1 to 13. */
internal fun low(c: Card) = if (c.rank == 14) 1 else c.rank

/** Everyone plays at once. [turn] only says which AI moves next, so people are never waited for. */
abstract class RaceGame(s: GameSetup) : TableGame(s) {
    override val collecting get() = true
    override fun mayAct(seat: Int) = inPlay(seat) && !over
    override val playsAtOnce get() = true

    /** Passes the AI clock on after [seat] moved; with no AI left to move it rests on a Player who can. */
    protected fun tick(seat: Int, ok: (Int) -> Boolean = { inPlay(it) }) {
        if (seat != turn && ok(turn) && turn in s.ai) return
        turn = nextSeat(turn) { it in s.ai && ok(it) }
        if (turn !in s.ai || !ok(turn)) turn = nextSeat(seat, ok = ok)
    }

    /** One complete pack per Seat, however the shuffled cards are mixed. */
    protected fun personalPacks(cards: List<Card>): List<MutableList<Card>> {
        val out = List(n) { mutableListOf<Card>() }
        for (same in cards.groupBy { it.suit to it.rank }.values) for (x in 0 until n) out[x] += same[x]
        // Grouping follows shuffled order only per card, so each pack still needs its own shuffle.
        out.forEach { it.shuffle(s.rng) }
        return out
    }

    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = emptyList<Card>() to null
}

/**
 * Nertz, Racing Demon and the colour-pack Lightning race: each Player works a private Canfield layout while all
 * share the foundations. [posts] plays the colour-pack way, with loose posts instead of building columns.
 */
class PatienceRaceGame(s: GameSetup, private val posts: Boolean, private val refill: Boolean) : RaceGame(s) {
    private val demon: List<MutableList<Card>>
    private val stock: List<MutableList<Card>>
    private val waste = List(n) { mutableListOf<Card>() }
    private val columns: List<List<MutableList<Card>>>
    private val foundations = mutableListOf<MutableList<Card>>()
    private val idle = IntArray(n)
    private val top = if (posts) 10 else 13
    private val called get() = !refill && !posts && rule("callNertz", true)

    init {
        val packs = personalPacks(s.deck.filter { low(it) <= top && it.suit != "CROWN" })
        demon = packs.map { p -> MutableList(rule("blitzPileSize", if (posts) 10 else 13)) { p.removeAt(0) } }
        val width = if (posts) when (n) { 2 -> 5; 3 -> 4; else -> 3 } else 4
        columns = packs.map { p -> List(width) { mutableListOf(p.removeAt(0)) } }
        stock = packs
        turn = nextSeat(dealer) { it in s.ai }
    }

    private fun fits(c: Card, onto: Card) =
        if (posts) false else isRed(c) != isRed(onto) && low(c) == low(onto) - 1

    private fun pile(c: Card) = foundations.indexOfFirst { it.last().suit == c.suit && low(it.last()) == low(c) - 1 }
    private fun wins(c: Card) = low(c) == 1 || pile(c) >= 0
    private fun tops(x: Int) = listOfNotNull(demon[x].lastOrNull(), waste[x].lastOrNull()) + columns[x].mapNotNull { it.lastOrNull() }

    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int): List<Card> =
        listOfNotNull(demon[viewer].lastOrNull(), waste[viewer].lastOrNull()) + columns[viewer].flatten()

    override fun options(seat: Int): List<Opt> = buildList {
        if (demon[seat].isEmpty() && called) add(Opt("OUT", Msg("callOut"), strong = true))
        for (c in tops(seat)) if (wins(c)) add(Opt("UP:${c.id}", Msg("toFoundation", c), listOf(c), button = false))
        val cols = columns[seat]
        for ((j, to) in cols.withIndex()) {
            val open = to.isEmpty()
            for (c in listOfNotNull(demon[seat].lastOrNull(), waste[seat].lastOrNull())) if (open || fits(c, to.last()))
                add(Opt("COL:${c.id}:$j", Msg("toColumn", c, j + 1), listOf(c), button = false))
            for ((i, from) in cols.withIndex()) if (i != j) for ((k, c) in from.withIndex()) if (if (open) k > 0 && !posts else fits(c, to.last()))
                add(Opt("COL:${c.id}:$j", Msg("toColumn", c, j + 1), listOf(c), button = false))
        }
        if (stock[seat].isNotEmpty() || waste[seat].isNotEmpty()) add(Opt("FLIP", Msg("flipStock")))
        if (isEmpty()) add(Opt("WAIT", Msg("pass")))
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "OUT" -> return finish(seat)
            "FLIP" -> flip(seat)
            "WAIT" -> idle[seat]++
            else -> {
                val c = opt.cards.single()
                val run = lift(seat, c)
                if (p[0] == "UP") {
                    if (low(c) == 1) foundations += mutableListOf(c) else foundations[pile(c)] += c
                    points[seat]++
                } else columns[seat][p[2].toInt()] += run
                idle.fill(0)
                if (refill || posts) for (col in columns[seat]) if (col.isEmpty() && demon[seat].isNotEmpty()) col += demon[seat].removeAt(demon[seat].size - 1)
                if (demon[seat].isEmpty() && !called) return finish(seat)
            }
        }
        if ((0 until n).all { idle[it] >= 2 }) {
            // Nobody has moved a card through two full runs of the stock: the race is blocked and scored as it stands.
            log("raceBlocked")
            return finish(-1)
        }
        tick(seat)
    }

    private fun lift(x: Int, c: Card): List<Card> {
        for (from in listOf(demon[x], waste[x])) if (from.lastOrNull() == c) return listOf(from.removeAt(from.size - 1))
        val col = columns[x].first { c in it }
        val i = col.indexOf(c)
        val run = col.drop(i)
        while (col.size > i) col.removeAt(col.size - 1)
        return run
    }

    private fun flip(x: Int) {
        if (stock[x].isEmpty()) {
            stock[x] += waste[x]
            waste[x].clear()
            idle[x]++
            // A run through the stock with nothing played moves its top card to the bottom, so new cards show.
            if (idle[x] > 0 && stock[x].size > 1) stock[x] += stock[x].removeAt(0)
        }
        repeat(minOf(rule("stockFlipCount", 3), stock[x].size)) { waste[x] += stock[x].removeAt(0) }
    }

    private fun finish(seat: Int) {
        if (seat >= 0) log("goesOut", SeatRef(seat))
        for (x in 0 until n) points[x] -= 2 * demon[x].size
        over = true
    }

    override fun table(viewer: Int) = foundations.map { it.last() }
    override fun status(viewer: Int) = Msg("patienceStatus", demon[viewer].size, stock[viewer].size)
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, listOfNotNull(demon[x].lastOrNull()) + columns[x].mapNotNull { it.lastOrNull() }, Msg("demonNote", demon[x].size, points[x])) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val fromDemon = opt.cards.isNotEmpty() && demon[seat].lastOrNull() == opt.cards[0]
        return when (opt.id.substringBefore(':')) {
            "OUT" -> 100.0
            "UP" -> if (fromDemon) 20.0 else 10.0
            "COL" -> when {
                fromDemon -> 15.0
                waste[seat].lastOrNull() == opt.cards[0] -> 3.0
                // Only worth it when it clears a column for the demon pile.
                columns[seat].any { it.firstOrNull() == opt.cards[0] } -> 6.0
                else -> -20.0
            }
            "FLIP" -> 0.0
            else -> -30.0
        }
    }
}

/**
 * Commodity Exchange: a commodity of nine cards per Player. Swap one to four matching cards face down with anyone
 * offering the same number, and ring the bell on all nine.
 */
class CommodityGame(s: GameSetup) : RaceGame(s) {
    private val animals = rule("bullAndBear", false)
    private val ranks = VALUES.keys.take(n).toList()
    private val offers = arrayOfNulls<List<Card>>(n)
    private var moves = 0

    init {
        val pack = s.deck.filter { it.rank in ranks }.groupBy { it.rank }.values.flatMap { it.take(9) }.toMutableList()
        // The first Joker is the Bull, the second the Bear.
        if (animals) pack += s.deck.filter { it.suit == "JOKER" }.distinctBy { it.rank }.take(2)
        pack.shuffle(s.rng)
        dealAll(pack)
        turn = nextSeat(dealer) { it in s.ai }
    }

    private fun bull(c: Card) = c.rank == 15
    private fun bear(c: Card) = c.rank == 16
    private fun corner(x: Int): Int? {
        if (hands[x].any { bear(it) }) return null
        val goods = hands[x].filter { it.suit != "JOKER" }.groupBy { it.rank }.maxByOrNull { it.value.size } ?: return null
        val wild = hands[x].count { bull(it) }
        return goods.key.takeIf { goods.value.size + wild >= 9 }
    }

    private fun valid(cards: List<Card>) = cards.size in 1..rule("maxTradeSize", 4) && cards.filter { it.suit != "JOKER" }.map { it.rank }.distinct().size <= 1

    override fun options(seat: Int): List<Opt> = buildList {
        if (corner(seat) != null) add(Opt("RING", Msg("ringBell"), strong = true))
        for (same in hands[seat].groupBy { if (it.suit == "JOKER") 0 else it.rank }.values) for (k in 1..minOf(rule("maxTradeSize", 4), same.size)) addAll(match(seat, same.take(k)))
        if (offers[seat] != null) add(Opt("CANCEL", Msg("withdrawOffer")))
    }

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = (1..rule("maxTradeSize", 4)).toSet()
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        if (!valid(cards) || !hands[seat].containsAll(cards)) return emptyList()
        return (0 until n).filter { it != seat && offers[it]?.size == cards.size }.map { Opt("TRADE:$it", Msg("tradeWith", cards.size, SeatRef(it)), cards, button = false) } +
            Opt("OFFER", Msg("callOffer", cards.size), cards, button = false)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "RING" -> {
                val r = corner(seat)!!
                val worth = VALUES.getValue(r)
                // A corner that still holds the Bull with all nine cards pays double.
                points[seat] = if (animals && hands[seat].count { it.rank == r } == 9 && hands[seat].any { bull(it) }) worth * 2 else worth
                for (x in 0 until n) if (x != seat) points[x] = -20 * hands[x].count { it.suit == "JOKER" }
                log("corners", SeatRef(seat), RankRef(r), points[seat])
                over = true
                return
            }
            "CANCEL" -> offers[seat] = null
            "OFFER" -> { offers[seat] = opt.cards; log("calls", SeatRef(seat), opt.cards.size) }
            else -> {
                val x = opt.id.substringAfter(':').toInt()
                val got = offers[x]!!
                offers[x] = null
                offers[seat] = null
                hands[x].removeAll(got)
                hands[seat].removeAll(opt.cards)
                hands[x] += opt.cards
                hands[seat] += got
                log("tradesCards", SeatRef(seat), got.size, SeatRef(x))
            }
        }
        if (++moves > 400 * n) { over = true; log("raceBlocked"); return }
        tick(seat)
    }

    override val target: Int? get() = rule("matchTarget", 500)
    override fun status(viewer: Int) = Msg("pitStatus")
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, emptyList(), offers[x]?.let { Msg("offering", it.size) } ?: Msg("noOffer")) }
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = hands[viewer].sortedBy { it.rank }
    override fun reveal(seat: Int) = hands[seat] to null

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "RING") return 99.0
        if (opt.id == "CANCEL") return -3.0 + rng.nextDouble()
        val counts = hands[seat].groupBy { it.rank }.mapValues { it.value.size }
        val keep = counts.filter { it.key <= 14 }.maxByOrNull { it.value * 100 + VALUES.getValue(it.key) }!!.key
        val r = opt.cards[0].rank
        if (r == keep) return -20.0
        val whole = if (counts.getValue(r) == opt.cards.size) 1.0 else 0.0
        return if (opt.id == "OFFER") (if (offers[seat] != null) -1.0 else 0.5) + whole + rng.nextDouble() * 3 else 3.0 + whole + rng.nextDouble()
    }

    private companion object {
        val VALUES = linkedMapOf(14 to 100, 13 to 85, 12 to 80, 11 to 75, 10 to 65, 9 to 60, 8 to 55, 7 to 50, 6 to 45, 5 to 40, 4 to 35, 3 to 30)
    }
}

/** Four-of-a-Kind Dash and Spy Swap (James Bond): fill every private packet with four of a kind, one open packet at a time. */
class PacketRaceGame(s: GameSetup) : RaceGame(s) {
    private val center = mutableListOf<Card>()
    private val packets: List<List<MutableList<Card>>>
    private val open = IntArray(n) { -1 }
    /** The packets each Player has looked into. */
    private val opened = List(n) { mutableSetOf<Int>() }
    private var quiet = 0

    init {
        val d = s.deck.toMutableList()
        val size = rule("packetsPerPlayer", 0).takeIf { it > 0 } ?: if (n == 3) 4 else 6
        // Only whole ranks are in play, or some packet could never be finished.
        val ranks = d.groupBy { it.rank }.values.toList()
        val need = n * size + 1
        val cards = ranks.flatMap { r -> r.chunked(4).filter { it.size == 4 } }.shuffled(s.rng).take(need).flatten().shuffled(s.rng).toMutableList()
        repeat(4) { center += cards.removeAt(0) }
        packets = List(n) { List(size) { MutableList(4) { cards.removeAt(0) } } }
        turn = nextSeat(dealer) { it in s.ai }
    }

    private fun done(p: List<Card>) = p.map { it.rank }.distinct().size == 1

    override val handOrder get() = HandOrder.RANK
    override fun handView(viewer: Int): List<Card> = open[viewer].let { if (it < 0) emptyList() else packets[viewer][it] }

    override fun options(seat: Int): List<Opt> = buildList {
        val o = open[seat]
        if (o >= 0) for (h in packets[seat][o]) for (c in center) add(Opt("SWAP:${h.id}:${c.id}", Msg("swapFor", h, c), listOf(h), button = false))
        for (i in packets[seat].indices) if (i != o) add(Opt("OPEN:$i", Msg("openPacket", i + 1)))
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        if (p[0] == "OPEN") { open[seat] = p[1].toInt(); opened[seat] += p[1].toInt() } else {
            val mine = packets[seat][open[seat]]
            val h = mine.first { it.id == p[1].toInt() }
            val c = center.first { it.id == p[2].toInt() }
            mine[mine.indexOf(h)] = c
            center[center.indexOf(c)] = h
            quiet = if (done(mine)) 0 else quiet + 1
            points[seat] = 0
            if (packets[seat].all { done(it) }) {
                points[seat] = 1
                log("allPacketsDone", SeatRef(seat))
                over = true
                return
            }
        }
        tick(seat)
    }

    override val unit get() = "wins"
    override val target: Int? get() = rule("matchTarget", 1)
    override fun table(viewer: Int) = center.toList()
    override fun status(viewer: Int) = Msg("packetStatus", packets[viewer].count { done(it) }, packets[viewer].size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), if (open[it] < 0) Msg("nothingOpen") else Msg("openPacket", open[it] + 1)) }

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        val opts = options(seat)
        // A packet nobody has opened yet is unknown to its owner too.
        fun full(i: Int) = i in opened[seat] && done(packets[seat][i])
        // Aim every packet at its own rank, preferring ranks this Player holds most of.
        val held = opened[seat].flatMap { packets[seat][it] }.groupBy { it.rank }.mapValues { it.value.size }
        val o = open[seat]
        val taken = opened[seat].filter { it != o && full(it) }.map { packets[seat][it][0].rank }
        if (o < 0 || done(packets[seat][o]) || rng.nextInt(12) < 11 - tier) {
            val todo = opts.filter { it.id.startsWith("OPEN") && !full(it.id.substringAfter(':').toInt()) }
            if (todo.isNotEmpty() && (o < 0 || done(packets[seat][o]) || rng.nextInt(3) == 0)) return todo[rng.nextInt(todo.size)]
        }
        val mine = packets[seat][o]
        val count = mine.groupBy { it.rank }.mapValues { it.value.size }
        val aim = count.keys.maxBy { count.getValue(it) * 10 + (held[it] ?: 0) - (if (it in taken) 1 else 0) + rng.nextDouble() * 5 }
        opts.filter { it.id.startsWith("SWAP") }.firstOrNull { x -> x.cards[0].rank != aim && center.first { it.id == x.id.substringAfterLast(':').toInt() }.rank == aim }?.let { return it }
        // Nothing useful on the table: feed it a card other packets want back, or look elsewhere.
        val opens = opts.filter { it.id.startsWith("OPEN") && !full(it.id.substringAfter(':').toInt()) }
        if (opens.isNotEmpty() && rng.nextInt(5) < 3) return opens[rng.nextInt(opens.size)]
        val swaps = opts.filter { it.id.startsWith("SWAP") && it.cards[0].rank != aim }
        return if (swaps.isEmpty()) opts[rng.nextInt(opts.size)] else swaps[rng.nextInt(swaps.size)]
    }
    // Swapping at random undoes everybody's packets, and the race would never end.
    override fun slip(seat: Int, rng: Random): Opt = choose(seat, AiSkill.LOWEST, rng)
}

/** California Speed: cover any of the eight table cards that share a rank; first to run out of cards wins. */
class CaliforniaSpeedGame(s: GameSetup) : RaceGame(s) {
    private val stacks = List(2) { p -> s.deck.filterIndexed { i, _ -> i % 2 == p }.toMutableList() }
    /** Piles 0 to 3 lie on Seat 0's side. */
    private val piles = List(8) { mutableListOf<Card>() }
    private val open = mutableSetOf<Int>()
    private var redeals = 0

    init {
        lay()
        turn = nextSeat(dealer) { it in s.ai }
    }

    private fun mark() {
        for (same in piles.indices.filter { piles[it].isNotEmpty() }.groupBy { piles[it].last().rank }.values) if (same.size > 1) open += same
    }

    /** Deals four each, scooping and dealing again until two cards match. */
    private fun lay() {
        open.clear()
        while (true) {
            for (p in 0..1) for (i in 0..3) if (stacks[p].isNotEmpty()) piles[p * 4 + i] += stacks[p].removeAt(0)
            mark()
            if (settled()) return
            if (open.isNotEmpty()) return
            scoop()
        }
    }

    private fun scoop() {
        redeals++
        for (p in 0..1) {
            val back = (0..3).flatMap { piles[p * 4 + it] }.shuffled(s.rng)
            for (i in 0..3) piles[p * 4 + i].clear()
            stacks[p] += back
            stacks[p].shuffle(s.rng)
        }
    }

    private fun settled(): Boolean {
        val out = (0..1).filter { stacks[it].isEmpty() }
        val w = out.singleOrNull() ?: if (redeals > 60) (0..1).minBy { stacks[it].size } else return false
        points[w] = 1
        log("goesOut", SeatRef(w))
        over = true
        return true
    }

    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int): List<Card> = piles.mapNotNull { it.lastOrNull() }
    override fun options(seat: Int): List<Opt> = open.sorted().map { Opt("COVER:$it", Msg("coverCard", piles[it].last()), listOf(piles[it].last()), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        val i = opt.id.substringAfter(':').toInt()
        val c = stacks[seat].removeAt(0)
        piles[i] += c
        open -= i
        log("covers", SeatRef(seat), c)
        if (settled()) return
        mark()
        if (open.isEmpty()) {
            log("noMatches")
            scoop()
            lay()
        }
        if (!over) tick(seat)
    }

    override val unit get() = "wins"
    override fun status(viewer: Int) = Msg("stackStatus", stacks[viewer].size, stacks[1 - viewer].size)
    override fun rows(viewer: Int) = (0..1).map { p -> SeatRow(p, (0..3).mapNotNull { piles[p * 4 + it].lastOrNull() }, Msg("cardCount", stacks[p].size)) }
}

/**
 * Spit: five stock piles each, race the top cards one rank up or down onto two spit piles. Whoever clears a side
 * takes the smaller pile, and the cards carry over until somebody owns none.
 */
class SpitGame(s: GameSetup) : RaceGame(s) {
    private val stock: List<List<MutableList<Card>>>
    private val spit: List<MutableList<Card>>
    private val center = List(2) { mutableListOf<Card>() }
    /** Who may still slap a pile once a side is cleared; null while cards are being played. */
    private var slapping = false
    private val order = s.deck.sortedWith(compareBy({ it.suit }, { it.rank }))
    private var owners = ""
    private var spits = 0

    init {
        val mine = List(2) { p ->
            val had = s.carry.takeIf { it.length == order.size }
            (if (had == null) s.deck.filterIndexed { i, _ -> i % 2 == p } else order.filterIndexed { i, _ -> had[i].digitToInt() == p }).shuffled(s.rng).toMutableList()
        }
        stock = mine.map { m ->
            val five = List(5) { mutableListOf<Card>() }
            for (row in 0..4) for (i in row..4) if (m.isNotEmpty()) five[i] += m.removeAt(0)
            five
        }
        spit = mine
        turn = nextSeat(dealer) { it in s.ai }
        doSpit()
    }

    private fun step(a: Card, b: Card) = kotlin.math.abs(low(a) - low(b)).let { it == 1 || it == 12 }
    private fun tops(x: Int) = stock[x].mapNotNull { it.lastOrNull() }
    private fun left(x: Int) = stock[x].sumOf { it.size }
    private fun canPlay(x: Int) = tops(x).any { t -> center.any { it.isNotEmpty() && step(t, it.last()) } } ||
        (stock[x].any { it.isEmpty() } && stock[x].any { it.size > 1 })

    /** Both turn a card from the spit pile together; alone, a Player may turn onto either pile. */
    private fun doSpit() {
        spits++
        while (!over) {
            if (spit.all { it.isEmpty() }) {
                // Nothing left to turn: the smaller side takes the smaller pile.
                log("raceBlocked")
                val first = if (left(0) <= left(1)) 0 else 1
                return settle(first, if (center[0].size <= center[1].size) 0 else 1)
            }
            for (p in 0..1) if (spit[p].isNotEmpty()) center[p] += spit[p].removeAt(spit[p].size - 1)
            log("spitCalled")
            if ((0..1).any { canPlay(it) }) return
        }
    }

    override fun mayAct(seat: Int) = !over
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int): List<Card> = tops(viewer)

    override fun options(seat: Int): List<Opt> = buildList {
        if (slapping) {
            for (i in 0..1) add(Opt("SLAP:$i", Msg("slapPile", i + 1, center[i].size), strong = true))
            return@buildList
        }
        for (t in tops(seat)) {
            for (i in 0..1) if (center[i].isNotEmpty() && step(t, center[i].last())) add(Opt("PLAY:${t.id}:$i", Msg("playOnCard", t, center[i].last()), listOf(t), button = false))
            if (stock[seat].any { it.isEmpty() } && stock[seat].first { it.lastOrNull() == t }.size > 1) add(Opt("FILL:${t.id}", Msg("fillGap", t), listOf(t), button = false))
        }
        if (isEmpty()) add(Opt("WAIT", Msg("pass")))
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "SLAP" -> return settle(seat, p[1].toInt())
            "PLAY" -> {
                val c = opt.cards.single()
                stock[seat].first { it.lastOrNull() == c }.removeAt(stock[seat].first { it.lastOrNull() == c }.size - 1)
                center[p[2].toInt()] += c
                if (left(seat) == 0) {
                    log("clearsStock", SeatRef(seat))
                    slapping = true
                    if (center.any { it.isEmpty() }) return settle(seat, center.indexOfFirst { it.isEmpty() })
                }
            }
            "FILL" -> {
                val c = opt.cards.single()
                val from = stock[seat].first { it.lastOrNull() == c }
                from.removeAt(from.size - 1)
                stock[seat].first { it.isEmpty() } += c
            }
        }
        if (!slapping && (0..1).none { canPlay(it) }) doSpit()
        if (!over) tick(seat) { slapping || canPlay(it) }
    }

    private fun settle(first: Int, pile: Int) {
        val own = List(2) { p -> (center[if (p == first) pile else 1 - pile] + spit[p] + stock[p].flatten()).map { it.id }.toSet() }
        owners = order.joinToString("") { if (it.id in own[0]) "0" else "1" }
        log("takesPile", SeatRef(first), center[pile].size)
        points[first] = 1
        over = true
        champion = (0..1).firstOrNull { own[it].isEmpty() }
    }

    override fun carryOut() = owners
    override val unit get() = "wins"
    override val target: Int? get() = null
    override fun table(viewer: Int) = center.mapNotNull { it.lastOrNull() }
    override fun status(viewer: Int) = if (slapping) Msg("slapStatus", center[0].size, center[1].size) else Msg("stackStatus", left(viewer) + spit[viewer].size, left(1 - viewer) + spit[1 - viewer].size)
    override fun rows(viewer: Int) = (0..1).map { SeatRow(it, tops(it), Msg("cardCount", left(it))) }
    override fun value(seat: Int, opt: Opt, rng: Random) = when (opt.id.substringBefore(':')) {
        "SLAP" -> -center[opt.id.substringAfter(':').toInt()].size.toDouble()
        "PLAY" -> 5.0
        "FILL" -> 3.0
        else -> 0.0
    }
}

internal val raceGames: Map<String, GameSpec> = mapOf(
    "nertz" to GameSpec(packs = { _, n -> n }, houseRules = listOf(
        GameRules.pick("blitzPileSize", 13, listOf(10, 13), "Nertz Pile", "Cards in the pile each Player races to clear."),
        GameRules.pick("stockFlipCount", 3, listOf(1, 3), "Stock Flip", "Cards turned over from the stock at a time."),
        GameRules.flag("callNertz", true, "Call To Stop", "The race goes on until the Player with an empty pile calls it. Off: it stops at once."),
        GameRules.target(100, 50, 100, 200)
    )) { PatienceRaceGame(it, posts = false, refill = false) },
    "racing-demon" to GameSpec(packs = { _, n -> n }, drops = setOf("demonPileSize"), houseRules = listOf(
        GameRules.pick("blitzPileSize", 13, listOf(10, 13), "Demon Pile", "Cards in the pile each Player races to clear."),
        GameRules.pick("stockFlipCount", 3, listOf(1, 3), "Stock Flip", "Cards turned over from the stock at a time."),
        GameRules.target(100, 50, 100, 200)
    )) { PatienceRaceGame(it, posts = false, refill = true) },
    "lightning-deck-race" to GameSpec(packs = { _, n -> n }, deck = { _, _ -> DeckSystemIds.FOUR_SUIT_ROOK_57 }, houseRules = listOf(
        GameRules.pick("blitzPileSize", 10, listOf(8, 10, 13), "Blitz Pile", "Cards in the pile each Player races to clear."),
        GameRules.pick("stockFlipCount", 3, listOf(1, 3), "Stock Flip", "Cards turned over from the stock at a time."),
        GameRules.target(75, 50, 75, 100)
    )) { PatienceRaceGame(it, posts = true, refill = true) },
    "commodity-pit" to GameSpec(packs = { _, _ -> 3 }, deck = { _, _ -> DeckSystemIds.FRENCH_54_JOKERS }, houseRules = listOf(
        GameRules.pick("maxTradeSize", 4, listOf(3, 4), "Largest Trade", "Most cards that can change hands in one trade."),
        GameRules.flag("bullAndBear", false, "Bull And Bear", "Adds a wild Bull and a Bear nobody can win with. Being caught with either costs 20."),
        GameRules.target(500, 300, 500, 1000)
    )) { CommodityGame(it) },
    "four-of-a-kind-dash" to GameSpec(packs = { _, n -> if (n == 2) 1 else (n * 24 + 4 + 51) / 52 }, drops = setOf("pilesPerSeat"), houseRules = listOf(
        GameRules.pick("packetsPerPlayer", 6, listOf(4, 6), "Packets", "Four-card packets each Player must turn into four of a kind."),
        GameRules.target(1, 1, 3, 5)
    )) { PacketRaceGame(it) },
    "spy-swap-quartets" to GameSpec(drops = setOf("centerFaceUpCount", "packetsPerPlayer"), houseRules = listOf(GameRules.target(1, 1, 3, 5))) { PacketRaceGame(it) },
    "california-speed" to GameSpec(houseRules = listOf(GameRules.target(1, 1, 3, 5))) { CaliforniaSpeedGame(it) },
    "spit" to GameSpec { SpitGame(it) },
    "spoons" to GameSpec(packs = { _, n -> if (n > 12) 2 else 1 }, houseRules = listOf(
        GameRules.flag("bluffGrabAllowed", false, "Fake Grabs", "You may fake a grab. Anyone fooled takes the letter.")
    )) { PassingRaceGame(it, suitSet = false, word = "SPOONS") },
    "pig-race" to GameSpec(houseRules = listOf(
        GameRules.flag("bluffGrabAllowed", false, "Fake Grabs", "You may fake a grab. Anyone fooled takes the letter.")
    )) { PassingRaceGame(it, suitSet = false, word = "PIG") }
)
