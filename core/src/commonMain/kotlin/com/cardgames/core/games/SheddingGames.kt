package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Ace one, picture cards ten. */
internal fun pips(c: Card) = if (c.suit == "JOKER") 0 else minOf(low(c), 10)

/**
 * Lead-and-follow shedding. Go Boom: match the lead's suit or rank, or draw until you can. [pageOne]: match the
 * suit only, Jokers beat everything, and you must say "Page One" before you are down to one card.
 */
class LeadShedGame(s: GameSetup, private val pageOne: Boolean) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val thrown = mutableListOf<Card>()
    private val trick = mutableListOf<Pair<Int, Card>>()
    private var said = false
    private var acted = 0
    private var stuck = 0

    init { dealFrom(stock, rule("initialHandSize", if (pageOne) 4 else 7)); turn = nextSeat(dealer) }

    private fun joker(c: Card) = c.suit == "JOKER"
    /** The card that sets what has to be followed; a led Joker leaves the choice open. */
    private val lead get() = trick.map { it.second }.firstOrNull { !joker(it) }
    private fun fits(c: Card): Boolean {
        val l = lead ?: return true
        return joker(c) || c.suit == l.suit || (!pageOne && c.rank == l.rank)
    }

    override fun options(seat: Int): List<Opt> = buildList {
        hands[seat].filter { fits(it) }.forEach { add(Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false)) }
        if (pageOne && hands[seat].size == 2 && !said && isNotEmpty()) add(Opt("SAY", Msg("sayPageOne"), strong = true))
        if (isEmpty()) add(if (stock.isNotEmpty() || thrown.isNotEmpty()) Opt("DRAW", Msg("drawStock"), strong = true) else Opt("PASS", Msg("pass"), strong = true))
    }

    private fun draw(x: Int) {
        if (stock.isEmpty()) { stock += thrown.shuffled(s.rng); thrown.clear() }
        if (stock.isNotEmpty()) hands[x] += stock.removeAt(stock.size - 1)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "SAY" -> { said = true; log("saysPageOne", SeatRef(seat)); return }
            "DRAW" -> { draw(seat); log("drawsFromStock", SeatRef(seat)); return }
            "PLAY" -> {
                take(seat, opt.cards)
                trick += seat to opt.cards[0]
                stuck = 0
                log("playsCard", SeatRef(seat), opt.cards[0])
                if (hands[seat].isEmpty()) return finish(seat)
                if (pageOne && hands[seat].size == 1 && !said) {
                    repeat(rule("pageOnePenalty", 5)) { draw(seat) }
                    log("forgotPageOne", SeatRef(seat), rule("pageOnePenalty", 5))
                }
            }
            else -> { log("passes", SeatRef(seat)); if (++stuck >= n * 2) return finish((0 until n).minBy { hands[it].sumOf { c -> pips(c) } }) }
        }
        said = false
        if (++acted < n) { turn = nextSeat(seat); return }
        val l = lead
        val w = trick.lastOrNull { joker(it.second) } ?: trick.filter { l != null && it.second.suit == l.suit }.maxByOrNull { it.second.rank } ?: trick[0]
        thrown += trick.map { it.second }
        trick.clear()
        acted = 0
        turn = w.first
        log("winsTrick", SeatRef(w.first), w.second)
    }

    private fun finish(w: Int) {
        points[w] = if (pageOne) 1 else (0 until n).sumOf { x -> hands[x].sumOf { pips(it) } } - hands[w].sumOf { pips(it) }
        log("goesOut", SeatRef(w))
        over = true
    }

    override val unit get() = if (pageOne) "wins" else "pts"
    override val target: Int? get() = rule("matchTarget", if (pageOne) 5 else 100)
    override fun table(viewer: Int) = trick.map { it.second }
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "SAY") return if (rng.nextInt(30) == 0) -5.0 else 50.0
        val c = opt.cards.firstOrNull() ?: return 0.0
        if (joker(c)) return -3.0
        val length = hands[seat].count { it.suit == c.suit } * 0.4
        if (pageOne) return length + c.rank * 0.1
        // Every suit still held saves drawing for it, and high cards are worth more led than thrown on somebody's trick.
        val suits = (hands[seat] - c).map { it.suit }.distinct().size
        return suits * 2.0 + length + (if (trick.isEmpty()) c.rank * 0.05 else if (c.suit == lead?.suit) c.rank * -0.1 else 0.0)
    }
    // Even beginners seldom forget what everybody at the table is shouting.
    override fun slip(seat: Int, rng: Random): Opt = options(seat).firstOrNull { it.id == "SAY" && rng.nextInt(4) > 0 } ?: super.slip(seat, rng)
}

/**
 * Mao: match suit or rank and find out the rest the hard way. Some cards demand words; missing or needless words
 * cost a card, and the penalty is all the explanation you get. The winner of each Deal adds a secret law.
 */
class MaoGame(s: GameSetup) : TableGame(s) {
    private enum class Speech { NONE, NICE_DAY, NAME, HAIL, THANKS, KNOCK }

