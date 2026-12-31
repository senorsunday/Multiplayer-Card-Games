package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Hearts and Leekha: pass cards, then keep the penalty cards out of your tricks. */
class HeartsGame(s: GameSetup, private val leekha: Boolean) : TrickGame(s) {
    private val pack = if (leekha) s.deck.toMutableList() else evenDeck(s.deck, n)
    private val count = if (n > 4) 2 else 3
    /** How far to the left the cards go this Deal; 0 keeps them. Leekha always passes to the right. */
    private val step: Int = if (leekha) n - 1 else if (!rule("passCards", true)) 0 else when (s.dealNumber % if (n % 2 == 0) 4 else 3) { 1 -> 1; 2 -> n - 1; 3 -> n / 2; else -> 0 }
    private var stage = if (step > 0) "PASS" else "PLAY"
    private val given = arrayOfNulls<List<Card>>(n)
    private var broken = false

    init { dealAll(pack); if (step > 0) turn = nextSeat(dealer) else begin() }

    private fun queen(c: Card) = c.suit == "SPADES" && c.rank == 12
    private fun ten(c: Card) = c.suit == "DIAMONDS" && c.rank == 10
    private val jack = !leekha && rule("jackOfDiamonds", false)
    override fun pip(c: Card) = when { c.suit == "HEARTS" -> 1; queen(c) -> 13; leekha && ten(c) -> 10; jack && c.suit == "DIAMONDS" && c.rank == 11 -> -10; else -> 0 }

    private fun begin() {
        stage = "PLAY"
        // Hearts opens with the lowest club; in Leekha the Player after the dealer leads.
        turn = if (leekha) nextSeat(dealer) else { val low = hands.flatten().filter { it.suit == "CLUBS" }.minBy { it.rank }; hands.indexOfFirst { low in it } }
    }

    override val phase get() = if (stage == "PASS") GamePhase.PASSING else GamePhase.PLAYING
    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        if (trick.isEmpty()) {
            if (leekha) return h
            if (tricksPlayed == 0) return h.filter { it.suit == "CLUBS" }.minBy { it.rank }.let { listOf(it) }
            return if (broken) h else h.filter { it.suit != "HEARTS" }.ifEmpty { h }
        }
        val same = h.filter { it.suit == ledSuit }
        if (same.isNotEmpty()) return same
        // Out of the suit led, the two big cards have to go at the first chance.
        if (leekha) return h.filter { queen(it) || ten(it) }.ifEmpty { h }
        return if (tricksPlayed == 0) h.filter { pip(it) <= 0 }.ifEmpty { h } else h
    }

    private fun pass(cards: List<Card>, button: Boolean) = Opt("PASS", Msg("passCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "PASS") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "PASS") (if (cards.size == count && hands[seat].containsAll(cards)) listOf(pass(cards, false)) else emptyList()) else super.match(seat, cards)
    override fun options(seat: Int) = if (stage == "PASS") listOf(pass(hands[seat].sortedByDescending { danger(seat, it) }.take(count), true)) else cardOpts(seat)
    private fun danger(x: Int, c: Card): Double {
        val low = hands[x].count { it.suit == c.suit && it.rank < 9 }
        return c.rank * 0.5 + when { queen(c) -> if (low < 4) 20.0 else 2.0; ten(c) && leekha -> if (low < 3) 18.0 else 2.0; c.suit == "SPADES" && c.rank > 12 -> 12.0; c.suit == "HEARTS" -> 3.0; else -> 0.0 } - low * 0.6
    }

    override fun apply(seat: Int, opt: Opt) {
        if (stage == "PLAY") { val c = opt.cards.single(); if (c.suit == "HEARTS") broken = true; return playTo(seat, c) }
        given[seat] = opt.cards
        log("passesCards", SeatRef(seat), SeatRef((seat + step) % n), count)
        turn = nextSeat(seat)
        if (given.any { it == null }) return
        for (x in 0 until n) take(x, given[x]!!)
        for (x in 0 until n) hands[(x + step) % n] += given[x]!!
        begin()
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for (x in 0 until n) points[x] = pipsOf(x)
        if (leekha) {
            // The first pair with a Player at 101 loses together.
            val total = (0 until n).map { s.scores[it] + points[it] }
            val end = rule("matchTarget", 101)
            if (end > 0 && total.max() >= end) { val a = total[0] + total[2]; val b = total[1] + total[3]; val hit0 = maxOf(total[0], total[2]) >= end; val hit1 = maxOf(total[1], total[3]) >= end; crown(if (hit0 && hit1 && a == b) listOf(0, 1, 2, 3) else if (if (hit0 && hit1) a < b else hit1) listOf(0, 2) else listOf(1, 3)) }
            return
        }
        val moon = (0 until n).firstOrNull { x -> captured[x].count { it.suit == "HEARTS" } == 13 && captured[x].any { queen(it) } } ?: return
        log("shootsMoon", SeatRef(moon))
        if (rule("shootTheMoonMode", "ADD_OTHERS") == "ADD_OTHERS") for (x in 0 until n) points[x] += if (x == moon) -26 else 26 else points[moon] -= 52
    }

    override val lowerWins get() = true
    override val target: Int? get() = if (leekha) null else super.target
    override fun trickNote(x: Int) = Msg("pointsNote", pipsOf(x))
    override fun allies(a: Int, b: Int) = a == b || leekha && a % 2 == b % 2
    override fun status(viewer: Int) = if (stage == "PASS") Msg("passToStatus", SeatRef(turn), count, SeatRef((turn + step) % n)) else super.status(viewer)
    override fun appetite(seat: Int) = -1.0
    override val trickBase get() = 0.5
    override fun value(seat: Int, opt: Opt, rng: Random) = if (stage == "PASS") 0.0 else super.value(seat, opt, rng).let { v -> val c = opt.cards.single(); if (trick.isEmpty() && (c.suit == "SPADES" && c.rank >= 12 || leekha && c.suit == "DIAMONDS" && c.rank >= 10)) v - 8 else v }
}

/** Briscola, Bisca and Brisca: no need to follow, a trump turned up under the stock, 120 points in the pack. */
class BriscolaGame(s: GameSetup, private val kind: Kind) : TrickGame(s) {
    enum class Kind { BRISCOLA, BISCA, BRISCA }
    private val ten = if (kind == Kind.BISCA) 7 else 3
    // Three Players leave one worthless Two out.
    private val stock = if (n == 3) s.deck.toMutableList().also { d -> d.remove(d.first { it.rank == 2 }) } else s.deck.toMutableList()
    private val up: Card
    private var swapped = false
    override val teams = if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null

    init {
        dealFrom(stock, rule("startingHand", 3))
        up = stock.removeAt(stock.size - 1)
        stock.add(0, up)
        trumps = up.suit
        log("trumpTurned", up)
        turn = nextSeat(dealer)
    }

    override fun pip(c: Card) = when (c.rank) { 1 -> 11; ten -> 10; 10 -> 4; 9 -> 3; 8 -> 2; else -> 0 }
    override fun power(c: Card) = when (c.rank) { 1 -> 14; ten -> 13; else -> c.rank }
    // The exhausted pack brings suit following back only by house rule.
    override val mustFollow get() = kind == Kind.BISCA && stock.isEmpty() && rule("followAtEnd", false)
    private val swapRank get() = if (stock[0].rank in 3..6) 2 else 7
    override fun options(seat: Int) = cardOpts(seat) + (if (kind == Kind.BRISCA && !swapped && stock.size > 1 && tricksPlayed > 0 && trick.isEmpty() && stock[0].rank != 7 && stock[0].rank != 2) hands[seat].filter { it.suit == trumps && it.rank == swapRank }.map { Opt("SWAP", Msg("swapFor", it, stock[0])) } else emptyList())

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "SWAP") {
            val seven = hands[seat].first { it.suit == trumps && it.rank == swapRank }
            log("swapsFor", SeatRef(seat), seven, stock[0])
            hands[seat] -= seven
            hands[seat] += stock[0]
            stock[0] = seven
            swapped = true
            return
        }
        playTo(seat, opt.cards.single())
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (stock.isNotEmpty()) { for (i in 0 until n) if (stock.isNotEmpty()) hands[(winner + i) % n] += stock.removeAt(stock.size - 1); return }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val sides = teams ?: (0 until n).map { listOf(it) }
        val got = sides.map { t -> t.sumOf { pipsOf(it) } }
        val best = got.indices.filter { got[it] == got.max() }
        if (best.size > 1) { log("noWinner"); return }
        val w = best[0]
        val k = if (kind != Kind.BISCA) 1 else if (sides[w].sumOf { tricks[it] } == tricksPlayed) 4 else if (got[w] >= 91) 2 else 1
        for (x in sides[w]) points[x] = k
        log("winsWithPoints", sides[w].map { SeatRef(it) }, got[w])
    }

    override fun table(viewer: Int) = (if (stock.isNotEmpty()) listOf(stock[0]) else emptyList()) + super.table(viewer)
    override fun piles(viewer: Int) = listOfNotNull(stock.firstOrNull()?.let { CardPile(listOf(it), Msg("pileTrump")) })
    override val unit get() = "wins"
    override fun trickNote(x: Int) = Msg("pointsNote", pipsOf(x))
    override fun status(viewer: Int) = Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!))
    override val trickBase get() = 0.5
    override fun value(seat: Int, opt: Opt, rng: Random) = if (opt.id == "SWAP") 9.0 else opt.cards.single().let { c -> if (trick.isEmpty()) -pip(c) * 1.0 - (if (isTrump(c)) 4.0 else 0.0) - c.rank * 0.1 else rate(seat, c) - (if (isTrump(c)) pip(c) * 0.3 + 1 else 0.0) }
}

