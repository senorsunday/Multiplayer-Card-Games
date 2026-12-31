package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

enum class GolfKind { GRID, SIX, NINE }

/** Golf: a face-down grid improved one card at a time over nine holes; a column of equal cards counts nothing. */
class GolfGame(s: GameSetup, private val kind: GolfKind) : TableGame(s) {
    private enum class Step { TURN_UP, DRAW, HELD, MAY_FLIP }

    private val size = when (kind) { GolfKind.GRID -> rule("gridCards", 6); GolfKind.SIX -> 6; GolfKind.NINE -> 9 }
    private val depth = if (size == 9) 3 else 2
    private val cols = size / depth
    private val stock = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    private val grid = List(n) { MutableList(size) { stock.removeAt(stock.size - 1) } }
    private val up = List(n) { BooleanArray(size) }
    private var step = Step.TURN_UP
    private var held: Card? = null
    private var taken = false
    private var closer = -1

    init { discard += stock.removeAt(stock.size - 1); turn = nextSeat(dealer); sync() }
    private fun sync() { for (x in 0 until n) { hands[x].clear(); hands[x] += grid[x] } }
    private fun slot(x: Int, i: Int) = if (up[x][i]) grid[x][i] else faceDown(x * 10 + i, grid[x][i])

    private fun worth(c: Card) = when {
        c.suit == "JOKER" -> -2
        c.rank == 13 -> 0
        c.rank == 2 && rule("twosNegativeTwo", kind == GolfKind.SIX) -> -2
        else -> minOf(low(c), 10)
    }
    private fun column(x: Int, i: Int) = (0 until depth).map { it * cols + i % cols }
    /** Total of the slots [of] picks out, matching columns cancelled. */
    private fun total(x: Int, of: (Int) -> Boolean = { true }) = (0 until cols).sumOf { c ->
        val at = column(x, c)
        if (at.all(of) && at.map { grid[x][it].rank }.distinct().size == 1 && rule("cancelMatchingColumns", true)) 0 else at.filter(of).sumOf { worth(grid[x][it]) }
    }

