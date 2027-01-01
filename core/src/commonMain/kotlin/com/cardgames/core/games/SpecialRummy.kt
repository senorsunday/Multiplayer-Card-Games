package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Khanhoo: 61 cards with one Joker; lay scoring melds, and going out ends the Deal. Only melds score. */
class KhanhooGame(s: GameSetup) : RummyBase(s) {
    private class Down(val owner: Int, val cards: List<Card>, val worth: Int)
    private val table = mutableListOf<Down>()
    private var must: Card? = null
    private var mover = nextSeat(dealer)
    private val bumpers = mutableListOf<Int>()

    init {
        var jokers = 0
        val per = s.deck.count { it.suit == "HEARTS" && it.rank == 7 } / 2
        val d = stock.filter { c -> when { c.suit == "JOKER" -> jokers++ < per; c.suit == "SPADES" -> c.rank in 11..13; else -> low(c) <= 9 } }
        stock.clear()
        stock += d
        dealFrom(stock, 15)
        hands[mover] += stock.removeAt(stock.size - 1)
        drawn = true
        turn = mover
    }

    private fun joker(c: Card) = c.suit == "JOKER"

    /** Fixed combinations as (suit, rank) lists and their points. */
    private val fixed: List<Pair<List<Pair<String, Int>>, Int>> = run {
        val royal = listOf("SPADES" to 11, "SPADES" to 12, "SPADES" to 13)
        val khan = listOf("HEARTS" to 14, "CLUBS" to 2, "DIAMONDS" to 3)
        listOf(khan + khan to 15, royal + royal to 10, khan to 5, royal to 3,
            listOf("SPADES" to 11, "DIAMONDS" to 7, "DIAMONDS" to 7) to 4, listOf("SPADES" to 12, "CLUBS" to 8, "CLUBS" to 8) to 4, listOf("SPADES" to 13, "HEARTS" to 9, "HEARTS" to 9) to 4)
    }

    /** The best score [cards] can claim as one meld; 0 when they are none. */
    private fun worth(cards: List<Card>): Int {
        val real = cards.filter { !joker(it) }
        val wild = cards.size - real.size
        if (cards.size < 3 || real.isEmpty()) return 0
        for ((need, pts) in fixed) if (need.size == cards.size) {
            val left = need.toMutableList()
            if (real.all { left.remove(it.suit to it.rank) } && left.size == wild) return pts
        }
        if (real.none { it.suit == "SPADES" }) {
            if (real.map { it.rank }.distinct().size == 1) {
                if (cards.size == 6) return 10
                if (cards.size == 3) return if (real[0].rank == 14) 1 else if (real.map { it.suit }.distinct().size == real.size) 2 else 0
            }
            val r = real.map { low(it) }.sorted()
            if (real.map { it.suit }.distinct().size == 1 && r.distinct().size == r.size && r.last() - r.first() + 1 <= cards.size && cards.size <= 9) return 1
        }
        return 0
    }

    /** Melds that can be made from [hand], optionally all holding [with]. */
    private fun candidates(hand: List<Card>, with: Card? = null): List<List<Card>> {
        val out = mutableListOf<List<Card>>()
        val j = hand.filter { joker(it) }
        fun offer(cards: List<Card>, size: Int) {
            val need = size - cards.size
            if (need in 0..minOf(1, j.size) && cards.isNotEmpty()) out += cards + j.take(need)
        }
        for ((need, _) in fixed) {
            val pool = hand.toMutableList()
            offer(need.mapNotNull { (su, r) -> pool.firstOrNull { it.suit == su && it.rank == r }?.also { pool.remove(it) } }, need.size)
        }
        val plain = hand.filter { !joker(it) && it.suit != "SPADES" }
        for (g in plain.groupBy { it.rank }.values) {
            offer(g.take(6), 6)
            offer(g.distinctBy { it.suit }.take(3), 3)
            if (g[0].rank == 14) offer(g.take(3), 3)
        }
        for (g in plain.groupBy { it.suit }.values) {
            val at = g.associateBy { low(it) }
            for (a in 1..7) for (b in a + 2..9) offer((a..b).mapNotNull { at[it] }, b - a + 1)
        }
        return out.filter { worth(it) > 0 && (with == null || with in it) }.distinctBy { c -> c.map { it.id }.toSet() }
    }

