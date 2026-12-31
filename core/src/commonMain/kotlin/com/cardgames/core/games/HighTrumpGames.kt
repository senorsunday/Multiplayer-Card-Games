package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.math.abs
import kotlin.random.Random

/** Card-point games with fixed trumps: Queens and Jacks (Obers and Unters) above everything. */
abstract class CourtTrumpGame(s: GameSetup) : AuctionGame(s) {
    override fun pip(c: Card) = schafkopfPips(c)
    protected val suitOrder = mapOf("CLUBS" to 4, "SPADES" to 3, "HEARTS" to 2, "DIAMONDS" to 1)
    override fun gain(c: Card) = pip(c) * 0.9
    override val trickBase get() = 1.5
    override fun trickNote(x: Int): Msg? = if (stage != "PLAY") null else Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x))
    override fun raises(seat: Int) = emptyList<String>()
}

/** Skat: the bidding duel, the two hidden cards, suit games, Grand and Null, and values built from matadors. */
class SkatGame(s: GameSetup) : CourtTrumpGame(s) {
    private val skat = mutableListOf<Card>()
    /** The number the speaker offers next is found from this ladder of possible game values. */
    private val ladder = listOf(18, 20, 22, 23, 24, 27, 30, 33, 35, 36, 40, 44, 45, 46, 48, 50, 54, 55, 59, 60, 63, 66, 70, 72, 77, 80, 81, 84, 88, 90, 96, 99, 100, 108, 110, 117, 120, 121, 126, 130, 132, 135, 140, 143, 144, 150, 153, 154, 156, 160, 162, 165, 168, 170, 176, 180, 187, 192, 198, 204, 216, 240, 264)
    private val fore = (dealer + 1) % 3
    private val middle = (dealer + 2) % 3
    private var speaker = middle
    private var listener = fore
    private var answering = false
    private var step = -1
    private var hand = false
    private var game = ""
    private var ouvert = false
    /** 1 Schneider, 2 Schwarz announced. */
    private var announced = 0
    private var start: List<Card> = emptyList()

    init {
        val d = s.deck.toMutableList()
        dealFrom(d, 10)
        skat += d
        stage = "BID"
        turn = speaker
    }

    private val isNull get() = game == "NULL"
    override fun suitOf(c: Card) = if (game.isEmpty() || isNull || c.rank != 11) c.suit else "TRUMP"
    private fun top() = game == "GRAND"
    override val ledSuit: String? get() = super.ledSuit
    private fun under(c: Card, g: String) = when { g == "NULL" -> c.rank; c.rank == 11 -> 40 + suitOrder.getValue(c.suit); else -> tenHigh(c) }
    override fun power(c: Card) = under(c, game)
    private fun trumpish(c: Card) = !isNull && game.isNotEmpty() && (c.rank == 11 || c.suit == game)
    override fun beats(c: Card, best: Card) = if (trumpish(c) && trumpish(best)) power(c) > power(best) else if (trumpish(c)) true else !trumpish(best) && c.suit == best.suit && power(c) > power(best)
    override fun legal(seat: Int): List<Card> {
        val led = trick.firstOrNull()?.second ?: return hands[seat]
        return hands[seat].filter { if (trumpish(led)) trumpish(it) else !trumpish(it) && it.suit == led.suit }.ifEmpty { hands[seat] }
    }

    override val trump: String? get() = game.takeIf { it in plainSuits }
    private val nextNumber get() = ladder[step + 1]
    override fun bidName(id: String) = Msg("bidPoints", ladder[maxOf(0, step)])
    override fun auctionWon() = Unit
    override val buryCount get() = 2
    override fun buryPlan(seat: Int): List<Card> {
        val g = bestGame(hands[seat]).first
        return hands[seat].sortedByDescending { c -> if (g == "NULL") c.rank * 1.0 else if (c.rank == 11 || c.suit == g) -20.0 else (if (c.rank == 14) -9.0 else pip(c) * 1.0) - hands[seat].count { it.suit == c.suit && it.rank != 11 } * 3 }.take(2)
    }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> if (answering) listOf(Opt("HOLD", Msg("holdBid", ladder[step]), strong = true), Opt("PASS", Msg("pass"))) else listOf(Opt("SAY", Msg("bidPoints", nextNumber)), Opt("PASS", Msg("pass"), strong = true))
        "SKAT" -> listOf(Opt("LOOK", Msg("takeSkat"), strong = true), Opt("HAND", Msg("playHand")))
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        "GAME" -> buildList {
            for (g in plainSuits) { add(Opt("GAME:$g", Msg("suitGame", SuitRef(g)))) }
            add(Opt("GAME:GRAND", Msg("grandGame")))
            add(Opt("GAME:NULL", Msg("nullGame")))
            add(Opt("GAME:NULL:OPEN", Msg("nullOuvert")))
            if (hand) {
                for (g in plainSuits + "GRAND") { add(Opt("GAME:$g:1", Msg("withSchneider", if (g == "GRAND") Msg("grandGame") else SuitRef(g)))); add(Opt("GAME:$g:2", Msg("withSchwarz", if (g == "GRAND") Msg("grandGame") else SuitRef(g)))); add(Opt("GAME:$g:3", Msg("withOuvert", if (g == "GRAND") Msg("grandGame") else SuitRef(g)))) }
            }
        }
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "SAY" -> { step++; man = seat; log("bidsPoints", SeatRef(seat), ladder[step]); if (listener < 0) won(seat) else { answering = true; turn = listener } }
            "HOLD" -> { log("holdsBid", SeatRef(seat), ladder[step]); man = seat; answering = false; turn = speaker; if (step + 1 >= ladder.size) out(speaker) }
            "PASS" -> { log("passes", SeatRef(seat)); out(seat) }
            "LOOK" -> { hands[seat] += skat; skat.clear(); stage = "BURY" }
            "HAND" -> { hand = true; stage = "GAME"; log("playsHandGame", SeatRef(seat)) }
            "BURY" -> { take(seat, opt.cards); skat += opt.cards; stage = "GAME" }
            "GAME" -> {
                game = p[1]
                val x = p.getOrNull(2)
                ouvert = x == "OPEN" || x == "3"
                announced = when (x) { "1" -> 1; "2", "3" -> 2; else -> 0 }
                start = hands[seat] + skat
                log("bidsGame", SeatRef(seat), gameName())
                stage = "PLAY"
                turn = fore
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun gameName(): Msg = when { game == "NULL" -> Msg(if (ouvert) "nullOuvert" else "nullGame"); game == "GRAND" -> Msg("grandGame"); game.isEmpty() -> Msg("noBidYet"); else -> Msg("suitGame", SuitRef(game)) }

    /** One side of the duel drops out; the dealer then takes on the winner. */
    private fun out(x: Int) {
        passed[x] = true
        answering = false
        val rest = (0..2).filter { !passed[it] }
        if (x != dealer && !passed[dealer] && rest.size == 2) { listener = rest.first { it != dealer }; speaker = dealer; turn = dealer; return }
        if (rest.isEmpty()) { log("allPassed"); over = true; return }
        val w = rest[0]
        // The last one left still has to say a number if nobody did.
        if (man < 0) { speaker = w; listener = -1; turn = w; return }
        won(w)
    }
    private fun won(w: Int) { man = w; for (x in 0..2) passed[x] = x != w; log("winsAuction", SeatRef(w), ladder[step]); turn = w; stage = "SKAT" }

    /** Unbroken top trumps held, or missing, from the Jack of Clubs down. */
    private fun matadors(cards: List<Card>, g: String): Int {
        val all = s.deck.filter { it.rank == 11 || it.suit == g }.sortedByDescending { under(it, g) }
        val with = all[0] in cards
        return all.takeWhile { (it in cards) == with }.size
    }
    private fun base(g: String) = when (g) { "GRAND" -> 24; "CLUBS" -> 12; "SPADES" -> 11; "HEARTS" -> 10; else -> 9 }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (isNull) { if (winner != man && hands.any { it.isNotEmpty() }) return } else if (hands.any { it.isNotEmpty() }) return
        over = true
        val got = pipsOf(man) + skat.sumOf { pip(it) }
        val need = ladder[step]
        var made: Boolean
        var value: Int
        if (isNull) {
            made = tricks[man] == 0
            value = if (ouvert) (if (hand) 59 else 46) else if (hand) 35 else 23
            if (value < need) { made = false; value = need }
        } else {
            val schneider = got >= 90 || got <= 30
            val schwarz = tricks[man] == 10 || tricks[man] == 0
            made = got >= 61 && !(announced >= 1 && got < 90) && !(announced == 2 && tricks[man] < 10)
            var m = matadors(start, game) + 1 + (if (hand) 1 else 0) + (if (schneider) 1 else 0) + (if (schwarz) 1 else 0) + announced + (if (ouvert) 1 else 0)
            value = m * base(game)
            // Overbid: the game is lost at the first multiple that would have covered the bid.
            if (value < need) { made = false; while (m * base(game) < need) m++; value = m * base(game); log("overbid", SeatRef(man)) }
        }
        points[man] = if (made) value else -2 * value
        log(if (made) "makesContract" else "failsContract", SeatRef(man), if (isNull) tricks[man] else got, if (isNull) 0 else 61)
    }

    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (ouvert && stage == "PLAY" && r.seat == man && viewer != man) SeatRow(r.seat, r.cards + hands[man], r.note) else r }
    override fun handView(viewer: Int): List<Card> = hands[viewer].sortedWith(compareBy({ it.rank == 11 || it.suit == game }, { if (it.rank == 11) "Z" else it.suit }, { under(it, game) }))
    override fun status(viewer: Int) = when (stage) { "BID" -> Msg("biddingStatus", SeatRef(turn), if (step < 0) 0 else ladder[step]); "PLAY" -> Msg("contractGameStatus", SeatRef(turn), SeatRef(man), gameName()); "BURY" -> Msg("exchangeStatus", SeatRef(turn)); else -> Msg("decideStatus", SeatRef(turn)) }
    override val target: Int? get() = super.target
    override fun appetite(seat: Int) = if (isNull && seat == man) -1.0 else 1.0
    override fun allies(a: Int, b: Int) = (a == man) == (b == man)

    /** Best game for a hand and a rough count of how safe it is (0 is about even). */
    private fun bestGame(h: List<Card>): Pair<String, Double> {
        val jacks = h.filter { it.rank == 11 }
        val scored = plainSuits.map { g -> val t = h.filter { it.rank == 11 || it.suit == g }; g to t.size * 1.0 + jacks.size * 0.6 + h.count { it.suit != g && it.rank == 14 } * 0.9 + h.count { it.suit == g && it.rank >= 14 } * 0.4 - 6.6 } +
            ("GRAND" to jacks.size * 1.7 + h.count { it.rank == 14 } * 1.0 + h.count { it.rank == 10 && h.any { a -> a.rank == 14 && a.suit == it.suit } } * 0.6 - 7.0) +
            ("NULL" to 2.0 - plainSuits.sumOf { su -> h.filter { it.suit == su }.map { it.rank }.sorted().mapIndexed { i, r -> (r - 7 - i * 2).coerceAtLeast(0) }.sum() } * 0.7)
        return scored.maxBy { it.second }
    }
    private fun limit(h: List<Card>): Int { val (g, q) = bestGame(h); if (q < 0) return 0; return if (g == "NULL") 23 else (matadors(h, g) + 1) * base(g) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        val p = opt.id.split(":")
        return when (p[0]) {
            "PASS", "LOOK" -> 0.0
            "SAY" -> if (limit(h) >= nextNumber) 1.0 else -1.0
            "HOLD" -> if (limit(h) >= ladder[step]) 1.0 else -1.0
            "HAND" -> -5.0
            "GAME" -> if (p.size > 2) -50.0 else { val v = if (p[1] == "NULL") 23 else (matadors(h + skat, p[1]) + 1) * base(p[1]); val (g, q) = bestGame(h); (if (g == p[1]) 5 + q else -base(p[1]) * 0.01) + if (v >= ladder[step]) 10 else 0 }
            else -> { val c = opt.cards.single(); super.value(seat, opt, rng) - (if (trumpish(c)) 1.5 else 0.0) }
        }
    }
}

