package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

internal val plainSuits = listOf("CLUBS", "DIAMONDS", "HEARTS", "SPADES")

/** Rough number of tricks [h] should win with [t] as trumps, for AI bids. */
internal fun trickHope(h: List<Card>, t: String?, seats: Int = 4, suitOf: (Card) -> String = { it.suit }, power: (Card) -> Int = { it.rank }): Double {
    var sum = 0.0
    val trumps = h.filter { t != null && suitOf(it) == t }
    trumps.sortedByDescending(power).forEachIndexed { i, c -> sum += if (i >= 3) 0.85 else when (power(c)) { in 14..Int.MAX_VALUE -> 1.0; 13 -> 0.9; 12 -> 0.7; 11 -> 0.5; else -> 0.3 } }
    for ((_, l) in h.filter { it !in trumps }.groupBy(suitOf)) for (c in l) {
        val safe = if (l.size > 4) 0.75 else 1.0
        sum += safe * when (power(c)) { in 14..Int.MAX_VALUE -> 0.92; 13 -> if (l.size > 1) 0.6 else 0.25; 12 -> if (l.size > 2) 0.3 else 0.05; else -> 0.0 }
    }
    if (trumps.size >= 2) sum += plainSuits.count { su -> su != t && h.none { suitOf(it) == su } } * 0.6
    return sum * if (seats <= 3) 1.1 else 1.0
}

/** Whist: four Players in two pairs, the dealer's last card makes trumps, and tricks above six score. */
class WhistGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val turned = s.deck.first()
    private val honourOf = HashMap<Int, Int>()

    init {
        dealAll(s.deck.toMutableList())
        trumps = turned.suit
        log("trumpTurned", turned)
        for (x in 0..3) for (c in hands[x]) if (c.suit == trumps && c.rank >= 11) honourOf[c.id] = x % 2
        turn = nextSeat(dealer)
    }

    override fun options(seat: Int) = cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) = playTo(seat, opt.cards.single())
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val got = teams.map { t -> t.sumOf { tricks[it] } }
        val side = if (got[0] > 6) 0 else 1
        val score = IntArray(2)
        score[side] = got[side] - 6
        log("winsHand", teams[side].map { SeatRef(it) })
        if (rule("honours", false)) {
            val best = if (honourOf.values.count { it == 0 } >= 3) 0 else if (honourOf.values.count { it == 1 } >= 3) 1 else -1
            // A side one point from game cannot finish on honours.
            if (best >= 0) { val k = if (honourOf.values.all { it == best }) 4 else 2; score[best] += k; log("scoresHonours", teams[best].map { SeatRef(it) }, k) }
        }
        for (t in 0..1) for (x in teams[t]) points[x] = score[t]
    }

    override fun status(viewer: Int) = Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!))
}

/** German Whist: thirteen tricks to build a hand from the open stock, thirteen that count. */
class GermanWhistGame(s: GameSetup) : TrickGame(s) {
    private val stock = s.deck.toMutableList()
    init { dealFrom(stock, 13); trumps = stock.last().suit; log("trumpTurned", stock.last()); turn = nextSeat(dealer) }
    override fun options(seat: Int) = cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) = playTo(seat, opt.cards.single())
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (stock.isNotEmpty()) {
            val open = stock.removeAt(stock.size - 1)
            hands[winner] += open
            log("takesCard", SeatRef(winner), open)
            hands[1 - winner] += stock.removeAt(stock.size - 1)
            log("drawsFromStock", SeatRef(1 - winner))
            if (stock.isEmpty()) { tricks.fill(0); log("secondHalf") }
            return
        }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val w = if (tricks[0] > tricks[1]) 0 else 1
        points[w] = tricks[w] - 6
        log("winsHand", listOf(SeatRef(w)))
    }

    override fun table(viewer: Int) = listOfNotNull(stock.lastOrNull()) + super.table(viewer)
    override fun piles(viewer: Int) = listOfNotNull(stock.lastOrNull()?.let { CardPile(listOf(it), Msg("pileStock")) })
    override fun trickNote(x: Int) = if (stock.isEmpty()) super.trickNote(x) else null
    override fun status(viewer: Int) = if (stock.isEmpty()) Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!)) else Msg("openStockStatus", SeatRef(turn), stock.last(), stock.size)
    /** In the first half a trick is only worth the card it wins. */
    override fun appetite(seat: Int): Double {
        val up = stock.lastOrNull() ?: return 1.0
        return if (up.suit == trumps || up.rank >= 11) 1.0 else if (up.rank <= 8) -1.0 else 0.3
    }
}

/** Knockout Whist: one card fewer every Deal, and a Player without a trick is out, once through a Dog's Life. */
class KnockoutWhistGame(s: GameSetup) : TrickGame(s) {
    // carry: hand size | last winner | state per Seat (0 out, 1 playing on a Dog's Life, 2 in) | Dog's Life already used
    private val was = s.carry.split("|").takeIf { it.size == 4 }
    private val size = was?.get(0)?.toInt() ?: rule("startingHand", 7)
    private val chooser = was?.get(1)?.toInt() ?: -1
    private val state = was?.get(2)?.map { it.digitToInt() }?.toIntArray() ?: IntArray(n) { 2 }
    private var dogUsed = was?.get(3) == "1" || !rule("dogsLifeEnabled", true)
    private var choosing = chooser >= 0
    private var last = chooser
    /** Dogs who let this trick pass. */
    private val waited = HashSet<Int>()

    init {
        val d = s.deck.toMutableList()
        for (x in 0 until n) repeat(when (state[x]) { 2 -> size; 1 -> 1; else -> 0 }) { hands[x] += d.removeAt(d.size - 1) }
        if (chooser < 0) { trumps = d.last().suit; log("trumpTurned", d.last()); turn = nextSeat(dealer) { state[it] == 2 } } else turn = chooser
    }

    override fun inPlay(seat: Int) = state[seat] > 0
    override fun plays(seat: Int) = state[seat] > 0 && seat !in waited && (hands[seat].isNotEmpty() || trick.any { it.first == seat })
    private fun dog(x: Int) = state[x] == 1 && hands[x].size == 1 && (0 until n).any { state[it] == 2 && hands[it].size > 1 }
    override val phase get() = if (choosing) GamePhase.BIDDING else GamePhase.PLAYING
    override fun options(seat: Int) = if (choosing) plainSuits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        else cardOpts(seat) + if (dog(seat) && trick.isNotEmpty()) listOf(Opt("WAIT", Msg("dogWaits"))) else emptyList()

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "TRUMP" -> { trumps = opt.id.substringAfter(':'); choosing = false; log("makesTrumps", SeatRef(seat), SuitRef(trumps!!)); turn = nextSeat(dealer) { state[it] == 2 } }
            "WAIT" -> {
                waited += seat
                log("dogWaited", SeatRef(seat))
                if (trick.size < trickSize) { turn = nextSeat(seat) { plays(it) && trick.none { t -> t.first == it } }; return }
                // The Dog was last to speak: finish the trick with the cards already there.
                val (x, c) = trick.removeAt(trick.size - 1)
                hands[x] += c
                playTo(x, c)
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        waited.clear()
        last = winner
        if (hands.any { it.isNotEmpty() }) { turn = if (hands[winner].isNotEmpty() && !dog(winner)) winner else nextSeat(winner) { state[it] == 2 && hands[it].isNotEmpty() }.let { x -> if (hands[x].isEmpty()) hands.indexOfFirst { it.isNotEmpty() } else x }; return }
        over = true
        val none = (0 until n).filter { state[it] > 0 && tricks[it] == 0 }
        val spare = !dogUsed && size > 1
        for (x in 0 until n) if (state[x] > 0 && tricks[x] > 0) { if (state[x] == 1) log("dogReturns", SeatRef(x)); state[x] = 2 }
        for (x in none) if (state[x] == 2 && spare) { state[x] = 1; dogUsed = true; log("dogsLife", SeatRef(x)) } else { state[x] = 0; log("isOut", SeatRef(x)) }
        val top = (0 until n).filter { tricks[it] == tricks.max() }
        last = top[s.rng.nextInt(top.size)]
        val up = (0 until n).filter { state[it] > 0 }
        if (up.size == 1 || size == 1) { champion = if (up.size == 1) up[0] else last; points[champion!!] = 1 }
    }