    private fun laying(cards: List<Card>, button: Boolean = true) = Opt("MELD", Msg("layMeldFor", cards, worth(cards)), cards, button = button)
    override fun selectable(seat: Int): Set<Int> = when {
        !drawn -> emptySet()
        // A card taken from the discards is melded first, with whatever goes with it. Either copy of a card will do.
        must != null -> candidates(hands[seat], must).flatten().mapTo(HashSet()) { it.suit to it.rank }
            .let { goes -> hands[seat].filter { (it.suit to it.rank) in goes || joker(it) }.mapTo(HashSet()) { it.id } }
        else -> hands[seat].mapTo(HashSet()) { it.id }
    }
    override fun status(viewer: Int) = must?.let { Msg("forcedToTake", SeatRef(turn), it) } ?: super.status(viewer)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = emptySet()
    override fun match(seat: Int, cards: List<Card>): List<Opt> = when {
        !drawn -> emptyList()
        worth(cards) > 0 && (must == null || must in cards) && hands[seat].containsAll(cards) -> listOf(laying(cards, false))
        else -> super.match(seat, cards)
    }

    override fun options(seat: Int): List<Opt> = when {
        bumpers.isNotEmpty() -> listOf(Opt("CLAIM", Msg("claimCard", discard.last()), strong = true), Opt("NO", Msg("pass")))
        !drawn -> listOfNotNull(Opt("STOCK", Msg("drawStock"), strong = true), discard.lastOrNull()?.takeIf { candidates(hands[seat] + it, it).isNotEmpty() }?.let { Opt("TAKE", Msg("takeCard", it)) })
        must != null -> candidates(hands[seat], must).sortedByDescending { worth(it) }.take(8).map { laying(it) }
        else -> candidates(hands[seat]).sortedByDescending { worth(it) }.take(8).map { laying(it) } + hands[seat].map { discardOpt(it) }
    }

    private fun bestWith(x: Int, c: Card) = candidates(hands[x] + c, c).maxOfOrNull { worth(it) } ?: 0

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "STOCK" -> { val c = draw() ?: return finish(-1); hands[seat] += c; drawn = true; log("drawsFromStock", SeatRef(seat)) }
            "TAKE", "CLAIM" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; must = c; drawn = true; bumpers.clear(); mover = seat; log("takesDiscard", SeatRef(seat), c) }
            "NO" -> { bumpers.removeAt(0); turn = bumpers.firstOrNull() ?: mover }
            "MELD" -> {
                val k = worth(opt.cards)
                take(seat, opt.cards)
                table += Down(seat, opt.cards, k)
                must = null
                log("meldsFor", SeatRef(seat), opt.cards, k)
                if (hands[seat].isEmpty()) finish(seat)
            }
            else -> {
                toss(seat, opt.cards[0])
                if (hands[seat].isEmpty()) return finish(seat)
                drawn = false
                if (++turnsTaken > n * 60) return finish(-1)
                mover = nextSeat(seat)
                // Somebody further round may bump with a better meld than the next Player could make.
                val c = discard.last()
                val first = bestWith(mover, c)
                bumpers += (2 until n).map { (seat + it) % n }.filter { bestWith(it, c) > first }.sortedByDescending { bestWith(it, c) }
                turn = bumpers.firstOrNull() ?: mover
            }
        }
    }

    private fun finish(w: Int) {
        for (d in table) points[d.owner] += d.worth
        if (w >= 0) { points[w] += 5; log("goesOut", SeatRef(w)) } else log("noWinner")
        over = true
    }

    override val target: Int? get() = rule("matchTarget", 50)
    override fun rows(viewer: Int) = table.map { SeatRow(it.owner, it.cards, Msg("pointsNote", it.worth)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "MELD" -> 50.0 + worth(opt.cards) * 3 + opt.cards.size - opt.cards.count { joker(it) }
        "TAKE", "CLAIM" -> 3.0
        "TOSS" -> opt.cards[0].let { c -> if (joker(c)) -50.0 else -hands[seat].sumOf { x -> when { x == c -> 0.0; x.rank == c.rank && x.suit != c.suit -> 2.0; x.suit == c.suit && kotlin.math.abs(low(x) - low(c)) in 1..2 -> 1.5; else -> 0.0 } } }
        else -> 0.0
    }
}

