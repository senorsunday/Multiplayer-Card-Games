package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import kotlin.random.Random

enum class CycleKind { BARBU, KING, RIFKI, TRIX, HERZELN, LORA, RENTZ, BISMARCK }

/** One contract of a cycle: what a trick, a card and the last tricks are worth, or a layout paying by finishing order. */
private class Terms(
    val id: String,
    val trick: Int = 0,
    val last: Int = 0,
    val beforeLast: Int = 0,
    /** CHOOSE lets the declarer name the suit; anything else is the suit itself. */
    val trump: String? = null,
    val layout: List<Int>? = null,
    /** Hearts stay in hand as long as anything else can be led. */
    val shyHearts: Boolean = false,
    val quota: Pair<Int, Int>? = null,
    val card: (Card) -> Int = { 0 }
) {
    /** Whether its declarer hopes to win tricks. */
    val greedy get() = trick > 0 || last > 0 || id == "tenOfClubs" || quota != null && id != "misere"
}

private fun heart(c: Card) = c.suit == "HEARTS"
private fun heartKing(c: Card) = heart(c) && c.rank == 13

/**
 * Contract cycles such as Barbu, King, Trix, Lora and Rentz: every Deal is played under one contract, and in most of them
 * each Player has to go through the whole list as declarer.
 */
class CycleGame(s: GameSetup, private val kind: CycleKind) : TrickGame(s) {
    private enum class Step { PICK, TRUMP, START, DISCARD, HAND_ON, DOUBLE, EXPOSE, PLAY }

    private val menu: List<Terms> = when (kind) {
        CycleKind.BARBU -> listOf(
            Terms("noTricks", trick = -2), Terms("noHearts", shyHearts = true) { if (!heart(it)) 0 else if (it.rank == 14) -6 else -2 },
            Terms("noQueens") { if (it.rank == 12) -6 else 0 }, Terms("noHeartKing", shyHearts = true) { if (heartKing(it)) -20 else 0 },
            Terms("noLastTwo", last = -20, beforeLast = -10), Terms("trumps", trick = 5, trump = "CHOOSE"), Terms("dominoes", layout = listOf(45, 20, 5, -5)))
        CycleKind.KING -> listOf(
            Terms("noTricks", trick = -20), Terms("noHearts", shyHearts = true) { if (heart(it)) -20 else 0 }, Terms("noMen") { if (it.rank == 11 || it.rank == 13) -30 else 0 },
            Terms("noQueens") { if (it.rank == 12) -50 else 0 }, Terms("noLastTwo", last = -90, beforeLast = -90), Terms("noHeartKing", shyHearts = true) { if (heartKing(it)) -160 else 0 }) +
            List(4) { Terms("trumps", trick = 25, trump = "CHOOSE") }
        CycleKind.RIFKI -> listOf(
            Terms("noTricks", trick = -50), Terms("noHearts", shyHearts = true) { if (heart(it)) -30 else 0 }, Terms("noMen") { if (it.rank == 11 || it.rank == 13) -60 else 0 },
            Terms("noQueens") { if (it.rank == 12) -100 else 0 }, Terms("noLastTwo", last = -180, beforeLast = -180), Terms("noHeartKing", shyHearts = true) { if (heartKing(it)) -320 else 0 },
            Terms("trumps", trick = 50, trump = "CHOOSE"))
        CycleKind.TRIX -> listOf(
            Terms("noHeartKing") { if (heartKing(it)) -75 else 0 }, Terms("noDiamonds") { if (it.suit == "DIAMONDS") -10 else 0 }, Terms("noQueens") { if (it.rank == 12) -25 else 0 },
            Terms("noTricks", trick = -15), Terms("dominoes", layout = listOf(200, 150, 100, 50)))
        CycleKind.HERZELN -> listOf(
            Terms("noHearts") { if (!heart(it)) 0 else when (it.rank) { 14 -> -11; 10 -> -10; 13 -> -4; 12 -> -3; 11 -> -2; else -> -1 } },
            Terms("allTricks", trick = 10), Terms("noTricks", trick = -10), Terms("noQueens") { if (it.rank == 12) -20 else 0 }, Terms("noHeartKing") { if (heartKing(it)) -40 else 0 },
            Terms("lastTrick", last = 40), Terms("noLast", last = -40), Terms("dominoes", layout = listOf(0, -10, -20, -30)))
        CycleKind.LORA -> listOf(
            Terms("noTricks", trick = -1), Terms("allTricks", trick = 1), Terms("noQueens") { if (it.rank == 12) -2 else 0 }, Terms("noHearts") { if (heart(it)) -1 else 0 },
            Terms("noClubJack") { if (it.suit == "CLUBS" && it.rank == 11) -8 else 0 }, Terms("heartKingAndLast", last = -4) { if (heartKing(it)) -4 else 0 }, Terms("dominoes", layout = listOf(8)))
        CycleKind.RENTZ -> listOf(
            Terms("noHeartKing") { if (heartKing(it)) -200 else 0 }, Terms("noQueens") { if (it.rank == 12) -40 else 0 }, Terms("noDiamonds") { if (it.suit == "DIAMONDS") -30 else 0 },
            Terms("noTricks", trick = -50), Terms("totale", trick = -50) { (if (heartKing(it)) -200 else 0) + (if (it.rank == 12) -40 else 0) + (if (it.suit == "DIAMONDS") -30 else 0) },
            Terms("tenOfClubs") { if (it.suit == "CLUBS" && it.rank == 10) 200 else 0 }, Terms("allTricks", trick = 50), Terms("dominoes", layout = listOf(400, 200, 100, 0, 0, 0)))
        CycleKind.BISMARCK -> (if (n == 4) 8 to 5 else 8 to 4).let { q -> listOf(
            Terms("noTrumps", quota = q), Terms("misere", quota = if (n == 4) 5 to 8 else 4 to 6), if (n == 4) Terms("turnedTrump", trump = "TURNED", quota = q) else Terms("spadeTrumps", trump = "SPADES", quota = q),
            Terms("trumps", trump = "CHOOSE", quota = q)) }
    }

