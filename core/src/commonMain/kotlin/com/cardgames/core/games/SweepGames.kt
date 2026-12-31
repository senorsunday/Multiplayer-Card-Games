package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.model.HouseRuleSpec
import kotlin.random.Random

/** Ways to pick out of [items] one group whose values add up to [sum]; an item may be worth any of its [values]. */
internal fun <T> sumGroups(items: List<T>, sum: Int, values: (T) -> List<Int>): List<List<T>> {
    val out = mutableListOf<List<T>>()
    fun go(i: Int, left: Int, got: List<T>) {
        if (left == 0) { out += got; return }
        if (i == items.size || out.size > 60) return
        for (v in values(items[i])) if (v <= left) go(i + 1, left - v, got + items[i])
        go(i + 1, left, got)
    }
    if (sum > 0) go(0, sum, emptyList())
    return out.filter { it.isNotEmpty() }.distinct()
}

/** Ways to take as many separate groups worth [sum] as fit side by side. */
internal fun <T> sumPacks(items: List<T>, sum: Int, values: (T) -> List<Int>): List<List<List<T>>> {
    val groups = sumGroups(items, sum, values)
    val out = mutableListOf<List<List<T>>>()
    fun go(i: Int, got: List<List<T>>, used: Set<T>) {
        if (out.size > 40) return
        var more = false
        for (j in i until groups.size) if (groups[j].none { it in used }) { more = true; go(j + 1, got + listOf(groups[j]), used + groups[j]) }
        if (!more && got.isNotEmpty() && groups.none { g -> g.none { it in used } }) out += got
    }
    go(0, emptyList(), emptySet())
    return out.distinctBy { it.flatten().toSet() }
}

enum class SweepKind { SCOPA, SCOPONE, ACE_SCOPA, CHKOBBA, ESCOBA, BASRA, PASUR, PISTI, TABLANETTE, RONDA, CUARENTA, CIRULLA, PORRAZO }

