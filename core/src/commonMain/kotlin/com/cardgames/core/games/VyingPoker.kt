package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Cards nobody has looked at yet, for the games in which a Player may bet blind. */
private fun hidden(cards: List<Card>, seat: Int) = cards.mapIndexed { i, c -> TableGame.faceDown(seat * 10 + i, c) }

/**
 * Three cards and a stake that never gets equalised: each Player in turn pays at least the going stake or
 * drops. Blind Players pay half of what those who have looked pay. Teen Patti adds side shows; in Brag the
 * stake may be raised further and Threes make the best prial.
 */
class ThreeCardStakeGame(s: GameSetup, private val brag: Boolean) : TableGame(s) {
    private val ante = rule("ante", 5)
    private val potLimit = rule("potLimit", 0) * ante
    private val spent = IntArray(n)
    private val out = BooleanArray(n) { !inPlay(it) }
    private val seen = BooleanArray(n)
    /** What a blind Player pays to stay in; everyone else pays double. */
    private var stake = ante
    private var first = nextSeat(dealer)
    /** Teen Patti: the Seat asking for a side show and the Seat that has to answer. */
    private var asker = -1
    private var resume = -1

    init {
        dealFrom(s.deck.toMutableList(), 3)
        for (x in liveSeats) pay(x, ante)
        log("anteEach", ante)
        turn = first
        if (money(turn) == 0) next(turn)
    }

    private fun money(x: Int) = (s.stacks[x] - spent[x]).toInt()
    private val pot get() = spent.sum()
    private fun standing() = (0 until n).filter { !out[it] }
    private fun pay(x: Int, k: Int) = minOf(k, money(x)).also { spent[x] += it }
    private fun price(x: Int) = if (seen[x]) stake * 2 else stake

    private val seenBefore get() = standing().all { seen[it] }
    private fun before(x: Int) = nextSeat(x, -1) { !out[it] }