/** Sueca: ten cards each, partners, the Seven second to the Ace. */
class SuecaGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private var extra = s.carry.toIntOrNull() ?: 0
    init { val shown = s.deck.first(); trumps = shown.suit; dealAll(s.deck.toMutableList()); log("trumpTurned", shown); turn = nextSeat(dealer) }
    override fun pip(c: Card) = when (c.rank) { 1 -> 11; 7 -> 10; 10 -> 4; 9 -> 3; 8 -> 2; else -> 0 }
    override fun power(c: Card) = when (c.rank) { 1 -> 14; 7 -> 13; else -> c.rank }
    override fun options(seat: Int) = cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) = playTo(seat, opt.cards.single())
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val got = teams[0].sumOf { pipsOf(it) }
        // Sixty each: the next Deal is worth one more.
        if (got == 60) { extra++; log("noWinner"); return }
        val side = if (got > 60) 0 else 1
        val high = maxOf(got, 120 - got)
        val k = (if (teams[side].sumOf { tricks[it] } == 10) 4 else if (high >= 91) 2 else 1) + extra
        extra = 0
        for (x in teams[side]) points[x] = k
        log("winsWithPoints", teams[side].map { SeatRef(it) }, high)
    }
    override fun carryOut() = "$extra"
    override val unit get() = "wins"
    override fun trickNote(x: Int) = Msg("pointsNote", pipsOf(x))
    override fun status(viewer: Int) = Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!))
    override val trickBase get() = 1.0
}

/** Tute and Tute Cabrero: beat the trick when you can, and sing King and Knight of a suit after winning one. */
class TuteGame(s: GameSetup, private val cabrero: Boolean) : TrickGame(s) {
    private val stock = if (n == 3) s.deck.toMutableList().also { d -> d.remove(d.first { it.rank == 2 }) } else s.deck.toMutableList()
    private val draws = n == 2
    private val sung = HashMap<String, Int>()
    private var maySing = -1
    override val teams = if (n == 4 && !cabrero) listOf(listOf(0, 2), listOf(1, 3)) else null

    init {
        if (draws) {
            dealFrom(stock, 8)
            val up = stock.removeAt(stock.size - 1)
            stock.add(0, up)
            trumps = up.suit
            log("trumpTurned", up)
        } else { trumps = stock[0].suit; log("trumpTurned", stock[0]); dealAll(stock) }
        turn = nextSeat(dealer)
    }

