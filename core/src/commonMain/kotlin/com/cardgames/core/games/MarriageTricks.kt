package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

internal fun marriageWorth(suit: String) = when (suit) { "HEARTS" -> 100; "DIAMONDS" -> 80; "CLUBS" -> 60; else -> 40 }
private val allSuits = listOf("SPADES", "CLUBS", "DIAMONDS", "HEARTS")

/**
 * Marjapussi: partners bid, swap cards and ask each other for a King and Queen to make trumps. Without the auction it
 * is the older game, played for exactly ten game points.
 */
class MarjapussiGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val auction = rule("auction", true)
    private val swap = rule("passCount", 3)
    private var stage = if (auction) "BID" else "PLAY"
    private var bid = 0
    private var bidder = -1
    private val passed = BooleanArray(4)
    private var declaring = false
    private val declared = mutableListOf<Pair<Int, String>>()
    private val lastWinner get() = turn

    init { dealAll(s.deck.toMutableList()); turn = nextSeat(dealer) }

    override fun pip(c: Card) = when (c.rank) { 14, 10 -> 10; 11, 12, 13 -> 5; else -> 0 }
    override fun power(c: Card) = tenHigh(c)
    override val mustTrump get() = true
    override val mustHead get() = true
    override val mustOvertrump get() = true
    override val phase get() = when (stage) { "BID", "RAISE" -> GamePhase.BIDDING; "PLAY" -> GamePhase.PLAYING; else -> GamePhase.PASSING }
    private fun mate(x: Int) = (x + 2) % 4
    private val open get() = allSuits.filter { su -> declared.none { it.second == su } }
    private fun has(x: Int, suit: String, rank: Int) = hands[x].any { it.suit == suit && it.rank == rank }

    private val moving get() = stage == "GIVE" || stage == "RETURN"
    override fun selectable(seat: Int) = if (moving) hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (moving) (if (cards.size == swap && hands[seat].containsAll(cards)) listOf(give(cards, false)) else emptyList()) else super.match(seat, cards)
    private fun give(cards: List<Card>, button: Boolean) = Opt("GIVE", Msg("passCards", cards), cards, button = button)
    private fun chance(x: Int) = hands[x].sumOf { c -> if (c.rank == 14) 16.0 else if (c.rank == 10) 7.0 else 0.0 } + allSuits.sumOf { su -> val k = has(x, su, 13); val q = has(x, su, 12); marriageWorth(su) * (if (k && q) 0.7 else if (k || q) 0.18 else 0.0) }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> buildList {
            // The first Player has to open; a side at minus the target may not go further.
            if (bid > 0) add(Opt("PASS", Msg("pass"), strong = true))
            val from = maxOf(50, bid + 5)
            if (bid == 0) add(Opt("BID:50", Msg("bidPoints", 50), strong = true))
            else if (s.scores[seat] > -500) for (b in listOf(from, from + 15, from + 40).distinct()) if (b <= 440) add(Opt("BID:$b", Msg("bidPoints", b)))
        }
        "GIVE", "RETURN" -> {
            val h = hands[seat]
            val cards = if (stage == "GIVE") h.sortedByDescending { c -> pip(c) + (if (c.rank in 12..13 && has(mate(seat), c.suit, 25 - c.rank)) 0 else 0) + if (c.rank in 12..14) 4 else 0 }.take(swap)
            else h.sortedBy { c -> pip(c) + c.rank + (if (c.rank in 12..13) 12 else 0) + h.count { it.suit == c.suit } }.take(swap)
            listOf(give(cards, true))
        }
        "RAISE" -> listOf(0, 10, 20, 40, 60).map { bid + it }.map { Opt("CALL:$it", Msg("contractPoints", it), strong = it == bid) }
        else -> if (!declaring) cardOpts(seat) else buildList {
            add(Opt("SKIP", Msg("noMarriage"), strong = true))
            for (su in open) if (has(seat, su, 13) && has(seat, su, 12)) add(Opt("OWN:$su", Msg("declareSuit", SuitRef(su), marriageWorth(su))))
            // Asking a partner gives up nothing but the chance to declare after this trick.
            add(Opt("ASK", Msg("askMarriage")))
            for (su in open) if (has(seat, su, 13) != has(seat, su, 12)) add(Opt("HALF:$su", Msg("askHalf", SuitRef(su))))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (opt.id.substringBefore(':')) {
            "PASS" -> { passed[seat] = true; log("passes", SeatRef(seat)); advance(seat) }
            "BID" -> { bid = arg.toInt(); bidder = seat; log("bidsPoints", SeatRef(seat), bid); advance(seat) }
            "GIVE" -> {
                take(seat, opt.cards)
                hands[mate(seat)] += opt.cards
                log("passesOn", SeatRef(seat), opt.cards.size)
                if (stage == "GIVE") { stage = "RAISE"; turn = bidder } else { stage = "PLAY"; turn = bidder }
            }
            "CALL" -> { bid = arg.toInt(); log("contractIsPoints", SeatRef(seat), bid); stage = "RETURN" }
            "SKIP" -> declaring = false
            "OWN" -> { declaring = false; marry(seat, arg) }
            "ASK" -> {
                declaring = false
                // The partner names their best pair, or has none.
                val su = open.filter { has(mate(seat), it, 13) && has(mate(seat), it, 12) }.maxByOrNull { marriageWorth(it) }
                if (su == null) log("noMarriageThere", SeatRef(mate(seat))) else marry(seat, su)
            }
            "HALF" -> {
                declaring = false
                val need = if (has(seat, arg, 13)) 12 else 13
                if (has(mate(seat), arg, need)) marry(seat, arg) else log("noHalfThere", SeatRef(mate(seat)), SuitRef(arg))
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun marry(x: Int, suit: String) {
        declared += x % 2 to suit
        // Each new pair changes trumps in the auction game; without it the first one stays.
        if (auction || trumps == null) trumps = suit
        log("declaresMarriage", SeatRef(x), SuitRef(suit), marriageWorth(suit))
    }

    private fun advance(x: Int) {
        if (passed.count { !it } == 1 && bidder >= 0) { log("winsBid", SeatRef(bidder), bid); stage = "GIVE"; turn = mate(bidder) } else turn = nextSeat(x) { !passed[it] }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        // Trumps can only be made after a trick the side led itself; the older game allows it after any.
        if (hands[winner].isNotEmpty()) { declaring = open.isNotEmpty() && (!auction || cards[0].first == winner); return }
        val got = IntArray(2) { side -> teams[side].sumOf { pipsOf(it) } }
        val won = IntArray(2) { side -> teams[side].sumOf { tricks[it] } }
        val sc = IntArray(2)
        if (auction) {
            got[winner % 2] += 20
            for ((side, su) in declared) got[side] += marriageWorth(su)
            val d = bidder % 2
            val made = got[d] >= bid
            sc[d] = if (made) bid else -bid
            sc[1 - d] = if (won[1 - d] == 0) -bid else got[1 - d]
            log(if (made) "makesContract" else "failsContract", SeatRef(bidder), got[d], bid)
        } else {
            for (side in 0..1) {
                val now = s.scores[side]
                var k = (if (got[side] > got[1 - side]) 1 else 0) + (if (winner % 2 == side) 1 else 0)
                declared.filter { it.first == side }.forEach { d -> k += if (d == declared[0]) 2 else 1 }
                // Only exactly ten wins: past it falls back to seven, and no trick at all to nothing.
                val total = if (won[side] == 0) 0 else if (now + k > 10) 7 else now + k
                sc[side] = total - now
            }
            val end = (0..1).filter { s.scores[it] + sc[it] == 10 }
            if (end.size == 1) champion = end[0]
        }
        for (x in 0..3) points[x] = sc[x % 2]
        over = true
    }

    override val target: Int? get() = if (auction) rule("matchTarget", 500) else null
    override fun status(viewer: Int) = when (stage) { "BID" -> Msg("biddingStatus", SeatRef(turn), bid); "PLAY" -> if (auction) Msg("contractPointsStatus", SeatRef(turn), SeatRef(bidder), bid) else Msg("turnOf", SeatRef(turn)); "RAISE" -> Msg("decideStatus", SeatRef(turn)); else -> Msg("exchangeStatus", SeatRef(turn)) }
    override val trickBase get() = 3.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val arg = opt.id.substringAfter(':', "")
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "BID" -> (chance(seat) + 35 - arg.toInt()) * 0.1
            "CALL" -> -kotlin.math.abs(arg.toInt() - (chance(seat) + 25)) * 0.1
            "OWN" -> 50.0 + marriageWorth(arg)
            "ASK" -> 20.0
            "HALF" -> 30.0 + marriageWorth(arg) * 0.1
            else -> super.value(seat, opt, rng) + (opt.cards.singleOrNull()?.takeIf { stage == "PLAY" && it.rank in 12..13 && it.suit in open }?.let { -2.0 } ?: 0.0)
        }
    }
}

