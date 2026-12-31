package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Forty-One: Hearts are always trumps, everybody bids once for themselves and scores alone, but a Match is only won by a
 * Player whose partner across the table is above zero.
 */
class FortyOneGame(s: GameSetup) : TrickGame(s) {
    private val bids = IntArray(n)
    private var asked = 0
    private val floor = rule("minimumTotal", 11)

    init { trumps = "HEARTS"; dealAll(s.deck.toMutableList()); turn = nextSeat(dealer) }

    override val phase get() = if (asked < n) GamePhase.BIDDING else GamePhase.PLAYING
    override fun options(seat: Int) = if (asked < n) (1..13).map { Opt("BID:$it", Msg("bidPoints", it)) } else cardOpts(seat)

    override fun apply(seat: Int, opt: Opt) {
        if (asked == n) return playTo(seat, opt.cards.single())
        bids[seat] = opt.id.substringAfter(':').toInt()
        log("bidsNumber", SeatRef(seat), bids[seat])
        asked++
        turn = nextSeat(seat)
        if (asked == n && bids.sum() < floor) { log("bidsTooLow", bids.sum(), floor); over = true }
    }

    private fun price(b: Int) = if (b >= 7 && rule("highBidsDouble", true)) b * 2 else b

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        for (x in 0 until n) {
            points[x] = if (tricks[x] >= bids[x]) price(bids[x]) else -price(bids[x])
            log(if (tricks[x] >= bids[x]) "makesBid" else "isSet", SeatRef(x), bids[x], tricks[x])
        }
        over = true
        val goal = rule("matchTarget", 41)
        if (goal == 0) return
        val total = (0 until n).map { s.scores[it] + points[it] }
        val home = (0 until n).filter { total[it] >= goal && total[(it + 2) % n] > 0 }
        val best = home.filter { total[it] == home.maxOf { x -> total[x] } }.distinctBy { it % 2 }.ifEmpty { return }
        for (x in best) log("partnersWin", SeatRef(x), SeatRef((x + 2) % n))
        crown(best + best.map { (it + 2) % n })
    }

    /** Reaching the target is not enough on its own, so the Match ends only through [champion]. */
    override val target: Int? get() = null
    override fun allies(a: Int, b: Int) = a % 2 == b % 2
    override fun status(viewer: Int) = if (asked < n) Msg("bidStatus", SeatRef(turn)) else Msg("trumpStatus", SeatRef(turn), SuitRef("HEARTS"))
    override fun trickNote(x: Int) = if (bids[x] == 0) null else Msg("tricksOfNote", tricks[x], bids[x])
    override fun value(seat: Int, opt: Opt, rng: Random): Double =
        if (opt.id.startsWith("BID")) -kotlin.math.abs(opt.id.substringAfter(':').toInt() - trickHope(hands[seat], "HEARTS").roundToInt().coerceIn(2, 13)) * 2.0 else super.value(seat, opt, rng)
}

/**
 * Albastini: a Tanzanian relative of Briscola with a Seven just below the Ace. Before the trump card is turned the dealer's
 * opponents may show a card, and whoever guessed the suit swaps it for the turned card.
 */
class AlbastiniGame(s: GameSetup) : TrickGame(s) {
    private val stock = s.deck.without { it.rank == 2 || it.rank in 8..10 }
    override val teams = if (rule("partnersAtFour", true)) (if (n == 4) listOf(listOf(0, 2), listOf(1, 3)) else if (n == 6) listOf(listOf(0, 2, 4), listOf(1, 3, 5)) else null) else null
    private val sides = teams ?: (0 until n).map { listOf(it) }
    private val shown = mutableMapOf<Int, Card>()
    private var indicator: Card? = null

    init {
        dealFrom(stock, 5)
        turn = nextSeat(dealer)
        if (!rule("oteaEnabled", true)) turnTrump()
    }

    private fun mayShow(x: Int) = x != dealer && !allies(x, dealer)

    override val mustFollow get() = false
    override fun pip(c: Card) = when (c.rank) { 14 -> 11; 7 -> 10; 13 -> 4; 11 -> 3; 12 -> 2; else -> 0 }
    override fun power(c: Card) = when (c.rank) { 14 -> 14; 7 -> 13; 13 -> 12; 11 -> 11; 12 -> 10; else -> c.rank }
    override val phase get() = if (indicator == null) GamePhase.BIDDING else GamePhase.PLAYING

