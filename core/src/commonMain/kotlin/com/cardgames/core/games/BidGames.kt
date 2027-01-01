package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

private val frenchSuits = listOf("SPADES", "CLUBS", "DIAMONDS", "HEARTS")

/** Mighty: five Players, a point contract, three buried cards and a Friend named by a card nobody admits to holding. */
class MightyGame(s: GameSetup) : TrickGame(s) {
    private val kitty = s.deck.toMutableList().let { d -> dealFrom(d, 10); d }
    private val floor = rule("minimumBid", 13)
    private var stage = "BID"
    private var bid = 0
    private var bidSuit = "NONE"
    private var declarer = -1
    private val passed = BooleanArray(5)
    /** The called card as suit and rank; "FIRST" for the winner of the first trick, "NONE" when alone. */
    private var call = ""
    private var friend = -1
    private var known = false
    private val buried = mutableListOf<Card>()
    /** Suit named for a Joker lead, and whether the Joker was called out. */
    private var jokerSuit: String? = null
    private var ripped = false
    /** After the first Deal the last declarer starts the bidding. */
    private val opener = s.carry.toIntOrNull() ?: dealer

    init { turn = opener }

    private fun joker(c: Card) = c.suit == "JOKER"
    private fun mighty(c: Card) = c.rank == 14 && c.suit == if (trumps == "SPADES") "DIAMONDS" else "SPADES"
    private fun ripper(c: Card) = c.rank == 3 && c.suit == if (trumps == "CLUBS") "SPADES" else "CLUBS"
    override fun pip(c: Card) = if (!joker(c) && c.rank >= 10) 1 else 0
    private fun code(c: Card) = "${c.suit}-${c.rank}"
    override val ledSuit: String? get() = trick.firstOrNull()?.second?.let { c -> if (!joker(c)) c.suit else jokerSuit ?: trick.getOrNull(1)?.second?.suit?.takeIf { it != "JOKER" } }

    private val edge get() = tricksPlayed == 0 || tricksPlayed == 9
    /** The Joker is worthless in the first and last trick, and once called out. */
    private fun jokerRules() = !edge && !ripped

