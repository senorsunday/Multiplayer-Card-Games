package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Shared by the Jack-and-Nine games: trumps run J 9 A 10 K Q 8 7, and melds in hand count. */
abstract class JassGame(s: GameSetup) : AuctionGame(s) {
    /** Every suit ranks as a trump suit (All Trumps). */
    protected var allTrumps = false
    protected open val suits: List<String> get() = plainSuits
    protected fun ranksAsTrump(c: Card) = allTrumps || c.suit == trumps
    override fun power(c: Card): Int = if (ranksAsTrump(c)) when (c.rank) { 11 -> 30; 9 -> 29; else -> tenHigh(c) } else tenHigh(c)
    override fun pip(c: Card): Int = if (ranksAsTrump(c)) when (c.rank) { 11 -> 20; 9 -> 14; else -> schafkopfPips(c) } else schafkopfPips(c)
    protected fun friendWins(x: Int) = trick.isNotEmpty() && allies(x, trick[winningIndex(trick)].first)
    override val mustTrump get() = !friendWins(turn)
    override val mustOvertrump get() = true
    override fun legal(seat: Int): List<Card> {
        val led = ledSuit ?: return hands[seat]
        if (!allTrumps) return super.legal(seat)
        val same = hands[seat].filter { it.suit == led }
        return same.filter { beats(it, trick[winningIndex(trick)].second) }.ifEmpty { same.ifEmpty { hands[seat] } }
    }

    /** A meld: its worth, how it compares (kind, then rank), and its cards. */
    protected class Meld(val worth: Int, val order: Int, val cards: List<Card>)

    protected fun runsOf(h: List<Card>): List<List<Card>> = suits.flatMap { su ->
        val r = h.filter { it.suit == su }.sortedBy { it.rank }
        val out = mutableListOf<List<Card>>()
        var from = 0
        for (i in 1..r.size) if (i == r.size || r[i].rank != r[i - 1].rank + 1) { if (i - from >= 3) out += r.subList(from, i); from = i }
        out
    }

    protected val meldOwner = HashMap<Int, List<Meld>>()
    /** Gives the melds to the side with the best one; a level best goes to trumps, then to the elder hand. */
    protected fun awardMelds(melds: Map<Int, List<Meld>>) {
        val best = (1..n).map { (dealer + it) % n }.filter { melds[it].orEmpty().isNotEmpty() }
            .maxByOrNull { x -> melds[x]!!.maxOf { it.order * 2 + if (it.cards[0].suit == trumps && it.cards.map { c -> c.suit }.toSet().size == 1) 1 else 0 } } ?: return
        for (x in side(best)) melds[x]?.takeIf { it.isNotEmpty() }?.let { l -> meldOwner[x] = l; for (m in l) log("showsMeld", SeatRef(x), m.cards, m.worth) }
    }

    /** King and Queen of trumps in one hand. */
    protected var pairHolder = -1
    protected fun findPair() { pairHolder = hands.indexOfFirst { h -> trumps != null && h.any { it.suit == trumps && it.rank == 12 } && h.any { it.suit == trumps && it.rank == 13 } } }
    private var pairSaid = false
    override fun playerCardPlayed(seat: Int, c: Card) { if (seat == pairHolder && c.suit == trumps && c.rank in 12..13 && !pairSaid) { pairSaid = true; log("saysBelote", SeatRef(seat)) } }

    override fun trickNote(x: Int): Msg? = if (stage != "PLAY") null else Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x))
    override val trickBase get() = 2.0
    override fun status(viewer: Int) = if (stage == "PLAY" && trumps != null) Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!)) else if (stage == "PLAY") Msg("turnOf", SeatRef(turn)) else if (stage == "BID") super.status(viewer) else Msg("choosesTrumps", SeatRef(turn))

    /** Points a hand should bring home with [t] as trumps. */
    protected fun jassHope(h: List<Card>, t: String?): Double = h.sumOf { c -> if (t != null && c.suit == t) when (c.rank) { 11 -> 26.0; 9 -> 19.0; 14 -> 15.0; 10 -> 13.0; else -> 9.0 } else when (c.rank) { 14 -> 15.0; 10 -> if (h.any { it.suit == c.suit && it.rank == 14 }) 11.0 else 5.0; 13 -> 3.0; else -> 0.0 } }
}

/** Games where a card is turned up and its suit offered round the table before the hands are filled. */
abstract class TurnUpJass(s: GameSetup) : JassGame(s) {
    protected val stock = s.deck.toMutableList()
    protected lateinit var up: Card
    protected var round = 1

    protected fun openWith(count: Int) { dealFrom(stock, count); up = stock.last(); log("trumpTurned", up); stage = "UP"; turn = nextSeat(dealer) }
    protected fun fill(size: Int) { for (i in 1..n) { val x = (dealer + i) % n; while (hands[x].size < size) hands[x] += stock.removeAt(stock.size - 1) } }
    override fun raises(seat: Int) = emptyList<String>()
    override fun bidName(id: String) = Msg("maker")
    override fun auctionWon() = Unit
    override fun table(viewer: Int) = if (stage == "UP" || stage == "NAME") listOf(up) else super.table(viewer)
    override fun status(viewer: Int) = if (stage == "UP") Msg("turnedStatus", SeatRef(turn), up) else super.status(viewer)
    protected fun namingOptions(): List<Opt> = when (stage) {
        "UP" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("TAKE", Msg("takeUp", up)))
        else -> listOf(Opt("PASS", Msg("pass"), strong = true)) + suits.filter { it != up.suit }.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
    }
}

/** Belote: take the turned card or name another suit, and score more than the other side. */
class BeloteGame(s: GameSetup) : TurnUpJass(s) {
    override val teams = if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    private var held = s.carry.toIntOrNull() ?: 0
    private var last = -1
    init { openWith(5) }