/** Fishing games without builds: one card a turn takes cards off the table, and emptying it is a prize of its own. */
class SweepGame(s: GameSetup, private val kind: SweepKind) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val floor = mutableListOf<Card>()
    private val won = List(n) { mutableListOf<Card>() }
    /** Sweeps to be counted at the end, by Seat. */
    private val sweeps = IntArray(n)
    private var lastTaker = -1
    /** Pişti: the cards under the first upcard, which nobody sees until the Deal is counted. */
    private var buried = emptyList<Card>()
    /** The card the previous Player left on the table. */
    private var fresh: Card? = null
    private var chain = 0
    private var chained = emptyList<Card>()
    private val rondaRank = IntArray(n)
    private val fallen = mutableListOf<Pair<Int, Int>>()

    private val scopa = kind == SweepKind.SCOPA || kind == SweepKind.SCOPONE || kind == SweepKind.ACE_SCOPA || kind == SweepKind.CHKOBBA
    private val cirulla = kind == SweepKind.CIRULLA
    private val porrazo = kind == SweepKind.PORRAZO
    /** Cirulla: Seats that have shown their hand for its bonus. */
    private val knocked = BooleanArray(n)
    /** Porrazo: the best ronda of the present hands, paid once they have been played. */
    private var due: Pair<Int, Int>? = null
    private val latin = scopa || cirulla || kind == SweepKind.ESCOBA || kind == SweepKind.RONDA || kind == SweepKind.CUARENTA
    private val partners = n == 4 && (kind == SweepKind.SCOPONE || kind == SweepKind.CUARENTA || rule("partnersAtFour", true))
    override val teams = if (partners) listOf(listOf(0, 2), listOf(1, 3)) else null
    private val sides = teams ?: (0 until n).map { listOf(it) }
    private fun side(x: Int) = if (partners) x % 2 else x

    private val waveSize = when (kind) {
        SweepKind.SCOPONE -> if (rule("scientificScopone", false)) 10 else 9
        SweepKind.SCOPA, SweepKind.ACE_SCOPA, SweepKind.CHKOBBA, SweepKind.ESCOBA, SweepKind.RONDA, SweepKind.CIRULLA, SweepKind.PORRAZO -> 3
        SweepKind.CUARENTA -> 5
        SweepKind.TABLANETTE -> 6
        else -> 4
    }

    init {
        val k = if (kind == SweepKind.CUARENTA || kind == SweepKind.SCOPONE && waveSize == 10) 0 else 4
        lay(k)
        while (k > 0 && !allowed()) { stock += floor; floor.clear(); stock.shuffle(s.rng); lay(k) }
        if (kind == SweepKind.PISTI) buried = floor.dropLast(1)
        turn = nextSeat(dealer)
        wave()
        // Fifteen or thirty on the table at the start is the dealer's.
        if (kind == SweepKind.ESCOBA && floor.sumOf { it.rank }.let { it == 15 || it == 30 && sumPacks(floor, 15) { c -> listOf(c.rank) }.isNotEmpty() }) {
            sweeps[dealer] += floor.sumOf { it.rank } / 15
            won[dealer] += floor
            lastTaker = dealer
            log("dealtEscoba", SeatRef(dealer), sweeps[dealer])
            floor.clear()
        }
        if (cirulla) {
            // The wild Seven may stand for whatever completes fifteen or thirty.
            val sum = floor.filter { !matta(it) }.sumOf { it.rank }
            val gap = if (floor.any { matta(it) }) 1..10 else 0..0
            val k = if (30 - sum in gap) 2 else if (15 - sum in gap) 1 else 0
            if (k > 0) { sweeps[dealer] += k; won[dealer] += floor; lastTaker = dealer; log("dealtFifteen", SeatRef(dealer), k); floor.clear() }
        }
        if (porrazo && rule("tendidoEnabled", true)) {
            // The dealer lays the four cards out in the better direction; low cards standing at their own number and equal cards score.
            val r = floor.map { low(it) }
            val spots = maxOf(r.indices.sumOf { if (r[it] == it + 1) r[it] else 0 }, r.indices.sumOf { if (r[3 - it] == it + 1) r[3 - it] else 0 })
            val k = spots + floor.groupBy { it.rank }.values.sumOf { g -> when (g.size) { 1 -> 0; 2 -> strike(g[0]); else -> strike(g[0]) * 3 } }
            if (k > 0) { log("tendido", SeatRef(dealer), k); gain(dealer, k) }
        }
    }
    private fun matta(c: Card) = c.rank == 7 && c.suit == "CUPS"
    /** Porrazo: what a pair, a hit or a cleared table is worth by rank. */
    private fun strike(c: Card) = when (c.rank) { 13 -> 4; 12 -> 3; 11 -> 2; else -> 1 }
    private fun lay(k: Int) = repeat(k) { floor += stock.removeAt(stock.size - 1) }

    private fun allowed(): Boolean = when (kind) {
        SweepKind.SCOPA, SweepKind.SCOPONE, SweepKind.ACE_SCOPA, SweepKind.CHKOBBA -> floor.count { it.rank == 10 } < 3 && !(kind == SweepKind.ACE_SCOPA && floor.any { it.rank == 1 })
        SweepKind.CIRULLA -> floor.count { it.rank == 1 } < 2
        SweepKind.BASRA -> floor.none { it.rank == 11 || sevenOfDiamonds(it) }
        SweepKind.PASUR -> floor.none { it.rank == 11 } && floor.count { it.rank == 12 } < 3 && floor.count { it.rank == 13 } < 3
        SweepKind.PISTI -> floor.last().rank != 11
        SweepKind.RONDA -> floor.map { it.rank }.sorted().let { r -> r.distinct().size == 4 && r[3] - r[0] != 3 }
        else -> true
    }

    private fun wave() {
        // Porrazo with three Players leaves three cards over; they join the table before the last hands.
        if (porrazo && stock.size < 2 * waveSize * n && stock.size % (waveSize * n) != 0) { val k = stock.size % (waveSize * n); lay(k); log("cardsJoin", floor.takeLast(k)) }
        dealFrom(stock, minOf(waveSize, stock.size / n))
        knocked.fill(false)
        if (porrazo) {
            val calls = (1..n).map { (dealer + it) % n }.associateWith { x -> hands[x].groupBy { it.rank }.values.maxOf { g -> if (g.size == 3) strike(g[0]) * 3 else if (g.size == 2) strike(g[0]) else 0 } }
            for ((x, k) in calls) if (k > 0) log(if (hands[x].map { it.rank }.distinct().size == 1) "callsTringa" else "callsRonda", SeatRef(x))
            due = calls.maxBy { it.value }.takeIf { it.value > 0 }?.toPair()
        }
        fresh = null
        chain = 0
        rondaRank.fill(0)
        if (kind == SweepKind.RONDA) {
            // A triple beats any pair, then the higher rank; only the best call is paid.
            val calls = (0 until n).associateWith { x -> hands[x].groupBy { it.rank }.maxOf { (r, c) -> if (c.size == 3) 100 + r else if (c.size == 2) r else 0 } }
            for (x in 0 until n) if (calls.getValue(x) > 0) log(if (calls.getValue(x) > 100) "callsTringa" else "callsRonda", SeatRef(x))
            val top = calls.values.max()
            if (top > 0) {
                val k = calls.values.sumOf { v: Int -> if (v > 100) 5 else if (v > 0) 1 else 0 }
                val best = calls.filterValues { it == top }.keys.map { side(it) }.distinct()
                if (k / best.size > 0) for (t in best) gain(sides[t][0], k / best.size)
            }
        }
        if (kind == SweepKind.CUARENTA) for (i in 1..n) {
            val x = (dealer + i) % n
            val g = hands[x].groupBy { it.rank }.maxBy { it.value.size }
            if (g.value.size == 4 && !over) { log("dealtFour", SeatRef(x), g.value); champion = x; over = true }
            if (g.value.size == 3 && total(x) < 30) { rondaRank[x] = g.key; log("callsRonda", SeatRef(x)); gain(x, 4) }
        }
    }

    private fun total(x: Int) = s.scores[x] + points[x]
    /** Points pegged as they happen; reaching the target ends the Match there and then. */
    private fun gain(x: Int, k: Int) {
        for (y in sides[side(x)]) points[y] += k
        val goal = target ?: return
        if ((kind == SweepKind.RONDA || kind == SweepKind.CUARENTA || porrazo) && !over && total(x) >= goal) { champion = x; over = true }
    }

    // ---- Captures ----

    private fun sevenOfDiamonds(c: Card) = c.rank == 7 && c.suit == "DIAMONDS"
    private fun values(c: Card): List<Int> = when {
        latin -> if (kind == SweepKind.CUARENTA && c.rank > 7) emptyList() else listOf(c.rank)
        kind == SweepKind.TABLANETTE -> if (c.rank == 14) listOf(1, 11) else if (c.rank > 10) listOf(c.rank + 1) else listOf(c.rank)
        c.rank == 14 -> listOf(1)
        c.rank > 10 -> emptyList()
        else -> listOf(c.rank)
    }

    /** Every set of table cards [c] may take. */
    private fun grabs(c: Card): List<List<Card>> {
        if (floor.isEmpty()) return emptyList()
        val same = floor.filter { it.rank == c.rank }
        return when (kind) {
            SweepKind.PISTI -> if (c.rank == 11 || floor.last().rank == c.rank) listOf(floor.toList()) else emptyList()
            SweepKind.ESCOBA -> sumGroups(floor, 15 - c.rank) { values(it) }
            SweepKind.ACE_SCOPA, SweepKind.SCOPA, SweepKind.SCOPONE, SweepKind.CHKOBBA -> when {
                kind == SweepKind.ACE_SCOPA && c.rank == 1 -> listOf(if (same.isNotEmpty() && rule("aceTakesAce", true)) same.take(1) else floor.toList())
                // An equal card has to be taken before any sum.
                same.isNotEmpty() -> same.map { listOf(it) }
                else -> sumGroups(floor, c.rank) { values(it) }
            }
            SweepKind.CIRULLA -> (if (c.rank == 1 && same.isEmpty()) listOf(floor.toList()) else emptyList()) + same.map { listOf(it) } + sumGroups(floor, c.rank) { values(it) } + sumGroups(floor, 15 - c.rank) { values(it) }
            SweepKind.PORRAZO -> if (chainable(c)) listOf(run(c)) else same.take(1).map { listOf(it) + run(c) }
            SweepKind.BASRA -> when {
                c.rank == 11 || sevenOfDiamonds(c) -> listOf(floor.toList())
                c.rank in 12..13 -> listOf(same).filter { it.isNotEmpty() }
                else -> sumPacks(floor - same.toSet(), low(c)) { values(it) }.map { same + it.flatten() }.ifEmpty { listOf(same).filter { it.isNotEmpty() } }
            }
            SweepKind.PASUR -> when (c.rank) {
                11 -> listOf(floor.filter { it.rank !in 12..13 }).filter { it.isNotEmpty() }
                12, 13 -> same.map { listOf(it) }
                else -> sumGroups(floor, 11 - low(c)) { values(it) }
            }
            SweepKind.TABLANETTE -> values(c).flatMap { v -> sumPacks(floor, v) { values(it) }.map { it.flatten() } }
            SweepKind.RONDA -> if (chainable(c)) listOf(run(c)) else same.take(1).map { listOf(it) + run(c) }
            SweepKind.CUARENTA -> (same.map { listOf(it) } + (if (c.rank <= 7) sumGroups(floor - same.toSet(), c.rank) { values(it) }.filter { it.size > 1 } else emptyList())).map { it + run(c) }
        }.distinctBy { g -> g.map { it.id }.toSet() }
    }
    /** Cards standing in unbroken order above [c]. */
    private fun run(c: Card): List<Card> = generateSequence(c.rank + 1) { it + 1 }.take(12).map { r -> floor.firstOrNull { it.rank == if (porrazo && r > 14) r - 13 else r } }.takeWhile { it != null }.map { it!! }.toList()
    /** Ronda with three or more: a third or fourth equal card snatches what was just taken. */
    private fun chainable(c: Card) = (porrazo || kind == SweepKind.RONDA && n > 2) && chain in 1..2 && chained.last().rank == c.rank

    /** Taking is voluntary in some of the games. */
    private val optional = kind == SweepKind.PASUR || kind == SweepKind.TABLANETTE || kind == SweepKind.CUARENTA

    override fun options(seat: Int): List<Opt> = hands[seat].flatMap { c ->
        val g = if (chainable(c)) listOf(run(c)) else grabs(c)
        g.map { t -> Opt("GRAB:${c.id}:" + t.map { it.id }.sorted().joinToString("+"), if (t.isEmpty()) Msg("snatchCapture") else if (kind == SweepKind.PISTI) Msg("takePile", t.size) else Msg("captureCards", t), listOf(c), button = false) } +
            if (g.isEmpty() || optional || porrazo && inPlace(c) > 0) listOf(Opt("TRAIL:${c.id}", Msg("trailCard", c), listOf(c), button = false)) else emptyList()
    } + if (cirulla && !knocked[seat] && bonus(seat) > 0) listOf(Opt("KNOCK", Msg("knockBonus", bonus(seat)), strong = true)) else emptyList()

    /** Porrazo: an Ace to Four laid down as the first to fourth card on the table scores its own number. */
    private fun inPlace(c: Card) = if (low(c) <= 4 && floor.size + 1 == low(c)) low(c) else 0
    /** Cirulla: sweeps for three equal cards, or for three cards that make nine at most. */
    private fun bonus(x: Int): Int {
        val h = hands[x]
        if (h.size != 3 || !rule("handBonuses", true)) return 0
        val real = h.filter { !matta(it) }
        return if (real.map { it.rank }.distinct().size == 1) 10 else if (real.sumOf { it.rank } + (3 - real.size) <= 9) 3 else 0
    }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "KNOCK") { val k = bonus(seat); knocked[seat] = true; sweeps[seat] += k; log("knocksFor", SeatRef(seat), k, hands[seat].toList()); return }
        val c = opt.cards.single()
        val lastPlay = stock.size < n && hands.sumOf { it.size } == 1
        take(seat, opt.cards)
        val prior = fresh
        fresh = null
        if (opt.id.startsWith("GRAB")) {
            val ids = opt.id.substringAfterLast(':').split("+").mapNotNull { it.toIntOrNull() }.toSet()
            val got = floor.filter { it.id in ids }
            val before = floor.toList()
            floor.removeAll(got)
            if (chainable(c)) {
                // The points for the shorter chain pass on along with the cards.
                val r = lastTaker
                won[r].removeAll(chained)
                gain(r, if (porrazo) -strike(c) * (if (chain == 1) 1 else 3) else if (chain == 1) -1 else -5)
                chain++
                chained = chained + got + c
                won[seat] += chained
                if (porrazo) {
                    if (chain == 3) { log("sanBenito", SeatRef(seat)); champion = seat; over = true; return }
                    log("snatches", SeatRef(seat), SeatRef(r), strike(c) * 3)
                    gain(seat, strike(c) * 3)
                } else {
                log("snatches", SeatRef(seat), SeatRef(r), if (chain == 2) 5 else 10)
                gain(seat, if (chain == 2) 5 else 10)
                }
            } else {
                val caught = prior != null && prior in got && prior.rank == c.rank
                chain = if (caught && (porrazo || kind == SweepKind.RONDA)) 1 else 0
                chained = got + c
                won[seat] += got + c
                if (kind == SweepKind.PISTI) log("takesPileWith", SeatRef(seat), c, got.size) else log("captures", SeatRef(seat), c, got)
                if (caught && kind == SweepKind.RONDA) { log("caida", SeatRef(seat), 1); gain(seat, 1) }
                if (caught && porrazo) { log("porrazo", SeatRef(seat), strike(c)); gain(seat, strike(c)) }
                if (caught && kind == SweepKind.CUARENTA) {
                    log("caida", SeatRef(seat), 2)
                    gain(seat, 2)
                    val r = (seat - 1 + n) % n
                    if (rondaRank[r] == c.rank && rule("fallenRonda", true)) fallen += seat to r
                }
            }
            lastTaker = seat
            if (over) return
            if (floor.isEmpty()) cleared(seat, c, before, lastPlay)
            if (over) return
        } else {
            floor += c
            fresh = c
            chain = 0
            log("trails", SeatRef(seat), c)
            if (porrazo && low(c) == floor.size && low(c) <= 4) { log("inPlace", SeatRef(seat), low(c)); gain(seat, low(c)); if (over) return }
        }
        turn = nextSeat(seat)
        if (hands.any { it.isNotEmpty() }) return
        due?.let { (x, k) -> due = null; log("rondaPaid", SeatRef(x), k); gain(x, k) }
        if (over) return
        if (stock.size >= n) wave() else finish()
    }

    private fun cleared(x: Int, c: Card, before: List<Card>, lastPlay: Boolean) {
        when (kind) {
            SweepKind.RONDA -> if (!lastPlay) { log("missa", SeatRef(x), 1); gain(x, 1) }
            SweepKind.PORRAZO -> if (!lastPlay) { log("limpia", SeatRef(x), strike(c)); gain(x, strike(c)) }
            SweepKind.CUARENTA -> if (total(x) < 38) { log("limpia", SeatRef(x), 2); gain(x, 2) }
            SweepKind.PISTI -> if (before.size == 1 && before[0].rank == c.rank) {
                val k = if (c.rank == 11) 2 else 1
                sweeps[x] += k
                log("pisti", SeatRef(x), 10 * k)
            }
            SweepKind.BASRA -> {
                val good = if (c.rank == 11) before.size == 1 && before[0].rank == 11 && rule("jackBasra", false)
                    else if (sevenOfDiamonds(c)) before.all { it.rank !in 11..13 } && before.sumOf { low(it) } <= 10 else true
                if (good && !lastPlay) { sweeps[x] += if (c.rank == 11) 2 else 1; log("basra", SeatRef(x)) }
            }
            SweepKind.PASUR -> if (c.rank != 11 && stock.size >= n && s.scores[x] < 50) {
                val rival = sides.flatMap { it }.firstOrNull { side(it) != side(x) && sweeps[it] > 0 }
                if (rival != null) { sweeps[rival]--; log("cancelsSur", SeatRef(x), SeatRef(rival)) } else { sweeps[x]++; log("scoresSur", SeatRef(x)) }
            }
            SweepKind.ACE_SCOPA -> if (!lastPlay && (c.rank != 1 || before.size == 1 && before[0].rank == 1 || rule("aceScopaCounts", false))) { sweeps[x]++; log("sweeps", SeatRef(x)) }
            else -> if (!lastPlay || kind == SweepKind.ESCOBA) { sweeps[x]++; log("sweeps", SeatRef(x)) }
        }
    }

    // ---- Scoring ----

    private fun pile(t: Int) = sides[t].flatMap { won[it] }
    /** Gives [k] to the one side with the most, if any. */
    private fun most(k: Int, key: String, count: (List<Card>) -> Int): Boolean {
        val c = sides.indices.map { count(pile(it)) }
        val t = c.indices.filter { c[it] == c.max() }
        if (t.size != 1 || c.max() == 0) return false
        award(t[0], k, key)
        return true
    }
    private fun award(t: Int, k: Int, key: String) { for (x in sides[t]) points[x] += k; log(key, sides[t].map { SeatRef(it) }, k) }

    /** Primiera: the best card of each suit, sevens first. Every suit is needed to compete. */
    private fun primiera(cards: List<Card>): Int {
        val by = cards.groupBy { it.suit }
        return if (by.size < 4) 0 else by.values.sumOf { g -> g.maxOf { when (it.rank) { 7 -> 21; 6 -> 18; 1 -> 16; 5 -> 15; 4 -> 14; 3 -> 13; 2 -> 12; else -> 10 } } }
    }

    private fun finish() {
        if (floor.isNotEmpty() && kind != SweepKind.CUARENTA) {
            val x = if (kind == SweepKind.TABLANETTE) dealer else if (lastTaker >= 0) lastTaker else dealer
            won[x] += floor
            log("takesRest", SeatRef(x), floor.size)
            floor.clear()
        }
        over = true
        when (kind) {
            SweepKind.SCOPA, SweepKind.SCOPONE, SweepKind.ACE_SCOPA, SweepKind.CHKOBBA, SweepKind.ESCOBA, SweepKind.CIRULLA -> {
                most(1, "mostCards") { it.size }
                most(1, "mostCoins") { p -> p.count { it.suit == "COINS" } }
                for (t in sides.indices) if (pile(t).any { it.rank == 7 && it.suit == "COINS" }) award(t, 1, "sevenOfCoins")
                when (kind) {
                    SweepKind.ESCOBA -> most(1, "mostSevens") { p -> p.count { it.rank == 7 } }
                    // Equal sevens are decided by the sixes.
                    SweepKind.CHKOBBA -> most(1, "mostSevens") { p -> p.count { it.rank == 7 } * 10 + p.count { it.rank == 6 } }
                    else -> most(1, "primiera") { primiera(it) }
                }
                if (scopa && rule("napola", false)) for (t in sides.indices) {
                    val r = pile(t).filter { it.suit == "COINS" }.map { it.rank }.toSet()
                    val k = generateSequence(1) { it + 1 }.takeWhile { it in r }.count()
                    if (k >= 3) award(t, k, "napola")
                }
                if (cirulla) for (t in sides.indices) {
                    val r = pile(t).filter { it.suit == "COINS" }.map { it.rank }.toSet()
                    val small = (1..6).takeWhile { it in r }.size
                    if (small >= 3) award(t, small, "piccola")
                    if ((8..10).all { it in r }) award(t, 5, "grande")
                    if (r.size == 10) { log("allCoins", sides[t].map { SeatRef(it) }); champion = sides[t][0] }
                }
                for (t in sides.indices) sides[t].sumOf { sweeps[it] }.let { if (it > 0) award(t, it, "sweepPoints") }
            }
            SweepKind.BASRA, SweepKind.PISTI, SweepKind.PASUR, SweepKind.TABLANETTE -> {
                for (t in sides.indices) {
                    val k = pile(t).sumOf { cardPoints(it) }
                    if (k > 0) award(t, k, "cardPointsWon")
                    val sw = sides[t].sumOf { sweeps[it] } * when (kind) { SweepKind.PASUR -> 5; SweepKind.TABLANETTE -> 1; else -> 10 }
                    if (sw > 0) award(t, sw, "sweepPoints")
                }
                when (kind) {
                    SweepKind.BASRA -> { val pot = 30 + (s.carry.toIntOrNull() ?: 0); if (!most(pot, "mostCards") { it.size }) carried = pot }
                    SweepKind.PASUR -> {
                        val clubs = sides.indices.map { t -> pile(t).count { it.suit == "CLUBS" } }
                        val top = clubs.indices.filter { clubs[it] == clubs.max() }
                        // Two of three Players level on clubs leave the points to the third.
                        val w = if (top.size == 1) top[0] else if (sides.size == 3 && top.size == 2) (clubs.indices - top.toSet()).single() else -1
                        if (w >= 0) award(w, 7, "mostClubs")
                    }
                    else -> most(3, "mostCards") { it.size }
                }
            }
            SweepKind.RONDA -> { val par = if (sides.size == 2) 20 else if (n == 3) 13 else 10; for (t in sides.indices) { val k = pile(t).size - par; if (k > 0) award(t, k, "cardsOver") } }
            SweepKind.PORRAZO -> {
                // The biggest pile scores what it has over the next one, or over an equal share.
                val c = sides.indices.map { pile(it).size }.sortedDescending()
                val par = if (rule("cardsOverShare", false)) 52 / sides.size else c[1]
                val k = c[0] - par
                if (k > 0 && c[0] > c[1]) award(sides.indices.first { pile(it).size == c[0] }, k, "cardsOver")
            }
            SweepKind.CUARENTA -> {
                for ((x, r) in fallen) if (total(x) < 30 && total(r) < 30) award(side(x), 10, "fallenRonda")
                val c = sides.indices.map { pile(it).size }
                val top = c.max()
                // Level piles belong to the side that did not deal.
                val w = c.indices.filter { c[it] == top }.let { t -> t.firstOrNull { dealer !in sides[it] } ?: t[0] }
                if (top < 20) award(w, 2, "mostCards") else { award(w, 6 + (top - 19) / 2 * 2, "mostCards") }
            }
        }
        val goal = target ?: return
        if (kind == SweepKind.RONDA || kind == SweepKind.CUARENTA || porrazo) (0 until n).filter { total(it) >= goal }.maxByOrNull { total(it) }?.let { champion = it }
    }
    private var carried = 0
    override fun carryOut() = if (kind == SweepKind.BASRA) "$carried" else ""

    private fun cardPoints(c: Card): Int = when (kind) {
        SweepKind.TABLANETTE -> if (c.rank == 10 && c.suit == "DIAMONDS") 2 else if (c.rank >= 10 || c.rank == 2 && c.suit == "CLUBS") 1 else 0
        SweepKind.BASRA, SweepKind.PASUR, SweepKind.PISTI -> if (c.rank == 10 && c.suit == "DIAMONDS") 3 else if (c.rank == 2 && c.suit == "CLUBS") 2 else if (c.rank == 14 || c.rank == 11) 1 else 0
        else -> 0
    }

    override fun table(viewer: Int) = if (kind == SweepKind.PISTI) floor.takeLast(1) else floor.toList()
    override fun status(viewer: Int) = if (kind == SweepKind.PISTI) Msg("pileStatus", SeatRef(turn), floor.size) else Msg("stockStatus", SeatRef(turn), stock.size)
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, if (knocked[x]) hands[x].toList() else emptyList(), if (sweeps[x] > 0) Msg("wonSweepsNote", won[x].size, sweeps[x]) else Msg("wonNote", won[x].size)) }
    override fun reveal(seat: Int) = won[seat] to Msg("wonNote", won[seat].size)

    private fun worth(c: Card): Double = when {
        latin -> 0.3 + (if (c.suit == "COINS" && kind != SweepKind.RONDA && kind != SweepKind.CUARENTA) 0.3 else 0.0) + (if (c.rank == 7 && kind != SweepKind.RONDA && kind != SweepKind.CUARENTA) 0.6 + (if (c.suit == "COINS") 1.5 else 0.0) else 0.0)
        else -> 0.3 + cardPoints(c) + if (kind == SweepKind.PASUR && c.suit == "CLUBS") 0.9 else 0.0
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "KNOCK") return 50.0
        val c = opt.cards[0]
        if (opt.id.startsWith("GRAB")) {
            val ids = opt.id.substringAfterLast(':').split("+").mapNotNull { it.toIntOrNull() }.toSet()
            val got = floor.filter { it.id in ids }
            val sweep = if (got.size == floor.size) (if (kind == SweepKind.PASUR) 5.0 else if (kind == SweepKind.BASRA && c.rank != 11 || kind == SweepKind.PISTI && got.size == 1) 10.0 else 2.0) else 0.0
            val jack = if (c.rank == 11 && !latin && !porrazo && kind != SweepKind.TABLANETTE) 1.5 else 0.0
            val left = floor - got.toSet()
            return worth(c) + got.sumOf { if (it in buried) 0.5 else worth(it) } + sweep - jack + (if (fresh != null && fresh in got && fresh!!.rank == c.rank) 2.0 else 0.0) + (if (chainable(c)) 5.0 else 0.0) - exposed(left)
        }
        val power = if (!latin && !porrazo && c.rank == 11 && kind != SweepKind.TABLANETTE) 3.0 else 0.0
        // A rank already seen is safer to leave out.
        val seen = won.sumOf { p -> p.count { it.rank == c.rank && it !in buried } } + hands[seat].count { it.rank == c.rank } - 1
        return -worth(c) - power - exposed(floor + c) + seen * 0.25 + if (porrazo) inPlace(c) * 1.5 else 0.0
    }
    /** How badly [left] on the table invites the next Player to sweep it. */
    private fun exposed(left: List<Card>): Double {
        if (left.isEmpty() || kind == SweepKind.PISTI) return 0.0
        val sum = left.sumOf { c -> values(c).firstOrNull() ?: 20 }
        val reach = when (kind) { SweepKind.ESCOBA -> sum in 5..14; SweepKind.PASUR -> sum in 1..10; SweepKind.TABLANETTE -> sum <= 14; SweepKind.RONDA, SweepKind.CUARENTA, SweepKind.PORRAZO -> left.size == 1; SweepKind.CIRULLA -> sum in 1..14; else -> sum <= 10 }
        return if (reach) 0.8 else 0.0
    }
}