/** Zetema: 65 cards, melds scored from the hand, and thirteen rank piles where the fifth card scores a Zetema. */
class ZetemaGame(s: GameSetup) : TableGame(s) {
    private val five = n >= 5
    private val size = if (five) 5 else 6
    override val teams = when (n) { 4 -> listOf(listOf(0, 2), listOf(1, 3)); 6 -> listOf(listOf(0, 3), listOf(1, 4), listOf(2, 5)); else -> null }
    private val stock: MutableList<Card>
    private val piles = (2..14).associateWith { mutableListOf<Card>() }
    /** Cards used in this turn's meld: one of them has to be thrown. */
    private var used: List<Card>? = null
    private var drew = false
    /** The suit there are two of. */
    private val imperial = "SPADES"

    init {
        var spare = 0
        // The fifth suit stands in for the second set of spades.
        stock = s.deck.map { if (it.suit == "STARS") { spare++; it.copy(suit = imperial, code = "S" + it.code.drop(1)) } else it }.toMutableList()
        dealFrom(stock, size)
        turn = nextSeat(dealer)
        begin()
    }

    private fun begin() {
        used = null
        drew = false
        if (stock.isNotEmpty()) hands[turn] += stock.removeAt(stock.size - 1)
        drew = true
    }

    private fun score(x: Int, k: Int) { for (y in teams?.first { x in it } ?: listOf(x)) points[y] += k }

    private fun marriages(x: Int): List<Pair<Card, Card>> {
        val out = mutableListOf<Pair<Card, Card>>()
        val hand = hands[x].toMutableList()
        val open = (piles.getValue(13) + piles.getValue(12)).toMutableList()
        for (suit in listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")) while (true) {
            val hk = hand.firstOrNull { it.suit == suit && it.rank == 13 }
            val hq = hand.firstOrNull { it.suit == suit && it.rank == 12 }
            val ok = open.firstOrNull { it.suit == suit && it.rank == 13 }
            val oq = open.firstOrNull { it.suit == suit && it.rank == 12 }
            // One partner may come from the piles, but never both.
            val pair = when { hk != null && oq != null -> hk to oq; hq != null && ok != null -> ok to hq; hk != null && hq != null -> hk to hq; else -> null } ?: break
            hand.remove(pair.first); hand.remove(pair.second); open.remove(pair.first); open.remove(pair.second)
            out += pair
        }
        return out
    }

    private fun marriageWorth(m: List<Pair<Card, Card>>) = listOf(0, 10, 30, 60, 100, 150)[minOf(m.size, 5)] + if (m.size >= 5) 0 else m.count { it.first.suit == imperial } * 10

    private fun meldWorth(cards: List<Card>): Int {
        if (cards.size == 5 && cards.map { it.rank }.distinct().size == 1) return when (cards[0].rank) { 14, 5 -> 110; 11 -> 120; 12, 13 -> 130; else -> 100 }
        if (cards.size != size) return 0
        val flush = cards.map { it.suit }.distinct().size == 1
        val r = cards.map { it.rank }.sorted()
        val run = r.distinct().size == size && (r.last() - r.first() == size - 1)
        return if (run && flush) 50 else if (flush) 30 else if (run) 20 else 0
    }

    private fun melds(x: Int): List<List<Card>> {
        val h = hands[x]
        val out = mutableListOf<List<Card>>()
        h.groupBy { it.rank }.values.filter { it.size == 5 }.forEach { out += it }
        fun pick(i: Int, got: List<Card>) { if (got.size == size) { if (meldWorth(got) > 0) out += got; return }; if (i < h.size) { pick(i + 1, got + h[i]); pick(i + 1, got) } }
        pick(0, emptyList())
        return out.distinct()
    }