/** Bavarian Schafkopf: call an Ace for a secret partner, or play Wenz or Solo alone. */
class SchafkopfGame(s: GameSetup) : CourtTrumpGame(s) {
    private var called: String? = null
    private var pal = -1
    private var palKnown = false
    private var start: List<Card> = emptyList()
    private var suitWasLed = false

    init { dealAll(s.deck.toMutableList()); turn = nextSeat(dealer) }

    private fun kind(id: String) = id.substringBefore('-')
    private fun trumpIn(c: Card, g: String) = when (kind(g)) { "WENZ" -> c.rank == 11; "GEIER" -> c.rank == 12; "SOLO" -> c.rank in 11..12 || c.suit == g.substringAfter('-'); else -> c.rank in 11..12 || c.suit == "HEARTS" }
    private fun strength(c: Card, g: String) = when { !trumpIn(c, g) || c.rank !in 11..12 -> if (c.rank in 11..12) c.rank else tenHigh(c); c.rank == 12 -> 50 + suitOrder.getValue(c.suit); else -> 40 + suitOrder.getValue(c.suit) }
    private fun tr(c: Card) = trumpIn(c, bid.ifEmpty { "RUF" })
    override fun suitOf(c: Card) = if (tr(c)) "TRUMP" else c.suit
    override fun power(c: Card) = strength(c, bid.ifEmpty { "RUF" })
    override fun beats(c: Card, best: Card) = if (tr(c) == tr(best)) (tr(c) || c.suit == best.suit) && power(c) > power(best) else tr(c)

    /** Suits whose Ace may be called: not held, with at least one plain card of the suit. */
    private fun callable(x: Int) = listOf("SPADES", "CLUBS", "DIAMONDS").filter { su -> hands[x].none { it.suit == su && it.rank == 14 } && hands[x].any { it.suit == su && it.rank !in 11..12 } }
    override val oneRound get() = true
    private fun level(id: String) = when (kind(id)) { "RUF" -> 1; "WENZ", "GEIER" -> 2; "SOLO" -> 3; else -> 0 }
    override fun raises(seat: Int) = callable(seat).map { "RUF-$it" }.filter { level(bid) < 1 } + (if (level(bid) < 2) listOf("WENZ-X") + (if (rule("geierAllowed", false)) listOf("GEIER-X") else emptyList()) else emptyList()) + if (level(bid) < 3) plainSuits.map { "SOLO-$it" } else emptyList()
    override fun bidName(id: String): Msg = when (kind(id)) { "RUF" -> Msg("callsAce", SuitRef(id.substringAfter('-'))); "WENZ" -> Msg("wenz"); "GEIER" -> Msg("geier"); else -> Msg("suitSolo", SuitRef(id.substringAfter('-'))) }
    override fun auctionWon() {
        if (kind(bid) == "RUF") { called = bid.substringAfter('-'); pal = hands.indexOfFirst { h -> h.any { it.suit == called && it.rank == 14 } } }
        start = hands[man] + if (pal >= 0) hands[pal] else emptyList()
        stage = "PLAY"
        turn = nextSeat(dealer)
    }

    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        val ace = called?.let { su -> h.firstOrNull { it.suit == su && it.rank == 14 } }
        val own = super.legal(seat)
        if (ace == null || suitWasLed) return own
        // The called Ace has to answer its suit, and may not be thrown away or its suit led away from unless four long.
        if (trick.isEmpty()) return if (h.count { suitOf(it) == called } >= 4) h else h.filter { suitOf(it) != called || it == ace }
        return if (ledSuit == called) listOf(ace) else own.filter { it != ace }.ifEmpty { own }
    }

    override fun options(seat: Int) = if (stage == "PLAY") cardOpts(seat) else bidOptions(seat)
    override fun apply(seat: Int, opt: Opt) { if (stage == "BID") speak(seat, opt) else { val c = opt.cards.single(); if (c.suit == called && c.rank == 14) { palKnown = true; log("isFriend", SeatRef(seat)) }; playTo(seat, c) } }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (called != null && suitOf(cards[0].second) == called) suitWasLed = true
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = if (pal >= 0) listOf(man, pal) else listOf(man)
        val got = us.sumOf { pipsOf(it) }
        val made = got >= 61
        val low = if (made) 120 - got else got
        val mine = us.sumOf { tricks[it] }
        // Unbroken top trumps held by or missing from the declarer's side.
        val top = s.deck.filter { tr(it) }.sortedByDescending { power(it) }
        val run = top.takeWhile { (it in start) == (top[0] in start) }.size
        val least = if (level(bid) == 2) 2 else 3
        var v = if (pal >= 0) 1 else 5
        if (run >= least) v += run
        if (low <= (if (made) 29 else 30)) v++
        if (mine == 8 || mine == 0) v++
        for (x in 0..3) points[x] = (if (x in us) v else -v) * (if (made) 1 else -1)
        if (us.size == 1) points[man] *= 3
        log(if (made) "makesContract" else "failsContract", SeatRef(man), got, 61)
    }

    override val target: Int? get() = null
    override val unit get() = "chips"
    override fun trickNote(x: Int) = if (palKnown && x == pal && stage == "PLAY") Msg("friendNote", pipsOf(x)) else super.trickNote(x)
    override fun allies(a: Int, b: Int): Boolean {
        val mine = a == man || a == pal
        val his = b == man || b == pal && (palKnown || a == pal)
        return a == b || (mine == his && !(pal >= 0 && !palKnown && a != man && a != pal && b != man))
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        fun est(g: String): Double { val t = h.filter { trumpIn(it, g) }; return t.sumOf { 1.0 + (if (it.rank == 12) 0.7 else if (it.rank == 11) (if (kind(g) == "WENZ") 1.6 else 0.35) else 0.0) } + h.count { !trumpIn(it, g) && it.rank == 14 } * (if (kind(g) == "WENZ") 1.4 else 0.9) }
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> opt.id.substringAfter(':').let { b -> when (kind(b)) { "RUF" -> est(b) - 5.6 - h.count { it.suit == b.substringAfter('-') } * 0.2; "WENZ", "GEIER" -> est(b) - 7.6; else -> est(b) - 9.3 } }
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Sheepshead: pick the blind, bury two, and find the partner through the Jack of Diamonds or a called Ace. */
class SheepsheadGame(s: GameSetup) : CourtTrumpGame(s) {
    // Four Players leave out the two black Sevens so that everybody gets seven cards and the blind two.
    private val blind = (if (n == 4) s.deck.without { it.rank == 7 && it.suit in setOf("CLUBS", "SPADES") } else s.deck.toMutableList()).also { d -> dealFrom(d, when (n) { 3 -> 10; 4 -> 7; else -> 6 }) }
    private val buried = mutableListOf<Card>()
    private var pal = -1
    private var palKnown = false
    private var palCard: Card? = null
    private var leaster = false

    init { stage = "PICK"; turn = nextSeat(dealer) }

    override fun suitOf(c: Card) = if (c.rank in 11..12 || c.suit == "DIAMONDS") "TRUMP" else c.suit
    override fun power(c: Card) = if (c.rank == 12) 50 + suitOrder.getValue(c.suit) else if (c.rank == 11) 40 + suitOrder.getValue(c.suit) else tenHigh(c)
    private fun tr(c: Card) = suitOf(c) == "TRUMP"
    override fun beats(c: Card, best: Card) = if (suitOf(c) == suitOf(best)) power(c) > power(best) else tr(c)
    override fun bidName(id: String) = Msg("picker")
    override fun auctionWon() = Unit
    override val buryCount get() = 2
    override fun buryPlan(seat: Int) = hands[seat].sortedByDescending { c -> if (tr(c)) -20.0 else pip(c) * 1.0 - (if (c.rank == 14) 6 else 0) - hands[seat].count { suitOf(it) == suitOf(c) } * 2 }.take(2)
    private val ace get() = rule("sheepsheadPartner", "JACK") == "ACE"

    override fun options(seat: Int): List<Opt> = when (stage) {
        "PICK" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("PICK", Msg("pickBlind")))
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        "CALL" -> listOf("CLUBS", "SPADES", "HEARTS").filter { su -> hands[seat].any { suitOf(it) == su } && hands[seat].none { it.suit == su && it.rank == 14 } && buried.none { it.suit == su && it.rank == 14 } }.map { Opt("CALL:$it", Msg("callsAce", SuitRef(it))) } + Opt("ALONE", Msg("noFriend"))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> { log("passes", SeatRef(seat)); turn = nextSeat(seat); if (seat == dealer) { leaster = true; stage = "PLAY"; log("playsLeaster") } }
            "PICK" -> { man = seat; hands[seat] += blind; blind.clear(); log("picksBlind", SeatRef(seat)); stage = "BURY" }
            "BURY" -> {
                take(seat, opt.cards)
                buried += opt.cards
                if (n == 3) return begin()
                if (ace) { stage = "CALL"; return }
                partner(s.deck.first { it.rank == 11 && it.suit == "DIAMONDS" })
            }
            "CALL" -> { log("callsAceOf", SeatRef(seat), SuitRef(opt.id.substringAfter(':'))); partner(s.deck.first { it.rank == 14 && it.suit == opt.id.substringAfter(':') }) }
            "ALONE" -> { log("playsAlone", SeatRef(seat)); begin() }
            else -> { val c = opt.cards.single(); if (c == palCard && seat == pal) { palKnown = true; log("isFriend", SeatRef(seat)) }; playTo(seat, c) }
        }
    }

    private fun partner(c: Card) { palCard = c; pal = hands.indexOfFirst { c in it }.takeIf { it != man } ?: -1; begin() }
    private fun begin() { stage = "PLAY"; turn = nextSeat(dealer) }

    override fun legal(seat: Int): List<Card> {
        val own = super.legal(seat)
        val c = palCard?.takeIf { ace && it in hands[seat] && it.rank == 14 } ?: return own
        // A called Ace has to be played when its suit is led, and not before.
        return if (trick.isEmpty()) own.filter { it != c }.ifEmpty { own } else if (ledSuit == c.suit) listOf(c) else own.filter { it != c }.ifEmpty { own }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        if (leaster) {
            // Nobody picked: the fewest points win, but only with a trick. The blind goes with the last trick.
            val t = (0 until n).map { pipsOf(it) + if (it == winner) blind.sumOf { c -> pip(c) } else 0 }
            val w = (0 until n).filter { tricks[it] > 0 }.minBy { t[it] }
            for (x in 0 until n) points[x] = if (x == w) n - 1 else -1
            log("winsLeaster", SeatRef(w), t[w])
            return
        }
        val us = listOf(man, pal).filter { it >= 0 }
        val got = us.sumOf { pipsOf(it) } + buried.sumOf { pip(it) }
        val made = got >= 61
        val v = (if (made) (if (us.sumOf { tricks[it] } == tricksPlayed) 3 else if (got >= 91) 2 else 1) else if (us.sumOf { tricks[it] } == 0) 3 else if (got <= 30) 2 else 1) * if (made) 1 else -1
        val foes = (0 until n).filter { it !in us }
        for (x in foes) points[x] = -v
        if (pal >= 0) { points[pal] = v; points[man] = v * (foes.size - 1) } else points[man] = v * foes.size
        log(if (made) "makesContract" else "failsContract", SeatRef(man), got, 61)
    }

    override val target: Int? get() = null
    override fun status(viewer: Int) = when (stage) { "PICK" -> Msg("pickStatus", SeatRef(turn)); "PLAY" -> Msg("turnOf", SeatRef(turn)); else -> Msg("exchangeStatus", SeatRef(turn)) }
    override fun trickNote(x: Int) = if (palKnown && x == pal && stage == "PLAY") Msg("friendNote", pipsOf(x)) else super.trickNote(x)
    override fun appetite(seat: Int) = if (leaster) -0.8 else 1.0
    override fun allies(a: Int, b: Int): Boolean { val mine = a == man || a == pal; val his = b == man || b == pal && (palKnown || a == pal); return a == b || !leaster && mine == his && !(palCard != null && !palKnown && !mine) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "PASS", "ALONE" -> 0.0
            "PICK" -> h.filter { tr(it) }.sumOf { when (it.rank) { 12 -> 3.0; 11 -> 2.0; else -> 1.0 } } + h.count { !tr(it) && it.rank == 14 } - when (n) { 3 -> 10.0; 4 -> 7.5; else -> 6.6 }
            "CALL" -> 5.0 - h.count { suitOf(it) == opt.id.substringAfter(':') }
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Doppelkopf: two of every card, the Queens of Clubs as secret partners, weddings, solos and announcements. */
class DoppelkopfGame(s: GameSetup) : CourtTrumpGame(s) {
    private val re = BooleanArray(4)
    private val seen = BooleanArray(4)
    /** Contract: NORMAL, WEDDING, or a solo: QUEENS, JACKS, ACES or a suit. */
    private var game = "NORMAL"
    private val wishes = arrayOfNulls<String>(4)
    private var waiting = false
    /** Announcement level of Re and Kontra: 0 none, 1 the name, 2 no ninety, 3 no sixty, 4 no thirty, 5 black. */
    private val said = IntArray(2)
    private val extras = IntArray(2)
    private var last = -1

    private val nines = !rule("withoutNines", false)
    private val full = if (nines) 12 else 10
    private val pigs: Boolean

    init { dealAll(s.deck.filter { nines || it.rank != 9 }.toMutableList()); pigs = rule("piglets", false) && hands.any { h -> h.count { fox(it) } == 2 }; stage = "ASK"; turn = nextSeat(dealer); for (x in 0..3) re[x] = hands[x].any { old(it) } }

    private fun old(c: Card) = c.suit == "CLUBS" && c.rank == 12
    private fun fox(c: Card) = c.suit == "DIAMONDS" && c.rank == 14
    /** Both Aces of Diamonds in one hand rank above everything, except in a solo. */
    private fun pig(c: Card) = pigs && !solo && fox(c)
    private fun dulle(c: Card) = c.suit == "HEARTS" && c.rank == 10 && game != "QUEENS" && game != "JACKS" && game != "ACES"
    private fun tr(c: Card) = when (game) { "QUEENS" -> c.rank == 12; "JACKS" -> c.rank == 11; "ACES" -> false; else -> c.rank in 11..12 || dulle(c) || c.suit == (if (game in plainSuits) game else "DIAMONDS") }
    override fun suitOf(c: Card) = if (tr(c)) "TRUMP" else c.suit
    override fun power(c: Card) = if (!tr(c)) tenHigh(c) else when { pig(c) -> 70; dulle(c) -> 60; c.rank == 12 -> 50 + suitOrder.getValue(c.suit); c.rank == 11 -> 40 + suitOrder.getValue(c.suit); else -> tenHigh(c) }
    override fun beats(c: Card, best: Card) = if (suitOf(c) == suitOf(best)) power(c) > power(best) || dulle(c) && dulle(best) && rule("secondTenWins", false) else tr(c)
    override fun bidName(id: String) = Msg("noBidYet")
    override fun auctionWon() = Unit
    private val solo get() = game != "NORMAL" && game != "WEDDING"
    private val solos = listOf("QUEENS", "JACKS", "ACES") + plainSuits
    private fun soloName(g: String): Msg = when (g) { "QUEENS" -> Msg("queenSolo"); "JACKS" -> Msg("jackSolo"); "ACES" -> Msg("aceSolo"); else -> Msg("suitSolo", SuitRef(g)) }
    private fun team(x: Int) = if (re[x]) 0 else 1

    override fun options(seat: Int): List<Opt> = when (stage) {
        "ASK" -> listOf(Opt("HEALTHY", Msg("healthy"), strong = true)) + (if (hands[seat].count { old(it) } == 2) listOf(Opt("WEDDING", Msg("wedding"))) else emptyList()) + solos.map { Opt("SOLO:$it", soloName(it)) }
        else -> cardOpts(seat) + announcements(seat)
    }

    /** The name while eleven cards are left, and each promise one card later. */
    private fun announcements(x: Int): List<Opt> {
        val t = team(x)
        if (waiting) return emptyList()
        val next = said[t] + 1
        if (next > 5 || hands[x].size < full - next) return emptyList()
        return listOf(Opt("SAY:$next", if (next == 1) Msg(if (t == 0) "sayRe" else "sayKontra") else if (next == 5) Msg("sayBlack") else Msg("sayUnder", 150 - next * 30)))
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "HEALTHY", "WEDDING", "SOLO" -> {
                wishes[seat] = if (opt.id == "HEALTHY") "" else opt.id.substringAfter(':')
                turn = nextSeat(seat)
                if (wishes.any { it == null }) return
                // A solo goes before a wedding, and the first in turn before the others.
                val order = (1..4).map { (dealer + it) % 4 }
                val star = order.firstOrNull { wishes[it] in solos } ?: order.firstOrNull { wishes[it] == "WEDDING" }
                if (star != null) {
                    man = star
                    game = wishes[star]!!
                    if (solo) { for (x in 0..3) { re[x] = x == star; seen[x] = true }; log("bidsGame", SeatRef(star), soloName(game)) } else { waiting = true; seen[star] = true; log("callsWedding", SeatRef(star)) }
                }
                stage = "PLAY"
                turn = if (star != null && solo) star else nextSeat(dealer)
            }
            "SAY" -> { val k = opt.id.substringAfter(':').toInt(); val t = team(seat); said[t] = k; seen[seat] = true; log("announces", SeatRef(seat), if (k == 1) Msg(if (t == 0) "sayRe" else "sayKontra") else if (k == 5) Msg("sayBlack") else Msg("sayUnder", 150 - k * 30)) }
            else -> { val c = opt.cards.single(); if (old(c) && !solo) seen[seat] = true; playTo(seat, c) }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        if (waiting) {
            // The first other Player to take one of the first three tricks marries the bride.
            if (winner != man) { re[winner] = true; seen[winner] = true; waiting = false; log("isFriend", SeatRef(winner)) } else if (tricksPlayed == 3) { waiting = false; game = "WEDDING"; log("playsAlone", SeatRef(man)) }
        }
        if (!solo) {
            val t = team(winner)
            if (cards.sumOf { pip(it.second) } >= 40) { extras[t]++; log("makesDoppelkopf", SeatRef(winner)) }
            for ((x, c) in cards) if (fox(c) && !pigs && team(x) != t) { extras[t]++; log("catchesFox", SeatRef(winner), SeatRef(x)) }
            if (hands.all { it.isEmpty() } && cards.first { it.first == winner }.second.let { it.suit == "CLUBS" && it.rank == 11 }) { extras[t]++; log("charlieWins", SeatRef(winner)) }
        }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val got = (0..1).map { t -> (0..3).filter { team(it) == t }.sumOf { pipsOf(it) } }
        val won = (0..1).map { t -> (0..3).filter { team(it) == t }.sumOf { tricks[it] } }
        // A promise that is not kept loses the Deal for its side.
        fun kept(t: Int) = when (said[t]) { 0, 1 -> true; 5 -> won[1 - t] == 0; else -> got[1 - t] < 150 - said[t] * 30 }
        val w = if (!kept(0) && kept(1)) 1 else if (!kept(1) && kept(0)) 0 else if (got[0] >= 121) 0 else 1
        var v = 1 + if (w == 1 && !solo) 1 else 0
        val low = got[1 - w]
        for (k in listOf(90, 60, 30)) if (low < k) v++
        if (won[1 - w] == 0) v++
        for (t in 0..1) { if (said[t] >= 1) v += 2; v += maxOf(0, said[t] - 1) }
        v += extras[w] - extras[1 - w]
        for (x in 0..3) points[x] = if (team(x) == w) v else -v
        val lone = (0..3).filter { re[it] }
        if (lone.size == 1) points[lone[0]] *= 3
        log("countsPoints", (0..3).filter { re[it] }.map { SeatRef(it) }, got[0])
    }

    override val target: Int? get() = null
    override fun status(viewer: Int) = if (stage == "ASK") Msg("reserveStatus", SeatRef(turn)) else if (solo) Msg("contractGameStatus", SeatRef(turn), SeatRef(man), soloName(game)) else Msg("turnOf", SeatRef(turn))
    override fun trickNote(x: Int): Msg? = if (stage != "PLAY") null else if (seen[x]) Msg(if (re[x]) "reNote" else "kontraNote", pipsOf(x)) else Msg("pointsNote", pipsOf(x))
    override fun allies(a: Int, b: Int) = a == b || seen[b] && team(a) == team(b) || !seen[b] && seen.count { it } >= 2 && team(a) == team(b)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "HEALTHY" -> 0.0
            "WEDDING" -> 1.0
            "SOLO" -> when (val g = opt.id.substringAfter(':')) { "QUEENS" -> h.count { it.rank == 12 } * 1.6 + h.count { it.rank == 14 } * 0.7 - 9; "JACKS" -> h.count { it.rank == 11 } * 1.6 + h.count { it.rank == 14 } * 0.7 - 9; "ACES" -> h.count { it.rank == 14 } * 1.5 - 9; else -> h.count { it.rank in 11..12 || it.suit == g || it.rank == 10 && it.suit == "HEARTS" } * 1.0 + h.count { it.rank == 12 } * 0.4 - 12 }
            "SAY" -> if (opt.id == "SAY:1") h.count { tr(it) } * 0.5 + h.count { dulle(it) } * 1.0 + h.count { it.rank == 12 } * 0.6 + h.count { !tr(it) && it.rank == 14 } * 0.5 - 8.0 else -20.0
            else -> super.value(seat, opt, rng)
        }
    }
}

