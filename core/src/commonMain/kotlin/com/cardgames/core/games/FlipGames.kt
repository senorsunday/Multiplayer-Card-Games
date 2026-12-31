package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.model.HouseRuleSpec
import kotlin.random.Random

/** Games of face-down packs turned one card at a time: no choices, all suspense. The last Player with cards wins. */
abstract class FlipGame(s: GameSetup) : TableGame(s) {
    protected val packs = List(n) { mutableListOf<Card>() }
    protected val pile = mutableListOf<Card>()
    override val handOrder get() = HandOrder.FIXED
    protected var flips = 0
    protected open fun holding(x: Int) = packs[x].size

    protected fun split(cards: List<Card>) { cards.forEachIndexed { i, c -> packs[(dealer + 1 + i) % n] += c } }

    /** Ends the Deal once one Player has everything, or when a flip limit has been agreed and is reached. */
    protected fun settled(): Boolean {
        val live = (0 until n).filter { holding(it) > 0 }
        val limit = rule("flipLimit", 0).let { if (it > 0) it else HARD_LIMIT }
        if (live.size > 1 && flips < limit) return false
        val best = live.ifEmpty { listOf(turn) }.let { l -> l.filter { x -> holding(x) == l.maxOf { holding(it) } } }
        for (x in best) points[x] = 1
        log(if (live.size <= 1) "hasAllCards" else "mostCardsHeld", SeatRef(best[0]))
        over = true
        return true
    }

    override val unit get() = "wins"
    override fun options(seat: Int): List<Opt> = listOf(Opt("FLIP", Msg("turnTopCard"), strong = true))
    override fun table(viewer: Int) = pile.takeLast(1)
    override fun status(viewer: Int): Msg = Msg("pileStatus", SeatRef(turn), pile.size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", holding(it))) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = emptyList<Card>() to Msg("cardCount", holding(seat))

    protected companion object { const val HARD_LIMIT = 4000 }
}

/** Beggar-My-Neighbour: a court card or Ace demands payment, unless one turns up among the cards paid. */
class BeggarGame(s: GameSetup) : FlipGame(s) {
    private var owed = 0
    private var claimant = -1

    init { split(s.deck); turn = nextSeat(dealer) }

    override fun apply(seat: Int, opt: Opt) {
        val c = packs[seat].removeAt(0)
        pile += c
        flips++
        log("turnsCard", SeatRef(seat), c)
        val price = when (c.rank) { 14 -> 4; 13 -> 3; 12 -> 2; 11 -> 1; else -> 0 }
        if (price > 0) {
            owed = price
            claimant = seat
            // A demand nobody can answer wins the pile at once.
            if ((0 until n).none { it != seat && packs[it].isNotEmpty() }) return collect(seat)
            turn = nextSeat(seat) { packs[it].isNotEmpty() }
        } else if (owed > 0) {
            owed--
            if (owed == 0) collect(claimant) else if (packs[seat].isEmpty()) {
                // A Player who runs out while paying is finished, and the next one takes over the debt.
                val next = nextSeat(seat) { packs[it].isNotEmpty() }
                if (next == claimant) collect(claimant) else turn = next
            }
        } else {
            turn = nextSeat(seat) { packs[it].isNotEmpty() }
            settled()
        }
    }

    private fun collect(x: Int) {
        log("takesPile", SeatRef(x), pile.size)
        packs[x] += pile
        pile.clear()
        owed = 0
        turn = x
        settled()
    }
    override fun status(viewer: Int) = if (owed > 0) Msg("owesCards", SeatRef(turn), owed, SeatRef(claimant)) else super.status(viewer)
}

/** War, and its Ukrainian cousin with 36 cards in which a Six beats an Ace. */
class WarGame(s: GameSetup, private val sixes: Boolean) : FlipGame(s) {
    private var shown = listOf<Pair<Int, Card>>()

    init { split(s.deck); turn = nextSeat(dealer) }

    /** Seats whose card is not beaten. Six over Ace only matters while no other card would beat the Six too. */
    private fun best(cards: List<Pair<Int, Card>>): List<Int> {
        val top = cards.maxOf { it.second.rank }
        if (sixes && rule("sixBeatsAce", true) && top == 14 && cards.any { it.second.rank == 6 }) return cards.filter { it.second.rank == 6 }.map { it.first }
        return cards.filter { it.second.rank == top }.map { it.first }
    }

