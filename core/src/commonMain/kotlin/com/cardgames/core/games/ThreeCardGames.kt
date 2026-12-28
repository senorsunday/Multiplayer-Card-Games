package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** How the Ace may stand in a run of three: both ways, and which end counts more. */
internal enum class RunTop { ACE_THREE, ACE_KING }

/**
 * A three-card hand as one number: high card, pair, flush, run, suited run and three of a kind, in that order. With
 * [RunTop.ACE_THREE] A-2-3 is the best run and three Threes the best triple, as in British Brag; otherwise A-K-Q leads and A-2-3 follows.
 */
internal fun threeRank(h: List<Card>, top: RunTop): Int {
    val r = h.map { it.rank }.sortedDescending()
    val suited = h.map { it.suit }.distinct().size == 1
    val small = r == listOf(14, 3, 2)
    val run = small || r[0] == r[1] + 1 && r[1] == r[2] + 1
    // Twice the top card, so that A-2-3 can stand between two other runs.
    val runTop = if (small) (if (top == RunTop.ACE_THREE) 29 else 27) else r[0] * 2
    fun v(kind: Int, a: Int, b: Int = 0, c: Int = 0) = kind * 8192 + a * 256 + b * 16 + c
    return when {
        r[0] == r[2] -> v(5, if (top == RunTop.ACE_THREE && r[0] == 3) 15 else r[0])
        run -> v(if (suited) 4 else 3, runTop)
        suited -> v(2, r[0], r[1], r[2])
        r[0] == r[1] -> v(1, r[0], r[2])
        r[1] == r[2] -> v(1, r[1], r[0])
        else -> v(0, r[0], r[1], r[2])
    }
}
internal fun threeName(rank: Int) = Msg("three${listOf("High", "Pair", "Colour", "Run", "RunningFlush", "Prial")[rank / 8192]}")

private fun lastChance(s: GameSetup) = if (s.rules.boolRule("onTheCounty", true)) 1 else 0

/** Three-card games where the worst hand costs a life, with one last chance after the last life when the rule is on. */
abstract class ThreeCardLives(s: GameSetup) : LivesGame(s, s.rules.intRule("lives", 3) + lastChance(s)) {
    private val spare = lastChance(s)
    protected fun note(x: Int) = if (spare == 1 && lives.left[x] == 1) Msg("onTheCounty") else Msg("livesLeft", (lives.left[x] - spare).coerceAtLeast(0))
    override val target: Int? get() = null
}

/**
 * Commerce: trade cards with a widow that grows by one every round, until two Players have knocked or everybody has had as
 * many turns as there are Players.
 */
class CommerceGame(s: GameSetup) : ThreeCardLives(s) {
    private enum class Step { BLIND, TRADE, PICK }

    private val stock = s.deck.toMutableList()
    private val widow = mutableListOf<Card>()
    private val given = mutableListOf<Card>()
    private val got = mutableListOf<Card>()
    private val still = BooleanArray(n)
    private var knocks = 0
    private var round = 1
    private var step = Step.BLIND
    private var pouncer = -1
    private val chief = if (inPlay(dealer)) dealer else nextSeat(dealer, -1)

    init { dealFrom(stock, 3); repeat(3) { widow += stock.removeAt(stock.size - 1) }; turn = chief }

    private fun pip(c: Card) = if (c.rank == 14) 11 else minOf(c.rank, 10)
    private fun worth(h: List<Card>): Int {
        val r = h.map { it.rank }.sortedDescending()
        val suited = h.map { it.suit }.distinct().size == 1
        val sum = h.sumOf { pip(it) }
        val high = r[0] * 225 + r[1] * 15 + r[2]
        fun v(kind: Int, a: Int, b: Int = 0) = kind * 1_000_000 + a * 5000 + b
        val small = r == listOf(14, 3, 2)
        val pair = if (r[0] == r[1]) r[0] to r[2] else if (r[1] == r[2]) r[1] to r[0] else null
        return when {
            r[0] == r[2] -> v(4, r[0])
            suited && (small || r[0] == r[1] + 1 && r[1] == r[2] + 1) -> v(3, if (small) 3 else r[0])
            suited -> v(2, sum, high)
            pair != null && rule("pairsCount", true) -> v(1, pair.first, pair.second)
            else -> v(0, sum, high)
        }
    }
    private fun name(h: List<Card>) = Msg("commerce${listOf("Point", "Pair", "Flush", "Sequence", "Tricon")[worth(h) / 1_000_000]}")