    override fun winningIndex(cards: List<Pair<Int, Card>>): Int {
        cards.indexOfFirst { mighty(it.second) }.takeIf { it >= 0 }?.let { return it }
        val j = cards.indexOfFirst { joker(it.second) }
        if (j >= 0 && jokerRules()) return j
        val led = if (joker(cards[0].second)) jokerSuit ?: cards.getOrNull(1)?.second?.suit else cards[0].second.suit
        val pool = cards.indices.filter { !joker(cards[it].second) }.ifEmpty { return 0 }
        val t = pool.filter { cards[it].second.suit == trumps }
        return (t.ifEmpty { pool.filter { cards[it].second.suit == led } }.ifEmpty { pool }).maxBy { cards[it].second.rank }
    }

    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        if (trick.isEmpty()) {
            // The declarer may not open with a trump.
            return if (tricksPlayed == 0 && seat == declarer) h.filter { it.suit != trumps || mighty(it) }.ifEmpty { h } else h
        }
        if (ripped && h.any { joker(it) }) return h.filter { joker(it) || mighty(it) }
        val led = ledSuit ?: return h
        val same = h.filter { it.suit == led && !joker(it) }
        return if (same.isEmpty()) h else same + h.filter { (mighty(it) || joker(it)) && it !in same }
    }

    override val phase get() = when (stage) { "BID", "RAISE" -> GamePhase.BIDDING; "BURY", "FRIEND" -> GamePhase.PASSING; else -> GamePhase.PLAYING }
    private fun bury(cards: List<Card>, button: Boolean) = Opt("BURY", Msg("buryCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "BURY") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "BURY") (if (cards.size == 3 && hands[seat].containsAll(cards)) listOf(bury(cards, false)) else emptyList()) else super.match(seat, cards)
    private fun suitMsg(su: String) = if (su == "NONE") Msg("noTrump") else SuitRef(su)

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> buildList {
            add(Opt("PASS", Msg("pass"), strong = true))
            for (su in frenchSuits + "NONE") {
                // For the same number, no trump outbids a suit.
                val least = if (bid == 0) floor else if (su == "NONE" && bidSuit != "NONE") bid else bid + 1
                for (k in listOf(least, least + 1, best(seat, su).toInt()).filter { it in least..20 }.distinct()) add(Opt("BID:$k:$su", Msg("bidPointsSuit", k, suitMsg(su))))
            }
        }
        // Changing trumps after seeing the kitty costs two more points.
        "RAISE" -> listOf(Opt("CALL:$bid:$bidSuit", Msg("bidPointsSuit", bid, suitMsg(bidSuit)), strong = true)) + (if (bid < 20) listOf(Opt("CALL:${bid + 1}:$bidSuit", Msg("bidPointsSuit", bid + 1, suitMsg(bidSuit)))) else emptyList()) +
            (frenchSuits + "NONE").filter { it != bidSuit && bid + 2 <= 20 }.map { Opt("CALL:${bid + 2}:$it", Msg("bidPointsSuit", bid + 2, suitMsg(it))) }
        "BURY" -> listOf(bury(hands[seat].sortedBy { worth(it) - hands[seat].count { c -> c.suit == it.suit } * 0.5 }.take(3).let { w -> w.ifEmpty { hands[seat].take(3) } }, true))
        "FRIEND" -> buildList {
            val out = s.deck.filter { it !in hands[seat] && it !in buried }
            out.filter { mighty(it) || joker(it) || it.rank >= 12 }.sortedByDescending { worth(it) }.forEach { add(Opt("FRIEND:${code(it)}", Msg("friendIs", it))) }
            add(Opt("FRIEND:FIRST", Msg("friendFirstTrick")))
            add(Opt("FRIEND:NONE", Msg("noFriend")))
        }
        else -> legal(seat).flatMap { c ->
            when {
                trick.isEmpty() && joker(c) && !edge -> frenchSuits.map { Opt("JOKER:$it", Msg("jokerAsks", SuitRef(it)), listOf(c), button = false) }
                trick.isEmpty() && ripper(c) && tricksPlayed > 0 -> listOf(Opt("RIP", Msg("callJoker", c), listOf(c), button = false), cardOpt(c))
                else -> listOf(cardOpt(c))
            }
        }
    }

    private fun worth(c: Card): Double = when { mighty(c) -> 30.0; joker(c) -> 25.0; c.suit == trumps -> 10.0 + c.rank; c.rank >= 13 -> 6.0 + c.rank * 0.2; else -> c.rank * 0.2 }
    /** What the hand should bring home with a Friend in suit [su]. */
    private fun best(x: Int, su: String): Double {
        val h = hands[x]
        val t = h.filter { it.suit == su }
        val top = if (su == "SPADES") "DIAMONDS" else "SPADES"
        return 7.6 + (if (h.any { it.rank == 14 && it.suit == top }) 1.6 else 0.0) + (if (h.any { joker(it) }) 1.3 else 0.0) + t.size * 0.75 + t.count { it.rank >= 12 } * 0.6 +
            h.count { it.suit != su && it.rank == 14 } * 0.8 + h.count { it.suit != su && it.rank == 13 } * 0.4
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "PASS" -> { passed[seat] = true; log("passes", SeatRef(seat)); bidding(seat) }
            "BID" -> { bid = p[1].toInt(); bidSuit = p[2]; declarer = seat; log("bidsPointsSuit", SeatRef(seat), bid, suitMsg(bidSuit)); bidding(seat) }
            "BURY" -> { take(seat, opt.cards); buried += opt.cards; stage = "RAISE" }
            "CALL" -> { bid = p[1].toInt(); bidSuit = p[2]; trumps = bidSuit.takeIf { it != "NONE" }; log("contractIsSuit", SeatRef(seat), bid, suitMsg(bidSuit)); stage = "FRIEND" }
            "FRIEND" -> {
                call = p[1]
                if (call == "NONE") { known = true; log("playsAlone", SeatRef(seat)) }
                else if (call == "FIRST") log("callsFirst", SeatRef(seat))
                else { friend = hands.indexOfFirst { h -> h.any { code(it) == call } }; log("callsFriend", SeatRef(seat), s.deck.first { code(it) == call }) }
                stage = "PLAY"
            }
            else -> {
                val c = opt.cards.single()
                if (trick.isEmpty()) { jokerSuit = p.getOrNull(1)?.takeIf { p[0] == "JOKER" }; ripped = p[0] == "RIP" }
                if (jokerSuit != null && p[0] == "JOKER") log("jokerAsksFor", SeatRef(seat), SuitRef(jokerSuit!!))
                if (ripped && p[0] == "RIP") log("jokerCalled", SeatRef(seat))
                if (code(c) == call && !known) { known = true; log("isFriend", SeatRef(seat)) }
                playTo(seat, c)
            }
        }
    }

    private fun bidding(x: Int) {
        val left = (0 until 5).filter { !passed[it] }
        when {
            left.isEmpty() -> { log("allPassed"); over = true }
            left.size == 1 && declarer == left[0] -> {
                log("winsBid", SeatRef(declarer), bid)
                trumps = bidSuit.takeIf { it != "NONE" }
                hands[declarer] += kitty
                stage = "BURY"
                turn = declarer
            }
            else -> turn = nextSeat(x) { !passed[it] }
        }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        jokerSuit = null
        ripped = false
        if (tricksPlayed == 1 && call == "FIRST") { known = true; if (winner != declarer) friend = winner; log("isFriend", SeatRef(winner)) }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val side = setOf(declarer, friend) - (-1)
        val got = side.sumOf { pipsOf(it) } + buried.sumOf { pip(it) }
        val made = got >= bid
        var k = if (made) 2 * (bid - floor) + (got - bid) else bid - got
        // A clean sweep, a rout, no trump and going alone each double.
        if (got == 20) k *= 2
        if (20 - got >= 11) k *= 2
        if (trumps == null) k *= 2
        if (call == "NONE") k *= 2
        k = maxOf(1, k) * if (made) 1 else -1
        for (x in 0 until 5) if (x !in side) { points[x] -= k; points[declarer] += k }
        if (side.size == 2) { points[declarer] -= k; points[friend] += k }
        log(if (made) "makesContract" else "failsContract", SeatRef(declarer), got, bid)
    }

    override fun carryOut() = if (declarer >= 0) "$declarer" else s.carry
    override val target: Int? get() = null
    override fun status(viewer: Int) = when (stage) { "BID" -> Msg("biddingStatus", SeatRef(turn), bid); "PLAY" -> Msg("contractPointsStatus", SeatRef(turn), SeatRef(declarer), bid); "FRIEND", "RAISE" -> Msg("decideStatus", SeatRef(turn)); else -> Msg("exchangeStatus", SeatRef(turn)) }
    override fun trickNote(x: Int) = if (x == declarer) Msg("declarerNote", pipsOf(x)) else if (known && x == friend) Msg("friendNote", pipsOf(x)) else Msg("pointsNote", pipsOf(x))
    /** Players only act on a Friend they know about, except the Friend. */
    override fun allies(a: Int, b: Int): Boolean {
        val mine = a == declarer || a == friend
        val theirs = b == declarer || b == friend && (known || a == friend)
        return a == b || mine == theirs
    }

    override fun gain(c: Card) = pip(c) * 2.5
    override val trickBase get() = 1.5
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        return when (p[0]) {
            "PASS" -> 0.0
            "BID" -> best(seat, p[2]).let { b -> if (p[1].toInt() <= b) 1.0 + b - 12 - p[1].toInt() * 0.05 else p[1].toInt().let { k -> (b - k) * 1.0 } }
            "CALL" -> if (p[2] == bidSuit && p[1].toInt() == bid) 1.0 else best(seat, p[2]) - p[1].toInt() - 1
            "FRIEND" -> if (p[1] == "NONE") -5.0 else if (p[1] == "FIRST") -3.0 else s.deck.first { code(it) == p[1] }.let { c -> worth(c) + if (c.rank == 14 && hands[seat].any { it.suit == c.suit }) 1 else 0 }
            "JOKER" -> 2.0 + hands[seat].count { it.suit == p[1] } * 0.3
            "RIP" -> if (hands[seat].any { joker(it) }) -3.0 else 1.5
            "CARD" -> opt.cards.single().let { c -> if (mighty(c) || joker(c)) (if (trick.isEmpty()) -3.0 else rate(seat, c) - (if (trick.sumOf { pip(it.second) } < 2) 5 else 0) - (if (joker(c) && !jokerRules()) 6 else 0)) else rate(seat, c) }
            else -> 0.0
        }
    }
}

/** Ombre: one Player against two, three Matadors on top, and a pool to win or to double. */
class OmbreGame(s: GameSetup) : TrickGame(s) {
    private val stock = s.deck.toMutableList()
    private var pool = s.carry.toIntOrNull() ?: 0
    private var stage = "BID"
    /** 1 an ordinary game, 2 vuelta, 3 solo. */
    private var level = 0
    private var man = -1
    private val passed = BooleanArray(3)
    private var exchanged = 0
    private var firstFive = false

    init {
        for (x in 0..2) points[x] -= 2
        pool += 6
        dealFrom(stock, 9)
        turn = nextSeat(dealer)
    }