    override val teams = if (kind == CycleKind.BISMARCK && n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    private val past = s.carry.split("|")
    /** Contracts each Seat has already declared (positions in [menu], repeated when played twice). */
    private val spent: List<List<Int>> = List(n) { x -> past.getOrNull(1)?.split(";")?.getOrNull(x)?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList() }
    /** Barbu: how often each Seat has doubled the present declarer. */
    private val owed = IntArray(n) { x -> past.getOrNull(2)?.split(",")?.getOrNull(x)?.toIntOrNull() ?: 0 }
    private val blocks = when (kind) { CycleKind.BARBU -> 7; CycleKind.TRIX -> 5; CycleKind.LORA -> 7; else -> 1 }
    private val fixed = kind == CycleKind.KING || kind == CycleKind.HERZELN || kind == CycleKind.LORA && !rule("dealerChooses", true)
    private val length = when (kind) { CycleKind.KING -> 10; CycleKind.HERZELN -> 8; CycleKind.RIFKI -> 5 * n; else -> menu.size * n } * rule("roundsPerMatch", 1)
    /** Penalty cards must be got rid of as soon as they can be. */
    private val dumping = rule("dumpPenalties", kind == CycleKind.RIFKI)

    private var step = Step.PICK
    private var terms: Terms? = null
    private var choice = -1
    private val first: Int
    private val declarer: Int
    private val kitty = mutableListOf<Card>()
    private var handing = 0
    /** Who doubled whom, by doubler. */
    private val doubles = List(n) { mutableSetOf<Int>() }
    private val exposed = mutableSetOf<Card>()
    private var asked = 0
    private var bared = mutableMapOf<Card, Int>()

    private var start = 11
    private val laid = mutableListOf<Card>()
    private val finished = mutableListOf<Int>()
    private val layout get() = terms?.layout != null
    private var skipNext = false

    init {
        val d = (if (kind == CycleKind.RENTZ) s.deck.filter { it.rank > 14 - 2 * n } else s.deck).toMutableList()
        if (kind == CycleKind.BISMARCK) { repeat(4) { kitty += d.removeAt(0) } }
        dealAll(d)
        first = past.getOrNull(0)?.toIntOrNull() ?: when (kind) {
            // The first kingdom goes to the 7 of Hearts, the first Rıfkı contract to the 2 of Diamonds.
            CycleKind.TRIX -> hands.indexOfFirst { h -> h.any { heart(it) && it.rank == 7 } }
            CycleKind.RIFKI -> hands.indexOfFirst { h -> h.any { it.suit == "DIAMONDS" && it.rank == 2 } }
            else -> nextSeat(dealer)
        }
        declarer = (first + (s.dealNumber - 1) / blocks) % n
        turn = declarer
        if (fixed) pick(when (kind) { CycleKind.LORA -> (s.dealNumber - 1) % 7; else -> (s.dealNumber - 1) % menu.size })
    }

    private fun left(x: Int): List<Int> = when (kind) {
        // Two trump and three penalty Deals each; no penalty is played more than twice in all.
        CycleKind.RIFKI -> menu.indices.filter { i ->
            if (i == 6) spent[x].count { it == 6 } < 2 else spent[x].count { it != 6 } < 3 && spent.sumOf { p -> p.count { it == i } } < 2
        }.ifEmpty { menu.indices.filter { i -> i != 6 && spent.sumOf { p -> p.count { it == i } } < 2 }.ifEmpty { listOf(6) } }
        else -> menu.indices.filter { it !in spent[x] }.ifEmpty { menu.indices.toList() }
    }

    private fun pick(i: Int) {
        choice = i
        val t = menu[i]
        terms = t
        log("contractNamed", SeatRef(declarer), Msg("term_${t.id}"))
        start = if (kind == CycleKind.RENTZ) when (n) { 3 -> 12; 4 -> 11; 5 -> 10; else -> 9 } else 11
        turn = declarer
        step = when {
            t.trump == "CHOOSE" -> Step.TRUMP
            t.layout != null && kind == CycleKind.BARBU -> Step.START
            else -> { t.trump?.let { trumps = if (it == "TURNED") kitty[0].suit else it; log("trumpIs", SuitRef(trumps!!)) }; Step.PLAY }
        }
        if (step == Step.PLAY) agreed()
    }

    /** What happens between naming the contract and the first lead. */
    private fun agreed() {
        turn = declarer
        step = Step.PLAY
        when {
            kind == CycleKind.BISMARCK -> { hands[declarer] += kitty; log("takesKitty", SeatRef(declarer), kitty.toList()); step = if (n == 4) Step.HAND_ON else Step.DISCARD; handing = 0 }
            kind == CycleKind.BARBU && rule("doublingEnabled", true) -> { step = Step.DOUBLE; turn = nextSeat(declarer) }
            kind == CycleKind.TRIX && rule("exposingEnabled", true) && !layout -> { asked = 0; turn = declarer; nextExposer() }
        }
    }

    // ---- Doubling and exposing ----

    private fun mayDouble(x: Int): List<Int> = when {
        x == declarer -> (0 until n).filter { x in doubles[it] }
        terms!!.greedy || layout -> listOf(declarer)
        else -> (0 until n).filter { it != x }
    }
    private fun mustDouble(x: Int): Boolean {
        val dealsLeft = 7 - (s.dealNumber - 1) % 7
        return x != declarer && 2 - owed[x] >= dealsLeft
    }
    private fun bare(x: Int) = hands[x].filter { it !in exposed && (if (terms!!.id == "noHeartKing") heartKing(it) else terms!!.id == "noQueens" && it.rank == 12) }
    private fun nextExposer() {
        while (asked < n) {
            if (bare(turn).isNotEmpty()) { step = Step.EXPOSE; return }
            asked++
            turn = nextSeat(turn)
        }
        step = Step.PLAY
        turn = declarer
    }

    // ---- Options ----

    override val phase get() = when (step) { Step.PLAY -> GamePhase.PLAYING; Step.HAND_ON, Step.DISCARD -> GamePhase.PASSING; else -> GamePhase.BIDDING }
    private val passSize get() = 3 - handing

    override fun options(seat: Int): List<Opt> = when (step) {
        Step.PICK -> left(seat).map { Opt("PICK:$it", Msg("term_${menu[it].id}")) }
        Step.TRUMP -> SUITS.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) } + if (kind == CycleKind.KING) listOf(Opt("TRUMP:NONE", Msg("term_noTrumps"))) else emptyList()
        Step.START -> hands[seat].map { it.rank }.distinct().sorted().map { Opt("START:$it", Msg("startFrom", RankRef(it))) }
        Step.DOUBLE -> {
            val who = mayDouble(seat)
            (0 until (1 shl who.size)).map { m -> who.filterIndexed { i, _ -> m shr i and 1 == 1 } }.filter { !mustDouble(seat) || declarer in it }
                .map { t -> Opt("DOUBLE:" + t.joinToString("+"), if (t.isEmpty()) Msg("noDouble") else Msg("doublesList", t.map { SeatRef(it) }), strong = t.isEmpty()) }
        }
        Step.EXPOSE -> bare(seat).map { Opt("EXPOSE:${it.id}", Msg("exposeCard", it), listOf(it), button = true) } + Opt("COVER", Msg("keepHidden"), strong = true)
        Step.DISCARD -> listOf(Opt("THROW", Msg("discardCards", weakest(seat, 4)), weakest(seat, 4), button = true))
        Step.HAND_ON -> listOf(Opt("GIVE", Msg("passCards", weakest(seat, passSize)), weakest(seat, passSize), button = true))
        Step.PLAY -> if (!layout) cardOpts(seat) else hands[seat].filter { fits(it) }.map { cardOpt(it) }.ifEmpty { listOf(Opt("PASS", Msg("cannotPlay"), strong = true)) }
    }

    private fun weakest(x: Int, k: Int): List<Card> {
        val up = if (terms!!.id == "misere") -1 else 1
        return hands[x].sortedBy { c -> (power(c) + (if (isTrump(c)) 20 else 0) - hands[x].count { it.suit == c.suit } * 0.3) * up }.take(k)
    }
    override fun selectable(seat: Int) = if (step == Step.DISCARD || step == Step.HAND_ON) hands[seat].mapTo(HashSet()) { it.id } else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>): List<Opt> = when {
        step == Step.DISCARD && cards.size == 4 && hands[seat].containsAll(cards) -> listOf(Opt("THROW", Msg("discardCards", cards), cards, button = false))
        step == Step.HAND_ON && cards.size == passSize && hands[seat].containsAll(cards) -> listOf(Opt("GIVE", Msg("passCards", cards), cards, button = false))
        step == Step.DISCARD || step == Step.HAND_ON -> emptyList()
        else -> super.match(seat, cards)
    }

    override fun power(c: Card) = if (kind == CycleKind.HERZELN && !layout) when (c.rank) { 14 -> 15; 10 -> 14; else -> c.rank } else c.rank
    override val mustTrump get() = kind == CycleKind.BARBU || kind == CycleKind.RIFKI

    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        val t = terms!!
        if (trick.isEmpty()) {
            // Rıfkı lets Hearts be led once one has been thrown away.
            val open = !t.shyHearts || kind == CycleKind.RIFKI && captured.any { p -> p.any { heart(it) } }
            return if (open) h else h.filter { !heart(it) }.ifEmpty { h }
        }
        val l = super.legal(seat)
        if (!dumping || t.greedy) return l
        val led = ledSuit
        if (l[0].suit != led) return l.filter { t.card(it) != 0 }.ifEmpty { l }
        val top = trick.filter { it.second.suit == led }.maxOf { it.second.rank }
        return l.filter { t.card(it) != 0 && it.rank < top }.ifEmpty { l }
    }

    // ---- The layout ----

    private val ranks = s.deck.filter { kind != CycleKind.RENTZ || it.rank > 14 - 2 * n }.map { it.rank }.distinct().sorted()
    private fun beside(r: Int, by: Int): Int? { val i = ranks.indexOf(r) + by; return ranks.getOrNull(i) ?: if (kind == CycleKind.LORA || kind == CycleKind.HERZELN) ranks[(i + ranks.size) % ranks.size] else null }
    private fun fits(c: Card): Boolean {
        if (kind == CycleKind.LORA && laid.isEmpty()) return true
        val row = laid.filter { it.suit == c.suit }.map { it.rank }
        if (row.isEmpty()) return c.rank == start
        return beside(c.rank, -1) in row || kind != CycleKind.LORA && beside(c.rank, 1) in row
    }

    private fun layCard(x: Int, c: Card) {
        if (laid.isEmpty() && kind == CycleKind.LORA) start = c.rank
        take(x, listOf(c))
        laid += c
        log("playsCard", SeatRef(x), c)
        if (hands[x].isEmpty()) {
            finished += x
            log("goesOut", SeatRef(x))
            if (kind == CycleKind.LORA) {
                points[x] = 8
                for (y in 0 until n) if (y != x) points[y] = -hands[y].size
                return finish()
            }
            if (finished.size == n - 1) finished += (0 until n).first { it !in finished }
            if (finished.size == n) { finished.forEachIndexed { i, y -> points[y] = terms!!.layout!![i] }; return finish() }
        }
        val powers = kind == CycleKind.RENTZ && rule("acePowers", true)
        // Rentz: an Ace plays again and the lowest card makes the next Player miss a turn.
        if (powers && c.rank == 14 && hands[x].isNotEmpty()) { log("playsAgain", SeatRef(x)); return }
        turn = nextSeat(x) { it !in finished }
        if (powers && c.rank == ranks[0]) { log("missesTurn", SeatRef(turn)); turn = nextSeat(turn) { it !in finished } }
    }

    // ---- Play ----

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (opt.id.substringBefore(':')) {
            "PICK" -> pick(arg.toInt())
            "TRUMP" -> { trumps = arg.takeIf { it != "NONE" }; if (trumps != null) log("trumpIs", SuitRef(arg)) else log("noTrumpsNamed", SeatRef(seat)); agreed() }
            "START" -> { start = arg.toInt(); log("startsFrom", RankRef(start)); agreed() }
            "DOUBLE" -> {
                doubles[seat] += arg.split("+").mapNotNull { it.toIntOrNull() }
                if (doubles[seat].isEmpty()) log("doublesNobody", SeatRef(seat)) else log("doublesPlayers", SeatRef(seat), doubles[seat].map { SeatRef(it) })
                if (seat == declarer) { step = Step.PLAY } else turn = nextSeat(seat)
                if (turn == declarer && step == Step.DOUBLE && mayDouble(declarer).isEmpty()) step = Step.PLAY
            }
            "EXPOSE" -> { exposed += opt.cards; bared[opt.cards[0]] = seat; log("exposes", SeatRef(seat), opt.cards[0]); if (bare(seat).isEmpty()) { asked++; turn = nextSeat(seat); nextExposer() } }
            "COVER" -> { asked++; turn = nextSeat(seat); nextExposer() }
            "THROW" -> { take(seat, opt.cards); log("discardsKitty", SeatRef(seat)); step = Step.PLAY }
            "GIVE" -> {
                val to = nextHand(seat)
                take(seat, opt.cards)
                hands[to] += opt.cards
                log("passesTo", SeatRef(seat), opt.cards.size, SeatRef(to))
                handing++
                turn = to
                if (handing == 3) { step = Step.PLAY; turn = declarer }
            }
            "PASS" -> { log("cannotPlayLog", SeatRef(seat)); turn = nextSeat(seat) { it !in finished } }
            else -> if (layout) layCard(seat, opt.cards.single()) else playTo(seat, opt.cards.single())
        }
    }
    /** Declarer to partner, partner to one opponent, and that opponent to the other. */
    private fun nextHand(x: Int) = if (handing == 1) nextSeat(x) else (x + 2) % n

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val t = terms!!
        val end = hands.all { it.isEmpty() }
        var k = t.trick + if (end) t.last else if (hands.all { it.size == 1 }) t.beforeLast else 0
        for ((_, c) in cards) {
            val v = t.card(c)
            val owner = bared[c]
            if (owner == null || v == 0) { k += v; continue }
            // An exposed card costs its taker double, and pays whoever got rid of it or drove it out.
            val leader = cards[0].first
            if (winner != owner) { k += v * 2; points[owner] -= v } else if (leader == owner) k += v else { k += v * 2; points[leader] -= v }
        }
        points[winner] += k
        val done = t.trick == 0 && t.last == 0 && t.quota == null && s.deck.filter { it.id in playedCards }.sumOf { t.card(it) } == s.deck.filter { kind != CycleKind.RENTZ || it.rank > 14 - 2 * n }.sumOf { t.card(it) }
        if (!end && !done) return
        if (kind == CycleKind.LORA && t.id == "noHearts") (0 until n).firstOrNull { x -> captured[x].count { heart(it) } == 8 }?.let { points[it] = 8; log("allHearts", SeatRef(it)) }
        t.quota?.let { q -> settleQuota(q, t.id == "misere") }
        finish()
    }

    private fun settleQuota(q: Pair<Int, Int>, low: Boolean) {
        if (teams != null) {
            val mine = (0 until n).filter { it % 2 == declarer % 2 }.sumOf { tricks[it] }
            val k = (mine - q.first) * if (low) -1 else 1
            for (x in 0 until n) points[x] = if (x % 2 == declarer % 2) k else -k
        } else for (x in 0 until n) points[x] = (tricks[x] - if (x == declarer) q.first else q.second) * if (low) -1 else 1
    }

    private fun finish() {
        over = true
        terms?.let { log("dishIs", Msg("term_${it.id}")) }
        if (kind == CycleKind.BARBU) {
            val raw = points.toList()
            for (a in 0 until n) for (b in a + 1 until n) {
                val times = (if (b in doubles[a]) 1 else 0) + if (a in doubles[b]) 1 else 0
                val d = (raw[a] - raw[b]) * times
                points[a] += d
                points[b] -= d
            }
            if (doubles.any { it.isNotEmpty() }) log("doublesSettled")
        }
        // Lora is written down the other way round: every point is a bad one.
        if (lowerWins) for (x in 0 until n) points[x] = -points[x]
        if (s.dealNumber >= length) crownBest()
    }

    override fun carryOut(): String {
        val done = List(n) { x -> if (x == declarer && !fixed) spent[x] + choice else spent[x] }
        val again = kind == CycleKind.BARBU && (s.dealNumber % 7) != 0
        val count = (0 until n).map { x -> if (again) owed[x] + (if (declarer in doubles[x]) 1 else 0) else 0 }
        return "$first|" + done.joinToString(";") { it.joinToString(",") } + "|" + count.joinToString(",")
    }

    // ---- Views ----

    override val target: Int? get() = null
    override val lowerWins get() = kind == CycleKind.LORA
    override fun plays(seat: Int) = !layout || seat !in finished
    override fun table(viewer: Int): List<Card> = when {
        layout -> SUITS.flatMap { su -> laid.filter { it.suit == su }.let { r -> if (r.size < 2) r else listOf(r.minBy { ranks.indexOf(it.rank) }, r.maxBy { ranks.indexOf(it.rank) }) } }
        kind == CycleKind.BISMARCK && (step == Step.PICK || step == Step.TRUMP) && rule("openKitty", true) -> kitty.toList()
        else -> super.table(viewer)
    }
    override fun piles(viewer: Int) = if (layout) table(viewer).groupBy { it.suit }.values.map { CardPile(it) } else super.piles(viewer)
    override fun status(viewer: Int) = terms?.let { Msg("contractDealStatus", SeatRef(turn), Msg("term_${it.id}"), s.dealNumber, length) } ?: Msg("picksContractStatus", SeatRef(turn), s.dealNumber, length)
    override fun trickNote(x: Int) = if (layout) Msg("cardCount", hands[x].size) else if (terms?.quota != null) Msg("tricksNote", tricks[x]) else Msg("pointsNote", if (lowerWins && !over) -points[x] else points[x])
    override fun handView(viewer: Int): List<Card> = hands[viewer].sortedWith(compareBy({ isTrump(it) }, { it.suit }, { power(it) }))

    // ---- AI ----

    override fun appetite(seat: Int) = if (terms!!.greedy) 1.0 else -1.0
    private val scale by lazy { s.deck.maxOf { kotlin.math.abs(terms!!.card(it)) }.coerceAtLeast(1) / 10.0 }
    override fun gain(c: Card) = kotlin.math.abs(terms!!.card(c)) / scale
    override val trickBase get() = terms!!.let { t -> if (t.trick != 0 || t.quota != null) 3.0 else if (t.last != 0) (if (hands.maxOf { it.size } <= 2) 10.0 else -0.5) else 0.1 }

    private fun outlook(x: Int, t: Terms): Double {
        val h = hands[x]
        val high = h.count { it.rank >= 13 }
        return when {
            t.trump == "CHOOSE" -> SUITS.maxOf { su -> h.count { it.suit == su } } * 1.4 + high * 1.2 - h.size * 0.75
            t.trump != null -> h.count { it.suit == (if (t.trump == "TURNED") kitty[0].suit else t.trump) } * 1.4 + high * 1.2 - h.size * 0.72
            t.layout != null -> h.sumOf { c -> 1.2 - 0.6 * kotlin.math.abs(ranks.indexOf(c.rank) - ranks.size / 2.0) } * 0.7
            t.greedy -> high * 1.5 - h.size * 0.35
            else -> 1.5 - h.count { it.rank >= 11 } * 0.45 + h.count { it.rank <= ranks[2] } * 0.3 - h.count { t.card(it) != 0 && it.rank >= 12 } * 0.7
        }
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        val arg = opt.id.substringAfter(':', "")
        return when (opt.id.substringBefore(':')) {
            "PICK" -> outlook(seat, menu[arg.toInt()])
            "TRUMP" -> if (arg == "NONE") h.count { it.rank >= 13 } * 2.5 - 4 else h.filter { it.suit == arg }.sumOf { 3 + it.rank * 0.2 }
            "START" -> arg.toInt().let { r -> h.count { it.rank == r } * 2.0 - kotlin.math.abs(r - h.map { it.rank }.average()) }
            "DOUBLE" -> arg.split("+").mapNotNull { it.toIntOrNull() }.sumOf { x -> outlook(seat, terms!!) * (if (terms!!.greedy) 0.6 else 1.0) - (if (x == declarer) 1.0 else 0.6) }
            "EXPOSE" -> h.count { it.suit == opt.cards[0].suit } - 5.5
            "COVER", "PASS" -> 0.0
            "THROW", "GIVE" -> 1.0
            else -> {
                val c = opt.cards[0]
                if (!layout) return super.value(seat, opt, rng)
                // Open roads for the rest of the hand first; keep back cards that only help the others.
                val road = h.count { it.suit == c.suit && it != c && (if (kind == CycleKind.LORA) true else (it.rank - start) * (c.rank - start) >= 0) }
                road + (if (c.rank == 14 || c.rank == ranks[0]) 1.5 else 0.0)
            }
        }
    }

    private companion object { val SUITS = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS") }
}