    override fun options(seat: Int): List<Opt> {
        if (asker >= 0) return listOf(Opt("AGREE", Msg("acceptSideShow"), strong = true), Opt("REFUSE", Msg("refuseSideShow")))
        return buildList {
            if (!seen[seat]) add(Opt("LOOK", Msg("lookAtCards")))
            add(Opt("FOLD", Msg("fold")))
            val p = price(seat)
            val have = money(seat)
            if (have <= p) { add(Opt("BET:$have", Msg("allInFor", have), strong = true)); return@buildList }
            val sizes = if (brag) listOf(p, p * 3 / 2, p * 2, p * 4).filter { it <= maxOf(p, pot) } else listOf(p, p * 2)
            for (k in sizes.filter { it <= have }.distinct()) if (seen[seat].not() || k % 2 == 0) add(Opt("BET:$k", if (k == p) Msg(if (seen[seat]) "betSeen" else "betBlind", k) else Msg("raiseTo", k), strong = k == p))
            val rivals = standing()
            if (rivals.size == 2) {
                val rival = rivals.first { it != seat }
                // Nobody may see a blind Player after looking at their own cards.
                if (!seen[seat] || seen[rival]) {
                    val cost = if (brag) p * 2 else p
                    add(Opt("SHOW:${minOf(cost, have)}", Msg("payToSee", minOf(cost, have))))
                }
            } else if (!brag && rule("sideShows", true) && seenBefore && rivals.size > 2 && money(before(seat)) > 0) add(Opt("SIDE:$p", Msg("askSideShow", SeatRef(before(seat)), p)))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val k = opt.id.substringAfter(':', "0").toInt()
        when (opt.id.substringBefore(':')) {
            "LOOK" -> { seen[seat] = true; log("looksAtCards", SeatRef(seat)); return }
            "FOLD" -> { out[seat] = true; log("folds", SeatRef(seat)); next(seat) }
            "BET" -> {
                pay(seat, k)
                val worth = if (seen[seat]) k / 2 else k
                log(if (worth > stake) "raisesTo" else if (seen[seat]) "betsSeen" else "betsBlind", SeatRef(seat), k)
                stake = maxOf(stake, worth)
                next(seat)
            }
            "SHOW" -> {
                pay(seat, k)
                log("paysToSee", SeatRef(seat), k)
                // Level hands go against whoever paid to see.
                settle(payer = seat)
            }
            "SIDE" -> {
                pay(seat, k)
                asker = seat
                resume = seat
                turn = before(seat)
                log("asksSideShow", SeatRef(seat), SeatRef(turn))
            }
            "AGREE" -> {
                val loser = if (compareValuesBy(asker, seat) { rank(hands[it]) } > 0) seat else asker
                log("sideShowLost", SeatRef(loser))
                out[loser] = true
                asker = -1
                next(resume)
            }
            else -> { log("refusesSideShow", SeatRef(seat)); asker = -1; next(resume) }
        }
    }

    private fun next(from: Int) {
        if (standing().size < 2) return settle(-1)
        val able = standing().filter { money(it) > 0 }
        // Nobody left to bet against, or the pot is full: everybody shows.
        if (able.size < 2 && (able.isEmpty() || able[0] == from || spent[able[0]] >= standing().maxOf { spent[it] }) || potLimit in 1..pot) return settle(-1)
        turn = nextSeat(from) { !out[it] && money(it) > 0 }
        if (turn == from) settle(-1)
    }

    /** Trail, pure sequence, sequence, colour, pair, high card; compared as one number. */
    private fun rank(h: List<Card>): Int {
        val r = h.map { it.rank }.sortedDescending()
        val low = r == listOf(14, 3, 2)
        val run = low || r[0] - r[1] == 1 && r[1] - r[2] == 1
        val suited = h.map { it.suit }.distinct().size == 1
        val top = rule("aceLowRunTop", brag)
        val runTop = if (low) (if (top) 15 else 13) else if (r[0] == 14) 14 else r[0] - 1
        fun v(kind: Int, a: Int, b: Int = 0, c: Int = 0) = kind * 4096 + a * 256 + b * 16 + c
        return when {
            r[0] == r[2] -> v(5, if (brag && r[0] == 3) 15 else r[0])
            run -> v(if (suited) 4 else 3, runTop)
            suited -> v(2, r[0], r[1], r[2])
            r[0] == r[1] -> v(1, r[0], r[2])
            r[1] == r[2] -> v(1, r[1], r[0])
            else -> v(0, r[0], r[1], r[2])
        }
    }
    private fun kindOf(h: List<Card>) = Msg("three${listOf("High", "Pair", "Colour", "Run", "RunningFlush", "Prial")[rank(h) / 4096]}")

    private fun settle(payer: Int) {
        for (x in 0 until n) points[x] -= spent[x]
        val levels = standing().map { spent[it] }.distinct().sorted()
        val uncontested = standing().size == 1
        // When two are left the stakes need not be level: the winner of a paid show takes everything.
        val whole = uncontested || payer >= 0 && standing().all { money(it) > 0 || it == payer }
        var below = 0
        for ((i, level) in (if (whole) listOf(Int.MAX_VALUE) else levels).withIndex()) {
            val upTo = if (i == levels.size - 1 || whole) Int.MAX_VALUE else level
            val amount = spent.sumOf { (minOf(it, upTo) - below).coerceAtLeast(0) }
            below = level
            val rivals = if (whole) standing() else standing().filter { spent[it] >= level }
            val top = rivals.maxOf { rank(hands[it]) }
            val best = rivals.filter { rank(hands[it]) == top }.let { b -> if (b.size == 2 && payer in b) b - payer else b }
            for ((j, x) in best.withIndex()) points[x] += amount / best.size + if (j < amount % best.size) 1 else 0
            log("winsPotOf", best.map { SeatRef(it) }, amount)
        }
        if (!uncontested) for (x in standing()) log("showsHand", SeatRef(x), kindOf(hands[x]))
        over = true
    }

    override val unit get() = "chips"
    override val target: Int? get() = null
    override fun handView(viewer: Int) = if (seen[viewer]) hands[viewer].sortedByDescending { it.rank } else hidden(hands[viewer], viewer)
    override fun status(viewer: Int) = if (asker >= 0) Msg("sideShowStatus", SeatRef(turn), SeatRef(asker)) else Msg("stakePotStatus", SeatRef(turn), pot, price(turn))
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), if (out[it]) Msg("foldedNote") else Msg(if (seen[it]) "seenNote" else "blindNote", money(it), spent[it])) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = if (out[seat] || standing().size < 2) emptyList<Card>() to (if (out[seat]) Msg("foldedNote") else null) else hands[seat] to kindOf(hands[seat])

    /** Share of three-card hands that this one beats. */
    private fun strength(x: Int): Double {
        val v = rank(hands[x])
        return when (v / 4096) { 0 -> ((v / 256 % 16) - 4) / 14.0 + (v / 16 % 16) / 200.0; 1 -> 0.75 + (v / 256 % 16) * 0.012; 2 -> 0.93; 3 -> 0.96; else -> 0.995 }
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val left = standing().size
        val act = opt.id.substringBefore(':')
        if (!seen[seat]) return when (act) {
            // Two or three rounds in the dark, then a look.
            "LOOK" -> if (spent[seat] > ante * 3 || left == 2 && spent[seat] > ante * 2) 3.0 else rng.nextDouble() * 1.4
            "BET" -> if (opt.strong) 1.0 else 0.2
            "SHOW" -> 0.9
            else -> -5.0
        }
        val p = strength(seat)
        val win = kotlin.math.exp(kotlin.math.ln(p.coerceIn(0.01, 0.999)) * (left - 1)) + if (rng.nextInt(14) == 0) 0.25 else 0.0
        val k = opt.id.substringAfter(':', "0").toIntOrNull() ?: 0
        return when (act) {
            "AGREE" -> p - 0.45
            "REFUSE" -> 0.0
            "FOLD" -> 0.0
            "SHOW" -> (win * (pot + k) - k) / ante / 4 + (if (win < 0.93) 0.4 else -0.5) + spent[seat] / (ante * 60.0)
            "SIDE" -> (win * (pot + k) - k) / ante / 4 + (if (p in 0.5..0.93) 0.3 else -0.5)
            // Every extra round costs more, so middling hands wear out.
            "BET" -> (win * (pot + k) - k * (if (win < 0.8) 1.0 + spent[seat] / (ante * 12.0) else 1.0)) / ante / 4 + (if (opt.strong) 0.0 else (win - 0.7) * k / ante * 0.3)
            else -> 0.0
        }
    }
}

/**
 * Bets made in the dark before anyone looks: the first Player may open blind and each next one may double it,
 * until somebody declines.
 */
abstract class DarkBetGame(s: GameSetup) : PotGame(s) {
    protected var dark = true
    protected val darkBets = mutableListOf<Pair<Int, Int>>()
    protected abstract val darkFrom: Int
    protected fun darkStake() = if (darkBets.isEmpty()) ante * 2 else darkBets.last().second * 2
    protected fun darkOptions(x: Int) = listOf(Opt("DARK", Msg("betInTheDark", darkStake()))) + Opt("SEE", Msg(if (darkBets.isEmpty()) "lookAtCards" else "dontDouble"), strong = true)
    protected fun applyDark(x: Int, opt: Opt) {
        if (opt.id == "DARK") {
            darkBets += x to darkStake()
            log("betsInTheDark", SeatRef(x), darkBets.last().second)
            val next = nextSeat(x) { !folded[it] }
            if (next != darkFrom && stack(next) >= darkStake()) { turn = next; return }
        }
        dark = false
        afterDark()
    }
    protected abstract fun afterDark()
}

/**
 * Seka: three cards counted in one suit, or alike in rank, with 33 for three Aces and 22 for two. Level best
 * hands go to a "svara": the pot stays, others may buy back in for half of it, and new cards are dealt.
 */
class SekaGame(s: GameSetup) : DarkBetGame(s) {
    override val darkFrom = nextSeat(dealer)
    private val joining = mutableListOf<Int>()
    private var joinPrice = 0
    private var svaras = 0
    init { takeAntes(); deal(s.deck) }

    private fun deal(deck: List<Card>) {
        val d = deck.toMutableList()
        hands.forEach { it.clear() }
        for (x in (1..n).map { (dealer + it) % n }) if (!folded[x]) repeat(3) { hands[x] += d.removeAt(d.size - 1) }
        turn = nextSeat(dealer) { !folded[it] }
        dark = svaras == 0 && rule("blindBets", true) && stack(turn) >= darkStake()
        if (!dark) afterDark()
    }

