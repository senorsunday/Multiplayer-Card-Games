package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

enum class Shape { SINGLE, PAIR, TRIPLE, QUAD, RUN, PAIR_RUN, TRIPLE_RUN, FULL_HOUSE, TRIPLE_ONE, WINGS_ONE, WINGS_TWO, QUAD_TWO, QUAD_PAIRS, FIVE, BOMB }

/** A playable combination. Combinations of one [shape] and size compare by [key]; bombs by [bomb] first. */
class Combo(val cards: List<Card>, val shape: Shape, val key: Int, val bomb: Int = 0)

/**
 * Climbing: beat the last play with a higher one of the same shape or pass, and the last to play leads again.
 * Each game says which shapes it knows, how cards rank and what bombs do.
 */
abstract class ClimbGame(s: GameSetup) : TableGame(s) {
    protected var prev: Combo? = null
    protected var owner = -1
    protected val passed = BooleanArray(n)
    /** Seats that have got rid of their cards, first one first. */
    protected val outs = mutableListOf<Int>()
    protected val shown = mutableListOf<Card>()
    protected var bombs = 0
    protected val playsMade = IntArray(n)
    /** A card the very first play has to contain. */
    protected var opener: Card? = null
    protected var stage = "PLAY"

    /** Strength of a card on its own. */
    protected abstract fun order(c: Card): Int
    /** Strength of a card's suit among cards of its rank; the same for all where suits don't count. */
    protected open fun suitOrder(c: Card): Int = 0
    protected open fun wild(c: Card) = false
    /** Every way [cards] can be read as a combination. */
    protected abstract fun read(cards: List<Card>): List<Combo>
    /** A Player who passes is out until the next lead. */
    protected open val passIsFinal get() = false
    protected open val mustBeat get() = false
    protected open fun beats(c: Combo, p: Combo): Boolean =
        if (c.bomb > 0 || p.bomb > 0) c.bomb > p.bomb || c.bomb == p.bomb && c.key > p.key && c.cards.size == p.cards.size
        else c.shape == p.shape && c.cards.size == p.cards.size && c.key > p.key
    protected fun active(x: Int) = x !in outs && hands[x].isNotEmpty()

    // ---- Reading cards ----

    protected fun same(cards: List<Card>) = cards.filter { !wild(it) }.map { it.rank to (it.suit == "JOKER") }.distinct().size <= 1
    protected fun setKey(cards: List<Card>) = cards.filter { !wild(it) }.ifEmpty { cards }.maxOf { order(it) }

    /**
     * The top rank of a run holding [width] cards of each rank, or null. [low]..[high] are the ranks a run may
     * cover; with [aceLow] an Ace may also stand below the Two.
     */
    protected fun runTop(cards: List<Card>, width: Int, least: Int, low: Int, high: Int, aceLow: Boolean = false): Int? {
        if (cards.size % width != 0) return null
        val len = cards.size / width
        if (len < least) return null
        val fixed = cards.filter { !wild(it) }
        if (fixed.any { it.suit == "JOKER" }) return null
        fun fit(ranks: List<Int>, from: Int): Int? {
            if (ranks.groupBy { it }.values.any { it.size > width }) return null
            return (high - len + 1 downTo from).firstOrNull { st -> ranks.all { it in st until st + len } }?.let { it + len - 1 }
        }
        return fit(fixed.map { it.rank }, low) ?: if (aceLow && fixed.any { it.rank == 14 }) fit(fixed.map { if (it.rank == 14) 1 else it.rank }, 1) else null
    }

    /** The triple's rank in a full house, best reading first. */
    protected fun fullHouse(cards: List<Card>): Int? {
        if (cards.size != 5) return null
        val fixed = cards.filter { !wild(it) }
        if (fixed.any { it.suit == "JOKER" }) return null
        val g = fixed.groupBy { it.rank }
        if (g.size > 2 || g.values.any { it.size > 3 }) return null
        if (g.size < 2) return null
        return g.filter { (r, _) -> g.all { (r2, c) -> r2 == r || c.size <= 2 } }.values.maxOfOrNull { order(it[0]) }
    }

    // ---- Finding plays ----

    /** Candidate plays; [read] throws out the ones this game does not know. */
    protected open fun candidates(hand: List<Card>): List<List<Card>> {
        val out = mutableListOf<List<Card>>()
        val wilds = hand.filter { wild(it) }
        val plain = hand.filter { !wild(it) }.sortedWith(compareBy({ order(it) }, { suitOrder(it) }))
        val groups = plain.groupBy { if (it.suit == "JOKER" || it.suit == "SPECIAL") -it.id - 1 else it.rank }.values.toList()
        for (w in wilds) out += listOf(w)
        for (g in groups) {
            for (k in 1..g.size) { out += g.take(k); if (k < g.size) out += g.takeLast(k) }
            for (w in 1..wilds.size) { out += g + wilds.take(w); if (g.size > 1) out += g.take(1) + wilds.take(w); if (g.size > 2) out += g.take(2) + wilds.take(w) }
        }
        plain.filter { it.suit == "JOKER" }.let { j -> if (j.size > 1) { out += j; for (a in j) for (b in j) if (a.id < b.id) out += listOf(a, b) } }
        fun rankOf(c: Card) = c.rank
        val byRank = plain.filter { it.suit != "JOKER" }.groupBy { rankOf(it) }
        val low = byRank + (byRank[14]?.let { mapOf(1 to it) } ?: emptyMap()).filterKeys { it !in byRank }
        fun runs(pool: Map<Int, List<Card>>, width: Int, least: Int) {
            for (st in 1..13) {
                val got = mutableListOf<Card>()
                var gaps = 0
                for (r in st..14) {
                    val have = pool[r].orEmpty().take(width)
                    gaps += width - have.size
                    if (gaps > wilds.size || gaps > 2) break
                    got += have
                    if (r - st + 1 >= least) out += got + wilds.take(gaps)
                }
            }
        }
        runs(low, 1, 3)
        runs(low, 2, 2)
        runs(low, 3, 2)
        // Where suits count, the best card of each rank makes the best run.
        if (plain.any { suitOrder(it) > 0 }) { val best = low.mapValues { it.value.reversed() }; runs(best, 1, 3); runs(best, 2, 2) }
        for (su in plain.map { it.suit }.distinct()) {
            val suited = plain.filter { it.suit == su }
            runs(suited.groupBy { it.rank } + (suited.filter { it.rank == 14 }.takeIf { it.isNotEmpty() }?.let { mapOf(1 to it) } ?: emptyMap()), 1, 3)
            if (suited.size >= 5) { out += suited.take(5); out += suited.takeLast(5); out += suited.take(4) + suited.last() }
        }
        // Triples and fours with cards attached, cheapest first.
        val pairsUp = groups.filter { it.size >= 2 }
        for (t in groups.filter { it.size >= 3 || it.size == 2 && wilds.isNotEmpty() }) {
            val three = if (t.size >= 3) t.take(3) else t + wilds[0]
            for (g in groups) if (g !== t) { out += three + g[0]; if (g.size >= 2) out += three + g.take(2) }
            if (t.size == 4) {
                val rest = groups.filter { it !== t }.flatten()
                for (c in rest.take(4)) out += t + c
                if (rest.size >= 2) out += t + rest.take(2)
                if (pairsUp.size > 2) out += t + pairsUp.filter { it !== t }.take(2).flatMap { it.take(2) }
            }
        }
        val threes = byRank.filter { it.value.size >= 3 }.keys.sorted()
        for (i in threes.indices) for (j in i + 1..threes.size) {
            val run = threes.subList(i, j)
            if (run.size < 2 || run.last() - run.first() != run.size - 1) continue
            val body = run.flatMap { byRank.getValue(it).take(3) }
            val rest = groups.filter { g -> g[0].rank !in run }
            if (rest.flatten().size >= run.size) out += body + rest.flatten().take(run.size)
            val two = rest.filter { it.size >= 2 }
            if (two.size >= run.size) out += body + two.take(run.size).flatMap { it.take(2) }
        }
        return out
    }