/** French Tarot: four bids, a dog to exchange, and a target that shrinks with every Oudler. */
class FrenchTarotGame(s: GameSetup) : AuctionGame(s) {
    private val dog = s.deck.toMutableList().let { d -> dealFrom(d, when (n) { 3 -> 24; 4 -> 18; else -> 15 }); d }
    private val pile = mutableListOf<Card>()
    private var pal = -1
    private var palKnown = false
    private var palCard: Card? = null
    /** Halves of a point owed for the Excuse: the Player who kept it, or -1. */
    private var foolOwner = -1
    private var foolTo = -1
    private var handful = 0
    private var shown = false
    private var bout = 0

    init {
        trumps = "TRUMP"
        turn = nextSeat(dealer)
        // Holding only the One of trumps cancels the Deal.
        if (hands.any { h -> h.count { it.suit == "TRUMP" } == 1 && h.any { it.suit == "TRUMP" && it.rank == 1 } && h.none { fool(it) } }) { log("petitAlone"); over = true }
    }

    private fun fool(c: Card) = c.suit == "EXCUSE"
    private fun oudler(c: Card) = fool(c) || c.suit == "TRUMP" && (c.rank == 1 || c.rank == 21)
    /** Card points in halves. */
    override fun pip(c: Card) = if (oudler(c)) 9 else if (c.suit == "TRUMP") 1 else when (c.rank) { 14 -> 9; 13 -> 7; 12 -> 5; 11 -> 3; else -> 1 }
    override val oneRound get() = true
    private val names = listOf("", "petite", "garde", "gardeSans", "gardeContre")
    override fun raises(seat: Int) = (maxOf((bid.toIntOrNull() ?: 0) + 1, if (rule("petiteAllowed", true)) 1 else 2)..4).map { "$it" }
    override fun bidName(id: String) = Msg(names[id.toInt()])
    override fun closes(id: String) = id == "4"
    private val times get() = when (bid) { "1" -> 1; "2" -> 2; "3" -> 4; else -> 6 }