    override fun options(seat: Int): List<Opt> = buildList {
        val u = used
        if (u == null) {
            melds(seat).forEach { add(Opt("MELD", Msg("layMeldFor", it, meldWorth(it)), it)) }
            marriages(seat).takeIf { it.isNotEmpty() }?.let { m -> add(Opt("MARRY", Msg("declareMarriages", m.size, marriageWorth(m)), strong = true)) }
        }
        for (c in hands[seat]) if (u == null || c in u) add(Opt("TOSS:${c.id}", Msg("discardCard", c), listOf(c), button = false))
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "MELD" -> { val k = meldWorth(opt.cards); score(seat, k); used = opt.cards; log("meldsFor", SeatRef(seat), opt.cards, k); return }
            "MARRY" -> {
                val m = marriages(seat)
                val k = marriageWorth(m)
                score(seat, k)
                log("meldsFor", SeatRef(seat), m.flatMap { it.toList() }, k)
                for ((a, b) in m) for (c in listOf(a, b)) if (!hands[seat].remove(c)) piles.getValue(c.rank).remove(c)
                // Married cards leave the game, and the hand is filled up without a discard.
                while (hands[seat].size < size && stock.isNotEmpty()) hands[seat] += stock.removeAt(stock.size - 1)
            }
            else -> {
                val c = opt.cards.single()
                take(seat, opt.cards)
                val p = piles.getValue(c.rank)
                p += c
                log("discards", SeatRef(seat), c)
                if (p.size == 5) {
                    val k = when (c.rank) { 14, 5 -> 15; 11 -> 20; 12, 13 -> 50; else -> 5 }
                    score(seat, k)
                    log("zetema", SeatRef(seat), RankRef(c.rank), k)
                    p.clear()
                }
            }
        }
        if (hands.all { it.isEmpty() }) { over = true; return }
        turn = nextSeat(seat) { hands[it].isNotEmpty() || stock.isNotEmpty() }
        begin()
    }

    override val target: Int? get() = rule("matchTarget", 200)
    override fun table(viewer: Int) = piles.values.mapNotNull { it.lastOrNull() }
    override fun piles(viewer: Int) = piles.values.filter { it.isNotEmpty() }.map { CardPile(listOf(it.last()), Msg("pileCount", it.size, 5)) }
    override fun status(viewer: Int) = Msg("zetemaStatus", SeatRef(turn), stock.size, piles.filter { it.value.size == 4 }.keys.map { RankRef(it) }.ifEmpty { listOf("–") })
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("pointsNote", points[it])) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (!opt.id.startsWith("TOSS")) return 500.0 + if (opt.id == "MELD") meldWorth(opt.cards) else marriageWorth(marriages(seat))
        val c = opt.cards[0]
        val pile = piles.getValue(c.rank).size
        val h = hands[seat]
        return (if (pile == 4) 60.0 else if (pile == 3) -12.0 else 0.0) - h.count { it.suit == c.suit } * 1.5 - (if (c.rank in 12..13) 6 else 0) - h.count { it.rank == c.rank } * 1.0
    }
}

/**
 * Nepali Marriage: 21 cards from three packs. Three pure runs or triplicates earn a look at the Tiplu, whose family
 * is wild and worth points between the Players.
 */
class MarriageGame(s: GameSetup) : RummyBase(s) {
    private val tiplu: Card
    private val seen = BooleanArray(n)
    private val seven = BooleanArray(n)
    private val shown = List(n) { mutableListOf<List<Card>>() }
    /** Triplicates shown straight from the Deal, which are the only ones that score. */
    private val early = List(n) { mutableListOf<List<Card>>() }
    private var picked: Card? = null
    private val pure = MeldRules(maxRun = 3, maxSet = 3, distinctSuits = true, wild = { false })
    private val wildly: MeldRules

    init {
        dealFrom(stock, 21)
        tiplu = stock.removeAt(stock.size / 2)
        stock.add(0, tiplu)
        wildly = MeldRules(maxRun = 3, maxSet = 3, distinctSuits = true, wild = { isWild(it) })
        discard += stock.removeAt(stock.size - 1)
        for (x in 0 until n) for (t in triples(hands[x])) { early[x] += t; log("showsTunnela", SeatRef(x), t[0]) }
        turn = nextSeat(dealer)
    }

    private fun up(r: Int) = if (r == 14) 2 else r + 1
    private fun down(r: Int) = if (r == 2) 14 else r - 1
    private fun poplu(c: Card) = c.suit == tiplu.suit && c.rank == up(tiplu.rank)
    private fun jhiplu(c: Card) = c.suit == tiplu.suit && c.rank == down(tiplu.rank)
    private fun isTiplu(c: Card) = c.suit == tiplu.suit && c.rank == tiplu.rank
    private fun isWild(c: Card) = c.rank == tiplu.rank || poplu(c) || jhiplu(c)
    private fun triples(h: List<Card>) = h.groupBy { it.suit to it.rank }.values.filter { it.size == 3 }
    private fun doubles(h: List<Card>) = h.groupBy { it.suit to it.rank }.values.sumOf { it.size / 2 }