    override fun pip(c: Card) = when (c.rank) { 1 -> 11; 3 -> 10; 10 -> 4; 9 -> 3; 8 -> 2; else -> 0 }
    override fun power(c: Card) = when (c.rank) { 1 -> 14; 3 -> 13; else -> c.rank }
    private val strict get() = stock.isEmpty()
    override val mustFollow get() = strict
    override val mustHead get() = true
    override val mustTrump get() = true
    override val mustOvertrump get() = true
    private fun has(x: Int, su: String, r: Int) = hands[x].any { it.suit == su && it.rank == r }

    override fun options(seat: Int): List<Opt> = buildList {
        addAll(cardOpts(seat))
        if (maySing == seat && trick.isEmpty()) for (su in listOf("COINS", "CUPS", "SWORDS", "BATONS")) if (su !in sung && has(seat, su, 10) && has(seat, su, 9)) add(Opt("SING:$su", Msg("singMarriage", SuitRef(su), if (su == trumps) 40 else 20)))
        if (maySing == seat && trick.isEmpty()) for (r in listOf(10, 9)) if (hands[seat].count { it.rank == r } == 4) add(Opt("TUTE", Msg("declareTute"), strong = true))
        if (draws && stock.size > 1 && maySing == seat && trick.isEmpty()) hands[seat].firstOrNull { it.suit == trumps && it.rank == (if (stock[0].rank in 3..7 && stock[0].rank != 3) 2 else 7) && stock[0].rank != 2 && stock[0].rank != 7 }?.let { add(Opt("SWAP", Msg("swapFor", it, stock[0]))) }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "SING" -> { val su = opt.id.substringAfter(':'); sung[su] = seat; maySing = -1; log("singsMarriage", SeatRef(seat), SuitRef(su), if (su == trumps) 40 else 20) }
            "TUTE" -> { log("declaresTute", SeatRef(seat)); over = true; if (cabrero) for (x in 0 until n) { if (x != seat) points[x] = 1 } else for (x in side(seat)) points[x] = 1 }
            "SWAP" -> { val low = hands[seat].first { it.suit == trumps && (it.rank == 7 || it.rank == 2 && stock[0].rank in 4..6) }; log("swapsFor", SeatRef(seat), low, stock[0]); hands[seat] -= low; hands[seat] += stock[0]; stock[0] = low }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun side(x: Int) = teams?.first { x in it } ?: listOf(x)
    private fun total(x: Int) = pipsOf(x) + sung.entries.filter { it.value == x }.sumOf { if (it.key == trumps) 40 else 20 as Int } + if (over && x == last) 10 else 0
    private var last = -1

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        maySing = winner
        if (stock.isNotEmpty()) for (i in 0 until n) hands[(winner + i) % n] += stock.removeAt(stock.size - 1)
        if (hands.any { it.isNotEmpty() }) return
        over = true
        if (cabrero) {
            val none = (0 until n).filter { tricks[it] == 0 }
            val t = (0 until n).map { total(it) }
            // Taking nothing at all beats the table; otherwise only the highest and the lowest escape.
            val safe = none.ifEmpty { (0 until n).filter { t[it] == t.max() || t[it] == t.min() } }
            for (x in 0 until n) if (x !in safe) { points[x] = 1; log("takesStrike", SeatRef(x), t[x]) }
            return
        }
        val sides = teams ?: (0 until n).map { listOf(it) }
        val got = sides.map { q -> q.sumOf { total(it) } }
        val best = got.indices.filter { got[it] == got.max() }
        val w = if (best.size > 1) sides.indexOfFirst { last in it } else best[0]
        for (x in sides[w]) points[x] = 1
        log("winsWithPoints", sides[w].map { SeatRef(it) }, got[w])
    }

    override fun table(viewer: Int) = (if (stock.isNotEmpty()) listOf(stock[0]) else emptyList()) + super.table(viewer)
    override fun piles(viewer: Int) = listOfNotNull(stock.firstOrNull()?.let { CardPile(listOf(it), Msg("pileTrump")) })
    override val unit get() = if (cabrero) "pts" else "wins"
    override val lowerWins get() = cabrero
    override fun trickNote(x: Int) = Msg("pointsNote", total(x))
    override fun status(viewer: Int) = Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!))
    override val trickBase get() = 1.0
    /** In Cabrero a poor hand dives for the bottom until it takes points. */
    override fun appetite(seat: Int): Double {
        if (!cabrero) return 1.0
        val strong = hands[seat].sumOf { if (it.suit == trumps) 2.0 else if (it.rank == 1 || it.rank == 3) 1.5 else 0.0 } + total(seat) * 0.25
        return if (strong >= 40.0 / n - 1) 1.0 else -1.0
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) { "SING" -> if (appetite(seat) > 0) 20.0 + (if (opt.id.endsWith(trumps!!)) 5 else 0) else -20.0; "TUTE" -> 99.0; "SWAP" -> 15.0; else -> super.value(seat, opt, rng) }
}

/** Tressette: no trumps, Threes and Twos on top, Aces a full point and pictures a third. */
class TressetteGame(s: GameSetup) : TrickGame(s) {
    private val stock = if (n == 3) s.deck.toMutableList().also { d -> d.remove(d.first { it.rank == 4 }) } else s.deck.toMutableList()
    override val teams = if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    private val spoken = HashSet<Int>()
    private var last = -1

    init { if (n == 2) dealFrom(stock, 10) else dealAll(stock); turn = nextSeat(dealer) }