    protected open fun allowed(seat: Int, c: Combo): Boolean = (prev.let { it == null || beats(c, it) }) && (opener == null || c.cards.any { it.id == opener!!.id })

    /** The strongest reading of [cards] that may be played now. */
    protected fun reading(seat: Int, cards: List<Card>): Combo? = read(cards).filter { allowed(seat, it) }.maxByOrNull { it.bomb * 1000 + it.key }

    private var cacheKey = -1
    private var cache: List<Combo> = emptyList()
    private var version = 0
    protected fun changed() { version++ }
    protected fun plays(seat: Int): List<Combo> {
        val key = version * 16 + seat
        if (key != cacheKey) {
            cache = candidates(hands[seat]).distinctBy { c -> c.map { it.id }.sorted() }.filter { c -> c.map { it.id }.distinct().size == c.size }.mapNotNull { reading(seat, it) }
            cacheKey = key
        }
        return cache
    }

    protected fun playOpt(cards: List<Card>) = Opt("PLAY", if (cards.size == 1) Msg("playCard", cards[0]) else Msg("playCards", cards.sortedBy { order(it) }), cards, button = false)
    protected fun climbOptions(seat: Int): List<Opt> {
        val p = plays(seat)
        return p.map { playOpt(it.cards) } + if (prev != null && !(mustBeat && p.isNotEmpty())) listOf(Opt("PASS", Msg("pass"), strong = true)) else emptyList()
    }

    override fun options(seat: Int): List<Opt> = climbOptions(seat)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (stage == "PLAY" && seat == turn) prev?.let { super.pickSizes(seat, listed) + it.cards.size } ?: emptySet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>): List<Opt> =
        if (stage == "PLAY") (if (seat == turn && cards.isNotEmpty() && reading(seat, cards) != null) listOf(playOpt(cards)) else emptyList()) else super.match(seat, cards)
    override fun selectable(seat: Int): Set<Int> = if (stage == "PLAY") answers(seat).mapTo(HashSet()) { it.id } else super.selectable(seat)

    /**
     * The cards of [seat] that may be part of a play now. Against a single card, a pair or the like those are the higher
     * ones. With a bomb or a wild card in the hand, or against longer combinations, any card might be, so all of them are.
     */
    protected fun answers(seat: Int): List<Card> {
        val hand = hands[seat]
        val led = prev?.cards ?: return hand
        if (!same(led) || (led + hand).any { wild(it) }) return hand
        val plays = plays(seat).map { it.cards }
        if (plays.any { it.size != led.size || !same(it) } || hand.groupBy { it.rank }.values.any { it.size > 3 }) return hand
        val ranks = plays.flatten().mapTo(HashSet()) { it.rank to (it.suit == "JOKER") }
        return hand.filter { (it.rank to (it.suit == "JOKER")) in ranks }
    }

    override fun apply(seat: Int, opt: Opt) = climb(seat, opt)

    protected fun climb(seat: Int, opt: Opt) {
        changed()
        if (opt.id == "PASS") {
            passed[seat] = true
            log("passes", SeatRef(seat))
            return onward(seat)
        }
        val c = reading(seat, opt.cards)!!
        take(seat, opt.cards)
        if (!passIsFinal) passed.fill(false)
        val was = prev
        prev = c
        owner = seat
        opener = null
        playsMade[seat]++
        if (c.bomb > 0) bombs++
        shown.clear()
        shown += c.cards.sortedBy { order(it) }
        log(if (c.cards.size == 1) "playsCard" else if (c.bomb > 0) "playsBomb" else "playsCards", SeatRef(seat), if (c.cards.size == 1) c.cards[0] else shown.toList())
        if (hands[seat].isEmpty()) { outs += seat; log("goesOut", SeatRef(seat)); if (finished()) return }
        played(seat, c, was)
    }

    /** What happens after a play that did not end the Deal. */
    protected open fun played(seat: Int, c: Combo, was: Combo?) = onward(seat)

    protected fun onward(seat: Int, skip: Int = 0) {
        var left = skip
        for (i in 1..n) {
            val x = (seat + i) % n
            if (!active(x) || passed[x] || x == owner) continue
            if (left-- > 0) continue
            turn = x
            return
        }
        clear(owner)
    }

    /** Ends the trick; [leader] starts the next one, or the next Player still in. */
    protected fun clear(leader: Int) {
        changed()
        trickOver(leader)
        prev = null
        shown.clear()
        passed.fill(false)
        if (over) return
        turn = if (active(leader)) leader else nextSeat(leader) { active(it) }
        afterClear()
        log("leadsAgain", SeatRef(turn))
    }
    /** Last word on who leads, once the table is clear. */
    protected open fun afterClear() = Unit
    protected open fun trickOver(winner: Int) = Unit

    /** Ends the Deal once it is decided. */
    protected abstract fun finished(): Boolean

    override fun table(viewer: Int): List<Card> = shown.toList()
    override fun status(viewer: Int): Msg = opener?.let { Msg("forcedToTake", SeatRef(turn), it) }
        ?: if (prev == null) Msg("leadStatus", SeatRef(turn)) else Msg("beatStatus", SeatRef(turn), SeatRef(owner))
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), if (it in outs) Msg("placeNote", outs.indexOf(it) + 1) else Msg("cardCount", hands[it].size)) }
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int): List<Card> = hands[viewer].sortedBy { order(it) }

    // ---- AI ----

    protected fun friends(a: Int, b: Int) = a != b && teams?.any { a in it && b in it } == true

    /** Turns it would take to get rid of [h] by leading every time, roughly. */
    protected fun length(h: List<Card>): Double {
        val g = h.filter { !wild(it) }.groupBy { if (it.suit == "JOKER" || it.suit == "SPECIAL") -it.id - 1 else it.rank }
        return g.values.sumOf { if (it.size >= 4) 0.4 else (if (order(it[0]) >= 14) 0.45 else 1.0) } - h.count { wild(it) } * 0.4
    }

    protected open fun rate(seat: Int, c: Combo): Double {
        val rest = hands[seat].filter { it !in c.cards }
        if (rest.isEmpty()) return 1000.0
        val gain = (length(hands[seat]) - length(rest)) * 4 + c.cards.size * 0.5
        val high = c.cards.sumOf { maxOf(0, order(it) - 11) } * 0.55
        val danger = (0 until n).filter { it != seat && active(it) && !friends(seat, it) }.minOfOrNull { hands[it].size } ?: 99
        val bomb = if (c.bomb > 0) (if (danger <= 4 || rest.size <= 5) 1.0 else 9.0) else 0.0
        return if (prev == null) gain - c.cards.maxOf { order(it) } * 0.35 - high - bomb + (if (danger == 1 && c.cards.size == 1) -8 + order(c.cards[0]) * 0.8 else 0.0)
        else gain - high * 0.8 - bomb + 1.5 + (if (danger <= 3) 4.0 else 0.0) - (if (owner >= 0 && friends(seat, owner)) 7.0 + (if (hands[owner].size <= 3) 6 else 0) else 0.0)
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id) { "PLAY" -> reading(seat, opt.cards)?.let { rate(seat, it) } ?: -99.0; else -> 0.0 }
}

private fun twoHigh(c: Card) = if (c.suit == "JOKER") c.rank + 2 else if (c.rank == 2) 15 else c.rank

/** Big Two, Capsa Banting and Pusoy Dos: singles, pairs, triples and five-card poker hands, with suits ranked. */
class BigTwoGame(s: GameSetup, private val kind: Kind) : ClimbGame(s) {
    enum class Kind { BIG_TWO, CAPSA, PUSOY }
    private val suitsUp = if (kind == Kind.PUSOY) listOf("CLUBS", "SPADES", "HEARTS", "DIAMONDS") else listOf("DIAMONDS", "CLUBS", "HEARTS", "SPADES")