    override fun options(seat: Int): List<Opt> = when (step) {
        Step.BLIND -> listOf(Opt("KEEP", Msg("keepHand"), strong = true), Opt("BLIND", Msg("swapUnseen")))
        Step.TRADE -> buildList {
            fourth(seat)?.let { add(Opt("POUNCE:${it.id}", Msg("pounceOn", it), strong = true)) }
            add(Opt("KNOCK", Msg("knock"), strong = true))
            for (m in 1..7) hands[seat].filterIndexed { i, _ -> m shr i and 1 == 1 }.let { add(Opt("GIVE:$m", Msg("offerWidow", it), it, button = false)) }
        }
        Step.PICK -> widow.map { Opt("TAKE:${it.id}", Msg("takeCard", it)) } + if (got.isEmpty()) listOf(Opt("BACK", Msg("back"))) else emptyList()
    }
    private fun fourth(x: Int): Card? = if (rule("pounceEnabled", false) && hands[x].map { it.rank }.distinct().size == 1) widow.firstOrNull { it.rank == hands[x][0].rank } else null

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "KEEP" -> begin()
            "BLIND" -> { val h = hands[seat].toList(); hands[seat].clear(); hands[seat] += widow; widow.clear(); widow += h; log("swapsHand", SeatRef(seat)); begin() }
            "POUNCE" -> { pouncer = seat; widow.remove(fourth(seat)!!.also { log("takesCard", SeatRef(seat), it) }); showdown() }
            "KNOCK" -> { still[seat] = true; knocks++; log("knocks", SeatRef(seat)); if (knocks == 2) showdown() else next(seat) }
            "GIVE" -> { given += opt.cards; take(seat, opt.cards); step = Step.PICK }
            "BACK" -> { hands[seat] += given; given.clear(); step = Step.TRADE }
            else -> {
                val c = widow.first { it.id == opt.id.substringAfter(':').toInt() }
                widow.remove(c)
                got += c
                if (got.size < given.size) return
                hands[seat] += got
                widow += given
                log("swapsFor", SeatRef(seat), given.toList(), got.toList())
                // Changing the whole hand at once is allowed only once and ends one's trading.
                if (got.size == 3) still[seat] = true
                given.clear()
                got.clear()
                step = Step.TRADE
                next(seat)
            }
        }
    }

    private fun begin() { step = Step.TRADE; log("widowIs", widow.toList()); turn = nextSeat(chief) }
    private fun next(seat: Int) {
        var x = seat
        do {
            if (x == chief) {
                if (round == liveSeats.size || liveSeats.all { still[it] }) return showdown()
                round++
                widow += stock.removeAt(stock.size - 1)
                log("widowGrows", widow.last())
            }
            x = nextSeat(x)
        } while (still[x])
        turn = x
    }

    private fun showdown() {
        for (x in liveSeats) log("showsHand", SeatRef(x), if (x == pouncer) Msg("commerceFour") else name(hands[x]))
        val low = liveSeats.filter { it != pouncer }.minOf { worth(hands[it]) }
        loseLives(liveSeats.filter { it != pouncer && worth(hands[it]) == low })
    }

    override fun handView(viewer: Int) = if (step == Step.BLIND && viewer == chief) hands[viewer].mapIndexed { i, c -> faceDown(i, c) } else hands[viewer].sortedBy { it.rank }
    override fun table(viewer: Int) = if (step == Step.BLIND) widow.mapIndexed { i, c -> faceDown(10 + i, c) } else widow.toList()
    override fun status(viewer: Int) = if (step == Step.BLIND) Msg("blindSwapStatus", SeatRef(turn)) else Msg("commerceStatus", SeatRef(turn), round, liveSeats.size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), note(it)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to if (hands[seat].size < 3) null else name(hands[seat])

    /** The best trade there is: cards to give, cards to take and the hand they make. */
    private fun plan(h: List<Card>): Triple<List<Card>, List<Card>, Double> {
        var best = Triple(emptyList<Card>(), emptyList<Card>(), hope(h))
        for (m in 1..7) {
            val out = h.filterIndexed { i, _ -> m shr i and 1 == 1 }
            for (t in subsets(widow, out.size)) { val v = hope(h - out.toSet() + t) - if (out.size == 3) 0.4 else 0.0; if (v > best.third) best = Triple(out, t, v) }
        }
        return best
    }
    private fun subsets(from: List<Card>, k: Int): List<List<Card>> = if (k == 0) listOf(emptyList()) else from.indices.flatMap { i -> subsets(from.drop(i + 1), k - 1).map { listOf(from[i]) + it } }
    private fun hope(h: List<Card>): Double {
        val v = worth(h)
        val near = (if (h.groupBy { it.suit }.any { it.value.size == 2 }) 0.15 else 0.0) + (if (h.any { a -> h.any { it != a && it.suit == a.suit && kotlin.math.abs(it.rank - a.rank) <= 2 } }) 0.15 else 0.0)
        return v / 1_000_000 + (v % 1_000_000) / 200_000.0 + near
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "BLIND" -> -0.5
        "POUNCE" -> 50.0
        "BACK" -> -50.0
        "KNOCK" -> { val now = hope(hands[seat]); val bar = if (knocks == 1) 1.6 else 2.2; if (now >= bar && plan(hands[seat]).third <= now + 0.3) 6.0 else if (plan(hands[seat]).first.isEmpty()) 1.0 else -4.0 }
        "GIVE" -> plan(hands[seat]).let { p -> if (p.first.isNotEmpty() && p.first.toSet() == opt.cards.toSet()) 4.0 else -6.0 }
        "TAKE" -> widow.first { it.id == opt.id.substringAfter(':').toInt() }.let { c -> subsets(widow - c, given.size - got.size - 1).maxOf { hope(hands[seat] + got + c + it) } * 3 }
        else -> 0.0
    }
}

