package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.math.abs
import kotlin.random.Random

/** Trick games opened by an auction. A game lists the bids above the last one; the winner then names the terms. */
abstract class AuctionGame(s: GameSetup) : TrickGame(s) {
    protected var stage = "BID"
    /** The Seat with the best bid so far, and that bid's id. */
    protected var man = -1
    protected var bid = ""
    protected val passed = BooleanArray(n)
    protected var spoken = 0

    /** Everybody speaks once instead of bidding on until the others pass. */
    protected open val oneRound get() = false
    /** Bids above the current one, as option ids after `BID:`. */
    protected abstract fun raises(seat: Int): List<String>
    protected abstract fun bidName(id: String): Msg
    /** [bidName] inside a sentence, where a plain number needs no "Bid" in front. */
    protected fun said(id: String): Any = bidName(id).let { if (it.key == "bidPoints") it.args[0] else it }
    /** The best possible bid ends the auction. */
    protected open fun closes(id: String) = false
    protected open fun canPass(seat: Int) = true
    protected open val opener get() = nextSeat(dealer)
    /** Called with [turn] on the winner. */
    protected abstract fun auctionWon()
    protected open fun nobodyBid() { log("allPassed"); over = true }

    override val phase get() = when (stage) { "PLAY" -> GamePhase.PLAYING; "BURY", "SWAP", "STAY" -> GamePhase.PASSING; else -> GamePhase.BIDDING }
    protected fun bidOptions(seat: Int): List<Opt> = (if (canPass(seat)) listOf(Opt("PASS", Msg("pass"), strong = true)) else emptyList()) + raises(seat).map { Opt("BID:$it", bidName(it)) }

    protected fun speak(seat: Int, opt: Opt) {
        spoken++
        if (opt.id == "PASS") { passed[seat] = true; log("passes", SeatRef(seat)) } else { bid = opt.id.substringAfter(':'); man = seat; log("bidsGame", SeatRef(seat), said(bid)) }
        val left = (0 until n).filter { !passed[it] && it != man && inPlay(it) }
        val done = if (oneRound) spoken >= liveSeats.size else left.isEmpty()
        if (man >= 0 && closes(bid) || done) {
            if (man < 0) return nobodyBid()
            log("winsAuction", SeatRef(man), said(bid))
            turn = man
            auctionWon()
        } else turn = nextSeat(seat) { inPlay(it) && !passed[it] }
    }

    // Burying: any [buryCount] cards of the hand that [mayBury] allows.
    protected open val buryCount get() = 0
    protected open fun mayBury(c: Card) = true
    protected open fun buryPlan(seat: Int): List<Card> = hands[seat].filter { mayBury(it) }.sortedBy { power(it) + (if (isTrump(it)) 50 else 0) + gain(it) - hands[seat].count { c -> suitOf(c) == suitOf(it) } * 0.3 }.take(buryCount)
    protected fun buryOpt(cards: List<Card>, button: Boolean) = Opt("BURY", Msg("buryCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "BURY") hands[seat].filter { mayBury(it) }.map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "BURY") (if (cards.size == buryCount && hands[seat].containsAll(cards) && cards.all { mayBury(it) }) listOf(buryOpt(cards, false)) else emptyList()) else super.match(seat, cards)

    protected fun trumpOpts(noTrump: Boolean = false) = plainSuits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) } + if (noTrump) listOf(Opt("TRUMP:NONE", Msg("noTrump"))) else emptyList()
    protected fun setTrumps(seat: Int, id: String) {
        trumps = id.takeIf { it != "NONE" }
        if (trumps == null) log("playsNoTrump", SeatRef(seat)) else log("makesTrumps", SeatRef(seat), SuitRef(trumps!!))
    }

    protected fun side(x: Int): List<Int> = teams?.first { x in it } ?: listOf(x)
    protected fun give(t: List<Int>, k: Int) { for (x in t) points[x] += k }
    override fun status(viewer: Int) = when (stage) {
        "BID" -> Msg("auctionStatus", SeatRef(turn), if (man < 0) Msg("noBidYet") else said(bid))
        "PLAY" -> Msg("contractGameStatus", SeatRef(turn), SeatRef(man), said(bid))
        "TRUMP" -> Msg("choosesTrumps", SeatRef(turn))
        "WAY", "KING", "HALF", "SAY" -> Msg("decideStatus", SeatRef(turn))
        "KONTRA" -> Msg("doubleStatus", SeatRef(turn))
        else -> Msg("exchangeStatus", SeatRef(turn))
    }
    override fun trickNote(x: Int): Msg? = if (x == man && stage != "BID") Msg("declarerNote", tricks[x]) else super.trickNote(x)
    override fun allies(a: Int, b: Int) = if (teams != null || man < 0) super.allies(a, b) else (a == man) == (b == man)
}

/** Tarneeb: bid seven to thirteen tricks for a partnership and name the trumps. */
class TarneebGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    init { dealAll(s.deck.toMutableList()); turn = opener }
    override fun raises(seat: Int) = (maxOf(7, (bid.toIntOrNull() ?: 0) + 1)..13).map { "$it" }
    override fun bidName(id: String) = Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id == "13"
    override fun auctionWon() { stage = "TRUMP" }
    override fun options(seat: Int) = when (stage) { "BID" -> bidOptions(seat); "TRUMP" -> trumpOpts(rule("noTrumpAllowed", false)); else -> cardOpts(seat) }
    override fun apply(seat: Int, opt: Opt) = when (stage) { "BID" -> speak(seat, opt); "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); stage = "PLAY" }; else -> playTo(seat, opt.cards.single()) }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val b = bid.toInt()
        val us = side(man)
        val them = side((man + 1) % 4)
        val got = us.sumOf { tricks[it] }
        when {
            b == 13 -> if (got == 13) give(us, 26) else { give(us, -16); give(them, 2 * (13 - got)) }
            got == 13 -> give(us, 16)
            got >= b -> give(us, got)
            else -> { give(us, -b); give(them, 13 - got) }
        }
        if (got == 13) log("kaboot", us.map { SeatRef(it) })
        log(if (got >= b) "makesContract" else "failsContract", SeatRef(man), got, b)
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        // A partner is good for three tricks or so.
        "BID" -> plainSuits.maxOf { trickHope(hands[seat], it) + hands[seat].count { c -> c.suit == it } * 0.12 } + 2.4 - opt.id.substringAfter(':').toInt()
        "TRUMP" -> opt.id.substringAfter(':').let { if (it == "NONE") trickHope(hands[seat], null) - 0.5 else trickHope(hands[seat], it) + hands[seat].count { c -> c.suit == it } * 0.12 }
        else -> super.value(seat, opt, rng)
    }
}

