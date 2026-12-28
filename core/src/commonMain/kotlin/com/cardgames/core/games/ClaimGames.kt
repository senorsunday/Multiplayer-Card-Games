package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Every way to pick 1..[max] cards of [hand]; used by AIs of the claim games on small hands. */
internal fun ranksIn(cards: List<Card>): List<Int> = cards.map { it.rank }.distinct().sorted()

/**
 * Liar's Deck: every round sets a table rank. Lay 1-3 cards face down as that rank, or call the last
 * Player a liar. A caught liar, or a wrong accuser, loses a life.
 */
class LiarsDeckGame(s: GameSetup) : LivesGame(s, s.rules.intRule("lives", 3)) {
    private val wildAces = rule("liarWildAces", false)
    private val tableRank: Int
    private var lastSeat = -1
    private var last: List<Card> = emptyList()
    private var pile = 0

    init {
        val d = s.deck.toMutableList()
        dealFrom(d, minOf(5, s.deck.size / liveSeats.size))
        tableRank = ranksIn(s.deck).filter { !wildAces || it != 14 }.let { it[s.rng.nextInt(it.size)] }
        turn = nextSeat(dealer)
    }

    private fun honest(c: Card) = c.rank == tableRank || (wildAces && c.rank == 14) || c.suit == "JOKER"

    /** Once nobody else holds a card, the last claim has to be tested. */
    private val mustCall get() = lastSeat >= 0 && liveSeats.none { it != turn && hands[it].isNotEmpty() }

    override fun options(seat: Int): List<Opt> = buildList {
        if (lastSeat >= 0) add(Opt("LIAR", Msg("callLiar"), strong = true))
        if (!mustCall) {
            val good = hands[seat].filter { honest(it) }
            val bad = hands[seat].filter { !honest(it) }
            for (k in 1..minOf(3, good.size)) add(claim(good.take(k)))
            for (k in 1..minOf(2, bad.size)) add(claim(bad.take(k)))
            if (good.isNotEmpty() && bad.isNotEmpty()) add(claim(listOf(good[0], bad[0])))
        }
    }

    private fun claim(cards: List<Card>) = Opt("PLAY", Msg("play"), cards, button = false)

    override val handOrder get() = HandOrder.RANK
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (mustCall) emptySet() else (1..3).toSet()
    override fun match(seat: Int, cards: List<Card>) =
        if (mustCall || cards.size !in 1..3 || !hands[seat].containsAll(cards)) emptyList() else listOf(claim(cards))

    override fun selectable(seat: Int) = if (mustCall) emptySet() else hands[seat].map { it.id }.toSet()

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "LIAR") {
            val lied = last.any { !honest(it) }
            log("callsLiarOn", SeatRef(seat), SeatRef(lastSeat), last)
            loseLives(listOf(if (lied) lastSeat else seat))
            return
        }
        take(seat, opt.cards)
        last = opt.cards
        lastSeat = seat
        pile += last.size
        log("claimsCards", SeatRef(seat), last.size, RankRef(tableRank))
        turn = nextSeat(seat) { inPlay(it) && (hands[it].isNotEmpty()) }
        if (turn == seat) turn = nextSeat(seat)
    }

    override fun status(viewer: Int) = Msg("tableRankStatus", RankRef(tableRank), pile)
    override fun rows(viewer: Int) = (0 until n).map { livesRow(it) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "LIAR") {
            val held = hands[seat].count { honest(it) }
            val total = s.deck.count { honest(it) }
            // The more of the rank this hand holds, the less likely a claim is true.
            return when {
                held + last.size > total -> 10.0
                hands[lastSeat].isEmpty() -> 1.5
                else -> last.size * 0.8 + held * 0.5 - 1.6
            }
        }
        val lies = opt.cards.count { !honest(it) }
        return if (lies == 0) 1.0 + opt.cards.size * 0.2 else 0.4 - lies * 0.4
    }
}

/**
 * Pile-on bluffing: the leader names a rank and lays cards face down; each next Player adds cards as
 * that same rank or tests the last play.
 *  - Mentiroso: a test turns up the whole last play; the loser takes the pile.
 *  - Verish-ne-Verish: a test turns up one card of it, and you say beforehand whether you Trust or Doubt
 *    it. A trusted true card retires the pile from play.
 */