    /** Three pure runs or triplicates, if the hand has them. */
    private fun entry(h: List<Card>): List<List<Card>>? {
        val out = triples(h).take(3).toMutableList()
        val rest = (h - out.flatten().toSet()).toMutableList()
        fun runs(cards: List<Card>, need: Int): List<List<Card>>? {
            if (need == 0) return emptyList()
            for (c in cards) {
                val a = cards.firstOrNull { it.suit == c.suit && low(it) == low(c) + 1 } ?: continue
                val b = cards.firstOrNull { it.suit == c.suit && (low(it) == low(c) + 2 || low(c) == 12 && it.rank == 14) } ?: continue
                runs(cards.filter { it.suit != c.suit || low(it) > low(c) || it.rank == 14 } - setOf(c, a, b), need - 1)?.let { return listOf(listOf(c, a, b)) + it }
            }
            return null
        }
        return runs(rest.sortedWith(compareBy({ it.suit }, { low(it) })), 3 - out.size)?.let { out + it }
    }

    private val memo = HashMap<Set<Int>, Int>()
    /** Cards not yet in a combination, playing with the wilds a Seat may know. */
    private fun loose(x: Int, h: List<Card>) = memo.getOrPut(h.mapTo(HashSet()) { it.id * 2 + if (seen[x]) 1 else 0 }) { (if (seen[x]) wildly else pure).arrange(h, 700) { 1 }.second.size }

    override fun options(seat: Int): List<Opt> {
        val h = hands[seat]
        if (!drawn) return buildList {
            add(Opt("STOCK", Msg("drawStock"), strong = true))
            if (discard.isNotEmpty() && (!seven[seat] || doubles(h + discard.last()) == 8)) add(Opt("TAKE", Msg("takeCard", discard.last())))
        }
        return buildList {
            if (!seen[seat]) {
                if (entry(h) != null) add(Opt("SHOW", Msg("showPure"), strong = true))
                if (doubles(h) >= 7) add(Opt("SEVEN", Msg("showSeven"), strong = true))
            }
            for (c in h) {
                val rest = h - c
                if (seen[seat] && (if (seven[seat]) doubles(rest) >= 8 - 7 else loose(seat, rest) == 0)) add(Opt("OUT:${c.id}", Msg("goOutWith", c), listOf(c), strong = true, button = true))
                if (c != picked || h.size == 1) add(discardOpt(c))
            }
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "STOCK" -> { val c = draw() ?: return finish(-1); hands[seat] += c; drawn = true; picked = null; log("drawsFromStock", SeatRef(seat)) }
            "TAKE" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; drawn = true; picked = c; log("takesDiscard", SeatRef(seat), c) }
            "SHOW" -> { for (m in entry(hands[seat])!!) { shown[seat] += m; take(seat, m) }; seen[seat] = true; log("seesTiplu", SeatRef(seat)) }
            "SEVEN" -> {
                val pairs = hands[seat].groupBy { it.suit to it.rank }.values.filter { it.size >= 2 }.take(7).map { it.take(2) }
                for (m in pairs) { shown[seat] += m; take(seat, m) }
                seen[seat] = true
                seven[seat] = true
                log("seesTiplu", SeatRef(seat))
            }
            "OUT" -> { toss(seat, opt.cards[0]); finish(seat) }
            else -> {
                toss(seat, opt.cards[0])
                drawn = false
                picked = null
                if (++turnsTaken > n * 60) return finish(-1)
                turn = nextSeat(seat)
            }
        }
    }

    /** Points for the Tiplu family, counted only by Players who saw it. */
    private fun maal(x: Int): Int {
        if (!seen[x]) return 0
        val all = (hands[x] + shown[x].flatten())
        var t = all.count { isTiplu(it) }
        var p = all.count { poplu(it) }
        var j = all.count { jhiplu(it) }
        var sum = 0
        val weddings = minOf(t, p, j)
        sum += when (weddings) { 0 -> 0; 1 -> 10; else -> 30 }
        t -= weddings; p -= weddings; j -= weddings
        sum += listOf(0, 3, 7, 15).getOrElse(t) { 15 } + listOf(0, 2, 5, 10).getOrElse(p) { 10 } + listOf(0, 2, 5, 10).getOrElse(j) { 10 }
        for (e in early[x]) sum += when { poplu(e[0]) || jhiplu(e[0]) || isTiplu(e[0]) -> 20; e[0].rank == tiplu.rank -> 10; else -> 5 }
        return sum
    }

    private fun finish(w: Int) {
        log("tipluWas", tiplu)
        over = true
        if (w < 0) { log("noWinner"); return }
        val m = IntArray(n) { maal(it) }
        for (x in 0 until n) {
            points[x] += n * m[x] - m.sum()
            if (x != w) {
                val fee = (if (seen[x]) 3 else 10) + if (seven[w]) 5 else 0
                points[x] -= fee
                points[w] += fee
            }
        }
        log("goesOut", SeatRef(w))
    }

    override val target: Int? get() = null
    override fun status(viewer: Int) = if (seen[viewer]) Msg("tipluStatus", SeatRef(turn), tiplu) else Msg("turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).filter { shown[it].isNotEmpty() }.map { x -> SeatRow(x, shown[x].flatten()) }
    override fun reveal(seat: Int) = hands[seat] to Msg("maalNote", maal(seat))

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "OUT" -> 1000.0
            "SHOW" -> 500.0
            "SEVEN" -> 400.0
            "TAKE" -> discard.last().let { c -> if (seven[seat]) 100.0 else (loose(seat, h) - loose(seat, h + c) + 1) * 3.0 - 2.5 }
            "TOSS" -> {
                val c = opt.cards[0]
                if (seven[seat]) return -h.count { it.suit == c.suit && it.rank == c.rank } * 1.0
                if (seen[seat] && isWild(c)) return -90.0
                val near = h.sumOf { x -> if (x == c) 0.0 else if (x.suit == c.suit) when (kotlin.math.abs(low(x) - low(c))) { 0 -> 1.5; 1 -> 2.0; 2 -> 1.2; else -> 0.0 } else if (x.rank == c.rank && seen[seat]) 1.5 else 0.0 }
                -near - loose(seat, h - c) * 1.5
            }
            else -> 0.0
        }
    }
}