    override fun apply(seat: Int, opt: Opt) {
        var fighters = (0 until n).filter { packs[it].isNotEmpty() }
        flips++
        var first = true
        while (true) {
            val able = fighters.filter { packs[it].isNotEmpty() }
            if (able.isEmpty()) {
                // Everyone in the war ran out together: they share the stake and fight on.
                log("warUnsettled")
                pile.shuffle(s.rng)
                pile.forEachIndexed { i, c -> packs[fighters[i % fighters.size]] += c }
                break
            }
            if (able.size == 1 && !first) { win(able[0]); break }
            fighters = able
            if (!first) for (x in fighters) repeat(minOf(rule("warFaceDownCount", 1), packs[x].size - 1)) { pile += packs[x].removeAt(0) }
            shown = fighters.map { it to packs[it].removeAt(0) }
            pile += shown.map { it.second }
            log("cardsShown", shown.map { it.second })
            val w = best(shown)
            if (w.size == 1) { win(w[0]); break }
            log("war", w.map { SeatRef(it) })
            fighters = w
            first = false
        }
        pile.clear()
        turn = nextSeat(seat) { packs[it].isNotEmpty() }
        settled()
    }

    private fun win(x: Int) {
        log("winsBattle", SeatRef(x), pile.size)
        // The stake goes under in any order, which keeps two packs from chasing each other for ever.
        packs[x] += pile.shuffled(s.rng)
    }
    override fun table(viewer: Int) = emptyList<Card>()
    override fun status(viewer: Int) = Msg("battleStatus", flips + 1)
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, shown.filter { it.first == x }.map { it.second }, Msg("cardCount", packs[x].size)) }
}

/** Rang Milanti: match the suit on top of the pile to win it and turn again. */
class SuitMatchGame(s: GameSetup) : FlipGame(s) {
    private val won = List(n) { mutableListOf<Card>() }
    override fun holding(x: Int) = packs[x].size + won[x].size

    init {
        val even = s.deck.size / n * n
        split(s.deck.take(even))
        // Cards that do not deal out evenly start the pile.
        pile += s.deck.drop(even)
        turn = dealer
    }

    override fun apply(seat: Int, opt: Opt) {
        if (packs[seat].isEmpty()) { packs[seat] += won[seat].shuffled(s.rng); won[seat].clear() }
        val c = packs[seat].removeAt(0)
        flips++
        log("turnsCard", SeatRef(seat), c)
        val hit = pile.lastOrNull()?.suit == c.suit
        pile += c
        if (hit) {
            won[seat] += pile
            log("takesPile", SeatRef(seat), pile.size)
            pile.clear()
        }
        if (settled()) return
        if (!hit || !rule("turnAgain", true)) turn = nextSeat(seat, -1) { holding(it) > 0 }
    }
}

/** Money / Floos: number cards are goods, court cards are the money that buys more of them. */
class MoneyGame(s: GameSetup) : FlipGame(s) {
    private val bank = List(n) { mutableListOf<Card>() }
    override fun holding(x: Int) = packs[x].size + bank[x].size

    init {
        for (r in 11..13) s.deck.filter { it.rank == r }.forEachIndexed { i, c -> bank[i % n] += c }
        split(s.deck.filter { it.rank !in 11..13 })
        turn = nextSeat(dealer)
    }

    private fun price(c: Card) = when (c.rank) { 12 -> 15; 11 -> 10; else -> 5 }
    private val goods get() = pile.count { it.rank !in 11..13 }

    override fun options(seat: Int): List<Opt> = when {
        packs[seat].isNotEmpty() -> super.options(seat)
        else -> bank[seat].distinctBy { it.rank }.sortedBy { price(it) }.map { Opt("BUY:${it.id}", Msg("buyCards", it, price(it))) }
    }