    override fun options(seat: Int) = if (stage == "PLAY") cardOpts(seat) else namingOptions()
    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> { log("passes", SeatRef(seat)); turn = nextSeat(seat); if (seat == dealer) { if (stage == "UP") stage = "NAME" else { log("allPassed"); over = true } } }
            "TAKE", "TRUMP" -> {
                man = seat
                setTrumps(seat, if (opt.id == "TAKE") up.suit else opt.id.substringAfter(':'))
                hands[seat] += stock.removeAt(stock.size - 1)
                fill(8)
                stage = "PLAY"
                turn = nextSeat(dealer)
                findPair()
                if (rule("declarations", true)) awardMelds((0 until n).associateWith { melds(it) })
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun melds(x: Int): List<Meld> {
        val h = hands[x]
        val fours = listOf(10, 12, 13, 14, 9, 11).filter { r -> h.count { it.rank == r } == 4 }.map { r -> Meld(when (r) { 11 -> 200; 9 -> 150; else -> 100 }, when (r) { 11 -> 900; 9 -> 800; else -> 700 + tenHigh(h.first { it.rank == r }) }, h.filter { it.rank == r }) }
        val used = fours.flatMap { it.cards }
        return fours + runsOf(h - used.toSet()).map { r -> Meld(when (r.size) { 3 -> 20; 4 -> 50; else -> 100 }, minOf(r.size, 5) * 100 + r.last().rank, r) }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val sides = teams ?: (0 until n).map { listOf(it) }
        fun meld(t: List<Int>) = t.sumOf { x -> meldOwner[x].orEmpty().sumOf { it.worth } }
        val sweep = sides.indexOfFirst { t -> t.sumOf { tricks[it] } == 8 }
        val card = sides.mapIndexed { i, t -> if (sweep >= 0) (if (i == sweep) 252 else 0) else t.sumOf { pipsOf(it) } + if (last in t) 10 else 0 }
        val total = sides.mapIndexed { i, t -> card[i] + meld(t) + if (pairHolder in t) 20 else 0 }
        val me = sides.indexOfFirst { man in it }
        val rival = sides.indices.filter { it != me }.maxBy { total[it] }
        if (sweep >= 0) log("capotMade", sides[sweep].map { SeatRef(it) })
        when {
            total[me] > total[rival] -> { for (i in sides.indices) give(sides[i], total[i] + if (i == me) held else 0); held = 0; log("makesContract", SeatRef(man), total[me], total[rival]) }
            // A tie leaves the taker's points for whoever wins the next Deal.
            total[me] == total[rival] -> { for (i in sides.indices) if (i != me) give(sides[i], total[i]); held += total[me]; log("tiedPoints", held) }
            else -> {
                // The taker is inside: everything but the taker's own Belote goes to the defenders.
                val keep = if (pairHolder in sides[me]) 20 else 0
                give(sides[me], keep)
                give(sides[rival], card.sum() + sides.sumOf { meld(it) } + (if (pairHolder in sides[rival]) 20 else 0) + held)
                held = 0
                log("failsContract", SeatRef(man), total[me], total[rival])
            }
        }
    }

    override fun carryOut() = "$held"
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "TAKE" -> (jassHope(hands[seat] + up, up.suit) - 50 + n) / 10
        "TRUMP" -> (jassHope(hands[seat], opt.id.substringAfter(':')) - 42) / 10
        else -> super.value(seat, opt, rng)
    }
}