    override fun options(seat: Int): List<Opt> = if (indicator != null) cardOpts(seat) else
        listOf(Opt("PASS", Msg("pass"), strong = true)) + hands[seat].filter { c -> shown.values.none { it.suit == c.suit } }.map { Opt("OTEA:${it.id}", Msg("exposeCard", it), listOf(it), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        if (indicator != null) return playTo(seat, opt.cards.single())
        if (opt.id == "PASS") log("passes", SeatRef(seat)) else { shown[seat] = opt.cards.single(); log("exposes", SeatRef(seat), opt.cards[0]) }
        turn = nextSeat(seat) { mayShow(it) || it == dealer }
        if (turn == dealer) turnTrump()
    }

    private fun turnTrump() {
        var card = stock.removeAt(stock.size - 1)
        trumps = card.suit
        log("trumpTurned", card)
        shown.entries.firstOrNull { it.value.suit == card.suit }?.let { (x, c) ->
            take(x, listOf(c))
            hands[x] += card
            log("swapsFor", SeatRef(x), c, card)
            card = c
        }
        shown.clear()
        indicator = card
        // Five Players leave the trump card out, so that everybody plays seven cards.
        if (n != 5) stock.add(0, card)
        turn = nextSeat(dealer)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        var x = winner
        if (stock.isNotEmpty()) repeat(n) { hands[x] += stock.removeAt(stock.size - 1); x = nextSeat(x) }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        val got = sides.map { t -> t.sumOf { pipsOf(it) } }
        for ((i, t) in sides.withIndex()) log("countsPoints", t.map { SeatRef(it) }, got[i])
        val best = got.indices.filter { got[it] == got.max() }
        if (best.size > 1) { log("nobodyScores"); return }
        val low = got.indices.any { it != best[0] && got[it] < 10 * sides[it].size } && rule("lowScoreDouble", true)
        for (y in sides[best[0]]) points[y] = if (low) 2 else 1
    }

    override val target: Int? get() = rule("matchTarget", 5).takeIf { it > 0 }
    override fun table(viewer: Int) = trick.map { it.second }.ifEmpty { listOfNotNull(indicator.takeIf { stock.isNotEmpty() }) }
    override fun piles(viewer: Int) = listOfNotNull(indicator?.let { CardPile(listOf(it), Msg("pileTrump")) })
    override fun status(viewer: Int) = if (indicator == null) Msg("oteaStatus", SeatRef(turn)) else Msg("countStatus", SeatRef(turn), SuitRef(trumps!!), pipsOf(viewer.coerceIn(0, n - 1)))
    override fun rows(viewer: Int) = if (indicator == null) (0 until n).map { SeatRow(it, listOfNotNull(shown[it])) } else super.rows(viewer)
    override val trickBase get() = 0.5
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when {
        opt.id == "PASS" -> 0.0
        // A worthless card is a free chance at a better trump.
        opt.id.startsWith("OTEA") -> if (pip(opt.cards[0]) == 0) 1.0 - power(opt.cards[0]) * 0.05 else -pip(opt.cards[0]).toDouble()
        else -> super.value(seat, opt, rng)
    }
}

internal val crossTableGames: Map<String, GameSpec> = mapOf(
    "forty-one" to GameSpec(houseRules = listOf(GameRules.target(41, 31, 41, 51, 0),
        GameRules.pick("minimumTotal", 11, listOf(10, 11, 12), "Lowest Total Bid", "If the four bids add up to less, the cards are thrown in."),
        GameRules.flag("highBidsDouble", true, "High Bids Count Double", "Bids of seven or more win or lose twice their value."))) { FortyOneGame(it) },
    "albastini" to GameSpec(deck = { _, _ -> DeckSystemIds.FRENCH_52 }, houseRules = listOf(GameRules.target(5, 3, 5, 10, 0),
        GameRules.flag("oteaEnabled", true, "Otea", "Before trumps are turned, the dealer's opponents may show a card; the right suit swaps it for the turned card."),
        GameRules.flag("lowScoreDouble", true, "Low Score Pays Double", "The winner scores 2 when a loser took fewer than 10 points for each of its Players."),
        GameRules.flag("partnersAtFour", true, "Partners At Four", "With four Players, opposite Seats play as partners."))) { AlbastiniGame(it) }
)