    /** [say] laws demand words after a card, the others change what the card does. */
    private enum class Law(val say: Speech?, val on: (Card) -> Boolean) {
        SEVEN(Speech.NICE_DAY, { it.rank == 7 }),
        SPADES(Speech.NAME, { it.suit == "SPADES" }),
        KINGS(Speech.HAIL, { it.rank == 13 }),
        QUEENS(Speech.HAIL, { it.rank == 12 }),
        RED_FIVES(Speech.THANKS, { it.rank == 5 && isRed(it) }),
        TENS(Speech.KNOCK, { it.rank == 10 }),
        DIAMOND_FACES(Speech.KNOCK, { it.suit == "DIAMONDS" && it.rank in 11..13 }),
        CLUB_LOW(Speech.THANKS, { it.suit == "CLUBS" && it.rank <= 4 }),
        ACE_SKIPS(null, { it.rank == 14 }),
        EIGHT_TURNS(null, { it.rank == 8 }),
        THREE_AGAIN(null, { it.rank == 3 }),
        TWO_DRAWS(null, { it.rank == 2 })
    }

    private val laws = s.carry.substringBefore("|").split(",").mapNotNull { it.toIntOrNull() }.map { Law.entries[it] }.toMutableList()
        .ifEmpty { mutableListOf(Law.SEVEN, Law.SPADES, Law.ACE_SKIPS, Law.EIGHT_TURNS) }
    /** Who made each added law, so its maker knows it. */
    private val makers = s.carry.substringAfter("|", "").split(",").mapNotNull { it.toIntOrNull() }.toMutableList()
    private val stock = s.deck.toMutableList()
    private val pile = mutableListOf<Card>()
    private var suit = ""
    private var dir = 1
    private var card: Card? = null
    private var naming = false
    private var legislating = false
    private var drew = false
    private var turns = 0

    init {
        dealFrom(stock, if (n > 7) 5 else 7)
        pile += stock.removeAt(stock.size - 1)
        suit = pile[0].suit
        turn = nextSeat(dealer)
    }

    private fun wild(c: Card) = c.rank == 11
    private fun fits(c: Card) = wild(c) || c.suit == suit || c.rank == pile.last().rank
    private fun due(c: Card): Set<Speech> = laws.filter { it.say != null && it.on(c) }.map { it.say!! }.toSet()

