package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.model.HouseRuleSpec
import kotlin.random.Random

enum class ClosedKind { GIN, OKLAHOMA, HOLLYWOOD, KNOCK, CHINCHON, REMIGIO, QUEEN_CITY, INDIAN, HAND }

/**
 * Rummy played with closed hands: draw, throw, and end the Deal by showing a hand that is melded well enough.
 * What "well enough" means, whether others may lay off and who pays what differs from game to game.
 */
class ClosedRummyGame(s: GameSetup, private val kind: ClosedKind) : RummyBase(s) {
    private val gin = kind == ClosedKind.GIN || kind == ClosedKind.OKLAHOMA || kind == ClosedKind.HOLLYWOOD
    private val spanish = s.deck.any { it.suit == "COINS" }
    private val goal = rule("matchTarget", 0)
    private val knockout = kind == ClosedKind.CHINCHON || kind == ClosedKind.REMIGIO
    private var cutRank = 0
    private val melds = MeldRules(
        distinctSuits = kind != ClosedKind.HAND, maxRun = if (spanish) 10 else 13, aceHigh = !spanish && !gin && kind != ClosedKind.CHINCHON && kind != ClosedKind.KNOCK,
        maxWild = if (kind == ClosedKind.HAND) 2 else 99, wild = { it.suit == "JOKER" || cutRank > 0 && it.rank == cutRank })
    /** Runs without any stand-in, for Indian Rummy's pure sequence. */
    private val pure = MeldRules(distinctSuits = true, wild = { it.suit == "JOKER" }, maxWild = 0)
    /** Seats still to answer the turned-up card before a two-handed Deal starts. */
    private var offers = if (gin) 2 else 0
    private var picked: Card? = null
    private val dropped = BooleanArray(n)
    private var knocker = -1
    private val played = IntArray(n)
    private val size = when (kind) {
        ClosedKind.KNOCK -> if (n == 2) 10 else if (n <= 4) 7 else 6
        ClosedKind.CHINCHON, ClosedKind.QUEEN_CITY -> 7
        ClosedKind.INDIAN -> 13; ClosedKind.HAND -> 14
        else -> 10
    }
    private val upcard: Card
    private val memo = s.carry.split(",").mapNotNull { it.toIntOrNull() }

    override fun inPlay(seat: Int) = seat !in s.sittingOut && !(knockout && goal > 0 && s.scores[seat] > goal)

    init {
        dealFrom(stock, size)
        if (kind == ClosedKind.INDIAN) {
            // A cut card makes its rank wild; a cut Joker makes Aces wild.
            val cut = stock.removeAt(0)
            cutRank = if (cut.suit == "JOKER") 14 else cut.rank
            log("nowWild", RankRef(cutRank))
        }
        upcard = stock.removeAt(stock.size - 1)
        discard += upcard
        turn = nextSeat(dealer)
        // In Hand the first Player starts with fifteen cards and only throws one.
        if (kind == ClosedKind.HAND) { hands[turn] += stock.removeAt(stock.size - 1); drawn = true }
    }

    private fun cost(c: Card): Int = when {
        c.suit == "JOKER" -> if (kind == ClosedKind.INDIAN) 0 else if (kind == ClosedKind.HAND) 15 else 20
        kind == ClosedKind.INDIAN -> if (c.rank == cutRank) 0 else if (c.rank >= 10) 10 else c.rank
        kind == ClosedKind.HAND || kind == ClosedKind.REMIGIO -> if (c.rank == 14) 11 else pips(c)
        spanish -> c.rank.let { if (it >= 8) 10 else it }
        else -> pips(c)
    }

