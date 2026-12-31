package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.families.EvaluatedHand
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.Ruleset
import kotlin.random.Random

/** A plain high-hand poker reading of [cards], whatever the preset's own rules are. */
internal fun pokerRank(cards: List<Card>, board: List<Card> = emptyList(), rules: Map<String, String> = emptyMap()): EvaluatedHand =
    PokerVyingEngine.evaluateHand(cards, board, Ruleset("own-poker", PokerVyingEngine.FAMILY_ID, "own-poker", "own-poker", cards.firstOrNull()?.deckSystemId ?: "french-52", houseRules = rules))

/**
 * Four hidden cards each, lowest total wins. Cambio: discarded power cards let you look and swap, anyone may
 * snap a match onto the discard, and calling ends the Deal after one more turn each. With [cat], the
 * Rat-a-Tat Cat way: peek at the outer two once, J draws two, Q peeks, K swaps, five Deals.
 */
class PeekRowGame(s: GameSetup, private val cat: Boolean) : TableGame(s) {
    private enum class Step { DRAW, HELD, PEEK_OWN, PEEK_OTHER, SWAP_MINE, SWAP_THEIRS, KING_LOOK, KING_SWAP, GIVE }

    private val stock = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    /** Slots keep their place in the row; a snapped card leaves a gap. */
    private val row = List(n) { mutableListOf<Card?>() }
    /** Cards each Seat has seen, wherever they lie now. */
    private val seen = List(n) { mutableSetOf<Int>() }
    private var step = Step.DRAW
    private var held: Card? = null
    private var fromDiscard = false
    private var extraDraws = 0
    private var myPick = -1
    private var theirPick: Pair<Int, Int>? = null
    private var caller = -1
    private var lastTurns = 0
    private var snapOpen = false
    private var giveTo: Triple<Int, Int, Int>? = null
    /** The Seat whose turn it is; [turn] may step aside while an AI reacts with a snap. */
    private var mover = 0
    private val snappers = mutableListOf<Int>()
    private var turnsTaken = 0

    init {
        repeat(4) { for (i in 1..n) row[(dealer + i) % n] += stock.removeAt(stock.size - 1) }
        for (x in 0 until n) for (i in if (cat) listOf(0, 3) else listOf(2, 3)) seen[x] += row[x][i]!!.id
        discard += stock.removeAt(stock.size - 1)
        mover = nextSeat(dealer)
        turn = mover
        sync()
    }

    private fun sync() { for (x in 0 until n) { hands[x].clear(); hands[x] += row[x].filterNotNull() } }

    private fun worth(c: Card): Int = when {
        c.suit == "JOKER" -> rule("jokerValue", -2)
        c.rank == 13 && isRed(c) && !cat && rule("redKingsNegativeOne", true) -> -1
        // A King that is no red one is the dearest card there is.
        cat || c.rank == 13 -> low(c)
        else -> minOf(low(c), 10)
    }

    private fun power(c: Card) = if (cat) c.rank in 11..13 else c.rank in 7..13
    private val snaps get() = !cat && rule("snapDiscardEnabled", true)

    private fun view(viewer: Int, owner: Int, i: Int): Card {
        val c = row[owner][i]!!
        return if (c.id in seen[viewer] && rule("showPeeked", true)) c else faceDown(owner * 10 + i, c)
    }

    private fun slots(x: Int) = row[x].indices.filter { row[x][it] != null }
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = slots(viewer).map { view(viewer, viewer, it) }

    override fun mayAct(seat: Int): Boolean = !over && (seat == turn || (snapOpen && step == Step.DRAW && seat != caller))