    override fun options(seat: Int): List<Opt> = when {
        legislating -> Law.entries.filter { it !in laws }.map { Opt("LAW:${it.ordinal}", Msg("maoLaw${it.name}")) }.ifEmpty { listOf(Opt("LAW:-1", Msg("skip"))) }
        card != null && !naming -> Speech.entries.map { Opt("SAY:${it.name}", Msg("maoSay${it.name}")) }
        naming -> listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS").map { Opt("SUIT:$it", Msg("nameSuit", SuitRef(it))) }
        else -> buildList {
            // Any card may be tried; a wrong one comes back with a penalty.
            hands[seat].forEach { add(Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false)) }
            add(if (drew) Opt("PASS", Msg("pass")) else Opt("DRAW", Msg("drawStock")))
        }
    }

    private fun draw(x: Int, k: Int = 1) = repeat(k) {
        if (stock.isEmpty()) { val top = pile.removeAt(pile.size - 1); stock += pile.shuffled(s.rng); pile.clear(); pile += top }
        if (stock.isNotEmpty()) hands[x] += stock.removeAt(stock.size - 1)
    }

    private fun penalty(x: Int, why: Msg) { draw(x); log("maoPenalty", SeatRef(x), why) }

    override fun apply(seat: Int, opt: Opt) {
        val v = opt.id.substringAfter(':')
        when (opt.id.substringBefore(':')) {
            "LAW" -> { v.toInt().let { if (it >= 0) { laws += Law.entries[it]; makers += seat } }; log("maoNewLaw", SeatRef(seat)); over = true }
            "DRAW" -> { draw(seat); drew = true; log("drawsFromStock", SeatRef(seat)) }
            "PASS" -> next(seat, 1)
            "PLAY" -> {
                val c = opt.cards.single()
                if (!fits(c)) { penalty(seat, Msg("maoBadCard", c)); next(seat, 1); return }
                take(seat, opt.cards)
                pile += c
                suit = c.suit
                card = c
                log("playsCard", SeatRef(seat), c)
            }
            "SAY" -> {
                val said = Speech.valueOf(v)
                val c = card!!
                val want = due(c)
                if (said != Speech.NONE) log("maoSpoke", SeatRef(seat), Msg("maoSay$v"))
                // One phrase is enough when a card calls for several.
                if (said !in want) for (w in want) penalty(seat, Msg("maoFailed", Msg("maoSay${w.name}")))
                if (said != Speech.NONE && said !in want) penalty(seat, Msg("maoTalking"))
                if (hands[seat].isEmpty()) {
                    points[seat] = 1
                    log("goesOut", SeatRef(seat))
                    legislating = true
                    return
                }
                if (wild(c)) naming = true else after(seat)
            }
            "SUIT" -> { suit = v; log("namesSuit", SeatRef(seat), SuitRef(v)); after(seat) }
        }
    }

    private fun after(seat: Int) {
        val c = card!!
        naming = false
        if (Law.EIGHT_TURNS in laws && c.rank == 8) dir = -dir
        if (Law.TWO_DRAWS in laws && c.rank == 2) draw(nextSeat(seat, dir), 2)
        next(seat, when { Law.THREE_AGAIN in laws && c.rank == 3 -> 0; Law.ACE_SKIPS in laws && c.rank == 14 -> 2; else -> 1 })
    }

    private fun next(seat: Int, steps: Int) {
        card = null
        drew = false
        turn = seat
        repeat(steps) { turn = nextSeat(turn, dir) }
        if (++turns > n * 80) { log("noWinner"); over = true }
    }

    override fun carryOut() = laws.joinToString(",") { it.ordinal.toString() } + "|" + makers.joinToString(",")
    override val unit get() = "wins"
    override val target: Int? get() = rule("matchTarget", 5)
    override fun table(viewer: Int) = pile.takeLast(3)
    override fun piles(viewer: Int) = listOf(CardPile(pile.takeLast(3)))
    override fun status(viewer: Int) = when { legislating -> Msg("maoLegislates", SeatRef(turn)); card != null && turn == viewer -> Msg("maoSpeak"); else -> Msg("suitStatus", SeatRef(turn), SuitRef(suit)) }
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun timeoutChoice(seat: Int, rng: Random) = options(seat).let { o -> o.firstOrNull { it.id == "DRAW" || it.id == "SAY:NONE" } ?: choose(seat, 5, rng) }

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        val o = options(seat)
        if (legislating || naming) return if (naming) o.maxBy { x -> hands[seat].count { it.suit == x.id.substringAfter(':') } } else o[rng.nextInt(o.size)]
        card?.let { c ->
            // Laws get noticed with skill; a Seat always knows its own.
            val known = laws.filterIndexed { i, _ -> (i >= 4 && makers.getOrNull(i - 4) == seat) || rng.nextInt(12) <= tier }
            val say = known.firstOrNull { it.say != null && it.on(c) }?.say ?: Speech.NONE
            return o.first { it.id == "SAY:${say.name}" }
        }
        val good = o.filter { it.cards.isNotEmpty() && fits(it.cards[0]) }
        return good.minByOrNull { (if (wild(it.cards[0])) 5 else 0) + rng.nextDouble() } ?: o.last()
    }
    // Skill here is noticing the laws. Random cards and needless words cost a card each, and the Deal would never end.
    override fun slip(seat: Int, rng: Random): Opt = choose(seat, AiSkill.LOWEST, rng)
}

/**
 * Palace: three cards down, three up, three in hand. Match or beat the pile, 2 resets it, 10 and four of a kind
 * burn it; the last Player with cards loses.
 */
class PalaceGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val down = List(n) { mutableListOf<Card>() }
    private val up = List(n) { mutableListOf<Card>() }
    private val pile = mutableListOf<Card>()
    private var swapping = true
    private var ready = 0
    private var turns = 0

    init {
        for (list in listOf(down, up, hands)) repeat(3) { for (i in 1..n) list[(dealer + i) % n] += stock.removeAt(stock.size - 1) }
        turn = nextSeat(dealer)
    }

    private fun alive(x: Int) = hands[x].isNotEmpty() || up[x].isNotEmpty() || down[x].isNotEmpty()
    private val reset get() = rule("palaceResetTwo", true)
    private val burn get() = rule("palaceBurnTen", true)
    private fun source(x: Int) = if (hands[x].isNotEmpty()) hands[x] else up[x]
    private fun blind(x: Int) = hands[x].isEmpty() && up[x].isEmpty()

    private fun fits(c: Card): Boolean {
        val top = pile.lastOrNull() ?: return true
        if (reset && (c.rank == 2 || top.rank == 2) || burn && c.rank == 10) return true
        return if (top.rank == 7 && rule("sevenForcesLower", true)) c.rank <= 7 else c.rank >= top.rank
    }

    override val handOrder get() = HandOrder.RANK
    override fun handView(viewer: Int) = when {
        swapping -> hands[viewer] + up[viewer]
        blind(viewer) -> down[viewer].mapIndexed { i, c -> faceDown(i, c) }
        else -> source(viewer)
    }

    override fun options(seat: Int): List<Opt> = buildList {
        if (swapping) {
            for (h in hands[seat]) for (u in up[seat]) add(Opt("SWAP:${h.id}:${u.id}", Msg("swapFor", h, u), listOf(h, u), button = false))
            add(Opt("READY", Msg("ready"), strong = true))
            return@buildList
        }
        if (blind(seat)) { down[seat].forEachIndexed { i, c -> add(Opt("BLIND:$i", Msg("turnUp"), listOf(faceDown(i, c)), button = false)) }; return@buildList }
        for (same in source(seat).groupBy { it.rank }.values) if (fits(same[0])) for (k in 1..same.size) add(Opt("PLAY", Msg("playCards", same.take(k)), same.take(k), button = false))
        if (pile.isNotEmpty()) add(Opt("TAKE", Msg("takePile", pile.size)))
    }

    override fun picksOneRank(seat: Int) = !swapping
    override fun match(seat: Int, cards: List<Card>) = if (!swapping && !blind(seat) && cards.size > 1 && cards.map { it.rank }.distinct().size == 1 && fits(cards[0]) && source(seat).containsAll(cards)) listOf(Opt("PLAY", Msg("playCards", cards), cards, button = false)) else super.match(seat, cards)

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "SWAP" -> {
                val (h, u) = opt.cards
                hands[seat][hands[seat].indexOf(h)] = u
                up[seat][up[seat].indexOf(u)] = h
                return
            }
            "READY" -> {
                if (++ready < n) { turn = nextSeat(seat); return }
                swapping = false
                // The lowest card in hand starts, Threes before anything else.
                turn = (0 until n).minBy { x -> hands[x].filter { it.rank != 2 && it.rank != 10 }.minOfOrNull { it.rank } ?: 15 }
                return
            }
            "TAKE" -> pick(seat)
            else -> {
                val cards = if (p[0] == "BLIND") listOf(down[seat].removeAt(p[1].toInt())) else opt.cards.also { source(seat).removeAll(it) }
                val ok = fits(cards[0])
                pile += cards
                log("playsCards", SeatRef(seat), cards)
                if (!ok) pick(seat) else {
                    while (hands[seat].size < 3 && stock.isNotEmpty()) hands[seat] += stock.removeAt(stock.size - 1)
                    val four = pile.size >= 4 && pile.takeLast(4).map { it.rank }.distinct().size == 1
                    val burns = burn && cards[0].rank == 10 || four
                    if (burns) { pile.clear(); log("burnsPile", SeatRef(seat)) }
                    if (!alive(seat)) { log("getsAway", SeatRef(seat)); if (finished()) return } else if (burns) return
                }
            }
        }
        if (++turns > n * 200) { log("noWinner"); over = true; return }
        turn = nextSeat(seat) { alive(it) }
    }

    private fun pick(x: Int) { hands[x] += pile; log("takesPile", SeatRef(x), pile.size); pile.clear() }
    private fun finished(): Boolean {
        val left = (0 until n).filter { alive(it) }
        if (left.size > 1) return false
        for (x in left) { points[x] = -1; log("losesRound", SeatRef(x)) }
        over = true
        return true
    }

    override val unit get() = "wins"
    override fun table(viewer: Int) = pile.takeLast(4)
    override fun piles(viewer: Int) = listOf(CardPile(pile.takeLast(4)))
    override fun status(viewer: Int) = if (swapping) Msg("palaceSwap", SeatRef(turn)) else Msg("pileStatus", SeatRef(turn), pile.size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, up[it], Msg("palaceNote", hands[it].size, down[it].size)) }
    override fun reveal(seat: Int) = (hands[seat] + up[seat] + down[seat]) to null
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        fun worth(c: Card) = if (c.rank == 2 || c.rank == 10) 20 else c.rank
        return when (opt.id.substringBefore(':')) {
            "SWAP" -> (worth(opt.cards[0]) - worth(opt.cards[1])).toDouble()
            "READY" -> 0.5
            "TAKE" -> -50.0
            "PLAY" -> -worth(opt.cards[0]) + opt.cards.size * 1.5
            else -> 0.0
        }
    }
}

/**
 * Yaniv and Dhumbal: throw a card, a set or a suited run, then draw from the stock or an end of the last throw.
 * Call when low enough; anyone as low catches the caller.
 */