    private class Layout(val melds: List<List<Card>>, val rest: List<Card>, val dead: Int)
    private val cache = HashMap<Set<Int>, Layout>()
    private fun layout(cards: List<Card>): Layout = cache.getOrPut(cards.mapTo(HashSet()) { it.id }) {
        if (kind != ClosedKind.INDIAN) return@getOrPut melds.arrange(cards, 3000, ::cost).let { (m, r) -> Layout(m, r, r.sumOf { cost(it) }) }
        // Two runs are needed, one of them pure; without the pure one nothing is worth anything.
        val total = minOf(80, cards.sumOf { cost(it) })
        var best = Layout(emptyList(), cards, total)
        val natural = cards.filter { it.suit != "JOKER" }
        val runs = natural.flatMap { pure.meldsWith(it, natural, emptyList(), sets = false) }.distinctBy { m -> m.map { it.id }.toSet() }.sortedByDescending { it.size }.take(8)
        for (r in runs) {
            val left = cards - r.toSet()
            val (m, rest) = melds.arrange(left, 900, ::cost)
            val dead = rest.sumOf { cost(it) }
            val second = m.any { melds.asSet(it) == null }
            val lay = if (second) Layout(listOf(r) + m, rest, minOf(80, dead)) else Layout(listOf(r), left, minOf(80, left.sumOf { cost(it) }))
            if (lay.dead < best.dead || lay.dead == best.dead && lay.rest.size < best.rest.size) best = lay
        }
        best
    }

    private fun whole(l: Layout) = l.rest.isEmpty() && l.melds.isNotEmpty()
    private val limit: Int get() = when (kind) {
        ClosedKind.GIN, ClosedKind.HOLLYWOOD -> rule("knockThreshold", 10)
        ClosedKind.OKLAHOMA -> if (upcard.rank == 14) 0 else minOf(upcard.rank, 10)
        ClosedKind.KNOCK -> 999
        ClosedKind.CHINCHON, ClosedKind.REMIGIO -> rule("knockThreshold", 5)
        else -> 0
    }
    /** Whether throwing [c] leaves a hand that may end the Deal. */
    private fun mayClose(x: Int, c: Card): Boolean {
        val l = layout(hands[x] - c)
        return if (kind == ClosedKind.INDIAN || kind == ClosedKind.QUEEN_CITY || kind == ClosedKind.HAND) whole(l) else l.dead <= limit && (gin || kind == ClosedKind.KNOCK || played[x] > 0 || l.dead == 0)
    }