    init {
        dealFrom(s.deck.toMutableList(), 13)
        val low = hands.flatten().minBy { fine(it) }
        turn = (0 until n).first { low in hands[it] }
        if (s.dealNumber == 1 || rule("lowCardOpens", true)) opener = low else turn = nextSeat(dealer)
    }

    override fun order(c: Card) = twoHigh(c)
    override fun suitOrder(c: Card) = suitsUp.indexOf(c.suit)
    private fun fine(c: Card) = twoHigh(c) * 4 + suitOrder(c)
    override fun read(cards: List<Card>): List<Combo> {
        val top = cards.maxOf { fine(it) }
        if (cards.size <= 3) return if (same(cards)) listOf(Combo(cards, listOf(Shape.SINGLE, Shape.PAIR, Shape.TRIPLE)[cards.size - 1], top)) else emptyList()
        if (cards.size != 5) return if (kind == Kind.CAPSA && cards.size == 4 && same(cards)) listOf(Combo(cards, Shape.QUAD, top)) else emptyList()
        val g = cards.groupBy { it.rank }.values.sortedByDescending { it.size }
        val suited = cards.map { it.suit }.distinct().size == 1
        // The Two is low inside a straight, and an Ace may stand at either end.
        val run = runTop(cards, 1, 5, 2, 14, aceLow = true)
        val runKey = run?.let { r -> r * 4 + suitsUp.indexOf(cards.first { it.rank == r }.suit) }
        val five = when {
            suited && run != null -> 4000 + runKey!!
            g[0].size == 4 -> 3000 + fine(g[0].maxBy { fine(it) })
            g[0].size == 3 && g[1].size == 2 -> 2000 + fine(g[0].maxBy { fine(it) })
            suited -> 1000 + top
            run != null -> runKey!!
            else -> return emptyList()
        }
        return listOf(Combo(cards, Shape.FIVE, five))
    }

    /** Capsa: four of a kind or a straight flush also takes a single Two or a pair of them. */
    override fun beats(c: Combo, p: Combo): Boolean = super.beats(c, p) ||
        kind == Kind.CAPSA && p.cards.all { it.rank == 2 } && p.cards.size <= 2 && (c.shape == Shape.QUAD || c.shape == Shape.FIVE && c.key >= 3000)

    override fun finished(): Boolean {
        over = true
        fun cost(x: Int): Int {
            val k = hands[x].size
            val base = if (k == 13) k * 3 else if (k >= 10) k * 2 else k
            return if (rule("twosDouble", kind != Kind.BIG_TWO) && hands[x].any { it.rank == 2 }) base * 2 else base
        }
        // Everybody settles the difference with everybody else.
        for (x in 0 until n) points[x] = (0 until n).sumOf { cost(it) } - n * cost(x)
        return true
    }
}

/** Tiến Lên: runs of three or more, and runs of pairs or four of a kind that chop Twos. */
class TienLenGame(s: GameSetup) : ClimbGame(s) {
    private val suitsUp = listOf("SPADES", "CLUBS", "DIAMONDS", "HEARTS")
    init {
        dealFrom(s.deck.toMutableList(), 13)
        val low = hands.flatten().minBy { fine(it) }
        if (s.dealNumber == 1) { turn = (0 until n).first { low in hands[it] }; opener = low } else turn = s.carry.toIntOrNull() ?: 0
        // Some hands win as soon as they are dealt.
        if (rule("instantWins", true)) (1..n).map { (dealer + it) % n }.firstOrNull { x ->
            val g = hands[x].groupBy { it.rank }
            g[2]?.size == 4 || (3..14).all { it in g } || g.values.sumOf { it.size / 2 } >= 6
        }?.let { x -> log("winsAtOnce", SeatRef(x)); win(x) }
    }
    override fun order(c: Card) = twoHigh(c)
    override fun suitOrder(c: Card) = suitsUp.indexOf(c.suit)
    private fun fine(c: Card) = twoHigh(c) * 4 + suitOrder(c)
    override val passIsFinal get() = true
    override fun read(cards: List<Card>): List<Combo> {
        val top = cards.maxOf { fine(it) }
        if (cards.size <= 4 && same(cards)) return listOf(Combo(cards, listOf(Shape.SINGLE, Shape.PAIR, Shape.TRIPLE, Shape.QUAD)[cards.size - 1], top))
        if (runTop(cards, 1, 3, 3, 14) != null) return listOf(Combo(cards, Shape.RUN, top))
        if (runTop(cards, 2, 3, 3, 14) != null) return listOf(Combo(cards, Shape.PAIR_RUN, top))
        return emptyList()
    }
    override fun beats(c: Combo, p: Combo): Boolean {
        if (super.beats(c, p)) return true
        val pairs = if (c.shape == Shape.PAIR_RUN) c.cards.size / 2 else 0
        if (p.cards.all { it.rank == 2 } && p.shape != Shape.QUAD) return pairs >= p.cards.size + 2 || c.shape == Shape.QUAD && p.cards.size == 1
        // Longer chops cap shorter ones.
        return c.shape == Shape.QUAD && p.shape == Shape.PAIR_RUN && p.cards.size == 6 || pairs >= 4 && (p.shape == Shape.QUAD || p.shape == Shape.PAIR_RUN && p.cards.size < c.cards.size)
    }
    private fun win(x: Int) { points[x] = 1; winner = x; over = true }
    private var winner = 0
    override fun finished(): Boolean { win(outs[0]); return true }
    override fun carryOut() = points.indexOfFirst { it > 0 }.coerceAtLeast(0).toString()
    override val unit get() = "wins"
}

/** Zheng Shangyou: beat the lead if you can; the first one out counts everybody's cards. */
class ZhengGame(s: GameSetup) : ClimbGame(s) {
    init {
        dealAll(s.deck.toMutableList())
        turn = s.carry.toIntOrNull() ?: (0 until n).first { x -> hands[x].any { it.rank == 3 && it.suit == "DIAMONDS" } }
    }
    override fun order(c: Card) = twoHigh(c)
    override val mustBeat get() = rule("mustBeatIfAble", true)
    override fun read(cards: List<Card>) = landlordShapes(cards, wings = true, quadTwo = false)
    override fun finished(): Boolean {
        val w = outs[0]
        for (x in 0 until n) if (x != w) {
            val k = hands[x].size * (if (playsMade[x] == 0) 2 else 1)
            points[w] += k
            if (playsMade[x] == 0) log("springLocked", SeatRef(x))
        }
        over = true
        return true
    }
    override fun carryOut() = points.indices.maxBy { points[it] }.toString()
}