/** Thousand (Tysiąc): bid, take the musik, hand a card to each rival, and marry a King and Queen to make trumps. */
class ThousandGame(s: GameSetup, private val lviv: Boolean) : TrickGame(s) {
    /** With four, the dealer sits the Deal out. */
    private val idle = if (n == 4) dealer else -1
    private val step = if (lviv) 5 else 10
    private val barrel = rule("barrelAt", if (lviv) 900 else 800)
    private val used = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == n }?.toIntArray() ?: IntArray(n)
    private val musik = mutableListOf<List<Card>>()
    private var stage = "BID"
    private var bid = 100
    private var bidder: Int
    private val passed = BooleanArray(n)
    private val gifts = mutableListOf<Int>()
    private val bonus = IntArray(n)

    init {
        val d = s.deck.toMutableList()
        repeat(if (n == 2) 10 else 7) { for (i in 1..n) { val x = (dealer + i) % n; if (x != idle) hands[x] += d.removeAt(d.size - 1) } }
        // Two Players have two musiks of two cards to choose from.
        if (n == 2) { musik += d.take(2); musik += d.drop(2) } else musik += d
        // The Player after the dealer has to open with a hundred.
        bidder = nextSeat(dealer)
        turn = nextSeat(bidder) { it != idle }
        log("bidsPoints", SeatRef(bidder), 100)
    }

    override fun plays(seat: Int) = seat != idle
    override fun pip(c: Card) = schafkopfPips(c)
    override fun power(c: Card) = tenHigh(c)
    override val mustTrump get() = true
    override val mustHead get() = true
    override val mustOvertrump get() = true
    override val phase get() = when (stage) { "BID", "RAISE" -> GamePhase.BIDDING; "PLAY" -> GamePhase.PLAYING; else -> GamePhase.PASSING }
    private fun pairs(x: Int) = allSuits.filter { su -> hands[x].any { it.suit == su && it.rank == 13 } && hands[x].any { it.suit == su && it.rank == 12 } }
    private fun onBarrel(x: Int) = s.scores[x] >= barrel
    /** Nobody may promise more than the 120 in the pack without a pair in hand. */
    private fun cap(x: Int) = 120 + pairs(x).sumOf { marriageWorth(it) }
    private fun hope(x: Int) = hands[x].sumOf { c -> when (c.rank) { 14 -> 17.0; 10 -> if (hands[x].any { it.suit == c.suit && it.rank == 14 }) 13.0 else 6.0; else -> 2.0 } } + (if (lviv && onBarrel(x)) 0.0 else pairs(x).sumOf { marriageWorth(it) * 0.85 }) + if (stage == "BID") 14 else 0

    private fun marrying(x: Int, c: Card) = trick.isEmpty() && c.rank in 12..13 && c.suit in pairs(x) && (!lviv || tricksPlayed > 0)
    override fun cardOpt(c: Card) = if (marrying(turn, c)) Opt("CARD:${c.id}", Msg("leadMarriage", c, marriageWorth(c.suit)), listOf(c), button = true) else super.cardOpt(c)

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> listOf(Opt("PASS", Msg("pass"), strong = true)) + listOf(bid + step, bid + 2 * step, bid + 4 * step).filter { it <= cap(seat) }.map { Opt("BID:$it", Msg("bidPoints", it)) }
        "PICK" -> listOf(Opt("MUSIK:0", Msg("musikNumber", 1)), Opt("MUSIK:1", Msg("musikNumber", 2)))
        "GIVE" -> hands[seat].map { Opt("GIVE:${it.id}", if (n == 2) Msg("discardCard", it) else Msg("giveCard", it, SeatRef(gifts[0])), listOf(it), button = false) }
        "RAISE" -> buildList {
            add(Opt("CALL:$bid", Msg("contractPoints", bid), strong = true))
            for (k in listOf(1, 2, 4, 6, 10)) if (bid + k * step <= cap(seat)) add(Opt("CALL:${bid + k * step}", Msg("contractPoints", bid + k * step)))
            if (lviv && hands[seat].count { it.rank == 9 } == 4) add(Opt("NINES", Msg("fourNines")))
            if (used[seat] < rule("bombs", 2)) add(Opt("BOMB", Msg("dropBomb")))
        }
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (opt.id.substringBefore(':')) {
            "PASS" -> { passed[seat] = true; log("passes", SeatRef(seat)); next(seat) }
            "BID" -> { bid = arg.toInt(); bidder = seat; log("bidsPoints", SeatRef(seat), bid); next(seat) }
            "MUSIK" -> pickUp(musik[arg.toInt()])
            "GIVE" -> {
                val to = gifts.removeAt(0)
                take(seat, opt.cards)
                if (n == 2) captured[seat] += opt.cards else { hands[to] += opt.cards; log("givesCard", SeatRef(seat), SeatRef(to)) }
                if (gifts.isEmpty()) stage = "RAISE"
            }
            "CALL" -> { bid = arg.toInt(); log("contractIsPoints", SeatRef(seat), bid); stage = "PLAY" }
            "NINES" -> { log("fourNinesRedeal", SeatRef(seat)); over = true }
            "BOMB" -> {
                used[seat]++
                log("dropsBomb", SeatRef(seat))
                for (x in 0 until n) if (x != seat && x != idle && !onBarrel(x)) points[x] = 60
                over = true
            }
            else -> {
                val c = opt.cards.single()
                if (marrying(seat, c)) {
                    trumps = c.suit
                    log("declaresMarriage", SeatRef(seat), SuitRef(c.suit), marriageWorth(c.suit))
                    // On the Lviv barrel only card points count.
                    if (!(lviv && onBarrel(seat))) bonus[seat] += marriageWorth(c.suit)
                }
                playTo(seat, c)
            }
        }
    }

    private fun next(x: Int) {
        if ((0 until n).count { it != idle && !passed[it] } > 1) { turn = nextSeat(x) { it != idle && !passed[it] }; return }
        log("winsBid", SeatRef(bidder), bid)
        turn = bidder
        if (n == 2) stage = "PICK" else pickUp(musik[0])
    }

    private fun pickUp(cards: List<Card>) {
        log("takesMusik", SeatRef(bidder), cards)
        hands[bidder] += cards
        gifts += if (n == 2) listOf(bidder, bidder) else (1 until n).map { (bidder + it) % n }.filter { it != idle }
        stage = "GIVE"
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        for (x in 0 until n) if (x != idle) {
            val got = pipsOf(x) + bonus[x]
            points[x] = when {
                x == bidder -> if (got >= bid) bid else -bid
                // From the barrel on, only a contract of one's own counts.
                onBarrel(x) -> 0
                else -> (got + step / 2) / step * step
            }
            if (x == bidder) log(if (got >= bid) "makesContract" else "failsContract", SeatRef(x), got, bid)
        }
        over = true
    }

    override fun carryOut() = used.joinToString(",")
    override val target: Int? get() = rule("matchTarget", 1000)
    override fun status(viewer: Int) = when (stage) { "BID", "PICK" -> Msg("biddingStatus", SeatRef(turn), bid); "GIVE" -> Msg("exchangeStatus", SeatRef(turn)); "RAISE" -> Msg("decideStatus", SeatRef(turn)); else -> Msg("contractPointsStatus", SeatRef(turn), SeatRef(bidder), bid) }
    override fun trickNote(x: Int) = if (x == idle) Msg("sitsOut") else if (stage == "PLAY") Msg("pointsNote", pipsOf(x) + bonus[x]) else if (onBarrel(x)) Msg("onBarrel") else null
    override val trickBase get() = 2.0
    override fun allies(a: Int, b: Int) = a == b || a != bidder && b != bidder

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val arg = opt.id.substringAfter(':', "")
        return when (opt.id.substringBefore(':')) {
            "BID" -> (hope(seat) - arg.toInt()) * 0.1
            "CALL" -> -kotlin.math.abs(maxOf(bid.toDouble(), hope(seat)) - arg.toInt()) * 0.1
            "BOMB" -> if (hope(seat) < bid - 45) 1.0 else -50.0
            "NINES" -> 5.0
            "GIVE" -> opt.cards[0].let { c -> -pip(c) * 1.0 - (if (c.suit in pairs(seat) && c.rank in 12..13) 40 else 0) - hands[seat].count { it.suit == c.suit } * 0.5 }
            "CARD" -> opt.cards[0].let { c -> if (marrying(seat, c)) 12.0 + marriageWorth(c.suit) * 0.1 - (if (c.rank == 13) 0.5 else 0.0) else rate(seat, c) - (if (c.suit in pairs(seat) && c.rank in 12..13) 6.0 else 0.0) }
            else -> 0.0
        }
    }
}