    /** All but the card just taken from the discards, which may not go straight back. */
    override fun selectable(seat: Int) = if (drawn) hands[seat].filter { it != picked }.mapTo(HashSet()) { it.id } else emptySet()
    override fun options(seat: Int): List<Opt> = buildList {
        if (!drawn) {
            if (offers > 0) { add(Opt("TAKE", Msg("takeCard", discard.last()))); add(Opt("NO", Msg("pass"), strong = true)); return@buildList }
            add(Opt("STOCK", Msg("drawStock"), strong = true))
            if (discard.isNotEmpty() && !firstStock) add(Opt("TAKE", Msg("takeCard", discard.last())))
            if (kind == ClosedKind.INDIAN && liveSeats.count { !dropped[it] } > 1) add(Opt("DROP", Msg("dropFor", if (played[seat] == 0) 20 else 40)))
            return@buildList
        }
        val h = hands[seat]
        if ((gin && rule("bigGin", true) || kind == ClosedKind.QUEEN_CITY) && whole(layout(h))) add(Opt("BIG", Msg(if (gin) "bigGin" else "goOutNow"), strong = true))
        // The cheapest close is offered as a button; any other throw that closes can be picked by hand.
        h.filter { it != picked && mayClose(seat, it) }.minWithOrNull(compareBy({ layout(h - it).dead }, { -cost(it) }))?.let { add(close(seat, it)) }
        for (c in h) if (c != picked) add(discardOpt(c))
    }
    private fun close(x: Int, c: Card): Opt { val d = layout(hands[x] - c).dead; return Opt("CLOSE:${c.id}", Msg(if (d == 0) "closeClean" else "closeWith", c, d), listOf(c), button = true, strong = true) }
    /** Nobody wanted the first card, so the next draw has to come from the stock. */
    private var firstStock = false
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        val base = super.match(seat, cards)
        val c = cards.singleOrNull()
        return if (drawn && c != null && c != picked && c in hands[seat] && base.none { it.id.startsWith("CLOSE") } && mayClose(seat, c)) base + close(seat, c) else base
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "NO" -> { log("passes", SeatRef(seat)); offers--; turn = nextSeat(seat); if (offers == 0) firstStock = true }
            "STOCK" -> {
                val c = draw() ?: return nobody()
                hands[seat] += c
                drawn = true
                picked = null
                firstStock = false
                log("drawsFromStock", SeatRef(seat))
            }
            "TAKE" -> {
                val c = discard.removeAt(discard.size - 1)
                hands[seat] += c
                picked = c
                drawn = true
                offers = 0
                log("takesDiscard", SeatRef(seat), c)
            }
            "DROP" -> {
                dropped[seat] = true
                points[seat] = if (played[seat] == 0) 20 else 40
                log("drops", SeatRef(seat), points[seat])
                val left = liveSeats.filter { !dropped[it] }
                if (left.size == 1) { over = true; log("winsHand", listOf(SeatRef(left[0]))) } else turn = nextSeat(seat) { inPlay(it) && !dropped[it] }
            }
            "BIG" -> { log("showsAll", SeatRef(seat)); knocker = seat; settle(null) }
            "CLOSE" -> { val c = opt.cards[0]; take(seat, listOf(c)); knocker = seat; log("closes", SeatRef(seat), layout(hands[seat]).dead); settle(c) }
            else -> {
                toss(seat, opt.cards[0])
                played[seat]++
                drawn = false
                picked = null
                // Gin stops with two cards left in the stock; nobody scores.
                if (gin && stock.size <= 2 || ++turnsTaken > n * 80) return nobody()
                turn = nextSeat(seat) { inPlay(it) && !dropped[it] }
            }
        }
    }
    override val recycle get() = !gin

    private fun nobody() {
        log("deadHand")
        over = true
    }

    /** What counts against each Seat that laid cards off when the Deal ended, for the result. */
    private val leftAfter = HashMap<Int, Int>()

    /** What is left of [x]'s hand once it has been laid off on the closer's melds. The log says what went there. */
    private fun laidOff(x: Int, on: List<List<Card>>): Layout {
        val base = layout(hands[x])
        val table = on.mapNotNull { melds.meld(it) }.toMutableList()
        val rest = base.rest.sortedByDescending { cost(it) }.toMutableList()
        var again = true
        while (again) {
            again = false
            for (c in rest.toList()) for (i in table.indices) melds.extend(table[i], c)?.let { table[i] = it; rest -= c; again = true; break }
        }
        val gone = base.rest - rest.toSet()
        if (gone.isNotEmpty()) log("laysOff", SeatRef(x), gone)
        return Layout(base.melds, rest, rest.sumOf { cost(it) }).also { leftAfter[x] = it.dead }
    }

    private fun settle(thrown: Card?) {
        over = true
        val k = knocker
        val mine = layout(hands[k])
        val others = liveSeats.filter { it != k && !dropped[it] }
        when (kind) {
            ClosedKind.GIN, ClosedKind.OKLAHOMA, ClosedKind.HOLLYWOOD -> {
                val o = 1 - k
                val his = if (mine.dead == 0) layout(hands[o]) else laidOff(o, mine.melds)
                // In Oklahoma Gin a Spade turned up doubles the Deal.
                val twice = if (kind == ClosedKind.OKLAHOMA && upcard.suit == "SPADES" && rule("spadeUpcardDoublesScore", true)) 2 else 1
                val (w, got) = when {
                    mine.dead == 0 && mine.rest.isEmpty() -> k to his.dead + if (thrown == null) 31 else rule("ginBonus", 25)
                    his.dead <= mine.dead -> o to mine.dead - his.dead + rule("undercutBonus", 25)
                    else -> k to his.dead - mine.dead
                }
                log(if (w == k) (if (mine.dead == 0) "goesGin" else "winsKnock") else "undercuts", SeatRef(w), got * twice)
                score(w, got * twice)
            }
            ClosedKind.KNOCK -> {
                val dead = (others + k).associateWith { layout(hands[it]).dead }
                val low = dead.values.min()
                val w = if (dead[k] == low && others.none { dead[it] == low }) k else others.first { dead[it] == low }
                val rum = w == k && low == 0
                for (x in others + k) if (x != w) { val pay = dead.getValue(x) - low + (if (rum) 25 else 0) + (if (x == k) 10 else 0); points[x] -= pay; points[w] += pay }
                log(if (w == k) (if (rum) "goesGin" else "winsKnock") else "undercuts", SeatRef(w), points[w])
            }
            ClosedKind.CHINCHON, ClosedKind.REMIGIO -> {
                // One run of the whole hand, without wild cards, wins the Match outright.
                if (mine.melds.size == 1 && mine.rest.isEmpty() && melds.asSet(mine.melds[0]) == null && mine.melds[0].none { it.suit == "JOKER" }) { log("chinchon", SeatRef(k)); champion = k }
                points[k] = if (mine.dead == 0) -10 else mine.dead
                for (x in others) points[x] = laidOff(x, mine.melds).dead
                if (goal > 0 && champion == null) {
                    val still = liveSeats.filter { s.scores[it] + points[it] <= goal }
                    for (x in liveSeats - still.toSet()) log("isOut", SeatRef(x))
                    if (still.size <= 1) champion = still.firstOrNull() ?: k
                }
            }
            ClosedKind.QUEEN_CITY -> {
                // The winner is paid the worth of their own hand by everybody.
                val v = hands[k].sumOf { if (it.rank == 14) 1 else cost(it) }
                for (x in others) { points[x] -= v; points[k] += v }
                log("winsHandFor", listOf(SeatRef(k)), points[k])
            }
            ClosedKind.INDIAN -> { for (x in others) points[x] = layout(hands[x]).dead; log("winsHand", listOf(SeatRef(k))) }
            ClosedKind.HAND -> {
                val joker = thrown?.suit == "JOKER"
                val colour = hands[k].filter { it.suit != "JOKER" }.map { isRed(it) }.distinct().size == 1
                val times = if (joker || colour) 2 else 1
                points[k] = -30 * times
                for (x in others) points[x] = layout(hands[x]).dead * times
                log(if (times == 2) "handDoubled" else "closesHand", SeatRef(k), 30 * times)
                if (s.dealNumber >= rule("dealsPerMatch", 5)) crownBest()
            }
        }
    }

    /** Boxes won so far (Gin), or the three Hollywood columns with each Seat's wins. */
    private val boxes = IntArray(2) { memo.getOrElse(it) { 0 } }
    private val columns = List(2) { x -> IntArray(3) { memo.getOrElse(2 + x * 3 + it) { 0 } } }
    private fun score(w: Int, got: Int) {
        boxes[w]++
        if (kind == ClosedKind.HOLLYWOOD) {
            // A first win counts in one column, a second in two and later ones in all three.
            for (c in 0..2) if (boxes[w] > c && columns.none { it[c] >= goal }) { columns[w][c] += got; points[w] += got; log("columnScore", SeatRef(w), got, c + 1); if (columns[w][c] >= goal) { points[w] += 100 + if (columns[1 - w][c] == 0) 100 else 0; log("columnClosed", SeatRef(w), c + 1) } }
            if ((0..2).all { c -> columns.any { it[c] >= goal } }) { for (x in 0..1) points[x] += boxes[x] * 25; crownBest() }
            return
        }
        points[w] = got
        if (goal > 0 && s.scores[w] + got >= goal) {
            // Game bonus, doubled in a shut-out, and 25 for every Deal won.
            val shut = boxes[1 - w] == 0
            points[w] += if (shut) 200 else 100
            for (x in 0..1) points[x] += boxes[x] * 25
            log("gameBonus", SeatRef(w), points[w])
            champion = w
        }
    }

    override fun carryOut() = if (gin) (boxes.toList() + columns.flatMap { it.toList() }).joinToString(",") else ""
    override val lowerWins get() = kind in setOf(ClosedKind.CHINCHON, ClosedKind.REMIGIO, ClosedKind.INDIAN, ClosedKind.HAND)
    override val target: Int? get() = if (knockout || kind == ClosedKind.HOLLYWOOD || kind == ClosedKind.HAND) null else goal.takeIf { it > 0 }
    override fun status(viewer: Int) = if (kind == ClosedKind.OKLAHOMA) Msg("knockStatus", SeatRef(turn), layout(hands[viewer]).dead, limit) else Msg("handTotalStatus", SeatRef(turn), if (hands[viewer].isEmpty()) 0 else layout(hands[viewer]).dead)
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), if (dropped[it] || !inPlay(it)) Msg("outNote") else Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = if (hands[seat].isEmpty()) emptyList<Card>() to null else layout(hands[seat]).let { l -> (l.melds.flatten() + l.rest) to Msg("deadwoodNote", leftAfter[seat] ?: l.dead) }
    override fun layOut(cards: List<Card>) = layout(cards).let { l -> HandLayout(l.melds.mapNotNull { melds.meld(it) }, l.rest, l.dead) }
    override fun handView(viewer: Int) = if (hands[viewer].size > 1) layout(hands[viewer]).let { l -> l.melds.flatten() + l.rest.sortedWith(compareBy({ it.suit }, { it.rank })) } else hands[viewer].toList()

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "TAKE" -> {
            val c = discard.last()
            val now = layout(hands[seat]).dead
            val best = hands[seat].minOf { layout(hands[seat] - it + c).dead }
            if (melds.wild(c)) 5.0 else if (best < now - 3 && layout(hands[seat] + c).melds.any { c in it }) 4.0 else -1.0
        }
        "DROP" -> if (played[seat] == 0) (if (layout(hands[seat]).dead == 80 && hands[seat].none { melds.wild(it) } && rng.nextDouble() < 0.12 * liveSeats.size) 1.0 else -3.0) else -3.0
        "BIG" -> 200.0
        "CLOSE" -> {
            val d = layout(hands[seat] - opt.cards[0]).dead
            if (d == 0) 150.0 else if (kind == ClosedKind.KNOCK) (if (d <= 9 + n) 100.0 else -100.0) - d else if (d <= 5 || turnsTaken < 14) 100.0 - d else 40.0 - d
        }
        "TOSS" -> opt.cards[0].let { c -> val l = layout(hands[seat] - c); 30.0 - l.dead * 0.6 - melds.fit(c, l.rest + c) * 0.8 + cost(c) * 0.1 - (if (melds.wild(c)) 40 else 0) }
        else -> 0.0
    }
}