    override fun options(seat: Int): List<Opt> = buildList {
        fun own(id: String, label: String) = slots(seat).forEach { i -> val c = view(seat, seat, i); add(Opt("$id:$i", Msg(label, c), listOf(c), button = false)) }
        if (seat == mover) when (step) {
            Step.DRAW -> {
                if (seat == turn || snappers.isEmpty()) {
                    add(Opt("DRAW", Msg("drawStock"), strong = true))
                    // Without cards of one's own there is nowhere to put it.
                    if (discard.isNotEmpty() && slots(seat).isNotEmpty() && (cat || rule("takeDiscard", true)) && !(cat && power(discard.last()))) add(Opt("TAKE", Msg("takeCard", discard.last())))
                    if (caller < 0) add(Opt("CALL", Msg(if (cat) "callKnock" else "callCambio")))
                }
            }
            Step.HELD -> {
                own("KEEP", "replaceWith")
                if (!fromDiscard) add(Opt("TOSS", Msg("discardCard", held!!)))
                if (cat && !fromDiscard && power(held!!)) add(Opt("USE", Msg("usePower", held!!), strong = true))
            }
            Step.PEEK_OWN -> own("LOOK", "peekAt")
            Step.SWAP_MINE -> { own("MINE", "swapAway"); add(Opt("SKIP", Msg("skip"))) }
            Step.PEEK_OTHER, Step.SWAP_THEIRS, Step.KING_LOOK -> {
                for (x in 0 until n) if (x != seat && x != caller) for (i in slots(x)) add(Opt("OTHER:$x:$i", Msg("theirCard", SeatRef(x), i + 1, view(seat, x, i))))
                add(Opt("SKIP", Msg("skip")))
            }
            Step.KING_SWAP -> { own("MINE", "swapAway"); add(Opt("SKIP", Msg("skip"))) }
            Step.GIVE -> own("GIVE", "giveAway")
        }
        if (step == Step.GIVE && seat == turn && seat != mover) own("GIVE", "giveAway")
        if (step == Step.DRAW && snapOpen && seat != caller) {
            own("SNAP", "snapCard")
            for (x in 0 until n) if (x != seat && x != caller) for (i in slots(x)) if (row[x][i]!!.id in seen[seat]) add(Opt("STEAL:$x:$i", Msg("snapTheirs", SeatRef(x), i + 1)))
            if (seat in snappers) add(Opt("LEAVE", Msg("skip")))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        val i = p.last().toIntOrNull() ?: -1
        when (p[0]) {
            "CALL" -> {
                caller = seat
                // Calling closes one's own cards, so a match in them can't be thrown any more.
                snappers.remove(seat)
                lastTurns = n
                log("callsEnd", SeatRef(seat))
                endTurn()
            }
            "DRAW" -> { snapOpen = false; snappers.clear(); held = draw(); fromDiscard = false; step = Step.HELD }
            "TAKE" -> { snapOpen = false; snappers.clear(); held = discard.removeAt(discard.size - 1); fromDiscard = true; step = Step.HELD; log("takesDiscard", SeatRef(seat), held!!) }
            "KEEP" -> {
                val out = row[seat][i]!!
                row[seat][i] = held
                if (fromDiscard) for (x in 0 until n) seen[x] += held!!.id else seen[seat] += held!!.id
                extraDraws = 0
                toss(seat, out)
                endTurn()
            }
            "TOSS" -> {
                val c = held!!
                toss(seat, c)
                if (extraDraws > 0) { extraDraws--; held = draw(); step = Step.HELD }
                else if (!cat && power(c)) usePower(c) else endTurn()
            }
            "USE" -> {
                val c = held!!
                toss(seat, c)
                usePower(c)
            }
            "LOOK" -> { seen[seat] += row[seat][i]!!.id; endTurn() }
            "OTHER" -> {
                val x = p[1].toInt()
                theirPick = x to i
                when (step) {
                    Step.SWAP_THEIRS -> swap(seat)
                    Step.KING_LOOK -> { seen[seat] += row[x][i]!!.id; step = Step.KING_SWAP }
                    else -> { seen[seat] += row[x][i]!!.id; log("peeksAt", SeatRef(seat), SeatRef(x)); endTurn() }
                }
            }
            "MINE" -> {
                myPick = i
                if (step == Step.KING_SWAP) swap(seat) else step = Step.SWAP_THEIRS
            }
            "SKIP" -> endTurn()
            "SNAP", "STEAL" -> snap(seat, if (p[0] == "SNAP") seat else p[1].toInt(), i)
            "LEAVE" -> { snappers.remove(seat); turn = snappers.firstOrNull() ?: mover }
            "GIVE" -> {
                val (from, to, slot) = giveTo!!
                row[to][slot] = row[from][i]
                row[from][i] = null
                step = Step.DRAW
                turn = mover
            }
        }
        if (!over) sync()
    }

    private fun draw(): Card {
        if (stock.isEmpty()) {
            val top = discard.removeAt(discard.size - 1)
            stock += discard.shuffled(s.rng)
            discard.clear()
            discard += top
        }
        return stock.removeAt(stock.size - 1)
    }

    private fun toss(seat: Int, c: Card) {
        discard += c
        held = null
        for (x in 0 until n) seen[x] += c.id
        log("discards", SeatRef(seat), c)
        snapOpen = snaps
        snappers.clear()
        if (snaps) snappers += s.ai.filter { x -> x != caller && slots(x).any { row[x][it]!!.id in seen[x] && row[x][it]!!.rank == c.rank } }
    }

    private fun usePower(c: Card) {
        step = if (cat) when (c.rank) { 11 -> { extraDraws = 1; held = draw(); Step.HELD }; 12 -> Step.PEEK_OWN; else -> Step.SWAP_MINE }
        else when (c.rank) { 7, 8 -> Step.PEEK_OWN; 9, 10 -> Step.PEEK_OTHER; 11, 12 -> Step.SWAP_MINE; else -> Step.KING_LOOK }
        if (step == Step.PEEK_OWN && slots(mover).isEmpty() || step == Step.SWAP_MINE && slots(mover).isEmpty()) endTurn()
    }

    private fun swap(seat: Int) {
        val (x, i) = theirPick!!
        val mine = row[seat][myPick]
        row[seat][myPick] = row[x][i]
        row[x][i] = mine
        log("swapsWith", SeatRef(seat), SeatRef(x))
        endTurn()
    }

    private fun snap(seat: Int, owner: Int, i: Int) {
        val c = row[owner][i]!!
        val top = discard.last()
        snappers.remove(seat)
        if (c.rank == top.rank) {
            row[owner][i] = null
            discard += c
            for (x in 0 until n) seen[x] += c.id
            log("snaps", SeatRef(seat), c)
            snapOpen = false
            snappers.clear()
            if (owner != seat && slots(seat).isNotEmpty()) {
                giveTo = Triple(seat, owner, i)
                step = Step.GIVE
                turn = seat
                return
            }
        } else {
            // A wrong snap leaves the card where it was and adds a face-down card, unless that would leave nothing to draw.
            log("wrongSnap", SeatRef(seat))
            if (stock.size + discard.size > 2) row[seat] += draw()
        }
        turn = snappers.firstOrNull() ?: mover
    }

    private fun endTurn() {
        step = Step.DRAW
        myPick = -1
        turnsTaken++
        if (caller >= 0 && --lastTurns <= 0 || turnsTaken >= n * 40) return finish()
        mover = nextSeat(mover)
        turn = snappers.firstOrNull() ?: mover
    }

    private fun finish() {
        if (cat) for (x in 0 until n) for (i in slots(x)) while (power(row[x][i]!!)) row[x][i] = draw()
        sync()
        for (x in 0 until n) points[x] = hands[x].sumOf { worth(it) }
        if (caller >= 0 && !cat) {
            val best = (0 until n).filter { it != caller }.minOf { points[it] }
            if (points[caller] < best) points[caller] = minOf(0, points[caller]) else {
                points[caller] += rule("failedCallPenalty", 10)
                log("failedCall", SeatRef(caller))
            }
        }
        over = true
        // Rat-a-Tat Cat is five Deals, lowest total wins.
        if (cat && s.dealNumber >= rule("dealsPerMatch", 5)) crownBest()
    }

    override val lowerWins get() = true
    override val target: Int? get() = if (cat) null else rule("matchTarget", 100)
    override fun table(viewer: Int) = listOfNotNull(discard.lastOrNull()) + (if (viewer == mover) listOfNotNull(held) else emptyList())
    override fun piles(viewer: Int) = listOfNotNull(discard.lastOrNull()?.let { CardPile(listOf(it), Msg("pileDiscard")) }, held?.let { CardPile(listOf(it), Msg("pileHeld")) })
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat].toList() to null
    override fun status(viewer: Int): Msg = when {
        viewer == mover && step == Step.HELD -> Msg("holdingCard", held!!)
        step == Step.DRAW -> if (caller >= 0) Msg("lastTurnOf", SeatRef(turn)) else Msg("turnOf", SeatRef(turn))
        else -> Msg("usingPower", SeatRef(turn))
    }
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { x -> SeatRow(x, slots(x).map { view(viewer, x, it) }) }
    /** What a Player peeked at stays theirs: only cards everybody has seen lie open. */
    override fun publicRows() = (0 until n).map { x -> SeatRow(x, slots(x).map { i -> if ((0 until n).all { row[x][i]!!.id in seen[it] }) row[x][i]!! else faceDown(x * 10 + i, row[x][i]!!) }) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        val i = p.last().toIntOrNull() ?: -1
        fun guess(x: Int, k: Int) = row[x][k]!!.let { if (it.id in seen[seat]) worth(it).toDouble() else 5.5 }
        return when (p[0]) {
            "DRAW" -> 2.0
            "TAKE" -> (slots(seat).maxOfOrNull { guess(seat, it) } ?: 0.0) - worth(discard.last()) - 3.0
            "CALL" -> if (slots(seat).sumOf { guess(seat, it) } <= 5.0 + (if (cat) 3 else 0) && slots(seat).count { row[seat][it]!!.id !in seen[seat] } < 2) 20.0 else -20.0
            "KEEP" -> guess(seat, i) - worth(held!!) + (if (row[seat][i]!!.id !in seen[seat]) 1.0 else 0.0)
            "TOSS" -> if (!cat && power(held!!)) 1.6 else 0.6
            "USE" -> 2.0
            "LOOK" -> if (row[seat][i]!!.id in seen[seat]) 0.0 else 3.0
            "OTHER" -> if (step == Step.PEEK_OTHER) 1.0 else 6.0 - guess(p[1].toInt(), i)
            "MINE" -> if (step == Step.KING_SWAP) guess(seat, i) - guess(theirPick!!.first, theirPick!!.second) else guess(seat, i) - 5.5
            "SKIP" -> 0.2
            "SNAP" -> if (row[seat][i]!!.id in seen[seat] && row[seat][i]!!.rank == discard.last().rank) 30.0 + worth(row[seat][i]!!) else -30.0
            "STEAL" -> if (row[p[1].toInt()][i]!!.rank == discard.last().rank) 20.0 else -30.0
            "GIVE" -> guess(seat, i)
            else -> -1.0
        }
    }
}

