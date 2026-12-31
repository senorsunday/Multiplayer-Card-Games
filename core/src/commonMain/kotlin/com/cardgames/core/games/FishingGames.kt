package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

enum class CasinoKind { CLASSIC, ROYAL, SPADE, SOUTH_AFRICAN, YORUBA, DILOTI }

/**
 * Casino and its relatives: take by rank or sum, or build a total you hold the card for. Builds may be raised while
 * single, or doubled by adding more groups of the same total.
 */
class CasinoGame(s: GameSetup, private val kind: CasinoKind) : TableGame(s) {
    /** A build on the table: [groups] counts how many times its [value] is made up. */
    private class Build(val cards: MutableList<Card>, var value: Int, var owner: Int, var groups: Int)

    private val stock: MutableList<Card>
    private val loose = mutableListOf<Card>()
    private val builds = mutableListOf<Build>()
    private val won = List(n) { mutableListOf<Card>() }
    private val sweeps = IntArray(n)
    private val live = IntArray(n)
    private var lastTaker = -1
    private val sa = kind == CasinoKind.SOUTH_AFRICAN
    private val yoruba = kind == CasinoKind.YORUBA
    private val diloti = kind == CasinoKind.DILOTI
    private val waves = if (sa) (if (n == 3) 13 else 10) else if (diloti) 6 else 4
    private var wave = 0
    private var started = false
    private val partners = n == 4 && !yoruba && rule("partnersAtFour", true)
    override val teams = if (partners) listOf(listOf(0, 2), listOf(1, 3)) else null

    init {
        val d = s.deck.filter { !(sa && it.rank in 11..13) && !(yoruba && !rule("ipalemoJokerSweep", true) && it.suit == "JOKER") }.toMutableList()
        when {
            yoruba -> {
                val start = d.filter { it.suit == "DIAMONDS" && it.rank in setOf(13, 12, 11, 9) }
                loose += start
                d.removeAll(start)
            }
            sa -> if (n == 3) loose += d.removeAt(d.size - 1)
            else -> {
                repeat(4) { loose += d.removeAt(d.size - 1) }
                // Diloti: a table with three equal court cards could never be cleared fairly.
                while (diloti && loose.filter { it.rank in 11..13 }.groupBy { it.rank }.any { it.value.size >= 3 }) { d += loose; loose.clear(); d.shuffle(s.rng); repeat(4) { loose += d.removeAt(d.size - 1) } }
            }
        }
        stock = d
        deal()
        turn = nextSeat(dealer)
    }

    private fun deal() { wave++; dealFrom(stock, waves) }

    private fun friends(a: Int, b: Int) = a == b || partners && a % 2 == b % 2

    /** Totals a card can stand for; picture cards only have one in Royal Casino. */
    private fun values(c: Card): List<Int> = when {
        c.suit == "JOKER" -> emptyList()
        c.rank == 14 -> if (kind == CasinoKind.ROYAL) listOf(1, 14) else listOf(1)
        c.rank > 10 -> if (kind == CasinoKind.ROYAL) listOf(c.rank) else emptyList()
        else -> listOf(c.rank)
    }

    /** Groups of [from] adding up to [sum]; [strict] forbids repeated ranks. */
    private fun sums(from: List<Card>, sum: Int, strict: Boolean = false): List<List<Card>> {
        val out = mutableListOf<List<Card>>()
        fun go(i: Int, left: Int, got: List<Card>) {
            if (left == 0) { out += got; return }
            if (i == from.size || out.size > 60) return
            for (v in values(from[i])) if (v <= left && !(strict && got.any { it.rank == from[i].rank })) go(i + 1, left - v, got + from[i])
            go(i + 1, left, got)
        }
        go(0, sum, emptyList())
        return out.filter { it.isNotEmpty() }
    }

    /** Largest ways to take disjoint groups that each make [sum]. */
    private fun packs(from: List<Card>, sum: Int, strict: Boolean): List<List<List<Card>>> {
        val groups = sums(from, sum, strict).distinct()
        val out = mutableListOf<List<List<Card>>>()
        fun go(i: Int, got: List<List<Card>>, used: Set<Card>) {
            if (out.size > 40) return
            var more = false
            for (j in i until groups.size) if (groups[j].none { it in used }) { more = true; go(j + 1, got + listOf(groups[j]), used + groups[j]) }
            if (!more && groups.none { g -> g.none { it in used } }) out += got
        }
        go(0, emptyList(), emptySet())
        return out.filter { it.isNotEmpty() }.distinctBy { p -> p.flatten().map { it.id }.toSet() }
    }