    override fun afterDark() {
        val from = darkBets.lastOrNull()?.first ?: dealer
        if (!startBetting(nextSeat(from) { !folded[it] })) return bettingDone()
        // A bet in the dark counts double: anyone who has looked has to put in twice as much.
        for ((x, k) in darkBets) post(x, k, k * 2)
        darkBets.clear()
    }

    private fun total(h: List<Card>): Int {
        if (h.size < 3) return 0
        fun v(c: Card) = if (c.rank == 14) 11 else minOf(c.rank, 10)
        val aces = h.count { it.rank == 14 }
        val suits = h.groupBy { it.suit }.values.maxOf { g -> g.sumOf { v(it) } }
        val alike = if (h.map { it.rank }.distinct().size == 1) h.sumOf { v(it) } else 0
        return maxOf(suits, alike, if (aces == 2) 22 else 0)
    }

    override fun bettingDone() {
        val best = standing().maxOf { total(hands[it]) }
        val tied = standing().filter { total(hands[it]) == best }
        val level = standing().map { paid[it] }.distinct().size == 1
        if (standing().size > 1) for (x in standing()) log("showsTotal", SeatRef(x), total(hands[x]))
        if (tied.size > 1 && level && rule("sekaTie", "SVARA") == "SVARA" && svaras < 8 && tied.any { stack(it) > 0 }) {
            svaras++
            bankPot()
            for (x in 0 until n) if (inPlay(x)) folded[x] = x !in tied
            log("svara", tied.map { SeatRef(it) }, pot)
            joinPrice = pot / 2
            joining += (1..n).map { (dealer + it) % n }.filter { inPlay(it) && folded[it] && stack(it) >= joinPrice }
            return askNext()
        }
        settlePots(listOf { x: Int -> total(hands[x]) })
    }

    private fun askNext() {
        if (joining.isNotEmpty()) { turn = joining[0]; return }
        bankPot()
        deal(s.deck.shuffled(s.rng))
    }

    override fun options(seat: Int) = when {
        joining.isNotEmpty() -> listOf(Opt("JOIN", Msg("joinSvara", joinPrice)), Opt("STAY", Msg("stayOut"), strong = true))
        dark -> darkOptions(seat)
        else -> bettingOptions(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when {
            joining.isNotEmpty() -> {
                joining.removeAt(0)
                if (opt.id == "JOIN") { folded[seat] = false; pay(seat, joinPrice); log("joinsSvara", SeatRef(seat), joinPrice) }
                askNext()
            }
            dark -> applyDark(seat, opt)
            else -> applyBet(seat, opt)
        }
    }

    override fun handView(viewer: Int) = if (dark) hidden(hands[viewer], viewer) else hands[viewer].sortedByDescending { it.rank }
    override fun status(viewer: Int) = if (joining.isNotEmpty()) Msg("svaraStatus", SeatRef(turn), pot) else Msg("betStatus", SeatRef(turn), pot)
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), if (folded[it]) Msg("foldedNote") else Msg("stackNote", stack(it), paid[it])) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = if (folded[seat]) emptyList<Card>() to Msg("foldedNote") else if (standing().size < 2) emptyList<Card>() to null else hands[seat] to Msg("handCounts", total(hands[seat]).toString())
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (joining.isNotEmpty()) return if (opt.id == "JOIN") 1.0 / (standing().size + 1) - 0.36 else 0.0
        if (dark) return if (opt.id == "DARK") rng.nextDouble() - 0.7 - darkBets.size * 0.1 else 0.0
        val t = total(hands[seat])
        return betValue(seat, opt, when { t >= 31 -> 0.98; t == 30 -> 0.93; t >= 26 -> 0.86; t >= 22 -> 0.76; t >= 20 -> 0.6; t >= 17 -> 0.42; else -> 0.15 }, rng)
    }
}

/**
 * Bouillotte: three cards each and one turned up. A brelan carré beats a brelan; without either, the suit with
 * the most points in everybody's cards decides, and its highest card takes the pot.
 */
class BouillotteGame(s: GameSetup) : DarkBetGame(s) {
    override val darkFrom = nextSeat(dealer)
    private val stock = mutableListOf<Card>()
    private var turned: Card? = null
    private var again = false
    init { takeAntes(); if (stack(dealer) > 0 && inPlay(dealer)) pay(dealer, ante); deal(s.deck) }

    private fun deal(deck: List<Card>) {
        hands.forEach { it.clear() }
        stock.clear()
        // Twenty cards for four, no Queens for three, Jacks added for five.
        stock += deck.filter { c -> c.rank in setOf(14, 13, 9, 8) || c.rank == 12 && liveSeats.size != 3 || c.rank == 11 && liveSeats.size == 5 }
        dealFrom(stock, 3)
        turned = stock.removeAt(stock.size - 1)
        again = false
        turn = darkFrom
        dark = rule("blindBets", true) && stack(turn) >= darkStake()
        if (!dark) afterDark()
    }

    override fun afterDark() {
        log("turnsUpCard", turned!!)
        if (!startBetting(nextSeat(darkBets.lastOrNull()?.first ?: dealer) { !folded[it] })) return bettingDone()
        for ((x, k) in darkBets) post(x, k)
        darkBets.clear()
    }

    override fun bettingDone() {
        if (standing().size > 1 && standing().any { stack(it) > 0 }) {
            if (!raised && toCall == 0 && !again) {
                // Nobody opened: the pot stays, everybody antes again and new cards are dealt.
                log("nobodyOpens")
                bankPot()
                takeAntes()
                return deal(s.deck.shuffled(s.rng))
            }
            // Three or more who are all level bet once more before showing.
            if (!again && standing().size > 2) { again = true; if (startBetting(nextSeat(dealer) { !folded[it] })) return }
        }
        val shown = standing().size > 1
        settlePots(listOf { x: Int -> score(x) })
        if (!shown) return
        for (x in standing()) if (brelan(x) > 0) {
            val k = brelan(x) * ante
            log(if (brelan(x) == 2) "brelanCarre" else "brelanPaid", SeatRef(x), k)
            for (o in liveSeats) if (o != x) minOf(k, (s.stacks[o] + points[o]).toInt()).let { points[o] -= it; points[x] += it }
        }
    }