    override fun apply(seat: Int, opt: Opt) {
        flips++
        if (opt.id.startsWith("BUY")) {
            val c = bank[seat].first { it.id == opt.id.substringAfter(':').toInt() }
            bank[seat].remove(c)
            val rival = 1 - seat
            if (goods >= 5 || packs[rival].isEmpty()) {
                val got = pile.filter { it.rank !in 11..13 }.take(price(c))
                pile.removeAll(got)
                // The coin stays in the pile, under what is left of it, for whoever wins the pile next.
                pile.add(0, c)
                packs[seat] += got.shuffled(s.rng)
                log("buysFromPile", SeatRef(seat), c, got.size)
            } else {
                val got = List(minOf(price(c), packs[rival].size)) { packs[rival].removeAt(0) }
                bank[rival] += c
                packs[seat] += got
                log("buysFromRival", SeatRef(seat), c, got.size, SeatRef(rival))
            }
            if (packs[seat].isEmpty() && bank[seat].isEmpty()) finishTurn(seat)
            return
        }
        val c = packs[seat].removeAt(0)
        val top = pile.lastOrNull()
        pile += c
        log("turnsCard", SeatRef(seat), c)
        if (top != null && top.rank == c.rank || c.rank == 7 && c.suit == "DIAMONDS" && top != null && rule("sevenDiamondsSweeps", false)) {
            log("takesPile", SeatRef(seat), pile.size)
            bank[seat] += pile.filter { it.rank in 11..13 }
            packs[seat] += pile.filter { it.rank !in 11..13 }
            pile.clear()
        }
        finishTurn(seat)
    }
    private fun finishTurn(seat: Int) {
        if (holding(1 - seat) == 0 || holding(seat) == 0) { settled(); return }
        turn = 1 - seat
        settled()
    }
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, bank[it].sortedBy { c -> price(c) }, Msg("cardCount", packs[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random) = if (opt.id.startsWith("BUY")) price(bank[seat].first { it.id == opt.id.substringAfter(':').toInt() }).let { if (goods >= 5 && it > goods) -it.toDouble() else it.toDouble() } else 0.0
}

/**
 * Sevens and its relatives: build every suit up and down from its starting card and be the first to run out. Some tables play
 * for a pot that every pass makes bigger.
 */
class RowsGame(s: GameSetup, private val anchor: Int, private val starter: String, private val pot: Boolean, private val aceHigh: Boolean) : TableGame(s) {
    private val laid = mutableListOf<Card>()
    private var stake = 0
    private var passes = 0
    private val fine = rule("passChipFine", 1)

    init {
        dealAll(s.deck.toMutableList())
        if (pot) { for (x in 0 until n) points[x] = -1; stake = n }
        turn = hands.indexOfFirst { h -> h.any { opens(it) } }
    }
    private fun opens(c: Card) = c.rank == anchor && c.suit == starter
    private fun place(c: Card) = if (aceHigh || c.rank != 14) c.rank else 1
    private fun fits(c: Card): Boolean {
        if (laid.isEmpty()) return opens(c)
        val row = laid.filter { it.suit == c.suit }.map { place(it) }
        return if (row.isEmpty()) c.rank == anchor else place(c) == row.min() - 1 || place(c) == row.max() + 1
    }

    /** Holding back a card that could be played is allowed at some tables, at a price. */
    private val holdBack = rule("holdBackFine", 0)
    private fun price(x: Int) = holdBack + hands[x].count { it.rank == anchor && fits(it) } * rule("sevenPassFine", 5)

    override fun options(seat: Int): List<Opt> {
        val play = hands[seat].filter { fits(it) }.map { Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false) }
        return when {
            play.isEmpty() -> listOf(Opt("PASS", if (pot && fine > 0) Msg("payAndPass", fine) else Msg("pass"), strong = true))
            holdBack > 0 && laid.isNotEmpty() -> play + Opt("HOLD", Msg("payAndPass", price(seat)))
            else -> play
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.cards.isEmpty()) {
            val k = if (opt.id == "HOLD") price(seat) else if (pot) fine else 0
            points[seat] -= k
            stake += k
            if (k > 0) log("paysPot", SeatRef(seat), k) else log("passes", SeatRef(seat))
            passes++
            turn = nextSeat(seat)
            return
        }
        val c = opt.cards.single()
        take(seat, opt.cards)
        laid += c
        log("playsCard", SeatRef(seat), c)
        if (hands[seat].isNotEmpty()) { turn = nextSeat(seat); return }
        log("goesOut", SeatRef(seat))
        val perCard = !pot || rule("payPerCard", true)
        if (pot) { if (perCard) for (x in 0 until n) if (x != seat) { points[x] -= hands[x].size; stake += hands[x].size }; points[seat] += stake; log("winsPot", SeatRef(seat), stake) }
        else for (x in 0 until n) points[x] = hands[x].size
        over = true
    }