    private fun ids(cards: List<Card>) = cards.map { it.id }.sorted().joinToString("+")

    private fun captures(c: Card): List<Opt> {
        if (c.suit == "JOKER") return if (loose.isEmpty()) emptyList() else listOf(Opt("GRAB:${c.id}:${ids(loose)}", Msg("sweepAll"), listOf(c), button = false))
        val strict = yoruba && rule("strictYoruba", true)
        val same = loose.filter { it.rank == c.rank }
        // In Diloti a court card takes one card only.
        if (diloti && c.rank in 11..13) return same.map { Opt("GRAB:${c.id}:${it.id}:", Msg("captureCards", listOf(it)), listOf(c), button = false) }
        val sets = mutableListOf<Pair<List<Card>, List<Build>>>()
        for (v in values(c).ifEmpty { listOf(0) }) {
            val mine = if (v == 0) emptyList() else builds.filter { it.value == v }
            // Equal cards always come along; sums are picked from the rest.
            val rest = if (v == 0) emptyList() else packs((loose - same.toSet()).filter { !(strict && it.rank == c.rank) }, v, strict)
            if (rest.isEmpty()) { if (same.isNotEmpty() || mine.isNotEmpty()) sets += same to mine } else for (p in rest) sets += (same + p.flatten()) to mine
        }
        return sets.distinctBy { ids(it.first) + it.second.size }.map { (cards, bs) -> Opt("GRAB:${c.id}:${ids(cards)}:${bs.joinToString("+") { builds.indexOf(it).toString() }}", Msg("captureCards", cards + bs.flatMap { it.cards }), listOf(c), button = false) }
    }

    private fun buildsWith(x: Int, c: Card): List<Opt> = buildList {
        if (yoruba && !rule("esunBuildsEnabled", true)) return@buildList
        val held = (hands[x] - c).flatMap { values(it) }.distinct()
        val strict = yoruba && rule("strictYoruba", true)
        for (v in values(c)) for (w in held) {
            if (w < v) continue
            val have = builds.firstOrNull { it.value == w }
            if (yoruba && have != null) continue
            // Whoever has declared may only add to that declaration until it is taken.
            if (diloti && builds.any { it.owner == x } && have?.owner != x) continue
            val with = if (w == v) listOf(emptyList()) else sums(loose, w - v, strict).filter { g -> !(strict && g.any { it.rank == c.rank }) }.take(12)
            for (g in with) {
                // A card laid at its own value needs something else of that value to join.
                val extra = if (yoruba) emptyList() else packs(loose - g.toSet(), w, false).maxByOrNull { it.size } ?: emptyList()
                if (w == v && have == null && extra.isEmpty()) continue
                val rival = if (have != null && !friends(have.owner, x) && sa) continue else have
                add(Opt("BUILD:${c.id}:$w:${ids(g)}:${ids(extra.flatten())}:${1 + extra.size}", if (rival != null) Msg("addToBuild", w) else Msg("buildTotal", w, listOf(c) + g + extra.flatten()), listOf(c), button = false))
            }
            // Raise a rival's single build to a new total.
            if (w > v && !yoruba && !(diloti && builds.any { it.owner == x })) builds.firstOrNull { it.groups == 1 && it.value == w - v && !friends(it.owner, x) && have == null }?.let {
                add(Opt("RAISE:${c.id}:$w:${builds.indexOf(it)}", Msg("raiseBuild", it.value, w), listOf(c), button = false))
            }
        }
        // South African players may steal the top of a rival's pile into their own build.
        if (sa) for (r in 0 until n) if (!friends(r, x)) won[r].lastOrNull()?.let { t ->
            for (b in builds) if (friends(b.owner, x)) for (v in values(c)) if (v + low(t) == b.value) add(Opt("STEAL:${c.id}:$r:${builds.indexOf(b)}", Msg("stealTop", t, SeatRef(r)), listOf(c), button = false))
        }
    }