/**
 * Stop the Bus: draw and discard towards a good three-card Brag hand, until somebody calls stop and the others get one more
 * turn. The house rule with a hand on the table is Bastard Brag.
 */
class StopTheBusGame(s: GameSetup) : ThreeCardLives(s) {
    private val stock = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    private val open = mutableListOf<Card>()
    private val shared = rule("openThreeCards", false)
    private var drawn = false
    private var taken: Card? = null
    private var caller = -1
    private var turns = 0

    init {
        dealFrom(stock, 3)
        if (shared) repeat(3) { open += stock.removeAt(stock.size - 1) } else discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer)
    }

    /** Level hands are split by the suit of the highest card. */
    private fun strength(h: List<Card>) = threeRank(h, RunTop.ACE_THREE) * 4 + listOf("CLUBS", "DIAMONDS", "HEARTS", "SPADES").indexOf(h.maxBy { it.rank * 4 + listOf("CLUBS", "DIAMONDS", "HEARTS", "SPADES").indexOf(it.suit) }.suit)

    override fun options(seat: Int): List<Opt> = when {
        drawn -> hands[seat].filter { it != taken }.map { Opt("TOSS:${it.id}", Msg("discardCard", it), listOf(it), button = false) }
        else -> buildList {
            if (shared) {
                for (a in hands[seat]) for (b in open) add(Opt("SWAP:${a.id}:${b.id}", Msg("swapFor", a, b), listOf(a), button = false))
                add(Opt("ALL", Msg("swapAll")))
            } else {
                add(Opt("DRAW", Msg("drawStock"), strong = true))
                add(Opt("TAKE", Msg("takeCard", discard.last())))
            }
            add(if (caller < 0) Opt("STOP", Msg("callStop")) else Opt("PASS", Msg("pass")))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "DRAW" -> {
                if (stock.isEmpty()) { val top = discard.removeAt(discard.size - 1); stock += discard.shuffled(s.rng); discard.clear(); discard += top }
                hands[seat] += stock.removeAt(stock.size - 1)
                taken = null
                drawn = true
                log("drawsFromStock", SeatRef(seat))
                return
            }
            "TAKE" -> { taken = discard.removeAt(discard.size - 1); hands[seat] += taken!!; drawn = true; log("takesDiscard", SeatRef(seat), taken!!); return }
            "TOSS" -> { take(seat, opt.cards); discard += opt.cards; drawn = false; log("discards", SeatRef(seat), opt.cards[0]) }
            "SWAP" -> { val b = open.first { it.id == p[2].toInt() }; take(seat, opt.cards); open[open.indexOf(b)] = opt.cards[0]; hands[seat] += b; log("swapsFor", SeatRef(seat), opt.cards[0], b) }
            "ALL" -> { val h = hands[seat].toList(); hands[seat].clear(); hands[seat] += open; open.clear(); open += h; log("swapsAll", SeatRef(seat)) }
            "STOP" -> { caller = seat; log("callsStop", SeatRef(seat)) }
            else -> log("passes", SeatRef(seat))
        }
        turn = nextSeat(seat)
        // Nobody rides for ever: after many quiet rounds the bus stops by itself.
        if (turn == caller || ++turns > liveSeats.size * 25) showdown()
    }

    private fun showdown() {
        for (x in liveSeats) log("showsHand", SeatRef(x), threeName(strength(hands[x]) / 4))
        loseLives(listOf(liveSeats.minBy { strength(hands[it]) }))
    }

    override fun handView(viewer: Int) = hands[viewer].sortedBy { it.rank }
    override fun table(viewer: Int) = if (shared) open.toList() else discard.takeLast(1)
    override fun status(viewer: Int) = if (caller >= 0) Msg("lastTurnOf", SeatRef(turn)) else Msg("turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), note(it)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to if (hands[seat].size != 3) null else threeName(strength(hands[seat]) / 4)

    private fun hope(h: List<Card>): Double {
        val r = h.map { it.rank }
        val suited = h.groupBy { it.suit }.maxOf { it.value.size }
        val close = h.count { a -> h.any { it != a && kotlin.math.abs(it.rank - a.rank) in 1..2 } }
        return strength(h) / 32768.0 + (if (suited == 2) 0.12 else 0.0) + (if (close >= 2) 0.12 else 0.0) + r.max() * 0.002
    }
    private fun best(h: List<Card>, c: Card) = h.maxOf { hope(h - it + c) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "DRAW" -> 0.0
            "TAKE" -> (best(h, discard.last()) - hope(h) - 0.35) * 8
            "TOSS" -> hope(h - opt.cards[0]) .let { it * 8 }
            "SWAP" -> (hope(h - opt.cards[0] + open.first { it.id == opt.id.substringAfterLast(':').toInt() }) - hope(h)) * 8 - if (caller < 0) 0.0 else 0.1
            "ALL" -> (hope(open) - hope(h)) * 8 - 0.5
            // Two are left more often behind than seven are.
            "STOP" -> (strength(h) / 32768.0 - (if (liveSeats.size > 3) 1.35 else 1.75)) * 8 + turns / liveSeats.size * 0.15
            else -> if (shared) 0.0 else strength(h) / 32768.0 * 4 - 8.0
        }
    }
}