    override fun power(c: Card) = when (c.rank) { 3 -> 14; 2 -> 13; 1 -> 12; else -> c.rank }
    /** Thirds of a point. */
    override fun pip(c: Card) = when (c.rank) { 1 -> 3; 2, 3, 8, 9, 10 -> 1; else -> 0 }
    /** Ace, Two and Three of a suit, or three or four Aces, Twos or Threes. */
    private fun claims(x: Int): Int {
        val h = hands[x]
        return h.groupBy { it.suit }.values.count { g -> (1..3).all { r -> g.any { it.rank == r } } } * 3 + (1..3).sumOf { r -> h.count { it.rank == r }.let { if (it >= 3) it else 0 } }
    }
    override fun options(seat: Int): List<Opt> = cardOpts(seat) + if (n != 2 && tricksPlayed == 0 && seat !in spoken && rule("declarations", true) && claims(seat) > 0) listOf(Opt("CLAIM", Msg("declareCombos", claims(seat)), strong = true)) else emptyList()
    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "CLAIM") { spoken += seat; val k = claims(seat); for (x in side(seat)) points[x] += k; log("declaresCombos", SeatRef(seat), k); return }
        playTo(seat, opt.cards.single())
    }
    private fun side(x: Int) = teams?.first { x in it } ?: listOf(x)

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        if (stock.isNotEmpty()) for (i in 0 until n) { val x = (winner + i) % n; val c = stock.removeAt(stock.size - 1); hands[x] += c; log("takesCard", SeatRef(x), c) }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for (t in teams ?: (0 until n).map { listOf(it) }) { val k = t.sumOf { pipsOf(it) } / 3 + if (last in t) 1 else 0; for (x in t) points[x] += k; log("scoresTotal", t.map { SeatRef(it) }, k) }
    }

    override fun trickNote(x: Int) = Msg("thirdsNote", pipsOf(x) / 3, pipsOf(x) % 3)
    override val trickBase get() = 0.6
    override fun gain(c: Card) = pip(c) * 1.2
    override fun value(seat: Int, opt: Opt, rng: Random) = if (opt.id == "CLAIM") 50.0 else super.value(seat, opt, rng)
}

/** Manille: the Ten is best, and only what a side takes above half of the sixty points counts. */
class ManilleGame(s: GameSetup) : TrickGame(s) {
    override val teams = if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    /** Two Players also use cards on the table; playing one uncovers the card below it. */
    private val open = List(n) { mutableListOf<Card>() }
    private val under = HashMap<Int, Card>()
    private var choosing = true
    private var none = false

    init {
        val d = if (n == 3) s.deck.without { it.rank == 7 && it.suit in setOf("CLUBS", "SPADES") } else s.deck.toMutableList()
        if (n == 2) {
            dealFrom(d, 8)
            for (x in 0..1) repeat(4) { val low = d.removeAt(d.size - 1); val c = d.removeAt(d.size - 1); under[c.id] = low; hands[x] += c; open[x] += c }
        } else dealAll(d)
        turn = dealer
    }

    override fun pip(c: Card) = when (c.rank) { 10 -> 5; 14 -> 4; 13 -> 3; 12 -> 2; 11 -> 1; else -> 0 }
    override fun power(c: Card) = if (c.rank == 10) 15 else c.rank
    private fun friendWins(x: Int) = trick.isNotEmpty() && allies(x, trick[winningIndex(trick)].first)
    override val mustHead get() = !friendWins(turn)
    override val mustTrump get() = !friendWins(turn)
    override val mustOvertrump get() = !friendWins(turn)
    override val phase get() = if (choosing) GamePhase.BIDDING else GamePhase.PLAYING
    override fun options(seat: Int): List<Opt> = if (choosing) plainSuits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) } + Opt("TRUMP:NONE", Msg("noTrumpDouble")) else cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) {
        if (!choosing) return playTo(seat, opt.cards.single())
        choosing = false
        trumps = opt.id.substringAfter(':').takeIf { it != "NONE" }
        none = trumps == null
        if (none) log("playsNoTrump", SeatRef(seat)) else log("makesTrumps", SeatRef(seat), SuitRef(trumps!!))
        turn = nextSeat(dealer)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        for ((x, c) in cards) if (open[x].remove(c)) under.remove(c.id)?.let { hands[x] += it; open[x] += it; log("turnsUp", SeatRef(x), it) }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val sides = teams ?: (0 until n).map { listOf(it) }
        val par = if (n == 3) 20 else 30
        for (t in sides) { val got = t.sumOf { pipsOf(it) }; if (got > par) { val k = (got - par) * if (none) 2 else 1; for (x in t) points[x] = k; log("scoresTotal", t.map { SeatRef(it) }, k) } }
    }

    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (n == 2 && r.seat != viewer) SeatRow(r.seat, r.cards + (open[r.seat] - r.cards.toSet()), r.note) else r }
    override fun trickNote(x: Int) = Msg("pointsNote", pipsOf(x))
    override fun status(viewer: Int) = if (choosing) Msg("choosesTrumps", SeatRef(turn)) else trumps?.let { Msg("trumpStatus", SeatRef(turn), SuitRef(it)) } ?: Msg("turnOf", SeatRef(turn))
    override val trickBase get() = 1.0
    override fun gain(c: Card) = pip(c) * 1.5
    override fun value(seat: Int, opt: Opt, rng: Random): Double = if (choosing) opt.id.substringAfter(':').let { t -> if (t == "NONE") hands[seat].count { it.rank == 10 } * 2.5 + hands[seat].count { it.rank == 14 } * 1.2 - 1.5 else hands[seat].filter { it.suit == t }.sumOf { 1.6 + power(it) * 0.05 } } else super.value(seat, opt, rng)
}

/** Sixty-Six and Schnapsen: count to 66 in your head, marry King and Queen, and close the stock when you dare. */
class SixtySixGame(s: GameSetup, private val schnapsen: Boolean) : TrickGame(s) {
    private val cross = n == 4
    private val idle = if (n == 3) dealer else -1
    override val teams = if (cross) listOf(listOf(0, 2), listOf(1, 3)) else null
    private val stock = (if (schnapsen) s.deck.without { it.rank == 9 } else s.deck.toMutableList())
    private val married = IntArray(n)
    /** Seat that closed the stock and the tricks its opponent had then. */
    private var closer = -1
    private var closedOn = 0
    private var bonus = 0
    private var last = -1
    private val low = if (schnapsen) 11 else 9