    private fun red(su: String) = su == "COINS" || su == "CUPS"
    private fun ace(c: Card) = c.rank == 1
    private fun spadille(c: Card) = ace(c) && c.suit == "SWORDS"
    private fun basto(c: Card) = ace(c) && c.suit == "BATONS"
    private fun manille(c: Card, t: String?) = c.suit == t && c.rank == if (red(c.suit)) 7 else 2
    private fun matador(c: Card) = spadille(c) || basto(c) || manille(c, trumps)
    override fun suitOf(c: Card) = if (trumps != null && (spadille(c) || basto(c))) trumps!! else c.suit
    private fun strength(c: Card, t: String?): Int = when {
        spadille(c) -> 100
        manille(c, t) -> 99
        basto(c) -> 98
        // Red suits rank their low cards upside down, and a red Ace of trumps stands above the King.
        c.rank >= 8 -> 70 + c.rank
        ace(c) -> if (c.suit == t) 97 else 60
        red(c.suit) -> 50 - c.rank
        else -> 30 + c.rank
    }
    override fun power(c: Card) = strength(c, trumps)

    /** Matadors need not follow a lower trump lead. */
    override fun legal(seat: Int): List<Card> {
        val led = ledSuit ?: return hands[seat]
        val same = hands[seat].filter { suitOf(it) == led }
        if (same.isEmpty()) return hands[seat]
        if (led == trumps && same.all { matador(it) && power(it) > power(trick[0].second) }) return hands[seat]
        return same
    }

    override val phase get() = when (stage) { "BID", "TRUMP" -> GamePhase.BIDDING; "DRAW" -> GamePhase.PASSING; else -> GamePhase.PLAYING }
    private val suits = listOf("COINS", "CUPS", "SWORDS", "BATONS")
    private fun swap(cards: List<Card>, button: Boolean) = Opt("DRAW", if (cards.isEmpty()) Msg("standPat") else Msg("exchangeCards", cards.size), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "DRAW") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (stage == "DRAW") (1..minOf(stock.size, hands[seat].size)).toSet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "DRAW") (if (cards.size <= stock.size && hands[seat].containsAll(cards)) listOf(swap(cards, false)) else emptyList()) else super.match(seat, cards)
    private fun junk(x: Int) = hands[x].filter { !(suitOf(it) == trumps) && it.rank != 10 }.sortedBy { power(it) }.take(minOf(stock.size, if (x == man) 9 else maxOf(5, stock.size / 2)))

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> listOf(Opt("PASS", Msg("pass"), strong = true)) + (level + 1..3).map { Opt("BID:$it", Msg("ombreBid$it")) }
        "TRUMP" -> suits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        "DRAW" -> listOf(swap(junk(seat), true)) + if (junk(seat).isEmpty()) emptyList() else listOf(swap(emptyList(), true))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (opt.id.substringBefore(':')) {
            "PASS" -> { passed[seat] = true; log("passes", SeatRef(seat)); bidding(seat) }
            "BID" -> { level = arg.toInt(); man = seat; log("bidsGame", SeatRef(seat), Msg("ombreBid$level")); bidding(seat) }
            "TRUMP" -> { trumps = arg; log("makesTrumps", SeatRef(seat), SuitRef(arg)); afterTrumps() }
            "DRAW" -> {
                take(seat, opt.cards)
                repeat(opt.cards.size) { hands[seat] += stock.removeAt(stock.size - 1) }
                log("exchanges", SeatRef(seat), opt.cards.size)
                if (++exchanged == 3) lead() else turn = nextSeat(seat)
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun bidding(x: Int) {
        val left = (0..2).filter { !passed[it] }
        if (left.isEmpty()) {
            // Nobody wants it: the holder of Spadille has to play, if anyone was dealt it.
            val x0 = (0..2).firstOrNull { h -> hands[h].any { spadille(it) } }
            if (x0 == null || !rule("forcedSpadille", true)) { log("allPassed"); over = true; return }
            log("forcedSpadille", SeatRef(x0))
            man = x0
            level = 1
            turn = x0
            stage = "TRUMP"
            return
        }
        if (left.size > 1 || man < 0) { if (level == 3) return start(); turn = nextSeat(x) { !passed[it] }; return }
        start()
    }

    private fun start() {
        turn = man
        log("winsAuction", SeatRef(man), Msg("ombreBid$level"))
        if (level == 2) {
            // Vuelta: the top card of the stock makes trumps, and goes to the bidder.
            val c = stock.last()
            trumps = c.suit
            log("vueltaTrumps", c)
            afterTrumps()
        } else stage = "TRUMP"
    }

    private fun afterTrumps() { if (level == 3) lead() else { stage = "DRAW"; turn = man } }
    private fun lead() { stage = "PLAY"; turn = nextSeat(dealer) }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (tricksPlayed == 5 && tricks[man] == 5) firstFive = true
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val foes = (0..2).filter { it != man }
        val top = foes.maxOf { tricks[it] }
        if (tricks[man] > top) {
            points[man] += pool
            val estuche = (s.deck.filter { matador(it) }).all { m -> initialHeld(m) }
            val extra = (if (level == 2) 1 else if (level == 3) 2 else 0) + (if (firstFive) 1 else 0) + (if (tricks[man] == 9) 8 else 0) + (if (estuche) 1 else 0)
            for (x in foes) { points[x] -= extra; points[man] += extra }
            log("ombreWins", SeatRef(man), pool, extra)
            pool = 0
        } else if (tricks[man] < top) {
            val x = foes.maxBy { tricks[it] }
            points[x] += pool
            points[man] -= pool
            // The pool goes to the defender and the loser fills it again.
            log("codille", SeatRef(x), SeatRef(man), pool)
        } else {
            points[man] -= pool
            log("puesta", SeatRef(man), pool)
            pool *= 2
        }
    }

    private val held = HashSet<Int>()
    private fun initialHeld(c: Card) = c.id in held
    override fun playerCardPlayed(seat: Int, c: Card) { if (seat == man) held += c.id }

    override fun carryOut() = "$pool"
    override val unit get() = "chips"
    override val target: Int? get() = null
    override fun status(viewer: Int) = when (stage) {
        "BID" -> Msg("bidStatus", SeatRef(turn))
        "TRUMP" -> Msg("choosesTrumps", SeatRef(turn))
        "DRAW" -> Msg("exchangeStatus", SeatRef(turn))
        else -> Msg("ombreStatus", SeatRef(turn), SeatRef(man), pool)
    }
    override fun allies(a: Int, b: Int) = a == b || a != man && b != man
    private fun hope(x: Int, t: String, solo: Boolean): Double {
        val own = hands[x].filter { it.suit == t || spadille(it) || basto(it) }
        return own.sumOf { c -> val p = strength(c, t); if (p >= 97) 1.0 else if (p >= 78) 0.7 else 0.42 } + hands[x].count { it.rank == 10 && it.suit != t } * 0.7 + if (solo) 0.0 else (9 - own.size) * 0.16
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val arg = opt.id.substringAfter(':', "")
        return when (opt.id.substringBefore(':')) {
            "BID" -> when (arg) { "1" -> suits.maxOf { hope(seat, it, false) } - 4.0; "3" -> (suits.maxOf { hope(seat, it, true) } - 4.8) * 2; else -> suits.sumOf { hope(seat, it, false) } / 4 - 4.3 }
            "TRUMP" -> hope(seat, arg, level == 3)
            "DRAW" -> opt.cards.size * 0.1
            else -> super.value(seat, opt, rng)
        }
    }
}