class LowCallGame(s: GameSetup, private val nepali: Boolean) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val old = mutableListOf<Card>()
    /** The last throw, whose end cards may be taken. */
    private var last = listOf<Card>()
    private var fresh: List<Card>? = null
    private val limit = if (nepali) rule("jhyapThreshold", 5) else rule("yanivThreshold", 7)
    private var turns = 0

    init {
        dealFrom(stock, 5)
        last = listOf(stock.removeAt(stock.size - 1))
        // The last Deal's winner starts.
        turn = s.carry.toIntOrNull() ?: nextSeat(dealer)
    }

    /** Jhyap counts a Jack 11, a Queen 12 and a King 13; in Yaniv court cards count ten. */
    private fun total(x: Int) = hands[x].sumOf { if (nepali && it.suit != "JOKER") low(it) else pips(it) }

    /** Orders a legal throw, or null. Jokers fill gaps in runs. */
    private fun shape(cards: List<Card>): List<Card>? {
        if (cards.isEmpty()) return null
        val wild = cards.filter { it.suit == "JOKER" }
        val real = cards - wild.toSet()
        if (cards.size == 1 || real.map { it.rank }.distinct().size <= 1) return cards
        if (cards.size < 3 || real.map { it.suit }.distinct().size != 1) return null
        val r = real.sortedBy { low(it) }
        if (r.map { low(it) }.distinct().size != r.size) return null
        val spare = wild.toMutableList()
        val out = mutableListOf(r[0])
        for (c in r.drop(1)) {
            repeat(low(c) - low(out.last { it.suit != "JOKER" }) - 1) { if (spare.isEmpty()) return null; out += spare.removeAt(0) }
            out += c
        }
        if (spare.isNotEmpty()) out += spare
        return out
    }

    private fun throwing(cards: List<Card>) = Opt("THROW", Msg("discardCards", cards), cards, button = false)

    override fun options(seat: Int): List<Opt> = buildList {
        if (fresh != null) {
            add(Opt("DRAW", Msg("drawStock"), strong = true))
            for (c in listOf(last.first(), last.last()).distinct()) add(Opt("TAKE:${c.id}", Msg("takeCard", c)))
            return@buildList
        }
        if (total(seat) <= limit) add(Opt("CALL", Msg(if (nepali) "callJhyap" else "callYaniv"), strong = true))
        throws(seat).forEach { add(throwing(it)) }
    }

    private fun throws(x: Int): List<List<Card>> {
        val h = hands[x]
        val sets = h.filter { it.suit != "JOKER" }.groupBy { it.rank }.values.filter { it.size > 1 }
        val runs = h.filter { it.suit != "JOKER" }.groupBy { it.suit }.values.flatMap { g ->
            val r = g.sortedBy { low(it) }
            val jokers = h.filter { it.suit == "JOKER" }
            (r.indices).flatMap { i -> (i + 1 until r.size).mapNotNull { j -> val span = r.subList(i, j + 1); val gaps = low(r[j]) - low(r[i]) + 1 - span.size
                (span + jokers.take(gaps)).takeIf { gaps <= jokers.size && it.size >= 3 }?.let { shape(it) } } }
        }
        return h.map { listOf(it) } + sets + runs
    }

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = emptySet()
    override fun match(seat: Int, cards: List<Card>) = if (fresh == null) shape(cards)?.let { listOf(throwing(it)) } ?: emptyList() else emptyList()
    override fun selectable(seat: Int) = if (fresh == null) hands[seat].map { it.id }.toSet() else emptySet()

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "CALL" -> return finish(seat)
            "THROW" -> { take(seat, opt.cards); fresh = opt.cards; log("discardsCards", SeatRef(seat), opt.cards); return }
            "DRAW" -> {
                if (stock.isEmpty()) { stock += old.shuffled(s.rng); old.clear() }
                if (stock.isNotEmpty()) hands[seat] += stock.removeAt(stock.size - 1)
                old += last
            }
            else -> {
                val c = last.first { it.id == opt.id.substringAfter(':').toInt() }
                hands[seat] += c
                old += last - c
                log("takesDiscard", SeatRef(seat), c)
            }
        }
        last = fresh!!
        fresh = null
        if (++turns > n * 60) return finish((0 until n).minBy { total(it) })
        turn = nextSeat(seat)
    }

    private var starter = 0
    private fun finish(caller: Int) {
        log(if (nepali) "saysJhyap" else "saysYaniv", SeatRef(caller), total(caller))
        val rival = (0 until n).filter { it != caller }.minBy { total(it) }
        val caught = total(rival) <= total(caller)
        val low = (0 until n).minOf { total(it) }
        if (caught) log("caughtOut", SeatRef(rival), SeatRef(caller))
        for (x in 0 until n) points[x] = when {
            // Jhyap failed: the caller pays for the whole table. Assaf: thirty on top of the hand.
            x == caller && caught -> if (nepali) (0 until n).sumOf { total(it) } else total(x) + rule("assafPenalty", 30)
            x == caller || total(x) == low -> 0
            else -> total(x)
        }
        if (!nepali && rule("halveOnHundreds", true)) for (x in 0 until n) {
            val t = s.scores[x] + points[x]
            if (points[x] > 0 && (t == 100 || t == 200)) { points[x] -= t / 2; log("scoreHalved", SeatRef(x), t) }
        }
        starter = if (caught) rival else caller
        over = true
    }

    override fun carryOut() = starter.toString()
    override val lowerWins get() = true
    override val target: Int? get() = rule("matchTarget", if (nepali) 100 else 201)
    override fun table(viewer: Int) = fresh ?: last
    override fun status(viewer: Int) = Msg("handTotalStatus", SeatRef(turn), total(viewer))
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int) = hands[seat] to Msg("handCounts", total(seat).toString())
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "CALL" -> if (total(seat) <= limit - 2 || (0 until n).all { it == seat || hands[it].size > 2 }) 60.0 else -5.0
        "THROW" -> {
            val rest = hands[seat] - opt.cards.toSet()
            // Hold back cards that already pair up.
            opt.cards.sumOf { pips(it) } + opt.cards.size - (if (opt.cards.size == 1 && rest.any { it.rank == opt.cards[0].rank }) 7 else 0) - (if (opt.cards.any { it.suit == "JOKER" }) 9 else 0).toDouble()
        }
        "DRAW" -> 0.0
        else -> last.first { it.id == opt.id.substringAfter(':').toInt() }.let { c -> if (hands[seat].any { it.rank == c.rank }) pips(c) * 0.5 + 1 else 4.0 - pips(c) }
    }
}

