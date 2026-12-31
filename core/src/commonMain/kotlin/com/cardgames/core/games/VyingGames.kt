package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Mus: two sides, four cards each and four bets in a fixed order: Grande, Chica, Pares and Juego (or Punto when
 * nobody reaches 31). Before that everyone may agree to "mus" and change cards.
 */
class MusGame(s: GameSetup) : TableGame(s) {
    private enum class Round { GRANDE, CHICA, PARES, JUEGO, PUNTO }

    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val stock = s.deck.toMutableList()
    private val thrown = mutableListOf<Card>()
    /** Seat to the right of the dealer in Spain; here play runs clockwise, so the one after the dealer leads. */
    private val mano = nextSeat(dealer)
    private var asking = true
    private var musCount = 0
    private var discarding = false
    private var round = Round.GRANDE
    /** Seats that may bet in this round, from mano. */
    private var speakers = listOf<Int>()
    private var passed = 0
    /** Stones on offer, those already agreed, and the side that made the last bet. */
    private var bid = 0
    private var agreed = 0
    private var bidder = -1
    private var ordago = false
    private val refused = mutableSetOf<Int>()
    /** Agreed stake per round; -1 when the bet was refused and already paid. */
    private val stakes = IntArray(5)
    private val need = rule("matchTarget", 40)
    private val eight = rule("eightKingsMode", true)

    init { dealFrom(stock, 4); turn = mano }

    /** Threes count as Kings and Twos as Aces when playing with eight Kings. */
    private fun face(c: Card) = if (eight && c.rank == 3) 10 else if (eight && c.rank == 2) 1 else c.rank
    private fun pip(c: Card) = minOf(face(c), 8).let { if (it >= 8) 10 else it }
    private fun total(x: Int) = hands[x].sumOf { pip(it) }
    private fun pairs(x: Int): List<Int> {
        val g = hands[x].groupBy { face(it) }.filter { it.value.size > 1 }
        return when {
            g.isEmpty() -> emptyList()
            g.values.any { it.size == 4 } -> listOf(3, g.keys.first(), g.keys.first())
            g.size == 2 -> listOf(3) + g.keys.sortedDescending()
            g.values.first().size == 3 -> listOf(2, g.keys.first())
            else -> listOf(1, g.keys.first())
        }
    }