enum class BeziqueKind { CLASSIC, POLISH, RUBICON }

/**
 * Bézique and its relatives: free play while the stock lasts, one meld for each trick won, then strict play. Polish Bézique
 * melds captured cards; Rubicon Bézique uses four packs and settles every Deal as a game of its own.
 */
class BeziqueGame(s: GameSetup, private val kind: BeziqueKind) : TrickGame(s) {
    private val rubicon = kind == BeziqueKind.RUBICON
    private val polish = kind == BeziqueKind.POLISH
    private val size = if (rubicon) 9 else 8
    private val stock = s.deck.toMutableList()
    private val open = List(2) { mutableListOf<Card>() }
    private class Meld(val seat: Int, val group: Int, val worth: Int, val cards: List<Card>)
    private val melds = mutableListOf<Meld>()
    /** Melds the winner of the last trick may still make. */
    private var may = 0
    private var fresh: List<Card> = emptyList()
    private val melding get() = may > 0
    private val blanche = BooleanArray(2) { rubicon }
    private val sevens = mutableSetOf<Int>()
    private val total = IntArray(2)

    init {
        dealFrom(stock, size)
        if (!rubicon) { trumps = stock[0].suit; log("trumpIs", SuitRef(trumps!!)); if (stock[0].rank == 7) add(dealer, 10, "sevenOfTrumps") }
        turn = nextSeat(dealer)
        for (x in 0..1) checkBlanche(x)
    }