/** Coinche: Belote with every card dealt and an auction in points, which the other side may double. */
class CoincheGame(s: GameSetup) : JassGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private var times = 1
    private var quiet = 0
    private var last = -1
    private val kinds = plainSuits + listOf("NONE", "ALL")
    init { dealAll(s.deck.toMutableList()); turn = nextSeat(dealer) }

    // Without trumps an Ace is worth 19, and with all trumps the values shrink, so every Deal still holds 162 points.
    override fun pip(c: Card) = when { allTrumps -> when (c.rank) { 11 -> 14; 9 -> 9; 14 -> 6; 10 -> 5; 13 -> 3; 12 -> 1; else -> 0 }; trumps == null && c.rank == 14 -> 19; else -> super.pip(c) }
    private fun level(id: String) = id.substringBefore('-').toInt()
    private fun kind(id: String) = id.substringAfter('-')
    override fun raises(seat: Int): List<String> { val from = if (bid.isEmpty()) 80 else level(bid) + 10; return ((from..160 step 10) + if (from <= 250) listOf(250) else emptyList()).flatMap { k -> kinds.map { "$k-$it" } } }
    private fun kindMsg(k: String): Any = when (k) { "NONE" -> Msg("noTrump"); "ALL" -> Msg("allTrumps"); else -> SuitRef(k) }
    override fun bidName(id: String): Msg { val m = if (level(id) == 250) Msg("capotBid", kindMsg(kind(id))) else Msg("bidPointsSuit", level(id), kindMsg(kind(id))); return if (times == 1) m else Msg(if (times == 2) "doubledContract" else "redoubledContract", m) }
    override fun auctionWon() = Unit

    override fun options(seat: Int): List<Opt> = if (stage == "PLAY") cardOpts(seat) else buildList {
        add(Opt("PASS", Msg("pass"), strong = true))
        if (man >= 0 && man % 2 != seat % 2 && times == 1) add(Opt("DOUBLE", Msg("coinche")))
        if (man >= 0 && man % 2 == seat % 2 && times == 2) add(Opt("REDOUBLE", Msg("surcoinche")))
        if (times == 1) for (b in raises(seat)) add(Opt("BID:$b", if (level(b) == 250) Msg("capotBid", kindMsg(kind(b))) else Msg("bidPointsSuit", level(b), kindMsg(kind(b)))))
    }

    override fun apply(seat: Int, opt: Opt) {
        if (stage == "PLAY") return playTo(seat, opt.cards.single())
        when (opt.id.substringBefore(':')) {
            "PASS" -> { quiet++; log("passes", SeatRef(seat)) }
            "DOUBLE" -> { times = 2; quiet = 0; log("coinches", SeatRef(seat)) }
            "REDOUBLE" -> { times = 4; log("surcoinches", SeatRef(seat)); return begin() }
            else -> { bid = opt.id.substringAfter(':'); man = seat; quiet = 0; log("bidsGame", SeatRef(seat), said(bid)) }
        }
        turn = nextSeat(seat)
        if (man < 0 && quiet == 4) { log("allPassed"); over = true } else if (man >= 0 && quiet == 3) begin()
    }

    private fun begin() {
        allTrumps = kind(bid) == "ALL"
        trumps = kind(bid).takeIf { it in plainSuits }
        log("winsAuction", SeatRef(man), said(bid))
        findPair()
        stage = "PLAY"
        turn = nextSeat(dealer)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 4)
        fun total(t: List<Int>) = t.sumOf { pipsOf(it) } + (if (last in t) 10 else 0) + if (pairHolder in t) 20 else 0
        val sweep = us.sumOf { tricks[it] } == 8
        val got = total(us)
        val made = if (level(bid) == 250) sweep else got >= level(bid) && got > total(them)
        val b = level(bid) * times
        if (made) { give(us, b + if (sweep) 250 else got); if (times == 1) give(them, total(them)) }
        else { give(them, b + 160 + if (pairHolder in them) 20 else 0); if (pairHolder in us) give(us, 20) }
        log(if (made) "makesContract" else "failsContract", SeatRef(man), got, level(bid))
    }

    override fun status(viewer: Int) = if (stage == "PLAY") Msg("contractGameStatus", SeatRef(turn), SeatRef(man), said(bid)) else Msg("auctionStatus", SeatRef(turn), if (man < 0) Msg("noBidYet") else said(bid))
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        fun est(k: String) = when (k) { "NONE" -> h.count { it.rank == 14 } * 30.0 + h.count { it.rank == 10 } * 9 - 20; "ALL" -> h.count { it.rank == 11 } * 26.0 + h.count { it.rank == 9 } * 12 - 10; else -> jassHope(h, k) + if (h.any { it.suit == k && it.rank == 11 }) 5 else -15 }
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "DOUBLE" -> if (level(bid) >= 110 && jassHope(h, kind(bid).takeIf { it in plainSuits }) > 70) 2.0 else -4.0
            "REDOUBLE" -> -4.0
            "BID" -> opt.id.substringAfter(':').let { b -> (est(kind(b)) + (if (man >= 0 && man % 2 == seat % 2 && kind(bid) == kind(b)) 45 else 30) - level(b)) / 10 - (if (man >= 0 && man % 2 == seat % 2 && level(b) > level(bid) + 10) 3 else 0) }
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Baloot: Hokom with the turned suit as trumps or Sun without, projects, doubles, and game points out of 16 or 26. */
class BalootGame(s: GameSetup) : TurnUpJass(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private var sun = false
    private var spokenNow = 0
    private var times = 1
    private var gahwa = false
    private var last = -1
    /** The Hokom bidder waiting to see whether somebody prefers Sun. */
    private var pending = -1
    init { openWith(5) }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "UP" -> buildList {
            add(Opt("PASS", Msg("pass"), strong = true))
            if (pending < 0) add(Opt("HOKOM:${up.suit}", Msg("hokom", SuitRef(up.suit))))
            add(Opt("SUN", Msg("sun")))
            // The dealer and the Player before the dealer may take Sun for the partner.
            if (pending < 0 && spokenNow >= 2) add(Opt("ASHKAL", Msg("ashkal")))
        }
        "NAME" -> listOf(Opt("PASS", Msg("pass"), strong = true)) + (if (pending < 0) plainSuits.filter { it != up.suit }.map { Opt("HOKOM:$it", Msg("hokom", SuitRef(it))) } else emptyList()) + Opt("SUN", Msg("sun"))
        "DOUBLE" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("RAISE", Msg(when (times) { 1 -> "double"; 2 -> "triple"; 3 -> "quadruple"; else -> "gahwa" })))
        else -> cardOpts(seat)
    }

    private var want: String? = null
    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "RAISE" -> {
                log("raisesStake", SeatRef(seat), Msg(when (times) { 1 -> "double"; 2 -> "triple"; 3 -> "quadruple"; else -> "gahwa" }))
                if (times == 4) { gahwa = true; return begin() }
                times++
                if (sun) return begin()
                turn = if (times % 2 == 0) man else (man + 1) % 4
            }
            "PASS" -> {
                log("passes", SeatRef(seat))
                if (stage == "DOUBLE") { if (times == 1 && seat == (man + 1) % 4) turn = (man + 3) % 4 else begin(); return }
                next(seat)
            }
            "HOKOM" -> { pending = seat; want = opt.id.substringAfter(':'); log("bidsGame", SeatRef(seat), Msg("hokom", SuitRef(want!!))); next(seat) }
            "SUN" -> { log("bidsGame", SeatRef(seat), Msg("sun")); taken(seat, seat, null) }
            "ASHKAL" -> { log("bidsGame", SeatRef(seat), Msg("ashkal")); taken((seat + 2) % 4, (seat + 2) % 4, null) }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun next(x: Int) {
        spokenNow++
        turn = nextSeat(x)
        if (spokenNow < 4) return
        if (pending >= 0) return taken(pending, pending, want)
        spokenNow = 0
        if (stage == "UP") stage = "NAME" else { log("allPassed"); over = true }
    }

    private fun taken(x: Int, gets: Int, suit: String?) {
        man = x
        sun = suit == null
        trumps = suit
        log(if (sun) "playsSun" else "playsHokom", SeatRef(man))
        hands[gets] += stock.removeAt(stock.size - 1)
        fill(8)
        findPair()
        // Sun may only be doubled when one side has passed 100 and the other has not.
        val a = s.scores[0]
        val b = s.scores[1]
        if (sun && !((a > 100) != (b > 100) && s.scores[(man + 1) % 4] <= 100)) begin() else { stage = "DOUBLE"; turn = (man + 1) % 4 }
    }

    private fun begin() { stage = "PLAY"; turn = nextSeat(dealer); awardMelds((0..3).associateWith { projects(it) }) }

    /** Projects in game points: Hokom 2, 5, 10; Sun 4, 10, 20 and 40 for four Aces. */
    private fun projects(x: Int): List<Meld> {
        val h = hands[x]
        val fours = (10..14).filter { r -> h.count { it.rank == r } == 4 }.map { r -> Meld(if (r == 14 && sun) 40 else if (sun) 20 else 10, 900 + r, h.filter { it.rank == r }) }
        val rest = h - fours.flatMap { it.cards }.toSet()
        return (fours + runsOf(rest).map { r -> Meld(when (r.size) { 3 -> if (sun) 4 else 2; 4 -> if (sun) 10 else 5; else -> if (sun) 20 else 10 }, minOf(5, r.size) * 100 + r.last().rank, r) }).sortedByDescending { it.order }.take(2)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 4)
        fun meld(t: List<Int>) = t.sumOf { x -> meldOwner[x].orEmpty().sumOf { it.worth } }
        val raw = them.sumOf { pipsOf(it) } + if (last in them) 10 else 0
        val whole = if (sun) 26 else 16
        // Hokom rounds to tens and divides by ten; Sun is worth double, so it divides by five.
        val theirs = if (sun) (if (raw % 10 == 5) raw / 5 else (raw + 5) / 10 * 2) else (raw + 4) / 10
        val sweep = if (us.sumOf { tricks[it] } == 8) us else if (them.sumOf { tricks[it] } == 8) them else null
        val card = if (sweep != null) (if (sweep == them) (if (sun) 44 else 25) else 0) else theirs
        val ours = if (sweep != null) (if (sweep == us) (if (sun) 44 else 25) else 0) else whole - theirs
        val pairUs = if (pairHolder in us) 2 else 0
        val pairThem = if (pairHolder in them) 2 else 0
        val mine = ours + meld(us) + pairUs
        val his = card + meld(them) + pairThem
        if (sweep != null) log("kaboot", sweep.map { SeatRef(it) })
        val made = mine >= his
        log(if (made) "makesContract" else "failsContract", SeatRef(man), mine, his)
        if (gahwa) champion = if (made) man else (man + 1) % 4
        if (made && times == 1) { give(us, mine); give(them, his); return }
        // The winner takes everything, multiplied when doubled; Baloot always stays with its side.
        val base = if (sweep != null) maxOf(ours, card) else whole
        val pot = base * times + (meld(us) + meld(them)) * if (times > 1) 2 else 1
        give(if (made) us else them, pot)
        give(us, pairUs)
        give(them, pairThem)
    }

    override fun status(viewer: Int) = when (stage) { "DOUBLE" -> Msg("doubleStatus", SeatRef(turn)); "PLAY" -> if (sun) Msg("sunStatus", SeatRef(turn)) else super.status(viewer); else -> Msg("turnedStatus", SeatRef(turn), up) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        fun bare(c: List<Card>) = c.count { it.rank == 14 } * 1.5 + c.count { it.rank == 10 } * 0.7 + c.count { it.rank == 13 } * 0.3
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "HOKOM" -> opt.id.substringAfter(':').let { t -> (jassHope(if (t == up.suit) h + up else h, t) - if (t == up.suit) 52 else 42) / 10 }
            "SUN" -> bare(h + up) - 3.8
            "ASHKAL" -> bare(h) - 3.6 + if (up.rank == 14 || up.rank == 10) 0.5 else 0.0
            "RAISE" -> if (sun) bare(h) - 3.5 else (jassHope(h, trumps) - (if (seat % 2 == man % 2) 105 else 85) - times * 10) / 10
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Klaverjas: the side that plays has to beat the other, and Roem is scored from the cards in each trick. */
class KlaverjasGame(s: GameSetup) : JassGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val amsterdam = rule("klaverjasStyle", "ROTTERDAM") == "AMSTERDAM"
    private var offered = plainSuits[s.rng.nextInt(4)]
    private var round = 1
    private val roem = IntArray(2)
    private var last = -1

    init { dealAll(s.deck.toMutableList()); stage = "OFFER"; turn = nextSeat(dealer); log("suitOffered", SuitRef(offered)) }

    // Rotterdam always trumps; Amsterdam may throw anything on a partner's winning card.
    override val mustTrump get() = !(amsterdam && friendWins(turn))
    override fun raises(seat: Int) = emptyList<String>()
    override fun bidName(id: String) = Msg("maker")
    override fun auctionWon() = Unit
    override fun options(seat: Int): List<Opt> = when (stage) {
        "OFFER" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("TRUMP:$offered", Msg("playThisSuit", SuitRef(offered))))
        "MUST" -> trumpOpts()
        else -> cardOpts(seat)
    }
    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> {
                log("passes", SeatRef(seat))
                turn = nextSeat(seat)
                if (seat != dealer) return
                // Two suits are offered; if nobody wants either, the eldest hand has to choose.
                if (round == 2) { stage = "MUST"; return }
                round = 2
                offered = plainSuits.filter { it != offered }[s.rng.nextInt(3)]
                log("suitOffered", SuitRef(offered))
            }
            "TRUMP" -> { man = seat; setTrumps(seat, opt.id.substringAfter(':')); stage = "PLAY"; turn = nextSeat(dealer) }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun roemOf(c: List<Card>): Int {
        if (c.map { it.rank }.toSet().size == 1) return if (c[0].rank in 10..14) 100 else 0
        val run = runsOf(c).maxOfOrNull { it.size } ?: 0
        return (if (run == 4) 50 else if (run == 3) 20 else 0) + if (c.any { it.suit == trumps && it.rank == 12 } && c.any { it.suit == trumps && it.rank == 13 }) 20 else 0
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        val r = roemOf(cards.map { it.second })
        if (r > 0) { roem[winner % 2] += r; log("scoresRoem", SeatRef(winner), r) }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val got = teams.mapIndexed { i, t -> t.sumOf { pipsOf(it) } + if (winner % 2 == i) 10 else 0 }
        val me = man % 2
        val sweep = teams.indexOfFirst { t -> t.sumOf { tricks[it] } == 8 }
        if (sweep >= 0) { roem[sweep] += 100; log("scoresPit", teams[sweep].map { SeatRef(it) }) }
        if (got[me] + roem[me] > got[1 - me] + roem[1 - me]) { for (i in 0..1) give(teams[i], got[i] + roem[i]); log("makesContract", SeatRef(man), got[me] + roem[me], got[1 - me] + roem[1 - me]) }
        else { give(teams[1 - me], 162 + roem.sum()); log("isNat", SeatRef(man)) }
        val deals = rule("dealsPerMatch", 16)
        if (deals > 0 && s.dealNumber >= deals) crownBest()
    }

    override val target: Int? get() = null
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "TRUMP" -> (jassHope(hands[seat], opt.id.substringAfter(':')) - 72) / 10
        else -> super.value(seat, opt, rng)
    }
}