/**
 * Skitgubbe: win two-card tricks to build a hand, with the last stock card fixing trumps; then beat the card in
 * front of you or pick it up. The last Player with cards is the Skitgubbe.
 */
class SkitgubbeGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val won = List(n) { mutableListOf<Card>() }
    private val heap = mutableListOf<Card>()
    private var led: Card? = null
    private var leader = nextSeat(dealer)
    private var last: Card? = null
    private var starter = -1
    private var second = false
    private val trick = mutableListOf<Card>()
    private var need = 0
    private var turns = 0

    init { dealFrom(stock, 3); turn = leader }

    override val trump get() = if (second) last?.suit else null

    override fun options(seat: Int): List<Opt> = buildList {
        val top = trick.lastOrNull()
        hands[seat].filter { !second || top == null || beats(it, top) }.forEach { add(Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false)) }
        if (!second && stock.size > 1 && rule("blindPlay", true)) add(Opt("BLIND", Msg("playBlind")))
        if (second && top != null) add(Opt("TAKE", Msg("takeCard", top)))
    }

    private fun beats(c: Card, top: Card) = if (c.suit == top.suit) c.rank > top.rank else c.suit == trump

    override fun apply(seat: Int, opt: Opt) {
        if (second) return shed(seat, opt)
        val c = if (opt.id == "BLIND") stock.removeAt(stock.size - 1) else opt.cards.single().also { take(seat, listOf(it)) }
        log(if (opt.id == "BLIND") "playsBlind" else "playsCard", SeatRef(seat), c)
        while (hands[seat].size < 3 && stock.isNotEmpty()) {
            val d = stock.removeAt(stock.size - 1)
            if (stock.isEmpty()) { last = d; starter = seat }
            hands[seat] += d
        }
        val l = led
        if (l == null) {
            led = c
            turn = nextSeat(seat)
            if (hands[turn].isEmpty()) { won[seat] += c; led = null; begin() }
            return
        }
        heap += listOf(l, c)
        led = null
        if (l.rank == c.rank) log("stunsa") else {
            leader = if (l.rank > c.rank) leader else seat
            won[leader] += heap
            heap.clear()
            log("winsTrick", SeatRef(leader), if (l.rank > c.rank) l else c)
        }
        turn = leader
        if (hands[turn].isEmpty()) begin()
    }

    private fun begin() {
        // Tied cards nobody won go to the Player who led them.
        won[leader] += heap
        heap.clear()
        for (x in 0 until n) hands[x] += won[x]
        won.forEach { it.clear() }
        second = true
        log("trumpTurned", last!!)
        for (x in 0 until n) if (hands[x].isEmpty()) log("getsAway", SeatRef(x))
        if (finished()) return
        turn = if (hands[starter].isNotEmpty()) starter else nextSeat(starter) { hands[it].isNotEmpty() }
        need = holding().size
    }

    private fun holding() = (0 until n).filter { hands[it].isNotEmpty() }

    private fun shed(seat: Int, opt: Opt) {
        if (opt.id == "TAKE") {
            val c = trick.removeAt(trick.size - 1)
            hands[seat] += c
            log("takesCard", SeatRef(seat), c)
        } else {
            take(seat, opt.cards)
            trick += opt.cards
            log("playsCard", SeatRef(seat), opt.cards[0])
            if (hands[seat].isEmpty()) { log("getsAway", SeatRef(seat)); if (finished()) return }
            if (trick.size >= need) {
                trick.clear()
                need = holding().size
                turn = if (hands[seat].isNotEmpty()) seat else nextSeat(seat) { hands[it].isNotEmpty() }
                return
            }
        }
        if (++turns > n * 200) {
            // Cards can circle for ever: the fullest hand is caught.
            val x = (0 until n).maxBy { hands[it].size }
            points[x] = -1
            log("isSkitgubbe", SeatRef(x))
            over = true
            return
        }
        turn = nextSeat(seat) { hands[it].isNotEmpty() }
        if (trick.isEmpty()) need = holding().size
    }

    private fun finished(): Boolean {
        val left = holding()
        if (left.size > 1) return false
        for (x in left) { points[x] = -1; log("isSkitgubbe", SeatRef(x)) }
        over = true
        return true
    }

    override val unit get() = "wins"
    override fun table(viewer: Int) = if (second) trick.toList() else heap.takeLast(2) + listOfNotNull(led)
    override fun piles(viewer: Int) = if (second) emptyList() else listOf(CardPile(heap.takeLast(2), Msg("pileDiscard")))
    override fun status(viewer: Int) = if (second) Msg("trumpStatus", SeatRef(turn), SuitRef(last!!.suit)) else Msg("stockStatus", SeatRef(turn), stock.size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), if (second) Msg("cardCount", hands[it].size) else Msg("wonNote", won[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "BLIND") return 0.0
        if (opt.id == "TAKE") return -20.0
        val c = opt.cards[0]
        // Whoever completes the trick can safely throw their biggest card on it.
        if (second && trick.size == need - 1) return c.rank + (if (c.suit == trump) 10.0 else 0.0)
        // As hands dwindle, leading high stops cards from circling round the table.
        if (second && trick.isEmpty() && turns > n * 30) return c.rank * (rng.nextInt(3) - 1.0)
        if (second) return -c.rank - (if (c.suit == trump) 10.0 else 0.0)
        // High cards are worth winning; a low card gives a poor trick away.
        val l = led ?: return if (c.rank >= 11) 0.3 else 0.6 - c.rank * 0.03
        return if (l.rank >= 9 && c.rank > l.rank) 3.0 - c.rank * 0.1 else 1.0 - c.rank * 0.1
    }
}