    /** Rubicon: no court card at all scores fifty, and again for each draw that keeps it so. */
    private fun checkBlanche(x: Int) { if (blanche[x]) { if (hands[x].none { it.rank in 11..13 }) add(x, 50, "carteBlanche") else blanche[x] = false } }
    private fun add(x: Int, k: Int, why: String) { total[x] += k; log("scoresFor2", SeatRef(x), k, Msg(why)) }

    override fun power(c: Card) = tenHigh(c)
    override fun pip(c: Card) = if (c.rank == 14 || c.rank == 10) 10 else 0
    private val strict get() = stock.isEmpty()
    override fun legal(seat: Int) = if (strict) super.legal(seat) else hands[seat]
    override val mustTrump get() = true
    override val mustHead get() = true
    override val mustOvertrump get() = true

    /** Everything that could be melded from [pool]: group (0 runs and marriages, 1 fours, 2 Béziques), worth and cards. */
    private fun candidates(x: Int, pool: List<Card>): List<Meld> = buildList {
        fun pick(suit: String?, rank: Int, k: Int, distinct: Boolean = false): List<Card>? {
            val at = pool.filter { it.rank == rank && (suit == null || it.suit == suit) }.sortedBy { c -> melds.count { m -> c in m.cards } }
            return (if (distinct) at.distinctBy { it.suit } else at).take(k).takeIf { it.size == k }
        }
        fun offer(group: Int, worth: Int, parts: List<List<Card>?>) { if (parts.none { it == null }) add(Meld(x, group, worth, parts.map { it!! }.flatten())) }
        for (su in allSuits) {
            val t = trumps == null || su == trumps
            if (t || rubicon) offer(0, if (t) 250 else 150, (10..14).map { pick(su, it, 1) })
            offer(0, if (t) 40 else 20, listOf(pick(su, 13, 1), pick(su, 12, 1)))
        }
        for ((rank, k) in listOf(14 to 100, 13 to 80, 12 to 60, 11 to 40)) offer(1, k, listOf(pick(null, rank, 4, distinct = polish)))
        for ((count, k) in if (rubicon) listOf(4 to 4500, 3 to 1500, 2 to 500, 1 to 40) else listOf(2 to 500, 1 to 40)) offer(2, k, listOf(pick("SPADES", 12, count), pick("DIAMONDS", 11, count)))
    }