/**
 * Preferans, Sochi scoring: bid six to ten tricks or misère, take the two-card talon, and let the defenders whist or pass.
 * The Match score is what the pool, the mountain and the whists come to, ten whists to a point.
 */
class PreferansGame(s: GameSetup) : TrickGame(s) {
    private val idle = if (n == 4) dealer else -1
    private val active = (1..n).map { (dealer + it) % n }.filter { it != idle }
    private val talon = mutableListOf<Card>()
    private val poolSize = rule("poolSize", 10)
    private val pools = s.carry.split("|")[0].split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == n }?.toIntArray() ?: IntArray(n)
    private val passRounds = s.carry.split("|").getOrNull(1)?.toIntOrNull() ?: 0
    private var nextPassRounds = 0
    private var stage = "BID"
    /** Contracts in order: six spades (0) up to ten no trump (24); misère sits between eight no trump and nine spades. */
    private var bid = -1
    private var declarer = -1
    private var misere = false
    private val passed = BooleanArray(n)
    private var contract = -1
    private var allPass = false
    private val answers = LinkedHashMap<Int, String>()
    private val suitsUp = listOf("SPADES", "CLUBS", "DIAMONDS", "HEARTS", "NONE")
    private var ghost: Card? = null

    init {
        val d = s.deck.toMutableList()
        repeat(10) { for (x in active) hands[x] += d.removeAt(d.size - 1) }
        talon += d
        turn = active[0]
    }

    override fun plays(seat: Int) = seat != idle
    override val mustTrump get() = true
    override val ledSuit: String? get() = ghost?.suit ?: trick.firstOrNull()?.second?.suit
    override fun legal(seat: Int): List<Card> {
        if (trick.isNotEmpty()) return super.legal(seat)
        return hands[seat].filter { it.suit == ghost?.suit }.ifEmpty { hands[seat] }
    }
    override fun winningIndex(cards: List<Pair<Int, Card>>): Int {
        val g = ghost ?: return super.winningIndex(cards)
        return cards.indices.filter { cards[it].second.suit == g.suit }.maxByOrNull { cards[it].second.rank } ?: 0
    }
    private fun levelOf(c: Int) = c / 5 + 6
    private fun worthOf(c: Int) = (levelOf(c) - 5) * 2
    private fun name(c: Int) = if (c == MISERE) Msg("misere") else Msg("bidTricks", levelOf(c), suitsUp[c % 5].let { if (it == "NONE") Msg("noTrump") else SuitRef(it) })
    /** Misère as a bid outranks eight no trump and loses to nine spades. */
    private fun rankOf(c: Int) = if (c == MISERE) 29 else c * 2
    private val need get() = when (levelOf(contract)) { 6 -> 4; 7 -> 2; else -> 1 }
    private val foes get() = active.filter { it != declarer }.sortedBy { (it - declarer + n) % n }

    override val phase get() = when (stage) { "BID", "CONTRACT", "WHIST" -> GamePhase.BIDDING; "BURY" -> GamePhase.PASSING; else -> GamePhase.PLAYING }
    private fun bury(cards: List<Card>, button: Boolean) = Opt("BURY", Msg("buryCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "BURY") hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage == "BURY") (if (cards.size == 2 && hands[seat].containsAll(cards)) listOf(bury(cards, false)) else emptyList()) else super.match(seat, cards)
    private val spoke = mutableSetOf<Int>()

    override fun options(seat: Int): List<Opt> = when (stage) {
        "BID" -> buildList {
            add(Opt("PASS", Msg("pass"), strong = true))
            if (declarer == seat && misere) return@buildList
            // The eldest hand may hold the level; everybody else has to go over it.
            val first = seat == active.first { !passed[it] }
            val ups = (0..24).filter { if (bid < 0) true else if (first && !misere) rankOf(it) >= rankOf(bid) else rankOf(it) > rankOf(bid) }
            val next = ups.firstOrNull()
            val mine = best(seat)
            for (c in listOfNotNull(next, ups.firstOrNull { it % 5 == mine.first }, ups.firstOrNull { it == mine.first + (mine.second.toInt() - 6).coerceIn(0, 4) * 5 }).distinct()) add(Opt("BID:$c", name(c)))
            // Misère has to be a Player's first and only bid.
            if (seat !in spoke && (bid < 0 || rankOf(MISERE) > rankOf(bid))) add(Opt("BID:$MISERE", name(MISERE)))
        }
        "BURY" -> listOf(bury(throwAway(seat), true))
        "CONTRACT" -> (0..24).filter { it >= bid }.map { Opt("CALL:$it", name(it), strong = it == bid) }
        "WHIST" -> buildList {
            add(Opt("WHIST", Msg("whist"), strong = true))
            if (!(contract == 0 && rule("stalingrad", true))) {
                add(Opt("PASS", Msg("pass")))
                if (answers.size == 1 && answers.values.first() == "PASS" && levelOf(contract) <= 7) add(Opt("HALF", Msg("halfWhist")))
            }
        }
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (stage) {
            "BID" -> {
                if (opt.id == "PASS") { passed[seat] = true; log("passes", SeatRef(seat)) } else { bid = arg.toInt(); misere = bid == MISERE; declarer = seat; spoke += seat; log("bidsGame", SeatRef(seat), name(bid)) }
                val left = active.filter { !passed[it] }
                if (left.isEmpty()) return raspasy()
                if (left.size == 1 && left[0] == declarer) {
                    log("showsTalon", talon.toList())
                    hands[declarer] += talon
                    turn = declarer
                    stage = "BURY"
                } else turn = nextSeat(seat) { it != idle && !passed[it] }
            }
            "BURY" -> { take(seat, opt.cards); talon.clear(); talon += opt.cards; if (misere) { contract = MISERE; log("winsAuction", SeatRef(seat), name(MISERE)); begin() } else stage = "CONTRACT" }
            "CONTRACT" -> { contract = arg.toInt(); trumps = suitsUp[contract % 5].takeIf { it != "NONE" }; log("winsAuction", SeatRef(seat), name(contract)); stage = "WHIST"; turn = foes[0] }
            "WHIST" -> whist(seat, opt.id)
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun whist(seat: Int, a: String) {
        answers[seat] = a
        log(when (a) { "WHIST" -> "whists"; "HALF" -> "halfWhists"; else -> "passes" }, SeatRef(seat))
        val other = foes.first { it != seat }
        if (a == "HALF") { turn = other; return }
        if (other !in answers) { turn = other; return }
        when {
            answers.values.any { it == "HALF" } && a == "PASS" -> {
                // A half whist lets the contract stand and is paid for half the tricks needed.
                val h = answers.entries.first { it.value == "HALF" }.key
                points[h] += worthOf(contract) * need / 2
                points[declarer] -= worthOf(contract) * need / 2
                made()
                over = true
            }
            answers.values.none { it == "WHIST" } -> { made(); over = true }
            else -> { if (a == "WHIST") for (x in foes) if (answers[x] == "HALF") answers[x] = "PASS"; begin() }
        }
    }

    private fun begin() { stage = "PLAY"; turn = active[0] }
    private fun raspasy() {
        allPass = true
        stage = "PLAY"
        log("allPassPlay")
        turn = active[0]
        ghost = talon[0]
        log("talonLeads", talon[0])
    }

    /** Writes [k] pool points; what no longer fits goes to the others, who pay for it in whists. */
    private fun pool(x: Int, k: Int) {
        points[x] += k * 10
        var left = k
        for (y in listOf(x) + (0 until n).filter { it != x }.sortedByDescending { pools[it] }) { val w = minOf(left, poolSize - pools[y]).coerceAtLeast(0); pools[y] += w; left -= w }
    }

    private fun made() { pool(declarer, worthOf(contract)); log("makesContract", SeatRef(declarer), levelOf(contract), levelOf(contract)) }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        // In an all-pass round the two talon cards name the suit of the first two tricks, which the eldest opens.
        if (allPass) { ghost = if (tricksPlayed == 1) talon[1].also { log("talonLeads", it) } else null; if (tricksPlayed < 2) turn = active[0] }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        if (allPass) {
            nextPassRounds = passRounds + 1
            val each = if (rule("risingAllPass", true)) minOf(passRounds + 1, 3) else 1
            for (x in active) if (tricks[x] == 0) pool(x, each) else points[x] -= tricks[x] * each * 10
            log("allPassScored", each)
            return
        }
        val got = tricks[declarer]
        if (contract == MISERE) {
            if (got == 0) { pool(declarer, 10); log("makesContract", SeatRef(declarer), 0, 0) } else { points[declarer] -= got * 100; log("failsContract", SeatRef(declarer), got, 0) }
            return
        }
        val v = worthOf(contract)
        val whisters = foes.filter { answers[it] == "WHIST" }
        for (x in foes) {
            // A lone whister collects the partner's tricks as well.
            val t = if (whisters.size == 1) (if (x == whisters[0]) foes.sumOf { tricks[it] } else 0) else tricks[x]
            points[x] += t * v
            points[declarer] -= t * v
        }
        if (got >= levelOf(contract)) made() else {
            val under = levelOf(contract) - got
            points[declarer] -= under * v * 10
            for (x in 0 until n) if (x != declarer) { points[x] += under * v; points[declarer] -= under * v }
            log("failsContract", SeatRef(declarer), got, levelOf(contract))
        }
        // Whisters who fall short of the tricks they answered for climb the mountain.
        val short = need - foes.sumOf { tricks[it] }
        if (short > 0) {
            if (whisters.size == 1) points[whisters[0]] -= short * v * 10
            else if (need == 1) points[foes[1]] -= v * 10
            else for (x in foes) points[x] -= (need / 2 - tricks[x]).coerceAtLeast(0).coerceAtMost(short) * v * 10
        }
    }

    override fun carryOut(): String {
        if (pools.all { it >= poolSize }) crownBest()
        return "${pools.joinToString(",")}|$nextPassRounds"
    }

    override val target: Int? get() = null
    override fun status(viewer: Int) = when (stage) { "BID" -> Msg("auctionStatus", SeatRef(turn), if (bid < 0) "–" else name(bid)); "PLAY" -> if (allPass) Msg("allPassStatus", SeatRef(turn)) else Msg("contractGameStatus", SeatRef(turn), SeatRef(declarer), name(contract)); "WHIST" -> Msg("whistStatus", SeatRef(turn), name(contract)); else -> Msg("exchangeStatus", SeatRef(turn)) }
    override fun table(viewer: Int) = listOfNotNull(ghost) + trick.map { it.second }
    override fun trickNote(x: Int) = if (x == idle) Msg("sitsOut") else if (stage == "PLAY") Msg("tricksNote", tricks[x]) else Msg("poolNote", pools[x], poolSize)
    /** Against a misère the defenders play with their cards on the table. */
    override fun rows(viewer: Int) = super.rows(viewer) + if (stage == "PLAY" && contract == MISERE) foes.filter { it != viewer }.map { SeatRow(it, hands[it].sortedWith(compareBy({ c -> c.suit }, { c -> c.rank }))) } else emptyList()
    override fun allies(a: Int, b: Int) = a == b || !allPass && a != declarer && b != declarer
    override fun appetite(seat: Int) = if (allPass || contract == MISERE && seat == declarer) -1.0 else 1.0

    private fun hope(x: Int, su: String): Double = hands[x].sumOf { c ->
        val len = hands[x].count { it.suit == c.suit }
        if (c.suit == su) (if (c.rank >= 12) 1.0 else if (len >= 5) 0.85 else if (len == 4) 0.6 else 0.3) else when (c.rank) { 14 -> 1.0; 13 -> if (len > 1) 0.6 else 0.2; 12 -> if (len > 2) 0.3 else 0.0; else -> if (len >= 5) 0.3 else 0.0 }
    }
    private fun best(x: Int): Pair<Int, Double> = (0..4).map { it to hope(x, suitsUp[it]) + (if (stage == "BID") 0.7 else 0.0) - (if (it == 4) 0.6 else 0.0) }.maxBy { it.second }
    private fun gentle(x: Int) = hands[x].groupBy { it.suit }.values.sumOf { g -> val r = g.map { it.rank }.sorted(); r.withIndex().count { (i, v) -> v > 7 + i * 2 + 1 } }
    private fun throwAway(x: Int): List<Card> {
        if (misere) return hands[x].sortedByDescending { c -> c.rank - hands[x].count { it.suit == c.suit } * 0.7 }.take(2)
        val su = suitsUp[best(x).first]
        return hands[x].sortedBy { c -> (if (c.suit == su) 30 else 0) + (if (c.rank == 14) 20 else 0) + c.rank * 0.5 + hands[x].count { it.suit == c.suit } }.take(2)
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val arg = opt.id.substringAfter(':', "")
        return when (opt.id.substringBefore(':')) {
            "BID", "CALL" -> if (arg.toInt() == MISERE) (if (gentle(seat) == 0) 3.0 else -5.0) else arg.toInt().let { c -> hope(seat, suitsUp[c % 5]) + (if (stage == "BID") 0.7 else 0.4) - levelOf(c) + (if (stage == "CONTRACT") levelOf(c) * 0.9 else 0.0) }
            "WHIST" -> hands[seat].sumOf { c -> if (c.suit == trumps) (if (c.rank >= 13) 1.0 else 0.35) else if (c.rank == 14) 0.9 else if (c.rank == 13) 0.4 else 0.0 } - need / 2.0 + 0.3
            "HALF" -> 0.1
            "CARD" -> super.value(seat, opt, rng)
            else -> 0.0
        }
    }

    private companion object { const val MISERE = 99 }
}

/**
 * Sheng Ji (Tractor): two packs, a trump rank that climbs with each side's level, and leads of pairs, tractors and thrown
 * combinations. Defenders of the kitty want to keep the point cards below eighty.
 */
class ShengJiGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val state = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 } ?: listOf(2, 2, -1, 0)
    private val levels = state.take(2).toIntArray()
    /** Seat that keeps the bottom, or -1 in the first Deal, when whoever makes trumps does. */
    private var starter = if (state[2] < 0) -1 else state[3]
    private val level = if (state[2] < 0) 2 else levels[state[2]]
    private val bottom = mutableListOf<Card>()
    private var stage = "DECLARE"
    private var declared: List<Card> = emptyList()
    private var declarer = -1
    private var quiet = 0
    private val plays = mutableListOf<Pair<Int, List<Card>>>()
    private var last: List<Pair<Int, List<Card>>> = emptyList()
    private var taken = 0

    init {
        val d = s.deck.toMutableList()
        dealFrom(d, 25)
        bottom += d
        turn = if (starter >= 0) starter else nextSeat(dealer)
    }

    private fun joker(c: Card) = c.suit == "JOKER"
    override fun suitOf(c: Card) = if (joker(c) || c.rank == level || c.suit == trumps) "TRUMP" else c.suit
    override fun power(c: Card): Int = when {
        joker(c) -> if (c.attributes["color"] == "RED") 19 else 18
        c.rank == level -> if (c.suit == trumps) 17 else 16
        // Close the gap the level rank leaves, so tractors run over it.
        else -> if (c.rank > level) c.rank - 1 else c.rank
    }

    override fun pip(c: Card) = if (joker(c)) 0 else when (c.rank) { 5 -> 5; 10, 13 -> 10; else -> 0 }
    private fun twin(a: Card, b: Card) = a.suit == b.suit && a.rank == b.rank
    private fun attackers() = 1 - starter % 2

    /** One lead split into its parts: single cards, pairs and tractors, all of one suit. */
    private class Part(val cards: List<Card>, val pairs: Int)
    private fun split(cards: List<Card>): List<Part> {
        val groups = cards.groupBy { it.suit to it.rank }.values
        val pairs = groups.filter { it.size == 2 }.sortedBy { power(it[0]) }
        val out = groups.filter { it.size == 1 }.map { Part(it, 0) }.toMutableList()
        var run = mutableListOf<List<Card>>()
        for (p in pairs) {
            if (run.isNotEmpty() && power(p[0]) != power(run.last()[0]) + 1) { out += Part(run.flatten(), run.size); run = mutableListOf() }
            run += p
        }
        if (run.isNotEmpty()) out += Part(run.flatten(), run.size)
        return out
    }

    private fun top(p: Part) = p.cards.maxOf { power(it) }
    private fun pairsOf(cards: List<Card>) = cards.groupBy { it.suit to it.rank }.values.filter { it.size == 2 }.sortedBy { power(it[0]) }

    /** Whether [hand] could beat [p] with the same shape. */
    private fun canBeat(p: Part, hand: List<Card>, suit: String): Boolean {
        val same = hand.filter { suitOf(it) == suit }
        if (p.pairs == 0) return same.any { power(it) > top(p) }
        return split(same).any { it.pairs >= p.pairs && top(it) > top(p) }
    }

    private fun followOk(x: Int, cards: List<Card>): Boolean {
        val lead = plays[0].second
        val su = suitOf(lead[0])
        if (cards.size != lead.size) return false
        val same = hands[x].filter { suitOf(it) == su }
        val used = cards.filter { suitOf(it) == su }
        if (used.size != minOf(same.size, lead.size)) return false
        if (same.size <= lead.size) return true
        // Pairs answer pairs, and a tractor answers a tractor, as far as the hand goes.
        val want = split(lead).sumOf { it.pairs }
        if (pairsOf(used).size < minOf(want, pairsOf(same).size)) return false
        val long = split(lead).maxOf { it.pairs }
        if (long >= 2) { val own = split(same).maxOf { it.pairs }; if (own >= long && split(used).maxOf { it.pairs } < long) return false }
        return true
    }

    /** Whether [cards] take over from [best]: the same shape, in a higher suit or higher in the same one. */
    private fun wins(cards: List<Card>, best: List<Card>): Boolean {
        val su = cards.map { suitOf(it) }.distinct().singleOrNull() ?: return false
        val lead = plays[0].second
        val bs = suitOf(best[0]).takeIf { b -> best.all { suitOf(it) == b } } ?: return false
        if (su != "TRUMP" && su != suitOf(lead[0])) return false
        val shape = split(lead).map { it.pairs }.sortedDescending()
        if (!fits(cards, shape)) return false
        if (su == bs) return key(cards, shape) > key(best, shape)
        return su == "TRUMP"
    }

    private fun fits(cards: List<Card>, shape: List<Int>): Boolean {
        val have = split(cards).map { it.pairs }.toMutableList()
        for (w in shape.filter { it > 0 }) { val i = have.indices.filter { have[it] >= w }.minByOrNull { have[it] } ?: return false; have[i] -= w }
        return true
    }

    /** The top of the largest part decides. */
    private fun key(cards: List<Card>, shape: List<Int>): Int = split(cards).filter { it.pairs >= shape[0] }.maxOfOrNull { top(it) } ?: 0

    private fun declareOpts(x: Int): List<Opt> = buildList {
        val h = hands[x]
        for (g in h.filter { it.rank == level && !joker(it) }.groupBy { it.suit }.values) {
            if (declared.isEmpty()) add(Opt("SHOW:${g[0].suit}:1", Msg("declareTrumps", g.take(1)), g.take(1)))
            if (g.size == 2 && (declared.size < 2)) add(Opt("SHOW:${g[0].suit}:2", Msg("declareTrumps", g), g))
        }
        for (g in h.filter { joker(it) }.groupBy { it.rank }.values) if (g.size == 2 && (declared.size < 2 || !joker(declared[0]) || power(g[0]) > power(declared[0]))) add(Opt("SHOW:NONE:2", Msg("declareNoTrumps", g), g))
    }

    override fun selectable(seat: Int): Set<Int> {
        if (stage == "DECLARE") return declareOpts(seat).flatMapTo(HashSet()) { o -> o.cards.map { it.id } }
        val lead = plays.firstOrNull()?.second
        // With enough cards of the suit led, only those follow.
        val same = if (stage == "PLAY" && lead != null) hands[seat].filter { suitOf(it) == suitOf(lead[0]) }.takeIf { it.size >= lead.size } else null
        return (same ?: hands[seat]).mapTo(HashSet()) { it.id }
    }
    private fun bury(cards: List<Card>, button: Boolean) = Opt("BURY", Msg("buryCards", cards), cards, button = button)
    private fun play(cards: List<Card>, button: Boolean = false) = Opt("PLAY", if (cards.size == 1) Msg("playCard", cards[0]) else Msg("playCards", cards), cards, button = button)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (stage == "PLAY" && plays.isEmpty()) emptySet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>): List<Opt> = when {
        stage == "DECLARE" -> super.match(seat, cards)
        !hands[seat].containsAll(cards) || cards.isEmpty() -> emptyList()
        stage == "BURY" -> if (cards.size == 8) listOf(bury(cards, false)) else emptyList()
        plays.isEmpty() -> if (cards.map { suitOf(it) }.distinct().size == 1) listOf(play(cards)) else emptyList()
        else -> if (followOk(seat, cards)) listOf(play(cards)) else emptyList()
    }

    override fun options(seat: Int): List<Opt> = when (stage) {
        "DECLARE" -> listOf(Opt("QUIET", Msg("noDeclaration"), strong = true)) + declareOpts(seat)
        "BURY" -> listOf(bury(hands[seat].sortedBy { c -> (if (suitOf(c) == "TRUMP") 60 else 0) + pip(c) * 3 + power(c) + (if (pairsOf(hands[seat]).any { c in it }) 8 else 0) + hands[seat].count { suitOf(it) == suitOf(c) } }.take(8), true))
        else -> if (plays.isEmpty()) leads(seat) else follows(seat)
    }

    private fun leads(x: Int): List<Opt> = hands[x].distinctBy { it.suit to it.rank }.map { play(listOf(it)) } + hands[x].groupBy { suitOf(it) }.values.flatMap { g -> split(g).filter { it.pairs > 0 } }.flatMap { p -> (if (p.pairs > 1) listOf(play(p.cards)) else emptyList()) + pairsOf(p.cards).map { play(it) } }

    /** A cheap legal answer, a rich one and the best winning one. */
    private fun follows(x: Int): List<Opt> {
        val lead = plays[0].second
        val k = lead.size
        val su = suitOf(lead[0])
        val h = hands[x]
        if (k == 1) return h.filter { followOk(x, listOf(it)) }.map { play(listOf(it)) }
        val out = mutableListOf<List<Card>>()
        val same = h.filter { suitOf(it) == su }
        fun build(cheap: Boolean): List<Card> {
            val order = compareBy<Card> { c -> if (cheap) pip(c) * 3 + power(c) else -pip(c) * 3 + power(c) }
            if (same.size <= k) return same + h.filter { it !in same }.sortedWith(order.thenBy { if (suitOf(it) == "TRUMP") 1 else 0 }).take(k - same.size)
            val got = mutableListOf<Card>()
            val want = split(lead)
            val long = want.maxOf { it.pairs }
            if (long >= 2) split(same).filter { it.pairs >= long }.minByOrNull { top(it) }?.let { got += pairsOf(it.cards).take(long).flatten() }
            val need = want.sumOf { it.pairs }
            for (p in pairsOf(same)) if (got.size / 2 < need && p[0] !in got) got += p
            return got + same.filter { it !in got }.sortedWith(order).take(k - got.size)
        }
        out += build(true)
        out += build(false)
        // Winning tries: each pair or tractor of the right length, in the suit or in trumps.
        val shape = split(lead)
        if (shape.size == 1 && shape[0].pairs > 0) for (zone in listOf(su, "TRUMP")) {
            if (zone == "TRUMP" && su != "TRUMP" && same.isNotEmpty()) continue
            for (p in split(h.filter { suitOf(it) == zone })) if (p.pairs >= shape[0].pairs) pairsOf(p.cards).windowed(shape[0].pairs).forEach { out += it.flatten() }
        }
        return out.filter { it.size == k && followOk(x, it) }.distinctBy { c -> c.map { it.id }.toSet() }.map { play(it, button = true) }.ifEmpty { listOf(play(rescue(x), button = true)) }
    }

    /** Any legal answer, for shapes the quick builder misses. */
    private fun rescue(x: Int): List<Card> {
        val lead = plays[0].second
        val same = hands[x].filter { suitOf(it) == suitOf(lead[0]) }
        val long = split(lead).maxOf { it.pairs }
        val parts = split(same).filter { it.pairs > 0 }.sortedByDescending { it.pairs }.flatMap { it.cards }
        val first = split(same).filter { it.pairs >= long }.maxByOrNull { it.pairs }?.cards.orEmpty()
        return (first + parts + same).distinct().take(lead.size)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "QUIET" -> { if (++quiet >= 4) settleTrumps() else turn = nextSeat(seat) }
            "SHOW" -> {
                declared = opt.cards
                declarer = seat
                quiet = 1
                trumps = opt.id.split(":")[1].takeIf { it != "NONE" }
                log("declaresTrumps", SeatRef(seat), opt.cards)
                turn = nextSeat(seat)
            }
            "BURY" -> { take(seat, opt.cards); bottom.clear(); bottom += opt.cards; log("buriesBottom", SeatRef(seat)); stage = "PLAY" }
            else -> play(seat, opt.cards)
        }
    }

    private fun settleTrumps() {
        if (declared.isEmpty()) {
            // Nobody showed a card: the bottom does it.
            val c = bottom.firstOrNull { !joker(it) && it.rank == level } ?: bottom.filter { !joker(it) }.maxByOrNull { it.rank }
            trumps = c?.suit
            log("bottomTrumps", bottom.toList())
        }
        if (starter < 0) starter = if (declarer >= 0) declarer else nextSeat(dealer)
        hands[starter] += bottom
        bottom.clear()
        stage = "BURY"
        turn = starter
    }

    private fun play(seat: Int, wanted: List<Card>) {
        var cards = wanted
        if (plays.isEmpty()) {
            last = emptyList()
            val parts = split(cards)
            if (parts.size > 1) {
                // A throw only stands when no part of it can be beaten; otherwise its weakest part is led.
                val su = suitOf(cards[0])
                val weak = parts.filter { p -> (0..3).any { it != seat && canBeat(p, hands[it], su) } }.minByOrNull { top(it) }
                if (weak != null) { cards = weak.cards; log("throwFails", SeatRef(seat), cards) }
            }
        }
        take(seat, cards)
        cards.forEach { playedCards += it.id }
        plays += seat to cards
        log("playsCards", SeatRef(seat), cards)
        if (plays.size < 4) { turn = nextSeat(seat); return }
        val w = plays[bestPlay()].first
        val k = plays.sumOf { p -> p.second.sumOf { pip(it) } }
        last = plays.toList()
        finishTrick(last.flatMap { p -> p.second.map { p.first to it } }, w)
        plays.clear()
        tricks[w]++
        log("winsTrick", SeatRef(w))
        if (w % 2 == attackers()) taken += k
        turn = w
        if (hands.any { it.isNotEmpty() }) return
        // The last trick opens the bottom: its points count double for each card of the winning lead.
        if (w % 2 == attackers()) { val b = bottom.sumOf { pip(it) } * 2 * last[0].second.size; taken += b; if (b > 0) log("opensBottom", bottom.toList(), b) }
        settle()
    }

    private fun bestPlay(): Int { var b = 0; for (i in 1 until plays.size) if (wins(plays[i].second, plays[b].second)) b = i; return b }
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) = Unit

    private fun settle() {
        over = true
        val home = starter % 2
        val up: Int
        val side: Int
        if (taken < 80) { side = home; up = if (taken == 0) 3 else if (taken < 40) 2 else 1 } else { side = 1 - home; up = (taken - 80) / 40 }
        // The game is won by climbing past the Ace.
        val end = rule("finalLevel", 14)
        if (levels[side] + up > end) champion = side
        levels[side] = minOf(levels[side] + up, end)
        for (x in teams[side]) points[x] = up
        log("levelsUp", teams[side].map { SeatRef(it) }, up, taken)
    }

    override fun carryOut(): String { val home = starter % 2; val side = if (taken < 80) home else 1 - home; return "${levels[0]},${levels[1]},$side,${if (side == home) (starter + 2) % 4 else (starter + 1) % 4}" }
    override val target: Int? get() = null
    override val phase get() = when (stage) { "DECLARE" -> GamePhase.BIDDING; "BURY" -> GamePhase.PASSING; else -> GamePhase.PLAYING }
    override fun table(viewer: Int) = if (stage == "DECLARE") declared else plays.flatMap { it.second }
    override fun status(viewer: Int) = when (stage) { "DECLARE" -> Msg("declareStatus", SeatRef(turn), RankRef(level)); "BURY" -> Msg("exchangeStatus", SeatRef(turn)); else -> Msg("shengStatus", SeatRef(turn), RankRef(level), taken) }
    override fun rows(viewer: Int) = (0..3).map { x -> SeatRow(x, plays.ifEmpty { last }.filter { it.first == x }.flatMap { it.second }, if (stage != "DECLARE" && x % 2 == starter % 2) Msg("declarerNote", Msg("levelNote", RankRef(levels[x % 2]))) else Msg("levelNote", RankRef(levels[x % 2]))) }
    override fun handView(viewer: Int): List<Card> = hands[viewer].sortedWith(compareBy({ suitOf(it) == "TRUMP" }, { suitOf(it) }, { power(it) }, { it.suit }))

    private fun trumpLength(x: Int, su: String?) = hands[x].count { joker(it) || it.rank == level || it.suit == su }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        when (opt.id.substringBefore(':')) {
            "SHOW" -> return opt.id.split(":").let { p -> if (p[1] == "NONE") trumpLength(seat, null) - 6.0 else trumpLength(seat, p[1]) - (if (declared.isEmpty()) 7.5 else 10.0) - (if (declarer >= 0 && declarer % 2 == seat % 2) 3 else 0) }
            "PLAY" -> Unit
            else -> return 0.0
        }
        val c = opt.cards
        val cost = c.sumOf { power(it) * 0.06 + if (suitOf(it) == "TRUMP") 0.8 else 0.0 }
        val gold = c.sumOf { pip(it) }
        if (plays.isEmpty()) {
            val p = split(c)[0]
            val sure = p.pairs > 0 && top(p) >= 11 || p.pairs == 0 && s.deck.none { it.id !in playedCards && it !in hands[seat] && suitOf(it) == suitOf(c[0]) && power(it) > power(c[0]) }
            return if (sure) 4.0 + gold * 0.1 + p.pairs * 1.5 - (if (suitOf(c[0]) == "TRUMP") 1.5 else 0.0) else p.pairs * 0.6 - gold * 0.3 - cost
        }
        val b = bestPlay()
        val takes = wins(c, plays[b].second)
        val friend = plays[b].first % 2 == seat % 2
        val pot = plays.sumOf { pl -> pl.second.sumOf { pip(it) } } + gold
        val end = plays.size == 3
        return when {
            takes && !friend -> 2.0 + pot * (if (end) 0.5 else 0.3) - cost
            friend && !takes -> gold * (if (end) 0.5 else 0.2) - cost
            takes -> gold * 0.2 - cost * 1.3
            else -> -gold * 0.5 - cost
        }
    }
}