class PileBluffGame(s: GameSetup, private val oneCardTest: Boolean) : TableGame(s) {
    private val maxPlay = rule("maxCardsPerClaim", if (oneCardTest) 4 else 3)
    private val burn = rule("autoBurnFourOfAKind", true)
    private val pile = mutableListOf<Card>()
    private var last: List<Card> = emptyList()
    private var lastSeat = -1
    private var rank = 0
    private val ranks = ranksIn(s.deck)
    private val burnt = mutableSetOf<Int>()

    init {
        dealAll(s.deck.toMutableList())
        for (i in 0 until n) burnQuads(i)
        turn = nextSeat(dealer)
        checkWin()
    }

    private fun burnQuads(seat: Int) {
        if (!burn) return
        for ((r, cs) in hands[seat].groupBy { it.rank }) {
            if (cs.size >= s.deck.count { it.rank == r }) {
                hands[seat].removeAll(cs)
                burnt += r
                log("discardsQuartet", SeatRef(seat), RankRef(r))
            }
        }
    }

    private fun checkWin(): Boolean {
        val w = (0 until n).firstOrNull { hands[it].isEmpty() && it != lastSeat } ?: return false
        points[w] = 1
        over = true
        return true
    }

    private fun play(cards: List<Card>, r: Int) =
        Opt("PLAY:$r", if (lastSeat < 0) Msg("asRank", RankRef(r)) else Msg("play"), cards, button = false)

    override fun options(seat: Int): List<Opt> = buildList {
        val hand = hands[seat]
        if (lastSeat >= 0) {
            add(Opt("DOUBT", Msg("doubt"), strong = true))
            if (oneCardTest) add(Opt("TRUST", Msg("trust")))
            val good = hand.filter { it.rank == rank }
            for (k in 1..minOf(maxPlay, good.size)) add(play(good.take(k), rank))
            for (c in hand.filter { it.rank != rank }.take(6)) add(play(listOf(c), rank))
        } else {
            for (r in ranksIn(hand)) {
                val good = hand.filter { it.rank == r }
                add(play(good.take(maxPlay), r))
                hand.firstOrNull { it.rank != r }?.let { if (good.size < maxPlay) add(play(good + it, r)) }
            }
        }
    }

    override val handOrder get() = HandOrder.RANK
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = (1..maxPlay).toSet()
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        if (cards.size !in 1..maxPlay || !hands[seat].containsAll(cards)) return emptyList()
        return if (lastSeat >= 0) listOf(play(cards, rank)) else ranks.filter { it !in burnt }.map { play(cards, it) }
    }

    override fun selectable(seat: Int) = hands[seat].map { it.id }.toSet()

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id) {
            "DOUBT", "TRUST" -> {
                val shown = if (oneCardTest) listOf(last[s.rng.nextInt(last.size)]) else last
                val honest = shown.all { it.rank == rank }
                val trust = opt.id == "TRUST"
                log(if (trust) "trustsPlay" else "doubtsPlay", SeatRef(seat), SeatRef(lastSeat), shown)
                val claimant = lastSeat
                val taker = when {
                    trust -> if (honest) -1 else seat
                    honest -> seat
                    else -> claimant
                }
                if (taker < 0) log("pileRetired") else {
                    hands[taker] += pile
                    log("takesPile", SeatRef(taker), pile.size)
                }
                pile.clear()
                lastSeat = -1
                // A Player whose last cards survived the test is out before anything is burnt.
                if (checkWin()) return
                if (taker >= 0) burnQuads(taker)
                if (checkWin()) return
                // Whoever judged right leads; a Player who took the pile loses the lead.
                turn = when {
                    taker < 0 -> seat
                    taker == claimant -> seat
                    trust -> nextSeat(seat)
                    else -> claimant
                }
            }
            else -> {
                // Playing on accepts the previous claim, so a Player who had gone out has won.
                if (lastSeat >= 0 && hands[lastSeat].isEmpty()) {
                    points[lastSeat] = 1
                    over = true
                    return
                }
                rank = opt.id.substringAfter(':').toInt()
                take(seat, opt.cards)
                last = opt.cards
                lastSeat = seat
                pile += last
                log("claimsCards", SeatRef(seat), last.size, RankRef(rank))
                turn = nextSeat(seat)
            }
        }
    }

    override val unit get() = "wins"
    override fun status(viewer: Int) =
        if (lastSeat < 0) Msg("leadAnyRank", SeatRef(turn)) else Msg("tableRankStatus", RankRef(rank), pile.size)

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val held = hands[seat].count { it.rank == rank }
        // With one card turned up a lie often passes, so judging has to look good before it beats playing on.
        val risk = if (oneCardTest) 1.0 else 0.0
        return when (opt.id) {
            "DOUBT" -> when {
                last.size + held > 4 -> 20.0
                hands[lastSeat].isEmpty() -> 8.0
                else -> last.size * 0.5 + held * 0.6 - 1.0 - pile.size * 0.05 - risk
            }
            "TRUST" -> 0.4 - last.size * 0.2 - held * 0.5 - risk
            else -> {
                val r = opt.id.substringAfter(':').toInt()
                val lies = opt.cards.count { it.rank != r }
                opt.cards.size * 0.4 - lies * 0.8 + 0.6
            }
        }
    }
}