    private fun allowed(m: Meld): Boolean {
        val before = melds.filter { it.seat == m.seat }
        if (polish) return m.cards.any { it in fresh } && before.none { o -> o.cards.any { it in m.cards } }
        return before.none { o ->
            o.group == m.group && o.cards.any { it in m.cards } && !(m.worth > o.worth && m.cards.any { it !in o.cards }) &&
                // Rubicon lets a broken meld be filled up and scored again.
                !(rubicon && o.cards.any { it !in hands[m.seat] } && m.cards.any { it !in o.cards } && m.worth == o.worth)
        }
    }

    private fun choices(x: Int): List<Meld> = candidates(x, if (polish) captured[x] else hands[x]).filter { allowed(it) }.sortedByDescending { it.worth }
    private fun sevenFor(x: Int): Card? = if (rubicon || trumps == null) null else (if (polish) fresh else hands[x]).firstOrNull { it.suit == trumps && it.rank == 7 && it.id !in sevens }

    override fun options(seat: Int): List<Opt> {
        if (!melding) return cardOpts(seat)
        return buildList {
            choices(seat).forEachIndexed { i, m -> add(Opt("MELD:$i", Msg("layMeldFor", m.cards, m.worth), if (polish) emptyList() else m.cards, button = true)) }
            sevenFor(seat)?.let { add(Opt("SEVEN", Msg("showSeven2"))) }
            add(Opt("DONE", Msg("noMeld"), strong = true))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "MELD" -> {
                val m = choices(seat)[opt.id.substringAfter(':').toInt()]
                melds += m
                total[seat] += m.worth
                // In Rubicon the first marriage or run makes trumps.
                if (trumps == null && m.group == 0) { trumps = m.cards[0].suit; log("trumpIs", SuitRef(trumps!!)) }
                if (!polish) open[seat] += m.cards.filter { it !in open[seat] }
                log("meldsFor", SeatRef(seat), m.cards, m.worth)
                may--
                after(seat)
            }
            "SEVEN" -> {
                val c = sevenFor(seat)!!
                sevens += c.id
                add(seat, 10, "sevenOfTrumps")
                // The seven may be swapped for the card that shows trumps.
                if (stock.isNotEmpty() && stock[0].suit == trumps && stock[0].rank != 7 && c in hands[seat]) {
                    val up = stock[0]
                    hands[seat].remove(c)
                    hands[seat] += up
                    stock[0] = c
                    log("swapsSeven", SeatRef(seat), up)
                }
                if (choices(seat).isEmpty()) { may = 0; draw(seat) }
            }
            "DONE" -> { may = 0; draw(seat) }
            else -> { open[seat].remove(opt.cards.single()); playTo(seat, opt.cards.single()) }
        }
    }