/** Kaiser: eight tricks, a good Five of Hearts, a bad Three of Spades, and one round of bids. */
class KaiserGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val least = rule("minimumBid", 6)
    init { dealAll(s.deck.toMutableList()); turn = opener }
    override val oneRound get() = true
    override fun pip(c: Card) = if (c.suit == "HEARTS" && c.rank == 5) 5 else if (c.suit == "SPADES" && c.rank == 3) -3 else 0
    private fun level(id: String) = id.dropLast(1).toInt()
    private fun no(id: String) = id.endsWith("N")
    private fun height(id: String) = if (id.isEmpty()) 0 else level(id) * 2 + if (no(id)) 1 else 0
    // The dealer speaks last and may take the bid by matching it.
    override fun raises(seat: Int) = (least..12).flatMap { listOf("${it}S", "${it}N") }.filter { height(it) > height(bid) || seat == dealer && height(it) == height(bid) }
    override fun bidName(id: String) = if (no(id)) Msg("bidTricks", level(id), Msg("noTrump")) else Msg("bidPoints", level(id))
    override fun canPass(seat: Int) = !(seat == dealer && man < 0)
    override fun auctionWon() { if (no(bid)) { setTrumps(man, "NONE"); stage = "PLAY" } else stage = "TRUMP" }
    override fun options(seat: Int) = when (stage) { "BID" -> bidOptions(seat); "TRUMP" -> trumpOpts(); else -> cardOpts(seat) }
    override fun apply(seat: Int, opt: Opt) = when (stage) { "BID" -> speak(seat, opt); "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); stage = "PLAY" }; else -> playTo(seat, opt.cards.single()) }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 4)
        fun total(t: List<Int>) = t.sumOf { tricks[it] + pipsOf(it) }
        val got = total(us)
        val b = level(bid)
        val k = if (no(bid)) 2 else 1
        give(us, k * if (got >= b) got else -b)
        // A side at 45 can only finish on its own bid.
        val rest = total(them)
        if (rest < 0 || s.scores[them[0]] < rule("biddersOnlyFrom", 45)) give(them, rest) else log("heldAt", them.map { SeatRef(it) }, s.scores[them[0]])
        log(if (got >= b) "makesContract" else "failsContract", SeatRef(man), got, b)
    }

    override fun trickNote(x: Int) = Msg(if (x == man) "declarerNote" else "pointsNote", tricks[x] + pipsOf(x))
    override fun gain(c: Card) = pip(c) * 2.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        fun est(t: String?) = trickHope(hands[seat], t) + (if (t != null) hands[seat].count { it.suit == t } * 0.15 else 0.0) + 1.2
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> opt.id.substringAfter(':').let { b -> (if (no(b)) est(null) - 1.0 else plainSuits.maxOf { est(it) }) - level(b) }
            "TRUMP" -> est(opt.id.substringAfter(':'))
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Bid Whist: books above six, uptown or downtown, a six-card kitty and two Jokers. */
class BidWhistGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val kitty = s.deck.toMutableList().let { d -> dealFrom(d, 12); d }
    private var down = false
    private val least = rule("minimumBid", 4)
    init { turn = opener }

    private fun joker(c: Card) = c.suit == "JOKER"
    override fun suitOf(c: Card) = if (joker(c)) trumps ?: "JOKER" else c.suit
    /** Downtown the low cards are best, with the Ace good both ways. */
    override fun power(c: Card) = if (joker(c)) (if (c.attributes["color"] == "RED") 31 else 30) else if (!down) c.rank else if (c.rank == 14) 20 else 15 - c.rank
    override fun legal(seat: Int): List<Card> {
        // At no trump the Jokers are worthless and wait until a Player is out of the suit led.
        if (trumps == null && trick.isEmpty()) return hands[seat].filter { !joker(it) }.ifEmpty { hands[seat] }
        return super.legal(seat)
    }

    override val oneRound get() = true
    private fun level(id: String) = id.dropLast(1).toInt()
    private fun height(id: String) = if (id.isEmpty()) 0 else level(id) * 2 + if (id.endsWith("N")) 1 else 0
    override fun raises(seat: Int) = (least..7).flatMap { listOf("${it}U", "${it}D", "${it}N") }.filter { height(it) > height(bid) }
    override fun bidName(id: String) = Msg("bidDirection", level(id), Msg(when (id.last()) { 'U' -> "uptown"; 'D' -> "downtown"; else -> "noTrump" }))
    override fun canPass(seat: Int) = !(seat == dealer && man < 0)
    override fun auctionWon() { down = bid.endsWith("D"); hands[man] += kitty; log("showsTalon", kitty.toList()); if (bid.endsWith("N")) stage = "WAY" else stage = "TRUMP" }
    override val buryCount get() = 6
    override fun options(seat: Int) = when (stage) {
        "BID" -> bidOptions(seat)
        "WAY" -> listOf(Opt("WAY:U", Msg("uptown")), Opt("WAY:D", Msg("downtown")))
        "TRUMP" -> trumpOpts()
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        else -> cardOpts(seat)
    }
    override fun buryPlan(seat: Int) = hands[seat].sortedBy { if (joker(it)) (if (trumps == null) -10 else 99) else power(it) + if (isTrump(it)) 40 else 0 }.take(6)

    override fun apply(seat: Int, opt: Opt) = when (stage) {
        "BID" -> speak(seat, opt)
        "WAY" -> { down = opt.id == "WAY:D"; log("playsWay", SeatRef(seat), Msg(if (down) "downtown" else "uptown")); setTrumps(seat, "NONE"); stage = "BURY" }
        "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); stage = "BURY" }
        "BURY" -> { take(seat, opt.cards); playedCards += opt.cards.map { it.id }; tricks[seat]++; stage = "PLAY" }
        else -> playTo(seat, opt.cards.single())
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val got = us.sumOf { tricks[it] }
        val b = level(bid)
        val k = if (trumps == null) 2 else 1
        give(us, k * if (got - 6 >= b) got - 6 else -b)
        if (got == 13) log("boston", us.map { SeatRef(it) })
        log(if (got - 6 >= b) "makesContract" else "failsContract", SeatRef(man), got, b + 6)
        val t = target ?: return
        // Falling as far below zero loses the Match.
        if (s.scores[man] + points[man] <= -t) champion = (man + 1) % 4
    }

    private fun flip(h: List<Card>, d: Boolean, t: String?): Double = trickHope(h.filter { !joker(it) || t != null }, t, 4, { if (joker(it)) t!! else it.suit }, { if (joker(it)) 30 else if (!d) it.rank else if (it.rank == 14) 14 else 15 - it.rank })
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        // The kitty and the partner are worth about four books.
        "BID" -> opt.id.substringAfter(':').let { b -> (if (b.endsWith("N")) maxOf(flip(hands[seat], false, null), flip(hands[seat], true, null)) - 1.2 else plainSuits.maxOf { t -> flip(hands[seat], b.endsWith("D"), t) }) + 4.6 - 6 - level(b) }
        "WAY" -> flip(hands[seat], opt.id == "WAY:D", null)
        "TRUMP" -> flip(hands[seat], down, opt.id.substringAfter(':'))
        else -> super.value(seat, opt, rng)
    }
}