    private fun brelan(x: Int) = if (hands[x].map { it.rank }.distinct().size != 1) 0 else if (hands[x][0].rank == turned!!.rank) 2 else 1
    private fun pip(c: Card) = if (c.rank == 14) 11 else minOf(c.rank, 10)

    private fun score(x: Int): Int {
        if (brelan(x) > 0) return 10_000_000 * brelan(x) + hands[x][0].rank
        val all = hands.flatten() + turned!!
        // The strongest suit first; if nobody still in holds it, the next one decides.
        val order = all.groupBy { it.suit }.entries.sortedWith(compareByDescending<Map.Entry<String, List<Card>>> { e -> e.value.sumOf { pip(it) } }.thenBy { it.key })
        return order.fold(0) { a, e -> a * 16 + (hands[x].filter { it.suit == e.key }.maxOfOrNull { it.rank } ?: 0) }
    }

    override fun options(seat: Int) = if (dark) darkOptions(seat) else bettingOptions(seat)
    override fun apply(seat: Int, opt: Opt) = if (dark) applyDark(seat, opt) else applyBet(seat, opt)
    override fun handView(viewer: Int) = if (dark) hidden(hands[viewer], viewer) else hands[viewer].sortedByDescending { it.rank }
    override fun table(viewer: Int) = listOfNotNull(turned?.let { if (dark) faceDown(99, it) else it })
    override fun status(viewer: Int) = Msg("betStatus", SeatRef(turn), pot)
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), if (folded[it]) Msg("foldedNote") else Msg("stackNote", stack(it), paid[it])) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to if (folded[seat]) Msg("foldedNote") else null
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (dark) return if (opt.id == "DARK") rng.nextDouble() - 0.75 - darkBets.size * 0.1 else 0.0
        val h = hands[seat]
        val suited = h.groupBy { it.suit }.values.maxOf { g -> g.sumOf { pip(it) } + (if (g.any { it.rank == 14 }) 8 else 0) + if (g[0].suit == turned!!.suit) pip(turned!!) / 2 else 0 }
        return betValue(seat, opt, if (brelan(seat) > 0) 0.97 else ((suited - 8) / 38.0).coerceIn(0.1, 0.9), rng)
    }
}

/** The card that beats everything in Truco down to the Fours. */
internal fun trucoPower(c: Card): Int = when {
    c.rank == 1 && c.suit == "SWORDS" -> 14
    c.rank == 1 && c.suit == "BATONS" -> 13
    c.rank == 7 && c.suit == "SWORDS" -> 12
    c.rank == 7 && c.suit == "COINS" -> 11
    c.rank <= 3 -> if (c.rank == 1) 8 else c.rank + 7
    else -> when (c.rank) { 10 -> 7; 9 -> 6; 8 -> 5; 7 -> 4; 6 -> 3; 5 -> 2; else -> 1 }
}

/**
 * Argentine Truco: best of three tricks, with Truco, Retruco and Vale Cuatro raising the hand, Envido (and with
 * the house rule Flor) settled before the second trick. Six Players alternate team Deals with "pica-pica",
 * three separate duels between opposite Seats.
 */
class TrucoGame(s: GameSetup) : TableGame(s) {
    private val need = rule("matchTarget", 30)
    private val flor = rule("florEnabled", false)
    override val teams = if (n % 2 == 0 && n > 2) listOf((0 until n step 2).toList(), (1 until n step 2).toList()) else null
    private fun side(x: Int) = if (n % 2 == 0) x % 2 else x
    private fun total(sd: Int) = (0 until n).first { side(it) == sd }.let { s.scores[it] + points[it] }

    private val dealt: List<List<Card>>
    private val duels = ArrayDeque<List<Int>>()
    private var here = listOf<Int>()
    private var mano = 0
    private val trick = mutableListOf<Pair<Int, Card>>()
    private var last = listOf<Pair<Int, Card>>()
    /** Side that took each trick; -1 for a level one. */
    private val results = mutableListOf<Int>()
    private var level = 1
    /** The side that may raise next, or -1 while either may. */
    private var holder = -1
    private var truco = -1
    private var sung = false
    /** Bids of the running Envido auction: 2 envido, 3 real envido, 0 falta envido. */
    private val envido = mutableListOf<Int>()
    private var envidoBy = -1
    private var florBy = -1
    private var florStep = 0
    private val leads = mutableListOf<Int>()
    /** Where play goes on once a call is settled. */
    private var resume = 0

    init {
        dealFrom(s.deck.toMutableList(), 3)
        dealt = hands.map { it.toList() }
        val late = (0 until n).any { s.scores[it] >= need * 5 / 6 }
        if (n == 6 && s.dealNumber % 2 == 0 && rule("picaPica", true) && !late) for (i in 1..3) duels += listOf((dealer + i) % 6, (dealer + i + 3) % 6)
        else duels += (1..n).map { (dealer + it) % n }
        nextDuel()
    }

    private fun nextDuel() {
        if (duels.isEmpty()) { over = true; return }
        here = duels.removeFirst()
        mano = here[0]
        turn = mano
        trick.clear(); last = emptyList(); results.clear(); envido.clear(); leads.clear()
        level = 1; holder = -1; truco = -1; sung = false; envidoBy = -1; florBy = -1; florStep = 0
        if (here.size == 2 && n == 6) log("picaPica", SeatRef(here[0]), SeatRef(here[1]))
    }

    private fun after(x: Int, ok: (Int) -> Boolean = { true }): Int {
        val i = here.indexOf(x)
        return (1..here.size).map { here[(i + it) % here.size] }.first(ok)
    }
    private fun rival(x: Int) = after(x) { side(it) != side(x) }

    private fun score(sd: Int, k: Int, why: String): Boolean {
        for (x in 0 until n) if (side(x) == sd) points[x] += k
        log(why, (0 until n).filter { side(it) == sd && (it in here || teams != null) }.map { SeatRef(it) }, k)
        if (total(sd) < need) return false
        champion = (0 until n).first { side(it) == sd }
        over = true
        return true
    }