/** Kitti: nine cards in three sets of three, the best one first. Two sets win the Deal, and a Deal without a winner rides on. */
class KittiGame(s: GameSetup) : TableGame(s) {
    private val sets = List(n) { mutableListOf<List<Card>>() }
    private val stake = 1 + (s.carry.toIntOrNull() ?: 0)
    private var winner = -1

    init { dealFrom(s.deck.toMutableList(), 9); turn = nextSeat(dealer) }

    private fun left(x: Int) = hands[x].filter { c -> sets[x].none { c in it } }
    private fun rank(c: List<Card>) = threeRank(c, RunTop.ACE_KING)
    override fun handView(viewer: Int) = left(viewer).sortedWith(compareBy({ it.suit }, { it.rank }))
    override fun selectable(seat: Int) = left(seat).map { it.id }.toSet()
    override fun options(seat: Int) = listOf(Opt("AUTO", Msg("arrangeForMe"), strong = true)) + if (sets[seat].isEmpty()) emptyList() else listOf(Opt("BACK", Msg("startOver")))
    override fun match(seat: Int, cards: List<Card>) = if (cards.size == 3 && left(seat).containsAll(cards)) listOf(Opt("SET", Msg("setAside", cards), cards, button = false)) else emptyList()

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id) {
            "BACK" -> { sets[seat].clear(); return }
            "AUTO" -> { sets[seat].clear(); sets[seat] += arrange(hands[seat]) }
            else -> {
                sets[seat] += opt.cards.toList()
                if (sets[seat].size < 2) return
                sets[seat] += left(seat)
                // The rules want the best set first, so the sets are put in order.
                val sorted = sets[seat].sortedByDescending { rank(it) }
                sets[seat].clear()
                sets[seat] += sorted
            }
        }
        log("setsRows", SeatRef(seat))
        if (seat == dealer) show() else turn = nextSeat(seat)
    }

    private fun show() {
        val won = mutableListOf<Int>()
        val later = rule("laterTieWins", true)
        for (r in 0..2) {
            val order = (1..n).map { (dealer + it) % n }
            val top = order.maxOf { rank(sets[it][r]) }
            val best = order.filter { rank(sets[it][r]) == top }
            // Of two equal sets the one shown later is the better one.
            val w = if (best.size == 1 || later) best.last() else -1
            won += w
            if (w >= 0) log("winsSet", SeatRef(w), r + 1, threeName(top), sets[w][r]) else log("setTied", r + 1)
        }
        winner = (0 until n).firstOrNull { x -> if (rule("twoInARow", false)) won[1] == x && (won[0] == x || won[2] == x) else won.count { it == x } >= 2 } ?: -1
        over = true
        if (winner < 0) { log("kittiRides", stake + 1); return }
        val k = stake * if (won.all { it == winner } && rule("salamiBonus", true)) { log("salami", SeatRef(winner)); 2 } else 1
        points[winner] = k
    }

    /** Tries every first set and takes the arrangement with the strongest two sets overall. */
    private fun arrange(h: List<Card>): List<List<Card>> {
        fun threes(c: List<Card>) = c.indices.flatMap { a -> (a + 1 until c.size).flatMap { b -> (b + 1 until c.size).map { d -> listOf(c[a], c[b], c[d]) } } }
        fun chance(c: List<Card>) = rank(c).let { it / 8192 * 1.0 + it % 8192 / 8192.0 }
        return threes(h).sortedByDescending { rank(it) }.take(24).map { a ->
            val b = threes(h - a.toSet()).maxBy { rank(it) }
            listOf(a, b, h - a.toSet() - b.toSet()).sortedByDescending { rank(it) }
        }.maxBy { chance(it[0]) + chance(it[1]) * 1.3 + chance(it[2]) }
    }

    override fun carryOut() = if (winner < 0) "$stake" else "0"
    override fun status(viewer: Int) = if (stake > 1) Msg("kittiStatus", SeatRef(turn), stake) else Msg("turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg(if (sets[it].size == 3) "ready" else "stillChoosing")) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = sets[seat].flatten() to if (sets[seat].size < 3) null else sets[seat].map { threeName(rank(it)) }.let { Msg("threeSets", it[0], it[1], it[2]) }
    override fun value(seat: Int, opt: Opt, rng: Random) = if (opt.id == "AUTO") 10.0 else 0.0
    override fun slip(seat: Int, rng: Random): Opt = match(seat, left(seat).shuffled(rng).take(3)).first()
}