/** Memory Pairs: turn up two cards of the shared grid; a match is kept and earns another turn. */
class ConcentrationGame(s: GameSetup) : TableGame(s) {
    private val grid: List<Card> = s.deck.take(rule("sharedTableGrid", 52)).let { cards ->
        // Smaller grids are built from whole pairs.
        val want = rule("sharedTableGrid", 52)
        if (want >= s.deck.size) cards else s.deck.groupBy { it.rank to isRed(it) }.values.flatMap { it.chunked(2) }.filter { it.size == 2 }
            .shuffled(s.rng).take(want / 2).flatten().shuffled(s.rng)
    }
    private val gone = BooleanArray(grid.size)
    private val up = mutableListOf<Int>()
    private var settled = false
    private val won = List(n) { mutableListOf<Card>() }
    /** Turn number at which each slot was last seen, for AIs with imperfect memory. */
    private val glimpsed = IntArray(grid.size) { -1 }
    private var clock = 0

    init { turn = nextSeat(dealer) }

    private fun slot(i: Int) = if (i in up) grid[i] else faceDown(i, grid[i])
    private fun matches(a: Card, b: Card) = a.rank == b.rank && (!rule("matchColorRequired", false) || isRed(a) == isRed(b))

    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = grid.indices.filter { !gone[it] }.map { slot(it) }
    override fun options(seat: Int) = grid.indices.filter { !gone[it] && (settled || it !in up) }.map { val c = slot(it); Opt("TURN:$it", Msg("turnUp"), listOf(c), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        val i = opt.id.substringAfter(':').toInt()
        if (settled) { up.clear(); settled = false }
        up += i
        glimpsed[i] = ++clock
        if (up.size < 2) return
        val (a, b) = up.map { grid[it] }
        if (matches(a, b)) {
            for (k in up) gone[k] = true
            won[seat] += listOf(a, b)
            points[seat]++
            log("findsPair", SeatRef(seat), a, b)
            up.clear()
            if (grid.indices.none { x -> !gone[x] && grid.indices.any { it != x && !gone[it] && matches(grid[it], grid[x]) } }) { over = true; return }
            if (!rule("streakTurnOnMatch", true)) turn = nextSeat(seat)
        } else {
            log("noPair", SeatRef(seat), a, b)
            // The two cards stay up until the next Player turns one.
            settled = true
            turn = nextSeat(seat)
        }
    }

    override val target: Int? get() = null
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, won[it].takeLast(2), Msg("pairsNote", won[it].size / 2)) }
    override fun reveal(seat: Int) = won[seat] to Msg("pairsNote", won[seat].size / 2)

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        val opts = options(seat)
        val span = tier * 6
        val known = grid.indices.filter { !gone[it] && glimpsed[it] >= 0 && clock - glimpsed[it] <= span }
        val open = up.singleOrNull()?.takeIf { !settled }
        val aim = if (open != null) known.firstOrNull { it != open && matches(grid[it], grid[open]) }
        else known.firstOrNull { a -> known.any { it != a && matches(grid[it], grid[a]) } }
        opts.firstOrNull { it.id == "TURN:$aim" }?.let { return it }
        val fresh = opts.filter { it.id.substringAfter(':').toInt() !in known }.ifEmpty { opts }
        return fresh[rng.nextInt(fresh.size)]
    }
    // Forgetting is what a poor memory does here, not turning up cards at random.
    override fun slip(seat: Int, rng: Random): Opt = choose(seat, AiSkill.LOWEST, rng)
}