/**
 * Mahjong with cards: four melds and a pair. Discards may be claimed for a win, a pung or kong, or by the next
 * Player for a chow, and hands are paid by their doubles.
 */
class MahjongCardGame(s: GameSetup) : TableGame(s) {
    private class Shown(val cards: List<Card>, val closed: Boolean = false)
    private val wall = s.deck.toMutableList()
    private val river = mutableListOf<Card>()
    private val melds = List(n) { mutableListOf<Shown>() }
    private var drawn: Card? = null
    private var thrower = -1
    private val asking = mutableListOf<Int>()
    private val claims = HashMap<Int, Opt>()
    private val round = (s.dealNumber - 1) / n % 4

    init { dealFrom(wall, 13); turn = nextSeat(dealer, -1).let { dealer }; pull(turn) }

    private fun honour(c: Card) = c.suit == "WIND" || c.suit == "DRAGON"
    private fun id(c: Card) = c.suit to c.rank
    private fun pull(x: Int) {
        if (wall.isEmpty()) { over = true; log("deadHand"); return }
        val c = wall.removeAt(wall.size - 1)
        hands[x] += c
        drawn = c
        turn = x
    }

    /** Whether [cards] split into [sets] melds and a pair, with the melds found. */
    private fun split(cards: List<Card>, sets: Int): List<List<Card>>? {
        if (cards.size != sets * 3 + 2) return null
        fun rest(h: List<Card>): List<List<Card>>? {
            if (h.isEmpty()) return emptyList()
            val c = h[0]
            val same = h.filter { id(it) == id(c) }
            if (same.size >= 3) rest(h - same.take(3).toSet())?.let { return listOf(same.take(3)) + it }
            if (honour(c)) return null
            val b = h.firstOrNull { it.suit == c.suit && it.rank == c.rank + 1 } ?: return null
            val d = h.firstOrNull { it.suit == c.suit && it.rank == c.rank + 2 } ?: return null
            return rest(h - setOf(c, b, d))?.let { listOf(listOf(c, b, d)) + it }
        }
        val h = cards.sortedWith(compareBy({ it.suit }, { it.rank }))
        for (g in h.groupBy { id(it) }.values) if (g.size >= 2) rest(h - g.take(2).toSet())?.let { return listOf(g.take(2)) + it }
        return null
    }
    private fun sevenPairs(cards: List<Card>) = cards.size == 14 && cards.groupBy { id(it) }.values.all { it.size == 2 }
    private fun orphans(cards: List<Card>) = cards.size == 14 && cards.all { honour(it) || it.rank == 1 || it.rank == 9 } && cards.map { id(it) }.distinct().size == 13

