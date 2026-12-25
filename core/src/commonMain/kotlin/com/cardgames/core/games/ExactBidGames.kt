package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.math.abs
import kotlin.random.Random

/** Games where each Player says how many tricks they will take. */
abstract class TrickCallGame(s: GameSetup) : TrickGame(s) {
    /** Tricks bid; -1 until spoken. */
    protected val bids = IntArray(n) { -1 }
    protected open val calling get() = bids.any { it < 0 }
    override val phase get() = if (calling) GamePhase.BIDDING else GamePhase.PLAYING
    protected fun bidOpts(range: Iterable<Int>) = range.map { Opt("BID:$it", Msg("bidPoints", it)) }
    /** Tricks that are played for a bid rather than to be avoided. */
    protected open fun wants(x: Int) = tricks[x] < bids[x]
    override fun appetite(seat: Int) = if (wants(seat)) 1.0 else -1.0
    override fun trickNote(x: Int) = if (bids[x] < 0) null else Msg("tricksOfNote", tricks[x], bids[x])
    override fun status(viewer: Int) = if (calling) Msg("callsTricks", SeatRef(turn)) else trumps?.let { Msg("trumpStatus", SeatRef(turn), SuitRef(it)) } ?: Msg("turnOf", SeatRef(turn))
    protected open fun hope(x: Int) = trickHope(hands[x], trumps, n)
    override fun value(seat: Int, opt: Opt, rng: Random): Double = if (opt.id.startsWith("BID:")) -abs(opt.id.substringAfter(':').toInt() - hope(seat)) else super.value(seat, opt, rng)
}

/** Oh Hell and Kachuful: take exactly the tricks you bid while the hands shrink and grow. */
class OhHellGame(s: GameSetup, private val indian: Boolean) : TrickCallGame(s) {
    private val top = minOf(rule("startingHand", 7), (s.deck.size - 1) / n)
    /** Cards per Deal over the Match. */
    private val sizes: List<Int> = when (rule("handPattern", if (indian) "UP_DOWN" else "DOWN_UP")) {
        "UP_DOWN" -> (1..top).toList() + (top - 1 downTo 1)
        "DOWN" -> (top downTo 1).toList()
        else -> (top downTo 1).toList() + (2..top)
    }
    private val at = (s.dealNumber - 1).coerceAtLeast(0) % sizes.size
    private val size = sizes[at]

    init {
        val d = s.deck.toMutableList()
        dealFrom(d, size)
        if (indian) { trumps = listOf("SPADES", "DIAMONDS", "CLUBS", "HEARTS")[at % 4]; log("trumpIs", SuitRef(trumps!!)) } else { trumps = d.last().suit; log("trumpTurned", d.last()) }
        turn = nextSeat(dealer)
    }

    override fun options(seat: Int): List<Opt> {
        if (!calling) return cardOpts(seat)
        // The hook: the last bidder may not let the bids add up to the tricks.
        val sum = bids.filter { it >= 0 }.sum()
        val hooked = bids.count { it < 0 } == 1 && rule("screwTheDealer", true)
        return bidOpts((0..size).filter { !hooked || sum + it != size })
    }

    override fun apply(seat: Int, opt: Opt) {
        if (!calling) return playTo(seat, opt.cards.single())
        bids[seat] = opt.id.substringAfter(':').toInt()
        log("bidsPoints", SeatRef(seat), bids[seat])
        turn = nextSeat(seat)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for (x in 0 until n) {
            if (tricks[x] == bids[x]) { points[x] = 10 + bids[x]; log("meetsQuota", SeatRef(x), tricks[x], bids[x]) } else { log("missesQuota", SeatRef(x), tricks[x], bids[x]); if (rule("missedBid", "ZERO") == "TRICKS") points[x] = tricks[x] }
        }
        if (at == sizes.size - 1) { val total = (0 until n).map { s.scores[it] + points[it] }; champion = total.indices.maxBy { total[it] } }
    }

    override val target: Int? get() = null
    override fun hope(x: Int): Double = trickHope(hands[x], trumps, n) * if (size <= 4) 0.8 + 0.8 / n else 1.0
}