/**
 * Trash / Garbage: fill places 1 to 10 with their own cards, Jacks wild, going on with whatever each card turns up.
 * A full row earns a row one shorter next Deal; the first to finish a single place wins the Match.
 */
class TrashGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    private val size: IntArray = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == n }?.toIntArray() ?: IntArray(n) { 10 }
    private val row = List(n) { x -> MutableList(size[x]) { stock.removeAt(stock.size - 1) } }
    private val up = List(n) { x -> BooleanArray(size[x]) }
    private var held: Card? = null
    private var finisher = -1
    private var left = 0

    init {
        discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer)
        sync()
    }

    private fun sync() { for (x in 0 until n) { hands[x].clear(); hands[x] += row[x] } }
    private fun wild(c: Card) = c.rank == 11
    private fun places(x: Int, c: Card) = when {
        wild(c) -> row[x].indices.filter { !up[x][it] }
        low(c) <= size[x] -> listOf(low(c) - 1).filter { !up[x][it] || wild(row[x][it]) }
        else -> emptyList()
    }

    private fun slot(x: Int, i: Int) = if (up[x][i]) row[x][i] else faceDown(x * 20 + i, row[x][i])
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = row[viewer].indices.map { slot(viewer, it) }

    override fun options(seat: Int): List<Opt> {
        val h = held ?: return buildList {
            add(Opt("DRAW", Msg("drawStock"), strong = true))
            if (discard.isNotEmpty() && places(seat, discard.last()).isNotEmpty()) add(Opt("TAKE", Msg("takeCard", discard.last())))
        }
        val at = places(seat, h)
        return if (at.isEmpty()) listOf(Opt("END", Msg("discardCard", h))) else at.map { Opt("PUT:$it", Msg("putInPlace", h, it + 1), listOf(slot(seat, it)), button = true) }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "DRAW" -> {
                if (stock.isEmpty()) { stock += discard.shuffled(s.rng); discard.clear() }
                held = stock.removeAt(stock.size - 1)
                log("drawsCard", SeatRef(seat), held!!)
            }
            "TAKE" -> { held = discard.removeAt(discard.size - 1); log("takesDiscard", SeatRef(seat), held!!) }
            "PUT" -> {
                val i = opt.id.substringAfter(':').toInt()
                val c = held!!
                held = row[seat][i]
                row[seat][i] = c
                up[seat][i] = true
                log("fillsPlace", SeatRef(seat), i + 1, c)
                sync()
                if (up[seat].all { it }) return done(seat)
            }
            else -> { discard += held!!; endTurn(seat) }
        }
    }

    private fun done(seat: Int) {
        log("fillsRow", SeatRef(seat))
        points[seat] = 1
        discard += held!!
        if (finisher < 0) {
            finisher = seat
            left = if (rule("lastTurnAfterTrash", true)) n else 1
        }
        endTurn(seat)
    }

    private fun endTurn(seat: Int) {
        held = null
        if (finisher >= 0 && --left <= 0) {
            for (x in 0 until n) size[x] -= points[x]
            champion = if (size[finisher] == 0) finisher else null
            over = true
            return
        }
        turn = nextSeat(seat)
    }

    override fun carryOut() = size.joinToString(",")
    override val target: Int? get() = null
    override val unit get() = "wins"
    override fun table(viewer: Int) = listOfNotNull(discard.lastOrNull(), held)
    override fun piles(viewer: Int) = listOfNotNull(discard.lastOrNull()?.let { CardPile(listOf(it), Msg("pileDiscard")) }, held?.let { CardPile(listOf(it), Msg("pileHeld")) })
    override fun status(viewer: Int) = held?.let { Msg("playerHolds", SeatRef(turn), it) } ?: Msg("turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { x -> SeatRow(x, row[x].indices.map { slot(x, it) }) }
    override fun value(seat: Int, opt: Opt, rng: Random) = if (opt.id == "TAKE") 5.0 else rng.nextDouble()
}