/**
 * Collective-hand Liar's Poker: every claim names a Poker hand that must be somewhere among all the
 * cards at the table, and each claim must beat the last. The loser of a challenge is dealt one more
 * card next Deal and is out on reaching a sixth.
 */
class LiarsPokerGame(s: GameSetup) : TableGame(s) {
    private val limit = rule("liarsPokerMaxCards", 5)
    private val counts = Lives(s, 1)
    private var claim: Claim? = null
    private var claimant = -1
    private var draftKind = -1
    private var draftFirst = 0

    /** [kind] indexes [KINDS]; [a] and [b] are ranks, with [suit] for flushes. */
    data class Claim(val kind: Int, val a: Int, val b: Int = 0, val suit: Int = 0) : Comparable<Claim> {
        override fun compareTo(other: Claim) = compareValuesBy(this, other, { it.kind }, { it.a }, { it.b })
        fun msg(): Msg = when (kind) {
            FLUSH -> Msg("claimFlush", SuitRef(SUITS[suit]))
            STRAIGHT_FLUSH -> Msg("claimStraightFlush", SuitRef(SUITS[suit]), RankRef(a))
            TWO_PAIR, FULL_HOUSE -> Msg(KINDS[kind] + "Of", RankRef(a), RankRef(b))
            else -> Msg(KINDS[kind] + "Of", RankRef(a))
        }
    }

    init {
        val d = s.deck.toMutableList()
        for (i in 1..n) {
            val seat = (dealer + i) % n
            if (inPlay(seat)) repeat(counts.left[seat]) { hands[seat] += d.removeAt(d.size - 1) }
        }
        // The Player who lost the last round opens; carry marks them after the counts.
        turn = s.carry.substringAfter('|', "").toIntOrNull()?.takeIf { inPlay(it) } ?: nextSeat(dealer)
    }

    override fun inPlay(seat: Int) = seat !in s.sittingOut && counts.alive(seat)

    private fun exists(c: Claim, cards: List<Card>): Boolean {
        fun has(r: Int, k: Int) = cards.count { it.rank == r } >= k
        fun run(top: Int, from: List<Card>) = (0..4).all { d -> from.any { it.rank == (if (top - d == 1) 14 else top - d) } }
        return when (c.kind) {
            HIGH -> has(c.a, 1)
            PAIR -> has(c.a, 2)
            TWO_PAIR -> has(c.a, 2) && has(c.b, 2)
            TRIPS -> has(c.a, 3)
            STRAIGHT -> run(c.a, cards)
            FLUSH -> cards.count { it.suit == SUITS[c.suit] } >= 5
            FULL_HOUSE -> has(c.a, 3) && has(c.b, 2)
            QUADS -> has(c.a, 4)
            else -> run(c.a, cards.filter { it.suit == SUITS[c.suit] })
        }
    }

    private val top = Claim(STRAIGHT_FLUSH, 14)
    private fun beats(c: Claim) = claim.let { it == null || c > it }

    private fun all(kind: Int): List<Claim> = when (kind) {
        TWO_PAIR -> (3..14).flatMap { a -> (2 until a).map { Claim(kind, a, it) } }
        FULL_HOUSE -> (2..14).flatMap { a -> (2..14).filter { it != a }.map { Claim(kind, a, it) } }
        STRAIGHT -> (5..14).map { Claim(kind, it) }
        FLUSH -> SUITS.indices.map { Claim(kind, 0, 0, it) }
        STRAIGHT_FLUSH -> SUITS.indices.flatMap { q -> (5..14).map { Claim(kind, it, 0, q) } }
        else -> (2..14).map { Claim(kind, it) }
    }.filter { beats(it) }