/** Estimation: a trump auction, exact estimates that may not add up to thirteen, and eighteen Deals. */
class EstimationGame(s: GameSetup) : TrickCallGame(s) {
    private val length = rule("dealsPerMatch", 18)
    /** Position on the full score sheet; a shorter Match still ends with its five fast Deals. */
    private val board = ((s.dealNumber - 1) % length + 1).let { if (it > length - 5) it + 18 - length else it }
    private val fast = board >= 14
    private var stage = if (fast) "CALL" else "DASH"
    private val dash = BooleanArray(4)
    private val passed = BooleanArray(4)
    private var caller = -1
    private var bid = 0
    private var bidSuit = -1
    private var risk = -1
    private var spoken = 0
    private val order = listOf("CLUBS", "DIAMONDS", "HEARTS", "SPADES", "NONE")
    private val twice = s.carry == "2"
    private var nobody = false

    init {
        dealAll(s.deck.toMutableList())
        turn = nextSeat(dealer)
        if (fast) { trumps = listOf(null, "SPADES", "HEARTS", "DIAMONDS", "CLUBS")[board - 14]; if (trumps == null) log("noTrumpsThisTime") else log("trumpIs", SuitRef(trumps!!)) }
    }

    override val calling get() = stage != "PLAY"
    private fun suitMsg(k: Int): Any = if (order[k] == "NONE") Msg("noTrump") else SuitRef(order[k])