/** Shelem: Aces, Tens and Fives count, and the bidder leads the trumps after changing four cards. */
class ShelemGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val kitty = s.deck.toMutableList().let { d -> dealFrom(d, 12); d }
    private val buried = mutableListOf<Card>()
    init { turn = opener }
    override fun pip(c: Card) = when (c.rank) { 14, 10 -> 10; 5 -> 5; else -> 0 }
    override fun raises(seat: Int) = ((bid.toIntOrNull()?.plus(5) ?: 100)..165 step 5).map { "$it" }
    override fun bidName(id: String) = if (id == "165") Msg("shelem") else Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id == "165"
    override fun auctionWon() { hands[man] += kitty; stage = "BURY" }
    override val buryCount get() = 4
    private fun best(x: Int) = plainSuits.maxBy { t -> hands[x].filter { it.suit == t }.sumOf { 6.0 + it.rank * 0.4 } }
    override fun buryPlan(seat: Int) = best(seat).let { t -> hands[seat].sortedBy { c -> (if (c.suit == t) 40 else 0) + c.rank - (if (c.rank == 14) -20 else 0) - hands[seat].count { it.suit == c.suit } * 0.5 }.take(4) }
    override fun options(seat: Int) = when (stage) { "BID" -> bidOptions(seat); "BURY" -> listOf(buryOpt(buryPlan(seat), true)); else -> cardOpts(seat) }
    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "BID" -> speak(seat, opt)
            "BURY" -> { take(seat, opt.cards); buried += opt.cards; log("exchanges", SeatRef(seat), 4); stage = "PLAY" }
            else -> { if (trumps == null) setTrumps(seat, opt.cards[0].suit); playTo(seat, opt.cards.single()) }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 4)
        val got = us.sumOf { tricks[it] * 5 + pipsOf(it) } + 5 + buried.sumOf { pip(it) }
        val b = bid.toInt()
        when {
            got == 165 -> { give(us, 330); log("shelemMade", us.map { SeatRef(it) }) }
            got >= b -> give(us, got)
            // Taking less than the defenders doubles the loss.
            else -> give(us, if (b == 165 || got < 165 - got && rule("doublePenalty", true)) -2 * b else -b)
        }
        give(them, 165 - got)
        log(if (got >= b) "makesContract" else "failsContract", SeatRef(man), got, b)
    }

    override fun trickNote(x: Int) = Msg(if (x == man) "declarerNote" else "pointsNote", tricks[x] * 5 + pipsOf(x))
    override val trickBase get() = 5.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "BID" -> (best(seat).let { t -> trickHope(hands[seat], t) + hands[seat].count { it.suit == t } * 0.2 } * 11 + 52 - opt.id.substringAfter(':').toInt()) / 5
        "CARD" -> if (trumps == null) hands[seat].filter { it.suit == opt.cards[0].suit }.sumOf { 6.0 + it.rank * 0.4 } + opt.cards[0].rank * 0.2 else super.value(seat, opt, rng)
        else -> 0.0
    }
}

/** Kout Bo 6: two teams of three, nine tricks, and two Jokers that may be played at any time. */
class KoutGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2, 4), listOf(1, 3, 5))
    private var forced = false
    init { dealAll(s.deck.toMutableList()); turn = opener }
    private fun joker(c: Card) = c.suit == "JOKER"
    private fun red(c: Card) = joker(c) && c.attributes["color"] == "RED"
    override fun suitOf(c: Card) = if (joker(c)) trumps ?: "JOKER" else c.suit
    /** Red Joker, Ace of trumps, black Joker, then the other trumps. */
    override fun power(c: Card) = if (red(c)) 32 else if (joker(c)) 30 else if (c.suit == trumps && c.rank == 14) 31 else c.rank
    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        if (trick.isEmpty()) {
            val gone = s.deck.count { it.suit == trumps && it.rank >= 11 && it.id in playedCards } == 4
            return h.filter { !joker(it) || gone || bid == "9" || bid == "8" && red(it) }.ifEmpty { h }
        }
        val same = h.filter { !joker(it) && it.suit == (if (joker(trick[0].second)) trumps else trick[0].second.suit) }
        return if (same.isEmpty()) h else same + h.filter { joker(it) }
    }

    override fun raises(seat: Int) = (((bid.toIntOrNull() ?: 4) + 1)..9).map { "$it" }
    override fun bidName(id: String) = if (id == "9") Msg("bawn") else Msg("bidPoints", id.toInt())
    override fun closes(id: String) = id == "9"
    // The last Player to speak has to take five when nobody else bids.
    override fun canPass(seat: Int) = !(man < 0 && passed.count { it } == 5)
    override fun auctionWon() { forced = spoken == 6 && bid == "5" && passed.count { it } == 5; stage = "TRUMP" }
    override fun options(seat: Int) = when (stage) { "BID" -> bidOptions(seat); "TRUMP" -> trumpOpts(); else -> cardOpts(seat) }
    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "BID" -> speak(seat, opt)
            "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); stage = "PLAY" }
            else -> {
                val c = opt.cards.single()
                // A Joker led to the last trick lets the next card name the trumps.
                if (trick.size == 1 && joker(trick[0].second) && hands[seat].size == 1 && !joker(c) && c.suit != trumps) { trumps = c.suit; log("trumpIs", SuitRef(c.suit)) }
                playTo(seat, c)
            }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 6)
        val got = us.sumOf { tricks[it] }
        val b = bid.toInt()
        if (got >= b) give(us, if (b == 9) 36 else got) else give(them, if (forced) 5 else 2 * b)
        log(if (got >= b) "makesContract" else "failsContract", SeatRef(man), got, b)
        // Fifty-one to nothing ends the Match early, and so does a Bawn in the first Deal.
        val a = s.scores[0] + points[0]
        val c = s.scores[1] + points[1]
        if (maxOf(a, c) >= 51 && minOf(a, c) == 0 || b == 9 && got == 9 && s.dealNumber <= 1) champion = if (a > c) 0 else 1
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        fun est(t: String) = trickHope(hands[seat], t, 6, { if (joker(it)) t else it.suit }, { if (joker(it)) 30 else it.rank })
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> plainSuits.maxOf { est(it) } + 2.4 - opt.id.substringAfter(':').toInt()
            "TRUMP" -> est(opt.id.substringAfter(':'))
            else -> super.value(seat, opt, rng) - if (joker(opt.cards[0]) && trick.sumOf { 1L } < 2) 1.0 else 0.0
        }
    }
}