/** Dam: ten cards, counter-clockwise; keep drawn cards to grow to twelve and lay down three fours of a kind. */
class DamGame(s: GameSetup) : TableGame(s) {
    override val collecting get() = true
    private val stock = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    private var drawn = false
    private var mustDiscard = false
    private var turns = 0

    init {
        dealFrom(stock, 10)
        discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer, -1)
    }

    /** Three fours of a kind, Jokers standing in for anything. */
    private fun complete(cards: List<Card>): Boolean {
        if (cards.size != 12) return false
        val sizes = cards.filter { it.suit != "JOKER" }.groupBy { it.rank }.values.map { it.size }
        return sizes.size <= 3 && sizes.sumOf { 4 - it } <= cards.count { it.suit == "JOKER" } && sizes.all { it <= 4 }
    }

    override fun options(seat: Int): List<Opt> {
        val hand = hands[seat]
        if (!drawn) return listOfNotNull(Opt("DRAW", Msg("drawStock"), strong = true), discard.lastOrNull()?.let { Opt("TAKE", Msg("takeCard", it)) })
        return buildList {
            if (complete(hand)) add(Opt("DOWN", Msg("layDown"), strong = true))
            hand.forEach { add(Opt("TOSS:${it.id}", Msg("discardCard", it), listOf(it), button = false)) }
            if (!mustDiscard && hand.size <= 12) add(Opt("KEEP", Msg("keepAll")))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "DRAW" -> {
                if (stock.isEmpty()) {
                    val top = discard.removeAt(discard.size - 1)
                    stock += discard.shuffled(s.rng)
                    discard.clear()
                    discard += top
                }
                hands[seat] += stock.removeAt(stock.size - 1)
                drawn = true
                mustDiscard = false
                log("drawsFromStock", SeatRef(seat))
            }
            "TAKE" -> {
                val c = discard.removeAt(discard.size - 1)
                hands[seat] += c
                drawn = true
                mustDiscard = true
                log("takesDiscard", SeatRef(seat), c)
            }
            "DOWN" -> return win(seat)
            else -> {
                if (opt.cards.isNotEmpty()) {
                    take(seat, opt.cards)
                    discard += opt.cards
                    log("discards", SeatRef(seat), opt.cards[0])
                    if (complete(hands[seat])) return win(seat)
                } else log("keepsAll", SeatRef(seat))
                drawn = false
                if (++turns > 120 * n) { log("noWinner"); over = true; return }
                turn = nextSeat(seat, -1)
            }
        }
    }

    private fun win(seat: Int) {
        points[seat] = 1
        log("threeQuartets", SeatRef(seat))
        over = true
    }

    override val target: Int? get() = rule("matchTarget", 12)
    override fun table(viewer: Int) = discard.takeLast(1)
    override val handOrder get() = HandOrder.RANK
    override fun handView(viewer: Int) = hands[viewer].sortedBy { it.rank }
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }

    private fun power(cards: List<Card>): Double {
        val g = cards.filter { it.suit != "JOKER" }.groupBy { it.rank }.values.map { it.size }.sortedDescending()
        return g.take(3).sumOf { (it * it).toDouble() } + g.drop(3).sumOf { it * it * 0.3 } + cards.count { it.suit == "JOKER" } * 8
    }

    override fun value(seat: Int, opt: Opt, rng: Random) = when (opt.id.substringBefore(':')) {
        "DOWN" -> 999.0
        "TAKE" -> discard.last().let { c -> if (c.suit == "JOKER") 50.0 else hands[seat].count { it.rank == c.rank }.let { if (hands[seat].size < 12) it - 2.5 else it - 0.5 } }
        "KEEP" -> 40.0
        "TOSS" -> power(hands[seat] - opt.cards[0]) - power(hands[seat])
        else -> 0.0
    }
}