/** Shapes shared by Dou Dizhu and its cousins: runs, runs of pairs and triples, and triples that carry cards. */
private fun landlordShapesOf(cards: List<Card>, order: (Card) -> Int, run: (Int, Int) -> Int?, wings: Boolean, quadTwo: Boolean): List<Combo> {
    val g = cards.groupBy { if (it.suit == "JOKER") -it.rank else it.rank }.values.sortedByDescending { it.size }
    val k = cards.size
    val key = order(g[0].maxBy { order(it) })
    if (k == 2 && cards.all { it.suit == "JOKER" } && cards[0].rank != cards[1].rank) return listOf(Combo(cards, Shape.BOMB, 99, 99))
    if (g.size == 1) return when (k) { 1 -> listOf(Combo(cards, Shape.SINGLE, key)); 2 -> listOf(Combo(cards, Shape.PAIR, key)); 3 -> listOf(Combo(cards, Shape.TRIPLE, key)); 4 -> listOf(Combo(cards, Shape.BOMB, key, 1)); else -> emptyList() }
    run(1, 5)?.let { return listOf(Combo(cards, Shape.RUN, it)) }
    run(2, 3)?.let { return listOf(Combo(cards, Shape.PAIR_RUN, it)) }
    run(3, 2)?.let { return listOf(Combo(cards, Shape.TRIPLE_RUN, it)) }
    if (!wings) return emptyList()
    val out = mutableListOf<Combo>()
    if (k == 4 && g[0].size == 3) out += Combo(cards, Shape.TRIPLE_ONE, key)
    if (k == 5 && g[0].size == 3 && g[1].size == 2) out += Combo(cards, Shape.FULL_HOUSE, key)
    // Consecutive triples with as many single cards or as many pairs.
    val threes = g.filter { it.size >= 3 && it[0].rank in 3..14 && it[0].suit != "JOKER" }.map { it[0].rank }.sorted()
    for (len in 2..threes.size) for (i in 0..threes.size - len) {
        val r = threes.subList(i, i + len)
        if (r.last() - r.first() != len - 1) continue
        if (k == len * 4) out += Combo(cards, Shape.WINGS_ONE, r.last())
        val rest = g.map { grp -> if (grp[0].rank in r && grp[0].suit != "JOKER") grp.size - 3 else grp.size }
        if (k == len * 5 && rest.all { it % 2 == 0 }) out += Combo(cards, Shape.WINGS_TWO, r.last())
    }
    if (quadTwo && g[0].size == 4) {
        if (k == 6) out += Combo(cards, Shape.QUAD_TWO, key)
        if (k == 8 && g.drop(1).all { it.size % 2 == 0 }) out += Combo(cards, Shape.QUAD_PAIRS, key)
    }
    return out
}
private fun landlordShapes(cards: List<Card>, wings: Boolean, quadTwo: Boolean) = landlordShapesOf(cards, { twoHigh(it) }, { w, l -> plainRun(cards, w, l) }, wings, quadTwo)
/** Runs from Three to Ace, without Twos or Jokers. */
private fun plainRun(cards: List<Card>, width: Int, least: Int): Int? {
    if (cards.size % width != 0 || cards.size / width < least || cards.any { it.suit == "JOKER" || it.rank == 2 }) return null
    val g = cards.groupBy { it.rank }
    if (g.values.any { it.size != width }) return null
    val r = g.keys.sorted()
    return if (r.last() - r.first() == r.size - 1) r.last() else null
}

/** Dou Dizhu: an auction for the Landlord's seat, then one against two; bombs and springs double the stake. */
class LandlordGame(s: GameSetup) : ClimbGame(s) {
    private val kitty = mutableListOf<Card>()
    private var bid = 0
    private var lord = -1
    private var spoke = 0
    private var deals = 0
    init { stage = "BID"; deal(s.deck) }
    private fun deal(d: List<Card>) {
        hands.forEach { it.clear() }
        kitty.clear()
        val deck = d.toMutableList()
        dealFrom(deck, 17)
        kitty += deck
        spoke = 0
        turn = nextSeat(dealer)
    }
    override val teams: List<List<Int>>? get() = null
    private fun side(x: Int) = if (x == lord) 0 else 1
    override fun order(c: Card) = twoHigh(c)
    override fun read(cards: List<Card>) = landlordShapesOf(cards, { twoHigh(it) }, { w, l -> plainRun(cards, w, l) }, wings = true, quadTwo = true)
    override fun options(seat: Int) = if (stage == "BID") (bid + 1..3).map { Opt("BID:$it", Msg("bidPoints", it)) } + Opt("NOBID", Msg("pass"), strong = true) else climbOptions(seat)
    override fun apply(seat: Int, opt: Opt) {
        if (stage != "BID") return climb(seat, opt)
        spoke++
        if (opt.id == "NOBID") log("passes", SeatRef(seat)) else { bid = opt.id.substringAfter(':').toInt(); lord = seat; log("bidsNumber", SeatRef(seat), bid) }
        if (bid < 3 && spoke < 3) { turn = nextSeat(seat); return }
        if (lord < 0) {
            // Nobody wants it: new cards, and after a few tries the first Player has to take it.
            log("allPassed")
            if (++deals < 4) return deal(s.deck.shuffled(s.rng))
            lord = nextSeat(dealer); bid = 1
        }
        hands[lord] += kitty
        log("isLandlord", SeatRef(lord), kitty.toList())
        stage = "PLAY"
        turn = lord
        changed()
    }
    override fun finished(): Boolean {
        val won = outs[0] == lord
        // A spring: the losing side never got a card in, or the Landlord only led once.
        val spring = if (won) (0..2).all { it == lord || playsMade[it] == 0 } else playsMade[lord] == 1
        if (spring) log("spring")
        val k = bid * (1 shl minOf(bombs + (if (spring) 1 else 0), 6))
        for (x in 0..2) points[x] = (if (won == (x == lord)) 1 else -1) * k * (if (x == lord) 2 else 1)
        log(if (won) "landlordWins" else "peasantsWin", SeatRef(lord), k)
        over = true
        return true
    }
    override fun table(viewer: Int) = shown.ifEmpty { if (lord >= 0) kitty.toList() else kitty.mapIndexed { i, c -> faceDown(i, c) } }
    override fun status(viewer: Int) = if (stage == "BID") Msg("bidStatus", SeatRef(turn)) else super.status(viewer)
    override fun rows(viewer: Int) = (0..2).map { SeatRow(it, emptyList(), Msg(if (it == lord) "landlordNote" else "cardCount", hands[it].size)) }
    override val phase get() = if (stage == "BID") GamePhase.BIDDING else GamePhase.PLAYING
    override fun rate(seat: Int, c: Combo): Double = super.rate(seat, c) - if (prev != null && owner != seat && side(owner) == side(seat)) 6.0 + (if (hands[owner].size <= 4) 6 else 0) else 0.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (stage != "BID") return super.value(seat, opt, rng)
        val h = hands[seat]
        val power = h.sumOf { when { it.suit == "JOKER" -> it.rank - 11.5; it.rank == 2 -> 2.0; it.rank == 14 -> 1.0; else -> 0.0 } } + h.groupBy { it.rank }.values.count { it.size == 4 } * 4
        return if (opt.id == "NOBID") 0.0 else power - 4.0 - opt.id.substringAfter(':').toInt() * 1.2
    }
}