    override fun options(seat: Int): List<Opt> = when (stage) {
        "DASH" -> listOf(Opt("NODASH", Msg("noDash"), strong = true)) + if (dash.count { it } < 2) listOf(Opt("DASH", Msg("dash"))) else emptyList()
        "AUCTION" -> listOf(Opt("PASS", Msg("pass"), strong = true)) + (maxOf(4, bid)..13).flatMap { k -> order.indices.filter { k > bid || it > bidSuit }.map { Opt("CALL:$k:$it", Msg("bidTricks", k, suitMsg(it))) } }.let { all -> all.filter { o -> val (k, _) = o.id.split(":").drop(1).map { it.toInt() }; k <= maxOf(bid + 2, 6) } }
        "CALL" -> {
            val sum = bids.filter { it >= 0 }.sum()
            val last = bids.count { it < 0 } == 1
            bidOpts((0..(if (fast) 13 else bid)).filter { !last || sum + it != 13 }.ifEmpty { listOf(0) })
        }
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "DASH", "NODASH" -> {
                if (p[0] == "DASH") { dash[seat] = true; bids[seat] = 0; passed[seat] = true; log("callsDash", SeatRef(seat)) }
                spoken++
                turn = nextSeat(seat)
                if (spoken == 4) { stage = "AUCTION"; turn = nextSeat(dealer) { !passed[it] } }
            }
            "PASS" -> { passed[seat] = true; log("passes", SeatRef(seat)); auction(seat) }
            "CALL" -> { bid = p[1].toInt(); bidSuit = p[2].toInt(); caller = seat; log("bidsGame", SeatRef(seat), Msg("bidTricks", bid, suitMsg(bidSuit))); auction(seat) }
            "BID" -> {
                bids[seat] = p[1].toInt()
                log("bidsPoints", SeatRef(seat), bids[seat])
                if (bids.none { it < 0 }) {
                    risk = seat
                    if (fast) caller = (1..4).map { (dealer + it) % 4 }.maxBy { bids[it] }
                    stage = "PLAY"
                    turn = caller
                } else turn = nextSeat(seat) { bids[it] < 0 }
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun auction(x: Int) {
        val left = (0..3).filter { !passed[it] }
        if (caller < 0 && left.isEmpty()) { log("allPassed"); nobody = true; over = true; return }
        if (left.all { it == caller }) {
            trumps = order[bidSuit].takeIf { it != "NONE" }
            log("winsAuction", SeatRef(caller), Msg("bidTricks", bid, suitMsg(bidSuit)))
            bids[caller] = bid
            if (bids.none { it < 0 }) { stage = "PLAY"; turn = caller } else { stage = "CALL"; turn = nextSeat(caller) { bids[it] < 0 } }
        } else turn = nextSeat(x) { !passed[it] }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val hit = (0..3).filter { tricks[it] == bids[it] }
        if (hit.isEmpty()) { log("nobodyMadeIt"); nobody = true; return finish() }
        val gap = bids.sum() - 13
        for (x in 0..3) {
            val made = x in hit
            val with = x != caller && bids[x] == bids[caller]
            val doubled = x == risk && abs(gap) >= 4
            var v = when {
                x == caller -> if (made) 20 else -10
                dash[x] -> if (made) 23 + (if (gap < 0) 10 else 0) else -23 - (if (gap < 0) 10 else 0)
                x == risk && with -> if (doubled) (if (made) 40 else -30) else if (made) 30 else -20
                x == risk && doubled -> if (made) 30 else -20
                x == risk && gap != 0 -> if (made) 20 else -10
                with -> if (made) 20 else -20
                else -> if (made) 10 else 0
            }
            v += if (made) bids[x] else -abs(tricks[x] - bids[x])
            if (made && hit.size == 1) v += 10
            if (!made && hit.size == 3) v -= 10
            if (bids[x] >= 8) v *= 2
            if (twice) v *= 2
            points[x] = v
            log(if (made) "meetsQuota" else "missesQuota", SeatRef(x), tricks[x], bids[x])
        }
        finish()
    }

    /** The eighteenth Deal ends the Match. */
    private fun finish() { if (board == 18) { val t = (0..3).map { s.scores[it] + points[it] }; champion = t.indices.maxBy { t[it] } } }
    override fun carryOut() = if (nobody) "2" else ""
    override val target: Int? get() = null
    override fun trickNote(x: Int) = if (x == caller && bids[x] >= 0) Msg("callerNote", tricks[x], bids[x]) else if (dash[x]) Msg("dashNote", tricks[x]) else super.trickNote(x)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        fun t(k: Int) = order[k].takeIf { it != "NONE" }
        return when (p[0]) {
            "DASH" -> if (order.indices.minOf { trickHope(hands[seat], t(it)) } < 0.5 && hands[seat].none { it.rank >= 13 }) 1.0 else -1.0
            "CALL" -> trickHope(hands[seat], t(p[2].toInt())) - p[1].toInt() - 0.2
            else -> super.value(seat, opt, rng)
        }
    }
}

/** Call Break: spades are trumps, everybody plays for their own call, and the card played has to beat the trick if it can. */
class CallBreakGame(s: GameSetup) : TrickCallGame(s) {
    private val deals = rule("dealsPerMatch", 5)
    init { dealAll(s.deck.toMutableList()); trumps = "SPADES"; turn = nextSeat(dealer) }
    override val mustHead get() = true
    override val mustTrump get() = true
    override val mustOvertrump get() = true
    override fun options(seat: Int) = if (calling) bidOpts(1..13) else cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) {
        if (!calling) return playTo(seat, opt.cards.single())
        bids[seat] = opt.id.substringAfter(':').toInt()
        log("bidsPoints", SeatRef(seat), bids[seat])
        turn = nextSeat(seat)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        // Scores are kept in tenths: a call of 4 with one extra trick is 4.1, shown as 41.
        for (x in 0..3) {
            points[x] = if (tricks[x] >= bids[x]) bids[x] * 10 + tricks[x] - bids[x] else -bids[x] * 10
            log(if (tricks[x] >= bids[x]) "meetsQuota" else "missesQuota", SeatRef(x), tricks[x], bids[x])
        }
        if (deals > 0 && s.dealNumber >= deals) { val t = (0..3).map { s.scores[it] + points[it] }; champion = t.indices.maxBy { t[it] } }
    }

    override val target: Int? get() = null
    override fun wants(x: Int) = true
    override fun appetite(seat: Int) = if (tricks[seat] < bids[seat]) 1.0 else 0.6
    override fun hope(x: Int) = trickHope(hands[x], trumps) - 0.4
}