    override fun options(seat: Int): List<Opt> {
        val hidden = (0 until size).filter { !up[seat][it] }
        return when (step) {
            Step.TURN_UP -> hidden.map { Opt("UP:$it", Msg("turnUp"), listOf(slot(seat, it)), button = false) }
            Step.DRAW -> listOf(Opt("DRAW", Msg("drawStock"), strong = true), Opt("TAKE", Msg("takeCard", discard.last())))
            Step.HELD -> (0 until size).map { Opt("PUT:$it", Msg("replaceWith", slot(seat, it)), listOf(slot(seat, it)), button = false) } + if (taken) emptyList() else listOf(Opt("TOSS", Msg("discardCard", held!!)))
            Step.MAY_FLIP -> hidden.map { Opt("UP:$it", Msg("turnUp"), listOf(slot(seat, it)), button = false) } + Opt("SKIP", Msg("skip"), strong = true)
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val i = opt.id.substringAfter(':', "").toIntOrNull() ?: -1
        when (opt.id.substringBefore(':')) {
            "UP" -> {
                up[seat][i] = true
                log("turnsUpSlot", SeatRef(seat), grid[seat][i])
                if (step == Step.TURN_UP) {
                    if (up[seat].count { it } < 2) return
                    turn = nextSeat(seat)
                    if (up[turn].any { it }) step = Step.DRAW
                    return
                }
                endTurn(seat)
            }
            "DRAW" -> {
                if (stock.isEmpty()) { val top = discard.removeAt(discard.size - 1); stock += discard.shuffled(s.rng); discard.clear(); discard += top }
                held = stock.removeAt(stock.size - 1)
                taken = false
                step = Step.HELD
                log("drawsFromStock", SeatRef(seat))
            }
            "TAKE" -> { held = discard.removeAt(discard.size - 1); taken = true; step = Step.HELD; log("takesDiscard", SeatRef(seat), held!!) }
            "PUT" -> {
                val out = grid[seat][i]
                grid[seat][i] = held!!
                up[seat][i] = true
                discard += out
                log("replacesSlot", SeatRef(seat), held!!, out)
                sync()
                endTurn(seat)
            }
            "TOSS" -> {
                discard += held!!
                log("discards", SeatRef(seat), held!!)
                held = null
                // Throwing the drawn card away lets you turn one of your own instead.
                if (rule("flipAfterDiscard", true) && up[seat].any { !it }) step = Step.MAY_FLIP else endTurn(seat)
            }
            else -> endTurn(seat)
        }
    }

    private fun endTurn(x: Int) {
        held = null
        step = Step.DRAW
        if (closer < 0 && up[x].all { it }) { closer = x; log("gridOpen", SeatRef(x)) }
        turn = nextSeat(x)
        // Everybody else has one more turn after the first open grid.
        if (turn != closer) return
        over = true
        for (y in 0 until n) { up[y].fill(true); points[y] = total(y) }
        if (s.dealNumber >= rule("dealsPerMatch", 9)) crownBest()
    }

    override val lowerWins get() = true
    override val target: Int? get() = null
    override fun table(viewer: Int) = listOfNotNull(discard.lastOrNull(), if (taken || viewer == turn) held else null)
    override fun piles(viewer: Int) = listOfNotNull(discard.lastOrNull()?.let { CardPile(listOf(it), Msg("pileDiscard")) }, held?.let { CardPile(listOf(it), Msg("pileHeld")) })
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = (0 until size).map { slot(viewer, it) }
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { x -> SeatRow(x, (0 until size).map { slot(x, it) }, Msg("pointsNote", total(x) { up[x][it] })) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = grid[seat].toList() to null
    override fun status(viewer: Int) = if (step == Step.TURN_UP) Msg("turnUpTwo", SeatRef(turn)) else if (closer >= 0) Msg("lastTurnOf", SeatRef(turn)) else Msg("holeStatus", SeatRef(turn), s.dealNumber)

    /** What putting [c] into slot [i] gains, hidden cards counting as five. */
    private fun gain(x: Int, i: Int, c: Card): Double {
        fun cost(at: List<Card?>) = if (at.all { it != null } && at.map { it!!.rank }.distinct().size == 1) 0.0 else at.sumOf { it?.let { k -> worth(k).toDouble() } ?: 5.0 }
        val at = column(x, i)
        val now = at.map { if (up[x][it]) grid[x][it] else null }
        val then = at.map { if (it == i) c else if (up[x][it]) grid[x][it] else null }
        val pairing = then.count { it?.rank == c.rank } - 1
        return cost(now) - cost(then) + (if (then.any { it == null }) pairing * 2.0 else 0.0) + if (!up[x][i]) 0.6 else 0.0
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val i = opt.id.substringAfter(':', "").toIntOrNull() ?: -1
        return when (opt.id.substringBefore(':')) {
            "TAKE" -> (0 until size).maxOf { gain(seat, it, discard.last()) } - 1.6
            "PUT" -> gain(seat, i, held!!)
            "TOSS" -> 0.5
            "UP" -> if (step == Step.MAY_FLIP) (if (up[seat].count { !it } == 1 && total(seat) { up[seat][it] } > 8) -1.0 else 0.5) else rng.nextDouble()
            else -> 0.0
        }
    }
}

/** Thirty-One (Scat): three cards, one suit, and a knock that costs double when it goes wrong. */
class SuitTotalGame(s: GameSetup) : LivesGame(s, s.rules.intRule("lives", 3) + if (s.rules.boolRule("onTheCounty", s.presetId == "thirty-one")) 1 else 0) {
    private val county = if (s.rules.boolRule("onTheCounty", s.presetId == "thirty-one")) 1 else 0
    private val stock = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    private var drawn = false
    private var taken: Card? = null
    private var knocker = -1

    init {
        dealFrom(stock, 3)
        discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer)
        val dealt = liveSeats.filter { count(hands[it]) >= 31.0 }
        if (dealt.isNotEmpty()) declare(dealt)
    }
    private fun pip(c: Card) = if (c.rank == 14) 11 else minOf(c.rank, 10)
    private fun count(cards: List<Card>): Double =
        if (cards.size == 3 && cards.map { it.rank }.distinct().size == 1 && rule("threeOfAKind", true)) 30.5
        else cards.groupBy { it.suit }.values.maxOf { g -> g.sumOf { pip(it) } }.toDouble()

    private fun declare(who: List<Int>) {
        log("declares31", who.map { SeatRef(it) })
        val rest = liveSeats - who.toSet()
        if (rest.isEmpty()) { over = true; return }
        loseLives(rest)
    }

    override fun options(seat: Int): List<Opt> = if (drawn) hands[seat].filter { it != taken }.map { Opt("TOSS:${it.id}", Msg("discardCard", it), listOf(it), button = false) } else buildList {
        add(Opt("DRAW", Msg("drawStock"), strong = true))
        add(Opt("TAKE", Msg("takeCard", discard.last())))
        if (knocker < 0) add(Opt("KNOCK", Msg("knock")))
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "KNOCK" -> { knocker = seat; log("knocks", SeatRef(seat)); turn = nextSeat(seat); return }
            "DRAW" -> { hands[seat] += stock.removeAt(stock.size - 1); taken = null; drawn = true; log("drawsFromStock", SeatRef(seat)); return }
            "TAKE" -> { taken = discard.removeAt(discard.size - 1); hands[seat] += taken!!; drawn = true; log("takesDiscard", SeatRef(seat), taken!!); return }
        }
        take(seat, opt.cards)
        discard += opt.cards
        drawn = false
        log("discards", SeatRef(seat), opt.cards[0])
        if (count(hands[seat]) >= 31.0) return declare(listOf(seat))
        turn = nextSeat(seat)
        if (turn == knocker || stock.isEmpty()) showdown()
    }