/** President, Daifugō and Warlords & Scumbags: Deal after Deal the first out takes the last one's best cards. */
class RankClimbGame(s: GameSetup, private val kind: Kind) : ClimbGame(s) {
    enum class Kind { PRESIDENT, DAIFUGO, WARLORDS }
    /** Finishing order of the Deal before, best first. */
    private val ranks = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == n }
    private var upside = false
    private var fallen = -1
    /** Who still owes cards back to whom, and how many. */
    private val dues = mutableListOf<Triple<Int, Int, Int>>()

    init {
        dealAll(s.deck.toMutableList())
        if (ranks != null && rule("cardTax", true)) {
            val pairs = if (n >= 4) listOf(Triple(ranks[0], ranks[n - 1], 2), Triple(ranks[1], ranks[n - 2], 1)) else listOf(Triple(ranks[0], ranks[n - 1], 1))
            for ((top, bottom, k) in pairs) {
                // The lower rank gives up its best cards; the higher one gives back whatever it likes.
                val best = hands[bottom].sortedByDescending { order(it) }.take(k)
                take(bottom, best)
                hands[top] += best
                log("paysTax", SeatRef(bottom), SeatRef(top), k)
                dues += Triple(top, bottom, k)
            }
            stage = "TAX"
            turn = dues[0].first
        } else begin()
    }

    private fun begin() {
        stage = "PLAY"
        changed()
        val start = if (ranks == null) (0 until n).firstOrNull { x -> hands[x].any { it.rank == 3 && it.suit == (if (kind == Kind.DAIFUGO) "DIAMONDS" else "CLUBS") } } ?: nextSeat(dealer)
            else if (kind == Kind.DAIFUGO) ranks[n - 1] else ranks[0]
        turn = start
    }

    override fun wild(c: Card) = kind == Kind.DAIFUGO && c.suit == "JOKER"
    override fun order(c: Card): Int { val o = twoHigh(c); return if (upside && c.suit != "JOKER") 18 - o else o }
    override val passIsFinal get() = kind != Kind.WARLORDS
    override fun read(cards: List<Card>): List<Combo> {
        val shape = when (cards.size) { 1 -> Shape.SINGLE; 2 -> Shape.PAIR; 3 -> Shape.TRIPLE; else -> Shape.QUAD }
        val out = mutableListOf<Combo>()
        if (same(cards)) out += Combo(cards, shape, setKey(cards))
        // Daifugō also knows runs of three or more in one suit.
        if (kind == Kind.DAIFUGO && cards.size >= 3 && cards.any { !wild(it) } && cards.filter { !wild(it) }.map { it.suit }.distinct().size == 1) {
            val natural = cards.filter { !wild(it) }.map { twoHigh(it) }.sorted()
            val len = cards.size
            if (natural.distinct().size == natural.size && natural.last() - natural.first() < len) {
                val st = minOf(natural.first(), 16 - len).let { if (upside) maxOf(natural.last() - len + 1, 3) else it }
                out += Combo(cards, Shape.RUN, if (upside) 18 - st else st + len - 1)
            }
        }
        return out
    }
    override fun beats(c: Combo, p: Combo): Boolean {
        if (kind == Kind.DAIFUGO && p.shape == Shape.SINGLE && wild(p.cards[0])) return rule("threeSpadesBeatsJoker", true) && c.cards.size == 1 && c.cards[0].rank == 3 && c.cards[0].suit == "SPADES"
        if (kind == Kind.WARLORDS && rule("matchRankSkipsNext", true) && c.shape == p.shape && c.cards.size == p.cards.size && c.key == p.key) return true
        return super.beats(c, p)
    }

    private fun give(x: Int, k: Int) = hands[x].sortedBy { order(it) }.take(k)
    private fun giveOpt(cards: List<Card>) = Opt("GIVE", Msg("giveBack", cards), cards, button = true, strong = true)
    override fun options(seat: Int) = if (stage == "TAX") listOf(giveOpt(give(seat, dues[0].third))) else climbOptions(seat)
    override fun picksOneRank(seat: Int) = kind != Kind.DAIFUGO && stage == "PLAY"
    override fun match(seat: Int, cards: List<Card>) = if (stage == "TAX") (if (seat == turn && cards.size == dues[0].third) listOf(giveOpt(cards)) else emptyList()) else super.match(seat, cards)
    override fun selectable(seat: Int) = if (stage == "TAX") hands[seat].mapTo(HashSet()) { it.id } else super.selectable(seat)

    override fun apply(seat: Int, opt: Opt) {
        if (stage == "TAX") {
            val (_, to, k) = dues.removeAt(0)
            take(seat, opt.cards)
            hands[to] += opt.cards
            log("givesBack", SeatRef(seat), SeatRef(to), k)
            if (dues.isEmpty()) begin() else turn = dues[0].first
            return
        }
        climb(seat, opt)
    }

    override fun played(seat: Int, c: Combo, was: Combo?) {
        if (rule("revolutionEnabled", kind != Kind.WARLORDS) && (c.shape == Shape.QUAD && c.cards.size >= 4 || c.shape == Shape.RUN && c.cards.size >= 5)) { upside = !upside; log("revolution") }
        changed()
        when {
            // An Eight, or in Warlords a Two or the fourth card of a rank, clears the pile.
            kind == Kind.DAIFUGO && rule("eightStopsTrick", true) && c.cards.any { it.rank == 8 } -> { log("clearsPile", SeatRef(seat)); clear(seat) }
            kind == Kind.WARLORDS && c.cards[0].rank == 2 -> { log("clearsPile", SeatRef(seat)); clear(seat) }
            kind == Kind.WARLORDS && rule("fourOfAKindClearsPile", true) && (c.shape == Shape.QUAD || run4(c, was)) -> { log("clearsPile", SeatRef(seat)); clear(seat) }
            kind == Kind.WARLORDS && was != null && was.key == c.key -> { log("skipsNext"); onward(seat, 1) }
            else -> onward(seat)
        }
    }
    private var streak = 0
    private fun run4(c: Combo, was: Combo?): Boolean { streak = if (was != null && was.key == c.key) streak + c.cards.size else c.cards.size; return streak >= 4 }

    override fun finished(): Boolean {
        // A Tycoon who does not finish first falls to the bottom at once.
        if (kind == Kind.DAIFUGO && ranks != null && n >= 4 && rule("tycoonFalls", true) && outs.size == 1 && outs[0] != ranks[0]) {
            fallen = ranks[0]
            log("tycoonFalls", SeatRef(fallen))
            hands[fallen].clear()
        }
        val left = (0 until n).filter { it !in outs && it != fallen }
        if (left.size > 1) return false
        outs += left
        if (fallen >= 0) outs += fallen
        points[outs[0]] = 2
        if (n >= 4) points[outs[1]] = 1
        log("finishingOrder", outs.map { SeatRef(it) })
        over = true
        return true
    }
    override fun carryOut() = outs.joinToString(",")
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), if (it in outs) Msg("placeNote", outs.indexOf(it) + 1) else ranks?.indexOf(it)?.let { r -> Msg("rankNote", r + 1, hands[it].size) } ?: Msg("cardCount", hands[it].size)) }
    override fun status(viewer: Int) = if (stage == "TAX") Msg("taxStatus", SeatRef(turn), dues[0].third) else if (upside) Msg("upsideDown", super.status(viewer)) else super.status(viewer)
}

/**
 * Four Seasons (after Tichu): partners pass three cards, race to go out and count Fives, Tens and Kings. The Spark
 * leads and may wish for a rank, the Relay hands the lead over, the Phoenix is wild and the Dragon is highest.
 */