    private fun wins(x: Int, extra: Card?): Boolean = (hands[x] + listOfNotNull(extra)).let { h -> doubles(x, h, extra == null)?.let { it >= rule("minimumFan", 0) } ?: false }

    /** The hand's doubles, or null when it is not complete. */
    private fun doubles(x: Int, h: List<Card>, self: Boolean): Int? {
        if (orphans(h)) return 13
        val open = melds[x]
        val base = split(h, 4 - open.size)
        if (base == null) return if (sevenPairs(h)) 4 + (if (self) 1 else 0) + colour(h) else null
        val sets = base.drop(1) + open.map { it.cards }
        fun pung(m: List<Card>) = id(m[0]) == id(m[1])
        var f = if (self) 1 else 0
        if (open.none { !it.closed }) f++
        if (sets.all { pung(it) }) f += 3
        if (sets.none { pung(it) } && !honour(base[0][0])) f++
        val seatWind = 10 + (x - dealer + n) % n
        for (m in sets) if (pung(m)) { if (m[0].suit == "DRAGON") f++; if (m[0].suit == "WIND") { if (m[0].rank == seatWind) f++; if (m[0].rank == 10 + round) f++ } }
        return f + colour(h + open.flatMap { it.cards })
    }
    private fun colour(all: List<Card>): Int {
        val suits = all.filter { !honour(it) }.map { it.suit }.distinct()
        return if (suits.isEmpty()) 10 else if (suits.size > 1) 0 else if (all.any { honour(it) }) 3 else 7
    }