/** Shared by the Euchre games: the Jack of trumps on top and the Jack of the same colour next. */
abstract class BowerGame(s: GameSetup) : AuctionGame(s) {
    protected fun mate(su: String) = when (su) { "CLUBS" -> "SPADES"; "SPADES" -> "CLUBS"; "HEARTS" -> "DIAMONDS"; else -> "HEARTS" }
    protected fun suitUnder(c: Card, t: String?) = if (t != null && c.rank == 11 && c.suit == mate(t)) t else c.suit
    protected fun powerUnder(c: Card, t: String?) = if (t != null && c.rank == 11) (if (c.suit == t) 31 else if (c.suit == mate(t)) 30 else c.rank) else c.rank
    override fun suitOf(c: Card) = suitUnder(c, trumps)
    override fun power(c: Card) = powerUnder(c, trumps)
    protected fun est(h: List<Card>, t: String?) = h.sumOf { c -> if (t != null && suitUnder(c, t) == t) when (powerUnder(c, t)) { 31 -> 1.0; 30 -> 0.9; 14 -> 0.75; 13 -> 0.6; else -> 0.45 } else when (c.rank) { 14 -> 0.6; 13 -> 0.2; else -> 0.0 } }
    protected fun soloLeads(x: Int) = nextSeat(x) { plays(it) }
}