/** What a hand is collected for in an exchange game around a shared row. */
enum class ExchangeKind { WHISKY, FIFTY_ONE, SCHWIMMEN }

/**
 * Exchange games: swap one card or the whole hand with the open row until somebody knocks and all others have had
 * one more turn. Whisky Poker ranks poker hands, 51 counts one suit, and Schwimmen (31) costs the lowest a life.
 */
class ExchangeGame(s: GameSetup, private val kind: ExchangeKind) : TableGame(s) {
    override val collecting get() = true
    private val livesGame = kind == ExchangeKind.SCHWIMMEN
    private val lives = Lives(s, rule("lives", 3) + (if (livesGame) 1 else 0))
    private val stock = s.deck.toMutableList()
    private val center = mutableListOf<Card>()
    private val spare = mutableListOf<Card>()
    private val size = if (livesGame) 3 else 5
    private var knocker = -1
    private var left = 0
    private var passes = 0
    /** The dealer's first look, before the row is open. */
    private var choosing = true
    private var turns = 0

    override fun inPlay(seat: Int) = seat !in s.sittingOut && (!livesGame || lives.alive(seat))

    init {
        dealFrom(stock, size)
        repeat(size) { spare += stock.removeAt(stock.size - 1) }
        if (kind == ExchangeKind.FIFTY_ONE) {
            choosing = false
            center += spare
            turn = nextSeat(dealer)
        } else {
            turn = if (inPlay(dealer)) dealer else nextSeat(dealer)
        }
        if (!choosing) checkPerfect()
    }

    /** 31 or 51 and three Aces are shown at once. */
    private fun perfect(x: Int) = when (kind) {
        ExchangeKind.WHISKY -> false
        ExchangeKind.FIFTY_ONE -> count(hands[x]) == 51.0
        ExchangeKind.SCHWIMMEN -> count(hands[x]) >= 31.0
    }

    private fun pip(c: Card) = when { c.rank == 14 -> 11; c.rank >= 10 -> 10; else -> c.rank }

    /** 30.5 for three of a kind and 33 for three Aces in Schwimmen; otherwise the best single suit. */
    private fun count(cards: List<Card>): Double {
        if (livesGame && cards.map { it.rank }.distinct().size == 1) return if (cards[0].rank == 14) 33.0 else 30.5
        return cards.groupBy { it.suit }.values.maxOf { g -> g.sumOf { pip(it) } }.toDouble()
    }