    private fun chows(x: Int, c: Card): List<List<Card>> = if (honour(c)) emptyList() else (-2..0).mapNotNull { off ->
        val need = (0..2).map { c.rank + off + it }.filter { it != c.rank }
        need.map { r -> hands[x].firstOrNull { it.suit == c.suit && it.rank == r } ?: return@mapNotNull null }
    }
    private fun claimsFor(x: Int, c: Card): List<Opt> = buildList {
        if (wins(x, c)) add(Opt("WIN", Msg("winWith", c), strong = true))
        val same = hands[x].filter { id(it) == id(c) }
        if (same.size == 3 && wall.isNotEmpty()) add(Opt("KONG", Msg("claimKong", c)))
        if (same.size >= 2) add(Opt("PUNG", Msg("claimPung", c)))
        if (x == nextSeat(thrower)) chows(x, c).forEach { add(Opt("CHOW:${it[0].rank}:${it[1].rank}", Msg("claimChow", (it + c).sortedBy { r -> r.rank }))) }
    }

    override fun options(seat: Int): List<Opt> {
        if (asking.isNotEmpty()) return claimsFor(seat, river.last()) + Opt("NO", Msg("pass"))
        return buildList {
            if (drawn != null && wins(seat, null)) add(Opt("SELF", Msg("winSelfDrawn"), strong = true))
            if (drawn != null && wall.isNotEmpty()) {
                for (g in hands[seat].groupBy { id(it) }.values) if (g.size == 4) add(Opt("CLOSED:${g[0].id}", Msg("closedKong", g[0])))
                for (m in melds[seat]) if (m.cards.size == 3 && id(m.cards[0]) == id(m.cards[1])) hands[seat].firstOrNull { id(it) == id(m.cards[0]) }?.let { add(Opt("ADD:${it.id}", Msg("addToKong", it))) }
            }
            hands[seat].forEach { add(Opt("TOSS:${it.id}", Msg("discardCard", it), listOf(it), button = false)) }
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        if (asking.isNotEmpty()) {
            asking.removeAt(0)
            if (opt.id != "NO") claims[seat] = opt
            if (asking.isNotEmpty()) { turn = asking[0]; return }
            return settleClaims()
        }
        when (p[0]) {
            "SELF" -> finish(seat, -1)
            "CLOSED", "ADD" -> {
                val c = hands[seat].first { "${it.id}" == p[1] }
                if (p[0] == "CLOSED") { val g = hands[seat].filter { id(it) == id(c) }; take(seat, g); melds[seat] += Shown(g, closed = true) }
                else { val i = melds[seat].indexOfFirst { it.cards.size == 3 && id(it.cards[0]) == id(c) && id(it.cards[1]) == id(c) }; take(seat, listOf(c)); melds[seat][i] = Shown(melds[seat][i].cards + c) }
                log("makesKong", SeatRef(seat), c)
                pull(seat)
            }
            else -> {
                take(seat, opt.cards)
                river += opt.cards
                drawn = null
                thrower = seat
                log("discards", SeatRef(seat), opt.cards[0])
                claims.clear()
                asking += (1 until n).map { (seat + it) % n }.filter { claimsFor(it, opt.cards[0]).isNotEmpty() }
                if (asking.isEmpty()) pull(nextSeat(seat)) else turn = asking[0]
            }
        }
    }

    /** A win goes before a pung or kong, and those before a chow; between two wins the nearer Seat has it. */
    private fun settleClaims() {
        fun rank(o: Opt) = when (o.id.substringBefore(':')) { "WIN" -> 0; "PUNG", "KONG" -> 1; else -> 2 }
        val (x, o) = claims.entries.minWithOrNull(compareBy({ rank(it.value) }, { (it.key - thrower + n) % n }))?.toPair() ?: return pull(nextSeat(thrower))
        val c = river.removeAt(river.size - 1)
        if (o.id == "WIN") { hands[x] += c; return finish(x, thrower) }
        val with = if (o.id.startsWith("CHOW")) o.id.split(":").drop(1).map { r -> hands[x].first { it.suit == c.suit && it.rank == r.toInt() } } else hands[x].filter { id(it) == id(c) }.take(if (o.id == "KONG") 3 else 2)
        take(x, with)
        melds[x] += Shown((with + c).sortedBy { it.rank })
        log(when (o.id.substringBefore(':')) { "KONG" -> "makesKong"; "PUNG" -> "claimsPung"; else -> "claimsChow" }, SeatRef(x), c)
        turn = x
        drawn = null
        if (o.id == "KONG") pull(x)
    }

    private fun finish(x: Int, from: Int) {
        val f = doubles(x, hands[x], from < 0) ?: 0
        val base = 1 shl minOf(f, 6)
        for (o in 0 until n) if (o != x) { val pay = base * if (from < 0 || o == from) 2 else 1; points[o] -= pay; points[x] += pay }
        log(if (from < 0) "mahjongSelf" else "mahjongFrom", SeatRef(x), f, points[x])
        over = true
    }

    override fun table(viewer: Int) = river.takeLast(6)
    override fun status(viewer: Int) = if (asking.isNotEmpty()) Msg("claimStatus", SeatRef(turn), river.last()) else Msg("stockStatus", SeatRef(turn), wall.size)
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, melds[x].flatMap { it.cards }, Msg("cardCount", hands[x].size)) }
    override fun handView(viewer: Int) = hands[viewer].sortedWith(compareBy({ honour(it) }, { it.suit }, { it.rank }))

    /** Rough progress towards four melds and a pair. */
    private fun shape(h: List<Card>): Double {
        val left = h.toMutableList()
        var v = 0.0
        for (c in h) if (c in left) { val g = left.filter { id(it) == id(c) }; if (g.size >= 3) { v += 10; left -= g.take(3).toSet() } }
        for (c in left.sortedBy { it.rank }) if (c in left && !honour(c)) { val b = left.firstOrNull { it.suit == c.suit && it.rank == c.rank + 1 }; val d = left.firstOrNull { it.suit == c.suit && it.rank == c.rank + 2 }; if (b != null && d != null) { v += 10; left -= setOf(c, b, d) } }
        for (c in left.toList()) if (c in left) { val b = left.firstOrNull { it != c && id(it) == id(c) }; if (b != null) { v += 4; left -= setOf(c, b) } }
        for (c in left.toList()) if (c in left && !honour(c)) { val b = left.firstOrNull { it.suit == c.suit && it.rank - c.rank in 1..2 }; if (b != null) { v += if (b.rank - c.rank == 1) 3.0 else 2.2; left -= setOf(c, b) } }
        return v + left.sumOf { if (honour(it)) 0.0 else 0.3 - kotlin.math.abs(it.rank - 5) * 0.03 }
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "WIN", "SELF" -> 500.0
        "KONG", "CLOSED", "ADD" -> 30.0
        "PUNG" -> { val g = hands[seat].filter { id(it) == id(river.last()) }.take(2); shape(hands[seat] - g.toSet()) + 10 - shape(hands[seat]) - 3.0 + (if (river.last().suit == "DRAGON") 2 else 0) }
        "CHOW" -> { val r = opt.id.split(":").drop(1).map { it.toInt() }; val g = r.map { k -> hands[seat].first { it.suit == river.last().suit && it.rank == k } }; shape(hands[seat] - g.toSet()) + 10 - shape(hands[seat]) - 5.0 }
        "TOSS" -> 50.0 + shape(hands[seat] - opt.cards[0])
        else -> 0.0
    }
}