/**
 * Zwicker: Aces and court cards count low or high, Jokers count 15 and up, and a pile can be built up or down as
 * long as its builder holds the card that takes it.
 */
class ZwickerGame(s: GameSetup) : TableGame(s) {
    /** One thing on the table: a loose card, or a pile with one agreed value. */
    private class Pile(val cards: List<Card>, val value: Int, val owner: Int)

    private val six = n > 4
    private val steps = if (six) listOf(15, 17, 20, 22, 25, 30) else listOf(15, 20, 25)
    private val stock: MutableList<Card>
    private val piles = mutableListOf<Pile>()
    private val won = List(n) { mutableListOf<Card>() }
    private val zwicks = IntArray(n)
    private var lastTaker = -1
    private val partners = n == 4 && rule("partnersAtFour", true)
    override val teams = if (partners) listOf(listOf(0, 2), listOf(1, 3)) else null

    init {
        val jokers = s.deck.filter { it.suit == "JOKER" }.sortedBy { it.id }
        val named = steps.mapIndexed { i, v -> jokers[i].copy(displayName = "Joker $v", attributes = jokers[i].attributes + ("value" to "$v")) }.associateBy { it.id }
        stock = s.deck.filter { it.suit != "JOKER" && it.copyIndex == 0 || it.id in named }.map { named[it.id] ?: it }.toMutableList()
        // The table takes what does not deal out evenly.
        val k = when (n) { 2, 4 -> 3; 3 -> 4; 5 -> 8; else -> 10 }
        repeat(k) { stock.removeAt(stock.size - 1).let { piles += Pile(listOf(it), 0, -1) } }
        wave()
        turn = nextSeat(dealer)
    }
    private fun wave() { val each = stock.size / n; dealFrom(stock, if (each < 8) (if (each in 6..7) (each + 1) / 2 else each) else 4) }