/** Spades: partners add their bids, nil is worth a hundred, and overtricks pile up as bags. */
class SpadesGame(s: GameSetup, private val jokers: Boolean) : TrickCallGame(s) {
    override val teams = when (n) { 4 -> listOf(listOf(0, 2), listOf(1, 3)); 6 -> listOf(listOf(0, 3), listOf(1, 4), listOf(2, 5)); else -> null }
    private val stock = when { jokers -> s.deck.without { it.rank == 2 && it.suit in setOf("CLUBS", "HEARTS") }; n == 2 -> s.deck.toMutableList(); else -> evenDeck(s.deck, n) }
    private val bags = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == n }?.toIntArray() ?: IntArray(n)
    private val nil = rule("nilBids", true)
    private val blind = BooleanArray(n)
    private val looked = BooleanArray(n) { true }
    private var broken = false
    private var stage = "BID"
    private var look: Card? = null

    private fun side(x: Int) = teams?.first { x in it } ?: listOf(x)

    init {
        trumps = "SPADES"
        turn = nextSeat(dealer)
        if (n == 2) { stage = "DRAW"; look = stock.removeAt(stock.size - 1) } else dealAll(stock)
        // A side a hundred or more behind may bid nil before looking.
        if (rule("blindNil", false)) for (x in 0 until n) if (s.scores.max() - s.scores[x] >= 100) looked[x] = false
    }

    private fun joker(c: Card) = c.suit == "JOKER"
    override fun suitOf(c: Card) = if (jokers && (joker(c) || c.rank == 2 && c.suit == "DIAMONDS")) "SPADES" else c.suit
    override fun power(c: Card) = if (!jokers) c.rank else when { joker(c) -> if (c.attributes["color"] == "RED") 33 else 32; c.rank == 2 && c.suit == "DIAMONDS" -> 31; c.rank == 2 && c.suit == "SPADES" -> 30; else -> c.rank }
    override fun legal(seat: Int): List<Card> {
        if (trick.isNotEmpty() || broken || !rule("mustBreakTrump", true)) return super.legal(seat)
        return hands[seat].filter { !isTrump(it) }.ifEmpty { hands[seat] }
    }

    override val calling get() = stage == "BID" && bids.any { it < 0 }
    override val phase get() = if (stage == "DRAW") GamePhase.PASSING else super.phase
    override fun options(seat: Int): List<Opt> = when {
        stage == "DRAW" -> listOf(Opt("KEEP", Msg("keepCard", look!!)), Opt("NEXT", Msg("takeNextInstead")))
        !calling -> cardOpts(seat)
        !looked[seat] -> listOf(Opt("LOOK", Msg("lookFirst"), strong = true), Opt("BLIND", Msg("blindNil")))
        else -> (if (nil) listOf(Opt("BID:0", Msg("nilBid"))) else emptyList()) + bidOpts(1..hands[seat].size)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "KEEP", "NEXT" -> {
                val second = stock.removeAt(stock.size - 1)
                val (kept, burnt) = if (opt.id == "KEEP") look!! to second else second to look!!
                hands[seat] += kept
                playedCards += burnt.id
                log("drawsFromStock", SeatRef(seat))
                look = null
                turn = 1 - seat
                if (stock.isEmpty()) { stage = "BID"; turn = nextSeat(dealer) } else look = stock.removeAt(stock.size - 1)
            }
            "LOOK" -> looked[seat] = true
            "BLIND" -> { looked[seat] = true; blind[seat] = true; bids[seat] = 0; log("bidsBlindNil", SeatRef(seat)); turn = nextSeat(seat) }
            "BID" -> { bids[seat] = opt.id.substringAfter(':').toInt(); if (bids[seat] == 0) log("bidsNil", SeatRef(seat)) else log("bidsPoints", SeatRef(seat), bids[seat]); turn = nextSeat(seat) }
            else -> { if (isTrump(opt.cards[0])) broken = true; playTo(seat, opt.cards.single()) }
        }
    }

    override fun handView(viewer: Int) = if (!looked[viewer]) hands[viewer].mapIndexed { i, c -> faceDown(i, c) } else super.handView(viewer)
    override fun table(viewer: Int) = look?.let { listOf(if (viewer == turn) it else faceDown(90, it)) } ?: super.table(viewer)

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for (t in teams ?: (0 until n).map { listOf(it) }) {
            var v = 0
            val bid = t.sumOf { bids[it] }
            // Tricks of a broken nil never help the partner's bid, but they do count as bags.
            val own = t.filter { bids[it] > 0 }.sumOf { tricks[it] }
            var over10 = t.filter { bids[it] == 0 }.sumOf { tricks[it] }
            for (x in t) if (nil && bids[x] == 0) { val k = if (blind[x]) 200 else 100; v += if (tricks[x] == 0) k else -k; log(if (tricks[x] == 0) "makesNil" else "breaksNil", SeatRef(x)) }
            if (bid > 0) { if (own >= bid) { v += bid * 10; over10 += own - bid; log("makesBid", t.map { SeatRef(it) }, bid, own) } else { v -= bid * 10; log("isSet", t.map { SeatRef(it) }, bid, own) } }
            if (rule("bags", true)) {
                v += over10
                val sum = bags[t[0]] + over10
                if (sum >= 10) { v -= 100; log("bagPenalty", t.map { SeatRef(it) }) }
                for (x in t) bags[x] = sum % 10
            }
            for (x in t) points[x] = v
        }
    }

    override fun carryOut() = bags.joinToString(",")
    override fun trickNote(x: Int) = if (bids[x] == 0) Msg(if (blind[x]) "blindNilNote" else "nilNote", tricks[x]) else super.trickNote(x)
    override fun wants(x: Int) = bids[x] > 0 && side(x).let { t -> t.filter { bids[it] > 0 }.sumOf { tricks[it] } < t.sumOf { bids[it] } }
    override fun appetite(seat: Int) = if (wants(seat)) 1.0 else if (bids[seat] == 0) -1.0 else if (side(seat).size > 1 && side(seat).any { bids[it] == 0 && tricks[it] == 0 }) 0.7 else -0.4
    override fun hope(x: Int): Double {
        val h = hands[x]
        val e = trickHope(h, "SPADES", n, { suitOf(it) }, { power(it) }) * if (jokers) 0.8 else 0.92
        return if (e < 1.3 && (n >= 4) && h.none { isTrump(it) && power(it) >= 12 } && h.count { it.rank >= 13 } == 0) 0.0 else maxOf(1.0, e)
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id) {
        "KEEP" -> if (isTrump(look!!) || look!!.rank >= 11) 1.0 else 0.0
        "NEXT" -> 0.5
        "LOOK" -> 1.0
        else -> super.value(seat, opt, rng)
    }
}