private val rummyKeys = setOf("knockThreshold", "ginBonus", "undercutBonus", "jokersWild", "requirePureSequence", "dynamicCutWild", "distinctSuitSets", "initialHandSize", "upcardSetsKnockLimit", "spadeUpcardDoublesScore",
    "hollywoodThreeColumnScoring", "deckCopies", "closeHandAllAtOnce", "tableMeldingAllowed", "winnerScoresOwnHand")
private fun closed(kind: ClosedKind, packs: (Int) -> Int = { 1 }, deck: String? = null, vararg rules: HouseRuleSpec) =
    GameSpec(packs = { _, n -> packs(n) }, deck = deck?.let { d -> { _, _ -> d } }, drops = rummyKeys, houseRules = rules.toList()) { ClosedRummyGame(it, kind) }
private val ginRules = arrayOf(
    GameRules.pick("ginBonus", 25, listOf(20, 25), "Gin Bonus", "Extra points for a hand with no deadwood."),
    GameRules.pick("undercutBonus", 25, listOf(10, 20, 25), "Undercut Bonus", "Extra points for beating or tying the Player who knocked."),
    GameRules.flag("bigGin", true, "Big Gin", "All eleven cards melded may be shown at once for 31 extra points."))
private val knockRule = GameRules.pick("knockThreshold", 10, listOf(0, 5, 7, 10), "Knock Limit", "Most deadwood a hand may hold to end the Deal. 0 means only gin ends it.")
private val closeRule = GameRules.pick("knockThreshold", 5, listOf(0, 3, 5), "Closing Limit", "Most deadwood a hand may hold to close.")