    private fun after(x: Int) { if (may == 0 || choices(x).isEmpty() && sevenFor(x) == null) { may = 0; draw(x) } }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        fresh = cards.map { it.second }
        // Aces and Tens are scored as they are won in the Polish game; elsewhere at the end.
        if (polish) total[winner] += fresh.sumOf { pip(it) }
        val end = stock.isEmpty()
        may = if (polish) 2 else if (end) 0 else 1
        if (may > 0 && choices(winner).isEmpty() && sevenFor(winner) == null) may = 0
        if (may == 0) draw(winner)
    }

    private fun draw(w: Int) {
        fresh = emptyList()
        if (stock.isNotEmpty()) {
            for (x in listOf(w, 1 - w)) { hands[x] += stock.removeAt(stock.size - 1); checkBlanche(x) }
            if (stock.isEmpty()) {
                if (polish) add(w, 10, "lastStockTrick")
                // Melds are picked up again for the strict end game.
                open.forEach { it.clear() }
            }
        }
        turn = w
        if (hands.all { it.isEmpty() }) settle(w)
    }

    private fun settle(w: Int) {
        if (!polish) add(w, if (rubicon) 50 else 10, "lastTrick")
        over = true
        if (!rubicon) {
            for (x in 0..1) points[x] = total[x] + if (polish) 0 else pipsOf(x)
            return
        }
        var r = List(2) { total[it] / 100 * 100 }
        // Aces and Tens only break a tie or save the loser from the Rubicon.
        if (r[0] == r[1]) r = List(2) { (total[it] + pipsOf(it)) / 100 * 100 }
        val x = if (r[0] != r[1]) (if (r[0] > r[1]) 0 else 1) else if (total[0] >= total[1]) 0 else 1
        val low = 1 - x
        // Aces and Tens may still carry the loser over the line.
        val rubiconed = total[low] + pipsOf(low) < rule("rubiconAt", 1000)
        points[x] = if (rubiconed) r[x] + r[low] + 1000 else maxOf(100, r[x] - r[low]) + 500
        log(if (rubiconed) "rubiconed" else "winsGame", SeatRef(if (rubiconed) low else x), points[x])
    }

    override val target: Int? get() = if (rubicon) null else rule("matchTarget", if (polish) 2000 else 1000)
    override fun table(viewer: Int) = trick.map { it.second } + if (!rubicon && trick.isEmpty() && stock.isNotEmpty()) listOf(stock[0]) else emptyList()
    override fun piles(viewer: Int) = listOfNotNull(stock.firstOrNull()?.let { CardPile(listOf(it), Msg("pileTrump")) })
    override fun status(viewer: Int) = if (melding) Msg("mayMeld", SeatRef(turn)) else Msg("stockStatus", SeatRef(turn), stock.size)
    override fun rows(viewer: Int) = super.rows(viewer) + (0..1).mapNotNull { x -> (if (polish) captured[x].filter { c -> c.rank !in 8..9 && melds.none { c in it.cards } } else open[x]).takeIf { it.isNotEmpty() }?.let { SeatRow(x, it.sortedWith(compareBy({ c -> c.suit }, { c -> c.rank })), Msg(if (polish) "capturedNote" else "meldedNote")) } }
    override fun trickNote(x: Int) = Msg("pointsNote", total[x])

    private fun keep(x: Int, c: Card): Double {
        if (strict) return 0.0
        val h = hands[x]
        val spent = melds.any { it.seat == x && c in it.cards }
        return (if (c.suit == "SPADES" && c.rank == 12 || c.suit == "DIAMONDS" && c.rank == 11) 7.0 else 0.0) + (if (c.rank in 11..14) h.count { it.rank == c.rank } * (if (spent) 0.6 else 1.2) else 0.0) +
            (if (c.suit == trumps && c.rank >= 10) 5.0 else 0.0) + (if (c.rank in 12..13 && h.any { it.suit == c.suit && it.rank == 25 - c.rank }) (if (spent) 1.0 else 4.0) else 0.0)
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "MELD" -> 10.0 + choices(seat)[opt.id.substringAfter(':').toInt()].worth
        "SEVEN" -> 9.0
        "DONE" -> 0.0
        else -> opt.cards.single().let { c ->
            if (strict) rate(seat, c)
            else if (polish) rate(seat, c) * 0.4 + (if (trick.isNotEmpty() && winningIndex(trick + (seat to c)) == 1) trick.sumOf { if (it.second.rank in 11..14) 3.0 else 0.5 } + 1 else -(if (c.rank in 11..14) 3.0 else 0.0))
            else -keep(seat, c) + (if (trick.isNotEmpty() && winningIndex(trick + (seat to c)) == 1) 2.0 + pip(trick[0].second) * 0.2 + (if (choices(seat).isNotEmpty()) 5 else 0) else -pip(c) * 0.15) - (if (isTrump(c)) 1.0 else 0.0)
        }
    }
}