    override fun carryOut() = "${maxOf(1, size - 1)}|$last|${state.joinToString("")}|${if (dogUsed) 1 else 0}"
    override val unit get() = "wins"
    override val target: Int? get() = null
    override fun status(viewer: Int) = trumps?.let { Msg("trumpStatus", SeatRef(turn), SuitRef(it)) } ?: Msg("choosesTrumps", SeatRef(turn))
    override fun trickNote(x: Int) = if (state[x] == 1 && !over) Msg("dogNote") else super.trickNote(x)
    override val trickBase get() = 5.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "TRUMP" -> trickHope(hands[seat], opt.id.substringAfter(':'), n)
        "WAIT" -> 2.0
        else -> super.value(seat, opt, rng)
    }
}

/** Sergeant Major (8-5-3) and Teen Do Paanch (3-2-5): each Seat owes a different number of tricks, settled in cards on the next Deal. */
class QuotaGame(s: GameSetup, private val indian: Boolean) : TrickGame(s) {
    private val stock = (if (indian) s.deck.without { it.rank == 7 && it.suit in setOf("CLUBS", "DIAMONDS") } else s.deck.toMutableList())
    /** The Seat that names trumps: the dealer in Sergeant Major, the Player after the dealer in 3-2-5. */
    private val caller = if (indian) (dealer + 1) % 3 else dealer
    private val quota = IntArray(3).also { q -> if (indian) { q[caller] = 5; q[(caller + 1) % 3] = 3; q[dealer] = 2 } else { q[dealer] = 8; q[(dealer + 1) % 3] = 5; q[(dealer + 2) % 3] = 3 } }
    /** Cards still owed: positive for a Seat that may take, negative for one that pays. */
    private val debt = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.toIntArray() ?: IntArray(3)
    private var stage = "TRUMP"
    private var pulled: Card? = null
    private var from = -1

    init {
        if (indian) { dealFrom(stock, 5); turn = caller } else { dealFrom(stock, 16); settle() }
    }

    private fun settle() {
        turn = debt.indices.maxBy { debt[it] }
        if (debt[turn] > 0) stage = "TAX" else begin()
    }
    private fun begin() { stage = if (indian) "PLAY" else "TRUMP"; turn = caller }

    override val phase get() = when (stage) { "TRUMP" -> GamePhase.BIDDING; "PLAY" -> GamePhase.PLAYING; else -> GamePhase.PASSING }
    private fun bury(cards: List<Card>, button: Boolean) = Opt("BURY", Msg("buryCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "BURY") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "BURY") (if (cards.size == 4 && hands[seat].containsAll(cards)) listOf(bury(cards, false)) else emptyList()) else super.match(seat, cards)

    override fun options(seat: Int): List<Opt> = when (stage) {
        "TRUMP" -> plainSuits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) } + if (!indian) listOf(Opt("TRUMP:NONE", Msg("noTrump"))) else emptyList()
        "TAX" -> debt.indices.filter { debt[it] < 0 }.flatMap { x -> if (indian) listOf(Opt("PULL:$x", Msg("pullFrom", SeatRef(x)))) else hands[seat].map { c -> Opt("SWAP:$x:${c.id}", Msg("giveCardTo", c, SeatRef(x)), listOf(c), button = false) } }
        "RETURN" -> hands[seat].map { Opt("GIVE:${it.id}", Msg("giveAway", it), listOf(it), button = false) }
        "BURY" -> listOf(bury(hands[seat].sortedBy { it.rank + if (it.suit == trumps) 20 else 0 }.take(4), true))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "TRUMP" -> {
                trumps = p[1].takeIf { it != "NONE" }
                if (trumps == null) log("playsNoTrump", SeatRef(seat)) else log("makesTrumps", SeatRef(seat), SuitRef(trumps!!))
                if (indian) { dealFrom(stock, 5); settle() } else { hands[seat] += stock; stock.clear(); stage = "BURY" }
            }
            "BURY" -> { take(seat, opt.cards); log("exchanges", SeatRef(seat), 4); stage = "PLAY"; turn = (dealer + 1) % 3 }
            // The debtor answers any card with their best card of that suit, even the same card.
            "SWAP" -> {
                val x = p[1].toInt()
                val c = opt.cards.single()
                take(seat, listOf(c))
                val back = (hands[x].filter { it.suit == c.suit } + c).maxBy { it.rank }
                hands[x] += c
                take(x, listOf(back))
                hands[seat] += back
                log("taxesCard", SeatRef(seat), c, SeatRef(x), back)
                paid(seat, x)
            }
            "PULL" -> {
                from = p[1].toInt()
                val c = hands[from][s.rng.nextInt(hands[from].size)]
                take(from, listOf(c))
                hands[seat] += c
                pulled = c
                log("pullsCard", SeatRef(seat), SeatRef(from))
                stage = "RETURN"
            }
            "GIVE" -> { take(seat, opt.cards); hands[from] += opt.cards; log("passesCards", SeatRef(seat), SeatRef(from), 1); stage = "TAX"; paid(seat, from) }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun paid(a: Int, b: Int) { debt[a]--; debt[b]++; settle() }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        for (x in 0..2) { points[x] = tricks[x] - quota[x]; debt[x] = points[x]; if (points[x] >= 0) log("meetsQuota", SeatRef(x), tricks[x], quota[x]) else log("missesQuota", SeatRef(x), tricks[x], quota[x]) }
        // Twelve tricks in one Deal end a game of Sergeant Major at once.
        if (!indian && rule("twelveWins", true)) champion = (0..2).firstOrNull { tricks[it] >= 12 }
    }