/** Cape Klawerjas: a trump call round the table, Stuk and the best run declared from the hand, 500 up. */
class CapeKlawerjasGame(s: GameSetup) : JassGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    init { dealAll(s.deck.toMutableList()); stage = "NAME"; turn = nextSeat(dealer) }
    override fun raises(seat: Int) = emptyList<String>()
    override fun bidName(id: String) = Msg("maker")
    override fun auctionWon() = Unit
    // When everybody passes, the first Player has to call.
    override fun options(seat: Int) = if (stage == "PLAY") cardOpts(seat) else (if (spoken < 4) listOf(Opt("PASS", Msg("pass"), strong = true)) else emptyList()) + trumpOpts()
    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> { spoken++; log("passes", SeatRef(seat)); turn = nextSeat(seat) }
            "TRUMP" -> {
                man = seat
                setTrumps(seat, opt.id.substringAfter(':'))
                findPair()
                stage = "PLAY"
                turn = nextSeat(dealer)
                awardMelds((0..3).associateWith { x -> runsOf(hands[x]).map { r -> Meld(when (r.size) { 3 -> 20; 4 -> 50; else -> 100 }, minOf(5, r.size) * 100 + r.last().rank, r) } })
            }
            else -> playTo(seat, opt.cards.single())
        }
    }
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val card = teams.mapIndexed { i, t -> t.sumOf { pipsOf(it) } + if (winner % 2 == i) 10 else 0 }
        val extra = teams.map { t -> t.sumOf { x -> meldOwner[x].orEmpty().sumOf { it.worth } } + if (pairHolder in t) 20 else 0 }
        val me = man % 2
        if (card[me] + extra[me] > card[1 - me] + extra[1 - me]) { for (i in 0..1) give(teams[i], card[i] + extra[i]); log("makesContract", SeatRef(man), card[me] + extra[me], card[1 - me] + extra[1 - me]) }
        else { give(teams[1 - me], 162 + extra.sum()); log("isNat", SeatRef(man)) }
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "TRUMP" -> (jassHope(hands[seat], opt.id.substringAfter(':')) - 74) / 10
        else -> super.value(seat, opt, rng)
    }
}