/** Ninety-Nine: three buried cards are the bid, and the last Deal's results choose the next trumps. */
class NinetyNineTrickGame(s: GameSetup) : TrickCallGame(s) {
    private val buried = List(3) { mutableListOf<Card>() }
    private var stage = "BURY"
    /** 1 declares the bid, 2 plays with an open hand. */
    private var premium = 0
    private var star = -1
    private var spoken = 0

    init {
        dealAll(s.deck.toMutableList())
        trumps = when (s.carry) { "3" -> "CLUBS"; "2" -> "HEARTS"; "1" -> "SPADES"; "0" -> "DIAMONDS"; else -> null }
        if (trumps == null) log("noTrumpsThisTime") else log("trumpIs", SuitRef(trumps!!))
        turn = nextSeat(dealer)
    }

    private fun worth(c: Card) = when (c.suit) { "CLUBS" -> 3; "HEARTS" -> 2; "SPADES" -> 1; else -> 0 }
    override val calling get() = stage != "PLAY"
    private fun bury(cards: List<Card>, button: Boolean) = Opt("BURY", Msg("buryBid", cards, cards.sumOf { worth(it) }), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "BURY") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "BURY") (if (cards.size == 3 && hands[seat].containsAll(cards)) listOf(bury(cards, false)) else emptyList()) else super.match(seat, cards)

    /** The burial whose number comes closest to what the other nine cards should win. */
    private fun plan(x: Int): List<Card> {
        val h = hands[x]
        var best = h.take(3)
        var gap = Double.MAX_VALUE
        for (i in h.indices) for (j in i + 1 until h.size) for (k in j + 1 until h.size) {
            val b = listOf(h[i], h[j], h[k])
            val d = abs(b.sumOf { worth(it) } - trickHope(h - b.toSet(), trumps, 3))
            if (d < gap) { gap = d; best = b }
        }
        return best
    }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BURY" -> listOf(bury(plan(seat), true))
        "PREMIUM" -> listOf(Opt("PASS", Msg("keepSecret"), strong = true)) + (if (premium < 1) listOf(Opt("SHOW:1", Msg("declareBid"))) else emptyList()) + Opt("SHOW:2", Msg("revealHand"))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "BURY" -> {
                take(seat, opt.cards)
                buried[seat] += opt.cards
                bids[seat] = opt.cards.sumOf { worth(it) }
                log("buriesBid", SeatRef(seat))
                turn = nextSeat(seat)
                if (bids.none { it < 0 }) stage = if (rule("premiums", true)) "PREMIUM" else "PLAY"
            }
            "PASS", "SHOW" -> {
                if (opt.id != "PASS") { premium = opt.id.substringAfter(':').toInt(); star = seat }
                turn = nextSeat(seat)
                if (++spoken == 3 || premium == 2) {
                    stage = "PLAY"
                    turn = nextSeat(dealer)
                    if (star >= 0) log(if (premium == 2) "revealsHand" else "declaresBid", SeatRef(star), bids[star])
                }
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val hit = (0..2).filter { tricks[it] == bids[it] }
        for (x in 0..2) {
            points[x] = tricks[x] + if (x in hit) 40 - 10 * hit.size else 0
            log(if (x in hit) "meetsQuota" else "missesQuota", SeatRef(x), tricks[x], bids[x])
        }
        if (star >= 0) for (x in 0..2) if ((x == star) == (star in hit)) points[x] += premium * 30
    }

    override fun carryOut() = "${(0..2).count { tricks[it] == bids[it] }}"
    override fun trickNote(x: Int) = if (over || x == star && stage == "PLAY") Msg("tricksOfNote", tricks[x], bids[x]) else Msg("tricksNote", tricks[x])
    override fun rows(viewer: Int) = super.rows(viewer).map { r -> val own = r.seat == viewer || r.seat == star && stage == "PLAY"
        SeatRow(r.seat, r.cards + (if (own || over) buried[r.seat] else emptyList()) + (if (premium == 2 && r.seat == star && r.seat != viewer && stage == "PLAY") hands[r.seat] else emptyList()), if (r.seat == viewer && bids[viewer] >= 0) Msg("tricksOfNote", tricks[viewer], bids[viewer]) else r.note) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id) { "PASS" -> 0.0; "SHOW:1" -> if (abs(trickHope(hands[seat], trumps, 3) - bids[seat]) < 0.05) 0.5 else -2.0; "SHOW:2" -> -5.0; "BURY" -> 1.0; else -> super.value(seat, opt, rng) }
}