    override fun auctionWon() { if (n == 5) stage = "KING" else open() }
    private fun open() {
        if (bid.toInt() <= 2) { log("showsTalon", dog.toList()); hands[man] += dog; dog.clear(); stage = "BURY" } else begin()
    }
    private fun begin() { stage = "PLAY"; turn = nextSeat(dealer); if (palCard != null) pal = hands.indexOfFirst { palCard!! in it }.takeIf { it != man } ?: -1 }
    override val buryCount get() = if (n == 5) 3 else 6
    // Kings and Oudlers stay in hand; trumps may only be buried when nothing else is left.
    override fun mayBury(c: Card): Boolean { if (c.suit == "TRUMP" || fool(c)) return !oudler(c) && hands[man].count { it.suit != "TRUMP" && !fool(it) && it.rank < 14 } < buryCount; return c.rank < 14 }
    override fun buryPlan(seat: Int) = hands[seat].filter { mayBury(it) }.sortedBy { (if (it.suit == "TRUMP") 100 else 0) + hands[seat].count { c -> c.suit == it.suit } * 3 - pip(it) }.take(buryCount)

    override val ledSuit: String? get() = trick.firstOrNull { !fool(it.second) }?.second?.suit
    override val mustTrump get() = true
    override val mustOvertrump get() = true
    override fun beats(c: Card, best: Card) = if (fool(c)) false else if (fool(best)) true else super.beats(c, best)
    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        if (ledSuit == null) {
            // The called King's suit may not open the play, except with the King itself.
            val k = palCard
            return if (tricksPlayed == 0 && trick.isEmpty() && k != null) h.filter { it.suit != k.suit || it == k }.ifEmpty { h } else h
        }
        val rest = h.filter { !fool(it) }
        val same = rest.filter { it.suit == ledSuit }
        val best = trick[winningIndex(trick)].second
        val t = rest.filter { it.suit == "TRUMP" }
        val base = if (ledSuit == "TRUMP" || same.isEmpty() && t.isNotEmpty()) t.filter { beats(it, best) || best.suit != "TRUMP" }.ifEmpty { t }.ifEmpty { rest } else same.ifEmpty { rest }
        return base + h.filter { fool(it) }
    }

    private fun handfulSize(x: Int): Int { val k = hands[x].count { it.suit == "TRUMP" || fool(it) }; val m = when (n) { 3 -> listOf(13, 15, 18); 4 -> listOf(10, 13, 15); else -> listOf(8, 10, 13) }; return m.count { k >= it } }
    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "KING" -> { val r = (14 downTo 11).first { k -> hands[seat].count { it.rank == k && it.suit != "TRUMP" } < 4 }; s.deck.filter { it.rank == r && it.suit != "TRUMP" && !fool(it) }.map { Opt("KING:${it.id}", Msg("friendIs", it)) } }
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        else -> cardOpts(seat) + if (tricksPlayed == 0 && !shown && rule("handfulBonus", true) && handfulSize(seat) > 0) listOf(Opt("HANDFUL", Msg("showHandful", 10 + 10 * handfulSize(seat)))) else emptyList()
    }

    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "BID" -> speak(seat, opt)
            "KING" -> { palCard = s.deck.first { "${it.id}" == opt.id.substringAfter(':') }; log("callsFriend", SeatRef(seat), palCard!!); open() }
            "BURY" -> { take(seat, opt.cards); pile += opt.cards; log("exchanges", SeatRef(seat), opt.cards.size); begin() }
            else -> if (opt.id == "HANDFUL") { shown = true; handful = 10 + 10 * handfulSize(seat); log("showsHandful", SeatRef(seat), handful) } else {
                val c = opt.cards.single()
                if (c == palCard) { palKnown = true; if (seat != man) log("isFriend", SeatRef(seat)) }
                playTo(seat, c)
            }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        // The Excuse stays with its owner, who gives a low card for it, except in the last trick.
        cards.firstOrNull { fool(it.second) }?.let { (x, c) -> if (hands.any { it.isNotEmpty() } && x != winner) { captured[winner].remove(c); captured[x] += c; foolOwner = x; foolTo = winner } }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = listOf(man, pal).filter { it >= 0 }
        cards.firstOrNull { it.second.suit == "TRUMP" && it.second.rank == 1 }?.let { bout = if (winner in us) 1 else -1; log("petitAuBout", SeatRef(winner)) }
        val mine = us.flatMap { captured[it] } + pile + if (bid == "3") dog else emptyList()
        var half = mine.sumOf { pip(it) }
        if (foolOwner >= 0 && (foolOwner in us) != (foolTo in us)) half += if (foolOwner in us) -1 else 1
        val oud = mine.count { oudler(it) }
        val need = when (oud) { 3 -> 36; 2 -> 41; 1 -> 51; else -> 56 }
        val made = half >= need * 2
        val gap = (abs(half - need * 2) + 1) / 2
        var v = (25 + gap) * times * if (made) 1 else -1
        v += bout * 10 * times
        // A handful goes to the winning side whoever showed it.
        v += if (made) handful else -handful
        val won = us.sumOf { tricks[it] }
        if (won == tricksPlayed) { v += 200; log("slam", us.map { SeatRef(it) }) } else if (won == 0) v -= 200
        val foes = (0 until n).filter { it !in us }
        for (x in foes) points[x] = -v
        if (pal >= 0) { points[pal] = v; points[man] = v * (foes.size - 1) } else points[man] = v * foes.size
        log("tarotResult", SeatRef(man), half / 2, need, oud)
    }

    override val target: Int? get() = null
    override fun trickNote(x: Int) = if (palKnown && x == pal && stage == "PLAY") Msg("friendNote", pipsOf(x) / 2) else if (stage == "PLAY") Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x) / 2) else null
    override fun handView(viewer: Int): List<Card> = hands[viewer].sortedWith(compareBy({ it.suit == "TRUMP" || fool(it) }, { it.suit }, { it.rank }))
    override fun gain(c: Card) = pip(c) * 0.8
    override val trickBase get() = 0.8
    override fun allies(a: Int, b: Int): Boolean { val mine = a == man || a == pal; val his = b == man || b == pal && (palKnown || a == pal); return a == b || mine == his && !(palCard != null && !palKnown && !mine) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        val t = h.filter { it.suit == "TRUMP" }
        val q = h.count { oudler(it) } * 7.0 + t.size * 1.7 + t.count { it.rank >= 15 } * 1.5 + h.count { !oudler(it) && it.suit != "TRUMP" && it.rank == 14 } * 4 + h.count { it.suit != "TRUMP" && it.rank == 13 } * 1.8 - when (n) { 3 -> 33; 4 -> 27; else -> 22 }
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> when (opt.id.substringAfter(':')) { "1" -> q.coerceAtMost(6.0); "2" -> q - (if (rule("petiteAllowed", true)) 7.0 else 1.5); "3" -> (q - 24) * 1.4; else -> (q - 34) * 1.6 }
            "KING" -> { val c = s.deck.first { "${it.id}" == opt.id.substringAfter(':') }; if (c in h) -5.0 else 5.0 - h.count { it.suit == c.suit } }
            "HANDFUL" -> if (t.count { it.rank > 14 } >= 4) 20.0 else -20.0
            "CARD" -> { val c = opt.cards.single(); if (fool(c)) (if (h.size <= 3) 6.0 else if (trick.isEmpty()) -9.0 else if (trick.sumOf { pip(it.second) } > 8) 2.5 else 0.2) else if (oudler(c) && c.rank == 1) rate(seat, c) - 6 else rate(seat, c) }
            else -> 0.0
        }
    }
}

/** Königrufen: call a King for a partner, trade with half the talon, or play one of the solo and negative contracts. */
class KonigrufenGame(s: GameSetup) : AuctionGame(s) {
    private class Contract(val id: String, val worth: Int, val kind: Char)
    /** Kinds: R calls a King, D plays alone with the talon, S alone without it, N takes few tricks, T Trischaken. */
    private val ladder = listOf(Contract("rufer", 1, 'R'), Contract("trischaken", 1, 'T'), Contract("sechserdreier", 2, 'D'), Contract("piccolo", 2, 'N'), Contract("zwiccolo", 2, 'N'), Contract("solorufer", 2, 'R'), Contract("bettel", 3, 'N'), Contract("besserrufer", 1, 'R'),
        Contract("farbendreier", 3, 'D'), Contract("dreier", 4, 'D'), Contract("piccoloOuvert", 5, 'N'), Contract("bettelOuvert", 6, 'N'), Contract("farbensolo", 6, 'S'), Contract("solodreier", 8, 'S'))
    private val talon = s.deck.toMutableList().let { d -> dealFrom(d, 12); d }
    private val mine = mutableListOf<Card>()
    private val theirs = mutableListOf<Card>()
    private val eldest = (dealer + 1) % 4
    private var pal = -1
    private var palKnown = false
    private var king: Card? = null
    private val said = LinkedHashSet<String>()
    private var kontra = 1
    private var asked = 0
    private var last: List<Pair<Int, Card>> = emptyList()
    private var kingLost = false
    private val catches = IntArray(2)

    init { trumps = "TRUMP"; turn = nextSeat(eldest); spoken = 0 }