class FourSeasonsGame(s: GameSetup) : ClimbGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val stock = s.deck.toMutableList()
    /** 0 nothing, 1 the small call, 2 the grand one. */
    private val call = IntArray(4)
    private val asked = BooleanArray(4)
    private val gifts = List(4) { mutableListOf<Card>() }
    private val won = List(4) { mutableListOf<Card>() }
    private val pile = mutableListOf<Card>()
    private var wish: Int? = null
    private var dragonBy = -1

    init { stage = "GRAND"; dealFrom(stock, 8); turn = nextSeat(dealer) }

    private fun special(c: Card) = c.attr("special")
    private fun phoenix(c: Card) = special(c) == "WILD_HALF"
    private fun dragon(c: Card) = special(c) == "DRAGON"
    private fun relay(c: Card) = special(c) == "RELAY"
    private fun spark(c: Card) = special(c) == "START_ONE"
    override fun wild(c: Card) = phoenix(c)
    override fun order(c: Card) = when { dragon(c) -> 17; phoenix(c) -> 15; relay(c) -> 0; else -> c.rank }

    override fun read(cards: List<Card>): List<Combo> {
        if (cards.size == 1) {
            val c = cards[0]
            // The Phoenix is worth half a step more than the single before it.
            val key = when { phoenix(c) -> prev?.takeIf { it.shape == Shape.SINGLE }?.key?.let { if (it >= 34) 0 else it + 1 } ?: 3; dragon(c) -> 34; relay(c) -> 0; else -> c.rank * 2 }
            return if (relay(c) && prev != null) emptyList() else listOf(Combo(cards, Shape.SINGLE, key))
        }
        if (cards.any { dragon(it) || relay(it) }) return emptyList()
        val hasSpark = cards.any { spark(it) }
        val natural = cards.none { phoenix(it) }
        val out = mutableListOf<Combo>()
        if (same(cards) && !hasSpark) when (cards.size) {
            2 -> out += Combo(cards, Shape.PAIR, setKey(cards)); 3 -> out += Combo(cards, Shape.TRIPLE, setKey(cards))
            4 -> if (natural) out += Combo(cards, Shape.BOMB, setKey(cards), 4)
        }
        runTop(cards, 1, 5, 1, 14)?.let { top ->
            if (natural && !hasSpark && cards.map { it.suit }.distinct().size == 1) out += Combo(cards, Shape.BOMB, top, cards.size) else out += Combo(cards, Shape.RUN, top)
        }
        if (!hasSpark) {
            runTop(cards, 2, 2, 2, 14)?.let { out += Combo(cards, Shape.PAIR_RUN, it) }
            fullHouse(cards)?.let { out += Combo(cards, Shape.FULL_HOUSE, it) }
        }
        return out
    }

    /** A wish has to be met by anyone who holds the rank and can play it. */
    override fun allowed(seat: Int, c: Combo): Boolean {
        if (!super.allowed(seat, c)) return false
        val w = wish ?: return true
        if (c.cards.any { it.rank == w && it.suit != "SPECIAL" } || hands[seat].none { it.rank == w && it.suit != "SPECIAL" }) return true
        return candidates(hands[seat]).none { cs -> cs.any { it.rank == w && it.suit != "SPECIAL" } && read(cs).any { super.allowed(seat, it) } }
    }

    override fun mayAct(seat: Int) = seat == turn || stage == "PLAY" && !over && prev != null && seat != owner && active(seat) && jumpBombs(seat).isNotEmpty()
    /** Bombs may be thrown out of turn. */
    private fun jumpBombs(x: Int): List<Combo> {
        val g = hands[x].groupBy { it.rank to (it.suit == "SPECIAL") }.values.filter { it.size == 4 }.toMutableList<List<Card>>()
        for (su in plainSuits) {
            val r = hands[x].filter { it.suit == su }.sortedBy { it.rank }
            for (i in r.indices) for (j in i + 4 until r.size) if (r[j].rank - r[i].rank == j - i) g += r.subList(i, j + 1)
        }
        return g.flatMap { read(it) }.filter { it.bomb > 0 && beats(it, prev!!) }
    }

    override fun options(seat: Int): List<Opt> = when {
        stage == "GRAND" -> listOf(Opt("CALL:2", Msg("callGrand")), Opt("NOCALL", Msg("noCall"), strong = true))
        stage == "PASS" -> listOf(1, 2, 3).drop(gifts[seat].size).take(1).flatMap { step -> hands[seat].filter { it !in gifts[seat] }.map { Opt("GIVE:${it.id}", Msg("giveCard", it, SeatRef((seat + step) % 4)), listOf(it), button = false) } }
        stage == "WISH" -> (2..14).map { Opt("WISH:$it", Msg("wishFor", RankRef(it))) } + Opt("WISH:0", Msg("noWish"), strong = true)
        stage == "DRAGON" -> listOf((seat + 1) % 4, (seat + 3) % 4).map { Opt("DRAGON:$it", Msg("dragonTo", SeatRef(it))) }
        seat != turn -> jumpBombs(seat).map { Opt("BOMB", Msg("bombNow", it.cards), it.cards, button = true) }
        else -> climbOptions(seat).let { o -> if (prev != null && wish != null && plays(seat).any { c -> c.cards.any { it.rank == wish && it.suit != "SPECIAL" } }) o.filter { it.id != "PASS" } else o } +
            (if (hands[seat].size == 14 && call[seat] == 0) listOf(Opt("CALL:1", Msg("callSmall"))) else emptyList())
    }
    override fun match(seat: Int, cards: List<Card>) = if (stage != "PLAY" || seat != turn) options(seat).filter { o -> o.cards.size == cards.size && o.cards.containsAll(cards) } else super.match(seat, cards)
    override fun selectable(seat: Int) = if (stage == "PLAY" && seat == turn) super.selectable(seat) else options(seat).flatMapTo(HashSet()) { o -> o.cards.map { it.id } }

    override fun apply(seat: Int, opt: Opt) {
        val v = opt.id.substringAfter(':', "0").toIntOrNull() ?: 0
        when (opt.id.substringBefore(':')) {
            "CALL" -> { call[seat] = v; log(if (v == 2) "callsGrand" else "callsSmall", SeatRef(seat)); changed(); if (stage == "GRAND") nextAsk(seat) }
            "NOCALL" -> nextAsk(seat)
            "GIVE" -> {
                gifts[seat] += opt.cards
                if (gifts[seat].size < 3) return
                if (gifts.any { it.size < 3 }) { turn = nextSeat(seat); return }
                for (x in 0..3) { take(x, gifts[x]); for (i in 1..3) hands[(x + i) % 4] += gifts[x][i - 1] }
                gifts.forEach { it.clear() }
                log("cardsPassed", 3)
                stage = "PLAY"
                turn = (0..3).first { x -> hands[x].any { spark(it) } }
                changed()
            }
            "WISH" -> { wish = v.takeIf { it > 0 }; wish?.let { log("wishesFor", SeatRef(seat), RankRef(it)) }; stage = "PLAY"; changed(); if (hands[seat].isEmpty() && outs.last() == seat && finishedNow()) return; onward(seat) }
            "DRAGON" -> { won[v] += pile; pile.clear(); log("dragonGoes", SeatRef(seat), SeatRef(v)); stage = "PLAY"; changed(); dragonBy = -1; if (roundOver) settle() else turn = if (active(seat)) seat else nextSeat(seat) { active(it) } }
            "BOMB" -> { turn = seat; passed.fill(false); climb(seat, Opt("PLAY", opt.label, opt.cards)) }
            else -> climb(seat, opt)
        }
    }

    private fun nextAsk(seat: Int) {
        val next = nextSeat(seat)
        if (next != nextSeat(dealer)) { turn = next; return }
        dealFrom(stock, 6)
        stage = "PASS"
        turn = next
    }

    override fun played(seat: Int, c: Combo, was: Combo?) {
        pile += c.cards
        if (wish != null && c.cards.any { it.rank == wish && it.suit != "SPECIAL" }) wish = null
        when {
            relay(c.cards[0]) -> {
                // The Relay hands the lead to the partner.
                pile.clear(); prev = null; shown.clear(); passed.fill(false); changed()
                val mate = (seat + 2) % 4
                turn = if (active(mate)) mate else nextSeat(mate) { active(it) }
                log("relaysTo", SeatRef(turn))
            }
            c.cards.any { spark(it) } -> { stage = "WISH"; turn = seat }
            else -> onward(seat)
        }
    }

    private var roundOver = false
    private fun finishedNow() = finished()
    override fun finished(): Boolean {
        val double = outs.size == 2 && outs[0] % 2 == outs[1] % 2
        if (!double && outs.size < 3) return false
        // The cards just played still have to be won.
        prev?.let { p -> if (pile.isEmpty() || pile.last() !in p.cards) pile += p.cards }
        roundOver = true
        if (!double && prev!!.cards.any { dragon(it) }) { stage = "DRAGON"; turn = owner; return true }
        if (!double) { won[owner] += pile; pile.clear() }
        settle()
        return true
    }

    override fun trickOver(winner: Int) {
        if (prev!!.cards.any { dragon(it) }) { dragonBy = winner; return }
        won[winner] += pile
        pile.clear()
    }

    override fun status(viewer: Int): Msg = when (stage) {
        "GRAND" -> Msg("grandStatus", SeatRef(turn)); "PASS" -> Msg("passStatus", SeatRef(turn), 3 - (if (turn == viewer) gifts[viewer].size else 0))
        "WISH" -> Msg("wishStatus", SeatRef(turn)); "DRAGON" -> Msg("dragonStatus", SeatRef(turn))
        else -> wish?.let { Msg("wishedStatus", super.status(viewer), RankRef(it)) } ?: super.status(viewer)
    }

    private fun pips(c: Card) = when { dragon(c) -> 25; phoenix(c) -> -25; c.suit == "SPECIAL" -> 0; c.rank == 5 -> 5; c.rank == 10 || c.rank == 13 -> 10; else -> 0 }

    private fun settle() {
        val got = IntArray(2)
        if (outs.size == 2) got[outs[0] % 2] = 200 else {
            val last = (0..3).first { it !in outs }
            // The last one's hand goes to the other side and their tricks to whoever was out first.
            got[1 - last % 2] += hands[last].sumOf { pips(it) }
            for (x in 0..3) got[(if (x == last) outs[0] else x) % 2] += won[x].sumOf { pips(it) }
        }
        for (x in 0..3) if (call[x] > 0) { val k = call[x] * 100; val made = outs[0] == x; got[x % 2] += if (made) k else -k; log(if (made) "callMade" else "callFailed", SeatRef(x), k) }
        for (x in 0..3) points[x] = got[x % 2]
        log("sidesScore", got[0], got[1])
        over = true
    }

    /** The Dragon's trick waits for its winner to give it away. */
    override fun table(viewer: Int) = shown.toList()
    override val phase get() = when (stage) { "GRAND" -> GamePhase.BIDDING; "PASS" -> GamePhase.PASSING; else -> GamePhase.PLAYING }
    override fun rows(viewer: Int) = (0..3).map { SeatRow(it, emptyList(), if (it in outs) Msg("placeNote", outs.indexOf(it) + 1) else if (call[it] > 0) Msg(if (call[it] == 2) "grandNote" else "smallNote", hands[it].size) else Msg("cardCount", hands[it].size)) }

    override fun afterClear() { if (dragonBy >= 0 && !over) { stage = "DRAGON"; turn = dragonBy } }

    private fun power(x: Int) = hands[x].sumOf { when { dragon(it) || phoenix(it) -> 2.5; it.rank == 14 && it.suit != "SPECIAL" -> 1.6; it.rank == 13 -> 0.6; else -> 0.0 } } + hands[x].groupBy { it.rank }.values.count { it.size == 4 } * 2
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "CALL" -> if (opt.id == "CALL:2") power(seat) - 7.0 else if (outs.isEmpty()) power(seat) - 7.5 else -9.0
        "NOCALL" -> 0.0
        "GIVE" -> { val c = opt.cards[0]; val k = hands[seat].count { it.rank == c.rank }; if (gifts[seat].size == 1) (if (c.suit == "SPECIAL" && !relay(c)) -5.0 else c.rank * 0.3 - k * 2) else -order(c) * 0.5 - (k - 1) * 2 - (if (relay(c)) 1 else 0) }
        "WISH" -> if (opt.id == "WISH:0") 0.4 else rng.nextDouble() * 0.5 + (if (hands[seat].any { it.rank == opt.id.substringAfter(':').toInt() }) -0.3 else 0.0)
        "DRAGON" -> hands[opt.id.substringAfter(':').toInt()].size.toDouble()
        "BOMB" -> if (friends(seat, owner) || (hands[owner].size > 4 && !shown.any { dragon(it) })) -20.0 else 5.0
        else -> super.value(seat, opt, rng)
    }
}