    override fun carryOut() = debt.joinToString(",")
    override fun status(viewer: Int) = when (stage) { "TRUMP" -> Msg("choosesTrumps", SeatRef(turn)); "PLAY" -> Msg("turnOf", SeatRef(turn)); else -> Msg("exchangeStatus", SeatRef(turn)) }
    override fun trickNote(x: Int) = Msg("tricksOfNote", tricks[x], quota[x])
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "TRUMP" -> opt.id.substringAfter(':').let { if (it == "NONE") trickHope(hands[seat], null, 3) + 0.3 else trickHope(hands[seat], it, 3) }
        "SWAP" -> opt.cards.single().let { c -> -c.rank - hands[seat].count { it.suit == c.suit } * 0.5 + (if (hands[seat].any { it.suit == c.suit && it.rank == 14 }) -3 else 0) }
        "GIVE" -> opt.cards.single().let { -it.rank - (if (it.suit == trumps) 14.0 else 0.0) }
        "PULL" -> hands[opt.id.substringAfter(':').toInt()].size * 0.1
        else -> super.value(seat, opt, rng)
    }
}

/** Hokm: the Hakem names trumps from five cards; first side to seven tricks takes the Deal, and a whitewash counts more. */
class HokmGame(s: GameSetup) : TrickGame(s) {
    private val stock = if (n == 3) s.deck.without { it.suit == "CLUBS" && it.rank == 2 } else s.deck.toMutableList()
    private val hakem = s.carry.toIntOrNull() ?: s.rng.nextInt(n)
    private var stage = "TRUMP"
    private var look: Card? = null
    override val teams = if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    private var next = hakem

    init { repeat(5) { for (i in 0 until n) hands[(hakem + i) % n] += stock.removeAt(stock.size - 1) }; turn = hakem }

    private fun throwing(x: Int) = if (x == hakem) 3 else 2
    private fun toss(cards: List<Card>, button: Boolean) = Opt("TOSS", Msg("discardCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "TOSS") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "TOSS") (if (cards.size == throwing(seat) && hands[seat].containsAll(cards)) listOf(toss(cards, false)) else emptyList()) else super.match(seat, cards)
    override val phase get() = when (stage) { "TRUMP" -> GamePhase.BIDDING; "PLAY" -> GamePhase.PLAYING; else -> GamePhase.PASSING }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "TRUMP" -> plainSuits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        "TOSS" -> listOf(toss(hands[seat].sortedBy { it.rank + if (it.suit == trumps) 14 else 0 }.take(throwing(seat)), true))
        "DRAW" -> listOf(Opt("KEEP", Msg("keepCard", look!!)), Opt("NEXT", Msg("takeNextInstead")))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "TRUMP" -> {
                trumps = opt.id.substringAfter(':')
                log("makesTrumps", SeatRef(seat), SuitRef(trumps!!))
                if (n == 2) stage = "TOSS" else {
                    while (stock.size >= n) for (i in 0 until n) hands[(hakem + i) % n] += stock.removeAt(stock.size - 1)
                    stage = "PLAY"
                }
            }
            "TOSS" -> { take(seat, opt.cards); playedCards += opt.cards.map { it.id }; log("discardsCards", SeatRef(seat), opt.cards.size); turn = 1 - seat; if (turn == hakem) { stage = "DRAW"; look = stock.removeAt(stock.size - 1) } }
            // Keep the first card and burn the second unseen, or the other way round.
            "KEEP", "NEXT" -> {
                val second = stock.removeAt(stock.size - 1)
                hands[seat] += if (opt.id == "KEEP") look!! else second
                log("drawsFromStock", SeatRef(seat))
                look = null
                if (stock.isEmpty()) { stage = "PLAY"; turn = hakem } else { turn = 1 - seat; look = stock.removeAt(stock.size - 1) }
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    override fun table(viewer: Int) = look?.let { listOf(if (viewer == turn) it else faceDown(90, it)) } ?: super.table(viewer)

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val side = teams?.first { winner in it } ?: listOf(winner)
        val got = side.sumOf { tricks[it] }
        if (got < 7) {
            // Three Players can finish six, six and five: nobody wins and the Hakem stays.
            if (hands.all { it.isEmpty() }) { log("noWinner"); over = true }
            return
        }
        over = true
        val others = (0 until n).filter { it !in side }
        val kot = others.all { tricks[it] == 0 }
        val k = if (!kot) 1 else if (hakem !in side) 3 else 2
        for (x in side) points[x] = k
        if (kot) log("kot", side.map { SeatRef(it) }, k) else log("winsHand", side.map { SeatRef(it) })
        next = if (hakem in side) hakem else if (n == 3) winner else (hakem + 1) % n
    }

    override fun carryOut() = "$next"
    override fun status(viewer: Int) = when (stage) { "TRUMP" -> Msg("choosesTrumps", SeatRef(turn)); "PLAY" -> Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!)); else -> Msg("exchangeStatus", SeatRef(turn)) }
    override fun trickNote(x: Int) = if (x == hakem) Msg("hakemNote", tricks[x]) else super.trickNote(x)
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "TRUMP" -> opt.id.substringAfter(':').let { t -> hands[seat].filter { it.suit == t }.sumOf { 4.0 + it.rank * 0.3 } }
        "KEEP" -> if (look!!.suit == trumps || look!!.rank >= 11) 1.0 else 0.0
        "NEXT" -> 0.5
        else -> super.value(seat, opt, rng)
    }
}

/** Omi: trumps from the first four cards, eight tricks between two pairs, and tokens for the winners. */
class OmiGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val stock = s.deck.toMutableList()
    private val caller = (dealer + 1) % 4
    private var bonus = s.carry.toIntOrNull() ?: 0
    init { dealFrom(stock, 4); turn = caller }
    override val phase get() = if (trumps == null) GamePhase.BIDDING else GamePhase.PLAYING
    override fun options(seat: Int) = if (trumps == null) plainSuits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) } else cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) {
        if (trumps != null) return playTo(seat, opt.cards.single())
        trumps = opt.id.substringAfter(':')
        log("makesTrumps", SeatRef(seat), SuitRef(trumps!!))
        dealFrom(stock, 4)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val got = teams.map { t -> t.sumOf { tricks[it] } }
        if (got[0] == 4) { bonus++; log("tiedTricks"); return }
        val side = if (got[0] > 4) 0 else 1
        val k = (if (got[side] == 8) 3 else if (caller % 2 == side) 1 else 2) + bonus
        bonus = 0
        for (x in teams[side]) points[x] = k
        log("scoresTokens", teams[side].map { SeatRef(it) }, k)
    }

    override fun carryOut() = "$bonus"
    override fun status(viewer: Int) = trumps?.let { Msg("trumpStatus", SeatRef(turn), SuitRef(it)) } ?: Msg("choosesTrumps", SeatRef(turn))
    override fun value(seat: Int, opt: Opt, rng: Random): Double = if (opt.id.startsWith("TRUMP")) opt.id.substringAfter(':').let { t -> hands[seat].filter { it.suit == t }.sumOf { 4.0 + it.rank * 0.3 } } else super.value(seat, opt, rng)
}