/** Batak: bid for trumps, beat every card you can, and sink if the bid or every trick is missed. */
class BatakGame(s: GameSetup) : TrickCallGame(s) {
    private var stage = "BID"
    private var bid = 0
    private var man = -1
    private val passed = BooleanArray(4)
    private var broken = false
    private val deals = rule("dealsPerMatch", 11)
    init { dealAll(s.deck.toMutableList()); turn = nextSeat(dealer) }
    override val calling get() = stage != "PLAY"
    override val mustHead get() = true
    override val mustTrump get() = true
    override val mustOvertrump get() = true
    override fun legal(seat: Int) = if (trick.isEmpty() && !broken) hands[seat].filter { !isTrump(it) }.ifEmpty { hands[seat] } else super.legal(seat)
    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> listOf(Opt("PASS", Msg("pass"), strong = true)) + bidOpts(maxOf(5, bid + 1)..13)
        "TRUMP" -> plainSuits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> { passed[seat] = true; log("passes", SeatRef(seat)); auction(seat) }
            "BID" -> { bid = opt.id.substringAfter(':').toInt(); man = seat; log("bidsPoints", SeatRef(seat), bid); auction(seat) }
            "TRUMP" -> { trumps = opt.id.substringAfter(':'); log("makesTrumps", SeatRef(seat), SuitRef(trumps!!)); stage = "PLAY" }
            else -> { if (isTrump(opt.cards[0])) broken = true; playTo(seat, opt.cards.single()) }
        }
    }

    private fun auction(x: Int) {
        val left = (0..3).filter { !passed[it] }
        // When everybody passes, the first to speak has to play four.
        if (left.isEmpty()) { man = nextSeat(dealer); bid = 4 }
        if (left.all { it == man }) { log("winsBid", SeatRef(man), bid); bids[man] = bid; stage = "TRUMP"; turn = man } else turn = nextSeat(x) { !passed[it] }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for (x in 0..3) points[x] = if (x == man) (if (tricks[x] >= bid) bid else -bid) else if (tricks[x] == 0) -bid else tricks[x]
        log(if (tricks[man] >= bid) "makesContract" else "failsContract", SeatRef(man), tricks[man], bid)
        for (x in 0..3) if (x != man && tricks[x] == 0) log("sinks", SeatRef(x), bid)
        if (deals > 0 && s.dealNumber >= deals) { val t = (0..3).map { s.scores[it] + points[it] }; champion = t.indices.maxBy { t[it] } }
    }

    override val target: Int? get() = null
    override fun trickNote(x: Int) = if (x == man && calling.not()) Msg("callerNote", tricks[x], bid) else Msg("tricksNote", tricks[x])
    override fun appetite(seat: Int) = 1.0
    override fun status(viewer: Int) = when (stage) { "BID" -> Msg("biddingStatus", SeatRef(turn), bid); "TRUMP" -> Msg("choosesTrumps", SeatRef(turn)); else -> super.status(viewer) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val best = plainSuits.maxOf { trickHope(hands[seat], it) + hands[seat].count { c -> c.suit == it } * 0.1 }
        return when (opt.id.substringBefore(':')) { "PASS" -> 0.0; "BID" -> best + 0.6 - opt.id.substringAfter(':').toInt(); "TRUMP" -> trickHope(hands[seat], opt.id.substringAfter(':')); else -> super.value(seat, opt, rng) }
    }
}

