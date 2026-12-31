package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.families.HandCategory
import kotlin.random.Random

/**
 * Poker Squares and Cribbage Squares: everybody holds the same cards, called one at a time, and builds a private grid with
 * them. A card stays where it is put; every row and column counts at the end.
 */
class SquareGame(s: GameSetup, private val cribbage: Boolean) : TableGame(s) {
    private val side = if (cribbage) 4 else 5
    private val cells = side * side
    private val called = s.deck.take(cells + 1)
    private val grid = List(n) { arrayOfNulls<Card>(cells) }
    private var round = 0
    private val done = BooleanArray(n)
    private val english = rule("squareScoring", "AMERICAN") == "ENGLISH"
    /** Each Player's cards as they lie, for the hand size shown to the others. */
    private val lines = (0 until side).map { r -> (0 until side).map { r * side + it } } + (0 until side).map { c -> (0 until side).map { it * side + c } }

    init { turn = nextSeat(dealer) }

    override fun mayAct(seat: Int) = !done[seat]
    override val playsAtOnce get() = true
    private fun touches(x: Int, i: Int) = (0 until cells).any { j -> grid[x][j] != null && kotlin.math.abs(i / side - j / side) <= 1 && kotlin.math.abs(i % side - j % side) <= 1 }
    /** Cribbage Squares grows from its first card: a new one has to touch another, corners included. */
    private fun free(x: Int) = (0 until cells).filter { grid[x][it] == null && (!cribbage || round == 0 || !rule("mustTouch", true) || touches(x, it)) }
    private fun slot(x: Int, i: Int): Card = grid[x][i] ?: faceDown(x * 100 + i, called[0])

    override fun handView(viewer: Int) = (0 until cells).map { slot(viewer, it) }
    override fun options(seat: Int) = free(seat).map { Opt("CELL:$it", Msg("placeInCell", called[round], it / side + 1, it % side + 1), listOf(slot(seat, it)), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        grid[seat][opt.id.substringAfter(':').toInt()] = called[round]
        hands[seat] += called[round]
        done[seat] = true
        turn = nextSeat(seat) { !done[it] }
        if (done.any { !it }) return
        done.fill(false)
        round++
        turn = nextSeat(dealer)
        if (round == cells) finish() else log("nextCard", called[round])
    }

    private fun finish() {
        if (cribbage) log("starterIs", called[cells])
        for (x in 0 until n) {
            points[x] = lines.sumOf { l -> score(l.map { grid[x][it]!! }) } + if (cribbage && called[cells].rank == 11) 2 else 0
            log("scoresTotal", SeatRef(x), points[x])
        }
        over = true
        if (s.dealNumber >= rule("dealsPerMatch", 1)) crownBest()
    }

    private fun score(line: List<Card>): Int = when {
        cribbage -> cribbageShow(line, called[cells])
        line.size < 5 -> 0
        else -> pokerRank(line).let { e ->
            when (e.category) {
                HandCategory.STRAIGHT_FLUSH -> if (english) 30 else if (line.sumOf { it.rank } == 60) 100 else 75
                HandCategory.FOUR_OF_A_KIND -> if (english) 16 else 50
                HandCategory.FULL_HOUSE -> if (english) 10 else 25
                HandCategory.FLUSH -> if (english) 5 else 20
                HandCategory.STRAIGHT -> if (english) 12 else 15
                HandCategory.THREE_OF_A_KIND -> if (english) 6 else 10
                HandCategory.TWO_PAIR -> if (english) 3 else 5
                HandCategory.ONE_PAIR -> if (english) 1 else 2
                else -> 0
            }
        }
    }

    override val handOrder get() = HandOrder.FIXED
    override val target: Int? get() = null
    override fun table(viewer: Int) = if (over) (if (cribbage) listOf(called[cells]) else emptyList()) else listOf(called[round])
    override fun status(viewer: Int) = if (over) Msg("pointsNote", points.max()) else Msg("placeStatus", called[round], round + 1, cells)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int) = (0 until cells).mapNotNull { grid[seat][it] } to Msg("pointsNote", points[seat])

    /** Every card that may still turn out to be the starter. */
    private val unseen get() = s.deck.drop(round + 1)

    /** Rough promise of an unfinished line, or what a finished one is worth before the starter is known. */
    private fun promise(line: List<Card>): Double {
        if (line.size == side) return if (cribbage) unseen.sumOf { cribbageShow(line, it) } * 1.2 / unseen.size else score(line).toDouble()
        if (line.isEmpty()) return 0.0
        val same = line.groupBy { it.rank }.values.sumOf { it.size * (it.size - 1) / 2 }
        val scale = if (english) 0.7 else 1.0
        val span = line.map { it.rank }.let { it.max() - it.min() }
        var v = same * (if (cribbage) 2.0 else 3.5) * scale
        if (line.size > 1 && line.map { it.suit }.distinct().size == 1) v += (if (cribbage) 0.4 else if (english) 0.9 else 2.6) * (line.size - 1)
        if (line.size > 1 && same == 0 && span < side) v += (if (cribbage) 0.9 else 1.2) * (line.size - 1)
        if (cribbage) for (a in line.indices) for (b in a + 1 until line.size) if (pips(line[a]) + pips(line[b]) == 15) v += 2.0
        return v
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val at = opt.id.substringAfter(':').toInt()
        return lines.filter { at in it }.sumOf { l -> val now = l.mapNotNull { grid[seat][it] }; promise(now + called[round]) - promise(now) }
    }
}