    private fun lex(a: List<Int>, b: List<Int>): Int { for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i] - b[i]; return 0 }

    /** Who wins [r]; level hands go to whoever sits nearer to mano. */
    private fun winner(r: Round, who: List<Int>): Int = who.reduce { a, b ->
        val c = when (r) {
            Round.GRANDE -> lex(hands[a].map { face(it) }.sortedDescending(), hands[b].map { face(it) }.sortedDescending())
            Round.CHICA -> -lex(hands[a].map { face(it) }.sorted(), hands[b].map { face(it) }.sorted())
            Round.PARES -> lex(pairs(a), pairs(b))
            Round.JUEGO -> juego(total(a)) - juego(total(b))
            Round.PUNTO -> total(a) - total(b)
        }
        if (c >= 0) a else b
    }

    /** 31 is best, then 32, 40, 37, 36, 35, 34, 33. */
    private fun juego(t: Int) = when (t) { 31 -> 100; 32 -> 99; else -> t }
    private val order get() = (0..3).map { (mano + it) % 4 }

    private fun score(side: Int, k: Int, why: Msg): Boolean {
        for (x in teams[side]) points[x] += k
        log("musScores", teams[side].map { SeatRef(it) }, k, why)
        if (s.scores[teams[side][0]] + points[teams[side][0]] < need) return false
        champion = teams[side][0]
        over = true
        return true
    }

    private fun begin(r: Round) {
        round = r
        passed = 0
        bid = 0
        agreed = 0
        bidder = -1
        refused.clear()
        speakers = when (r) {
            Round.PARES -> order.filter { pairs(it).isNotEmpty() }
            Round.JUEGO -> order.filter { total(it) >= 31 }
            else -> order
        }
        if (r == Round.PARES) log("havePares", speakers.map { SeatRef(it) })
        if (r == Round.JUEGO) {
            if (speakers.isEmpty()) return begin(Round.PUNTO)
            log("haveJuego", speakers.map { SeatRef(it) })
        }
        // No betting unless both sides are in it.
        if (speakers.map { it % 2 }.distinct().size < 2) return endRound(0)
        turn = speakers[0]
    }

    private fun endRound(k: Int) {
        stakes[round.ordinal] = k
        when (round) {
            Round.GRANDE -> begin(Round.CHICA)
            Round.CHICA -> begin(Round.PARES)
            Round.PARES -> begin(Round.JUEGO)
            else -> count()
        }
    }

    override fun options(seat: Int): List<Opt> = when {
        asking -> listOf(Opt("MUS", Msg("sayMus")), Opt("CUT", Msg("cutMus"), strong = true))
        discarding -> hands[seat].map { throwOut(listOf(it)) } + Opt("ALL", Msg("exchangeCards", 4))
        bidder < 0 -> listOf(Opt("PASS", Msg("paso"), strong = true), Opt("BET:2", Msg("envido", 2)), Opt("BET:5", Msg("envido", 5)), Opt("ORDAGO", Msg("ordago")))
        ordago -> listOf(Opt("ACCEPT", Msg("quiero"), strong = true), Opt("REFUSE", Msg("noQuiero")))
        else -> listOf(Opt("ACCEPT", Msg("quiero"), strong = true), Opt("REFUSE", Msg("noQuiero")), Opt("BET:2", Msg("raiseBy", 2)), Opt("BET:5", Msg("raiseBy", 5)), Opt("ORDAGO", Msg("ordago")))
    }

    private fun throwOut(cards: List<Card>) = Opt("THROW", Msg("exchangeCards", cards.size), cards, button = false)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (discarding) (1..4).toSet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>) = if (discarding && cards.size in 1..4) listOf(throwOut(cards)) else emptyList()

    override fun apply(seat: Int, opt: Opt) {
        if (asking) {
            log(if (opt.id == "MUS") "wantsMus" else "cutsMus", SeatRef(seat))
            if (opt.id == "CUT") { asking = false; return begin(Round.GRANDE) }
            if (++musCount == 4) { asking = false; discarding = true; musCount = 0; turn = mano } else turn = nextSeat(seat)
            return
        }
        if (discarding) {
            val out = if (opt.id == "ALL") hands[seat].toList() else opt.cards
            take(seat, out)
            thrown += out
            repeat(out.size) {
                if (stock.isEmpty()) { stock += thrown.shuffled(s.rng); thrown.clear() }
                hands[seat] += stock.removeAt(stock.size - 1)
            }
            log("exchanges", SeatRef(seat), out.size)
            if (++musCount == 4) { discarding = false; asking = true; musCount = 0; turn = mano } else turn = nextSeat(seat)
            return
        }
        when (opt.id.substringBefore(':')) {
            "PASS" -> {
                log("passes", SeatRef(seat))
                passed++
                if (passed == speakers.size) endRound(0) else turn = speakers[passed]
            }
            "BET", "ORDAGO" -> {
                agreed = bid
                ordago = opt.id == "ORDAGO"
                bid = if (ordago) need else agreed + opt.id.substringAfter(':').toInt()
                bidder = seat % 2
                refused.clear()
                log(if (ordago) "saysOrdago" else "saysEnvido", SeatRef(seat), if (ordago) need else bid)
                turn = speakers.first { it % 2 != bidder }
            }
            "ACCEPT" -> {
                log("saysQuiero", SeatRef(seat))
                if (ordago) {
                    // An accepted ordago is settled at once for the whole game.
                    val w = winner(round, speakers) % 2
                    for (x in teams[w]) points[x] = need - s.scores[x]
                    log("winsOrdago", teams[w].map { SeatRef(it) })
                    champion = teams[w][0]
                    over = true
                } else endRound(bid)
            }
            else -> {
                refused += seat
                val partner = speakers.firstOrNull { it % 2 != bidder && it !in refused }
                if (partner != null) { turn = partner; return }
                log("saysNoQuiero", SeatRef(seat))
                // Turning a bet down pays what was agreed so far, at least one.
                if (score(bidder, maxOf(1, agreed), Msg("mus${round.name}"))) return
                endRound(-1 - bidder)
            }
        }
    }

    /** Scores are counted in betting order, so an early round can win the game first. */
    private fun count() {
        for (r in Round.entries) {
            if (r == Round.JUEGO && round == Round.PUNTO || r == Round.PUNTO && round != Round.PUNTO) continue
            val who = when (r) { Round.PARES -> order.filter { pairs(it).isNotEmpty() }; Round.JUEGO -> order.filter { total(it) >= 31 }; else -> order }
            if (who.isEmpty()) continue
            val k = stakes[r.ordinal]
            val side = if (k < 0) -1 - k else winner(r, who) % 2
            val why = Msg("mus${r.name}")
            // Everybody passing leaves one stone for Grande, Chica and Punto.
            if (k > 0 && score(side, k, why) || k == 0 && r != Round.PARES && r != Round.JUEGO && score(side, 1, why)) return
            val extra = teams[side].sumOf { x ->
                when (r) { Round.PARES -> pairs(x).firstOrNull() ?: 0; Round.JUEGO -> if (total(x) == 31) 3 else if (total(x) > 31) 2 else 0; Round.PUNTO -> 0; else -> 0 }
            } + if (r == Round.PUNTO) (if (k < 0) 1 else if (k > 0) 1 else 0) else 0
            if (extra > 0 && score(side, extra, why)) return
        }
        over = true
    }

    override val target: Int? get() = need
    override val phase get() = if (asking || !discarding) GamePhase.BIDDING else GamePhase.PLAYING
    override fun status(viewer: Int): Msg = when {
        asking -> Msg("musAsk", SeatRef(turn))
        discarding -> Msg("drawStatus", SeatRef(turn))
        else -> Msg("musStatus", Msg("mus${round.name}"), SeatRef(turn), bid)
    }
    override fun rows(viewer: Int) = if (asking || discarding) emptyList() else order.map { x -> SeatRow(x, emptyList(), Msg("musShows", Msg(if (pairs(x).isNotEmpty()) "hasPares" else "noPares"), Msg(if (total(x) >= 31) "hasJuego" else "noJuego"))) }

    private fun power(x: Int): Double = when (round) {
        Round.GRANDE -> hands[x].map { face(it) }.sortedDescending().let { h -> h.count { it == 10 } * 0.24 + (if (h.count { it == 10 } < 4) h.first { it != 10 } * 0.01 else 0.0) }
        Round.CHICA -> hands[x].count { face(it) == 1 } * 0.26 + (10 - hands[x].minOf { face(it) }) * 0.02
        Round.PARES -> pairs(x).let { p -> if (p.isEmpty()) 0.0 else p[0] * 0.27 + p[1] * 0.012 }
        Round.JUEGO -> when (total(x)) { 31 -> 0.95; 32 -> 0.75; 40 -> 0.55; else -> 0.35 }
        Round.PUNTO -> (total(x) - 18) / 13.0
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (asking) {
            val good = hands[seat].count { face(it) == 10 } >= 3 || total(seat) == 31 || (pairs(seat).firstOrNull() ?: 0) >= 2
            return if ((opt.id == "CUT") == good) 1.0 else 0.0
        }
        if (discarding) return if (opt.id == "ALL") -1.0 else 0.0
        val p = power(seat) + if (rng.nextInt(15) == 0) 0.4 else 0.0
        return when (opt.id.substringBefore(':')) {
            "PASS" -> 0.5
            "ACCEPT" -> if (ordago) p * 3 - 2.4 else p * 3 - 1.5 - bid * 0.03
            "REFUSE" -> 0.0
            "BET" -> p * 3.2 - (if (opt.id == "BET:2") 1.4 else 1.9) - bid * 0.08
            else -> if (p > 0.93 && s.scores[1 - seat % 2] > need * 0.8) 3.0 else -2.0
        }
    }

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        if (!discarding) return super.choose(seat, tier, rng)
        val out = hands[seat].filter { c -> face(c) != 10 && (face(c) != 1 || hands[seat].count { face(it) == 10 } > 1) && hands[seat].count { face(it) == face(c) } == 1 }
        return throwOut(out.ifEmpty { listOf(hands[seat].minBy { face(it) }) })
    }
}