/** Mendikot: capture the Tens. Trumps are made by the first Player who cannot follow, or hidden before play. */
class MendikotGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val closed = rule("trumpChoice", "CUT") == "CLOSED"
    private var hidden: Card? = null
    private var hiding = closed
    private val holder = (dealer + 1) % 4
    /** A Player who asked for the hidden trump has to play one if able. */
    private var asked = -1

    init { dealAll(s.deck.toMutableList()); turn = holder }

    override val phase get() = if (hiding) GamePhase.PASSING else GamePhase.PLAYING
    override fun pip(c: Card) = if (c.rank == 10) 1 else 0
    override fun legal(seat: Int): List<Card> {
        val own = super.legal(seat)
        if (asked == seat) return own.filter { it.suit == trumps }.ifEmpty { own }
        return own.filter { it != hidden }.ifEmpty { own }
    }
    private fun void(x: Int) = trick.isNotEmpty() && hands[x].none { it.suit == ledSuit && it != hidden }
    override fun options(seat: Int): List<Opt> = when {
        hiding -> hands[seat].map { Opt("HIDE:${it.id}", Msg("hideTrump", it), listOf(it), button = false) }
        hidden != null && void(seat) -> cardOpts(seat) + Opt("ASK", Msg("askTrump"), strong = true)
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "HIDE" -> { hidden = opt.cards.single(); hiding = false; log("hidesTrump", SeatRef(seat)) }
            "ASK" -> { show(); asked = seat }
            else -> {
                val c = opt.cards.single()
                if (c == hidden) show()
                // Cut trumps: the first card thrown on another suit decides.
                if (!closed && trumps == null && trick.isNotEmpty() && c.suit != ledSuit) { trumps = c.suit; log("makesTrumps", SeatRef(seat), SuitRef(c.suit)) }
                asked = -1
                playTo(seat, c)
            }
        }
    }
    private fun show() { trumps = hidden!!.suit; log("trumpTurned", hidden!!); hidden = null }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val tens = teams.map { t -> t.sumOf { pipsOf(it) } }
        val won = teams.map { t -> t.sumOf { tricks[it] } }
        val side = if (tens[0] != tens[1]) (if (tens[0] > tens[1]) 0 else 1) else if (won[0] >= 7) 0 else 1
        val k = if (won[side] == 13) 3 else if (tens[side] == 4) 2 else 1
        for (x in teams[side]) points[x] = k
        log("winsTens", teams[side].map { SeatRef(it) }, tens[side], k)
    }

    override fun handView(viewer: Int) = super.handView(viewer)
    override fun status(viewer: Int) = when { hiding -> Msg("choosesTrumps", SeatRef(turn)); trumps == null -> Msg("noTrumpsYet", SeatRef(turn)); else -> Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!)) }
    override fun trickNote(x: Int) = Msg("tensNote", tricks[x], pipsOf(x))
    override fun gain(c: Card) = if (c.rank == 10) 12.0 else 0.0
    override val trickBase get() = 2.0
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "HIDE" -> opt.cards.single().let { c -> hands[seat].count { it.suit == c.suit } * 2.0 - c.rank * 0.1 }
        "ASK" -> if (hands[seat].any { it.suit == hidden!!.suit } && !allies(seat, trick[winningIndex(trick)].first)) 6.0 else -20.0
        "CARD" -> super.value(seat, opt, rng) + if (!closed && trumps == null && trick.isNotEmpty() && opt.cards[0].suit != ledSuit) hands[seat].count { it.suit == opt.cards[0].suit } * 1.0 - opt.cards[0].rank * 0.1 else 0.0
        else -> super.value(seat, opt, rng)
    }
}

/** Ecarté: five cards, exchanges by agreement, King high and Ace below the Jack. */
class EcarteGame(s: GameSetup) : TrickGame(s) {
    private val stock = s.deck.toMutableList()
    private val elder = 1 - dealer
    private var stage = "PROPOSE"
    private var rounds = 0
    /** The Seat that played without letting the other exchange. */
    private var bold = -1

    init {
        dealFrom(stock, 5)
        val up = stock.removeAt(stock.size - 1)
        playedCards += up.id
        trumps = up.suit
        log("trumpTurned", up)
        turn = elder
        if (up.rank == 13) { points[dealer]++; log("marksKing", SeatRef(dealer)) }
        if (won()) over = true
    }

    private fun won() = (0..1).any { s.scores[it] + points[it] >= (target ?: Int.MAX_VALUE) }
    override fun power(c: Card) = if (c.rank == 14) 10 else if (c.rank == 10) 9 else if (c.rank < 10) c.rank - 1 else c.rank
    override val mustTrump get() = true
    override val mustHead get() = true
    override val phase get() = if (stage == "PLAY") GamePhase.PLAYING else GamePhase.PASSING
    private fun swap(cards: List<Card>, button: Boolean) = Opt("DRAW", Msg("exchangeCards", cards.size), cards, button = button)
    private val room get() = if (turn == elder) minOf(5, stock.size - 1) else minOf(5, stock.size)
    override fun selectable(seat: Int) = if (stage == "DRAW") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (stage == "DRAW") (1..room).toSet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "DRAW") (if (cards.size in 1..room && hands[seat].containsAll(cards)) listOf(swap(cards, false)) else emptyList()) else super.match(seat, cards)
    private fun junk(x: Int) = hands[x].filter { it.suit != trumps && it.rank != 13 }.ifEmpty { listOf(hands[x].minBy { power(it) }) }.sortedBy { power(it) }.take(room)

    override fun options(seat: Int): List<Opt> = when (stage) {
        "PROPOSE" -> listOf(Opt("PLAY", Msg("playAsIs"))) + if (stock.size >= 2) listOf(Opt("PROPOSE", Msg("proposeExchange"))) else emptyList()
        "ANSWER" -> listOf(Opt("ACCEPT", Msg("acceptExchange")), Opt("REFUSE", Msg("refuseExchange")))
        "DRAW" -> listOf(swap(junk(seat), true))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PLAY" -> { if (rounds == 0) bold = seat; log("playsOn", SeatRef(seat)); begin() }
            "PROPOSE" -> { log("proposes", SeatRef(seat)); stage = "ANSWER"; turn = dealer }
            "ACCEPT" -> { log("acceptsProposal", SeatRef(seat)); rounds++; stage = "DRAW"; turn = elder }
            "REFUSE" -> { log("refusesProposal", SeatRef(seat)); if (rounds == 0) bold = seat; begin() }
            "DRAW" -> {
                take(seat, opt.cards)
                playedCards += opt.cards.map { it.id }
                repeat(opt.cards.size) { hands[seat] += stock.removeAt(stock.size - 1) }
                log("exchanges", SeatRef(seat), opt.cards.size)
                if (seat == elder) turn = dealer else { stage = "PROPOSE"; turn = elder }
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun begin() {
        stage = "PLAY"
        turn = elder
        val x = hands.indexOfFirst { h -> h.any { it.suit == trumps && it.rank == 13 } }
        if (x >= 0) { points[x]++; log("marksKing", SeatRef(x)); if (won()) over = true }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val w = if (tricks[0] >= 3) 0 else 1
        val k = if (tricks[w] == 5) 2 else if (bold == 1 - w) 2 else 1
        points[w] += k
        log("scoresFor", SeatRef(w), k, Msg(if (tricks[w] == 5) "voleWhy" else if (k == 2) "refusedWhy" else "mostTricksWhy"))
    }

    override fun status(viewer: Int) = if (stage == "PLAY") Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!)) else Msg("exchangeStatus", SeatRef(turn))
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val good = hands[seat].count { it.suit == trumps } + hands[seat].count { it.suit != trumps && it.rank >= 12 } * 0.6
        return when (opt.id) { "PLAY", "REFUSE" -> good - 2.6; "PROPOSE", "ACCEPT" -> 0.0; else -> super.value(seat, opt, rng) }
    }
}