/** Euchre: order up the turned card or name another suit, win three of five tricks, and go alone for four. */
class EuchreGame(s: GameSetup) : BowerGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val up: Card
    private var alone = false
    private var defends = -1

    init { val d = s.deck.toMutableList(); dealFrom(d, 5); up = d.last(); log("trumpTurned", up); stage = "UP"; turn = opener }

    override fun raises(seat: Int) = emptyList<String>()
    override fun bidName(id: String) = Msg(if (alone) "goingAlone" else "maker")
    override fun auctionWon() = Unit
    override fun plays(seat: Int) = !(alone && seat == (man + 2) % 4)
    override val buryCount get() = 1
    override fun buryPlan(seat: Int) = listOf(hands[seat].minBy { power(it) + (if (isTrump(it)) 40 else 0) + if (hands[seat].count { c -> suitOf(c) == suitOf(it) } == 1) -3 else 0 })

    override fun options(seat: Int): List<Opt> = when (stage) {
        "UP" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("ORDER", Msg(if (seat == dealer) "takeUp" else "orderUp", up)), Opt("ORDER:ALONE", Msg("orderUpAlone", up)))
        "NAME" -> (if (seat == dealer && rule("stickTheDealer", true)) emptyList() else listOf(Opt("PASS", Msg("pass"), strong = true))) +
            plainSuits.filter { it != up.suit }.flatMap { listOf(Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))), Opt("TRUMP:$it:ALONE", Msg("trumpsAlone", SuitRef(it)))) }
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> {
                log("passes", SeatRef(seat))
                turn = nextSeat(seat)
                if (seat == dealer) { if (stage == "NAME") { log("allPassed"); over = true } else { stage = "NAME"; log("turnsDown", SeatRef(seat), up) } }
            }
            "ORDER", "TRUMP" -> {
                man = seat
                alone = opt.id.endsWith("ALONE")
                val pick = opt.id.startsWith("ORDER")
                setTrumps(seat, if (pick) up.suit else opt.id.split(":")[1])
                if (alone) log("playsAlone", SeatRef(seat))
                if (pick && plays(dealer)) { hands[dealer] += up; stage = "BURY"; turn = dealer } else begin()
            }
            "BURY" -> { take(seat, opt.cards); playedCards += opt.cards.map { it.id }; begin() }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun begin() { stage = "PLAY"; turn = nextSeat(dealer) { plays(it) } }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if ((0..3).any { plays(it) && hands[it].isNotEmpty() }) return
        over = true
        val us = side(man)
        val got = us.sumOf { tricks[it] }
        if (got >= 3) give(us, if (got == 5) (if (alone) 4 else 2) else 1) else give(side((man + 1) % 4), 2)
        log(if (got >= 3) (if (got == 5) "march" else "makesContract") else "euchred", SeatRef(man), got, 3)
    }

    override fun table(viewer: Int) = if (stage == "UP") listOf(up) else super.table(viewer)
    override fun status(viewer: Int) = when (stage) { "UP" -> Msg("turnedStatus", SeatRef(turn), up); "NAME" -> Msg("choosesTrumps", SeatRef(turn)); "BURY" -> Msg("exchangeStatus", SeatRef(turn)); else -> Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "ORDER" -> (if (seat == dealer) est((h + up).sortedBy { powerUnder(it, up.suit) + if (suitUnder(it, up.suit) == up.suit) 40 else 0 }.drop(1), up.suit) else est(h, up.suit) + if (seat == (dealer + 2) % 4) 0.5 else -0.6).let { if (opt.id.endsWith("ALONE")) it * 1.5 - 6.0 else it - 2.0 }
            "TRUMP" -> est(h, opt.id.split(":")[1]).let { if (opt.id.endsWith("ALONE")) it * 1.5 - 6.0 else it - 2.0 }
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Buck Euchre: everybody for themselves, counting down. Stay in and you must win a trick. */
class BuckEuchreGame(s: GameSetup) : BowerGame(s) {
    private val up: Card
    private val staying = BooleanArray(n) { true }
    private var asked = 0
    private var dirty = false

    init {
        val d = s.deck.toMutableList()
        dealFrom(d, 5)
        up = d.last()
        log("trumpTurned", up)
        turn = opener
        if (up.suit == "CLUBS" && rule("dirtyClubsForcedStay", true)) { dirty = true; trumps = "CLUBS"; log("dirtyClubs"); stage = "PLAY" } else stage = "UP"
    }

    override fun raises(seat: Int) = emptyList<String>()
    override fun bidName(id: String) = Msg("maker")
    override fun auctionWon() = Unit
    override fun plays(seat: Int) = staying[seat]
    override val buryCount get() = 1
    override fun buryPlan(seat: Int) = listOf(hands[seat].minBy { power(it) + (if (isTrump(it)) 40 else 0) })
    override fun options(seat: Int): List<Opt> = when (stage) {
        "UP" -> listOf(Opt("PASS", Msg("pass"), strong = true), Opt("ORDER", Msg(if (seat == dealer) "takeUp" else "orderUp", up)))
        "NAME" -> listOf(Opt("PASS", Msg("pass"), strong = true)) + plainSuits.filter { it != up.suit }.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        "STAY" -> listOf(Opt("IN", Msg("stayIn")), Opt("OUT", Msg("dropOut")))
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> {
                log("passes", SeatRef(seat))
                turn = nextSeat(seat)
                // With no maker the hand is played without trumps and nobody may drop out.
                if (seat == dealer) { if (stage == "NAME") { log("noTrumpsThisTime"); stage = "PLAY" } else { stage = "NAME"; log("turnsDown", SeatRef(seat), up) } }
            }
            "ORDER", "TRUMP" -> {
                man = seat
                setTrumps(seat, if (opt.id == "ORDER") up.suit else opt.id.substringAfter(':'))
                if (opt.id == "ORDER") { hands[dealer] += up; stage = "BURY"; turn = dealer } else ask()
            }
            "BURY" -> { take(seat, opt.cards); playedCards += opt.cards.map { it.id }; ask() }
            "IN", "OUT" -> {
                staying[seat] = opt.id == "IN"
                log(if (staying[seat]) "staysIn" else "dropsOut", SeatRef(seat))
                if (++asked == n - 1) begin() else turn = nextSeat(seat)
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun ask() { stage = "STAY"; turn = nextSeat(man) }
    private fun begin() {
        stage = "PLAY"
        turn = nextSeat(dealer) { plays(it) }
        // Nobody left to play against: the maker takes every trick.
        if (staying.count { it } == 1) { tricks[man] = 5; score() }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) { if ((0 until n).none { plays(it) && hands[it].isNotEmpty() }) score() }
    private fun score() {
        over = true
        for (x in 0 until n) if (staying[x]) {
            val need = if (x == man) 3 else 1
            points[x] = if (tricks[x] >= need) tricks[x] else -5
            if (tricks[x] < need) log("isBucked", SeatRef(x))
        }
        if (staying.count { it } > 1 && tricks.max() == 5) champion = tricks.indexOfFirst { it == 5 }.also { log("sweepsAll", SeatRef(it)) }
    }

    override fun table(viewer: Int) = if (stage == "UP") listOf(up) else super.table(viewer)
    override fun trickNote(x: Int) = if (!staying[x]) Msg("outNote") else super.trickNote(x)
    override fun status(viewer: Int) = when (stage) { "UP" -> Msg("turnedStatus", SeatRef(turn), up); "NAME" -> Msg("choosesTrumps", SeatRef(turn)); "STAY" -> Msg("stayStatus", SeatRef(turn)); "BURY" -> Msg("exchangeStatus", SeatRef(turn)); else -> trumps?.let { Msg("trumpStatus", SeatRef(turn), SuitRef(it)) } ?: Msg("turnOf", SeatRef(turn)) }
    override fun allies(a: Int, b: Int) = a == b
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "PASS", "OUT" -> 0.0
            "ORDER" -> est(h, up.suit) - 2.5 + (if (seat == dealer) 0.5 else -0.4)
            "TRUMP" -> est(h, opt.id.substringAfter(':')) - 2.5
            "IN" -> est(h, trumps) - 0.9
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Pepper: all twenty-four cards, bids up to six tricks, and the Peppers for a sweep. */
class PepperGame(s: GameSetup) : BowerGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private var solo = false
    private var gave = 0
    init { dealAll(s.deck.toMutableList()); turn = opener }
    override val oneRound get() = true
    override fun raises(seat: Int) = (((bid.toIntOrNull() ?: 0) + 1)..8).map { "$it" }
    override fun bidName(id: String) = when (id) { "7" -> Msg("littlePepper"); "8" -> Msg("bigPepper"); else -> Msg("bidPoints", id.toInt()) }
    override fun closes(id: String) = id == "8"
    override fun plays(seat: Int) = !(solo && seat == (man + 2) % 4)
    private val need get() = minOf(6, bid.toInt())
    override fun auctionWon() { stage = "TRUMP" }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "TRUMP" -> trumpOpts(true)
        "WAY" -> listOf(Opt("BOTH", Msg("playTogether"), strong = true), Opt("SWAP", Msg("swapWithPartner")))
        "SWAP" -> hands[seat].map { Opt("GIVE:${it.id}", Msg("passCard", it), listOf(it), button = false) }
        "STAY" -> listOf(Opt("IN", Msg("playItOut")), Opt("OUT", Msg("surrender")))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS", "BID" -> speak(seat, opt)
            "TRUMP" -> { setTrumps(seat, opt.id.substringAfter(':')); if (bid == "8") { solo = true; log("playsAlone", SeatRef(man)); ask() } else stage = "WAY" }
            "BOTH" -> ask()
            "SWAP" -> stage = "SWAP"
            "GIVE" -> {
                take(seat, opt.cards)
                if (seat == man) { playedCards += opt.cards[0].id; turn = (man + 2) % 4 } else { hands[man] += opt.cards; solo = true; log("swapsWithPartner", SeatRef(man), SeatRef(seat)); ask() }
            }
            "OUT" -> { log("surrenders", SeatRef(seat)); over = true; give(side(man), stake) }
            "IN" -> { stage = "PLAY"; turn = man }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private val stake get() = when (bid) { "7" -> 7; "8" -> 14; else -> bid.toInt() }
    private fun ask() { stage = "STAY"; turn = (man + 1) % 4 }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if ((0..3).any { plays(it) && hands[it].isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 4)
        val got = us.sumOf { tricks[it] }
        give(us, if (got >= need) stake else -stake)
        give(them, if (stake >= 7) (if (got >= need) -stake else stake) else if (got == 6) -stake else 6 - got)
        log(if (got >= need) "makesContract" else "failsContract", SeatRef(man), got, need)
    }

    override fun status(viewer: Int) = if (stage == "STAY") Msg("stayStatus", SeatRef(turn)) else super.status(viewer)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        val bestEst = (plainSuits + null).maxOf { est(h, it) * 1.05 + if (it == null) h.count { c -> c.rank == 14 } * 0.3 - 0.5 else 0.0 }
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> opt.id.substringAfter(':').toInt().let { if (it <= 6) bestEst + 1.2 - it else bestEst * 1.3 - 5.6 - (it - 7) * 0.8 }
            "TRUMP" -> opt.id.substringAfter(':').let { if (it == "NONE") est(h, null) + h.count { c -> c.rank == 14 } * 0.3 - 0.5 else est(h, it) }
            "BOTH" -> 0.0
            "SWAP" -> if (bid == "7") 1.0 else -1.0
            "GIVE" -> opt.cards[0].let { c -> (power(c) + if (isTrump(c)) 40 else 0) * if (seat == man) -1.0 else 1.0 }
            "IN" -> 0.0
            "OUT" -> stake * 0.15 - est(h, trumps) - 0.5
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Five Hundred: a kitty, a Joker above the Bowers, and bids from six spades to ten no trump with the Misères between. */
class FiveHundredGame(s: GameSetup) : BowerGame(s) {
    override val teams = when (n) { 4 -> listOf(listOf(0, 2), listOf(1, 3)); 6 -> listOf(listOf(0, 2, 4), listOf(1, 3, 5)); else -> null }
    private val pack: MutableList<Card> = run {
        val one = s.deck.without { it.suit == "JOKER" && it.attributes["color"] != "RED" }
        when (n) {
            3 -> one.without { it.rank < 7 }
            4 -> one.without { it.rank < 4 || it.rank == 4 && (it.suit == "SPADES" || it.suit == "CLUBS") }
            5 -> one
            // Six Players use the 63-card pack with Elevens, Twelves and two red Thirteens.
            else -> (one + plainSuits.flatMapIndexed { i, su -> (11..if (su == "HEARTS" || su == "DIAMONDS") 13 else 12).map { k ->
                Card(900 + i * 4 + k, s.deck[0].deckSystemId, 0, su, 10, "${su.first()}$k", "$k of ${su.lowercase().replaceFirstChar { it.uppercase() }}", mapOf("spot" to "$k")) } }).shuffled(s.rng).toMutableList()
        }
    }
    private val kitty = mutableListOf<Card>()
    private var jokerSuit: String? = null
    private var pal = -1
    private val ladder = listOf("SPADES", "CLUBS", "DIAMONDS", "HEARTS", "NONE")

    init { dealFrom(pack, 10); kitty += pack; turn = opener }

    private fun joker(c: Card) = c.suit == "JOKER"
    override fun suitOf(c: Card) = if (joker(c)) trumps ?: jokerSuit ?: "JOKER" else super.suitOf(c)
    override fun power(c: Card): Int { val spot = c.attributes["spot"]?.toInt(); return when { joker(c) -> 90; spot != null -> spot * 2 - 1; super.power(c) >= 30 -> super.power(c) * 2; c.rank >= 11 -> c.rank * 2 + 6; else -> c.rank * 2 - 1 } }
    // Without trumps the Joker still beats everything.
    override fun beats(c: Card, best: Card) = if (joker(best)) false else if (joker(c)) true else super.beats(c, best)
    override val ledSuit: String? get() = trick.firstOrNull()?.second?.let { if (joker(it)) trumps ?: jokerSuit else suitOf(it) }
    override fun legal(seat: Int): List<Card> {
        val led = ledSuit ?: return hands[seat]
        val same = hands[seat].filter { suitOf(it) == led && !(joker(it) && trumps == null) }
        return same.ifEmpty { hands[seat] }
    }

    private val dodge get() = bid == "M" || bid == "O"
    override fun plays(seat: Int) = !(dodge && teams != null && seat != man && seat in side(man))
    private fun worth(id: String): Int = when (id) { "M" -> 250; "O" -> 500; "" -> 0; else -> (id.substringBefore('-').toInt() - 6) * 100 + 40 + ladder.indexOf(id.substringAfter('-')) * 20 }
    /** Misère stands between 8 spades and 8 clubs, open Misère between 10 diamonds and 10 hearts. */
    private fun height(id: String) = when (id) { "M" -> 250; "O" -> 505; else -> worth(id) }
    override fun raises(seat: Int): List<String> {
        val all = (6..10).flatMap { k -> ladder.map { "$k-$it" } }
        val seven = height(bid) in 140..239
        return (all + (if (rule("misereBid", true)) (if (seven) listOf("M") else emptyList()) + "O" else emptyList())).filter { height(it) > height(bid) }.sortedBy { height(it) }
    }
    override fun bidName(id: String) = when (id) { "M" -> Msg("misere"); "O" -> Msg("openMisere"); else -> Msg("bidTricks", id.substringBefore('-').toInt(), id.substringAfter('-').let { if (it == "NONE") Msg("noTrump") else SuitRef(it) }) }
    override fun closes(id: String) = id == "10-NONE"
    override fun auctionWon() { hands[man] += kitty; if (!dodge) trumps = bid.substringAfter('-').takeIf { it != "NONE" }; stage = "BURY" }
    override val buryCount get() = kitty.size
    override fun buryPlan(seat: Int) = if (dodge) hands[seat].sortedByDescending { power(it) }.take(buryCount) else super.buryPlan(seat)

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> bidOptions(seat)
        "BURY" -> listOf(buryOpt(buryPlan(seat), true))
        // Five Players: the declarer may call a card, and its holder is the partner.
        "CALL" -> listOf(Opt("CALL:ALONE", Msg("noFriend"))) + (pool().filter { it.rank >= 13 || joker(it) || power(it) >= 60 }.sortedByDescending { power(it) + if (isTrump(it)) 100 else 0 }).map { Opt("CALL:${it.id}", Msg("friendIs", it)) }
        else -> legal(seat).flatMap { c -> if (joker(c) && trick.isEmpty() && trumps == null) plainSuits.map { Opt("JOKER:$it", Msg("jokerAsks", SuitRef(it)), listOf(c), button = false) } else listOf(cardOpt(c)) }
    }
    private fun pool() = (0 until n).filter { it != man }.flatMap { hands[it] }

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (opt.id.substringBefore(':')) {
            "PASS", "BID" -> speak(seat, opt)
            "BURY" -> { take(seat, opt.cards); playedCards += opt.cards.map { it.id }; log("exchanges", SeatRef(seat), opt.cards.size); stage = if (n == 5 && !dodge) "CALL" else "PLAY" }
            "CALL" -> {
                if (arg == "ALONE") log("playsAlone", SeatRef(seat)) else { val c = pool().first { "${it.id}" == arg }; pal = hands.indexOfFirst { c in it }; log("callsFriend", SeatRef(seat), c); log("isFriend", SeatRef(pal)) }
                stage = "PLAY"
            }
            "JOKER" -> { jokerSuit = arg; log("jokerAsksFor", SeatRef(seat), SuitRef(arg)); playTo(seat, opt.cards.single()) }
            else -> playTo(seat, opt.cards.single())
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        jokerSuit = null
        val us = teams?.first { man in it } ?: listOfNotNull(man, pal.takeIf { it >= 0 })
        if (dodge && tricks[man] == 0 && (0 until n).any { plays(it) && hands[it].isNotEmpty() }) return
        if (!dodge && hands.any { it.isNotEmpty() }) return
        over = true
        val got = us.sumOf { tricks[it] }
        val need = if (dodge) 0 else bid.substringBefore('-').toInt()
        val made = if (dodge) got == 0 else got >= need
        // Ten tricks are worth at least 250.
        val v = if (made && got == 10) maxOf(250, worth(bid)) else worth(bid)
        give(us, if (made) v else -v)
        if (!dodge) for (t in teams?.filter { man !in it } ?: (0 until n).filter { it !in us }.map { listOf(it) }) give(t, t.sumOf { tricks[it] } * 10)
        log(if (made) "makesContract" else "failsContract", SeatRef(man), got, need)
        val end = target ?: return
        val totals = (0 until n).map { s.scores[it] + points[it] }
        // Only a made contract wins; 500 below zero loses.
        if (made && totals[man] >= end) champion = man
        else if (totals.any { it <= -end }) crownBest()
    }

    override val target: Int? get() = super.target
    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (bid == "O" && stage == "PLAY" && r.seat == man && tricksPlayed >= 1 && viewer != man) SeatRow(r.seat, r.cards + hands[man], r.note) else r }
    override fun trickNote(x: Int) = if (pal == x) Msg("friendNote", tricks[x]) else super.trickNote(x)
    override fun allies(a: Int, b: Int) = if (teams != null) super.allies(a, b) else (a == man || a == pal) == (b == man || b == pal)
    override fun appetite(seat: Int) = if (dodge && seat == man) -1.0 else 1.0
    private fun hope(h: List<Card>, t: String?): Double = h.sumOf { c -> if (joker(c)) 1.0 else if (t != null && suitUnder(c, t) == t) when { powerUnder(c, t) >= 30 -> 1.0; c.rank == 14 -> 0.85; else -> 0.6 } else when (c.rank) { 14 -> 0.8; 13 -> 0.35; else -> 0.0 } } + (if (t == null) h.count { it.rank == 14 } * 0.2 - 0.6 else 0.0)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        val help = if (n == 3) 1.2 else 2.6
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> opt.id.substringAfter(':').let { b -> if (b == "M" || b == "O") { if (h.none { joker(it) } && h.sumOf { (it.rank - 6).coerceAtLeast(0) } <= (if (b == "O") 6 else 14)) 1.5 else -9.0 } else hope(h, b.substringAfter('-').takeIf { it != "NONE" }) + help - b.substringBefore('-').toInt() }
            "CALL" -> if (opt.id.endsWith("ALONE")) 0.0 else pool().first { "${it.id}" == opt.id.substringAfter(':') }.let { power(it) * 0.02 + if (isTrump(it)) 2 else 1 }
            "JOKER" -> 3.0 + h.count { it.suit == opt.id.substringAfter(':') } * 0.1
            "CARD" -> if (dodge && seat != man && trick.isNotEmpty() && trick[winningIndex(trick)].first == man && winningIndex(trick + (seat to opt.cards[0])) == trick.size) -40.0 else super.value(seat, opt, rng)
            else -> 0.0
        }
    }
}

