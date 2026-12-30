package com.cardgames.core.games

import com.cardgames.core.deck.Card

/** What counts as a set or a run in one rummy game, and how to arrange a hand into them. */
class MeldRules(
    val minRun: Int = 3,
    val minSet: Int = 3,
    /** Sets need a different suit for every card. */
    val distinctSuits: Boolean = false,
    val maxSet: Int = 99,
    val maxRun: Int = 13,
    val aceHigh: Boolean = true,
    val aceLow: Boolean = true,
    /** Most wild cards one new meld may hold. */
    val maxWild: Int = 99,
    val minNatural: Int = 1,
    /** Natural cards must outnumber wild ones, and two wild cards may not lie side by side in a run. */
    val sparseWilds: Boolean = false,
    val wild: (Card) -> Boolean = { it.suit == "JOKER" }
) {
    class Meld(val run: Boolean, val cards: List<Card>)

    fun asSet(cards: List<Card>, limitWild: Int = maxWild): Meld? {
        val real = cards.filter { !wild(it) }
        if (cards.size !in minSet..maxSet || real.size < minNatural || cards.size - real.size > limitWild) return null
        if (real.map { it.rank }.distinct().size > 1 || distinctSuits && real.map { it.suit }.distinct().size < real.size) return null
        if (distinctSuits && cards.size > 4 || sparseWilds && real.size * 2 <= cards.size) return null
        return Meld(false, cards)
    }

    /** Runs come back in order with wild cards standing in their places. */
    fun asRun(cards: List<Card>, limitWild: Int = maxWild): Meld? {
        val real = cards.filter { !wild(it) }
        val jokers = cards.filter { wild(it) }
        if (cards.size !in minRun..maxRun || real.size < minNatural || jokers.size > limitWild || sparseWilds && jokers.size >= real.size || real.map { it.suit }.distinct().size > 1) return null
        for (high in listOf(false, true)) {
            if (high && !aceHigh || !high && !aceLow && real.any { it.rank == 14 }) continue
            val pos = real.map { c -> (if (high) c.rank else low(c)) to c }.sortedBy { it.first }
            if (pos.map { it.first }.distinct().size != pos.size) continue
            val first = pos.first().first
            val gaps = pos.last().first - first + 1 - pos.size
            if (gaps > jokers.size) continue
            val spare = jokers.toMutableList()
            val out = mutableListOf<Card>()
            for ((i, p) in pos.withIndex()) {
                if (i > 0) repeat(p.first - pos[i - 1].first - 1) { out += spare.removeAt(0) }
                out += p.second
            }
            val top = if (aceHigh) 14 else 13
            val bottom = if (aceLow) 1 else 2
            var hi = pos.last().first
            var lo = first
            // Spare wild cards go on top, then underneath.
            while (spare.isNotEmpty() && hi < top && !(sparseWilds && wild(out.last()))) { out += spare.removeAt(0); hi++ }
            while (spare.isNotEmpty() && lo > bottom && !(sparseWilds && wild(out.first()))) { out.add(0, spare.removeAt(0)); lo-- }
            if (sparseWilds && out.zipWithNext().any { (a, b) -> wild(a) && wild(b) }) continue
            if (spare.isEmpty()) return Meld(true, out)
        }
        return null
    }

    fun meld(cards: List<Card>): Meld? = asSet(cards) ?: asRun(cards)

    /** Whether [m] still stands with [c] added; [limitWild] of the first lay-down no longer applies. */
    fun extend(m: Meld, c: Card): Meld? = if (m.run) asRun(m.cards + c, 99) else asSet(m.cards + c, 99)

    /** Melds holding [c] from [pool], each using only the wild cards it needs. */
    fun meldsWith(c: Card, pool: List<Card>, wilds: List<Card>, sets: Boolean = true, runs: Boolean = true): List<List<Card>> = buildList {
        if (sets) {
            val same = pool.filter { it != c && it.rank == c.rank && !(distinctSuits && it.suit == c.suit) }.let { if (distinctSuits) it.distinctBy { x -> x.suit } else it }
            val subsets = 1 shl minOf(same.size, 6)
            for (mask in 0 until subsets) {
                val g = listOf(c) + same.filterIndexed { i, _ -> i < 6 && mask shr i and 1 == 1 }
                val need = minSet - g.size
                if (g.size > maxSet || need > minOf(maxWild, wilds.size) || g.size < minNatural) continue
                add(g + wilds.take(maxOf(0, need)))
            }
        }
        if (runs) for (high in listOf(false, true)) {
            if (high && (!aceHigh || pool.none { it.rank == 14 && it.suit == c.suit } && c.rank != 14)) continue
            fun at(x: Card) = if (high) x.rank else low(x)
            if (!high && !aceLow && c.rank == 14) continue
            val suit = pool.filter { it.suit == c.suit && !(!high && !aceLow && it.rank == 14) }.associateBy { at(it) } + (at(c) to c)
            val floor = if (high || !aceLow) 2 else 1
            val roof = if (high) 14 else 13
            for (from in maxOf(floor, at(c) - maxRun + 1)..at(c)) for (to in maxOf(at(c), from + minRun - 1)..minOf(roof, from + maxRun - 1)) {
                val g = (from..to).mapNotNull { suit[it] }
                val need = to - from + 1 - g.size
                if (need > minOf(maxWild, wilds.size) || g.size < minNatural) continue
                // Longer than needed is only worth it on real cards.
                if (need > 0 && (suit[from] == null || suit[to] == null) && to - from + 1 > minRun) continue
                add(g + wilds.take(need))
            }
        }
    }

    /**
     * Splits [hand] into melds leaving as little [cost] as possible. The search gives up after [budget] steps and
     * returns the best split found so far.
     */
    fun arrange(hand: List<Card>, budget: Int = 6000, cost: (Card) -> Int): Pair<List<List<Card>>, List<Card>> {
        val wilds = hand.filter { wild(it) }
        val real = hand.filter { !wild(it) }.sortedByDescending { cost(it) }
        var best: List<List<Card>> = emptyList()
        var least = Int.MAX_VALUE
        var steps = 0
        val seen = HashMap<Set<Int>, Int>()
        fun go(left: List<Card>, jokers: List<Card>, dead: Int, got: List<List<Card>>) {
            if (++steps > budget || dead >= least) return
            val key = (left + jokers).mapTo(HashSet()) { it.id }
            seen[key]?.let { if (it <= dead) return }
            seen[key] = dead
            if (left.isEmpty()) {
                // Wild cards left over join any meld that has room.
                val rest = jokers.toMutableList()
                val grown = got.map { m -> var g = m; while (rest.isNotEmpty() && maxWild == 99 && (asSet(g + rest[0]) != null || asRun(g + rest[0]) != null)) g = g + rest.removeAt(0); g }
                val total = dead + rest.sumOf { cost(it) }
                if (total < least) { least = total; best = grown }
                return
            }
            val c = left[0]
            for (m in meldsWith(c, left, jokers).sortedByDescending { it.size }) go(left - m.toSet(), jokers - m.toSet(), dead, got + listOf(m))
            go(left.drop(1), jokers, dead + cost(c), got)
        }
        go(real, wilds, 0, emptyList())
        val used = best.flatten().toSet()
        return best to hand.filter { it !in used }
    }

    /**
     * Splits [cards] into melds with nothing left over and no wild cards, or null when that can't be done. The card
     * with the fewest melds to go in is placed first, so a hopeless card ends the search at once. Gives up after [budget] steps.
     */
    fun split(cards: List<Card>, budget: Int): List<List<Card>>? {
        // The same card from another pack is interchangeable, so the search only counts how many of each are left.
        val copies = cards.groupBy { it.code }.values.map { it.toMutableList() }
        val kind = HashMap<String, Int>().also { k -> copies.forEachIndexed { i, c -> k[c[0].code] = i } }
        val left = IntArray(copies.size) { copies[it].size }
        val with = copies.map { c -> meldsWith(c[0], cards.distinctBy { it.code }, emptyList()).sortedByDescending { it.size }.map { m -> IntArray(m.size) { kind.getValue(m[it].code) } } }
        val hopeless = HashSet<List<Int>>()
        val picked = mutableListOf<IntArray>()
        var steps = 0
        fun fits(m: IntArray) = m.all { left[it] > 0 }
        fun go(): Boolean {
            var next = -1
            var fewest = Int.MAX_VALUE
            for (k in left.indices) if (left[k] > 0) {
                val ways = with[k].count(::fits)
                if (ways == 0) return false
                if (ways < fewest) { fewest = ways; next = k }
            }
            if (next < 0) return true
            val key = left.toList()
            if (key in hopeless || ++steps > budget) return false
            for (m in with[next]) if (fits(m)) {
                for (k in m) left[k]--
                picked += m
                if (go()) return true
                picked.removeAt(picked.size - 1)
                for (k in m) left[k]++
            }
            hopeless += key
            return false
        }
        return if (go()) picked.map { m -> m.map { k -> copies[k].removeAt(0) } } else null
    }

    /** [cards] arranged for the least [cost], or for the most cards melded when leftovers cost nothing. */
    fun layOut(cards: List<Card>, cost: ((Card) -> Int)?): HandLayout {
        val (best, rest) = arrange(cards, 3000, cost ?: { 1 })
        return HandLayout(best.mapNotNull { meld(it) }, rest, cost?.let { rest.sumOf(it) })
    }

    /** How well [c] fits the rest of a hand, for choosing discards. */
    fun fit(c: Card, hand: List<Card>): Double {
        if (wild(c)) return 50.0
        return hand.sumOf { x ->
            when {
                x == c -> 0.0
                x.rank == c.rank && !(distinctSuits && x.suit == c.suit) -> 3.0
                x.suit == c.suit && !wild(x) -> when (minOf(kotlin.math.abs(low(x) - low(c)), kotlin.math.abs(x.rank - c.rank))) { 1 -> 2.5; 2 -> 1.4; else -> 0.0 }
                else -> 0.0
            }
        }
    }
}