    private fun showdown() {
        val low = liveSeats.minOf { count(hands[it]) }
        val last = liveSeats.filter { count(hands[it]) == low }
        // A knocker who only ties for lowest gets away with it; alone at the bottom it costs two.
        if (last == listOf(knocker)) loseLives(last, 2) else loseLives((last - knocker).ifEmpty { last })
    }

    override fun table(viewer: Int) = discard.takeLast(1)
    override fun status(viewer: Int) = if (knocker >= 0) Msg("knockedStatus", SeatRef(knocker), SeatRef(turn)) else Msg("turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), if (county == 1 && lives.left[it] == 1) Msg("onTheCounty") else Msg("livesLeft", (lives.left[it] - county).coerceAtLeast(0))) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to if (hands[seat].isEmpty()) null else Msg("suitTotal", count(hands[seat]).let { if (it == 30.5) "30½" else "${it.toInt()}" })
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        fun keep(c: List<Card>) = c.indices.maxOf { i -> count(c - c[i]) }
        return when (opt.id.substringBefore(':')) {
            "KNOCK" -> count(h) - (if (liveSeats.size > 4) 24.0 else 26.0)
            "TAKE" -> (keep(h + discard.last()) - count(h)) - 2.5
            "TOSS" -> count(h - opt.cards[0]) + (h - opt.cards[0]).sumOf { pip(it) } * 0.05
            else -> 0.0
        }
    }
}

/** Cuckoo: keep your one card or push it onto your neighbour; the lowest at the end costs a life. */
class OneCardSwapGame(s: GameSetup) : LivesGame(s, s.rules.intRule("lives", 3)) {
    private val stock = s.deck.toMutableList()
    private val shown = mutableSetOf<Int>()
    private val last: Int

    init {
        dealFrom(stock, 1)
        turn = nextSeat(dealer)
        // The dealer decides last; when the dealer is out, the Seat before them does.
        last = if (inPlay(dealer)) dealer else nextSeat(dealer, -1)
    }