/** Contract Bridge: a full auction with doubles, an exposed dummy played by the declarer, and duplicate or rubber scoring. */
class BridgeGame(s: GameSetup) : AuctionGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val strains = listOf("CLUBS", "DIAMONDS", "HEARTS", "SPADES", "NONE")
    private var times = 1
    private var quiet = 0
    private val calls = mutableListOf<Pair<Int, String>>()
    /** The Seat whose card is due; the dummy's cards are played by the declarer. */
    private var onPlay = -1
    private val dummy get() = if (man >= 0) (man + 2) % 4 else -1
    private val rubber = rule("bridgeScoring", "DUPLICATE") == "RUBBER"
    // Rubber: points below the line and games won by each side.
    private val below = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }?.toIntArray() ?: IntArray(4)

    init { dealAll(s.deck.toMutableList()); turn = dealer }

    /** Vulnerability: games won in a rubber, otherwise the sixteen-board cycle. */
    private fun vulnerable(t: Int): Boolean {
        if (rubber) return below[2 + t] > 0
        val b = (s.dealNumber - 1) % 16
        val ns = when ((b + b / 4) % 4) { 0 -> false; 1 -> t == 0; 2 -> t == 1; else -> true }
        return ns
    }

    private fun level(id: String) = id.take(1).toInt()
    private fun strain(id: String) = id.drop(2)
    private fun height(id: String) = if (id.isEmpty()) -1 else level(id) * 5 + strains.indexOf(strain(id))
    override fun raises(seat: Int) = (1..7).flatMap { k -> strains.map { "$k-$it" } }.filter { height(it) > height(bid) }
    override fun bidName(id: String): Msg { val m = Msg("bidTricks", level(id), strain(id).let { if (it == "NONE") Msg("noTrump") else SuitRef(it) }); return if (times == 1) m else Msg(if (times == 2) "doubledContract" else "redoubledContract", m) }
    override fun auctionWon() = Unit
    override val phase get() = if (stage == "PLAY") GamePhase.PLAYING else GamePhase.BIDDING

    override fun options(seat: Int): List<Opt> = if (stage == "PLAY") cardOpts(onPlay) else buildList {
        add(Opt("PASS", Msg("pass"), strong = true))
        if (man >= 0 && man % 2 != seat % 2 && times == 1) add(Opt("DOUBLE", Msg("double")))
        if (man >= 0 && man % 2 == seat % 2 && times == 2) add(Opt("REDOUBLE", Msg("redouble")))
        for (b in raises(seat)) add(Opt("BID:$b", Msg("bidTricks", level(b), strain(b).let { if (it == "NONE") Msg("noTrump") else SuitRef(it) })))
    }

    override fun apply(seat: Int, opt: Opt) {
        if (stage == "PLAY") {
            playTo(onPlay, opt.cards.single())
            onPlay = turn
            if (!over && onPlay == dummy) turn = man
            return
        }
        when (opt.id.substringBefore(':')) {
            "PASS" -> { quiet++; log("passes", SeatRef(seat)) }
            "DOUBLE" -> { times = 2; quiet = 0; log("doubles", SeatRef(seat)) }
            "REDOUBLE" -> { times = 4; quiet = 0; log("redoubles", SeatRef(seat)) }
            else -> { times = 1; quiet = 0; bid = opt.id.substringAfter(':'); man = seat; calls += seat to bid; log("bidsGame", SeatRef(seat), said(bid)) }
        }
        turn = nextSeat(seat)
        if (man < 0 && quiet == 4) { log("allPassed"); over = true; return }
        if (man < 0 || quiet < 3) return
        // The declarer is whoever on the winning side first named the strain.
        man = calls.first { it.first % 2 == man % 2 && strain(it.second) == strain(bid) }.first
        trumps = strain(bid).takeIf { it != "NONE" }
        log("winsAuction", SeatRef(man), said(bid))
        stage = "PLAY"
        turn = nextSeat(man)
        onPlay = turn
    }

    private val shown get() = stage == "PLAY" && (tricksPlayed > 0 || trick.isNotEmpty())
    override fun handView(viewer: Int): List<Card> = if (stage == "PLAY" && viewer == man && onPlay == dummy && !over) sorted(dummy) else sorted(viewer)
    private fun sorted(x: Int) = super.handView(x)
    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (over) r else if (shown && r.seat == dummy && !(viewer == man && onPlay == dummy) && viewer != dummy) SeatRow(r.seat, r.cards + sorted(dummy), Msg("dummyNote")) else if (viewer == man && r.seat == man && onPlay == dummy) SeatRow(r.seat, r.cards + sorted(man), r.note) else r }
    override fun status(viewer: Int) = if (stage == "PLAY" && onPlay == dummy) Msg("dummyStatus", SeatRef(man), SeatRef(dummy), said(bid)) else super.status(viewer)

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val us = side(man)
        val them = side((man + 1) % 4)
        val t = man % 2
        val v = vulnerable(t)
        val got = us.sumOf { tricks[it] }
        val need = level(bid) + 6
        if (got < need) {
            val down = need - got
            give(them, if (times == 1) down * (if (v) 100 else 50) else (1..down).sumOf { i -> if (v) (if (i == 1) 200 else 300) else if (i == 1) 100 else if (i <= 3) 200 else 300 } * times / 2)
            log("failsContract", SeatRef(man), got, need)
            return
        }
        log("makesContract", SeatRef(man), got, need)
        val each = if (trumps == "CLUBS" || trumps == "DIAMONDS") 20 else 30
        val base = (level(bid) * each + if (trumps == null) 10 else 0) * times
        var extra = (got - need) * if (times == 1) each else (if (v) 100 else 50) * times
        extra += if (times == 1) 0 else 25 * times
        if (level(bid) == 6) extra += if (v) 750 else 500
        if (level(bid) == 7) extra += if (v) 1500 else 1000
        if (!rubber) extra += if (base >= 100) (if (v) 500 else 300) else 50
        else {
            below[t] += base
            if (below[t] >= 100) {
                below[0] = 0; below[1] = 0; below[2 + t]++
                log("winsGame", us.map { SeatRef(it) })
                if (below[2 + t] == 2) {
                    extra += if (below[3 - t] == 0) 700 else 500
                    val a = s.scores[us[0]] + base + extra
                    champion = if (a >= s.scores[them[0]]) man else them[0]
                }
            }
        }
        give(us, base + extra)
    }

    override fun carryOut() = if (rubber) below.joinToString(",") else ""
    override val target: Int? get() = if (rubber) null else super.target
    override fun trickNote(x: Int) = if (vulnerable(x % 2) && stage != "PLAY") Msg("vulnerableNote") else super.trickNote(x)

    // ---- AI bidding: high cards plus length, read against what the partner has promised ----

    private fun hcp(x: Int) = hands[x].sumOf { (it.rank - 10).coerceAtLeast(0) }
    private fun len(x: Int, su: String) = hands[x].count { it.suit == su }
    private fun promised(x: Int): Int { val mine = calls.filter { it.first == x }; if (mine.isEmpty()) return 0; val first = calls.first { it.first % 2 == x % 2 }.first == x; val top = level(mine.last().second); return (if (first) 13 else 7) + (top - 1) * 2 }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (stage == "PLAY") return rate(onPlay, opt.cards.single())
        val pal = (seat + 2) % 4
        val pts = hcp(seat)
        val total = pts + promised(pal)
        val hisSuits = calls.filter { it.first == pal }.map { strain(it.second) }
        val mine = calls.filter { it.first == seat }.map { strain(it.second) }
        fun fit(su: String) = len(seat, su) + (if (su in hisSuits) 5 else if (mine.isNotEmpty() || hisSuits.isNotEmpty()) 2 else 0)
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "DOUBLE" -> if (pts >= 16 && level(bid) >= 4 || trumps == null && level(bid) >= 5 && pts >= 13) 1.0 else -3.0
            "REDOUBLE" -> -3.0
            else -> {
                val b = opt.id.substringAfter(':')
                val su = strain(b)
                val k = level(b)
                val opening = calls.none { it.first % 2 == seat % 2 }
                if (opening) {
                    val overcall = calls.isNotEmpty()
                    if (su == "NONE") return if (k == 1 && pts in 15..17 && plainSuits.all { len(seat, it) in 2..5 }) 5.0 else -5.0
                    val longest = plainSuits.maxOf { len(seat, it) }
                    if (k <= 1 + (if (overcall) 1 else 0) && pts >= (if (overcall) 10 + k else 12) && len(seat, su) == longest && longest >= if (overcall) 5 else 3) return 3.0 - k + (if (su in setOf("HEARTS", "SPADES") && longest >= 5) 0.5 else 0.0)
                    if (k in 2..3 && pts in 6..10 && len(seat, su) >= 4 + k && !overcall) return 1.5
                    return -5.0
                }
                val suited = su != "NONE"
                if (suited && fit(su) < (if (hisSuits.isEmpty()) 6 else 5)) return -5.0
                val good = if (suited) fit(su) >= 8 else plainSuits.none { len(seat, it) == 0 }
                // The level the combined points should carry, with a trump fit worth a little more.
                val carry = when { total + (if (suited && good) 2 else 0) >= 37 -> 7; total >= 33 -> 6; total >= 29 && suited -> 5; total + (if (suited && good) 1 else 0) >= 25 -> if (suited) 4 else 3; total >= 22 -> 2; else -> 1 }
                val aim = if (carry in 4..5 && (su == "CLUBS" || su == "DIAMONDS") && total < 29) 3 else carry
                if (k > aim || (calls.last { it.first % 2 == seat % 2 }.let { height(it.second) } >= height("$aim-$su"))) return -5.0
                (if (good) 2.0 else 0.3) + (if (k == aim) 1.0 else if (!good) 0.5 else 0.0) - (if (hcp(seat) < 6 && calls.count { it.first == seat } == 0) 4.0 else 0.0) + (if (su == "HEARTS" || su == "SPADES") 0.4 else 0.0)
            }
        }
    }
    override fun allies(a: Int, b: Int) = a % 2 == b % 2
}