private val oldTricks = setOf("trumpMode", "mustFollowSuit", "mustOvertrump", "mustTrumpWhenVoid", "aceTenPointOrder", "cardsPerSeat")

internal val bidGames: Map<String, GameSpec> = mapOf(
    "mighty" to GameSpec(drops = oldTricks, houseRules = listOf(GameRules.pick("minimumBid", 13, listOf(12, 13, 14), "Minimum Bid", "The lowest number of point cards a Player may bid."))) { MightyGame(it.onlyOneJoker()) },
    "ombre" to GameSpec(drops = oldTricks, houseRules = listOf(GameRules.flag("forcedSpadille", true, "Forced Spadille", "When everybody passes, the holder of the Ace of Swords has to play."))) { OmbreGame(it) },
    "preferans" to GameSpec(drops = oldTricks, houseRules = listOf(
        GameRules.pick("poolSize", 10, listOf(10, 20, 30), "Pool Size", "Pool points every Player has to fill before the Match ends."),
        GameRules.flag("stalingrad", true, "Stalingrad", "Six Spades has to be whisted by both defenders."),
        GameRules.flag("risingAllPass", true, "Rising All-Pass", "All-pass Deals in a row cost two, then three points a trick."))) { PreferansGame(it) },
    "sheng-ji" to GameSpec(packs = { _, _ -> 2 }, drops = oldTricks, houseRules = listOf(GameRules.pick("finalLevel", 14, listOf(8, 10, 14), "Final Level", "The level a side has to beat to win the Match. 14 stands for the Ace."))) { ShengJiGame(it) }
)

/** The 53-card pack: one Joker is left out. */
private fun GameSetup.onlyOneJoker(): GameSetup {
    val spare = deck.filter { it.suit == "JOKER" }.minByOrNull { it.id }
    return GameSetup(presetId, rules, seatCount, deck.filter { it != spare }, dealer, dealNumber, scores, carry, stacks, sittingOut, ai, rng)
}