    override fun options(seat: Int): List<Opt> = buildList {
        val tied = builds.any { it.owner == seat } && !(sa && n == 2 && wave > 1)
        for (c in hands[seat]) {
            addAll(captures(c))
            addAll(buildsWith(seat, c))
            // A Seat with a build standing must build on or capture, and must keep the card that takes it.
            if (!tied && !(diloti && c.rank in 11..13 && loose.any { it.rank == c.rank })) add(Opt("TRAIL:${c.id}", Msg("trailCard", c), listOf(c), button = false))
        }
        // Never leave a build without the card that takes it, unless that card is taking it.
        val mine = builds.filter { it.owner == seat }
        if (mine.isNotEmpty()) {
            val safe = filter { o ->
                val rest = (hands[seat] - o.cards[0]).flatMap { values(it) }
                mine.all { b -> b.value in rest || o.id.startsWith("GRAB") && o.id.split(":").getOrElse(3) { "" }.split("+").contains(builds.indexOf(b).toString()) }
            }
            clear()
            addAll(safe)
        }
        if (isEmpty()) hands[seat].forEach { add(Opt("TRAIL:${it.id}", Msg("trailCard", it), listOf(it), button = false)) }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        val c = opt.cards.single()
        take(seat, opt.cards)
        val opening = !started
        started = true
        fun loosen(text: String) = text.split("+").mapNotNull { it.toIntOrNull() }.map { id -> loose.first { it.id == id } }.also { loose.removeAll(it) }
        when (p[0]) {
            "GRAB" -> {
                val got = loosen(p[2]).toMutableList()
                val bs = p.getOrElse(3) { "" }.split("+").mapNotNull { it.toIntOrNull() }.map { builds[it] }
                for (b in bs) got += b.cards
                builds.removeAll(bs)
                won[seat] += got.sortedBy { low(it) } + c
                lastTaker = seat
                log("captures", SeatRef(seat), c, got)
                if (loose.isEmpty() && builds.isEmpty() && !(diloti && opening) && rule("scopaSweepBonus", 0) > 0) { sweeps[seat]++; score(seat, rule("scopaSweepBonus", 0)); log("sweeps", SeatRef(seat)) }
                if (kind == CasinoKind.SPADE) { peg(seat, got + c); if (over) return }
            }
            "BUILD" -> {
                val w = p[2].toInt()
                val cards = loosen(p[3]) + loosen(p[4]) + c
                val b = builds.firstOrNull { it.value == w }
                if (b != null) { b.cards += cards; b.groups += p[5].toInt(); b.owner = seat } else builds += Build(cards.toMutableList(), w, seat, p[5].toInt())
                log("buildsTotal", SeatRef(seat), w)
            }
            "RAISE" -> { val b = builds[p[3].toInt()]; b.cards += c; b.value = p[2].toInt(); b.owner = seat; log("buildsTotal", SeatRef(seat), b.value) }
            "STEAL" -> { val r = p[2].toInt(); val b = builds[p[3].toInt()]; b.cards += listOf(won[r].removeAt(won[r].size - 1), c); b.groups++; b.owner = seat; log("stealsTop", SeatRef(seat), SeatRef(r)) }
            else -> { loose += c; log("trails", SeatRef(seat), c) }
        }
        turn = nextSeat(seat)
        if (hands.all { it.isEmpty() }) if (stock.size >= n) deal() else finish(seat)
    }

    /** Spade Casino scores its cards as they are won. */
    private fun peg(x: Int, cards: List<Card>) {
        val k = cards.sumOf { cardPoints(it) }
        if (k > 0) log("cardPointsWon", (0 until n).filter { friends(x, it) }.map { SeatRef(it) }, k)
        score(x, k)
    }

    private fun score(x: Int, k: Int) {
        live[x] += k
        for (y in 0 until n) if (friends(x, y)) points[y] += k
        // Spade Casino is pegged as it goes, so crossing the line ends it at once.
        if (kind == CasinoKind.SPADE && k > 0 && s.scores[x] + points[x] >= rule("matchTarget", 61)) { champion = x; over = true }
    }

    private fun cardPoints(c: Card): Int = when {
        c.suit == "JOKER" -> 0
        kind == CasinoKind.SPADE -> (if (c.suit == "SPADES") (if (c.rank in setOf(14, 11, 2)) 2 else 1) else if (c.rank == 14) 1 else 0) + (if (c.suit == "DIAMONDS" && c.rank == 10) 2 else 0)
        c.suit == "DIAMONDS" && c.rank == 10 -> 2
        c.suit == (if (diloti) "CLUBS" else "SPADES") && c.rank == 2 -> 1
        c.rank == 14 -> 1
        else -> 0
    }