/**
 * Michigan Rummy: chips on the pay cards, a poker hand for its own pot, then the suits run upwards until they
 * stop. The first Player out takes the kitty.
 */
class MichiganRummyGame(s: GameSetup) : TableGame(s) {
    private enum class Pay(val on: Set<Pair<String, Int>>) {
        TEN(setOf("HEARTS" to 10)), JACK(setOf("HEARTS" to 11)), QUEEN(setOf("HEARTS" to 12)), KING(setOf("HEARTS" to 13)), ACE(setOf("HEARTS" to 14)),
        KING_QUEEN(setOf("HEARTS" to 12, "HEARTS" to 13)), EIGHT_NINE_TEN(emptySet()), KITTY(emptySet())
    }

    private val pots = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == Pay.entries.size }?.toIntArray() ?: IntArray(Pay.entries.size)
    private val widow = mutableListOf<Card>()
    private val laid = List(n) { mutableListOf<Card>() }
    private val run = mutableListOf<Card>()
    private var stage = 0
    private val asked = mutableListOf<Int>()
    private val staying = mutableListOf<Int>()
    private var pokerPot = 0
    private var suitBan = ""

    init {
        for (p in Pay.entries) { pots[p.ordinal] += n; for (x in 0 until n) points[x]-- }
        val d = s.deck.toMutableList()
        var i = 0
        // One hand more than Players: the widow.
        while (d.isNotEmpty()) { val at = i++ % (n + 1); val c = d.removeAt(d.size - 1); if (at == n) widow += c else hands[(dealer + 1 + at) % n] += c }
        turn = dealer
    }

    private fun five(cards: List<Card>) = pokerRank(if (cards.size > 9) cards.sortedByDescending { it.rank }.take(9) else cards)

    override fun options(seat: Int): List<Opt> = when (stage) {
        0 -> listOf(Opt("KEEP", Msg("keepHand"), strong = true), Opt("SWAP", Msg("takeOtherHand")))
        1 -> listOf(Opt("STAY", Msg("stayFor", STAKE), strong = true), Opt("FOLD", Msg("fold")))
        else -> hands[seat].groupBy { it.suit }.filter { it.key != suitBan || hands[seat].all { c -> c.suit == suitBan } }.values.map { g -> g.minBy { it.rank } }.map { Opt("LEAD:${it.id}", Msg("playCard", it), listOf(it), button = false) }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            0 -> {
                if (opt.id == "SWAP") { val h = hands[seat].toList(); hands[seat].clear(); hands[seat] += widow; widow.clear(); widow += h; log("tookOtherHand", SeatRef(seat)) } else log("keptHand", SeatRef(seat))
                stage = if (rule("pokerRound", true)) 1 else 2
                asked += (1..n).map { (dealer + it) % n }
                turn = nextSeat(dealer)
            }
            1 -> {
                asked.removeAt(0)
                if (opt.id == "STAY") { staying += seat; points[seat] -= STAKE; pokerPot += STAKE; log("stays", SeatRef(seat)) } else log("folds", SeatRef(seat))
                if (asked.isNotEmpty()) { turn = asked[0]; return }
                if (staying.isNotEmpty()) {
                    val top = staying.maxOf { five(hands[it]) }
                    val best = staying.filter { five(hands[it]).compareTo(top) == 0 }
                    for ((i, x) in best.withIndex()) points[x] += pokerPot / best.size + if (i < pokerPot % best.size) 1 else 0
                    log("winsPokerPot", best.map { SeatRef(it) }, pokerPot, Msg("poker${top.category.name}"))
                }
                stage = 2
                turn = nextSeat(dealer)
            }
            else -> chain(seat, opt.cards.single())
        }
    }

    private fun chain(seat: Int, first: Card) {
        run.clear()
        var who = seat
        var c = first
        while (true) {
            take(who, listOf(c))
            run += c
            laid[who] += c
            log("playsCard", SeatRef(who), c)
            pay(who)
            if (hands[who].isEmpty()) return finish(who)
            val holder = (0 until n).firstOrNull { x -> hands[x].any { it.suit == c.suit && it.rank == c.rank + 1 } } ?: break
            c = hands[holder].first { it.suit == c.suit && it.rank == c.rank + 1 }
            who = holder
        }
        log("runStops", c)
        // The next run has to be another suit.
        suitBan = c.suit
        turn = who
    }

    private fun pay(x: Int) {
        val mine = laid[x].map { it.suit to it.rank }.toSet()
        for (p in Pay.entries) {
            val won = when (p) { Pay.KITTY -> false; Pay.EIGHT_NINE_TEN -> listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS").any { su -> (8..10).all { su to it in mine } }; else -> mine.containsAll(p.on) }
            if (won && pots[p.ordinal] > 0) { points[x] += pots[p.ordinal]; log("winsPool", SeatRef(x), Msg("michigan${p.name}"), pots[p.ordinal]); pots[p.ordinal] = 0 }
        }
    }

    private fun finish(w: Int) {
        points[w] += pots[Pay.KITTY.ordinal]
        pots[Pay.KITTY.ordinal] = 0
        for (x in 0 until n) if (x != w) { points[x] -= hands[x].size; points[w] += hands[x].size }
        log("goesOut", SeatRef(w))
        over = true
    }

    override fun carryOut() = pots.joinToString(",")
    override val target: Int? get() = null
    override fun table(viewer: Int) = run.toList()
    override fun status(viewer: Int) = when (stage) { 0 -> Msg("dealerChooses", SeatRef(turn)); 1 -> Msg("pokerStage", SeatRef(turn), pokerPot); else -> Msg("michiganStatus", SeatRef(turn), pots[7]) }
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, laid[it].takeLast(5), Msg("cardCount", hands[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "KEEP" -> h.count { it.suit == "HEARTS" && it.rank >= 10 } * 2.0 + h.count { it.rank >= 12 } * 0.3
            "SWAP" -> 2.6
            "STAY" -> five(h).let { it.category.ordinal * 1.5 + (it.scoreVector.getOrNull(1) ?: 0) * 0.1 - 2.4 }
            "LEAD" -> opt.cards[0].let { c -> h.count { it.suit == c.suit } + (if (h.any { it.suit == c.suit && it.rank == c.rank + 1 }) 2 else 0) - c.rank * 0.1 }
            else -> 0.0
        }
    }

    private companion object { const val STAKE = 2 }
}