private fun dump(on: Boolean) = GameRules.flag("dumpPenalties", on, "Forced Discards", "A Player who can get rid of a penalty card has to do it at once.")
private val laps = GameRules.pick("roundsPerMatch", 1, listOf(1, 2, 3), "Times Through the List", "How often the whole list of Deals is played.")
private val cycleDrops = setOf("dealerChoosesContract", "doublingEnabled", "contractCount")

internal val cycleGames: Map<String, GameSpec> = mapOf(
    "barbu" to GameSpec(drops = cycleDrops, houseRules = listOf(GameRules.flag("doublingEnabled", true, "Doubling", "Players may double each other before play. The declarer has to be doubled at least twice by everyone in a round of seven."))) { CycleGame(it, CycleKind.BARBU) },
    "king" to GameSpec(drops = cycleDrops, houseRules = listOf(dump(false), laps)) { CycleGame(it, CycleKind.KING) },
    "king-rifki-turkish" to GameSpec(drops = cycleDrops, houseRules = listOf(dump(true))) { CycleGame(it, CycleKind.RIFKI) },
    "trix" to GameSpec(drops = cycleDrops, houseRules = listOf(GameRules.flag("exposingEnabled", true, "Exposing", "The holder of the King of Hearts or a Queen may show it before play to double it."))) { CycleGame(it, CycleKind.TRIX) },
    "herzeln" to GameSpec(drops = cycleDrops, houseRules = listOf(dump(false), laps)) { CycleGame(it, CycleKind.HERZELN) },
    "lora-balkan" to GameSpec(drops = cycleDrops, houseRules = listOf(GameRules.flag("dealerChooses", true, "Choose The Contract", "Players pick the order of their contracts. Off: everyone plays them in the same fixed order."))) { CycleGame(it, CycleKind.LORA) },
    "rentz-romanian" to GameSpec(deck = { _, _ -> DeckSystemIds.FRENCH_52 }, drops = cycleDrops, houseRules = listOf(GameRules.flag("acePowers", true, "Ace And Low Card Powers", "In the Rentz layout an Ace earns another turn and the lowest card skips the next Player."))) { CycleGame(it, CycleKind.RENTZ) },
    "bismarck-swedish" to GameSpec(drops = cycleDrops, houseRules = listOf(GameRules.flag("openKitty", true, "Open Kitty", "Everybody sees the kitty before the declarer names the contract. Off: it stays hidden until it is picked up."))) { CycleGame(it, CycleKind.BISMARCK) }
)