/**
 * Guan Dan: two packs, two sides, and a level that climbs from Two to Ace. Cards of the level rank just below the
 * Jokers and its Hearts are wild; the losers of one Deal pay tribute in the next.
 */
class GuanDanGame(s: GameSetup) : ClimbGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    /** carry: level of each side, whose level is played, then the finishing order. */
    private val memo = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 7 }
    private val levels = intArrayOf(memo?.get(0) ?: 2, memo?.get(1) ?: 2)
    private val host = memo?.get(2) ?: 0
    private val level = levels[host]
    private val last = memo?.drop(3)
    /** Tribute still to be paid: giver, taker (or -1 while two are owed). */
    private val givers = mutableListOf<Int>()
    private val paid = mutableListOf<Pair<Int, Card>>()
    private val returns = mutableListOf<Pair<Int, Int>>()

    init {
        dealFrom(s.deck.toMutableList(), 27)
        turn = nextSeat(dealer)
        if (last != null && !rule("tribute", true)) turn = last[3] else if (last != null) {
            val double = last[0] % 2 == last[1] % 2
            val owe = if (double) listOf(last[2], last[3]) else listOf(last[3])
            if (owe.sumOf { x -> hands[x].count { it.suit == "JOKER" && red(it) } } == 2) { log("resistsTribute", owe.map { SeatRef(it) }); turn = last[0] } else { givers += owe; stage = "TRIBUTE"; turn = owe[0] }
        }
    }

    private fun red(c: Card) = c.attr("color") == "RED"
    override fun wild(c: Card) = c.suit == "HEARTS" && c.rank == level
    override fun order(c: Card) = if (c.suit == "JOKER") (if (red(c)) 17 else 16) else if (c.rank == level) 15 else c.rank

    override fun read(cards: List<Card>): List<Combo> {
        val out = mutableListOf<Combo>()
        val fixed = cards.filter { !wild(it) }
        val jokers = cards.count { it.suit == "JOKER" }
        if (jokers == 4 && cards.size == 4) return listOf(Combo(cards, Shape.BOMB, 99, 99))
        if (cards.size == 1) return listOf(Combo(cards, Shape.SINGLE, order(cards[0])))
        // Wild cards do not stand for Jokers.
        if (jokers > 0) return if (cards.size == 2 && jokers == 2 && order(cards[0]) == order(cards[1])) listOf(Combo(cards, Shape.PAIR, order(cards[0]))) else emptyList()
        if (same(cards)) {
            val key = if (fixed.isEmpty()) 15 else setKey(cards)
            when (cards.size) { 2 -> out += Combo(cards, Shape.PAIR, key); 3 -> out += Combo(cards, Shape.TRIPLE, key); else -> out += Combo(cards, Shape.BOMB, key, if (cards.size <= 5) cards.size else cards.size + 1) }
        }
        if (cards.size == 5) runTop(cards, 1, 5, 2, 14, aceLow = true)?.let { top ->
            // A straight flush stands between five and six of a kind.
            if (fixed.map { it.suit }.distinct().size == 1) out += Combo(cards, Shape.BOMB, top, 6) else out += Combo(cards, Shape.RUN, top)
        }
        fullHouse(cards)?.let { out += Combo(cards, Shape.FULL_HOUSE, it) }
        if (cards.size == 6) {
            runTop(cards, 2, 3, 2, 14, aceLow = true)?.let { out += Combo(cards, Shape.PAIR_RUN, it) }
            runTop(cards, 3, 2, 2, 14, aceLow = true)?.let { out += Combo(cards, Shape.TRIPLE_RUN, it) }
        }
        return out
    }
    override fun beats(c: Combo, p: Combo) = if (c.bomb > 0 && c.bomb == p.bomb) c.key > p.key else super.beats(c, p)

    private fun dueCard(x: Int) = hands[x].filter { !wild(it) }.maxBy { order(it) }
    override fun options(seat: Int): List<Opt> = when (stage) {
        "TRIBUTE" -> { val top = order(dueCard(seat)); hands[seat].filter { !wild(it) && order(it) == top }.distinctBy { it.suit }.map { Opt("PAY:${it.id}", Msg("payTribute", it), listOf(it), button = true) } }
        "RETURN" -> hands[seat].filter { it.rank <= 10 && it.suit != "JOKER" && !wild(it) }.ifEmpty { listOf(hands[seat].minBy { order(it) }) }.map { Opt("BACK:${it.id}", Msg("giveCard", it, SeatRef(returns[0].second)), listOf(it), button = false) }
        else -> climbOptions(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "TRIBUTE" -> {
                take(seat, opt.cards)
                paid += seat to opt.cards[0]
                log("paysTribute", SeatRef(seat), opt.cards[0])
                givers.removeAt(0)
                if (givers.isNotEmpty()) { turn = givers[0]; return }
                // With two tributes the better card goes to whoever finished first.
                val order = paid.sortedByDescending { order(it.second) }
                for ((i, p) in order.withIndex()) { hands[last!![i]] += p.second; returns += last[i] to p.first }
                leader = order[0].first
                stage = "RETURN"
                turn = returns[0].first
            }
            "RETURN" -> {
                val (from, to) = returns.removeAt(0)
                take(from, opt.cards)
                hands[to] += opt.cards
                log("givesBackCard", SeatRef(from), SeatRef(to), opt.cards[0])
                if (returns.isNotEmpty()) turn = returns[0].first else { stage = "PLAY"; turn = leader; changed() }
            }
            else -> climb(seat, opt)
        }
    }
    private var leader = 0

    override fun played(seat: Int, c: Combo, was: Combo?) = onward(seat)

    override fun finished(): Boolean {
        val double = outs.size == 2 && outs[0] % 2 == outs[1] % 2
        if (!double && outs.size < 3) return false
        outs += (0..3).filter { it !in outs }
        val w = outs[0] % 2
        val mate = outs.indexOfFirst { it % 2 == w && it != outs[0] }
        val up = when (mate) { 1 -> 3; 2 -> 2; else -> 1 }
        for (x in 0..3) if (x % 2 == w) points[x] = up
        log("levelUp", teams[w].map { SeatRef(it) }, up)
        // Playing its own Aces a side wins the Match, unless the partner came in last.
        val end = rule("finalLevel", 14)
        if (host == w && level == end && mate < 3) champion = outs[0]
        levels[w] = minOf(levels[w] + up, end)
        over = true
        return true
    }
    /** After a trick won by a Player who has gone out, the partner leads. */
    override fun trickOver(winner: Int) { mateLeads = if (active(winner)) -1 else (winner + 2) % 4 }
    private var mateLeads = -1
    override fun afterClear() { if (mateLeads >= 0 && active(mateLeads)) turn = mateLeads; mateLeads = -1 }

    override fun carryOut() = (levels.toList() + (outs.firstOrNull() ?: 0) % 2 + outs).joinToString(",")
    override val target: Int? get() = null
    override fun status(viewer: Int): Msg = when (stage) { "TRIBUTE" -> Msg("tributeStatus", SeatRef(turn)); "RETURN" -> Msg("returnStatus", SeatRef(turn)); else -> Msg("levelStatus", super.status(viewer), RankRef(level)) }
    override val phase get() = if (stage == "PLAY") GamePhase.PLAYING else GamePhase.PASSING
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PAY" -> 0.0
        "BACK" -> -order(opt.cards[0]) * 0.2 - hands[seat].count { it.rank == opt.cards[0].rank } * 1.5
        else -> super.value(seat, opt, rng)
    }
}