    private fun pip(c: Card) = if (c.rank >= 8) 0 else c.rank
    private fun envidoOf(x: Int): Int = dealt[x].groupBy { it.suit }.values.maxOf { g -> if (g.size < 2) pip(g[0]) else 20 + g.map { pip(it) }.sortedDescending().take(2).sum() }
    private fun hasFlor(x: Int) = flor && dealt[x].map { it.suit }.distinct().size == 1
    private fun florOf(x: Int) = 20 + dealt[x].sumOf { pip(it) }
    private fun falta() = (need - (here.map { side(it) }.distinct().maxOf { total(it) })).coerceAtLeast(1)

    private fun mayEnvido(x: Int) = rule("envidoEnabled", true) && !sung && results.isEmpty() && trick.none { it.first == x } && !(flor && hasFlor(x))
    private fun envidoBids(): List<Opt> = buildList {
        if (0 in envido) return@buildList
        if (3 !in envido && envido.count { it == 2 } < 2) add(Opt("ENVIDO:2", Msg("envidoCall")))
        if (3 !in envido) add(Opt("ENVIDO:3", Msg("realEnvido")))
        add(Opt("ENVIDO:0", Msg("faltaEnvido")))
    }

    override fun options(seat: Int): List<Opt> = when {
        florBy >= 0 -> when (florStep) {
            1 -> listOf(Opt("FLOR:SHOW", Msg("florCall"), strong = true), Opt("FLOR:LESS", Msg("florLess")), Opt("FLOR:CONTRA", Msg("contraflor")), Opt("FLOR:REST", Msg("contraflorResto")))
            else -> listOf(Opt("FLOR:YES", Msg("quiero"), strong = true), Opt("FLOR:LESS", Msg("florLess")))
        }
        envido.isNotEmpty() -> listOf(Opt("QUIERO", Msg("quiero"), strong = true), Opt("NO", Msg("noQuiero"))) + envidoBids() + (if (hasFlor(seat)) listOf(Opt("FLOR", Msg("florCall"))) else emptyList())
        truco >= 0 -> listOf(Opt("QUIERO", Msg("quiero"), strong = true), Opt("NO", Msg("noQuiero"))) +
            (if (level < 3) listOf(Opt("TRUCO", Msg("trucoCall${level + 2}"))) else emptyList()) +
            // "Envido comes first": it may still answer a Truco called in the first trick.
            (if (mayEnvido(seat)) envidoBids() else emptyList()) + (if (hasFlor(seat) && !sung && results.isEmpty() && trick.none { it.first == seat }) listOf(Opt("FLOR", Msg("florCall"))) else emptyList())
        else -> hands[seat].map { Opt("CARD:${it.id}", Msg("playCard", it), listOf(it), button = false) } +
            (if (level < 4 && (holder < 0 || holder == side(seat))) listOf(Opt("TRUCO", Msg("trucoCall${level + 1}"))) else emptyList()) +
            (if (mayEnvido(seat)) envidoBids() else emptyList()) +
            (if (hasFlor(seat) && !sung && results.isEmpty() && trick.none { it.first == seat }) listOf(Opt("FLOR", Msg("florCall"))) else emptyList()) +
            Opt("FOLD", Msg("toTheDeck"))
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "CARD" -> play(seat, opt.cards[0])
            "FOLD" -> { log("goesToDeck", SeatRef(seat)); endHand(side(rival(seat)), level) }
            "TRUCO" -> {
                if (truco >= 0) level++ else if (envidoBy < 0) resume = seat
                truco = seat
                log("trucoSaid${level + 1}", SeatRef(seat))
                turn = rival(seat)
            }
            "ENVIDO" -> {
                if (envido.isEmpty() && truco < 0) resume = seat
                envido += opt.id.substringAfter(':').toInt()
                envidoBy = seat
                log(when (envido.last()) { 2 -> "saysEnvidoCall"; 3 -> "saysRealEnvido"; else -> "saysFaltaEnvido" }, SeatRef(seat))
                turn = rival(seat)
            }
            "QUIERO" -> {
                log("saysQuiero", SeatRef(seat))
                if (envido.isEmpty()) { level++; holder = side(seat); truco = -1; turn = resume; return }
                val worth = if (envido.last() == 0) falta() else envido.sum()
                // Level counts go to whoever sits nearer to mano.
                val best = here.maxOf { envidoOf(it) }
                val w = here.first { envidoOf(it) == best }
                log("envidoShown", SeatRef(w), best)
                if (!score(side(w), worth, "scoresEnvido")) endSong()
            }
            "NO" -> {
                log("saysNoQuiero", SeatRef(seat))
                if (envido.isEmpty()) return endHand(side(truco), level)
                val worth = envido.dropLast(1).sum().coerceAtLeast(1)
                if (!score(side(envidoBy), worth, "scoresEnvido")) endSong()
            }
            "FLOR" -> florStepOf(seat, opt.id.substringAfter(':', ""))
        }
    }

    private fun florStepOf(seat: Int, what: String) {
        val foe = here.firstOrNull { side(it) != side(if (florBy >= 0) florBy else seat) && hasFlor(it) }
        fun showdown(k: Int) {
            val best = here.filter { hasFlor(it) }.maxOf { florOf(it) }
            val w = here.first { hasFlor(it) && florOf(it) == best }
            log("florShown", SeatRef(w), best)
            if (!score(side(w), k, "scoresFlor")) endSong()
        }
        when (what) {
            "" -> {
                if (envido.isEmpty() && truco < 0) resume = seat
                log("saysFlor", SeatRef(seat))
                envido.clear()
                florBy = seat
                if (foe == null) { if (!score(side(seat), 3 * here.count { side(it) == side(seat) && hasFlor(it) }, "scoresFlor")) endSong() } else { florStep = 1; turn = foe }
            }
            "SHOW" -> { log("saysFlor", SeatRef(seat)); showdown(6) }
            "LESS" -> { log("saysFlorLess", SeatRef(seat)); if (!score(side(if (florStep == 1) florBy else rival(seat)), if (florStep == 3) 6 else 4, "scoresFlor")) endSong() }
            "CONTRA", "REST" -> { florStep = if (what == "CONTRA") 2 else 3; log(if (what == "CONTRA") "saysContraflor" else "saysContraflorResto", SeatRef(seat)); turn = florBy }
            else -> { log("saysQuiero", SeatRef(seat)); showdown(if (florStep == 3) falta() + 6 else 9) }
        }
    }

    /** Envido or Flor is settled; a Truco called before it still wants its answer. */
    private fun endSong() {
        sung = true
        envido.clear()
        envidoBy = -1
        florBy = -1
        florStep = 0
        turn = if (truco >= 0) rival(truco) else resume
    }

    private fun play(seat: Int, c: Card) {
        if (trick.isEmpty()) last = emptyList()
        take(seat, listOf(c))
        trick += seat to c
        log("playsCard", SeatRef(seat), c)
        if (trick.size < here.size) { turn = after(seat); return }
        val top = trick.maxOf { trucoPower(it.second) }
        val best = trick.filter { trucoPower(it.second) == top }
        val sides = best.map { side(it.first) }.distinct()
        results += if (sides.size == 1) sides[0] else -1
        turn = best[0].first
        if (sides.size == 1) log("winsTrick", SeatRef(turn)) else log("trickSpoiled")
        last = trick.toList()
        finishTrick(last, if (sides.size == 1) turn else null)
        trick.clear()
        val first = results.firstOrNull { it >= 0 }
        val w = results.filter { it >= 0 }.groupingBy { it }.eachCount().entries.firstOrNull { it.value >= 2 }?.key
        when {
            w != null -> endHand(w, level)
            // After a level trick the first trick won settles it; three level ones go to mano.
            first != null && -1 in results -> endHand(first, level)
            results.size == 3 -> endHand(first ?: side(mano), level)
        }
    }

    private fun endHand(sd: Int, k: Int) { if (!score(sd, k, "winsHandFor")) nextDuel() }

    override val target: Int? get() = need
    override fun mayAct(seat: Int) = seat == turn
    override fun table(viewer: Int) = trick.map { it.second }
    override fun status(viewer: Int) = when {
        florBy >= 0 -> Msg("florStatus", SeatRef(turn))
        envido.isNotEmpty() -> Msg("envidoStatus", SeatRef(turn), if (envido.last() == 0) falta() else envido.sum())
        truco >= 0 -> Msg("trucRaise", SeatRef(turn), level + 1)
        else -> Msg("trucStatus", SeatRef(turn), level)
    }
    override fun rows(viewer: Int) = here.map { x -> SeatRow(x, trick.ifEmpty { last }.filter { it.first == x }.map { it.second }, Msg("tricksNote", results.count { it == side(x) })) }

    private fun strength(x: Int): Double {
        val left = hands[x].map { trucoPower(it) }.sortedDescending()
        val on = trick.firstOrNull { it.first == x }?.let { trucoPower(it.second) }
        val cards = (left + listOfNotNull(on)).sortedDescending().take(2)
        val base = if (cards.isEmpty()) 0.4 else cards.average() / 13.0
        return (base + results.sumOf { r -> if (r == side(x)) 0.22 else if (r >= 0) -0.22 else 0.0 }).coerceIn(0.0, 1.0)
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val bluff = if (rng.nextInt(14) == 0) 0.25 else 0.0
        val p = strength(seat) + bluff
        val e = (envidoOf(seat) - 20) / 13.0
        return when (opt.id.substringBefore(':')) {
            "CARD" -> {
                val c = trucoPower(opt.cards[0])
                val top = trick.maxByOrNull { trucoPower(it.second) }
                if (top == null) (if (results.isEmpty()) -kotlin.math.abs(c - 10) * 0.04 else c * 0.05) + 0.5
                else if (side(top.first) == side(seat) && trucoPower(top.second) >= 9) 0.5 - c * 0.05
                else if (c > trucoPower(top.second)) 1.0 - c * 0.03 else if (c == trucoPower(top.second)) 0.55 else 0.4 - c * 0.05
            }
            "TRUCO" -> (p - 0.72 - level * 0.05) * 6
            "ENVIDO" -> when (opt.id) { "ENVIDO:2" -> (e + bluff - 0.52) * 6 - envido.size; "ENVIDO:3" -> (e - 0.68) * 6 - envido.size; else -> if (e > 0.92) 1.5 else -5.0 }
            "QUIERO" -> if (envido.isEmpty()) (p - 0.45 - level * 0.05) * 5 else (e - 0.45 - (if (envido.last() == 0) 0.35 else envido.sum() * 0.03)) * 5
            "FLOR" -> when (opt.id) { "FLOR", "FLOR:SHOW" -> 4.0; "FLOR:YES" -> (florOf(seat) - 29) / 2.0; "FLOR:CONTRA" -> if (florOf(seat) >= 33) 5.0 else 0.0; "FLOR:REST" -> if (florOf(seat) >= 37) 6.0 else -5.0; else -> 1.0 }
            "FOLD" -> -6.0
            else -> 0.0
        }
    }
}