/** Solo Whist: propose and accept for eight tricks, or play Solo, Misère or Abundance alone against three. */
class SoloWhistGame(s: GameSetup) : TrickGame(s) {
    private val turned = s.deck.first()
    private var stage = "BID"
    /** 1 proposal and acceptance, 2 Solo, 3 Misère, 4 Abundance, 5 Abundance in the turned suit, 6 open Misère, 7 declared Abundance. */
    private var bid = 0
    private var man = -1
    private var pal = -1
    private var proposer = -1
    private val passed = BooleanArray(4)
    private val names = listOf("", "proposal", "soloFive", "misere", "abundance", "royalAbundance", "openMisere", "declaredAbundance")

    init { dealAll(s.deck.toMutableList()); log("trumpTurned", turned); turn = nextSeat(dealer) }

    private val dodge get() = bid == 3 || bid == 6
    private val need get() = when (bid) { 1 -> 8; 2 -> 5; 4, 5 -> 9; 7 -> 13; else -> 0 }
    override val phase get() = if (stage == "PLAY") GamePhase.PLAYING else GamePhase.BIDDING

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> buildList {
            add(Opt("PASS", Msg("pass"), strong = true))
            if (seat != proposer) {
                if (bid == 0 && rule("propAndCop", true)) add(Opt("BID:1", Msg("propose")))
                if (bid == 1 && pal < 0) add(Opt("ACCEPT", Msg("acceptProposal")))
            }
            for (k in maxOf(2, bid + 1)..7) if (pal < 0 || k > 1) add(Opt("BID:$k", Msg(names[k])))
        }
        "TRUMP" -> plainSuits.filter { it != turned.suit }.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> { passed[seat] = true; log("passes", SeatRef(seat)); next(seat) }
            "BID" -> { bid = opt.id.substringAfter(':').toInt(); man = seat; if (bid == 1) proposer = seat else { pal = -1; proposer = -1 }; log("bidsGame", SeatRef(seat), Msg(names[bid])); next(seat) }
            "ACCEPT" -> { pal = seat; log("acceptsProposal", SeatRef(seat)); next(seat) }
            "TRUMP" -> { trumps = opt.id.substringAfter(':'); log("makesTrumps", SeatRef(seat), SuitRef(trumps!!)); begin() }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun next(x: Int) {
        val first = nextSeat(dealer)
        val left = (0..3).filter { !passed[it] && it != man && it != pal }
        if (left.isNotEmpty() && bid < 7) { turn = nextSeat(x) { it in left }; return }
        if (bid == 0) { log("allPassed"); over = true; return }
        if (bid == 1 && pal < 0) {
            // Only the eldest hand may turn a proposal nobody took into a Solo.
            if (man == first && !passed[man]) { turn = man; bid = 1; return }
            log("allPassed"); over = true; return
        }
        log("winsAuction", SeatRef(man), Msg(names[bid]))
        turn = man
        when (bid) { 4 -> stage = "TRUMP"; 7 -> begin(); 3, 6 -> begin(); else -> { trumps = turned.suit; begin() } }
    }

    private fun begin() { stage = "PLAY"; turn = if (bid == 7) man else nextSeat(dealer) }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) { if (!dodge || tricks[man] == 0) return }
        over = true
        val got = tricks[man] + if (pal >= 0) tricks[pal] else 0
        val made = if (dodge) got == 0 else got >= need
        // A side pays or receives its stake from each opponent, with overtricks and undertricks on trick games.
        val stake = when (bid) { 1 -> 5; 2 -> 10; 3 -> 20; 4, 5 -> 30; 6 -> 40; else -> 60 }
        val extra = if (dodge || bid == 7) 0 else kotlin.math.abs(got - need) * if (bid == 1) 1 else 2
        val k = (stake + extra) * if (made) 1 else -1
        if (pal >= 0) for (x in 0..3) points[x] = if (x == man || x == pal) k else -k
        else { for (x in 0..3) points[x] = -k; points[man] = 3 * k }
        log(if (made) "makesContract" else "failsContract", SeatRef(man), got, need)
    }

    override val target: Int? get() = null
    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (bid == 6 && r.seat == man && tricksPlayed >= 1) SeatRow(r.seat, r.cards + hands[man], r.note) else r }
    override fun status(viewer: Int) = if (stage == "PLAY") Msg("contractGameStatus", SeatRef(turn), SeatRef(man), Msg(names[bid])) else Msg("auctionStatus", SeatRef(turn), if (bid == 0) Msg("noBidYet") else Msg(names[bid]))
    override fun trickNote(x: Int) = if (x == man) Msg("declarerNote", tricks[x]) else if (x == pal) Msg("friendNote", tricks[x]) else super.trickNote(x)
    override fun appetite(seat: Int) = if (dodge && seat == man) -1.0 else 1.0
    override fun allies(a: Int, b: Int) = a == b || (a == man || a == pal) == (b == man || b == pal)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val own = trickHope(hands[seat], turned.suit)
        val free = plainSuits.filter { it != turned.suit }.maxOf { trickHope(hands[seat], it) + hands[seat].count { c -> c.suit == it } * 0.15 }
        // How exposed the hand is to being given a trick: every suit wants low cards.
        val risk = plainSuits.sumOf { su -> hands[seat].filter { it.suit == su }.map { it.rank }.sorted().mapIndexed { i, r -> (r - 3 - i * 2.4).coerceAtLeast(0.0) }.sum() }
        return when (opt.id) {
            "PASS" -> 0.0
            "ACCEPT" -> own - 3.0
            "BID:1" -> own - 3.6
            "BID:2" -> own - 5.2
            "BID:3" -> 4.0 - risk * 0.8
            "BID:4" -> free - 8.6
            "BID:5" -> own - 8.6
            "BID:6" -> 1.5 - risk * 1.2
            "BID:7" -> if (hands[seat].all { boss(seat, it) }) 50.0 else -50.0
            else -> if (opt.id.startsWith("TRUMP")) trickHope(hands[seat], opt.id.substringAfter(':')) else if (dodge && seat != man) dodgeHunt(seat, opt.cards.single()) else super.value(seat, opt, rng)
        }
    }

    /** Against Misère: stay under the declarer's card. */
    private fun dodgeHunt(x: Int, c: Card): Double = if (trick.isEmpty()) -c.rank.toDouble() else {
        val at = winningIndex(trick)
        val takes = winningIndex(trick + (x to c)) == trick.size
        if (trick[at].first == man) (if (takes) -30.0 else 0.0) + c.rank else if (trick.any { it.first == man }) c.rank.toDouble() else -c.rank * 1.0
    }
}