    private fun values(c: Card): List<Int> = when {
        c.suit == "JOKER" -> listOf(c.attributes.getValue("value").toInt())
        c.rank == 14 -> listOf(1, 11)
        c.rank > 10 -> listOf(c.rank - 9, c.rank + 1)
        else -> listOf(c.rank)
    }
    private fun values(p: Pile) = if (p.value > 0) listOf(p.value) else values(p.cards[0])
    private fun friends(a: Int, b: Int) = a == b || partners && a >= 0 && b >= 0 && a % 2 == b % 2

    /** Every pile [x] owns still needs its card in [rest]. */
    private fun safe(x: Int, rest: List<Card>, left: List<Pile>) = left.none { p -> p.owner == x && rest.none { p.value in values(it) } }

    override fun options(seat: Int): List<Opt> = buildList {
        for (c in hands[seat]) {
            val rest = hands[seat] - c
            val seen = HashSet<Set<Int>>()
            for (v in values(c)) for (p in sumPacks(piles, v) { values(it) }) {
                val got = p.flatten()
                val at = got.map { piles.indexOf(it) }.sorted()
                if (seen.add(at.toSet()) && safe(seat, rest, piles - got.toSet())) add(Opt("GRAB:${c.id}:${at.joinToString("+")}", Msg("captureCards", got.flatMap { it.cards }), listOf(c), button = false))
            }
            if (rule("buildingEnabled", true)) piles.forEachIndexed { i, p ->
                val sums = values(p).flatMap { a -> values(c).flatMap { b -> listOf(a + b, a - b, b - a) } }.filter { it > 0 }.distinct()
                for (w in sums) if (rest.any { w in values(it) } && safe(seat, rest, piles - p)) add(Opt("BUILD:${c.id}:$i:$w", Msg("buildTotal", w, p.cards + c), listOf(c), button = false))
            }
            if (safe(seat, rest, piles)) add(Opt("TRAIL:${c.id}", Msg("trailCard", c), listOf(c), button = false))
        }
        if (isEmpty()) hands[seat].forEach { add(Opt("TRAIL:${it.id}", Msg("trailCard", it), listOf(it), button = false)) }
    }