    override fun options(seat: Int): List<Opt> {
        if (draftKind >= 0) {
            val fits = all(draftKind).filter { draftFirst == 0 || it.a == draftFirst }
            val twoStep = draftKind == TWO_PAIR || draftKind == FULL_HOUSE || draftKind == STRAIGHT_FLUSH
            val list = if (twoStep && draftFirst == 0) {
                fits.map { it.a }.distinct().map { Opt("RANK:$it", Msg("rankOnly", RankRef(it))) }
            } else fits.map { Opt("CLAIM:${it.kind}:${it.a}:${it.b}:${it.suit}", it.msg()) }
            return list + Opt("BACK", Msg("back"))
        }
        return buildList {
            if (claim != null) add(Opt("LIAR", Msg("callLiar"), strong = true))
            for (k in KINDS.indices) if (all(k).isNotEmpty()) add(Opt("KIND:$k", Msg(KINDS[k])))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "KIND" -> draftKind = p[1].toInt()
            "RANK" -> draftFirst = p[1].toInt()
            "BACK" -> if (draftFirst != 0) draftFirst = 0 else draftKind = -1
            "CLAIM" -> {
                claim = Claim(p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt())
                claimant = seat
                draftKind = -1
                draftFirst = 0
                log("claimsHand", SeatRef(seat), claim!!.msg())
                turn = nextSeat(seat)
            }
            "LIAR" -> {
                val real = exists(claim!!, hands.flatten())
                log(if (real) "claimWasTrue" else "claimWasFalse", SeatRef(seat), claim!!.msg())
                val loser = if (real) seat else claimant
                points[loser] = -1
                counts.left[loser]++
                if (counts.left[loser] > limit) {
                    counts.left[loser] = 0
                    log("isOut", SeatRef(loser))
                }
                loserSeat = loser
                champion = counts.survivor
                over = true
            }
        }
    }

    private var loserSeat = -1
    override fun carryOut() = counts.encode() + "|" + loserSeat
    override fun status(viewer: Int) = claim?.let { Msg("currentClaim", it.msg(), liveSeats.sumOf { x -> hands[x].size }) }
        ?: Msg("openClaim", SeatRef(turn))

    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", counts.left[it])) }

    /** Chance estimate from the AI's own cards plus the unseen ones. */
    private fun likelihood(c: Claim, seat: Int, rng: Random): Double {
        val mine = hands[seat]
        val unseen = (s.deck - mine.toSet()).sortedBy { it.id }
        val others = liveSeats.sumOf { hands[it].size } - mine.size
        var hits = 0
        repeat(24) { if (exists(c, mine + unseen.shuffled(rng).take(others))) hits++ }
        return hits / 24.0
    }

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        val doubt = claim?.let { 1 - likelihood(it, seat, rng) } ?: 0.0
        if (claim != null && (!beats(top) || doubt > 0.55 + rng.nextDouble() * 0.3)) return options(seat).first()
        val pool = KINDS.indices.flatMap { all(it) }.take(60).shuffled(rng).take(14)
        val pick = pool.maxByOrNull { likelihood(it, seat, rng) * 10 - it.kind * 0.4 + rng.nextDouble() * 0.2 }
            ?: return options(seat).first()
        return Opt("KIND:${pick.kind}", Msg(KINDS[pick.kind])).takeIf { draftKind < 0 } ?: draftStep(seat, rng)
    }

    private fun draftStep(seat: Int, rng: Random): Opt =
        options(seat).dropLast(1).maxBy { o ->
            val p = o.id.split(":")
            if (p[0] == "RANK") hands[seat].count { it.rank == p[1].toInt() } + rng.nextDouble()
            else likelihood(Claim(p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt()), seat, rng)
        }

    companion object {
        private val SUITS = listOf("CLUBS", "DIAMONDS", "HEARTS", "SPADES")
        private val KINDS = listOf(
            "highCard", "pair", "twoPair", "threeKind", "straight", "flush", "fullHouse", "fourKind", "straightFlush"
        )
        private const val HIGH = 0
        private const val PAIR = 1
        private const val TWO_PAIR = 2
        private const val TRIPS = 3
        private const val STRAIGHT = 4
        private const val FLUSH = 5
        private const val FULL_HOUSE = 6
        private const val QUADS = 7
        private const val STRAIGHT_FLUSH = 8
    }
}