/** Kalabrias (Bela) and Deberts: six cards, a turned trump, three more cards, and a maker who has to outscore the table. */
class KalabriasGame(s: GameSetup, private val kharkiv: Boolean) : TurnUpJass(s) {
    override val teams = if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    private val parts = s.carry.split("|")
    private var held = parts[0].toIntOrNull() ?: 0
    /** Deals without a trick; the third costs a hundred in Deberts. */
    private val bolts = parts.getOrNull(1)?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == n }?.toIntArray() ?: IntArray(n)
    private var mayAdd = false
    private val size = if (n == 4) 8 else 9
    init { openWith(6) }

    override val mustTrump get() = true
    override fun options(seat: Int): List<Opt> = when {
        stage == "PLAY" -> cardOpts(seat) + if (tricksPlayed == 0 && up.suit == trumps && up.rank != 7 && mayAdd) hands[seat].filter { it.suit == trumps && it.rank == 7 }.map { Opt("SWAP", Msg("swapFor", it, up), strong = true) } else emptyList()
        else -> namingOptions()
    }
    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> { log("passes", SeatRef(seat)); turn = nextSeat(seat); if (seat == dealer) { if (stage == "UP") stage = "NAME" else { log("allPassed"); over = true } } }
            "TAKE", "TRUMP" -> {
                man = seat
                setTrumps(seat, if (opt.id == "TAKE") up.suit else opt.id.substringAfter(':'))
                stock.removeAt(stock.size - 1)
                val whole = stock.size + 1 + hands.sumOf { it.size } - n * size
                // With four Players every card is dealt, so the maker takes the turned card.
                if (whole == 0) hands[man] += up else mayAdd = true
                fill(size)
                stage = "PLAY"
                turn = nextSeat(dealer)
                if (!mayAdd) meld()
            }
            "SWAP" -> { val seven = hands[seat].first { it.suit == trumps && it.rank == 7 }; log("swapsFor", SeatRef(seat), seven, up); hands[seat] -= seven; hands[seat] += up; up = seven; mayAdd = false }
            else -> { if (tricksPlayed == 0 && trick.isEmpty() && meldOwner.isEmpty()) meld(); playTo(seat, opt.cards.single()) }
        }
    }

    private fun meld() {
        findPair()
        // The side with the best run scores all of its runs.
        val all = (0 until n).associateWith { x -> runsOf(hands[x]).map { r -> Meld(if (r.size == 3) 20 else 50, minOf(4, r.size) * 100 + r.last().rank, r) } }
        awardMelds(all)
    }

    /** What a side has made so far; runs and Bela only count once it has taken a trick, Bela once both its cards are played. */
    private fun made(t: List<Int>) = t.sumOf { pipsOf(it) } + if (t.any { tricks[it] > 0 })
        t.sumOf { x -> meldOwner[x].orEmpty().sumOf { it.worth } } + (if (pairHolder in t && hands[pairHolder].none { it.suit == trumps && it.rank in 12..13 }) 20 else 0) else 0

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val sides = teams ?: (0 until n).map { listOf(it) }
        if (hands.any { it.isNotEmpty() }) {
            // Whoever takes a trick that brings them to the target claims the Match there and then.
            val end = target ?: return
            val t = sides.first { winner in it }
            if (kharkiv || s.scores[t[0]] + made(t) < end) return
            for (side in sides) give(side, made(side))
            champion = t[0]
            over = true
            return
        }
        over = true
        val total = sides.map { t -> made(t) + if (winner in t) 10 else 0 }
        val me = sides.indexOfFirst { man in it }
        val rival = sides.indices.filter { it != me }.maxBy { total[it] }
        when {
            total[me] > total[rival] -> { for (i in sides.indices) give(sides[i], total[i] + if (i == me) held else 0); held = 0; log("makesContract", SeatRef(man), total[me], total[rival]) }
            total[me] == total[rival] -> { for (i in sides.indices) if (i != me) give(sides[i], total[i]); held += total[me]; log("tiedPoints", held) }
            else -> { for (i in sides.indices) if (i != me) give(sides[i], total[i] + if (i == rival) total[me] + held else 0); held = 0; log("isBete", SeatRef(man)) }
        }
        if (kharkiv) for (t in sides) if (t.sumOf { tricks[it] } == 0) for (x in t) { if (++bolts[x] == 3) { points[x] -= 100; bolts[x] = 0; log("thirdBolt", SeatRef(x)) } else log("getsBolt", SeatRef(x), bolts[x]) }
    }

    override fun carryOut() = "$held|${bolts.joinToString(",")}"
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "TAKE" -> (jassHope(hands[seat], up.suit) - 58 + n * 2 + (if (hands[seat].any { it.suit == up.suit && it.rank == 7 }) 8 else 0)) / 10
        "TRUMP" -> (jassHope(hands[seat], opt.id.substringAfter(':')) - 58 + n * 2) / 10
        "SWAP" -> 50.0
        else -> super.value(seat, opt, rng)
    }
}