    private fun finish(last: Int) {
        // Whatever is left goes to the last to capture (among the Yorùbá, to the last to play).
        val x = if (yoruba) last else if (lastTaker >= 0) lastTaker else last
        val rest = loose + builds.flatMap { it.cards }
        won[x] += rest
        if (kind == CasinoKind.SPADE) peg(x, rest)
        over = true
        if (champion != null) return
        val sides = teams ?: (0 until n).map { listOf(it) }
        fun award(side: List<Int>, k: Int, key: String) { for (m in side) points[m] += k; log(key, side.map { SeatRef(it) }, k) }
        fun most(k: Int, key: String, count: (Card) -> Boolean, least: Int = 1, split: Boolean = false) {
            val c = sides.map { t -> t.sumOf { m -> won[m].count(count) } }
            val top = c.max()
            val best = sides.filterIndexed { i, _ -> c[i] == top }
            if (top < least) return
            if (best.size == 1) award(best[0], k, key) else if (split && k / best.size > 0) for (t in best) award(t, k / best.size, key)
        }
        when (kind) {
            CasinoKind.YORUBA -> for (m in 0 until n) points[m] += won[m].size
            CasinoKind.SOUTH_AFRICAN -> { most(2, "mostCards", { true }, split = true); most(1, "mostSpades", { it.suit == "SPADES" }, least = 5) }
            CasinoKind.DILOTI -> most(4, "mostCards", { true })
            else -> { most(3, "mostCards", { true }); if (kind != CasinoKind.SPADE) most(1, "mostSpades", { it.suit == "SPADES" }) }
        }
        if (kind != CasinoKind.SPADE && kind != CasinoKind.YORUBA) for (t in sides) { val k = t.sumOf { m -> won[m].sumOf { cardPoints(it) } }; if (k > 0) award(t, k, "cardPointsWon") }
        if (yoruba && s.dealNumber >= rule("roundsPerMatch", 4)) crownBest()
    }

    override val target: Int? get() = if (yoruba) null else rule("matchTarget", 21)
    override fun table(viewer: Int) = loose + builds.flatMap { it.cards }
    override fun piles(viewer: Int) = builds.map { CardPile(it.cards, Msg("pileBuild", it.value, SeatRef(it.owner))) }
    override fun status(viewer: Int): Msg = if (builds.isEmpty()) Msg("stockStatus", SeatRef(turn), stock.size) else Msg("buildStatus", SeatRef(turn), builds.map { b -> Msg("buildNote", b.value, b.cards, SeatRef(b.owner)) })
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, if (yoruba) emptyList() else won[it].takeLast(1), Msg("wonNote", won[it].size)) }
    override fun reveal(seat: Int) = won[seat] to Msg("wonNote", won[seat].size)

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        val c = opt.cards[0]
        fun worth(x: Card) = 0.35 + cardPoints(x) + if (x.suit == "SPADES") 0.2 else 0.0
        return when (p[0]) {
            "GRAB" -> worth(c) + p[2].split("+").mapNotNull { it.toIntOrNull() }.sumOf { id -> worth(loose.first { it.id == id }) } + p.getOrElse(3) { "" }.split("+").mapNotNull { it.toIntOrNull() }.sumOf { builds[it].cards.sumOf { x -> worth(x) } } + 1.0
            "BUILD" -> 0.9 + (p[3] + "+" + p[4]).split("+").mapNotNull { it.toIntOrNull() }.sumOf { id -> worth(loose.first { it.id == id }) } * 0.8
            "RAISE", "STEAL" -> 2.0
            else -> -worth(c) * 1.5 - (if (loose.any { low(it) + low(c) <= 10 }) 0.2 else 0.0)
        }
    }
}