    init {
        if (cross) { trumps = stock[0].suit; log("trumpTurned", stock[0]); dealAll(stock) } else {
            repeat(if (schnapsen) 5 else 6) { for (i in 1..n) { val x = (dealer + i) % n; if (x != idle) hands[x] += stock.removeAt(stock.size - 1) } }
            val up = stock.removeAt(stock.size - 1)
            stock.add(0, up)
            trumps = up.suit
            log("trumpTurned", up)
        }
        turn = nextSeat(dealer)
    }

    override fun plays(seat: Int) = seat != idle
    private fun foe(x: Int) = (0 until n).first { it != x && it != idle }
    override fun pip(c: Card) = schnapsenPips(c)
    private fun schnapsenPips(c: Card) = schafkopfPips(c)
    override fun power(c: Card) = tenHigh(c)
    private val strict get() = stock.isEmpty() || closer >= 0
    override val mustFollow get() = strict
    override val mustHead get() = true
    override val mustTrump get() = true
    override val mustOvertrump get() = true
    private fun score(x: Int) = if (cross) teams!!.first { x in it }.sumOf { pipsOf(it) } else pipsOf(x) + (if (tricks[x] > 0) married[x] else 0) + bonus * (if (x == last) 1 else 0)

    override fun options(seat: Int): List<Opt> = buildList {
        val lead = trick.isEmpty()
        for (c in legal(seat)) {
            add(cardOpt(c))
            if (lead && !cross && c.rank in 12..13 && hands[seat].any { it.suit == c.suit && it.rank == 25 - c.rank }) add(Opt("WED:${c.id}", Msg("marryWith", c, if (c.suit == trumps) 40 else 20), listOf(c), button = true))
        }
        if (cross || !lead) return@buildList
        if (!strict && stock.size >= 3) {
            add(Opt("CLOSE", Msg("closeStock")))
            hands[seat].firstOrNull { it.suit == trumps && it.rank == low }?.let { if (stock[0].rank != low) add(Opt("SWAP", Msg("swapFor", it, stock[0]))) }
        }
        if (tricks[seat] > 0) add(Opt("CLAIM", Msg("claimSixtySix")))
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "CLOSE" -> { closer = seat; closedOn = tricks[foe(seat)]; log("closesStock", SeatRef(seat)) }
            "SWAP" -> { val c = hands[seat].first { it.suit == trumps && it.rank == low }; log("swapsFor", SeatRef(seat), c, stock[0]); hands[seat] -= c; hands[seat] += stock[0]; stock[0] = c }
            "CLAIM" -> { log("claimsSixtySix", SeatRef(seat), score(seat)); if (score(seat) >= 66) win(seat) else fail(seat) }
            else -> {
                if (opt.id.startsWith("WED")) {
                    val k = if (opt.cards[0].suit == trumps) 40 else 20
                    married[seat] += k
                    log("declaresMarriage", SeatRef(seat), SuitRef(opt.cards[0].suit), k)
                    if (tricks[seat] > 0 && score(seat) >= 66) { log("claimsSixtySix", SeatRef(seat), score(seat)); return win(seat) }
                }
                playTo(seat, opt.cards.single())
            }
        }
    }

    private fun pay(x: Int, k: Int) {
        over = true
        points[x] = k
        // With three Players the dealer sits out and scores the same as the winner.
        if (idle >= 0) points[idle] = k
        log("winsHand", listOfNotNull(SeatRef(x), idle.takeIf { it >= 0 }?.let { SeatRef(it) }))
    }
    private fun win(x: Int) {
        val y = foe(x)
        if (closer == y) return fail(y)
        val theirs = if (closer == x) closedOn else tricks[y]
        pay(x, if (theirs == 0) 3 else if (score(y) < 33) 2 else 1)
    }
    /** A wrong claim, or a stock closed without reaching 66, hands the opponent two points, or three if they had no trick. */
    private fun fail(x: Int) = pay(foe(x), if ((if (closer == x) closedOn else tricks[foe(x)]) == 0) 3 else 2)

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        if (!strict) { hands[winner] += stock.removeAt(stock.size - 1); hands[foe(winner)] += stock.removeAt(stock.size - 1); return }
        if (hands.any { it.isNotEmpty() }) return
        if (cross) {
            over = true
            val t = teams!!
            val got = t.map { q -> q.sumOf { pipsOf(it) } + if (winner in q) 10 else 0 }
            if (got[0] == got[1]) { log("noWinner"); return }
            val w = if (got[0] > got[1]) 0 else 1
            for (x in t[w]) points[x] = if (got[1 - w] == 0) 3 else if (got[1 - w] < 33) 2 else 1
            log("winsWithPoints", t[w].map { SeatRef(it) }, got[w])
            return
        }
        if (closer >= 0) return if (score(closer) >= 66) win(closer) else fail(closer)
        // The last trick decides in Schnapsen; in Sixty-Six it is worth ten.
        if (schnapsen) return win(winner)
        bonus = 10
        val best = (0 until n).filter { it != idle }.maxBy { score(it) }
        if (score(best) == score(foe(best))) { log("noWinner"); over = true } else win(best)
    }

    override fun table(viewer: Int) = (if (stock.isNotEmpty() && closer < 0) listOf(stock[0]) else emptyList()) + super.table(viewer)
    override fun piles(viewer: Int) = listOfNotNull(stock.firstOrNull()?.let { CardPile(listOf(it), Msg("pileTrump")) })
    override fun rows(viewer: Int) = super.rows(viewer).filter { it.seat != idle }
    override fun trickNote(x: Int): Msg? = Msg("tricksNote", tricks[x])
    override fun status(viewer: Int) = if (viewer != idle && !cross) Msg("countStatus", SeatRef(turn), SuitRef(trumps!!), score(viewer)) else Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!))
    override val trickBase get() = 1.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "CLAIM" -> if (score(seat) >= 66) 99.0 else -99.0
        "SWAP" -> 40.0
        "WED" -> 30.0 + (if (opt.cards[0].suit == trumps) 5 else 0) - opt.cards[0].rank * 0.1
        "CLOSE" -> (score(seat) + hands[seat].sumOf { c -> if (isTrump(c)) pip(c) + 5.0 else if (c.rank == 14) 14.0 else 0.0 }).let { if (it >= 68) 12.0 else -30.0 }
        else -> opt.cards.single().let { c -> if (trick.isEmpty() && !strict) -pip(c) * 1.0 - (if (isTrump(c)) 5 else 0) - (if (c.rank in 12..13 && hands[seat].any { it.suit == c.suit && it.rank == 25 - c.rank }) 6 else 0) else rate(seat, c) }
    }
}