/** Nap and its relatives: one round of bids for five tricks, the first card led making trumps. */
class NapGame(s: GameSetup, private val kind: Kind) : TrickGame(s) {
    enum class Kind { NAP, PEEP, GARNET }
    private val stock = s.deck.toMutableList()
    private val widow = mutableListOf<Card>()
    private val peeped = BooleanArray(n)
    private var pool = s.carry.toIntOrNull() ?: 0
    private var bid = 0
    private var man = -1
    private var garnet = false
    private var stage = "BID"
    private var spoken = 0
    private val misere = rule("misereBid", true)
    /** Ladder of bids: 2, 3, Misère, 4, Nap, Wellington, Blücher. */
    private val ladder = buildList { add("2"); add("3"); if (misere) add("M"); add("4"); add("5"); if (kind == Kind.NAP && rule("wellington", false)) { add("W"); add("B") } }
    private var level = -1

    init {
        dealFrom(stock, 5)
        if (kind == Kind.PEEP) {
            widow += stock.removeAt(stock.size - 1)
            // Everybody puts one into the pool before the cards are looked at.
            for (x in 0 until n) points[x]--
            pool += n
        }
        if (kind == Kind.GARNET) repeat(5) { widow += stock.removeAt(stock.size - 1) }
        turn = nextSeat(dealer)
    }

    private fun name(l: Int) = when (ladder[l]) { "M" -> Msg("misere"); "5" -> Msg("nap"); "W" -> Msg("wellington"); "B" -> Msg("blucher"); else -> Msg("bidPoints", ladder[l].toInt()) }
    private val need get() = ladder[level].toIntOrNull() ?: if (ladder[level] == "M") 0 else 5
    override val phase get() = when (stage) { "BID" -> GamePhase.BIDDING; "BURY" -> GamePhase.PASSING; else -> GamePhase.PLAYING }
    private val spare get() = hands[turn].size - 5
    private fun bury(cards: List<Card>, button: Boolean) = Opt("BURY", Msg("discardCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "BURY") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "BURY") (if (cards.size == spare && hands[seat].containsAll(cards)) listOf(bury(cards, false)) else emptyList()) else super.match(seat, cards)

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> buildList {
            // The dealer has to open for two when everybody else has passed.
            if (!(level < 0 && spoken == n - 1 && rule("dealerMustBid", false))) add(Opt("PASS", Msg("pass"), strong = true))
            for (l in level + 1 until ladder.size) if (ladder[l] != "B" || level >= 0 && ladder[level] == "W") add(Opt("BID:$l", name(l)))
            if (kind == Kind.PEEP && !peeped[seat]) add(Opt("PEEP", Msg("peepWidow")))
            if (kind == Kind.GARNET && level < ladder.indexOf("5")) add(Opt("GARNET", Msg("sirGarnet")))
        }
        "BURY" -> listOf(bury(best(seat).let { keep -> hands[seat].filter { it !in keep } }, true))
        else -> cardOpts(seat)
    }

    /** The five cards an AI would keep, built around its best suit. */
    private fun best(x: Int): List<Card> {
        val su = plainSuits.maxBy { t -> hands[x].filter { it.suit == t }.sumOf { 5.0 + it.rank * 0.5 } }
        return hands[x].sortedByDescending { (if (it.suit == su) 30 else 0) + it.rank }.take(5)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> { log("passes", SeatRef(seat)); next(seat) }
            "PEEP" -> { peeped[seat] = true; points[seat]--; pool++; log("peeps", SeatRef(seat)) }
            "GARNET" -> { level = ladder.indexOf("5"); man = seat; garnet = true; log("takesGarnet", SeatRef(seat)); next(seat) }
            "BID" -> { level = opt.id.substringAfter(':').toInt(); man = seat; garnet = false; log("bidsGame", SeatRef(seat), name(level)); next(seat) }
            "BURY" -> { take(seat, opt.cards); playedCards += opt.cards.map { it.id }; stage = "PLAY" }
            else -> {
                val c = opt.cards.single()
                // The first card led makes trumps, except at Misère.
                if (tricksPlayed == 0 && trick.isEmpty() && need > 0) { trumps = c.suit; log("makesTrumps", SeatRef(seat), SuitRef(c.suit)) }
                playTo(seat, c)
            }
        }
    }

    private fun next(x: Int) {
        spoken++
        if (spoken < n && level < ladder.size - 1) { turn = nextSeat(x); return }
        if (level < 0) { log("allPassed"); over = true; return }
        turn = man
        log("winsAuction", SeatRef(man), name(level))
        if (kind == Kind.PEEP || garnet) { hands[man] += widow; widow.clear(); stage = "BURY" } else stage = "PLAY"
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val got = tricks[man]
        val lost = if (need == 0) got > 0 else got + hands[man].size < need
        if (!lost && (hands.any { it.isNotEmpty() })) return
        over = true
        // Nap wins ten and loses five; Wellington and Blücher stake more on losing.
        val pay = when (ladder[level]) { "M" -> 3; "5" -> if (lost) 5 else 10; "W" -> 10; "B" -> if (lost) 20 else 10; else -> need } * if (garnet && lost) 2 else 1
        for (x in 0 until n) if (x != man) { points[x] += if (lost) pay else -pay; points[man] += if (lost) -pay else pay }
        log(if (lost) "failsContract" else "makesContract", SeatRef(man), got, need)
        if (kind == Kind.PEEP && need == 5) if (lost) { points[man] -= pool; pool *= 2 } else { points[man] += pool; log("winsPot", SeatRef(man), pool); pool = 0 }
    }

    override fun carryOut() = "$pool"
    override val unit get() = "chips"
    override val target: Int? get() = null
    override fun handView(viewer: Int): List<Card> = super.handView(viewer)
    override fun table(viewer: Int) = if (stage == "BID") widow.mapIndexed { i, c -> if (peeped[viewer]) c else faceDown(90 + i, c) } else super.table(viewer)
    override fun status(viewer: Int) = if (stage == "PLAY") Msg("contractGameStatus", SeatRef(turn), SeatRef(man), name(level)) else if (kind == Kind.PEEP && level < 0) Msg("potStatus", SeatRef(turn), pool) else Msg("auctionStatus", SeatRef(turn), if (level < 0) Msg("noBidYet") else name(level))
    override fun trickNote(x: Int) = if (x == man) Msg("declarerNote", tricks[x]) else super.trickNote(x)
    override fun allies(a: Int, b: Int) = a == b || a != man && b != man
    override fun appetite(seat: Int) = if (man >= 0 && need == 0 && seat == man) -1.0 else 1.0
    private fun hope(h: List<Card>): Double = plainSuits.maxOf { t -> h.sumOf { c -> (if (c.suit == t) 0.45 + (c.rank - 7).coerceAtLeast(0) * 0.08 else ((c.rank - 9).coerceAtLeast(0) * 0.12)) } } - (n - 3) * 0.12
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hope(if (peeped[seat]) (hands[seat] + widow).sortedBy { it.rank }.drop(1) else hands[seat])
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.0
            "PEEP" -> 0.2 + (if (h > 2.2) 0.5 else -0.4)
            "GARNET" -> 1.0 + hands[seat].count { it.rank >= 13 } * 0.6 - 3.0
            "BID" -> { val l = opt.id.substringAfter(':').toInt(); val k = ladder[l].toIntOrNull() ?: if (ladder[l] == "M") return 2.0 - hands[seat].sumOf { (it.rank - 5).coerceAtLeast(0) } * 0.35 else 6; h - k - 0.1 * l + 0.4 }
            "CARD" -> if (tricksPlayed == 0 && trick.isEmpty() && need > 0) opt.cards[0].let { c -> hands[seat].filter { it.suit == c.suit }.sumOf { 5.0 + it.rank * 0.5 } + c.rank * 0.1 } else super.value(seat, opt, rng)
            else -> 0.0
        }
    }
}