/** Swoop: match or go under the pile from hand and table together; tens, Jokers and fours of a kind sweep it away. */
class SwoopGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val mystery = List(n) { arrayOfNulls<Card>(4) }
    private val top = List(n) { arrayOfNulls<Card>(4) }
    private val pile = mutableListOf<Card>()
    /** A mystery card just turned up, which has to be played at once. */
    private var turned: Card? = null
    private var turns = 0

    init {
        for (list in listOf(mystery, top)) for (i in 0..3) for (x in 0 until n) list[x][i] = stock.removeAt(stock.size - 1)
        dealFrom(stock, 11)
        turn = nextSeat(dealer)
    }

    private fun special(c: Card) = c.suit == "JOKER" || c.rank == 10
    private fun open(x: Int) = hands[x] + top[x].filterNotNull()
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = open(viewer) + (0..3).filter { top[viewer][it] == null && mystery[viewer][it] != null }.map { faceDown(it, mystery[viewer][it]!!) }
    private fun climbs(c: Card) = !special(c) && pile.isNotEmpty() && low(c) > low(pile.last())

    private fun play(cards: List<Card>) = Opt("PLAY", if (climbs(cards[0])) Msg("playTakingPile", cards, pile.size) else Msg("playCards", cards), cards, button = false)

    override fun options(seat: Int): List<Opt> {
        turned?.let { t ->
            val same = if (special(t)) emptyList() else open(seat).filter { it.rank == t.rank && !special(it) }.take(3)
            return listOfNotNull(Opt("TURNED:0", Msg("playCard", t), strong = true), if (same.isNotEmpty()) Opt("TURNED:${same.size}", Msg("playCards", listOf(t) + same)) else null)
        }
        return open(seat).filter { special(it) }.map { play(listOf(it)) } +
            open(seat).filter { !special(it) }.groupBy { it.rank }.values.flatMap { g -> (1..minOf(4, g.size)).map { play(g.take(it)) } } +
            (0..3).filter { top[seat][it] == null && mystery[seat][it] != null }.map { Opt("MYSTERY:$it", Msg("turnUp"), listOf(faceDown(it, mystery[seat][it]!!)), button = false) }
    }

    override fun picksOneRank(seat: Int) = true
    override fun match(seat: Int, cards: List<Card>) = if (turned == null && cards.size in 2..4 && cards.none { special(it) } && cards.map { it.rank }.distinct().size == 1 && open(seat).containsAll(cards)) listOf(play(cards)) else super.match(seat, cards)

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id.startsWith("MYSTERY")) {
            val i = opt.id.substringAfter(':').toInt()
            turned = mystery[seat][i]
            mystery[seat][i] = null
            log("turnsUp", SeatRef(seat), turned!!)
            return
        }
        val t = turned
        val cards = if (t != null) listOf(t) + (if (special(t)) emptyList() else open(seat).filter { it.rank == t.rank && !special(it) }.take(opt.id.substringAfter(':').toInt())) else opt.cards
        turned = null
        val higher = climbs(cards[0])
        for (c in cards) if (c != t && !hands[seat].remove(c)) top[seat].indexOf(c).let { top[seat][it] = null }
        if (higher) { log("takesPile", SeatRef(seat), pile.size); hands[seat] += pile; pile.clear() }
        pile += cards
        log("playsCards", SeatRef(seat), cards)
        val swoop = special(cards[0]) || pile.size >= 4 && pile.takeLast(4).map { it.rank }.distinct().size == 1
        if (swoop) { pile.clear(); log("swoops", SeatRef(seat)) }
        if (open(seat).isEmpty() && mystery[seat].all { it == null }) return finish(seat)
        if (++turns > n * 150) return finish((0 until n).minBy { load(it) })
        if (!swoop) turn = nextSeat(seat)
    }

    private fun load(x: Int) = (open(x) + mystery[x].filterNotNull()).sumOf { (if (special(it)) 50 else pips(it)).toInt() }
    private fun finish(w: Int) {
        for (x in 0 until n) if (x != w) points[x] = load(x)
        log("goesOut", SeatRef(w))
        over = true
    }

    override val lowerWins get() = true
    override val target: Int? get() = rule("matchTarget", 500)
    override fun table(viewer: Int) = pile.takeLast(4) + listOfNotNull(turned)
    override fun piles(viewer: Int) = listOfNotNull(CardPile(pile.takeLast(4)), turned?.let { CardPile(listOf(it), Msg("pileTurnedUp")) })
    override fun status(viewer: Int) = Msg("pileStatus", SeatRef(turn), pile.size)
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, top[x].filterNotNull(), Msg("palaceNote", hands[x].size, mystery[x].count { it != null })) }
    override fun reveal(seat: Int) = (open(seat) + mystery[seat].filterNotNull()) to null
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id.startsWith("TURNED")) return opt.id.last().digitToInt().toDouble()
        if (opt.id.startsWith("MYSTERY")) return 6.0 - pile.size * 0.4
        val c = opt.cards[0]
        if (special(c)) return 3.0 + pile.size * 0.2 + (if (open(seat).size < 6) 6 else 0)
        val sweeps = opt.cards.size == 4 || pile.takeLast(4 - opt.cards.size).let { p -> p.size == 4 - opt.cards.size && p.all { it.rank == c.rank } }
        return opt.cards.size * 2.0 + low(c) * 0.5 + (if (sweeps) 10 else 0) - (if (climbs(c)) 6 + pile.size * 2.0 else 0.0)
    }
}