private val junk = setOf("jokersWild", "progressiveContracts", "deckCopies", "initialHandSize", "dynamicRoundWild", "progressiveRounds")
private val lastRound = GameRules.flag("finalTurns", true, "Last Turns", "When somebody goes out, everybody else still gets one turn. Off: the Deal ends at once.")
private fun buys(k: Int) = GameRules.pick("buysAllowed", k, listOf(0, 3, k, 99).distinct(), "Buys Allowed", "How often a Player may buy an unwanted discard out of turn, for one extra card.")

internal val rummyGames: Map<String, GameSpec> = mapOf(
    "contract-rummy" to GameSpec(packs = { _, n -> if (n <= 4) 2 else if (n <= 6) 3 else 4 }, drops = junk, houseRules = listOf(buys(3))) { ContractRummyGame(it, ContractKind.SHANGHAI) },
    "continental-rummy" to GameSpec(packs = { _, n -> if (n <= 4) 2 else if (n <= 6) 3 else 4 }, drops = junk + "mayIClaimsEnabled", houseRules = listOf(buys(3))) { ContractRummyGame(it, ContractKind.CONTINENTAL) },
    "kalooki" to GameSpec(packs = { _, n -> if (n <= 4) 2 else 3 }, drops = junk, houseRules = listOf(buys(3), GameRules.flag("superKalooki", true, "Super Kalooki", "Laying down and going out in one turn doubles what the others pay."))) { ContractRummyGame(it, ContractKind.KALOOKI) },
    "telefunken" to GameSpec(packs = { _, _ -> 2 }, drops = junk + setOf("dealerChoosesContract", "doublingEnabled", "buyTokensPerMatch"), houseRules = listOf(buys(7))) { ContractRummyGame(it, ContractKind.TELEFUNKEN) },
    "loba-carioca" to GameSpec(packs = { _, _ -> 2 }, drops = junk + setOf("dealerChoosesContract", "doublingEnabled"), houseRules = listOf(buys(0))) { ContractRummyGame(it, ContractKind.CARIOCA) },
    "three-thirteen" to GameSpec(packs = { _, n -> if (n <= 2) 1 else if (n <= 4) 2 else 3 }, drops = junk, houseRules = listOf(lastRound, GameRules.flag("acesFifteen", false, "Aces Cost 15", "An Ace left in the hand costs fifteen points instead of one."))) { WholeHandGame(it, ProgressiveKind.THREE_THIRTEEN) },
    "five-star-rummy" to GameSpec(packs = { _, n -> if (n <= 5) 2 else 3 }, drops = junk, houseRules = listOf(lastRound)) { WholeHandGame(it, ProgressiveKind.FIVE_STAR) },
    "pife-cacheta" to GameSpec(packs = { _, n -> if (n <= 6) 2 else 3 }, drops = junk + "viraWildcardIndicator", houseRules = listOf(GameRules.lives(5, 3, 5, 10))) { WholeHandGame(it, ProgressiveKind.PIFE) },
    "kowah" to GameSpec(packs = { _, _ -> 4 }, drops = junk + "checkiOpenDraws") { KowahGame(it) },
    "seven-bridge" to GameSpec(drops = junk + setOf("sevensMeldAlone", "chiPonDiscardClaims"), houseRules = listOf(
        GameRules.flag("sevensDouble", true, "Sevens Double", "Every 7 left in a hand doubles what it pays."), GameRules.target(200, 100, 200, 300))) { OpenRummyGame(it, OpenKind.SEVEN_BRIDGE) },
    "hoola-korean" to GameSpec(drops = junk + "sevensMeldAlone", houseRules = listOf(GameRules.flag("fourSevensInstantWin", true, "Four Sevens", "Being dealt all four 7s wins at once."))) { OpenRummyGame(it, OpenKind.HOOLA) },
    "tong-its" to GameSpec(drops = junk, houseRules = listOf(
        GameRules.flag("secretFourOfAKindBonus", true, "Secret Four Bonus", "A hidden four of a kind is worth three more from each Player."),
        GameRules.flag("sunogBurnPenalty", true, "Sunog", "A Player who never laid a meld pays one more."))) { OpenRummyGame(it, OpenKind.TONG_ITS) },
    "machiavelli-rummy" to GameSpec(packs = { _, _ -> 2 }, drops = setOf("deckCopies", "tableMeldRearrangement"), houseRules = listOf(GameRules.pick("initialHandSize", 15, listOf(10, 13, 15), "Hand Size", "Cards dealt to each Player."))) { MachiavelliGame(it) },
    "khanhoo" to GameSpec(packs = { _, n -> if (n <= 3) 2 else 4 }, deck = { _, _ -> com.cardgames.core.deck.DeckSystemIds.FRENCH_54_JOKERS }, drops = junk + setOf("distinctSuitSets", "khanhooBonuses"), houseRules = listOf(GameRules.target(50, 25, 50, 100))) { KhanhooGame(it) },
    "zetema" to GameSpec(drops = junk + setOf("thirteenRankTableau", "fiveCardZetemaScoring"), houseRules = listOf(GameRules.target(200, 200, 300))) { ZetemaGame(it) },
    "marriage-nepali" to GameSpec(packs = { _, _ -> 3 }, drops = junk + "tipluWildcardIndicator") { MarriageGame(it) },
    "michigan-rummy" to GameSpec(drops = junk + "potPayCards", houseRules = listOf(GameRules.flag("pokerRound", true, "Poker Round", "Before the runs, Players may stake two on the best poker hand."))) { MichiganRummyGame(it) }
)