private val climbKeys = setOf("mode", "twoIsHighest", "suitTiebreakerOrder", "minStraightLength", "fourOfAKindIsBomb", "straightFlushIsBomb", "useSuitTiebreaker", "revolutionEnabled", "starterSuit", "deckCopies")
private val opensRule = GameRules.flag("lowCardOpens", true, "Lowest Card Opens", "Every Deal starts with the lowest card. Off: only the first Deal does.")
private fun twosRule(on: Boolean) = GameRules.flag("twosDouble", on, "Twos Double", "Being left with a Two doubles what your cards cost.")
private val taxRule = GameRules.flag("cardTax", true, "Card Tax", "The lowest ranks hand their best cards to the highest before each Deal.")
private fun deckFor(size: Int): (com.cardgames.core.model.Ruleset, Int) -> Int = { _, n -> if (n > size) 2 else 1 }

internal val climbingGames: Map<String, GameSpec> = mapOf(
    "big-two" to GameSpec(drops = climbKeys, houseRules = listOf(opensRule, twosRule(false), GameRules.target(0, 0, 25, 50, 100))) { BigTwoGame(it, BigTwoGame.Kind.BIG_TWO) },
    "capsa-banting" to GameSpec(drops = climbKeys, houseRules = listOf(opensRule, twosRule(true), GameRules.target(0, 0, 25, 50, 100))) { BigTwoGame(it, BigTwoGame.Kind.CAPSA) },
    "pusoy-dos" to GameSpec(drops = climbKeys, houseRules = listOf(opensRule, twosRule(true), GameRules.target(0, 0, 25, 50, 100))) { BigTwoGame(it, BigTwoGame.Kind.PUSOY) },
    "tien-len" to GameSpec(drops = climbKeys, houseRules = listOf(GameRules.flag("instantWins", true, "Instant Wins", "Four Twos, six pairs or a run from Three to Ace win as soon as they are dealt."), GameRules.target(5, 1, 3, 5, 10))) { TienLenGame(it) },
    "zheng-shangyou" to GameSpec(drops = climbKeys, houseRules = listOf(GameRules.flag("mustBeatIfAble", true, "Must Beat If Able", "Nobody may pass while holding a play that beats the table."), GameRules.target(100, 0, 50, 100, 200))) { ZhengGame(it) },
    "dou-dizhu" to GameSpec(drops = climbKeys, houseRules = listOf(GameRules.target(0, 0, 20, 50))) { LandlordGame(it) },
    "president" to GameSpec(packs = deckFor(7), drops = climbKeys, houseRules = listOf(GameRules.flag("revolutionEnabled", false, "Revolution", "Four of a kind turns the order of the ranks upside down."), taxRule, GameRules.target(11, 0, 5, 11, 21))) { RankClimbGame(it, RankClimbGame.Kind.PRESIDENT) },
    "daifugo-tycoon" to GameSpec(packs = deckFor(6), drops = climbKeys, houseRules = listOf(GameRules.flag("revolutionEnabled", true, "Revolution", "Four of a kind turns the order of the ranks upside down."),
        GameRules.flag("eightStopsTrick", true, "Eights Stop The Trick", "A play with an Eight clears the table and its Player leads again."),
        GameRules.flag("threeSpadesBeatsJoker", true, "Three Of Spades Beats A Joker", "The Three of Spades is the one card that beats a single Joker."),
        GameRules.flag("tycoonFalls", true, "The Tycoon Falls", "A Tycoon who does not go out first again drops to the bottom at once."), taxRule, GameRules.target(11, 0, 5, 11, 21))) { RankClimbGame(it, RankClimbGame.Kind.DAIFUGO) },
    "scum-warlords" to GameSpec(packs = deckFor(7), drops = climbKeys, houseRules = listOf(GameRules.flag("fourOfAKindClearsPile", true, "Four Clear The Pile", "Whoever completes four of a rank clears the pile and leads."),
        GameRules.flag("matchRankSkipsNext", true, "Matching Skips", "Playing the same rank as the last play is allowed and skips the next Player."), taxRule, GameRules.target(11, 0, 5, 11, 21))) { RankClimbGame(it, RankClimbGame.Kind.WARLORDS) },
    "four-seasons-climbing" to GameSpec(drops = climbKeys, houseRules = listOf(GameRules.target(1000, 500, 1000))) { FourSeasonsGame(it) },
    "guan-dan" to GameSpec(packs = { _, _ -> 2 }, drops = climbKeys, houseRules = listOf(GameRules.pick("finalLevel", 14, listOf(8, 10, 14), "Final Level", "The level a side has to beat to win the Match. 14 stands for the Ace."), GameRules.flag("tribute", true, "Tribute", "The last Player of the previous Deal gives the best card to the first and gets a low one back."))) { GuanDanGame(it) }
)