    override fun apply(seat: Int, opt: Opt) {
        val c = opt.cards.single()
        val p = opt.id.split(":")
        take(seat, opt.cards)
        when (p[0]) {
            "GRAB" -> {
                val got = p[2].split("+").map { piles[it.toInt()] }
                piles.removeAll(got)
                won[seat] += got.flatMap { it.cards } + c
                lastTaker = seat
                log("captures", SeatRef(seat), c, got.flatMap { it.cards })
                if (piles.isEmpty()) { zwicks[seat]++; log("zwick", SeatRef(seat)) }
            }
            "BUILD" -> { val i = p[2].toInt(); piles[i] = Pile(piles[i].cards + c, p[3].toInt(), seat); log("buildsTotal", SeatRef(seat), p[3].toInt()) }
            else -> { piles += Pile(listOf(c), 0, -1); log("trails", SeatRef(seat), c) }
        }
        turn = nextSeat(seat)
        if (hands.any { it.isNotEmpty() }) return
        if (stock.size >= n) return wave()
        val x = if (lastTaker >= 0) lastTaker else dealer
        won[x] += piles.flatMap { it.cards }
        piles.clear()
        val sides = teams ?: (0 until n).map { listOf(it) }
        val size = sides.map { t -> t.sumOf { won[it].size } }
        for ((i, t) in sides.withIndex()) {
            val k = t.sumOf { y -> won[y].sumOf { cardPoints(it) } + zwicks[y] } + if (size[i] == size.max() && size.count { it == size.max() } == 1) 3 else 0
            for (y in t) points[y] = k
            log("sideScores", t.map { SeatRef(it) }, k)
        }
        over = true
    }