/** Spoil Five and Forty-Five: the Five, the Jack and the Ace of Hearts rule trumps, and red low cards beat black ones upside down. */
class IrishFiveGame(s: GameSetup, private val spoil: Boolean) : TrickGame(s) {
    private val stock = s.deck.toMutableList()
    private val up: Card
    private var pot = s.carry.toIntOrNull() ?: 0
    private var stage = "ROB"
    private var robber = -1
    private var jinking = -1
    override val teams = if (!spoil && (n == 4 || n == 6)) (0 until n / 2).let { if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else listOf(listOf(0, 2, 4), listOf(1, 3, 5)) } else null
    private val scoreByTrick = !spoil && rule("fortyFiveScoring", "SIDE") == "TRICK"
    private var bestTrump: Pair<Int, Card>? = null

    init {
        dealFrom(stock, 5)
        up = stock.removeAt(stock.size - 1)
        trumps = up.suit
        log("trumpTurned", up)
        if (spoil) { val fresh = pot == 0; for (x in 0 until n) { points[x] -= 1; pot += 1 }; if (fresh) log("newPool") }
        // An Ace turned up lets the dealer rob; otherwise whoever holds the Ace of trumps may.
        robber = if (up.rank == 14) dealer else hands.indexOfFirst { h -> h.any { it.suit == trumps && it.rank == 14 } }
        if (robber >= 0) turn = robber else lead()
    }

    private fun lead() { stage = "PLAY"; turn = nextSeat(dealer) }
    private fun red(c: Card) = c.suit == "HEARTS" || c.suit == "DIAMONDS"
    private fun aceOfHearts(c: Card) = c.suit == "HEARTS" && c.rank == 14
    override fun suitOf(c: Card) = if (aceOfHearts(c)) trumps!! else c.suit
    override fun power(c: Card): Int = when {
        suitOf(c) == trumps && c.suit == trumps && c.rank == 5 -> 100
        c.suit == trumps && c.rank == 11 -> 99
        aceOfHearts(c) -> 98
        c.suit == trumps && c.rank == 14 -> 97
        c.rank in 11..13 -> 50 + c.rank
        // Highest in red, lowest in black; a plain red Ace is the lowest of its suit.
        red(c) -> if (c.rank == 14) 1 else c.rank
        c.rank == 14 -> 40
        else -> 30 - c.rank
    }
    private fun top3(c: Card) = power(c) in 98..100
    override fun legal(seat: Int): List<Card> {
        val led = ledSuit ?: return hands[seat]
        val h = hands[seat]
        val lead = trick[0].second
        if (led == trumps) {
            val t = h.filter { isTrump(it) }
            // The three best trumps may be held back when a lower trump was led.
            return if (t.all { top3(it) && power(it) > power(lead) }) h else t
        }
        val same = h.filter { suitOf(it) == led }
        return if (same.isEmpty()) h else same + h.filter { isTrump(it) }
    }

    override val phase get() = if (stage == "ROB") GamePhase.PASSING else GamePhase.PLAYING
    override fun options(seat: Int): List<Opt> = when (stage) {
        "ROB" -> hands[seat].map { Opt("ROB:${it.id}", Msg("robWith", up, it), listOf(it), button = false) } + Opt("LEAVE", Msg("leaveTurned", up))
        "JINK" -> listOf(Opt("STOP", Msg("takePot", pot)), Opt("JINK", Msg("jink")))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "ROB" -> { take(seat, opt.cards); playedCards += opt.cards[0].id; hands[seat] += up; log("robs", SeatRef(seat), up); lead() }
            "LEAVE" -> { playedCards += up.id; lead() }
            "STOP" -> wins(seat, false)
            "JINK" -> { jinking = seat; stage = "PLAY"; log("jinks", SeatRef(seat)) }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun wins(x: Int, all: Boolean) {
        points[x] += pot
        if (all) for (y in 0 until n) if (y != x) { points[y]--; points[x]++ }
        log("winsPot", SeatRef(x), pot)
        pot = 0
        over = true
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        for ((x, c) in cards) if (isTrump(c) && (bestTrump == null || power(c) > power(bestTrump!!.second))) bestTrump = x to c
        if (spoil) {
            if (jinking >= 0) { if (winner != jinking) { log("jinkFails", SeatRef(jinking)); over = true } else if (tricks[winner] == 5) wins(winner, true); return }
            if (tricks[winner] == 3) { if (tricksPlayed == 3 && hands.any { it.isNotEmpty() } && rule("jinkAllowed", true)) stage = "JINK" else wins(winner, false); return }
            if (hands.all { it.isEmpty() } || tricks.none { it + hands[0].size >= 3 }) { log("isSpoiled", pot); over = true }
            return
        }
        val side = { x: Int -> teams?.first { x in it } ?: listOf(x) }
        if (scoreByTrick) {
            for (x in side(winner)) points[x] += 5
            if ((target ?: Int.MAX_VALUE) <= s.scores[winner] + points[winner]) { over = true; return }
        }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        if (scoreByTrick) bestTrump?.let { (x, c) -> for (y in side(x)) points[y] += 5; log("bestTrumpScores", SeatRef(x), c) }
        else (0 until n).firstOrNull { x -> side(x).sumOf { tricks[it] } >= 3 }?.let { x -> val k = if (side(x).sumOf { tricks[it] } == 5) 10 else 5; for (y in side(x)) points[y] = k; log("winsHand", side(x).map { SeatRef(it) }) }
    }

    override fun table(viewer: Int) = if (stage == "ROB") listOf(up) else super.table(viewer)
    override fun carryOut() = "$pot"
    override val unit get() = if (spoil) "chips" else "pts"
    override val target: Int? get() = if (spoil) null else super.target
    override fun status(viewer: Int) = if (stage == "ROB") Msg("decideStatus", SeatRef(turn)) else if (spoil) Msg("potStatus", SeatRef(turn), pot) else Msg("trumpStatus", SeatRef(turn), SuitRef(trumps!!))
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "ROB" -> 5.0 - power(opt.cards[0]) * 0.05 - if (isTrump(opt.cards[0])) 20.0 else 0.0
        "LEAVE" -> 0.0
        "STOP" -> 1.0
        "JINK" -> if (hands[seat].all { isTrump(it) && boss(seat, it) }) 3.0 else 0.0
        else -> rate(seat, opt.cards.single()).let { v -> opt.cards[0].let { c -> if (trick.isEmpty()) v else v - (if (isTrump(c) && winningIndex(trick + (seat to c)) != trick.size) 4 else 0) } }
    }
}