/** Casita Robada: match a table card for your face-up bundle, or match a rival's top card and steal the lot. */
class BundleGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val loose = mutableListOf<Card>()
    private val bundle = List(n) { mutableListOf<Card>() }
    private var lastTaker = -1

    init { repeat(4) { loose += stock.removeAt(stock.size - 1) }; dealFrom(stock, 4); turn = nextSeat(dealer) }

    override fun options(seat: Int): List<Opt> = hands[seat].flatMap { c ->
        buildList {
            if (loose.any { it.rank == c.rank }) add(Opt("TAKE:${c.id}", Msg("captureCards", loose.filter { it.rank == c.rank }), listOf(c), button = false))
            for (r in 0 until n) if (r != seat && rule("stealOpponentBundle", true) && bundle[r].lastOrNull()?.rank == c.rank) add(Opt("STEAL:${c.id}:$r", Msg("stealBundle", SeatRef(r), bundle[r].size), listOf(c), button = false))
            if (bundle[seat].lastOrNull()?.rank == c.rank) add(Opt("ADD:${c.id}", Msg("addToBundle"), listOf(c), button = false))
            if (isEmpty()) add(Opt("TRAIL:${c.id}", Msg("trailCard", c), listOf(c), button = false))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val c = opt.cards.single()
        take(seat, opt.cards)
        when (opt.id.substringBefore(':')) {
            "TAKE" -> { val got = loose.filter { it.rank == c.rank }; loose.removeAll(got); bundle[seat] += got + c; lastTaker = seat; log("captures", SeatRef(seat), c, got) }
            "STEAL" -> { val r = opt.id.substringAfterLast(':').toInt(); val k = bundle[r].size; bundle[seat] += bundle[r] + c; bundle[r].clear(); lastTaker = seat; log("stealsBundle", SeatRef(seat), SeatRef(r), k) }
            "ADD" -> { bundle[seat] += c; log("growsBundle", SeatRef(seat), c) }
            else -> { loose += c; log("trails", SeatRef(seat), c) }
        }
        turn = nextSeat(seat)
        if (hands.any { it.isNotEmpty() }) return
        if (stock.size >= n) { dealFrom(stock, 4); return }
        if (lastTaker >= 0) bundle[lastTaker] += loose
        val most = bundle.maxOf { it.size }
        for (x in 0 until n) if (bundle[x].size == most) points[x] = 1
        over = true
    }

    override val unit get() = "wins"
    override val target: Int? get() = rule("matchTarget", 3)
    override fun table(viewer: Int) = loose.toList()
    override fun status(viewer: Int) = Msg("stockStatus", SeatRef(turn), stock.size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, bundle[it].takeLast(1), Msg("wonNote", bundle[it].size)) }
    override fun reveal(seat: Int) = bundle[seat].takeLast(5) to Msg("wonNote", bundle[seat].size)
    override fun value(seat: Int, opt: Opt, rng: Random) = when (opt.id.substringBefore(':')) {
        "STEAL" -> 3.0 + bundle[opt.id.substringAfterLast(':').toInt()].size
        "TAKE" -> 2.0 + loose.count { it.rank == opt.cards[0].rank }
        "ADD" -> 1.0
        else -> 0.0 - (if ((0 until n).any { bundle[it].lastOrNull()?.rank == opt.cards[0].rank }) 1 else 0)
    }
}

/** Totit: sixty cards, take one card of your rank, and only identical pairs score. Ace, Jack, Queen and King are one rank. */
class TotitGame(s: GameSetup) : TableGame(s) {
    private val loose = mutableListOf<Card>()
    private val won = List(n) { mutableListOf<Card>() }
    private val opened = BooleanArray(n)

    init {
        val d = s.deck.filter { if (it.rank in 11..13) it.suit == "SPADES" else it.suit != "SPADES" && low(it) <= 9 }.toMutableList()
        repeat(18) { loose += d.removeAt(d.size - 1) }
        dealFrom(d, if (n == 2) 11 else 7)
        turn = nextSeat(dealer)
    }

    private fun rank(c: Card) = if (c.rank >= 11) 1 else c.rank
    private fun same(a: Card, b: Card) = a.rank == b.rank && a.suit == b.suit

    private fun targets(x: Int, c: Card): List<Card> {
        if (!opened[x]) return loose.filter { same(it, c) }.take(1)
        val fit = loose.filter { rank(it) == rank(c) }
        // A different card has to be taken when there is one.
        return fit.filter { !same(it, c) }.ifEmpty { fit }.distinctBy { it.suit to it.rank }
    }

    override fun options(seat: Int): List<Opt> = hands[seat].flatMap { c ->
        targets(seat, c).map { Opt("TAKE:${c.id}:${it.id}", Msg("captureCards", listOf(it)), listOf(c), button = false) }.ifEmpty { listOf(Opt("TRAIL:${c.id}", Msg("trailCard", c), listOf(c), button = false)) }
    }

    override fun apply(seat: Int, opt: Opt) {
        val c = opt.cards.single()
        take(seat, opt.cards)
        opened[seat] = true
        if (opt.id.startsWith("TAKE")) {
            val t = loose.first { it.id == opt.id.substringAfterLast(':').toInt() }
            loose.remove(t)
            won[seat] += listOf(c, t)
            log("captures", SeatRef(seat), c, listOf(t))
        } else { loose += c; log("trails", SeatRef(seat), c) }
        turn = nextSeat(seat)
        if (hands.any { it.isNotEmpty() }) return
        for (x in 0 until n) points[x] = won[x].groupBy { it.suit to it.rank }.values.sumOf { it.size / 2 }
        over = true
        // Everyone deals once; a tie for the lead is played off.
        if (s.dealNumber >= n * rule("roundsPerMatch", 1)) {
            val total = (0 until n).map { s.scores[it] + points[it] }
            champion = total.indices.filter { total[it] == total.max() }.singleOrNull()
        }
    }