/** Schieber Jass: name trumps, top-down or bottom-up, or push the choice to your partner. */
class SchieberGame(s: GameSetup) : JassGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    override val suits = s.deck.map { it.suit }.distinct().sorted()
    private var upward = false
    private var pushed = false

    init { dealAll(s.deck.toMutableList()); stage = "NAME"; turn = nextSeat(dealer) }

    override fun power(c: Card) = if (upward) 20 - c.rank else if (c.suit == trumps) when (c.rank) { 11 -> 30; 9 -> 29; else -> c.rank } else c.rank
    override fun pip(c: Card) = when {
        c.suit == trumps -> when (c.rank) { 11 -> 20; 9 -> 14; else -> schafkopfPips(c) }
        trumps == null && c.rank == 8 -> 8
        upward -> when (c.rank) { 6 -> 11; 14 -> 0; else -> schafkopfPips(c) }
        else -> schafkopfPips(c)
    }

    /** Follow or trump; the Under of trumps never has to be shown, and nobody may trump lower than the trick. */
    override fun legal(seat: Int): List<Card> {
        val led = ledSuit ?: return hands[seat]
        val h = hands[seat]
        val same = h.filter { it.suit == led }
        if (led == trumps) return if (same.isEmpty() || same.all { it.rank == 11 }) h else same
        val best = trick[winningIndex(trick)].second
        val ok = (if (same.isEmpty()) h else same + h.filter { isTrump(it) }).filter { !(isTrump(it) && isTrump(best) && !beats(it, best)) }
        return ok.ifEmpty { same.ifEmpty { h } }
    }

    override fun raises(seat: Int) = emptyList<String>()
    override fun bidName(id: String) = Msg("maker")
    override fun auctionWon() = Unit
    override fun options(seat: Int): List<Opt> = if (stage == "PLAY") cardOpts(seat) else suits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) } + Opt("OBENABE", Msg("obenabe")) + Opt("UNDENUFE", Msg("undenufe")) + if (!pushed) listOf(Opt("PUSH", Msg("schieben"))) else emptyList()
    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PUSH" -> { pushed = true; log("pushes", SeatRef(seat)); turn = (seat + 2) % 4 }
            "TRUMP", "OBENABE", "UNDENUFE" -> {
                man = seat
                upward = opt.id == "UNDENUFE"
                if (opt.id.startsWith("TRUMP")) setTrumps(seat, opt.id.substringAfter(':')) else log("playsWay", SeatRef(seat), Msg(if (upward) "undenufe" else "obenabe"))
                stage = "PLAY"
                turn = nextSeat(dealer)
                findPair()
                awardMelds((0..3).associateWith { weis(it) })
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun weis(x: Int): List<Meld> {
        val h = hands[x]
        val fours = (9..14).filter { r -> h.count { it.rank == r } == 4 }.map { r -> Meld(when (r) { 11 -> 200; 9 -> 150; else -> 100 }, (when (r) { 11 -> 2000; 9 -> 1500; else -> 1000 }) + r, h.filter { it.rank == r }) }
        return fours + runsOf(h - fours.flatMap { it.cards }.toSet()).map { r -> val w = when (r.size) { 3 -> 20; 4 -> 50; else -> (r.size - 3) * 50 }; Meld(w, w * 10 + (if (upward) 14 - r[0].rank else r.last().rank), r) }
    }

    private val times get() = if (!rule("jassMultipliers", false)) 1 else if (trumps != null) suits.indexOf(trumps!!).let { if (it < 2) 1 else 2 } else 3
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for ((i, t) in teams.withIndex()) {
            var k = t.sumOf { pipsOf(it) } + if (winner % 2 == i) 5 else 0
            if (t.sumOf { tricks[it] } == 9) { k += 100; log("jassMatch", t.map { SeatRef(it) }) }
            k += t.sumOf { x -> meldOwner[x].orEmpty().sumOf { it.worth } } + if (pairHolder in t) 20 else 0
            give(t, k * times)
            log("scoresTotal", t.map { SeatRef(it) }, k * times)
        }
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "TRUMP" -> opt.id.substringAfter(':').let { t -> h.sumOf { c -> if (c.suit == t) when (c.rank) { 11 -> 3.2; 9 -> 2.4; 14 -> 1.6; else -> 1.0 } else if (c.rank == 14) 1.0 else 0.0 } }
            "OBENABE" -> h.sumOf { when (it.rank) { 14 -> 1.8; 13 -> 0.7; 12 -> 0.2; else -> 0.0 } }
            "UNDENUFE" -> h.sumOf { when (it.rank) { 6 -> 1.8; 7 -> 0.7; 8 -> 0.2; else -> 0.0 } }
            "PUSH" -> 6.2
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Thunee: call for trumps on four cards, count to 105, and pay in balls. */
class ThuneeGame(s: GameSetup) : JassGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val stock = s.deck.toMutableList()
    private var call = 0
    private var stake = ""
    private var star = -1
    private val jodhi = IntArray(2)
    private val shownPairs = HashSet<String>()
    private var asked = 0

    init { dealFrom(stock, 4); turn = nextSeat(dealer) }
    override fun power(c: Card) = when (c.rank) { 11 -> 30; 9 -> 29; else -> tenHigh(c) }
    override fun pip(c: Card) = when (c.rank) { 11 -> 30; 9 -> 20; 14 -> 11; 10 -> 10; 13 -> 3; else -> 2 }

    /** Follow suit; a lower trump than the best one may only be played when nothing else is left. */
    override fun legal(seat: Int): List<Card> {
        val led = ledSuit ?: return hands[seat]
        val h = hands[seat]
        val same = h.filter { it.suit == led }
        if (same.isNotEmpty()) return same
        val best = trick[winningIndex(trick)].second
        return if (isTrump(best)) h.filter { !isTrump(it) || beats(it, best) }.ifEmpty { h } else h
    }

    override fun raises(seat: Int) = ((call + 10)..100 step 10).map { "$it" } + if (call < 104) listOf("104") else emptyList()
    override fun bidName(id: String) = Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id == "104"
    override fun auctionWon() { call = bid.toInt(); stage = "TRUMP" }
    // With no call the Player after the dealer makes trumps for nothing.
    override fun nobodyBid() { man = nextSeat(dealer); turn = man; stage = "TRUMP" }
    override val phase get() = if (stage == "PLAY") GamePhase.PLAYING else GamePhase.BIDDING

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "TRUMP" -> trumpOpts()
        "THUNEE" -> listOf(Opt("PASS", Msg("noThunee"), strong = true), Opt("THUNEE", Msg("thunee")))
        else -> cardOpts(seat) + if (tricksPlayed == 5 && trick.isEmpty() && stake.isEmpty()) buildList {
            // Before the last trick: claim every trick, or that the other side ends below nothing.
            if (s.scores[seat] < 11 && side(seat).sumOf { tricks[it] } == 5) add(Opt("DOUBLE", Msg("thuneeDouble")))
            if (jodhi[seat % 2] > 0) add(Opt("KHANAK", Msg("khanak")))
        } else emptyList()
    }

    override fun apply(seat: Int, opt: Opt) {
        when {
            stage == "BID" -> { speak(seat, opt); if (bid.isNotEmpty()) call = bid.toInt() }
            stage == "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); dealFrom(stock, 2); stage = "THUNEE"; turn = nextSeat(dealer) }
            opt.id == "PASS" -> { asked++; turn = nextSeat(seat); if (asked == 4) { stage = "PLAY"; turn = nextSeat(man) } }
            opt.id == "THUNEE" -> { stake = "THUNEE"; star = seat; log("callsThunee", SeatRef(seat)); trumps = null; stage = "PLAY"; turn = seat }
            opt.id == "DOUBLE" || opt.id == "KHANAK" -> { stake = opt.id; star = seat; log(if (stake == "DOUBLE") "callsDouble" else "callsKhanak", SeatRef(seat)) }
            else -> { if (stake == "THUNEE" && trumps == null) setTrumps(seat, opt.cards[0].suit); playTo(seat, opt.cards.single()) }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        // King and Queen, with or without the Jack, are called after winning the first or third trick.
        if (stake != "THUNEE" && (tricksPlayed == 1 || tricksPlayed == 3)) for (x in side(winner)) for (su in plainSuits) {
            fun has(r: Int) = hands[x].any { it.suit == su && it.rank == r }
            if (has(13) && has(12) && shownPairs.add(su)) { val k = (if (su == trumps) 40 else 20) + if (has(11)) 10 else 0; jodhi[winner % 2] += k; log("callsJodhi", SeatRef(x), k) }
        }
        if (stake == "THUNEE") {
            if (winner != star) { over = true; val partner = winner == (star + 2) % 4; give(side((star + 1) % 4), if (partner) 8 else 4); log("thuneeFails", SeatRef(star)) }
            else if (hands.all { it.isEmpty() }) { over = true; give(side(star), 4); log("thuneeMade", SeatRef(star)) }
            return
        }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val t = star % 2
        if (stake == "DOUBLE") { if (winner % 2 == t) give(teams[t], 2) else give(teams[1 - t], 4); return }
        val c = 1 - man % 2
        fun count(q: Int) = teams[q].sumOf { pipsOf(it) } + (if (winner % 2 == q) 10 else -10) + jodhi[q] - jodhi[1 - q] + if (q == c) call else 0
        if (stake == "KHANAK") { if (winner % 2 == t && count(1 - t) < 0) give(teams[t], 3) else give(teams[1 - t], 4); return }
        // The side that did not make trumps has to count 105.
        val got = count(c)
        val w = if (got >= 105) c else 1 - c
        give(teams[w], if (w == c && call >= 10) 2 else 1)
        log("countsPoints", teams[c].map { SeatRef(it) }, got)
    }

    override fun status(viewer: Int) = if (stage == "THUNEE") Msg("thuneeStatus", SeatRef(turn)) else super.status(viewer)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        fun est(t: String) = hands[seat].sumOf { c -> if (c.suit == t) 14.0 + pip(c) * 0.7 else if (c.rank == 11) 14.0 else pip(c) * 0.2 }
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> (plainSuits.maxOf { est(it) } - 52 - opt.id.substringAfter(':').toInt()) / 10
            "TRUMP" -> est(opt.id.substringAfter(':'))
            "THUNEE" -> hands[seat].groupBy { it.suit }.values.maxOf { g -> val r = g.map { it.rank }; if (11 in r && 9 in r) g.size + hands[seat].count { it.rank == 11 } * 1.0 else 0.0 } - 6.4
            "DOUBLE" -> if (hands[seat].all { boss(seat, it) && isTrump(it) }) 9.0 else -9.0
            "KHANAK" -> -9.0
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Twenty-Nine: bid on four cards, keep the trump suit secret until somebody has to ask, 28 points and the last trick. */
class TwentyNineGame(s: GameSetup) : JassGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val stock = s.deck.toMutableList()
    private var secret = ""
    private var asked = -1
    private var times = 1
    private var bonus = 0
    init { dealFrom(stock, 4); turn = nextSeat(dealer) }
    override fun power(c: Card) = when (c.rank) { 11 -> 30; 9 -> 29; else -> tenHigh(c) }
    override fun pip(c: Card) = when (c.rank) { 11 -> 3; 9 -> 2; 14, 10 -> 1; else -> 0 }
    override val mustTrump get() = asked == turn
    override val mustOvertrump get() = false
    override fun raises(seat: Int) = (maxOf(16, (bid.toIntOrNull() ?: 0) + 1)..28).map { "$it" }
    override fun bidName(id: String) = Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id == "28"
    // Somebody has to play: after four passes the dealer's neighbour takes sixteen.
    override fun nobodyBid() { man = nextSeat(dealer); bid = "16"; turn = man; log("winsAuction", SeatRef(man), said(bid)); stage = "TRUMP" }
    override fun auctionWon() { stage = "TRUMP" }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "TRUMP" -> trumpOpts()
        "DOUBLE" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("RAISE", Msg(if (times == 1) "double" else "redouble")))
        else -> cardOpts(seat) + if (trumps == null && trick.isNotEmpty() && hands[seat].none { it.suit == ledSuit }) listOf(Opt("ASK", Msg("askTrump"))) else emptyList()
    }

    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "BID" -> speak(seat, opt)
            "TRUMP" -> { secret = opt.id.substringAfter(':'); log("hidesTrump", SeatRef(seat)); dealFrom(stock, 4); stage = if (rule("doubling", true)) "DOUBLE" else "PLAY"; turn = if (stage == "PLAY") nextSeat(dealer) else (man + 1) % 4 }
            "DOUBLE" -> {
                if (opt.id == "RAISE") { times *= 2; log(if (times == 2) "doubles" else "redoubles", SeatRef(seat)); if (times == 4) { stage = "PLAY"; turn = nextSeat(dealer) } else turn = man } else {
                    log("passes", SeatRef(seat))
                    if (times == 1 && seat == (man + 1) % 4) turn = (man + 3) % 4 else { stage = "PLAY"; turn = nextSeat(dealer) }
                }
            }
            else -> {
                if (opt.id == "ASK") { trumps = secret; asked = seat; log("trumpIs", SuitRef(secret)); findPair(); if (pairHolder >= 0) { val up = pairHolder % 2 == man % 2; bonus = if (up) -4 else 4; log("showsRoyal", SeatRef(pairHolder)) }; return }
                playTo(seat, opt.cards.single())
                asked = -1
            }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val got = us.sumOf { pipsOf(it) } + if (winner in us) 1 else 0
        // King and Queen of trumps move the bid by four, but never below sixteen.
        val need = (bid.toInt() + bonus).coerceIn(16, 28)
        give(us, if (got >= need) times else -times)
        log(if (got >= need) "makesContract" else "failsContract", SeatRef(man), got, need)
        val end = rule("matchTarget", 6)
        if (end > 0) { val t = s.scores[man] + points[man]; if (t >= end) champion = man else if (t <= -end) champion = (man + 1) % 4 }
    }

    override val target: Int? get() = null
    override fun status(viewer: Int) = when { stage == "DOUBLE" -> Msg("doubleStatus", SeatRef(turn)); stage == "PLAY" && trumps == null -> if (viewer == man) Msg("secretTrumpStatus", SeatRef(turn), SuitRef(secret)) else Msg("hiddenTrumpStatus", SeatRef(turn)); else -> super.status(viewer) }
    override fun gain(c: Card) = pip(c) * 3.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        fun est(t: String) = 13.0 + h.sumOf { c -> if (c.suit == t) 0.9 + pip(c) * 0.9 else if (c.rank == 11) 1.6 else 0.0 }
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> plainSuits.maxOf { est(it) } - opt.id.substringAfter(':').toInt()
            "TRUMP" -> est(opt.id.substringAfter(':'))
            "RAISE" -> if (seat % 2 != man % 2 && h.count { it.rank == 11 } >= 3) 1.0 else -3.0
            "ASK" -> if (!friendWins(seat) && (trick.sumOf { pip(it.second) } >= 1)) 5.0 else -3.0
            else -> super.value(seat, opt, rng)
        }
    }
}