/** Bura and Kozel: lead several cards of one suit, and beat every one of them or throw as many away. */
class PackLeadGame(s: GameSetup, private val kozel: Boolean) : TableGame(s) {
    private val size = if (kozel) 4 else 3
    private val stock = s.deck.toMutableList()
    private val trumpSuit: String
    private val piles = List(n) { mutableListOf<Card>() }
    private val won = IntArray(n)
    /** Plays of this round: Seat, cards, and whether they beat the best so far (face up). */
    private val plays = mutableListOf<Triple<Int, List<Card>, Boolean>>()
    private var last: List<Triple<Int, List<Card>, Boolean>> = emptyList()
    private var pot = s.carry.toIntOrNull() ?: 0
    override val teams = if (kozel && n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null

    init {
        dealFrom(stock, size)
        val up = stock.removeAt(stock.size - 1)
        stock.add(0, up)
        trumpSuit = up.suit
        log("trumpTurned", up)
        if (!kozel) for (x in 0 until n) { points[x]--; pot++ }
        turn = nextSeat(dealer)
        lead(turn)
    }

    private fun shokha(c: Card) = kozel && c.suit == "SPADES" && c.rank == 6
    private fun pip(c: Card) = if (shokha(c)) 0 else schafkopfPips(c)
    private fun beats(c: Card, b: Card) = when { shokha(c) -> true; shokha(b) -> false; c.suit == b.suit -> tenHigh(c) > tenHigh(b); else -> c.suit == trumpSuit }
    private fun beatsAll(cards: List<Card>, best: List<Card>): Boolean {
        if (best.isEmpty()) return cards.isEmpty()
        return cards.any { c -> beats(c, best[0]) && beatsAll(cards - c, best.drop(1)) }
    }
    private fun best() = plays.last { it.third }

    /** Holdings that seize the lead, best first: 3 Moskva or three Aces, 2 cards of one suit. */
    private fun combo(x: Int): Int {
        val h = hands[x]
        if (h.size < size) return 0
        if (kozel) {
            if (h.all { it.rank == 14 || it.rank == 10 || shokha(it) } && h.any { it.rank == 14 }) return 3
            return if (h.filter { !shokha(it) }.map { it.suit }.toSet().size == 1) 2 else 0
        }
        if (h.all { it.suit == trumpSuit }) return 4
        if (h.all { it.rank == 14 }) return 3
        return if (h.map { it.suit }.toSet().size == 1) 2 else 0
    }

    private fun lead(from: Int) {
        turn = from
        val order = (0 until n).map { (from + it) % n }
        val x = order.maxBy { combo(it) }
        val k = combo(x)
        if (k == 4) { log("showsBura", SeatRef(x)); return takePot(x) }
        if (k >= 2 && x != from) { log("seizesLead", SeatRef(x), Msg(if (k == 3) (if (kozel) "moskva" else "threeAces") else "molodka")); turn = x }
        // Hands can run empty at different times only when the pack is gone.
        if (hands[turn].isEmpty()) finish()
    }

    private fun takePot(x: Int) { points[x] += pot; log("winsPot", SeatRef(x), pot); pot = 0; over = true }
    private fun sets(h: List<Card>, k: Int): List<List<Card>> = if (k == 0) listOf(emptyList()) else h.indices.flatMap { i -> sets(h.drop(i + 1), k - 1).map { listOf(h[i]) + it } }

    override fun options(seat: Int): List<Opt> {
        val h = hands[seat]
        if (plays.isEmpty()) {
            val leads = (1..h.size).flatMap { k -> sets(h, k) }.filter { c -> c.filter { !shokha(it) }.map { it.suit }.toSet().size <= 1 || kozel && c.size == 4 && combo(seat) == 3 }
            return leads.map { Opt("PLAY:" + it.joinToString("-") { c -> "${c.id}" }, Msg("playCards", it), it, button = false) } + if (!kozel && won[seat] > 0) listOf(Opt("CLAIM", Msg("claimThirtyOne"))) else emptyList()
        }
        return sets(h, minOf(h.size, plays[0].second.size)).map { Opt("PLAY:" + it.joinToString("-") { c -> "${c.id}" }, Msg("playCards", it), it, button = false) }
    }

    private fun taken(x: Int) = piles[x].sumOf { pip(it) }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "CLAIM") {
            log("claimsThirtyOne", SeatRef(seat), taken(seat))
            if (taken(seat) >= 31) return takePot(seat)
            // A wrong claim doubles the pot for the next Deal.
            points[seat] -= pot
            pot *= 2
            over = true
            return
        }
        if (plays.isEmpty()) last = emptyList()
        take(seat, opt.cards)
        val up = plays.isEmpty() || opt.cards.size == plays[0].second.size && beatsAll(opt.cards, best().second)
        plays += Triple(seat, opt.cards, up)
        if (up) log("playsCards", SeatRef(seat), opt.cards) else log("throwsDown", SeatRef(seat), opt.cards.size)
        if (plays.size < n) { turn = nextSeat(seat); return }
        val w = best().first
        piles[w] += plays.flatMap { it.second }
        won[w]++
        log("winsTrick", SeatRef(w))
        last = plays.toList()
        finishTrick(last.flatMap { p -> p.second.map { p.first to it } }, w)
        plays.clear()
        while (stock.isNotEmpty() && hands.any { it.size < size }) for (i in 0 until n) { val x = (w + i) % n; if (stock.isNotEmpty() && hands[x].size < size) hands[x] += stock.removeAt(stock.size - 1) }
        lead(w)
    }

    private fun finish() {
        over = true
        if (!kozel) { log("potStays", pot); return }
        val sides = teams ?: (0 until n).map { listOf(it) }
        val got = sides.map { t -> t.sumOf { taken(it) } }
        val top = got.max()
        val tied = got.count { it == top } > 1
        val floor = if (sides.size == 2) 31 else 21
        for ((i, t) in sides.withIndex()) {
            val k = if (got[i] == top) (if (tied) 2 else 0) else if (t.sumOf { won[it] } == 0) 6 else if (got[i] >= floor) 2 else 4
            for (x in t) points[x] = k
            if (k > 0) log("getsMarks", t.map { SeatRef(it) }, k)
        }
    }

    override fun carryOut() = if (kozel) "" else "$pot"
    override val unit get() = if (kozel) "pts" else "chips"
    override val lowerWins get() = kozel
    override val target: Int? get() = if (kozel) super.target else null
    override val trump get() = trumpSuit
    override fun table(viewer: Int) = (if (stock.isNotEmpty()) listOf(stock[0]) else emptyList()) + plays.flatMapIndexed { i, p -> if (p.third) p.second else p.second.mapIndexed { j, c -> faceDown(50 + i * 5 + j, c) } }
    override fun piles(viewer: Int) = listOfNotNull(stock.firstOrNull()?.let { CardPile(listOf(it), Msg("pileTrump")) })
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, plays.ifEmpty { last }.filter { it.first == x }.flatMap { p -> if (p.third) p.second else p.second.mapIndexed { j, c -> faceDown(70 + x * 5 + j, c) } }, if (x == viewer) Msg("pointsNote", taken(x)) else Msg("tricksNote", won[x])) }
    override fun status(viewer: Int) = if (kozel) Msg("trumpStatus", SeatRef(turn), SuitRef(trumpSuit)) else Msg("potStatus", SeatRef(turn), pot)
    override fun handView(viewer: Int): List<Card> = hands[viewer].sortedWith(compareBy({ it.suit == trumpSuit }, { it.suit }, { tenHigh(it) }))

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "CLAIM") return if (taken(seat) >= 31) 99.0 else -99.0
        val c = opt.cards
        val cost = c.sumOf { pip(it) * 1.0 + (if (it.suit == trumpSuit) 6.0 else 0.0) + if (shokha(it)) 12.0 else 0.0 }
        if (plays.isEmpty()) return c.size * 5.0 - cost * 0.5
        val takes = beatsAll(c, best().second)
        val pal = teams != null && best().first % 2 == seat % 2
        val pot = plays.sumOf { p -> p.second.sumOf { if (p.third) pip(it) else 2 } }
        return if (takes && !pal) 3.0 + pot + c.sumOf { pip(it) } - cost * 0.5 else if (pal && !takes) c.sumOf { pip(it) } * 0.6 - cost * 0.3 else -cost
    }
}