    private fun cardPoints(c: Card): Int = when {
        c.suit == "JOKER" -> values(c)[0].let { v -> if (six) v - 10 else when (v) { 15 -> 5; 20 -> 6; else -> 7 } }
        c.rank == 14 -> 1
        c.rank == 10 -> if (c.suit == "DIAMONDS") 3 else if (c.suit == "SPADES") 1 else 0
        c.rank == 2 && c.suit == "SPADES" -> 1
        else -> 0
    }

    override fun table(viewer: Int) = piles.flatMap { it.cards }
    override fun piles(viewer: Int) = piles.filter { it.cards.size > 1 }.map { CardPile(it.cards, if (it.value > 0) Msg("pileBuild", it.value, SeatRef(it.owner)) else null) }
    override fun status(viewer: Int): Msg = piles.filter { it.value > 0 }.let { b -> if (b.isEmpty()) Msg("stockStatus", SeatRef(turn), stock.size) else Msg("buildStatus", SeatRef(turn), b.map { Msg("buildNote", it.value, it.cards, SeatRef(it.owner)) }) }
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, emptyList(), if (zwicks[x] > 0) Msg("wonSweepsNote", won[x].size, zwicks[x]) else Msg("wonNote", won[x].size)) }
    override fun reveal(seat: Int) = won[seat] to Msg("wonNote", won[seat].size)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        val c = opt.cards[0]
        fun worth(x: Card) = 0.3 + cardPoints(x)
        return when (p[0]) {
            "GRAB" -> p[2].split("+").map { piles[it.toInt()] }.let { g -> g.sumOf { q -> q.cards.sumOf { worth(it) } } + worth(c) * 0.4 + (if (g.size == piles.size) 2.0 else 0.0) }
            "BUILD" -> { val q = piles[p[2].toInt()]; val key = hands[seat].first { it != c && p[3].toInt() in values(it) }; (if (friends(q.owner, seat)) 0.0 else 0.8) + (q.cards.sumOf { worth(it) } + worth(c)) * 0.55 - (if (key.suit == "JOKER") 0.0 else 0.4) }
            else -> -worth(c)
        }
    }
}

/**
 * Seep: houses worth nine to thirteen, claimed by a bid before the table is even seen, cemented against raids and
 * fought over for the Spades. A sweep is worth fifty.
 */
class SeepGame(s: GameSetup) : TableGame(s) {
    private class House(val cards: MutableList<Card>, val value: Int, var cemented: Boolean, val owners: MutableSet<Int>)

    private val stock = s.deck.toMutableList()
    private val loose = mutableListOf<Card>()
    private val houses = mutableListOf<House>()
    private val won = List(n) { mutableListOf<Card>() }
    private val sweeps = IntArray(n)
    private var lastTaker = -1
    private var bid = 0
    private var opened = false
    private val partners = n == 4 && rule("partnersAtFour", true)
    override val teams = if (partners) listOf(listOf(0, 2), listOf(1, 3)) else null
    private fun friends(a: Int, b: Int) = a == b || partners && a % 2 == b % 2

    init {
        turn = nextSeat(dealer)
        while (true) {
            repeat(4) { hands[turn] += stock.removeAt(stock.size - 1) }
            if (hands[turn].any { low(it) >= 9 }) break
            // Nothing to bid on: the hand is shown and dealt again.
            log("cannotBid", SeatRef(turn))
            stock += hands[turn]
            hands[turn].clear()
            stock.shuffle(s.rng)
        }
        repeat(4) { loose += stock.removeAt(stock.size - 1) }
    }

    override val phase get() = if (bid == 0) GamePhase.BIDDING else GamePhase.PLAYING
    private fun v(c: Card) = low(c)
    private fun holds(rest: List<Card>, w: Int) = rest.any { v(it) == w }

    /** Whoever owns a house needs a card in [rest] to take it with. */
    private fun safe(x: Int, rest: List<Card>, gone: House? = null) = houses.none { it !== gone && x in it.owners && !holds(rest, it.value) }

    private fun ids(c: List<Card>) = c.map { it.id }.sorted().joinToString("+")