/**
 * Le Truc: three cards, best of three tricks, 7 and 8 high. Before playing a card anyone may raise the stake;
 * the other side plays on or gives up what stood before. Tied tricks are spoilt.
 */
class LeTrucGame(s: GameSetup) : TableGame(s) {
    override val teams = if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else null
    private val side = List(n) { if (n == 4) it % 2 else it }
    private val need = rule("matchTarget", 12)
    private val trick = mutableListOf<Pair<Int, Card>>()
    private val won = IntArray(n)
    private val results = mutableListOf<Int>()
    private var worth = 1
    private var raise = 0
    private var raiser = -1
    private var resume = 0
    private val out = BooleanArray(n)
    private var leader = nextSeat(dealer)

    init { dealFrom(s.deck.toMutableList(), 3); turn = leader }

    private fun power(c: Card) = when (c.rank) { 7 -> 8; 8 -> 7; 14 -> 6; 13 -> 5; 12 -> 4; 11 -> 3; 10 -> 2; else -> 1 }
    private fun score(sd: Int) = s.scores[side.indexOf(sd)]

    override fun options(seat: Int): List<Opt> = if (raise > 0) listOf(Opt("ACCEPT", Msg("playOn"), strong = true), Opt("GIVEUP", Msg("concede", worth)))
    else buildList {
        hands[seat].forEach { add(Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false)) }
        if (raiser != side[seat] && worth < need) {
            // One goes to two, and every later raise adds two.
            val next = if (worth == 1) 2 else worth + 2
            if (next < need) add(Opt("RAISE:$next", Msg("raiseTo", next)))
            if (rule("monResteAllIn", true)) add(Opt("RAISE:$need", Msg("monReste")))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "RAISE" -> {
                raise = opt.id.substringAfter(':').toInt()
                raiser = side[seat]
                resume = seat
                log(if (raise == need) "saysMonReste" else "raisesTo", SeatRef(seat), raise)
                turn = nextSeat(seat) { side[it] != raiser && !out[it] }
            }
            "ACCEPT" -> {
                log("playsOn", SeatRef(seat))
                val next = nextSeat(seat) { !out[it] && side[it] != raiser && side[it] != side[seat] && (seat - resume + n) % n < (it - resume + n) % n }
                if (next != seat && n == 3 && side[next] != side[seat] && (next - resume + n) % n > (seat - resume + n) % n) turn = next
                else { worth = raise; raise = 0; turn = resume }
            }
            "GIVEUP" -> {
                log("givesUp", SeatRef(seat))
                for (x in 0 until n) if (side[x] == side[seat]) out[x] = true
                val left = (0 until n).filter { !out[it] }.map { side[it] }.distinct()
                if (left.size == 1) return finish(left[0])
                worth = raise; raise = 0; turn = resume
            }
            else -> {
                take(seat, opt.cards)
                trick += seat to opt.cards[0]
                val next = nextSeat(seat) { x -> !out[x] && trick.none { it.first == x } }
                if (next == seat || trick.any { it.first == next }) endTrick() else turn = next
            }
        }
    }

    private fun endTrick() {
        val top = trick.maxOf { power(it.second) }
        val best = trick.filter { power(it.second) == top && !out[it.first] }
        val sides = best.map { side[it.first] }.distinct()
        if (sides.size == 1) {
            leader = best[0].first
            results += sides[0]
            won[sides[0]]++
            log("winsTrick", SeatRef(leader), best[0].second)
        } else { results += -1; log("trickSpoiled") }
        finishTrick(trick.toList(), if (sides.size == 1) leader else null)
        trick.clear()
        val w = won.indexOfFirst { it >= 2 }
        if (w >= 0) return finish(w)
        // With a spoilt trick, the first trick won decides.
        val first = results.firstOrNull { it >= 0 }
        if (results.size == 3 || first != null && results.count { it == -1 } > 0 && results.size >= 2) return if (first == null) { log("nobodyScores"); over = true } else finish(first)
        turn = if (out[leader]) nextSeat(leader) { !out[it] } else leader
    }

    private fun finish(sd: Int) {
        // The whole-game stake is only worth what the winner still needs.
        val k = minOf(worth, need - score(sd))
        for (x in 0 until n) if (side[x] == sd) points[x] = k
        log("winsHandFor", (0 until n).filter { side[it] == sd }.map { SeatRef(it) }, k)
        over = true
    }

    override val target: Int? get() = need
    override fun table(viewer: Int) = trick.map { it.second }
    override fun status(viewer: Int) = if (raise > 0) Msg("trucRaise", SeatRef(turn), raise) else Msg("trucStatus", SeatRef(turn), worth)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("tricksNote", won[side[it]])) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val me = side[seat]
        val strength = hands[seat].sumOf { power(it) } / (hands[seat].size.coerceAtLeast(1) * 8.0) + won[me] * 0.22 - (won.filterIndexed { i, _ -> i != me }.max()) * 0.22
        val bluff = if (rng.nextInt(12) == 0) 0.3 else 0.0
        return when (opt.id.substringBefore(':')) {
            "ACCEPT" -> strength * 4 - 1.9 - (if (raise == need) 0.7 else 0.0)
            "GIVEUP" -> 0.0
            "RAISE" -> if (opt.id == "RAISE:$need") (if (strength > 0.95) 1.5 else -9.0) else (strength + bluff) * 8 - 6.0
            else -> {
                val p = power(opt.cards[0])
                val top = trick.maxOfOrNull { power(it.second) } ?: 0
                val mine = trick.maxByOrNull { power(it.second) }?.let { side[it.first] == me } ?: false
                if (mine && top >= 5) -p * 0.1 else if (p > top) 1.0 - (if (trick.isEmpty()) -0.02 else 0.05) * p else -p * 0.1
            }
        }
    }
}

internal val vyingGames: Map<String, GameSpec> = mapOf(
    "mus" to GameSpec(drops = setOf("holeCardsPerSeat"), houseRules = listOf(
        GameRules.flag("eightKingsMode", true, "Eight Kings", "Threes count as Kings and Twos as Aces."),
        GameRules.target(40, 30, 40, 50))) { MusGame(it) },
    "le-truc" to GameSpec(drops = setOf("holeCardsPerSeat", "communitySchedule", "invertedSevenEightHigh"), houseRules = listOf(
        GameRules.flag("monResteAllIn", true, "Mon Reste", "A Player may stake the whole game at once."),
        GameRules.target(12, 6, 12, 24))) { LeTrucGame(it) }
)