/** Piquet: exchange, declare point, sequences and sets, then play twelve tricks; six Deals to a Match. */
class PiquetGame(s: GameSetup) : TrickGame(s) {
    private val talon = s.deck.toMutableList().let { d -> dealFrom(d, 12); d }
    private val elder = 1 - dealer
    private var stage = "DRAW"
    private var early = IntArray(2)
    private var piqued = false
    private var last = -1

    init { turn = elder; for (x in listOf(elder, dealer)) if (hands[x].none { it.rank in 11..13 }) { early[x] += 10; log("scoresFor", SeatRef(x), 10, Msg("carteBlanche")) } }

    override val phase get() = if (stage == "DRAW") GamePhase.PASSING else GamePhase.PLAYING
    private val room get() = if (turn == elder) 5 else talon.size
    private fun swap(cards: List<Card>, button: Boolean) = Opt("DRAW", if (cards.isEmpty()) Msg("standPat") else Msg("exchangeCards", cards.size), cards, button = button)
    private fun okay(x: Int, k: Int) = k <= room && (k >= 1 || x == dealer)
    override fun selectable(seat: Int) = if (stage == "DRAW") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (stage == "DRAW") (1..room).toSet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "DRAW") (if (okay(seat, cards.size) && hands[seat].containsAll(cards)) listOf(swap(cards, false)) else emptyList()) else super.match(seat, cards)
    private fun junk(x: Int): List<Card> {
        val h = hands[x]
        val keep = plainSuits.maxBy { su -> h.filter { it.suit == su }.sumOf { 10 + it.rank } }
        return h.sortedBy { c -> c.rank * 1.0 + (if (c.suit == keep) 12 else 0) + (if (c.rank >= 10 && h.count { it.rank == c.rank } >= 3) 6 else 0) + (if (c.rank == 14) 6 else 0) }.take(room)
    }

    override fun options(seat: Int): List<Opt> = if (stage == "DRAW") listOf(swap(junk(seat), true)) else cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) {
        if (stage != "DRAW") {
            val c = opt.cards.single()
            if (trick.isEmpty()) mark(seat, 1)
            return playTo(seat, c)
        }
        take(seat, opt.cards)
        repeat(opt.cards.size) { hands[seat] += talon.removeAt(talon.size - 1) }
        log("exchanges", SeatRef(seat), opt.cards.size)
        if (seat == elder) { turn = dealer; if (talon.isEmpty()) declare() } else declare()
    }

    private fun mark(x: Int, k: Int) {
        points[x] += k
        // Thirty points before the other side has scored at all: pique.
        if (x == elder && !piqued && stage == "PLAY" && points[x] in 30..59 && points[1 - x] == 0) { piqued = true; points[x] += 30; log("scoresFor", SeatRef(x), 30, Msg("pique")) }
    }

    private fun runs(x: Int): List<Pair<Int, Int>> = plainSuits.flatMap { su ->
        val r = hands[x].filter { it.suit == su }.map { it.rank }.sortedDescending()
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0
        while (i < r.size) { var j = i; while (j + 1 < r.size && r[j + 1] == r[j] - 1) j++; if (j - i + 1 >= 3) out += j - i + 1 to r[i]; i = j + 1 }
        out
    }
    private fun sets(x: Int) = (10..14).map { r -> hands[x].count { it.rank == r } to r }.filter { it.first >= 3 }
    private fun pips(c: Card) = if (c.rank == 14) 11 else minOf(10, c.rank)
    private fun point(x: Int): Pair<Int, Int> = plainSuits.map { su -> hands[x].filter { it.suit == su }.let { g -> g.size to g.sumOf { pips(it) } } }.maxWith(compareBy({ it.first }, { it.second }))

    /** Point, sequence and set each go to the better hand alone; equal holdings score for nobody. */
    private fun declare() {
        stage = "PLAY"
        turn = elder
        val got = early.copyOf()
        fun better(a: Pair<Int, Int>?, b: Pair<Int, Int>?): Int { val c = compareValuesBy(a ?: (0 to 0), b ?: (0 to 0), { it.first }, { it.second }); return if (c > 0) elder else if (c < 0) dealer else -1 }
        better(point(elder), point(dealer)).let { x -> if (x >= 0) { val k = point(x).first; got[x] += k; log("scoresFor", SeatRef(x), k, Msg("pointName")) } }
        val order = compareBy<Pair<Int, Int>>({ it.first }, { it.second })
        better(runs(elder).maxWithOrNull(order), runs(dealer).maxWithOrNull(order)).let { x -> if (x >= 0) { val k = runs(x).sumOf { if (it.first >= 5) it.first + 10 else it.first }; got[x] += k; log("scoresFor", SeatRef(x), k, Msg("sequences")) } }
        better(sets(elder).maxWithOrNull(order), sets(dealer).maxWithOrNull(order)).let { x -> if (x >= 0) { val k = sets(x).sumOf { if (it.first == 4) 14 else 3 as Int }; got[x] += k; log("scoresFor", SeatRef(x), k, Msg("setsName")) } }
        for (x in 0..1) if (got[x] >= 30 && got[1 - x] == 0) { got[x] += 60; piqued = true; log("scoresFor", SeatRef(x), 60, Msg("repique")) }
        for (x in 0..1) points[x] = got[x]
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        if (cards[0].first != winner) mark(winner, 1)
        if (hands.any { it.isNotEmpty() }) return
        mark(winner, 1)
        over = true
        val w = if (tricks[0] > tricks[1]) 0 else if (tricks[1] > tricks[0]) 1 else -1
        if (w >= 0) { val k = if (tricks[w] == 12) 40 else 10; points[w] += k; log("scoresFor", SeatRef(w), k, Msg(if (k == 40) "capot" else "mostTricksWhy")) }
        val deals = rule("dealsPerMatch", 6)
        if (deals > 0 && s.dealNumber >= deals) crownBest()
    }

    override val target: Int? get() = null
    override fun value(seat: Int, opt: Opt, rng: Random) = if (stage == "DRAW") 0.0 else super.value(seat, opt, rng)
    override fun status(viewer: Int) = if (stage == "DRAW") Msg("exchangeStatus", SeatRef(turn)) else super.status(viewer)
}