    override val lowerWins get() = !pot
    override val target: Int? get() = if (pot) null else rule("matchTarget", 50).takeIf { it > 0 }
    override fun table(viewer: Int) = laid.groupBy { it.suit }.values.flatMap { r -> listOf(r.minBy { place(it) }, r.maxBy { place(it) }).distinct() }
    override fun piles(viewer: Int) = table(viewer).groupBy { it.suit }.values.map { CardPile(it) }
    override fun status(viewer: Int) = if (pot) Msg("potStatus", SeatRef(turn), stake) else Msg("turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override val handOrder get() = HandOrder.ARRANGED
    override fun handView(viewer: Int) = hands[viewer].sortedWith(compareBy({ it.suit }, { place(it) }))
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "HOLD") return -50.0
        val c = opt.cards.firstOrNull() ?: return 0.0
        val h = hands[seat].filter { it != c && it.suit == c.suit }
        // Cards that open the way for this hand go first; middle cards that only help others wait.
        val road = h.count { (place(it) - anchor) * (place(c) - anchor) > 0 || place(c) == anchor }
        val end = place(c) == (if (aceHigh) s.deck.minOf { place(it) } else 1) || place(c) == s.deck.maxOf { place(it) }
        return road * 2.0 + kotlin.math.abs(place(c) - anchor) * 0.3 + if (end) 3 else 0
    }
}

private val flipLimit = GameRules.pick("flipLimit", 0, listOf(0, 200, 500), "Turn Limit", "Stop after this many turns; whoever holds the most cards wins. 0 plays until one Player has them all.")
private fun flip(vararg rules: HouseRuleSpec, drops: Set<String> = emptySet(), make: (GameSetup) -> TableGame) =
    GameSpec(drops = drops + setOf("slapDoubles", "slapSandwich", "faceCardTribute", "matchSuitOnly", "streakFlipOnCapture", "pictureCardBank"), houseRules = rules.toList() + flipLimit + GameRules.target(1, 1, 3, 5), create = make)
private val leftovers = GameRules.flag("payPerCard", true, "Pay For Leftovers", "When somebody goes out, everyone else pays one for each card still held.")
private fun passFine(k: Int) = GameRules.pick("passChipFine", k, listOf(0, 1, 2), "Pass Fine", "Paid into the pot for every pass.")
private val rowKeys = setOf("anchorRank", "starterCard", "aceHighLayout")

internal val flipGames: Map<String, GameSpec> = mapOf(
    "beggar-my-neighbor" to flip { BeggarGame(it) },
    "war-battle" to flip(GameRules.pick("warFaceDownCount", 1, listOf(1, 3, 4), "War Cards", "Cards each Player lays face down when a battle is tied.")) { WarGame(it, false) },
    "pianytsia-ukrainian" to flip(GameRules.flag("sixBeatsAce", true, "Six Beats Ace", "The lowest card beats the highest."), GameRules.pick("warFaceDownCount", 1, listOf(0, 1), "War Cards", "Cards each Player lays face down when a battle is tied.")) { WarGame(it, true) },
    "rang-milanti" to flip(GameRules.flag("turnAgain", true, "Turn Again", "Winning the pile earns another turn.")) { SuitMatchGame(it) },
    "money-floos" to flip(GameRules.flag("sevenDiamondsSweeps", false, "Seven Of Diamonds Sweeps", "The 7 of Diamonds takes the pile whatever lies on top.")) { MoneyGame(it) },
    "sevens" to GameSpec(drops = rowKeys, houseRules = listOf(GameRules.pick("anchorRank", 7, listOf(6, 7, 8), "Starting Rank", "The rank every suit starts from."), GameRules.target(50, 0, 25, 50, 100))) { RowsGame(it, it.rules.intRule("anchorRank", 7), "DIAMONDS", pot = false, aceHigh = false) },
    "satte-pe-satta" to GameSpec(drops = rowKeys, houseRules = listOf(GameRules.target(50, 0, 25, 50, 100))) { RowsGame(it, 7, "HEARTS", pot = false, aceHigh = false) },
    "fan-tan-parliament" to GameSpec(drops = rowKeys, houseRules = listOf(passFine(1), GameRules.pick("holdBackFine", 3, listOf(0, 3), "Holding Back Fine", "You may pass although you could play, for this price. 0: not allowed."), GameRules.pick("sevenPassFine", 5, listOf(0, 5), "Seven Fine", "Extra price for passing with a playable 7."), leftovers)) { RowsGame(it, 7, "DIAMONDS", pot = true, aceHigh = false) },
    "cinquillo-spanish" to GameSpec(drops = rowKeys, houseRules = listOf(passFine(1), leftovers)) { RowsGame(it, 5, "COINS", pot = true, aceHigh = false) },
    "devyatka-ukrainian-nine" to GameSpec(drops = rowKeys, houseRules = listOf(passFine(1), leftovers)) { RowsGame(it, 9, "DIAMONDS", pot = true, aceHigh = true) }
)