/** Blackjack against the house, or against each Player in turn holding the bank by the dealer's fixed rules. */
class BlackjackGame(s: GameSetup) : BankingGame(s, seatBank = s.rules.boolRule("rotatingPlayerBanker", false) && (0 until s.seatCount).count { it !in s.sittingOut } > 1) {
    private class Box(val cards: MutableList<Card>, var bet: Int, var done: Boolean = false, var doubled: Boolean = false)

    private val stock = s.deck.toMutableList()
    private val house = mutableListOf<Card>()
    private val boxes = List(n) { mutableListOf<Box>() }
    private val insured = IntArray(n)
    private val gaveUp = BooleanArray(n)
    private var insuring = false
    private var shown = false
    private val order = mutableListOf<Int>()
    override val cover get() = 2
    init { startStakes() }

    private fun draw() = stock.removeAt(stock.size - 1)
    private fun v(c: Card) = if (c.rank == 14) 11 else minOf(c.rank, 10)
    private fun total(h: List<Card>): Int { var t = h.sumOf { v(it) }; var a = h.count { it.rank == 14 }; while (t > 21 && a-- > 0) t -= 10; return t }
    private fun soft(h: List<Card>) = h.any { it.rank == 14 } && h.sumOf { if (it.rank == 14) 1 else v(it) } + 10 <= 21
    private fun natural(x: Int) = boxes[x].size == 1 && boxes[x][0].cards.size == 2 && total(boxes[x][0].cards) == 21
    private fun free(x: Int) = money(x) - boxes[x].sumOf { it.bet } - insured[x]