internal val auctionGames: Map<String, GameSpec> = mapOf(
    "contract-bridge" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.pick("bridgeScoring", "DUPLICATE", listOf("DUPLICATE", "RUBBER"), "Scoring", "Duplicate scores each Deal with a game bonus. Rubber plays for the best of three games."))) { BridgeGame(it) },
    "tarneeb" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(31, 31, 41, 61, 0), GameRules.flag("noTrumpAllowed", false, "No Trump Allowed", "The winning bidder may choose to play without trumps."))) { TarneebGame(it) },
    "kaiser" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(52, 52, 62, 0), GameRules.pick("minimumBid", 6, listOf(6, 7), "Minimum Bid", "The lowest bid allowed."),
        GameRules.pick("biddersOnlyFrom", 45, listOf(45, 47, 999), "Bid to Finish From", "From this score a side can only gain points on its own bids."))) { KaiserGame(it) },
    "bid-whist" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(7, 7, 21, 0), GameRules.pick("minimumBid", 4, listOf(3, 4), "Minimum Bid", "The lowest bid allowed."))) { BidWhistGame(it) },
    "shelem-persian" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(1165, 505, 1165, 0), GameRules.flag("doublePenalty", true, "Double Penalty", "A failed bidder who takes fewer points than the defenders loses twice the bid."))) { ShelemGame(it) },
    "kout-bo-6" to GameSpec(deck = { _, _ -> "french-54-jokers" }, drops = staleTrickKeys, houseRules = listOf(GameRules.target(101, 51, 101, 0))) { KoutGame(it) },
    "euchre" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(10, 5, 7, 10, 11, 0), GameRules.flag("stickTheDealer", true, "Stick the Dealer", "When everybody has passed twice, the dealer has to name trumps."))) { EuchreGame(it) },
    "buck-euchre" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(25, 15, 20, 25), GameRules.flag("dirtyClubsForcedStay", true, "Dirty Clubs", "When clubs are turned up they are trumps, and nobody may drop out."))) { BuckEuchreGame(it) },
    "pepper-bid-euchre" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(42, 30, 42, 0))) { PepperGame(it) },
    "five-hundred" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(500, 500, 1000, 0), GameRules.flag("misereBid", true, "Misère Bids", "Allows bids to lose every trick, for 250 or 500 points."))) { FiveHundredGame(it) }
)