    override val handOrder get() = HandOrder.FIXED
    override fun options(seat: Int) = listOf(Opt("STICK", Msg("keepCard", hands[seat][0]), strong = true), if (seat == last) Opt("CUT", Msg("cutStock")) else Opt("SWAP", Msg("swapWithNext", SeatRef(nextSeat(seat)))))

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id) {
            "STICK" -> log("keeps", SeatRef(seat))
            "SWAP" -> {
                val to = nextSeat(seat)
                if (hands[to][0].rank == 13 && rule("kingsBlockSwap", true)) { shown += to; log("kingBlocks", SeatRef(to), SeatRef(seat)) } else {
                    val mine = hands[seat][0]
                    hands[seat][0] = hands[to][0]
                    hands[to][0] = mine
                    log("swapsWith", SeatRef(seat), SeatRef(to))
                }
            }
            else -> {
                val c = stock.removeAt(stock.size - 1)
                // A King cut by the dealer is no help: the old card stays.
                if (c.rank == 13 && rule("kingsBlockSwap", true)) log("cutsKing", SeatRef(seat)) else { hands[seat][0] = c; log("cutsCard", SeatRef(seat)) }
            }
        }
        if (seat != last) { turn = nextSeat(seat); return }
        val low = liveSeats.minOf { low(hands[it][0]) }
        for (x in liveSeats) log("showsCard", SeatRef(x), hands[x][0])
        loseLives(liveSeats.filter { low(hands[it][0]) == low })
    }

    override fun rows(viewer: Int) = (0 until n).map { livesRow(it, if (it in shown) hands[it].toList() else emptyList()) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val v = low(hands[seat][0])
        // With many Players left somebody is almost sure to sit on something small.
        val fair = if (liveSeats.size > 6) 5.0 else if (liveSeats.size > 3) 6.0 else 7.0
        return if (opt.id == "STICK") v - fair else 0.0
    }
}

private val gridKeys = setOf("gridRows", "gridCols", "redKingsNegativeOne", "snapDiscardEnabled")
private val columns = GameRules.flag("cancelMatchingColumns", true, "Matching Columns", "A column of equal cards counts nothing.")
private val flipRule = GameRules.flag("flipAfterDiscard", true, "Turn One Instead", "After throwing away the drawn card you may turn up one of your own.")
private val holes = GameRules.pick("dealsPerMatch", 9, listOf(3, 9, 18), "Holes", "Deals in a Match.")
private fun golf(kind: GolfKind, size: (com.cardgames.core.model.Ruleset) -> Int, vararg rules: com.cardgames.core.model.HouseRuleSpec) =
    GameSpec(packs = { r, n -> (n * size(r) + 20 + 51) / 52 }, drops = gridKeys, handColumns = { r -> size(r).let { if (it == 9) 3 else it / 2 } }, houseRules = rules.toList() + listOf(columns, flipRule, holes)) { GolfGame(it, kind) }
private fun twos(on: Boolean) = GameRules.flag("twosNegativeTwo", on, "Twos Count Minus Two", "Every 2 takes two points off.")

internal val gridGames: Map<String, GameSpec> = mapOf(
    "golf-grid" to golf(GolfKind.GRID, { it.intRule("gridCards", 6) }, GameRules.pick("gridCards", 6, listOf(4, 6, 9), "Grid Size", "Cards in each Player's grid."), twos(false)),
    "six-card-golf" to golf(GolfKind.SIX, { 6 }, twos(true)),
    "nine-card-golf" to golf(GolfKind.NINE, { 9 }, twos(false)),
    "thirty-one" to GameSpec(houseRules = listOf(GameRules.lives(3, 2, 3, 5), GameRules.flag("onTheCounty", true, "One More Chance", "With no lives left you play on until you lose once more."), GameRules.flag("threeOfAKind", true, "Three Of A Kind", "Three equal cards count 30½."))) { SuitTotalGame(it) },
    "knock-thirty-one" to GameSpec(drops = setOf("blitzImmediateWin"), houseRules = listOf(GameRules.lives(3, 2, 3, 5), GameRules.flag("onTheCounty", false, "One More Chance", "With no lives left you play on until you lose once more."), GameRules.flag("threeOfAKind", true, "Three Of A Kind", "Three equal cards count 30½."))) { SuitTotalGame(it) },
    "cuckoo" to GameSpec(houseRules = listOf(GameRules.lives(3, 1, 3, 5), GameRules.flag("kingsBlockSwap", true, "Kings Block", "A King is shown and ends the swap."))) { OneCardSwapGame(it) },
    "screw-your-neighbor" to GameSpec(houseRules = listOf(GameRules.lives(4, 3, 4, 5), GameRules.flag("kingsBlockSwap", true, "Kings Block", "A King is shown and ends the swap."))) { OneCardSwapGame(it) }
)