    private val game get() = ladder[bid.toInt()]
    private fun top(c: Card) = c.suit == "EXCUSE"
    private fun tarock(c: Card) = c.suit == "TRUMP" || top(c)
    override fun suitOf(c: Card) = if (tarock(c)) "TRUMP" else c.suit
    /** Red number cards rank upside down, the One highest. */
    override fun power(c: Card) = if (top(c)) 22 else if (!tarock(c) && c.rank <= 4) 5 - c.rank else c.rank
    private fun worth(c: Card) = if (top(c) || c.suit == "TRUMP" && (c.rank == 1 || c.rank == 21) || !tarock(c) && c.rank == 14) 5 else if (tarock(c)) 1 else when (c.rank) { 13 -> 4; 12 -> 3; 11 -> 2; else -> 1 }
    /** Thirds of a point: cards are counted in threes, less two for each three. */
    override fun pip(c: Card) = worth(c) * 3 - 2
    private val colour get() = bid.isNotEmpty() && stage == "PLAY" && game.id.startsWith("farben")
    private val negative get() = game.kind == 'N' || game.kind == 'T'
    override fun beats(c: Card, best: Card): Boolean {
        if (suitOf(c) == suitOf(best)) return power(c) > power(best)
        return tarock(c) && !colour
    }
    override fun winningIndex(cards: List<Pair<Int, Card>>): Int {
        // Sküs, Mond and Pagat in one trick: the Pagat takes it.
        if (!colour && cards.any { top(it.second) } && cards.any { it.second.suit == "TRUMP" && it.second.rank == 21 }) { val p = cards.indexOfFirst { it.second.suit == "TRUMP" && it.second.rank == 1 }; if (p >= 0) return p }
        return super.winningIndex(cards)
    }
    override val mustTrump get() = true
    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        if (trick.isEmpty()) return if (colour) h.filter { !tarock(it) }.ifEmpty { h } else if (negative) h.filter { !(it.suit == "TRUMP" && it.rank == 1) || h.count { c -> tarock(c) } == h.size && h.size == 1 }.ifEmpty { h } else h
        var own = super.legal(seat)
        if (negative) {
            val best = trick[winningIndex(trick)].second
            own = own.filter { beats(it, best) }.ifEmpty { own }
            // The Pagat goes last of the tarocks.
            if (own.any { tarock(it) } && h.count { tarock(it) } > 1) own = own.filter { !(it.suit == "TRUMP" && it.rank == 1) }.ifEmpty { own }
        } else if ("pagatUltimo" in said && seat == man && h.count { tarock(it) } > 1) own = own.filter { !(it.suit == "TRUMP" && it.rank == 1) }.ifEmpty { own }
        return own
    }

    override fun raises(seat: Int): List<String> {
        val at = bid.toIntOrNull() ?: -1
        // Rufer, Trischaken and Sechserdreier are only for the eldest hand when everybody else has passed.
        val from = if (seat == eldest && man < 0) 0 else 3
        return ladder.indices.filter { it > at && it >= from && (ladder[it].kind != 'T' || rule("trischakenAllowed", true)) && (ladder[it].id != "besserrufer" || hands[seat].any { c -> c.suit == "TRUMP" && c.rank <= 4 }) }.map { "$it" }
    }
    override fun canPass(seat: Int) = !(seat == eldest && man < 0)
    override fun bidName(id: String) = Msg(ladder[id.toInt()].id)
    override fun closes(id: String) = id.toInt() == ladder.size - 1
    override fun auctionWon() {
        when (game.kind) {
            'R' -> stage = "KING"
            'D' -> open()
            'S' -> { theirs += talon; talon.clear(); call() }
            else -> begin()
        }
    }

    private fun open() {
        when (game.id) {
            "sechserdreier" -> { hands[man] += talon; log("showsTalon", talon.toList()); talon.clear(); stage = "BURY" }
            "solorufer" -> { theirs += talon; talon.clear(); call() }
            else -> { log("showsTalon", talon.toList()); stage = "HALF" }
        }
    }
    private fun call() { stage = "SAY"; turn = man }
    private fun begin() { stage = "PLAY"; turn = if (game.kind == 'N' || game.kind == 'S' || game.id == "sechserdreier" || game.id == "farbendreier" || game.id == "dreier") man else eldest }
    override val buryCount get() = hands[man].size - 12
    override fun mayBury(c: Card) = worth(c) < 5 && (!tarock(c) || hands[man].count { !tarock(it) && it.rank < 14 } < buryCount)

    private val birds = listOf("pagatUltimo", "uhu", "kakadu", "marabu")
    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "KING" -> s.deck.filter { !tarock(it) && it.rank == 14 }.map { Opt("KING:${it.id}", Msg("friendIs", it)) }
        "HALF" -> listOf(0, 1).map { Opt("HALF:$it", Msg("takeCards", talon.subList(it * 3, it * 3 + 3).toList())) }
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        "SAY" -> buildList {
            val must = game.id == "besserrufer" && said.none { it in birds }
            if (!must) add(Opt("START", Msg("startPlay"), strong = true))
            for ((i, b) in birds.withIndex()) if (b !in said && !game.id.startsWith("farben") && hands[seat].any { it.suit == "TRUMP" && it.rank == i + 1 }) add(Opt("SAY:$b", Msg("announceBird", Msg(b))))
            if (!must) { for (b in listOf("trull", "fourKings", "valat")) if (b !in said) add(Opt("SAY:$b", Msg("announceBird", Msg(b)))); if (pal >= 0 && "kingUltimo" !in said) add(Opt("SAY:kingUltimo", Msg("announceBird", Msg("kingUltimo")))) }
        }
        "KONTRA" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("KONTRA", Msg("sayKontra")))
        else -> cardOpts(seat)
    }
    override val phase get() = when (stage) { "PLAY" -> GamePhase.PLAYING; "HALF", "BURY" -> GamePhase.PASSING; else -> GamePhase.BIDDING }

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (stage) {
            "BID" -> speak(seat, opt)
            "KING" -> { king = s.deck.first { "${it.id}" == arg }; pal = hands.indexOfFirst { king!! in it }.takeIf { it != man } ?: -1; log("callsFriend", SeatRef(seat), king!!); open() }
            "HALF" -> {
                val h = talon.subList(arg.toInt() * 3, arg.toInt() * 3 + 3).toList()
                hands[seat] += h
                theirs += talon - h.toSet()
                // The called King in the other half leaves the declarer alone.
                talon.clear()
                log("takesCards", SeatRef(seat), h)
                stage = "BURY"
            }
            "BURY" -> { take(seat, opt.cards); mine += opt.cards; opt.cards.filter { tarock(it) }.takeIf { it.isNotEmpty() }?.let { log("showsTalon", it) }; call() }
            "SAY" -> if (opt.id == "START") { stage = "KONTRA"; turn = (man + 1) % 4 } else { said += arg; log("announces", SeatRef(seat), Msg(arg)) }
            "KONTRA" -> {
                asked++
                if (opt.id == "KONTRA") { kontra = 2; log("announces", SeatRef(seat), Msg("sayKontra")) }
                if (asked == 3 || kontra == 2) begin() else turn = nextSeat(seat)
            }
            else -> { val c = opt.cards.single(); if (c == king) { palKnown = true; if (seat != man) log("isFriend", SeatRef(seat)) }; playTo(seat, c) }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = cards
        val us = listOf(man, pal).filter { it >= 0 }
        if (game.kind == 'T' && talon.isNotEmpty()) captured[winner] += talon.removeAt(talon.size - 1)
        king?.let { k -> cards.firstOrNull { it.second == k }?.let { if (winner !in us) kingLost = true } }
        if (!negative) {
            val t = if (winner in us) 0 else 1
            cards.firstOrNull { it.second.suit == "TRUMP" && it.second.rank == 21 }?.let { (x, _) -> if ((x in us) != (winner in us)) { catches[t] += 1; log("catchesMond", SeatRef(winner)) } }
            cards.firstOrNull { top(it.second) }?.let { (x, _) -> if ((x in us) != (winner in us)) { catches[t] += 2; log("catchesSkus", SeatRef(winner)) } }
            // Birds: the four lowest tarocks each want the trick counted from the end that carries their number.
            val fromEnd = hands[winner].size
            if (fromEnd < 4) cards.firstOrNull { it.second.suit == "TRUMP" && it.second.rank == fromEnd + 1 }?.let { (x, _) -> birdDone[birds[fromEnd]] = if (x in us) (if (winner == x) 1 else -1) else (if (winner == x) -1 else 1) }
        }
        val limit = when (game.id) { "piccolo", "piccoloOuvert" -> 1; "zwiccolo" -> 2; else -> 0 }
        if (game.kind == 'N' && tricks[man] > limit) return end(false)
        if (hands.any { it.isNotEmpty() }) return
        if (game.kind == 'N') return end(tricks[man] == limit)
        if (game.kind == 'T') return trischaken()
        end(us.sumOf { pipsOf(it) } + mine.sumOf { pip(it) } > 105)
    }

    private val birdDone = HashMap<String, Int>()

    private fun end(made: Boolean) {
        over = true
        val us = listOf(man, pal).filter { it >= 0 }
        var v = (if (game.id == "sechserdreier" && !made) 4 else game.worth) * (if (made) 1 else -1) * kontra
        if (!negative) {
            val twice = if (game.kind == 'S' || game.id == "solorufer") 2 else 1
            val won = us.flatMap { captured[it] }
            val lost = (0..3).filter { it !in us }.flatMap { captured[it] }
            fun both(q: (Card) -> Boolean, k: Int) = if (won.count(q) == k) 1 else if (lost.count(q) == k) -1 else 0
            fun add(id: String, k: Int, result: Int) {
                val r = if (id in said) (if (result == 1) 2 else -2) else result
                if (r != 0) { v += k * r * twice; log("bonusScored", Msg(id), k * r * twice) }
            }
            add("trull", 1, both({ top(it) || it.suit == "TRUMP" && (it.rank == 1 || it.rank == 21) }, 3))
            add("fourKings", 1, both({ !tarock(it) && it.rank == 14 }, 4))
            for ((i, b) in birds.withIndex()) add(b, i + 1, birdDone[b] ?: 0)
            if (pal >= 0) { val k = last.firstOrNull { it.second == king }; add("kingUltimo", 1, if (k == null) 0 else if (last[winningIndex(last)].first in us) 1 else -1); if (kingLost) v -= twice }
            v += (catches[0] - catches[1]) * twice
            val all = us.sumOf { tricks[it] }
            if (all == 12 || all == 0) { v += game.worth * (if (all == 12) 1 else -1) * if ("valat" in said) 8 else 4; log("slam", (if (all == 12) us else (0..3).filter { it !in us }).map { SeatRef(it) }) } else if ("valat" in said) v -= game.worth * 8
        }
        for (x in 0..3) points[x] = if (x in us) v else -v
        if (us.size == 1) points[man] *= 3
        log(if (made) "makesContract" else "failsContract", SeatRef(man), if (negative) tricks[man] else (us.sumOf { pipsOf(it) } + mine.sumOf { pip(it) }) / 3, when { !negative -> 36; game.id.startsWith("piccolo") -> 1; game.id == "zwiccolo" -> 2; else -> 0 })
    }

    /** Trischaken: everybody ducks; the two who took most pay the two who took least. */
    private fun trischaken() {
        over = true
        val order = (0..3).sortedByDescending { pipsOf(it) }
        for (x in order.take(2)) points[x]--
        for (x in order.drop(2)) points[x]++
        for (x in 0..3) if (tricks[x] == 0 || pipsOf(x) > 105) { val k = if (tricks[x] == 0) 2 else -2; for (y in 0..3) if (y != x) points[y] -= k; points[x] += 3 * k }
        log("takesPenalty", SeatRef(order[0]), pipsOf(order[0]) / 3)
    }

    override val target: Int? get() = null
    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (stage == "PLAY" && game.id.endsWith("Ouvert") && tricksPlayed > 0 && r.seat == man && viewer != man) SeatRow(r.seat, r.cards + hands[man], r.note) else r }
    override fun table(viewer: Int) = if (stage == "HALF") talon.toList() else super.table(viewer)
    override fun trickNote(x: Int) = if (stage != "PLAY") null else if (palKnown && x == pal) Msg("friendNote", pipsOf(x) / 3) else Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x) / 3)
    override fun gain(c: Card) = if (negative) 0.0 else pip(c) * 0.7
    override val trickBase get() = 1.0
    override fun appetite(seat: Int) = if (game.kind == 'T' || game.kind == 'N' && seat == man) -1.0 else 1.0
    override fun allies(a: Int, b: Int): Boolean { val m = a == man || a == pal; val his = b == man || b == pal && (palKnown || a == pal); return a == b || (man < 0 || game.kind != 'T') && m == his && !(king != null && !palKnown && !m) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        val t = h.filter { tarock(it) }
        val q = t.size * 1.0 + t.count { power(it) >= 17 } * 0.9 + h.count { !tarock(it) && it.rank == 14 } * 1.3 + h.count { !tarock(it) && it.rank == 13 } * 0.4
        val duck = h.sumOf { if (tarock(it)) (power(it) - 3).coerceAtLeast(0) * 0.35 + 0.4 else (it.rank - 9).coerceAtLeast(0) * 0.3 }
        val arg = opt.id.substringAfter(':', "")
        return when (stage) {
            "BID" -> if (opt.id == "PASS") 0.0 else when (ladder[arg.toInt()].id) { "rufer" -> q - 5.0; "trischaken" -> 3.0 - duck * 0.25; "sechserdreier" -> -4.0; "piccolo", "zwiccolo" -> -3.0; "solorufer" -> q - 10.5; "bettel" -> 1.0 - duck; "besserrufer" -> if (t.size >= 8 && t.any { it.rank == 1 }) 1.5 else -3.0; "dreier" -> q - 11.5; "solodreier" -> q - 15.0; else -> -9.0 }
            "KING" -> s.deck.first { "${it.id}" == arg }.let { c -> if (c in h) -5.0 else 4.0 - h.count { it.suit == c.suit } }
            "HALF" -> talon.subList(arg.toInt() * 3, arg.toInt() * 3 + 3).sumOf { worth(it) + (if (tarock(it)) 1.5 else 0.0) + if (it == king) 8.0 else 0.0 }
            "SAY" -> if (opt.id == "START") 0.0 else if (arg == "pagatUltimo") t.size - 7.0 else if (arg in birds) t.size - 9.5 else -9.0
            "KONTRA" -> if (opt.id == "PASS") 0.0 else q - 11.0
            "PLAY" -> { val c = opt.cards.single(); if (!negative && c.suit == "TRUMP" && c.rank == 1) rate(seat, c) - (if (t.size > 1) 5 else 0) else if (!negative && c.suit == "TRUMP" && c.rank == 21 && playedCards.none { id -> s.deck.first { it.id == id }.let { top(it) } } && h.none { top(it) }) rate(seat, c) - 3 else rate(seat, c) }
            else -> 0.0
        }
    }
}