    private fun checkPerfect(): Boolean {
        val w = liveSeats.filter { perfect(it) }.ifEmpty { return false }
        w.maxBy { count(hands[it]) }.let { log("showsTotal", SeatRef(it), count(hands[it]).toInt()) }
        finish()
        return true
    }

    override fun options(seat: Int): List<Opt> = buildList {
        if (choosing) {
            add(Opt("HOLD", Msg("keepHand"), strong = true))
            add(Opt("BLIND", Msg("takeOtherHand")))
            return@buildList
        }
        for (h in hands[seat]) for (c in center) add(Opt("SWAP:${h.id}:${c.id}", Msg("swapFor", h, c), listOf(h), button = false))
        add(Opt("ALL", Msg("swapAll")))
        add(Opt("PASS", Msg("pass")))
        if (knocker < 0) add(Opt("KNOCK", Msg("knock")))
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "HOLD", "BLIND" -> {
                if (p[0] == "BLIND") {
                    val old = hands[seat].toList()
                    hands[seat].clear()
                    hands[seat] += spare
                    center += old
                } else center += spare
                log(if (p[0] == "BLIND") "tookOtherHand" else "keptHand", SeatRef(seat))
                choosing = false
                if (checkPerfect()) return
                turn = nextSeat(seat)
                return
            }
            "SWAP" -> {
                val h = hands[seat].first { it.id == p[1].toInt() }
                val c = center.first { it.id == p[2].toInt() }
                hands[seat][hands[seat].indexOf(h)] = c
                center[center.indexOf(c)] = h
                log("swapsFor", SeatRef(seat), c, h)
                passes = 0
            }
            "ALL" -> {
                val old = hands[seat].toList()
                hands[seat].clear()
                hands[seat] += center
                center.clear()
                center += old
                log("swapsAll", SeatRef(seat))
                passes = 0
            }
            "PASS" -> { log("passes", SeatRef(seat)); passes++ }
            "KNOCK" -> {
                knocker = seat
                left = liveSeats.size
                log("knocks", SeatRef(seat))
            }
        }
        if (checkPerfect()) return
        if (knocker >= 0 && --left <= 0) return finish()
        if (passes >= liveSeats.size && knocker < 0) {
            passes = 0
            // Everyone passed: a new row, or the showdown once the pack is out.
            if (!livesGame || stock.size < size) return finish()
            center.clear()
            repeat(size) { center += stock.removeAt(stock.size - 1) }
            log("newPool")
        }
        if (++turns > 60 * n) return finish()
        turn = nextSeat(seat)
    }

    private fun finish() {
        over = true
        val alive = liveSeats
        if (!livesGame) {
            val best = if (kind == ExchangeKind.WHISKY) alive.maxOf { pokerRank(hands[it]) }.let { b -> alive.filter { pokerRank(hands[it]).compareTo(b) == 0 } }
            else alive.maxOf { count(hands[it]) }.let { b -> alive.filter { count(hands[it]) == b } }
            for (x in best) { points[x] = 1; log("bestHand", SeatRef(x)) }
            return
        }
        // Schwimmen: three Aces ("fire") burn everybody else; otherwise the lowest hand pays.
        val fire = alive.filter { count(hands[it]) == 33.0 }
        val low = alive.minOf { count(hands[it]) }
        val losers = if (fire.isNotEmpty()) alive - fire.toSet() else alive.filter { count(hands[it]) == low }
        if (losers.size == alive.size || losers.all { lives.left[it] == 1 } && losers.size == alive.size) log("everyoneTied") else for (x in losers) {
            lives.left[x]--
            points[x] = -1
            log(when (lives.left[x]) { 0 -> "isOut"; 1 -> "swims"; else -> "losesLife" }, SeatRef(x))
        }
        champion = lives.survivor
    }

    override fun carryOut() = if (livesGame) lives.encode() else ""
    override val unit get() = if (livesGame) "pts" else "wins"
    override val target: Int? get() = if (livesGame) null else rule("matchTarget", 5)
    override fun table(viewer: Int) = if (choosing) emptyList() else center.toList()
    override fun status(viewer: Int) = when {
        choosing -> Msg("dealerChooses", SeatRef(turn))
        knocker >= 0 -> Msg("lastTurnOf", SeatRef(turn))
        else -> Msg("turnOf", SeatRef(turn))
    }
    override fun rows(viewer: Int) = if (livesGame) (0 until n).map { SeatRow(it, emptyList(), Msg("livesLeft", lives.left[it])) } else emptyList()
    override fun reveal(seat: Int) = hands[seat].toList() to if (kind == ExchangeKind.WHISKY || hands[seat].isEmpty()) null else Msg("handCounts", count(hands[seat]).let { if (it == 30.5) "30½" else it.toInt().toString() })

    private fun score(cards: List<Card>): Double = if (kind != ExchangeKind.WHISKY) count(cards) else {
        val e = pokerRank(cards)
        val suited = cards.groupBy { it.suit }.values.maxOf { it.size }
        e.category.ordinal * 12.0 + (if (e.category.ordinal < 4 && suited >= 4) 14 else 0) + (e.scoreVector.firstOrNull() ?: 0) * 0.3
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val now = score(hands[seat])
        val p = opt.id.split(":")
        val good = when (kind) { ExchangeKind.WHISKY -> 36.0; ExchangeKind.FIFTY_ONE -> 38.0; ExchangeKind.SCHWIMMEN -> 26.0 } - turns * 0.4
        return when (p[0]) {
            "HOLD" -> now
            "BLIND" -> if (livesGame) 18.0 else 11.0
            "SWAP" -> score(hands[seat] - opt.cards[0] + center.first { it.id == p[2].toInt() })
            "ALL" -> score(center) - 0.5
            "KNOCK" -> if (now >= good) now + 3 else now - 8
            else -> now + 0.2
        }
    }
}