    override val target: Int? get() = null
    override fun table(viewer: Int) = loose.sortedBy { rank(it) }
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("wonNote", won[it].size)) }
    override fun reveal(seat: Int) = won[seat].sortedWith(compareBy({ it.suit }, { it.rank })) to null
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards[0]
        if (opt.id.startsWith("TRAIL")) return -1.0 - (if (won[seat].any { same(it, c) }) 2 else 0)
        val t = loose.first { it.id == opt.id.substringAfterLast(':').toInt() }
        val pile = won[seat]
        fun gain(x: Card) = if (pile.any { same(it, x) }) 3.0 else 0.0
        return gain(c) + gain(t) + if (same(c, t)) 4.0 else 0.0
    }
}

private val partnersRule = GameRules.flag("partnersAtFour", true, "Partners At Four", "With four Players, opposite Seats play as partners.")
private fun sweepRule(on: Int) = GameRules.pick("scopaSweepBonus", on, listOf(0, 1), "Sweep Bonus", "Points for clearing the table.")

internal val fishingGames: Map<String, GameSpec> = mapOf(
    "casino" to GameSpec(drops = setOf("initialHandSize", "initialTableSize", "buildingEnabled"), houseRules = listOf(sweepRule(1), partnersRule, GameRules.target(21, 11, 21))) { CasinoGame(it, CasinoKind.CLASSIC) },
    "royal-casino" to GameSpec(drops = setOf("initialHandSize", "initialTableSize", "royalNumericValues"), houseRules = listOf(sweepRule(1), partnersRule, GameRules.target(21, 11, 21))) { CasinoGame(it, CasinoKind.ROYAL) },
    "cassino-build" to GameSpec(drops = setOf("initialHandSize", "initialTableSize", "spadePointEach"), houseRules = listOf(sweepRule(1), partnersRule, GameRules.target(61, 61, 121))) { CasinoGame(it, CasinoKind.SPADE) },
    "casino-south-africa" to GameSpec(drops = setOf("initialHandSize", "initialTableSize", "compoundBuildsEnabled"), houseRules = listOf(sweepRule(0), partnersRule, GameRules.target(21, 11, 21))) { CasinoGame(it, CasinoKind.SOUTH_AFRICAN) },
    "diloti" to GameSpec(houseRules = listOf(GameRules.pick("scopaSweepBonus", 10, listOf(0, 5, 10), "Sweep Bonus", "Points for clearing the table."), partnersRule, GameRules.target(61, 31, 61, 121))) { CasinoGame(it, CasinoKind.DILOTI) },
    "elewenjewe" to GameSpec(drops = setOf("initialHandSize", "initialTableSize", "isiwoPeekOwnPile"), houseRules = listOf(
        GameRules.flag("strictYoruba", true, "Distinct Cards Only", "Cards taken together must all be different ranks."),
        GameRules.flag("esunBuildsEnabled", true, "Esun Builds", "You may set aside a pile that a card in your hand will take."),
        GameRules.flag("ipalemoJokerSweep", true, "Ipalemo Jokers", "Two Jokers are in the pack and each takes the whole table."),
        GameRules.pick("roundsPerMatch", 4, listOf(3, 4), "Rounds", "Rounds whose captured cards are added up."))) { CasinoGame(it, CasinoKind.YORUBA) },
    "casita-robada" to GameSpec(drops = setOf("initialHandSize", "initialTableSize"), houseRules = listOf(
        GameRules.flag("stealOpponentBundle", true, "Steal Bundles", "Match the top of a rival's bundle to take all of it."), GameRules.target(3, 1, 3, 5))) { BundleGame(it) },
    "totit" to GameSpec(packs = { _, _ -> 2 }, drops = setOf("initialHandSize", "initialTableSize", "identicalPairScoringOnly", "deckCopies"), houseRules = listOf(GameRules.pick("roundsPerMatch", 1, listOf(1, 2, 3), "Rounds", "How often everybody deals before the Match ends."))) { TotitGame(it) }
)