/** Ulti: the talon travels with the auction, and the last trick with the Seven of trumps is the prize. */
class UltiGame(s: GameSetup) : AuctionGame(s) {
    /** Parts: P simple game, F 40-100, T 20-100, U ulti, B betli, D durchmars; R hearts, O open. */
    private class Bid(val id: String, val worth: Int, val parts: String) { val red get() = 'R' in parts; val open get() = 'O' in parts }
    private val ladder = listOf(Bid("simple", 1, "P"), Bid("redSimple", 2, "PR"), Bid("fortyHundred", 4, "F"), Bid("ultiBid", 5, "PU"), Bid("betli", 5, "B"), Bid("durchmars", 6, "D"), Bid("fortyHundredUlti", 8, "FU"), Bid("redFortyHundred", 8, "FR"), Bid("twentyHundred", 8, "T"),
        Bid("redUlti", 10, "PUR"), Bid("redBetli", 10, "BR"), Bid("twentyHundredUlti", 12, "TU"), Bid("redDurchmars", 12, "DR"), Bid("redFortyHundredUlti", 16, "FUR"), Bid("redTwentyHundred", 16, "TR"), Bid("openBetli", 20, "BRO"), Bid("redTwentyHundredUlti", 24, "TUR"), Bid("openDurchmars", 24, "DRO"))
    private val stock = s.deck.toMutableList().let { d -> dealFrom(d, 10); d }
    private val talon = mutableListOf<Card>()
    private var level = -1
    private var quiet = 0
    private var kontra = 1
    private var asked = 0
    private val weddings = IntArray(3)
    private var lastWinner = -1

    init { turn = nextSeat(dealer); hands[turn] += stock; stage = "BURY" }

    private val b get() = ladder[level]
    private fun has(p: Char) = level >= 0 && p in b.parts
    private val bare get() = trumps == null && (has('B') || has('D'))
    override fun pip(c: Card) = if (c.rank == 14 || c.rank == 10) 10 else 0
    override fun power(c: Card) = if (bare) c.rank else tenHigh(c)
    override val mustHead get() = true
    override val mustTrump get() = true
    override val mustOvertrump get() = true
    override fun legal(seat: Int): List<Card> {
        val own = super.legal(seat)
        // A bid Ulti keeps the Seven of trumps for the last trick.
        return if (has('U') && seat == man) own.filter { !(it.suit == trumps && it.rank == 7) }.ifEmpty { own } else own
    }
    override fun raises(seat: Int) = emptyList<String>()
    override fun bidName(id: String) = Msg(b.id)
    override fun auctionWon() = Unit
    override val buryCount get() = 2
    override val phase get() = when (stage) { "PLAY" -> GamePhase.PLAYING; "BURY" -> GamePhase.PASSING; else -> GamePhase.BIDDING }

    private fun wed(x: Int, su: String) = hands[x].any { it.suit == su && it.rank == 13 } && hands[x].any { it.suit == su && it.rank == 12 }
    /** Bids the hand can carry: a hundred needs its marriage and an Ulti its Seven. */
    private fun possible(x: Int, q: Bid): Boolean {
        val suits = if (q.red) listOf("HEARTS") else plainSuits.filter { it != "HEARTS" }
        if ('B' in q.parts || 'D' in q.parts) return true
        return suits.any { t -> fits(x, q, t) }
    }
    private fun fits(x: Int, q: Bid, t: String) = (!('F' in q.parts) || wed(x, t)) && (!('T' in q.parts) || plainSuits.any { it != t && wed(x, it) }) && (!('U' in q.parts) || hands[x].any { it.suit == t && it.rank == 7 })

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        "NAME" -> ladder.indices.filter { it > level && possible(seat, ladder[it]) }.map { Opt("BID:$it", Msg(ladder[it].id)) }
        "TAKE" -> listOf(Opt("PASS", Msg("pass"), strong = true)) + if (level < ladder.size - 2) listOf(Opt("TAKE", Msg("takeTalon"))) else emptyList()
        "TRUMP" -> plainSuits.filter { it != "HEARTS" && fits(seat, b, it) }.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        "KONTRA" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("KONTRA", Msg("sayKontra")))
        else -> cardOpts(seat)
    }

    override fun buryPlan(seat: Int): List<Card> {
        val h = hands[seat]
        val t = plainSuits.maxBy { su -> h.count { it.suit == su } * 2 + h.filter { it.suit == su }.sumOf { tenHigh(it) } * 0.1 }
        return h.sortedBy { c -> (if (c.suit == t) 50 else 0) + (if (c.rank == 14) 30 else 0) + (if (c.rank == 10) 8 else 0) + (if (c.rank in 12..13 && wed(seat, c.suit)) 12 else 0) + h.count { it.suit == c.suit } }.take(2)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "BURY" -> { take(seat, opt.cards); talon.clear(); talon += opt.cards; stage = "NAME" }
            "BID" -> { level = opt.id.substringAfter(':').toInt(); man = seat; quiet = 0; log("bidsGame", SeatRef(seat), Msg(b.id)); stage = "TAKE"; turn = nextSeat(seat) }
            "TAKE" -> { hands[seat] += talon; talon.clear(); log("takesTalon", SeatRef(seat)); stage = "BURY" }
            "PASS", "KONTRA" -> {
                if (stage == "KONTRA") {
                    asked++
                    if (opt.id == "KONTRA") { kontra *= 2; log("announces", SeatRef(seat), Msg("sayKontra")); if (kontra == 4) return start(); turn = man; return }
                    if (kontra == 2 || asked == 2) start() else turn = nextSeat(seat)
                    return
                }
                log("passes", SeatRef(seat))
                quiet++
                turn = nextSeat(seat)
                if (quiet < 2) return
                log("winsAuction", SeatRef(man), Msg(b.id))
                turn = man
                if (has('B') || has('D') && !b.red) { trumps = null; ask() } else if (b.red) { trumps = "HEARTS"; ask() } else stage = "TRUMP"
            }
            "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); ask() }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun ask() { stage = "KONTRA"; turn = (man + 1) % 3 }
    private fun start() {
        stage = "PLAY"
        turn = man
        if (trumps == null || has('D')) return
        // Marriages: 40 in trumps and 20 elsewhere; a hundred uses only the one it names.
        for (x in 0..2) for (su in plainSuits) if (wed(x, su)) {
            val k = if (su == trumps) 40 else 20
            if (x == man && (has('F') && k == 20 || has('T') && (k == 40 || weddings[x] > 0))) continue
            weddings[x] += k
            log("declaresMarriage", SeatRef(x), SuitRef(su), k)
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        lastWinner = winner
        if (has('B') && winner == man || has('D') && winner != man) return finish(cards)
        if (hands.any { it.isNotEmpty() }) return
        finish(cards)
    }

    private fun finish(cards: List<Pair<Int, Card>>) {
        over = true
        val red = if (b.red) 2 else 1
        var v = 0
        val foes = (0..2).filter { it != man }
        when {
            has('B') || has('D') -> v = b.worth * if (if (has('B')) tricks[man] == 0 else foes.all { tricks[it] == 0 }) 1 else -1
            else -> {
                val mine = pipsOf(man) + (if (lastWinner == man) 10 else 0) + weddings[man]
                val his = foes.sumOf { pipsOf(it) + weddings[it] } + (if (lastWinner != man) 10 else 0) + talon.sumOf { pip(it) }
                if (has('P')) {
                    val sweep = foes.all { tricks[it] == 0 }
                    v += if (sweep) 3 * red else (if (mine > his) 1 else -1) * red * if (maxOf(mine, his) >= 100) 2 else 1
                } else v += (if (has('F')) 4 else 8) * red * if (mine >= 100) 1 else -1
                val seven = cards.firstOrNull { it.second.suit == trumps && it.second.rank == 7 }
                if (has('U')) v += if (seven != null && lastWinner == man) 4 * red else -8 * red
                else if (seven != null) { val x = seven.first; val won = lastWinner == x; val k = (if (won) 2 else -4) * red; v += if (x == man) k else -k; log(if (won) "silentUlti" else "failedUlti", SeatRef(x)) }
                log("countsPoints", listOf(SeatRef(man)), mine)
            }
        }
        v *= kontra
        for (x in foes) points[x] = -v
        points[man] = v * 2
        log(if (v > 0) "contractWon" else "contractLost", SeatRef(man), Msg(b.id))
    }

    override val target: Int? get() = null
    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (stage == "PLAY" && b.open && r.seat == man && tricksPlayed > 0 && viewer != man) SeatRow(r.seat, r.cards + hands[man], r.note) else r }
    override fun status(viewer: Int) = when (stage) { "PLAY" -> Msg("contractGameStatus", SeatRef(turn), SeatRef(man), Msg(b.id)); "TAKE", "NAME" -> Msg("auctionStatus", SeatRef(turn), if (level < 0) Msg("noBidYet") else Msg(b.id)); "KONTRA" -> Msg("doubleStatus", SeatRef(turn)); "TRUMP" -> Msg("choosesTrumps", SeatRef(turn)); else -> Msg("exchangeStatus", SeatRef(turn)) }
    override fun appetite(seat: Int) = if (has('B') && seat == man) -1.0 else 1.0
    override fun trickNote(x: Int): Msg? = if (stage != "PLAY") null else Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x) + weddings[x])
    private fun strength(x: Int, t: String) = hands[x].filter { it.suit == t }.sumOf { 1.0 + if (it.rank == 14) 0.8 else if (it.rank == 10) 0.4 else 0.0 } + hands[x].count { it.suit != t && it.rank == 14 } * 1.0 + (if (wed(x, t)) 1.0 else 0.0) + plainSuits.count { it != t && wed(x, it) } * 0.5
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "TAKE" -> plainSuits.maxOf { strength(seat, it) } - 6.2 - level * 0.35
            "BID" -> { val q = ladder[opt.id.substringAfter(':').toInt()]; val ts = if (q.red) listOf("HEARTS") else plainSuits.filter { it != "HEARTS" }
                -q.worth * 0.35 + when { 'B' in q.parts -> 2.0 - h.sumOf { (it.rank - 8).coerceAtLeast(0) } * 0.4; 'D' in q.parts -> h.count { boss(seat, it) } - 8.5; else -> ts.filter { fits(seat, q, it) }.maxOf { strength(seat, it) } - 4.0 - (if ('F' in q.parts) 1.0 else 0.0) - (if ('T' in q.parts) 3.0 else 0.0) - (if ('U' in q.parts) 2.5 else 0.0) } }
            "TRUMP" -> strength(seat, opt.id.substringAfter(':'))
            "KONTRA" -> if (seat == man) -5.0 else (trumps?.let { strength(seat, it) } ?: 0.0) - 6.5
            "CARD" -> super.value(seat, opt, rng) - if (opt.cards[0].suit == trumps && opt.cards[0].rank == 7 && h.size > 1) 3.0 else 0.0
            else -> 0.0
        }
    }
}

/** Pinochle: bid on melds and tricks together; single pack in tens, double pack in ones. */
class PinochleGame(s: GameSetup, private val double: Boolean) : AuctionGame(s) {
    override val teams = when (n) { 4 -> listOf(listOf(0, 2), listOf(1, 3)); 6 -> listOf(listOf(0, 3), listOf(1, 4), listOf(2, 5)); else -> null }
    private val widow = s.deck.toMutableList().let { d -> dealFrom(d, if (!double && n == 3) 15 else d.size / n); d }
    private val pile = mutableListOf<Card>()
    private val meld = IntArray(n)
    private val passing = if (n == 4 || n == 6) rule("cardsPassed", if (double) 4 else 0) else 0
    private val unitPip = if (double) 1 else 10
    private val floor = if (double) 50 else if (n == 3) 200 else 250
    private val stepUp = if (double) 1 else 10
    private var lastTo = -1

    init { turn = nextSeat(dealer) }