private val hook = GameRules.flag("screwTheDealer", true, "Screw the Dealer (Hook)", "The last bidder may not make the bids add up to the number of tricks.")
private fun shape(default: String) = GameRules.pick("handPattern", default, listOf("DOWN_UP", "UP_DOWN", "DOWN"), "Hand Sizes", "Whether the hands shrink and grow back, grow and shrink back, or only shrink.")

internal val exactBidGames: Map<String, GameSpec> = mapOf(
    "oh-hell" to GameSpec(drops = staleTrickKeys, houseRules = listOf(hook, GameRules.pick("startingHand", 7, listOf(5, 7, 8, 10), "Largest Hand", "Most cards dealt to a Player, if the pack allows it."), shape("DOWN_UP"),
        GameRules.pick("missedBid", "ZERO", listOf("ZERO", "TRICKS"), "Missed Bid", "Zero scores nothing for a missed bid. Tricks still scores 1 point a trick."))) { OhHellGame(it, false) },
    "judgement-kachuful" to GameSpec(drops = staleTrickKeys, houseRules = listOf(hook, GameRules.pick("startingHand", 7, listOf(5, 7, 8, 10), "Largest Hand", "Most cards dealt to a Player, if the pack allows it."), shape("UP_DOWN"))) { OhHellGame(it, true) },
    "estimation-egypt" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.pick("dealsPerMatch", 18, listOf(9, 13, 18), "Deals per Match", "Number of Deals in a Match."))) { EstimationGame(it) },
    "call-break" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.pick("dealsPerMatch", 5, listOf(5, 10, 0), "Deals per Match", "Deals before the Match ends. 0 plays on until you stop."))) { CallBreakGame(it) },
    "spades" to GameSpec(drops = staleTrickKeys, houseRules = spadesRules) { SpadesGame(it, false) },
    "spades-with-jokers" to GameSpec(drops = staleTrickKeys, houseRules = spadesRules) { SpadesGame(it, true) },
    "ninety-nine-trick" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(100, 100, 200, 0), GameRules.flag("premiums", true, "Premium Bids", "One Player may show the bid for 30 more points, or the whole hand for 60."))) { NinetyNineTrickGame(it) },
    "batak-turkish" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.pick("dealsPerMatch", 11, listOf(5, 11, 0), "Deals per Match", "Deals before the Match ends. 0 plays on until you stop."))) { BatakGame(it) }
)

private val spadesRules get() = listOf(
    GameRules.target(500, 200, 300, 500, 0),
    GameRules.flag("nilBids", true, "Nil Bids", "Bidding to win no tricks scores 100 points, or loses 100."),
    GameRules.flag("blindNil", false, "Blind Nil", "A side at least 100 behind may bid nil before looking, for 200 points."),
    GameRules.flag("bags", true, "Bags", "Each overtrick scores 1 point, and every tenth costs 100."),
    GameRules.flag("mustBreakTrump", true, "Must Break Spades", "Spades cannot be led until one has been played on another suit."))