/** What four cards and the starter are worth in Cribbage; the Jack of the starter's suit adds one. */
internal fun cribbageShow(four: List<Card>, starter: Card): Int {
    val five = four + starter
    var k = 0
    for (m in 1 until 32) if (five.filterIndexed { i, _ -> m shr i and 1 == 1 }.sumOf { pips(it) } == 15) k += 2
    k += five.groupBy { it.rank }.values.sumOf { it.size * (it.size - 1) }
    val by = five.groupBy { low(it) }.mapValues { it.value.size }
    var r = 1
    while (r <= 13) {
        var ways = 1
        var len = 0
        while (by.containsKey(r + len)) { ways *= by.getValue(r + len); len++ }
        if (len >= 3) k += ways * len
        r += len + 1
    }
    if (four.map { it.suit }.distinct().size == 1) k += if (starter.suit == four[0].suit) 5 else 4
    if (four.any { it.rank == 11 && it.suit == starter.suit }) k++
    return k
}

/** My Ship Sails: everybody passes one card on at the same time until somebody holds seven of a suit. */
class ShipGame(s: GameSetup) : TableGame(s) {
    override val collecting get() = true
    private val passing = arrayOfNulls<Card>(n)
    private var rounds = 0
    private val byCount = rule("shortCardScoring", false)

    init { dealFrom(s.deck.toMutableList(), 7); turn = nextSeat(dealer); settle() }

    private fun longest(x: Int) = hands[x].groupBy { it.suit }.values.maxOf { it.size }
    override fun mayAct(seat: Int) = passing[seat] == null
    override val playsAtOnce get() = true
    override fun options(seat: Int) = hands[seat].map { Opt("PASS:${it.id}", Msg("passCard", it), listOf(it), button = false) }
    override fun apply(seat: Int, opt: Opt) {
        take(seat, opt.cards)
        passing[seat] = opt.cards.single()
        turn = nextSeat(seat) { passing[it] == null }
        if (passing.any { it == null }) return
        for (x in 0 until n) hands[nextSeat(x)] += passing[x]!!
        passing.fill(null)
        turn = nextSeat(dealer)
        rounds++
        settle()
    }

    /** The first complete hand wins; between two, the one with the highest card of its suit. A becalmed Deal goes to the longest suit. */
    private fun settle() {
        val home = (0 until n).filter { longest(it) == 7 }
        if (home.isEmpty() && rounds < 60) return
        fun ranks(x: Int) = hands[x].groupBy { it.suit }.values.maxOf { g -> g.map { it.rank }.sortedDescending().fold(g.size) { a, r -> a * 15 + r } }
        val w = home.ifEmpty { (0 until n).filter { x -> longest(x) == (0 until n).maxOf { longest(it) } } }.maxBy { ranks(it) }
        log(if (home.isEmpty()) "shipBecalmed" else "shipSails", SeatRef(w))
        if (byCount) for (x in 0 until n) { if (x != w) { val k = 7 - longest(x); points[x] -= k; points[w] += k } } else points[w] = 1
        over = true
    }

    override val unit get() = if (byCount) "pts" else "wins"
    override val target: Int? get() = if (byCount) null else rule("matchTarget", 5)
    override fun handView(viewer: Int) = hands[viewer].sortedWith(compareBy({ it.suit }, { it.rank }))
    override fun status(viewer: Int) = Msg("waitingForPasses")
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg(if (passing[it] == null) "stillChoosing" else "ready")) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards[0]
        val by = hands[seat].groupBy { it.suit }
        // The best suit is kept; between level suits, the one with the higher cards.
        val best = by.maxBy { (_, g) -> g.size * 100 + g.sumOf { it.rank } }.key
        return if (c.suit == best) -10.0 - c.rank * 0.1 else 3.0 - by.getValue(c.suit).size + rng.nextDouble()
    }
}

private val squareDeals = GameRules.pick("dealsPerMatch", 1, listOf(1, 3, 5), "Deals per Match", "Number of Deals in a Match.")

internal val squareGames: Map<String, GameSpec> = mapOf(
    "poker-squares" to GameSpec(handColumns = { 5 }, houseRules = listOf(squareDeals,
        GameRules.pick("squareScoring", "AMERICAN", listOf("AMERICAN", "ENGLISH"), "Line Values", "American values follow the odds at the Poker table; English values follow how hard a line is to build in the grid."))) { SquareGame(it, cribbage = false) },
    "cribbage-squares" to GameSpec(handColumns = { 4 }, houseRules = listOf(squareDeals,
        GameRules.flag("mustTouch", true, "Cards Must Touch", "Every new card has to lie next to one already in the grid, corners included."))) { SquareGame(it, cribbage = true) },
    "my-ship-sails" to GameSpec(houseRules = listOf(GameRules.target(5, 3, 5, 10, 0),
        GameRules.flag("shortCardScoring", false, "Pay for Missing Cards", "The others pay the winner a point for every card their longest suit is short of seven."))) { ShipGame(it) }
)