internal val closedRummyGames: Map<String, GameSpec> = mapOf(
    "gin-rummy" to closed(ClosedKind.GIN, rules = arrayOf(knockRule, *ginRules, GameRules.target(100, 0, 100, 150, 250))),
    "oklahoma-gin" to closed(ClosedKind.OKLAHOMA, rules = arrayOf(*ginRules, GameRules.flag("spadeUpcardDoublesScore", true, "Spades Double", "A Spade turned up at the start doubles the Deal."), GameRules.target(150, 100, 150, 250))),
    "hollywood-gin" to closed(ClosedKind.HOLLYWOOD, rules = arrayOf(knockRule, *ginRules, GameRules.pick("matchTarget", 100, listOf(50, 100, 150), "Column Target", "Points that close each of the three columns."))),
    "knock-rummy" to closed(ClosedKind.KNOCK, rules = arrayOf(GameRules.target(100, 0, 50, 100, 200))),
    "chinchon" to closed(ClosedKind.CHINCHON, packs = { if (it <= 4) 1 else 2 }, rules = arrayOf(closeRule, GameRules.pick("matchTarget", 100, listOf(50, 100), "Knockout Score", "A Player who goes over this is out; the last one left wins."))),
    "remigio-spanish" to closed(ClosedKind.REMIGIO, packs = { if (it <= 4) 2 else 3 }, rules = arrayOf(closeRule, GameRules.pick("matchTarget", 100, listOf(50, 100), "Knockout Score", "A Player who goes over this is out; the last one left wins."))),
    "queen-city-rum" to closed(ClosedKind.QUEEN_CITY, packs = { if (it <= 4) 1 else 2 }, rules = arrayOf(GameRules.target(0, 0, 200, 500))),
    "indian-rummy" to closed(ClosedKind.INDIAN, packs = { if (it <= 3) 2 else 3 }, rules = arrayOf(GameRules.target(201, 0, 101, 201))),
    "hand-rummy-levant" to closed(ClosedKind.HAND, packs = { 2 }, rules = arrayOf(GameRules.pick("dealsPerMatch", 5, listOf(3, 5, 7), "Deals Per Match", "How many Deals decide the Match."))),
    "mahjong-card-rummy" to GameSpec(drops = rummyKeys, houseRules = listOf(GameRules.pick("minimumFan", 0, listOf(0, 1, 3), "Fewest Doubles To Win", "Doubles a hand needs before it may be shown."), GameRules.target(0, 0, 50, 100))) { MahjongCardGame(it) }
)