/** Some cards laid out by one game's own rules: the melds in them, and what the cards left over cost there. */
class HandLayout(val melds: List<MeldRules.Meld>, val rest: List<Card>, /** Null in a game that does not count them. */ val points: Int?)

/** Shared stock, discard and table of a rummy game. */
abstract class RummyBase(s: GameSetup) : TableGame(s) {
    override val collecting get() = true
    protected val stock = s.deck.toMutableList()
    protected val discard = mutableListOf<Card>()
    protected var drawn = false
    protected var turnsTaken = 0
    private var reshuffles = 0

    /** Takes the next stock card, turning the discards over when it runs out. */
    protected fun draw(): Card? {
        if (stock.isEmpty()) {
            if (discard.size < 2 || !recycle || ++reshuffles > 6) return null
            val top = discard.removeAt(discard.size - 1)
            stock += discard.shuffled(s.rng)
            discard.clear()
            discard += top
        }
        return stock.removeAt(stock.size - 1)
    }

    protected open val recycle get() = true
    override fun table(viewer: Int) = discard.takeLast(1)
    override val handOrder get() = HandOrder.ARRANGED
    override fun handView(viewer: Int) = hands[viewer].sortedWith(compareBy({ it.suit == "JOKER" }, { it.suit }, { it.rank }))
    protected fun discardOpt(c: Card) = Opt("TOSS:${c.id}", Msg("discardCard", c), listOf(c), button = false)
    protected fun toss(seat: Int, c: Card) { take(seat, listOf(c)); discard += c; log("discards", SeatRef(seat), c) }
}