internal val memoryGames: Map<String, GameSpec> = mapOf(
    "cabo-cambio" to GameSpec(packs = { _, n -> if (n > 5) 2 else 1 }, houseRules = listOf(
        GameRules.flag("snapDiscardEnabled", true, "Snap Matching Discards", "Throw a card that matches the last discard at any time. A wrong snap costs a card."),
        GameRules.flag("redKingsNegativeOne", true, "Red Kings = -1", "Red Kings count minus one."),
        GameRules.pick("jokerValue", -2, listOf(-2, -1, 0), "Joker Value", "What a Joker left in your row counts."),
        GameRules.flag("takeDiscard", true, "Take From Discards", "You may take the top discard instead of drawing, but must keep it."),
        GameRules.flag("showPeeked", true, "Keep Peeked Cards Visible", "Cards you have seen stay face up for you. Off: you have to remember them."),
        GameRules.pick("failedCallPenalty", 10, listOf(0, 5, 10, 20), "Failed Call Penalty", "Extra points for ending the Deal without the lowest row."),
        GameRules.target(100, 50, 100, 200)
    )) { PeekRowGame(it, cat = false) },
    "four-card-peek-swap" to GameSpec(packs = { _, n -> if (n > 5) 2 else 1 }, drops = setOf("powerCardsEnabled"), houseRules = listOf(
        GameRules.flag("showPeeked", true, "Keep Peeked Cards Visible", "Cards you have seen stay face up for you. Off: you have to remember them."),
        GameRules.pick("dealsPerMatch", 5, listOf(3, 5, 9), "Deals Per Match", "The lowest total after this many Deals wins.")
    )) { PeekRowGame(it, cat = true) },
    "concentration-pairs" to GameSpec(drops = setOf("gridRows", "gridCols"), houseRules = listOf(
        GameRules.pick("sharedTableGrid", 52, listOf(24, 36, 52), "Grid Size", "Face-down cards on the table."),
        GameRules.flag("matchColorRequired", false, "Match Colour Too", "Pairs must share colour as well as rank."),
        GameRules.flag("streakTurnOnMatch", true, "Match Again", "Finding a pair earns another turn.")
    )) { ConcentrationGame(it) },
    "trash-garbage" to GameSpec(handColumns = { 5 }, packs = { _, n -> (n + 1) / 2 }, drops = setOf("gridRows", "gridCols"), houseRules = listOf(
        GameRules.flag("lastTurnAfterTrash", true, "One Last Turn", "When a row is full, everyone else gets one more turn to fill theirs.")
    )) { TrashGame(it) },
    "dam-cameroon" to GameSpec(drops = setOf("handSize", "targetQuartets", "jokersWild"), houseRules = listOf(GameRules.target(12, 3, 6, 12))) { DamGame(it) },
    "whisky-poker" to GameSpec(drops = setOf("handSize", "widowSize", "fullHandSwapAllowed"), houseRules = listOf(GameRules.target(5, 3, 5, 10))) { ExchangeGame(it, ExchangeKind.WHISKY) },
    "fifty-one-commerce" to GameSpec(drops = setOf("handSize", "centerRowSize", "targetSuitSum"), houseRules = listOf(GameRules.target(5, 3, 5, 10))) { ExchangeGame(it, ExchangeKind.FIFTY_ONE) },
    "schwimmen-blitz" to GameSpec(packs = { _, n -> if (n > 9) 2 else 1 }, houseRules = listOf(GameRules.lives(3, 2, 3, 5))) { ExchangeGame(it, ExchangeKind.SCHWIMMEN) }
)