private val threeCardLives = GameRules.lives(3, 2, 3, 5)
private val chanceRule = GameRules.flag("onTheCounty", true, "One More Chance", "With no lives left you play on until you lose once more.")

internal val threeCardGames: Map<String, GameSpec> = mapOf(
    "commerce" to GameSpec(houseRules = listOf(threeCardLives, chanceRule,
        GameRules.flag("pairsCount", true, "Pairs Count", "A pair beats any hand counted by its points."),
        GameRules.flag("pounceEnabled", false, "Pounce", "With three of a kind you may take the fourth from the widow and win at once."))) { CommerceGame(it) },
    "stop-the-bus" to GameSpec(houseRules = listOf(threeCardLives, chanceRule,
        GameRules.flag("openThreeCards", false, "Three Cards on the Table", "Swap one card or all three with an open hand on the table instead of drawing (Bastard Brag)."))) { StopTheBusGame(it) },
    "kitti" to GameSpec(houseRules = listOf(GameRules.target(5, 3, 5, 10, 0),
        GameRules.flag("salamiBonus", true, "Salami", "Winning all three sets pays double."),
        GameRules.flag("laterTieWins", true, "Later Set Wins Ties", "Of two equal sets, the one shown later wins. Without this rule nobody wins a tied set."),
        GameRules.flag("twoInARow", false, "Two Sets in a Row", "The two sets that win a Deal have to follow each other."))) { KittiGame(it) }
)