    override fun options(seat: Int): List<Opt> {
        if (bid == 0) return hands[seat].map { v(it) }.filter { it >= 9 }.distinct().sorted().map { Opt("BID:$it", Msg("bidHouse", RankRef(it)), strong = true) }
        val out = mutableListOf<Opt>()
        for (c in hands[seat]) {
            val rest = hands[seat] - c
            val w = v(c)
            val house = houses.firstOrNull { it.value == w }
            val same = loose.filter { v(it) == w }
            val packs = sumPacks(loose - same.toSet(), w) { listOf(v(it)) }.map { same + it.flatten() }.ifEmpty { if (same.isNotEmpty() || house != null) listOf(same) else emptyList() }
            if (opened || w == bid) for (g in packs) if (safe(seat, rest, house)) out += Opt("GRAB:${c.id}:${ids(g)}", Msg("captureCards", (house?.cards ?: emptyList()) + g), listOf(c), button = false)
            // Making a house, or adding to the one of that value.
            for (t in 9..13) if (opened || t == bid) {
                val h = houses.firstOrNull { it.value == t }
                if (!holds(rest, t) && (h == null || h.owners.none { it != seat && friends(it, seat) })) continue
                val with = if (t == w) listOf(emptyList<Card>()) else if (t > w) sumGroups(loose, t - w) { listOf(v(it)) } else emptyList()
                for (g in with.take(8)) {
                    val more = sumPacks(loose - g.toSet(), t) { listOf(v(it)) }.maxByOrNull { p -> p.sumOf { it.size } }?.flatten() ?: emptyList()
                    if (t == w && h == null && more.isEmpty()) continue
                    if (safe(seat, rest)) out += Opt("HOUSE:${c.id}:$t:${ids(g)}:${ids(more)}", if (h == null) Msg("buildTotal", t, listOf(c) + g + more) else Msg("addToBuild", t), listOf(c), button = false)
                }
                // Raising somebody else's uncemented house.
                val b = houses.firstOrNull { it.value == t - w && !it.cemented && seat !in it.owners }
                if (b != null && holds(rest, t) && safe(seat, rest)) out += Opt("RAISE:${c.id}:$t:${b.value}", Msg("raiseBuild", b.value, t), listOf(c), button = false)
            }
            if (packs.isEmpty() && safe(seat, rest) && opened) out += Opt("TRAIL:${c.id}", Msg("throwLoose", c), listOf(c), button = false)
        }
        if (!opened && out.isEmpty()) hands[seat].filter { v(it) == bid }.forEach { out += Opt("TRAIL:${it.id}", Msg("throwLoose", it), listOf(it), button = false) }
        // An owner always holds the taking card, so only odd leftovers can bring a Seat here.
        if (out.isEmpty()) hands[seat].forEach { out += Opt("TRAIL:${it.id}", Msg("throwLoose", it), listOf(it), button = false) }
        return out
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        if (p[0] == "BID") { bid = p[1].toInt(); log("bidsHouse", SeatRef(seat), RankRef(bid)); return }
        val c = opt.cards.single()
        val lastPlay = stock.isEmpty() && hands.sumOf { it.size } == 1
        take(seat, opt.cards)
        fun pick(t: String) = t.split("+").mapNotNull { it.toIntOrNull() }.map { id -> loose.first { it.id == id } }.also { loose.removeAll(it) }
        when (p[0]) {
            "GRAB" -> {
                val got = pick(p[2]).toMutableList()
                houses.firstOrNull { it.value == v(c) }?.let { got += it.cards; houses.remove(it) }
                won[seat] += got + c
                lastTaker = seat
                log("captures", SeatRef(seat), c, got)
                if (loose.isEmpty() && houses.isEmpty() && !lastPlay) {
                    val k = if (opened) rule("sweepPoints", 50) else rule("sweepPoints", 50) / 2
                    sweeps[seat] += k
                    log("sweepWorth", SeatRef(seat), k)
                }
            }
            "HOUSE" -> {
                val g = pick(p[3])
                val more = pick(p[4])
                grow(seat, p[2].toInt(), g + more + c, more.isNotEmpty())
            }
            "RAISE" -> {
                val b = houses.first { it.value == p[3].toInt() }
                houses.remove(b)
                val t = p[2].toInt()
                val more = sumPacks(loose, t) { listOf(v(it)) }.maxByOrNull { q -> q.sumOf { it.size } }?.flatten() ?: emptyList()
                loose.removeAll(more)
                grow(seat, t, b.cards + more + c, more.isNotEmpty())
            }
            else -> { loose += c; log("trails", SeatRef(seat), c) }
        }
        if (!opened) {
            opened = true
            deal(seat)
        }
        turn = nextSeat(seat)
        if (hands.any { it.isNotEmpty() }) return
        if (stock.isNotEmpty()) { deal(-1); return }
        if (lastTaker < 0) lastTaker = dealer
        won[lastTaker] += loose + houses.flatMap { it.cards }
        loose.clear()
        houses.clear()
        settle()
    }

    /** Twelve cards each, sixteen when three play; whoever bid already holds four. */
    private fun deal(bidder: Int) {
        val each = if (n == 3) 16 else 12
        for (i in 1..n) { val x = (dealer + i) % n; repeat(if (x == bidder) each - 4 else each) { if (stock.isNotEmpty()) hands[x] += stock.removeAt(stock.size - 1) } }
    }

    private fun grow(x: Int, w: Int, cards: List<Card>, double: Boolean) {
        val h = houses.firstOrNull { it.value == w }
        val own = holds(hands[x], w)
        if (h == null) { houses += House(cards.toMutableList(), w, double, mutableSetOf(x)); log("buildsHouse", SeatRef(x), RankRef(w)) } else {
            h.cards += cards
            h.cemented = true
            if (own && h.owners.none { it != x && friends(it, x) }) h.owners += x
            log("cementsHouse", SeatRef(x), RankRef(w))
        }
    }

    private fun cardPoints(c: Card) = if (c.suit == "SPADES") v(c) else if (c.rank == 14) 1 else if (c.rank == 10 && c.suit == "DIAMONDS") 6 else 0

    private fun settle() {
        over = true
        val sides = teams ?: (0 until n).map { listOf(it) }
        val cards = sides.map { t -> t.sumOf { x -> won[x].sumOf { cardPoints(it) } } }
        for ((i, t) in sides.withIndex()) {
            val k = cards[i] + t.sumOf { sweeps[it] }
            for (x in t) points[x] = k
            log("sideScores", t.map { SeatRef(it) }, k)
        }
        // Fewer than nine points loses the game outright; otherwise a lead of a hundred wins it.
        if (sides.size == 2) cards.indexOfFirst { it < 9 }.takeIf { it >= 0 }?.let { log("underNine", sides[it].map { x -> SeatRef(x) }); champion = sides[1 - it][0]; return }
        val lead = rule("winningLead", 100)
        val total = (0 until n).map { s.scores[it] + points[it] }
        val best = total.indices.maxBy { total[it] }
        val next = total.indices.filter { !friends(it, best) }.maxOf { total[it] }
        if (lead > 0 && total[best] - next >= lead) champion = best
    }