private val wins = GameRules.target(3, 1, 2, 3, 5, 0)

internal val pointTrickGames: Map<String, GameSpec> = mapOf(
    "hearts" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(100, 50, 100, 0), GameRules.flag("passCards", true, "Pass Cards", "Players pass cards left, right and across before play, then keep them every last Deal of the cycle."),
        GameRules.pick("shootTheMoonMode", "ADD_OTHERS", listOf("ADD_OTHERS", "SUBTRACT_SELF"), "Shoot the Moon", "Add 26 to the others, or take 26 off the shooter."), GameRules.flag("jackOfDiamonds", false, "Jack of Diamonds", "The Jack of Diamonds takes 10 points off."))) { HeartsGame(it, false) },
    "leekha-levant" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(101, 51, 101, 151, 0))) { HeartsGame(it, true) },
    "briscola" to GameSpec(drops = staleTrickKeys, houseRules = listOf(wins)) { BriscolaGame(it, BriscolaGame.Kind.BRISCOLA) },
    "bisca" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(4, 2, 4, 0), GameRules.pick("startingHand", 3, listOf(3, 7, 9), "Starting Hand", "Cards each Player holds."),
        GameRules.flag("followAtEnd", false, "Follow at the End", "Once the stock is gone Players have to follow suit."))) { BriscolaGame(it, BriscolaGame.Kind.BISCA) },
    "cacho-brisca-puerto-rico" to GameSpec(drops = staleTrickKeys, houseRules = listOf(wins)) { BriscolaGame(it, BriscolaGame.Kind.BRISCA) },
    "sueca" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(4, 4, 10, 0))) { SuecaGame(it) },
    "tute" to GameSpec(drops = staleTrickKeys, houseRules = listOf(wins)) { TuteGame(it, false) },
    "tute-cabrero" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(4, 3, 4, 5, 0))) { TuteGame(it, true) },
    "tressette" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(21, 11, 21, 31, 0), GameRules.flag("declarations", true, "Declarations", "Ace, Two and Three of a suit score 3 points; three or four Aces, Twos or Threes score 3 or 4."))) { TressetteGame(it) },
    "manille" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(100, 50, 100, 200, 0))) { ManilleGame(it) },
    "sixty-six" to GameSpec(deck = { _, n -> if (n == 4) "stripped-32" else "stripped-24" }, drops = staleTrickKeys, houseRules = listOf(GameRules.target(7, 7, 11, 0))) { SixtySixGame(it, false) },
    "schnapsen" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(7, 7, 11, 0))) { SixtySixGame(it, true) },
    "bura-thirty-one" to GameSpec(drops = staleTrickKeys + "targetScore") { PackLeadGame(it, false) },
    "kozel-ukrainian" to GameSpec(drops = staleTrickKeys + "targetScore", houseRules = listOf(GameRules.target(12, 6, 12, 0))) { PackLeadGame(it, true) },
    "piquet" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.pick("dealsPerMatch", 6, listOf(4, 6, 0), "Deals per Match", "Deals before the Match ends. 0 plays on until you stop."))) { PiquetGame(it) }
)