internal val jassGames: Map<String, GameSpec> = mapOf(
    "belote" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(501, 501, 1000, 0), GameRules.flag("declarations", true, "Declarations", "Runs of three or more and four of a kind score for the side with the best one."))) { BeloteGame(it) },
    "belote-algerian" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(1000, 501, 1000, 0), GameRules.flag("declarations", true, "Declarations", "Runs of three or more and four of a kind score for the side with the best one."))) { BeloteGame(it) },
    "coinche" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(1000, 500, 1000, 2000, 0))) { CoincheGame(it) },
    "baloot" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(152, 52, 152, 0))) { BalootGame(it) },
    "klaverjas" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.pick("dealsPerMatch", 16, listOf(4, 8, 16, 0), "Deals per Match", "Deals before the Match ends. 0 plays on until you stop."),
        GameRules.pick("klaverjasStyle", "ROTTERDAM", listOf("ROTTERDAM", "AMSTERDAM"), "Trumping", "Rotterdam: always trump when you cannot follow. Amsterdam: not when your partner is winning the trick."))) { KlaverjasGame(it) },
    "klawerjas-sa" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(500, 500, 1000, 0))) { CapeKlawerjasGame(it) },
    "kalabrias" to GameSpec(drops = staleTrickKeys + "targetScore", houseRules = listOf(GameRules.target(501, 301, 501, 1001))) { KalabriasGame(it, false) },
    "deberts-kharkiv" to GameSpec(drops = staleTrickKeys + "targetScore", houseRules = listOf(GameRules.target(501, 301, 501, 1001))) { KalabriasGame(it, true) },
    "swiss-jass" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(2500, 1000, 2500, 0), GameRules.flag("jassMultipliers", false, "Multipliers", "Two suits count double, and playing without trumps counts three times."))) { SchieberGame(it) },
    "thunee" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(12, 6, 12, 13, 0))) { ThuneeGame(it) },
    "twenty-nine" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(6, 6, 10, 0), GameRules.flag("doubling", true, "Doubling", "The defenders may double the Deal, and the bidder may redouble."))) { TwentyNineGame(it) }
)