    override fun power(c: Card) = tenHigh(c)
    override fun pip(c: Card) = if (c.rank == 14 || c.rank == 10 || c.rank == 13) unitPip else 0
    override val mustHead get() = true
    override val mustTrump get() = true
    override val mustOvertrump get() = true
    override fun raises(seat: Int): List<String> { val from = bid.toIntOrNull()?.plus(stepUp) ?: floor; val best = plainSuits.maxOf { hope(seat, it) }.toInt() / stepUp * stepUp; return listOf(from, from + stepUp, from + stepUp * 5, best).filter { it >= from }.distinct().sorted().map { "$it" } }
    override fun bidName(id: String) = Msg("bidPoints", id.toInt())
    override fun nobodyBid() { man = dealer; bid = "$floor"; turn = man; log("winsAuction", SeatRef(man), said(bid)); auctionWon() }
    override fun auctionWon() { if (widow.isNotEmpty()) log("showsTalon", widow.toList()); hands[man] += widow; stage = "TRUMP" }
    override val buryCount get() = widow.size
    override fun buryPlan(seat: Int) = hands[seat].sortedBy { c -> (if (isTrump(c)) 60 else 0) + (if (c.rank == 14) 40 else 0) + (if (meldCards(hands[seat]).contains(c)) 25 else 0) + power(c) }.take(buryCount)
    private fun giveOpt(cards: List<Card>, button: Boolean) = Opt("GIVE", Msg("passCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "PASSUP" || stage == "PASSBACK") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "PASSUP" || stage == "PASSBACK") (if (cards.size == passing && hands[seat].containsAll(cards)) listOf(giveOpt(cards, false)) else emptyList()) else super.match(seat, cards)
    override val phase get() = if (stage == "PASSUP" || stage == "PASSBACK") GamePhase.PASSING else super.phase
    private fun gift(x: Int, up: Boolean) = hands[x].sortedByDescending { c -> val v = (if (isTrump(c)) 60 else 0) + (if (c.rank == 14) 30 else 0) + (if (pin(c)) 20 else 0) + power(c); if (up) v else -v }.take(passing)

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "TRUMP" -> trumpOpts()
        "PASSUP" -> listOf(giveOpt(gift(seat, true), true))
        "PASSBACK" -> listOf(giveOpt(gift(seat, false), true))
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "BID" -> speak(seat, opt)
            "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); if (passing > 0) { stage = "PASSUP"; turn = side(man).first { it != man } } else { melds(); if (widow.isNotEmpty()) stage = "BURY" else begin() } }
            "PASSUP", "PASSBACK" -> {
                val other = side(seat).first { it != seat }
                take(seat, opt.cards)
                hands[other] += opt.cards
                log("passesCards", SeatRef(seat), SeatRef(other), opt.cards.size)
                turn = man
                if (stage == "PASSUP") stage = "PASSBACK" else { melds(); if (widow.isNotEmpty()) stage = "BURY" else begin() }
            }
            "BURY" -> { take(seat, opt.cards); pile += opt.cards; begin() }
            else -> playTo(seat, opt.cards.single())
        }
    }
    private fun begin() { stage = "PLAY"; turn = man }

    private fun pin(c: Card) = c.suit == "SPADES" && c.rank == 12 || c.suit == "DIAMONDS" && c.rank == 11
    private fun meldCards(h: List<Card>) = h.filter { c -> pin(c) || c.rank in 12..13 && h.any { it.suit == c.suit && it.rank == 25 - c.rank } }
    /** Value of everything [h] can lay down with trumps [t]. */
    private fun meldWorth(h: List<Card>, t: String): Int {
        fun k(su: String, r: Int) = h.count { it.suit == su && it.rank == r }
        fun around(r: Int, base: Int): Int { val m = plainSuits.minOf { k(it, r) }; return if (m == 0) 0 else if (m == 1) base else base * 5 * if (m == 2) 2 else m * 1 }
        val runs = (10..14).minOf { k(t, it) }
        val weds = plainSuits.sumOf { su -> val m = minOf(k(su, 13), k(su, 12)) - (if (su == t) runs else 0); m * if (su == t) 4 else 2 }
        val pins = minOf(k("SPADES", 12), k("DIAMONDS", 11))
        val run = when (runs) { 0 -> 0; 1 -> 15; else -> 75 * runs }
        val pinochle = when (pins) { 0 -> 0; 1 -> 4; else -> 30 * (pins - 1) }
        val v = run + weds + pinochle + around(14, 10) + around(13, 8) + around(12, 6) + around(11, 4)
        return if (double) v else v * 10 + k(t, 9) * 10
    }
    private fun melds() { for (x in 0 until n) { meld[x] = meldWorth(hands[x], trumps!!); if (meld[x] > 0) log("meldsPoints", SeatRef(x), meld[x]) } }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        lastTo = winner
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for (t in teams ?: (0 until n).map { listOf(it) }) {
            val got = t.sumOf { pipsOf(it) } + (if (lastTo in t) (if (double) 2 else 10) else 0) + if (man in t) pile.sumOf { pip(it) } else 0
            // A meld is lost unless its side also wins a counter, or twenty points of them with the double pack.
            val total = got + if (got < (if (double) 20 else 1)) 0 else t.sumOf { meld[it] }
            val b = bid.toInt()
            give(t, if (man in t && total < b) -b else total)
            if (man in t) log(if (total >= b) "makesContract" else "failsContract", SeatRef(man), total, b)
        }
        val end = target ?: return
        val totals = (0 until n).map { s.scores[it] + points[it] }
        // The bidder counts first when several sides cross the line.
        if (totals[man] >= end) champion = man
    }

    override fun rows(viewer: Int) = super.rows(viewer)
    override fun trickNote(x: Int): Msg? = if (stage != "PLAY") null else Msg("meldTricksNote", meld[x], pipsOf(x))
    override fun gain(c: Card) = pip(c) * 4.0 / unitPip
    override val trickBase get() = 2.0
    private fun hope(x: Int, t: String): Double { val h = hands[x]; val play = h.sumOf { c -> (if (c.rank == 14) 1.6 else 0.0) + (if (c.suit == t) 0.8 else 0.0) }; return meldWorth(h, t) + (play + (if (teams != null) (if (double) 22 else 9) else 1)) * unitPip }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "BID" -> (plainSuits.maxOf { hope(seat, it) } - opt.id.substringAfter(':').toInt()) / unitPip - (if (opt.id.substringAfter(':').toInt() > (bid.toIntOrNull() ?: 0) + stepUp) 0.5 else 0.0)
        "TRUMP" -> hope(seat, opt.id.substringAfter(':'))
        else -> super.value(seat, opt, rng)
    }
}

/** Pitch and All Fours: High, Low, Jack and Game. */
class PitchGame(s: GameSetup, private val auction: Boolean) : AuctionGame(s) {
    private val stock = s.deck.toMutableList()
    override val teams = if (!auction && n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    private val origin = HashMap<Int, Int>()
    private var up: Card? = null
    init {
        dealFrom(stock, 6)
        turn = nextSeat(dealer)
        if (!auction) { turnTrump(); stage = "BEG" }
    }

    private fun turnTrump() { val c = stock.removeAt(stock.size - 1); up = c; trumps = c.suit; log("trumpTurned", c); if (c.rank == 11) { give(side(dealer), 1); log("scoresFor", SeatRef(dealer), 1, Msg("turnedJack")) } }
    override fun pip(c: Card) = when (c.rank) { 10 -> 10; 14 -> 4; 13 -> 3; 12 -> 2; 11 -> 1; else -> 0 }
    override val oneRound get() = true
    override fun raises(seat: Int) = (maxOf(2, (bid.toIntOrNull() ?: 0) + 1)..4).map { "$it" }
    // The dealer has to take two when nobody else bids.
    override fun canPass(seat: Int) = !(seat == dealer && man < 0)
    override fun bidName(id: String) = Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id == "4"
    override fun auctionWon() { stage = "PLAY"; remember() }
    private fun remember() { for (x in 0 until n) for (c in hands[x]) origin[c.id] = x }
    /** A trump may always be played, even by a Player who could follow. */
    override fun legal(seat: Int): List<Card> { val led = ledSuit ?: return hands[seat]; val same = hands[seat].filter { it.suit == led }; return if (same.isEmpty()) hands[seat] else same + if (led == trumps) emptyList() else hands[seat].filter { isTrump(it) } }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "BEG" -> listOf(Opt("STAND", Msg("stand"), strong = true), Opt("BEG", Msg("beg")))
        "ANSWER" -> listOf(Opt("GIFT", Msg("giveOnePoint")), Opt("RUN", Msg("runCards")))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id) {
            "STAND" -> { log("stands", SeatRef(seat)); begin() }
            "BEG" -> { log("begs", SeatRef(seat)); stage = "ANSWER"; turn = dealer }
            "GIFT" -> { val x = nextSeat(dealer); give(side(x), 1); log("scoresFor", SeatRef(x), 1, Msg("beg")); if (won(x)) { over = true; return }; begin() }
            "RUN" -> {
                val old = trumps
                log("runsCards", SeatRef(seat))
                do { if (stock.size <= n * 3) break; dealFrom(stock, 3); turnTrump() } while (trumps == old)
                // Everybody goes back to six cards, keeping the best.
                for (x in 0 until n) if (hands[x].size > 6) { val drop = hands[x].sortedBy { (if (isTrump(it)) 50 else 0) + it.rank }.take(hands[x].size - 6); take(x, drop); playedCards += drop.map { it.id } }
                begin()
            }
            else -> if (stage == "BID") speak(seat, opt) else { val c = opt.cards.single(); if (trumps == null) setTrumps(seat, c.suit); playTo(seat, c) }
        }
    }

    private fun begin() { stage = "PLAY"; turn = nextSeat(dealer); remember() }
    private fun won(x: Int) = target?.let { s.scores[x] + points[x] >= it } ?: false

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val sides = teams ?: (0 until n).map { listOf(it) }
        val t = captured.flatten().filter { isTrump(it) }.sortedBy { it.rank }
        val got = IntArray(sides.size)
        fun award(x: Int, what: String) { val i = sides.indexOfFirst { x in it }; got[i]++; log("scoresFor", SeatRef(x), 1, Msg(what)) }
        // With two Players the Deal can pass without a trump, and then nobody has High, Low or Jack.
        if (t.isNotEmpty()) {
            award(origin.getValue(t.last().id), "highTrump")
            award(origin.getValue(t[0].id), "lowTrump")
        }
        t.firstOrNull { it.rank == 11 }?.let { j -> award(captured.indexOfFirst { j in it }, "jackTrump") }
        val count = sides.map { q -> q.sumOf { pipsOf(it) } }
        // Level on points: nobody scores Game in Pitch; in All Fours the non-dealer does.
        val best = count.indices.filter { count[it] == count.max() }
        if (best.size == 1) award(sides[best[0]][0], "gamePoint") else if (!auction && n == 2) award(1 - dealer, "gamePoint")
        for ((i, q) in sides.withIndex()) {
            val set = auction && man in q && got[i] < bid.toInt()
            give(q, if (set) -bid.toInt() else got[i])
            if (man in q) log(if (set) "failsContract" else "makesContract", SeatRef(man), got[i], bid.toInt())
        }
        // High, Low, Jack, Game are counted in that order, and the bidder goes out first.
        if (auction && won(man)) champion = man
    }

    override fun table(viewer: Int) = if (stage == "BEG" || stage == "ANSWER") listOfNotNull(up) else super.table(viewer)
    override fun status(viewer: Int) = when (stage) { "BEG", "ANSWER" -> Msg("turnedStatus", SeatRef(turn), up!!); "PLAY" -> trumps?.let { Msg("trumpStatus", SeatRef(turn), SuitRef(it)) } ?: Msg("turnOf", SeatRef(turn)); else -> super.status(viewer) }
    override fun trickNote(x: Int): Msg? = if (stage == "PLAY") Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x)) else null
    override fun gain(c: Card) = pip(c) * 0.5 + if (isTrump(c) && c.rank == 11) 7.0 else 0.0
    override val trickBase get() = 0.5
    override fun allies(a: Int, b: Int) = a == b || teams?.any { a in it && b in it } == true || auction && man >= 0 && a != man && b != man && n > 2
    private fun est(h: List<Card>, t: String): Double { val own = h.filter { it.suit == t }; return own.sumOf { when (it.rank) { 14 -> 1.1; 13 -> 0.7; 12 -> 0.35; 11 -> 0.5; 2 -> 0.9; 3 -> 0.5; else -> 0.15 } } + h.count { it.rank == 14 || it.rank == 10 } * 0.15 }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS", "STAND" -> 0.0
        "BID" -> plainSuits.maxOf { est(hands[seat], it) } - opt.id.substringAfter(':').toInt() + 0.1
        "BEG" -> 0.9 - est(hands[seat], trumps!!)
        "GIFT" -> est(hands[seat], trumps!!) - 1.2 - (if (won(nextSeat(dealer))) 99 else 0) - (if (target != null && s.scores[nextSeat(dealer)] + 1 >= target!!) 99 else 0)
        "RUN" -> 0.0
        "CARD" -> if (trumps == null) est(hands[seat], opt.cards[0].suit) + power(opt.cards[0]) * 0.05 else super.value(seat, opt, rng)
        else -> 0.0
    }
}