internal val sheddingGames: Map<String, GameSpec> = mapOf(
    "page-one" to GameSpec(drops = setOf("mode", "jokerBeatsAll"), houseRules = listOf(
        GameRules.pick("initialHandSize", 4, listOf(4, 5), "Hand Size", "Cards dealt to each Player."),
        GameRules.pick("pageOnePenalty", 5, listOf(0, 1, 2, 5), "Page One Penalty", "Cards drawn for playing down to one card without saying Page One."),
        GameRules.target(5, 1, 3, 5, 10))) { LeadShedGame(it, pageOne = true) },
    "go-boom" to GameSpec(drops = setOf("mode", "trickLeadWinner"), houseRules = listOf(
        GameRules.pick("initialHandSize", 7, listOf(5, 7), "Hand Size", "Cards dealt to each Player."),
        GameRules.target(100, 50, 100, 200))) { LeadShedGame(it, pageOne = false) },
    "mao" to GameSpec(packs = { _, n -> if (n > 5) 2 else 1 }, drops = setOf("mode", "wildRank"), houseRules = listOf(GameRules.target(5, 1, 3, 5, 10))) { MaoGame(it) },
    "palace-castle" to GameSpec(packs = { _, n -> if (n > 5) 2 else 1 }, drops = setOf("mode"), houseRules = listOf(
        GameRules.flag("palaceResetTwo", true, "Twos Reset", "A 2 may be played on anything and starts the pile again."),
        GameRules.flag("palaceBurnTen", true, "Tens Burn", "A 10 may be played on anything, clears the pile and gives another turn."),
        GameRules.flag("sevenForcesLower", true, "Sevens Go Under", "After a 7 the next card must be a 7 or lower."))) { PalaceGame(it) },
    "yaniv" to GameSpec(drops = setOf("mode", "initialHandSize"), houseRules = listOf(
        GameRules.pick("yanivThreshold", 7, listOf(5, 7), "Call Limit", "The highest hand total you may call with."),
        GameRules.pick("assafPenalty", 30, listOf(25, 30), "Assaf Penalty", "Added when somebody matches or beats the caller."),
        GameRules.flag("halveOnHundreds", true, "Halve On 100", "Landing on exactly 100 or 200 halves your score."),
        GameRules.target(201, 101, 201))) { LowCallGame(it, nepali = false) },
    "dhumbal-jhyap" to GameSpec(drops = setOf("mode"), houseRules = listOf(
        GameRules.pick("jhyapThreshold", 5, listOf(5, 7), "Call Limit", "The highest hand total you may call with."),
        GameRules.target(100, 50, 100, 200))) { LowCallGame(it, nepali = true) },
    "skitgubbe" to GameSpec(drops = setOf("mode", "twoPhaseDuel"), houseRules = listOf(GameRules.flag("blindPlay", true, "Blind Plays", "In the first half a Player may turn up the top card of the stock instead of playing one from the hand."))) { SkitgubbeGame(it) },
    "swoop" to GameSpec(packs = { _, n -> (n + 1) / 2 + if (n < 3) 1 else 0 }, drops = setOf("mode", "deckCopies", "equalOrLowerPlay", "mysteryCardsCount"), houseRules = listOf(GameRules.target(500, 200, 300, 500))) { SwoopGame(it) }
)