    override val target: Int? get() = null
    /** Only the bid is known until it is made; the table cards still lie face down. */
    override fun table(viewer: Int) = if (bid == 0) loose.mapIndexed { i, c -> faceDown(i, c) } else loose + houses.flatMap { it.cards }
    override fun piles(viewer: Int) = houses.map { CardPile(it.cards, Msg("pileBuild", RankRef(it.value), it.owners.map { x -> SeatRef(x) })) }
    override fun status(viewer: Int): Msg = if (bid == 0) Msg("houseBidStatus", SeatRef(turn)) else if (houses.isEmpty()) Msg("turnOf", SeatRef(turn)) else
        Msg("buildStatus", SeatRef(turn), houses.map { Msg(if (it.cemented) "cementedNote" else "buildNote", RankRef(it.value), it.cards, it.owners.map { x -> SeatRef(x) }) })
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, emptyList(), if (sweeps[x] > 0) Msg("wonSweepPointsNote", won[x].size, sweeps[x]) else Msg("wonNote", won[x].size)) }
    override fun reveal(seat: Int) = won[seat] to Msg("wonNote", won[seat].size)

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        fun worth(x: Card) = 0.5 + cardPoints(x)
        val h = hands[seat]
        fun sweepRisk(left: List<Card>, hs: List<Int>) = (left.sumOf { v(it) } + hs.sum()).let { if (it <= 13 && it > 0) 9.0 else 0.0 }
        return when (p[0]) {
            "BID" -> h.count { v(it) == p[1].toInt() } * 3.0 + h.filter { v(it) < p[1].toInt() }.sumOf { worth(it) } * 0.1
            "GRAB" -> {
                val g = p[2].split("+").mapNotNull { it.toIntOrNull() }.map { id -> loose.first { it.id == id } }
                val hs = houses.filter { it.value == v(opt.cards[0]) }
                val left = loose - g.toSet()
                val hl = (houses - hs.toSet()).map { it.value }
                (g + hs.flatMap { it.cards }).sumOf { worth(it) } + worth(opt.cards[0]) + (if (left.isEmpty() && hl.isEmpty()) 50.0 else 0.0) - sweepRisk(left, hl)
            }
            "HOUSE" -> { val g = (p[3] + "+" + p[4]).split("+").mapNotNull { it.toIntOrNull() }.map { id -> loose.first { it.id == id } }; val left = loose - g.toSet(); (g.sumOf { worth(it) } + worth(opt.cards[0])) * 0.6 + 2 - sweepRisk(left, houses.map { it.value } + p[2].toInt()) }
            "RAISE" -> 6.0 + worth(opt.cards[0]) * 0.4 - sweepRisk(loose, houses.map { it.value })
            else -> -worth(opt.cards[0]) - sweepRisk(loose + opt.cards[0], houses.map { it.value })
        }
    }
}

private val staleKeys = setOf("initialHandSize", "initialTableSize", "scopaSweepBonus", "captureTargetSum", "aceSweepsTable", "aceValueOneOrEleven", "jokersWildCapture")
private val pairs = GameRules.flag("partnersAtFour", true, "Partners At Four", "With four Players, opposite Seats play as partners.")
private val napola = GameRules.flag("napola", false, "Napola", "Ace, 2 and 3 of Coins score three points, plus one for each further Coin in order.")
private fun sweep(kind: SweepKind, vararg rules: HouseRuleSpec) = GameSpec(drops = staleKeys, houseRules = rules.toList()) { SweepGame(it, kind) }

internal val sweepGames: Map<String, GameSpec> = mapOf(
    "scopa" to sweep(SweepKind.SCOPA, napola, pairs, GameRules.target(11, 11, 16, 21)),
    "scopone" to sweep(SweepKind.SCOPONE, GameRules.flag("scientificScopone", false, "Scopone Scientifico", "Ten cards each and an empty table to start."), napola, GameRules.target(11, 11, 21, 31)),
    "scopa-d-assi" to sweep(SweepKind.ACE_SCOPA, GameRules.flag("aceTakesAce", true, "Ace Takes Ace First", "An Ace on the table is all the next Ace can take."), GameRules.flag("aceScopaCounts", false, "Ace Sweeps Score", "Clearing the table with an Ace scores a Scopa."), napola, pairs, GameRules.target(11, 11, 21, 31)),
    "chkobba-tunisian" to sweep(SweepKind.CHKOBBA, pairs, GameRules.target(21, 11, 21, 31)),
    "escoba" to sweep(SweepKind.ESCOBA, pairs, GameRules.target(15, 15, 21, 31)),
    "basra" to sweep(SweepKind.BASRA, GameRules.flag("jackBasra", false, "Jack Basra", "A Jack taking a lone Jack scores twenty."), pairs, GameRules.target(101, 101, 150)),
    "pasur" to sweep(SweepKind.PASUR, pairs, GameRules.pick("matchTarget", 62, listOf(62, 100), "Match Target", "Total score that ends the Match. 0 plays on until you stop.")),
    "pisti" to sweep(SweepKind.PISTI, pairs, GameRules.target(101, 51, 101, 151)),
    "tablanette" to sweep(SweepKind.TABLANETTE, pairs, GameRules.target(101, 51, 101)),
    "cirulla" to sweep(SweepKind.CIRULLA, GameRules.flag("handBonuses", true, "Hand Bonuses", "Show three cards that make nine at most for 3 sweeps, or three equal cards for 10. The 7 of Cups stands for any card."), pairs, GameRules.target(51, 26, 51, 101)),
    "porrazo" to sweep(SweepKind.PORRAZO, GameRules.flag("tendidoEnabled", true, "Tendido", "The dealer scores for low cards in their own place and for equal cards among the first four on the table."), GameRules.flag("cardsOverShare", false, "Count Cards Above an Equal Share", "The biggest pile scores its cards above an equal share instead of its lead over the next pile."), pairs, GameRules.target(61, 31, 61)),
    "ronda" to sweep(SweepKind.RONDA, pairs, GameRules.target(41, 25, 41)),
    "cuarenta-ecuador" to sweep(SweepKind.CUARENTA, GameRules.flag("fallenRonda", true, "Fallen Ronda", "Matching a card of a called Ronda the moment it is played earns ten points when the hand is counted."), GameRules.target(40, 40)),
    "zwickern" to GameSpec(packs = { _, n -> if (n > 4) 3 else 2 }, drops = staleKeys, houseRules = listOf(GameRules.flag("buildingEnabled", true, "Building", "Add a card to a table card, up or down, to make a total you hold."), pairs, GameRules.target(50, 0, 30, 50, 100))) { ZwickerGame(it) },
    "sweep-seep" to GameSpec(drops = staleKeys, houseRules = listOf(GameRules.pick("sweepPoints", 50, listOf(25, 50), "Sweep Points", "What clearing the table is worth."), GameRules.pick("winningLead", 100, listOf(50, 100, 200), "Winning Lead", "How far ahead a side must be to win the Match."), pairs)) { SeepGame(it) }
)