private val oldTricks = setOf("trumpMode", "mustFollowSuit", "mustOvertrump", "mustTrumpWhenVoid", "aceTenPointOrder", "cardsPerSeat", "dynamicMarriageTrump")

internal val marriageGames: Map<String, GameSpec> = mapOf(
    "marjapussi" to GameSpec(drops = oldTricks, houseRules = listOf(
        GameRules.flag("auction", true, "Auction", "Partners bid for the contract. Off plays the older game to exactly ten game points."),
        GameRules.pick("passCount", 3, listOf(3, 4), "Cards Passed", "Cards partners swap after the auction."),
        GameRules.target(500, 300, 500, 1000))) { MarjapussiGame(it) },
    "tysiac-1000" to GameSpec(drops = oldTricks, houseRules = listOf(
        GameRules.pick("barrelAt", 800, listOf(800, 900), "Barrel", "From this total on, a Player only scores with a contract of their own."),
        GameRules.pick("bombs", 2, listOf(0, 1, 2), "Bombs", "How often a bidder may give up a contract at no cost; each rival scores 60."),
        GameRules.target(1000, 1000, 1500))) { ThousandGame(it, lviv = false) },
    "tysiacha-lviv" to GameSpec(drops = oldTricks + setOf("barrelThreshold", "targetScore"), houseRules = listOf(
        GameRules.pick("barrelAt", 900, listOf(880, 900), "Barrel", "From this total on, a Player only scores with a contract of their own."),
        GameRules.pick("bombs", 2, listOf(0, 1, 2), "Bombs", "How often a bidder may give up a contract at no cost; each rival scores 60."),
        GameRules.target(1000, 1000, 1500))) { ThousandGame(it, lviv = true) },
    "bezique" to GameSpec(packs = { _, _ -> 2 }, drops = oldTricks, houseRules = listOf(GameRules.target(1000, 1000, 1500, 2000))) { BeziqueGame(it, BeziqueKind.CLASSIC) },
    "polish-bezique" to GameSpec(packs = { _, _ -> 2 }, drops = oldTricks + "meldFromCapturedTricksOnly", houseRules = listOf(GameRules.target(2000, 1000, 2000))) { BeziqueGame(it, BeziqueKind.POLISH) },
    "rubicon-bezique" to GameSpec(packs = { _, _ -> 4 }, drops = oldTricks + "rubiconThreshold", houseRules = listOf(GameRules.pick("rubiconAt", 1000, listOf(500, 1000), "Rubicon", "A loser below this total is rubiconed and pays far more."))) { BeziqueGame(it, BeziqueKind.RUBICON) }
)