    override fun dealHands() {
        for (x in players) if (stake[x] > 0) { boxes[x] += Box(mutableListOf(draw(), draw()), stake[x]); order += x }
        house += draw()
        house += draw()
        if (order.isEmpty()) { over = true; return }
        order.sortBy { (it - dealer - 1 + n) % n }
        sync()
        log("dealerShows", house[0])
        if (house[0].rank == 14 && rule("insurance", true)) { insuring = true; turn = order[0] } else peek()
    }

    /** The hand area shows the box being played. */
    private fun sync() { for (x in order) { hands[x].clear(); hands[x] += (boxes[x].firstOrNull { !it.done } ?: boxes[x].last()).cards } }

    /** With an Ace or a ten showing the dealer checks for a natural before anybody plays. */
    private fun peek() {
        insuring = false
        if (total(house) == 21) return finish()
        for (x in order) if (natural(x)) { boxes[x][0].done = true; log("natural", SeatRef(x)) }
        go()
    }

    private fun go() {
        sync()
        val x = order.firstOrNull { o -> boxes[o].any { !it.done } }
        if (x != null) { turn = x; return }
        // The dealer only draws when somebody is still in with an ordinary hand.
        if (order.any { o -> !gaveUp[o] && !natural(o) && boxes[o].any { total(it.cards) <= 21 } })
            while (total(house) < 17 || total(house) == 17 && soft(house) && rule("dealerHitsSoft17", false)) house += draw()
        finish()
    }

    override fun options(seat: Int): List<Opt> {
        if (staking) return stakeOptions(seat)
        if (insuring) return listOf(Opt("NOINSURE", Msg("noInsurance"), strong = true)) + (stake[seat] / 2).let { k -> if (k in 1..free(seat)) listOf(Opt("INSURE", Msg("takeInsurance", k))) else emptyList() }
        val b = boxes[seat].first { !it.done }
        return buildList {
            add(Opt("HIT", Msg("hit")))
            add(Opt("STAND", Msg("stand"), strong = true))
            if (b.cards.size == 2) {
                val can = free(seat) >= b.bet && (banker < 0 || money(banker) >= 0)
                if (can) add(Opt("DOUBLE", Msg("doubleDown", b.bet)))
                if (can && v(b.cards[0]) == v(b.cards[1]) && boxes[seat].size < 4) add(Opt("SPLIT", Msg("splitPair", b.bet)))
                if (boxes[seat].size == 1 && rule("surrenderEnabled", true)) add(Opt("SURRENDER", Msg("surrender")))
            }
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        if (staking) return applyStake(seat, opt)
        if (insuring) {
            if (opt.id == "INSURE") { insured[seat] = stake[seat] / 2; log("takesInsurance", SeatRef(seat), insured[seat]) }
            val i = order.indexOf(seat) + 1
            if (i < order.size) turn = order[i] else peek()
            return
        }
        val b = boxes[seat].first { !it.done }
        when (opt.id) {
            "HIT" -> { b.cards += draw(); log("drawsCard", SeatRef(seat), b.cards.last()); if (total(b.cards) >= 21) b.done = true }
            "STAND" -> { b.done = true; log("stands", SeatRef(seat)) }
            "DOUBLE" -> { b.bet *= 2; b.doubled = true; b.cards += draw(); b.done = true; log("doublesDown", SeatRef(seat), b.cards.last()) }
            "SPLIT" -> {
                val aces = b.cards[0].rank == 14
                val two = Box(mutableListOf(b.cards.removeAt(1), draw()), b.bet)
                b.cards += draw()
                boxes[seat].add(boxes[seat].indexOf(b) + 1, two)
                log("splitsPair", SeatRef(seat))
                // Split Aces get one card each.
                for (x in listOf(b, two)) if (aces || total(x.cards) == 21) x.done = true
            }
            else -> { gaveUp[seat] = true; b.done = true; log("surrenders", SeatRef(seat)) }
        }
        if (total(b.cards) > 21) log("busts", SeatRef(seat), total(b.cards))
        go()
    }

    private fun finish() {
        shown = true
        val d = total(house)
        val dealerNatural = house.size == 2 && d == 21
        log("dealerHas", house.toList(), d)
        val six = rule("blackjackPayout", "3:2") == "6:5"
        // Collect first, so that a Seat holding the bank can pay out what it takes in.
        val due = order.map { x ->
            x to boxes[x].sumOf { b ->
                val t = total(b.cards)
                when {
                    gaveUp[x] -> -(b.bet + 1) / 2
                    natural(x) -> if (dealerNatural) 0 else if (six) b.bet * 6 / 5 else b.bet * 3 / 2
                    dealerNatural || t > 21 -> -b.bet
                    d > 21 || t > d -> b.bet
                    t < d -> -b.bet
                    else -> 0
                }
            } + if (dealerNatural) insured[x] * 2 else -insured[x]
        }.sortedBy { it.second }
        for ((x, k) in due) pay(x, if (banker >= 0) minOf(k, maxOf(money(banker), 0)) else k)
        over = true
    }

    override fun table(viewer: Int) = if (house.isEmpty()) emptyList() else if (shown) house.toList() else listOf(house[0], faceDown(900, house[1]))
    override fun status(viewer: Int) = when {
        staking -> Msg("stakeStatus", SeatRef(turn))
        insuring -> Msg("insuranceStatus", SeatRef(turn))
        else -> Msg("blackjackStatus", SeatRef(turn), boxes[turn].firstOrNull { !it.done }?.let { total(it.cards) } ?: 0)
    }
    override fun rows(viewer: Int) = liveSeats.map { x -> SeatRow(x, boxes[x].flatMap { it.cards }, if (boxes[x].isEmpty()) stakeNote(x) else Msg("boxNote", boxes[x].joinToString(" / ") { "${total(it.cards)}" }, boxes[x].sumOf { it.bet })) }
    override fun decidingCards() = if (house.isEmpty()) null else listOf(Msg("dealerHand", total(house)) to house.toList())
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = boxes[seat].flatMap { it.cards } to if (boxes[seat].isEmpty()) null else Msg("handCounts", boxes[seat].joinToString(" / ") { "${total(it.cards)}" })

    /** Basic strategy, near enough. */
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (staking) return stakeValue(seat, opt, rng)
        if (insuring) return if (opt.id == "NOINSURE") 1.0 else 0.0
        val b = boxes[seat].first { !it.done }
        val t = total(b.cards)
        val d = v(house[0])
        val soft = soft(b.cards)
        val r = v(b.cards[0])
        val split = when (r) { 11, 8 -> true; 9 -> d != 7 && d < 10; 7 -> d <= 7; 6, 2, 3 -> d in 2..6; else -> false }
        val best = when {
            options(seat).any { it.id == "SPLIT" } && split -> "SPLIT"
            !soft && options(seat).any { it.id == "SURRENDER" } && (t == 16 && d >= 9 || t == 15 && d == 10) -> "SURRENDER"
            options(seat).any { it.id == "DOUBLE" } && (!soft && (t == 11 || t == 10 && d <= 9 || t == 9 && d in 3..6) || soft && t in 16..18 && d in 4..6) -> "DOUBLE"
            soft -> if (t <= 17 || t == 18 && d >= 9) "HIT" else "STAND"
            t <= 11 || t == 12 && d !in 4..6 || t in 13..16 && d >= 7 -> "HIT"
            else -> "STAND"
        }
        return if (opt.id == best) 3.0 else 0.0
    }
}