/** Spar: no trumps, five cards, and only the last trick counts; winning it with a Six or Seven counts more. */
class SparGame(s: GameSetup) : TrickGame(s) {
    private var dry: Pair<Int, Card>? = null
    private var last = dealer
    /** The unbroken run of tricks won by one Player with Sixes and Sevens. */
    private var run = 0
    private var runner = -1

    init { dealFrom(s.deck.without { it.suit == "SPADES" && it.rank == 14 }, 5); turn = s.carry.toIntOrNull()?.takeIf { it < n } ?: nextSeat(dealer) }

    private fun low(c: Card) = when (c.rank) { 6 -> 3; 7 -> 2; else -> 0 }
    override fun legal(seat: Int): List<Card> {
        val own = super.legal(seat)
        val d = dry?.takeIf { it.first == seat }?.second ?: return own
        return own.filter { it != d }.ifEmpty { own }
    }
    override fun options(seat: Int): List<Opt> = cardOpts(seat) + if (dry == null && rule("dryCards", true) && trick.isEmpty() && hands[seat].size in 2..4) hands[seat].filter { low(it) > 0 }.map { Opt("DRY:${it.id}", Msg("declareDry", it)) } else emptyList()
    override fun apply(seat: Int, opt: Opt) {
        if (opt.id.startsWith("DRY")) { dry = seat to hands[seat].first { "${it.id}" == opt.id.substringAfter(':') }; log("goesDry", SeatRef(seat), dry!!.second); return }
        playTo(seat, opt.cards.single())
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        last = winner
        val c = cards.first { it.first == winner }.second
        if (runner != winner || low(c) == 0) run = 0
        runner = winner
        run += low(c)
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val k = maxOf(1, run) * if (dry?.first == winner && dry?.second == c) 2 else 1
        points[winner] = k
        log("lastTrickWins", SeatRef(winner), c, k)
    }

    override fun carryOut() = "$last"
    override fun rows(viewer: Int) = super.rows(viewer).map { r -> if (dry?.first == r.seat && dry!!.second in hands[r.seat]) SeatRow(r.seat, r.cards + dry!!.second, Msg("dryNote")) else r }
    override fun trickNote(x: Int) = if (x == last && tricksPlayed > 0) Msg("holdsLead") else null
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val left = hands[seat].size
        if (opt.id.startsWith("DRY")) return hands[seat].first { "${it.id}" == opt.id.substringAfter(':') }.let { d -> if (left == 2 && boss(seat, hands[seat].first { it != d }) && s.deck.count { it.suit == d.suit && it.id !in playedCards } <= 3) 9.0 else -9.0 }
        val c = opt.cards.single()
        val takes = trick.isEmpty() || winningIndex(trick + (seat to c)) == trick.size
        // Early tricks are only a chance to save winners for the end.
        val want = if (left <= 3) 6.0 else 0.8
        return if (takes) want + (if (boss(seat, c)) 2.0 else 0.0) - (if (left > 3) c.rank * 0.3 else 0.0) else -c.rank * 0.3 + (if (low(c) > 0) 0.4 else 0.0)
    }
}

private fun oldKeys() = setOf("trumpMode", "mustFollowSuit", "mustOvertrump", "mustTrumpWhenVoid", "mustBreakTrump", "aceTenPointOrder", "bowersEnabled", "cardsPerSeat", "scoringMode", "shootTheMoonMode", "screwTheDealer", "robTheTrump", "peepWidowSize", "extraHandSize", "fixedTrumpSuit", "jokerJokerDeuceDeuce")
internal val staleTrickKeys = oldKeys()

internal val plainTrickGames: Map<String, GameSpec> = mapOf(
    "whist" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(5, 5, 7, 9, 0), GameRules.flag("honours", false, "Honours", "A side dealt three or four of the Ace, King, Queen and Jack of trumps scores 2 or 4 points."))) { WhistGame(it) },
    "german-whist" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(0, 0, 5, 10))) { GermanWhistGame(it) },
    "knockout-whist" to GameSpec(drops = staleTrickKeys, houseRules = listOf(
        GameRules.pick("startingHand", 7, listOf(5, 6, 7), "Starting Hand", "Cards dealt in the first Deal."),
        GameRules.flag("dogsLifeEnabled", true, "Dog's Life", "The first Players knocked out play on with a single card."))) { KnockoutWhistGame(it) },
    "sergeant-major-358" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(0, 0, 10, 20), GameRules.flag("twelveWins", true, "Twelve Tricks Win", "Twelve tricks in one Deal win the Match at once."))) { QuotaGame(it, false) },
    "teen-do-paanch" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(0, 0, 5, 10))) { QuotaGame(it, true) },
    "hokm" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(7, 5, 7, 0))) { HokmGame(it) },
    "omi-sri-lanka" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(10, 5, 10, 0))) { OmiGame(it) },
    "mendikot" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(5, 3, 5, 7, 0), GameRules.pick("trumpChoice", "CUT", listOf("CUT", "CLOSED"), "Trump Choice", "Cut: the first card thrown on another suit makes trumps. Closed: a Player hides a trump card before play and others may ask for it."))) { MendikotGame(it) },
    "ecarte" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(5, 5, 10))) { EcarteGame(it) },
    "whist-solo" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("propAndCop", true, "Proposal and Acceptance", "Two Players may join up to win eight tricks. Off: every call is played alone."))) { SoloWhistGame(it) },
    "napoleon-nap" to GameSpec(drops = staleTrickKeys, houseRules = listOf(
        GameRules.flag("misereBid", true, "Misère Bid", "A Player may bid to win no trick at all, ranked between three and four."),
        GameRules.flag("wellington", false, "Wellington and Blücher", "Nap can be outbid by staking double, then double again."),
        GameRules.flag("dealerMustBid", false, "Dealer Must Bid", "When everybody passes, the dealer has to bid."))) { NapGame(it, NapGame.Kind.NAP) },
    "peep-nap" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("misereBid", false, "Misère Bid", "A Player may bid to win no trick at all, ranked between three and four."))) { NapGame(it, NapGame.Kind.PEEP) },
    "sir-garnet" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("misereBid", false, "Misère Bid", "A Player may bid to win no trick at all, ranked between three and four."))) { NapGame(it, NapGame.Kind.GARNET) },
    "spoil-five" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.flag("jinkAllowed", true, "Jinking", "After winning the first three tricks a Player may go on for all five, winning extra or losing the pot. Off: three tricks take the pot at once."))) { IrishFiveGame(it, true) },
    "forty-five" to GameSpec(drops = staleTrickKeys, houseRules = listOf(GameRules.target(45, 25, 45, 110), GameRules.pick("fortyFiveScoring", "SIDE", listOf("SIDE", "TRICK"), "Scoring", "Trick: 5 points a trick and 5 for the best trump. Side: 5 points for three or four tricks, 10 for all five."))) { IrishFiveGame(it, false) },
    "konkian-ghana-spar" to GameSpec(deck = { _, _ -> "stripped-36" }, drops = staleTrickKeys, houseRules = listOf(GameRules.target(10, 5, 10, 15), GameRules.flag("dryCards", true, "Dry Cards", "Showing a Six or Seven early and winning the last trick with it doubles its points."))) { SparGame(it) }
)