/** Cinch: nine cards cut down to six, fourteen points, and both red or both black Fives worth five. */
class CinchGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val stock = s.deck.toMutableList()
    init { dealFrom(stock, 9); turn = nextSeat(dealer) }
    private fun mate(su: String) = when (su) { "CLUBS" -> "SPADES"; "SPADES" -> "CLUBS"; "HEARTS" -> "DIAMONDS"; else -> "HEARTS" }
    private fun left(c: Card, t: String?) = t != null && c.rank == 5 && c.suit == mate(t)
    override fun suitOf(c: Card) = if (left(c, trumps)) trumps!! else c.suit
    /** The off-suit Pedro ranks just below the Five of trumps. */
    override fun power(c: Card) = c.rank * 2 - if (left(c, trumps)) 1 else 0
    override fun pip(c: Card) = if (!isTrump(c)) 0 else when (c.rank) { 14, 11, 10, 2 -> 1; 5 -> 5; else -> 0 }
    override val oneRound get() = true
    override fun raises(seat: Int) = (((bid.toIntOrNull() ?: 0) + 1)..14).map { "$it" }
    override fun canPass(seat: Int) = !(seat == dealer && man < 0)
    override fun bidName(id: String) = Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id == "14"
    override fun auctionWon() { stage = "TRUMP" }
    override fun options(seat: Int) = when (stage) { "BID" -> bidOptions(seat); "TRUMP" -> trumpOpts(); else -> cardOpts(seat) }
    override fun legal(seat: Int): List<Card> { val led = ledSuit ?: return hands[seat]; val same = hands[seat].filter { suitOf(it) == led }; return if (same.isEmpty()) hands[seat] else same + if (led == trumps) emptyList() else hands[seat].filter { isTrump(it) } }
    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "BID" -> speak(seat, opt)
            "TRUMP" -> {
                setTrumps(seat, opt.id.substringAfter(':'))
                // Everybody throws all plain cards and draws back to six; the dealer then robs the pack of its trumps.
                val order = (1..4).map { (dealer + it) % 4 }
                val spare = mutableListOf<Card>()
                for (x in order) {
                    val keep = hands[x].filter { isTrump(it) }.sortedByDescending { pip(it) * 10 + power(it) }.take(6)
                    val thrown = hands[x].filter { it !in keep }.sortedByDescending { it.rank }.toMutableList()
                    val gone = thrown.size
                    hands[x].clear()
                    hands[x] += keep
                    if (x != dealer) while (hands[x].size < 6 && stock.isNotEmpty()) hands[x] += stock.removeAt(stock.size - 1)
                    // A pack that runs out leaves the last Players some of their own plain cards.
                    if (x != dealer) while (hands[x].size < 6) hands[x] += thrown.removeAt(0)
                    playedCards += thrown.map { it.id }
                    log("exchanges", SeatRef(x), gone)
                    if (x == dealer) spare += thrown
                }
                val rob = stock.sortedByDescending { (if (isTrump(it)) 100 else 0) + power(it) }
                for (c in rob) if (hands[dealer].size < 6) { hands[dealer] += c; stock.remove(c) }
                while (hands[dealer].size < 6) hands[dealer] += spare.removeAt(0)
                playedCards += stock.map { it.id }
                stage = "PLAY"
                turn = man
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 4)
        val mine = us.sumOf { pipsOf(it) }
        val his = them.sumOf { pipsOf(it) }
        val b = bid.toInt()
        // Made: the higher count scores the difference. Set: the defenders score fourteen and the shortfall.
        if (mine >= b) { if (mine > his) give(us, mine - his) else give(them, his - mine) } else give(them, 14 + b - mine)
        log(if (mine >= b) "makesContract" else "failsContract", SeatRef(man), mine, b)
    }
    override fun status(viewer: Int) = if (stage == "PLAY") Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!)) else super.status(viewer)
    override fun trickNote(x: Int): Msg? = if (stage == "PLAY") Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x)) else null
    override fun gain(c: Card) = pip(c) * 1.5
    override val trickBase get() = 0.4
    private fun est(h: List<Card>, t: String) = h.filter { it.suit == t || left(it, t) }.sumOf { when (it.rank) { 14 -> 2.4; 13 -> 1.7; 12 -> 1.0; 5 -> 1.2; else -> 0.6 } }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "BID" -> plainSuits.maxOf { est(hands[seat], it) } + 2.0 - opt.id.substringAfter(':').toInt()
        "TRUMP" -> est(hands[seat], opt.id.substringAfter(':'))
        else -> super.value(seat, opt, rng)
    }
}

/** Crown 57: four colours, a five-card nest, and a Crown that beats every trump. */
class CrownGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val nest = s.deck.toMutableList().let { d -> dealFrom(d, 13); d }
    private val colours = s.deck.map { it.suit }.filter { it != "CROWN" }.distinct().sorted()
    private val bonus = rule("mostTricksBonus", true)
    private val most = if (bonus) 200 else 180
    init { turn = nextSeat(dealer) }
    private fun crown(c: Card) = c.suit == "CROWN"
    override fun suitOf(c: Card) = if (crown(c)) trumps ?: "CROWN" else c.suit
    override fun power(c: Card) = if (crown(c)) 30 else if (c.rank == 1) 15 else c.rank
    override fun pip(c: Card) = if (crown(c)) 20 else when (c.rank) { 1 -> 15; 14, 10 -> 10; 5 -> 5; else -> 0 }
    override fun raises(seat: Int) = ((bid.toIntOrNull()?.plus(5) ?: 70)..most step 5).map { "$it" }
    override fun bidName(id: String) = Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id.toInt() == most
    override fun nobodyBid() { man = dealer; bid = "70"; turn = man; log("winsAuction", SeatRef(man), said(bid)); auctionWon() }
    override fun auctionWon() { hands[man] += nest; nest.clear(); stage = "BURY" }
    override val buryCount get() = 5
    private fun best(x: Int) = colours.maxBy { t -> hands[x].filter { it.suit == t }.sumOf { 6.0 + power(it) * 0.4 } }
    override fun buryPlan(seat: Int) = best(seat).let { t -> hands[seat].sortedBy { (if (it.suit == t) 40 else 0) + (if (crown(it)) 99 else 0) + (if (it.rank == 1) 25 else 0) + power(it) }.take(5) }
    override fun options(seat: Int) = when (stage) { "BID" -> bidOptions(seat); "BURY" -> listOf(buryOpt(buryPlan(seat), true)); "TRUMP" -> colours.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }; else -> cardOpts(seat) }
    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "BID" -> speak(seat, opt)
            "BURY" -> { take(seat, opt.cards); nest += opt.cards; log("exchanges", SeatRef(seat), 5); stage = "TRUMP" }
            "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); stage = "PLAY"; turn = nextSeat(dealer) }
            else -> playTo(seat, opt.cards.single())
        }
    }
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        // The last trick takes the nest.
        captured[winner] += nest
        val got = teams.map { t -> t.sumOf { pipsOf(it) } + if (bonus && t.sumOf { tricks[it] } >= 7) 20 else 0 }
        val b = bid.toInt()
        for ((i, t) in teams.withIndex()) give(t, if (man % 2 == i && got[i] < b) -b else got[i])
        log(if (got[man % 2] >= b) "makesContract" else "failsContract", SeatRef(man), got[man % 2], b)
    }
    override fun trickNote(x: Int): Msg? = if (stage == "PLAY") Msg(if (x == man) "declarerNote" else "pointsNote", pipsOf(x)) else null
    override fun gain(c: Card) = pip(c) * 0.6
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "BID" -> (plainEst(seat) - opt.id.substringAfter(':').toInt()) / 5
        "TRUMP" -> hands[seat].filter { it.suit == opt.id.substringAfter(':') }.sumOf { 6.0 + power(it) * 0.4 }
        else -> super.value(seat, opt, rng)
    }
    private fun plainEst(x: Int) = 48.0 + hands[x].count { it.suit == best(x) } * 7.0 + hands[x].count { it.rank == 1 } * 9 + (if (hands[x].any { crown(it) }) 22 else 0) + hands[x].count { it.rank == 14 } * 4
}

internal val highTrumpGames: Map<String, GameSpec> = mapOf(
    "skat" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(0, 0, 250, 500))) { SkatGame(it) },
    "schafkopf" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("geierAllowed", false, "Geier", "Adds the Geier, a solo in which only the four Obers are trumps. It ranks with the Wenz."))) { SchafkopfGame(it) },
    "sheepshead" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.pick("sheepsheadPartner", "JACK", listOf("JACK", "ACE"), "Partner", "Jack: whoever holds the Jack of Diamonds is the picker's partner. Ace: the picker calls an Ace."))) { SheepsheadGame(it) },
    "doppelkopf" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("withoutNines", false, "Without Nines", "The Nines are left out, so everybody holds ten cards."),
        GameRules.flag("secondTenWins", false, "Second Ten Beats the First", "When both Tens of Hearts fall in one trick, the second one wins it."), GameRules.flag("piglets", false, "Piglets", "Whoever is dealt both Aces of Diamonds holds the two highest trumps."))) { DoppelkopfGame(it) },
    "french-tarot" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("petiteAllowed", true, "Petite", "The lowest contract may be bid. Off: the bidding starts at Garde."), GameRules.flag("handfulBonus", true, "Handfuls", "A Player with many trumps may show them for a bonus."))) { FrenchTarotGame(it) },
    "konigrufen-tarock" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("trischakenAllowed", true, "Trischaken", "The eldest hand may choose Trischaken, where everybody plays alone and avoids points."))) { KonigrufenGame(it) },
    "ulti" to GameSpec(drops = staleTrickKeys) { UltiGame(it) },
    "pinochle" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(1500, 1000, 1500, 0), GameRules.pick("cardsPassed", 0, listOf(0, 3, 4), "Cards Passed", "Cards the bidder and the partner exchange once trumps are named."))) { PinochleGame(it, false) },
    "double-deck-pinochle" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(500, 250, 500, 0), GameRules.pick("cardsPassed", 4, listOf(0, 3, 4), "Cards Passed", "Cards the bidder and the partner exchange once trumps are named."))) { PinochleGame(it, true) },
    "pitch-setback" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(11, 7, 11, 21, 0))) { PitchGame(it, true) },
    "all-fours" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(7, 7, 11, 14, 0))) { PitchGame(it, false) },
    "cinch-double-pedro" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(51, 51, 61, 0))) { CinchGame(it) },
    "crown-57" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(500, 300, 500, 0), GameRules.flag("mostTricksBonus", true, "Most Tricks Bonus", "The side with more tricks scores 20 points."))) { CrownGame(it) }
)