private val pokerKeeps = setOf("bankruptcyMode")
private fun ante(vararg v: Int) = GameRules.pick("ante", v[0], v.toList().sorted(), "Ante", "Play-Chips each Player pays in before the Deal.")
private val blindBets = GameRules.flag("blindBets", true, "Bets In The Dark", "Before anyone looks, the first Player may bet unseen and each next one may double it.")
private val limits = GameRules.pick("bettingLimit", "NO_LIMIT", listOf("NO_LIMIT", "POT_LIMIT", "FIXED_LIMIT"), "Betting Structure", "How much a Player may bet or raise.")

internal val vyingPokerGames: Map<String, GameSpec> = mapOf(
    "teen-patti" to GameSpec(chips = true, keeps = pokerKeeps, drops = setOf("holeCardsPerSeat", "communitySchedule", "rankingSystem"), houseRules = listOf(ante(5, 1, 10, 25),
        GameRules.flag("sideShows", true, "Side Shows", "Once everyone left has looked, a Player may ask the one before to compare hands in private."),
        GameRules.flag("aceLowRunTop", false, "A-2-3 Is The Best Run", "On: A-2-3 beats A-K-Q. Off: A-K-Q is best and A-2-3 second."),
        GameRules.pick("potLimit", 1024, listOf(0, 256, 1024), "Pot Limit", "Everybody shows once the pot reaches this many antes. 0 sets no limit."))) { ThreeCardStakeGame(it, false) },
    "three-card-brag" to GameSpec(chips = true, keeps = pokerKeeps, drops = setOf("holeCardsPerSeat", "blindBettingHalf"), houseRules = listOf(ante(5, 1, 10, 25),
        GameRules.flag("aceLowRunTop", true, "A-2-3 Is The Best Run", "On: A-2-3 beats A-K-Q. Off: A-K-Q is best and A-2-3 second."))) { ThreeCardStakeGame(it, true) },
    "seka-three-card" to GameSpec(chips = true, keeps = pokerKeeps, drops = setOf("holeCardsPerSeat", "communitySchedule", "svaraSplitTie"), houseRules = listOf(limits, GameRules.pick("maxRaises", 3, listOf(3, 5, 9), "Raises Per Round", "How often a bet may be raised before everyone has to call or fold."), ante(5, 1, 10, 25), blindBets,
        GameRules.pick("sekaTie", "SVARA", listOf("SVARA", "SPLIT"), "Level Hands", "Svara: the pot stays and new cards are dealt; others may buy in for half the pot. Split: the pot is shared."))) { SekaGame(it) },
    "bouillotte" to GameSpec(chips = true, deck = { _, _ -> "stripped-32" }, keeps = pokerKeeps, drops = setOf("holeCardsPerSeat", "communityCards"), houseRules = listOf(limits, ante(5, 1, 10, 25), blindBets)) { BouillotteGame(it) },
    "truco" to GameSpec(drops = setOf("holeCardsPerSeat"), houseRules = listOf(GameRules.target(30, 15, 24, 30),
        GameRules.flag("envidoEnabled", true, "Envido", "Bets on the best two cards of one suit, settled in the first trick."),
        GameRules.flag("florEnabled", false, "Flor", "Three cards of one suit score three points and stop the Envido."),
        GameRules.flag("picaPica", true, "Pica-Pica", "With six Players every other Deal is played as three duels between opposite Seats."))) { TrucoGame(it) },
    "blackjack" to GameSpec(chips = true, packs = { r, _ -> r.intRule("deckCopies", 6) }, keeps = pokerKeeps, houseRules = listOf(GameRules.pick("ante", 5, listOf(5, 10, 25), "Table Stake", "The smallest bet; Players choose up to twenty times as much."),
        GameRules.pick("deckCopies", 6, listOf(1, 2, 6), "Packs", "How many packs are shuffled together."),
        GameRules.pick("blackjackPayout", "3:2", listOf("3:2", "6:5"), "Blackjack Natural Payout", "Natural 21 payout ratio (3:2 vs 6:5)."),
        GameRules.flag("dealerHitsSoft17", false, "Dealer Hits Soft 17", "The dealer draws on a 17 that counts an Ace as 11."),
        GameRules.flag("insurance", true, "Insurance", "When the dealer shows an Ace, half the stake may be bet on a natural at 2 to 1."),
        GameRules.flag("surrenderEnabled", true, "Surrender", "Give up the first two cards for half the stake."),
        GameRules.flag("rotatingPlayerBanker", false, "Players Hold The Bank", "Each Player in turn is the bank instead of the house."))) { BlackjackGame(it) }
)
