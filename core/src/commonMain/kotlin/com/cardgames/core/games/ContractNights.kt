package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** One Deal of an avoidance night. */
enum class Dish { NO_TRICKS, NO_HEARTS, NO_QUEENS, NO_KING, NO_LAST, SALAD, NO_LAST_TWO, NO_HEART_KING, TRUMPS, NO_TRUMP, DOMINOES }

/**
 * Canadian Salad: six Deals, each with something else to avoid, and all of it at once in the last. Custom Medley uses the same
 * play but lets each dealer pick from a longer menu, once each.
 */
class SaladGame(s: GameSetup, private val medley: Boolean) : TrickGame(s) {
    private val spent = s.carry.split("|").map { p -> p.split(",").mapNotNull { it.toIntOrNull() }.toSet() }.let { l -> List(n) { l.getOrNull(it) ?: emptySet() } }
    private var dish: Dish? = if (medley) null else Dish.entries[(s.dealNumber - 1) % 6]
    private var asking = false
    /** Dominoes: lowest and highest card laid in each suit, and the finishing order. */
    private val laid = mutableMapOf<String, IntRange>()
    private val finished = mutableListOf<Int>()
    private val menu = listOf(Dish.NO_TRICKS, Dish.NO_HEARTS, Dish.NO_QUEENS, Dish.NO_HEART_KING, Dish.NO_LAST_TWO, Dish.TRUMPS, Dish.DOMINOES)

    init {
        dealAll(evenDeck(s.deck, n))
        turn = if (medley) dealer else nextSeat(dealer)
        dish?.let { log("dishIs", Msg("dish_${it.name}")) }
    }

    private fun left(x: Int) = menu.filter { it.ordinal !in spent[x] }
    private val dominoes get() = dish == Dish.DOMINOES
    override fun plays(seat: Int) = !dominoes || seat !in finished

    override fun options(seat: Int): List<Opt> = when {
        dish == null -> left(seat).map { Opt("DISH:${it.ordinal}", Msg("dish_${it.name}")) }
        asking -> suits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        dominoes -> hands[seat].filter { fits(it) }.map { cardOpt(it) }.ifEmpty { listOf(Opt("PASS", Msg("cannotPlay"), strong = true)) }
        else -> cardOpts(seat)
    }

    private val suits = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")
    /** The rank every suit starts from. */
    private val start = 8
    private fun fits(c: Card) = laid[c.suit]?.let { c.rank == it.first - 1 || c.rank == it.last + 1 } ?: (c.rank == start)

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "DISH" -> {
                dish = Dish.entries[opt.id.substringAfter(':').toInt()]
                log("dealerPicks", SeatRef(seat), Msg("dish_${dish!!.name}"))
                if (dish == Dish.TRUMPS) asking = true
            }
            "TRUMP" -> { asking = false; trumps = opt.id.substringAfter(':'); log("trumpIs", SuitRef(trumps!!)) }
            "PASS" -> { log("cannotPlayLog", SeatRef(seat)); turn = nextSeat(seat) { it !in finished } }
            else -> if (!dominoes) playTo(seat, opt.cards.single()) else {
                val c = opt.cards.single()
                take(seat, opt.cards)
                laid[c.suit] = laid[c.suit]?.let { minOf(it.first, c.rank)..maxOf(it.last, c.rank) } ?: (c.rank..c.rank)
                log("playsCard", SeatRef(seat), c)
                if (hands[seat].isEmpty()) {
                    finished += seat
                    val pay = listOf(45, 20, 5)
                    points[seat] = pay.getOrElse(finished.size - 1) { 0 }
                    log("goesOut", SeatRef(seat))
                    if (finished.size == n - 1) {
                        points[(0 until n).first { it !in finished }] = -5
                        return finish()
                    }
                }
                turn = nextSeat(seat) { it !in finished }
            }
        }
    }

    private fun cost(d: Dish, c: Card): Int = when (d) {
        Dish.NO_HEARTS -> if (c.suit == "HEARTS") (if (!medley) 10 else if (c.rank == 14) 6 else 2) else 0
        Dish.NO_QUEENS -> if (c.rank == 12) (if (medley) 6 else 25) else 0
        Dish.NO_KING -> if (c.suit == "SPADES" && c.rank == 13) 100 else 0
        Dish.NO_HEART_KING -> if (c.suit == "HEARTS" && c.rank == 13) 20 else 0
        Dish.SALAD -> listOf(Dish.NO_HEARTS, Dish.NO_QUEENS, Dish.NO_KING).sumOf { cost(it, c) }
        else -> 0
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val d = dish!!
        var k = cards.sumOf { cost(d, it.second) }
        val end = hands.all { it.isEmpty() }
        if (d == Dish.NO_TRICKS || d == Dish.SALAD) k += if (medley) 2 else 10
        if (end && (d == Dish.NO_LAST || d == Dish.SALAD)) k += 100
        if (d == Dish.NO_LAST_TWO) k += if (end) 20 else if (hands.all { it.size == 1 }) 10 else 0
        if (d == Dish.TRUMPS) k = 5
        // Canadian Salad counts up what was taken; a medley writes penalties below the line.
        points[winner] += if (medley && d != Dish.TRUMPS) -k else k
        if (end || d == Dish.NO_HEART_KING && k > 0) finish()
    }

    private fun finish() {
        over = true
        dish?.let { log("dishIs", Msg("dish_${it.name}")) }
        if (!medley) { if (s.dealNumber >= 6 * rule("roundsPerMatch", 1)) crownBest() }
        else if (s.dealNumber >= rule("contractsEach", menu.size) * n) crownBest()
    }

    override fun carryOut() = if (!medley) "" else (0 until n).joinToString("|") { x -> (if (x == dealer) (spent[x] + (dish?.ordinal ?: 0)).let { if (it.size == menu.size) emptySet() else it } else spent[x]).joinToString(",") }
    override val lowerWins get() = !medley
    override val target: Int? get() = null
    override val phase get() = if (dish == null || asking) GamePhase.BIDDING else GamePhase.PLAYING
    override fun table(viewer: Int): List<Card> = if (!dominoes) super.table(viewer) else suits.flatMap { su -> laid[su]?.let { r -> listOf(r.first, r.last).distinct().map { k -> s.deck.first { it.suit == su && it.rank == k } } } ?: emptyList() }
    override fun piles(viewer: Int) = if (!dominoes) super.piles(viewer) else table(viewer).groupBy { it.suit }.values.map { CardPile(it) }
    override fun status(viewer: Int) = dish?.let { Msg("dishStatus", SeatRef(turn), Msg("dish_${it.name}")) } ?: Msg("dealerPicksStatus", SeatRef(turn))
    override fun trickNote(x: Int) = if (dominoes) Msg("cardCount", hands[x].size) else Msg("pointsNote", points[x])
    override fun appetite(seat: Int) = if (dish == Dish.TRUMPS) 1.0 else -1.0
    override fun gain(c: Card) = dish?.let { cost(it, c) * (if (medley) 1.0 else 0.2) } ?: 0.0
    override val trickBase get() = when (dish) { Dish.NO_TRICKS, Dish.SALAD, Dish.TRUMPS -> 3.0; Dish.NO_LAST, Dish.NO_LAST_TWO -> if (hands[turn].size <= 2) 10.0 else -1.0; else -> 0.1 }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "DISH" -> when (Dish.entries[opt.id.substringAfter(':').toInt()]) {
                Dish.TRUMPS -> suits.maxOf { su -> h.count { it.suit == su } } * 1.6 + h.count { it.rank >= 13 } - 11.0
                Dish.DOMINOES -> h.count { it.rank in 6..10 } - 6.0
                Dish.NO_HEARTS -> 3.0 - h.filter { it.suit == "HEARTS" }.sumOf { it.rank - 7 } * 0.2
                Dish.NO_QUEENS -> 2.0 - h.count { it.rank >= 12 } * 0.6
                Dish.NO_HEART_KING -> if (h.any { it.suit == "HEARTS" && it.rank >= 13 }) -2.0 else 2.0
                else -> 2.0 - h.count { it.rank >= 11 } * 0.5
            }
            "TRUMP" -> h.filter { it.suit == opt.id.substringAfter(':') }.sumOf { 3 + it.rank * 0.2 }
            "PASS" -> 0.0
            else -> if (dominoes) opt.cards[0].let { c -> h.count { it.suit == c.suit && (if (c.rank > start) it.rank > c.rank else if (c.rank < start) it.rank < c.rank else true) } * 1.0 } else super.value(seat, opt, rng)
        }
    }
}

/**
 * Coiffeur Jass: each side plays ten contracts once, each worth its own multiple. The Swiss Jass pack changes its order with
 * the contract: trumps, tops-down, bottoms-up and mixtures of the two.
 */
class CoiffeurGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private enum class Kind { ROSES, SHIELDS, ACORNS, BELLS, TOPS, BOTTOMS, SLALOM, GUSTI, MISERE, JOKER }

    private val used = s.carry.split("|").map { p -> p.split(",").mapNotNull { it.toIntOrNull() }.toSet() }.let { l -> List(2) { l.getOrNull(it) ?: emptySet() } }
    private fun left(side: Int) = Kind.entries.filter { it.ordinal !in used[side] }
    private val forehand = nextSeat(dealer)
    private var asked = 0
    private var row: Kind? = null
    private var kind: Kind? = null
    private var picker = -1
    private var topsFirst = true
    private var stage = "CHOOSE"

    init { dealAll(s.deck.toMutableList()); turn = forehand; skip() }

    /** A side that has used every contract has nothing left to say. */
    private fun skip() { while (asked < 4 && left(turn % 2).isEmpty()) { asked++; turn = nextSeat(turn) } }

    /** Whether the current trick runs from the Ace down. */
    private val tops: Boolean get() = when (kind) {
        Kind.BOTTOMS -> false
        Kind.SLALOM -> (tricksPlayed % 2 == 0) == topsFirst
        Kind.GUSTI -> (tricksPlayed < 5) == topsFirst
        else -> true
    }

    override fun power(c: Card): Int = if (isTrump(c)) when (c.rank) { 11 -> 30; 9 -> 29; else -> c.rank + 10 } else if (tops) c.rank else 20 - c.rank
    override fun pip(c: Card): Int = when {
        isTrump(c) && c.rank == 11 -> 20
        isTrump(c) && c.rank == 9 -> 14
        c.rank == 14 -> if (kind == Kind.BOTTOMS) 0 else 11
        c.rank == 6 -> if (kind == Kind.BOTTOMS) 11 else 0
        c.rank == 10 -> 10
        c.rank == 8 -> if (trumps == null) 8 else 0
        c.rank == 13 -> 4
        c.rank == 12 -> 3
        c.rank == 11 -> 2
        else -> 0
    }

    /** Trumping is always allowed, but not below a trump already played; the trump Under never has to be shown. */
    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        val led = ledSuit ?: return h
        val same = h.filter { it.suit == led }
        if (led == trumps) return if (same.isEmpty() || same.all { it.rank == 11 }) h else same
        val best = trick.map { it.second }.filter { isTrump(it) }.maxOfOrNull { power(it) } ?: 0
        val ruffs = h.filter { isTrump(it) && power(it) > best }
        if (same.isNotEmpty()) return same + ruffs
        return h.filter { !isTrump(it) || power(it) > best }.ifEmpty { h }
    }

    override val phase get() = if (stage == "PLAY") GamePhase.PLAYING else GamePhase.BIDDING
    private fun multiple(k: Kind) = if (rule("equalMultipliers", false)) 1 else k.ordinal + 1

    override fun options(seat: Int): List<Opt> = when (stage) {
        "CHOOSE" -> (if (asked < 4) listOf(Opt("PASS", Msg("pass"), strong = true)) else emptyList()) + left(seat % 2).map { Opt("PICK:${it.ordinal}", Msg("coiffeurPick", Msg("jass_${it.name}"), multiple(it))) }
        "JOKER" -> Kind.entries.filter { it != Kind.JOKER }.map { Opt("AS:${it.ordinal}", Msg("jass_${it.name}")) }
        "ORDER" -> listOf(Opt("TOPS", Msg("startTops")), Opt("BOTTOMS", Msg("startBottoms")))
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        val arg = opt.id.substringAfter(':', "")
        when (opt.id.substringBefore(':')) {
            "PASS" -> {
                log("passes", SeatRef(seat))
                asked++
                turn = nextSeat(seat)
                skip()
                // Everybody passed: the first Player has to pick after all.
                if (asked >= 4) turn = if (left(forehand % 2).isNotEmpty()) forehand else nextSeat(forehand)
            }
            "PICK" -> { row = Kind.entries[arg.toInt()]; picker = seat; log("picksContract", SeatRef(seat), Msg("jass_${row!!.name}"), multiple(row!!)); if (row == Kind.JOKER) stage = "JOKER" else set(row!!) }
            "AS" -> { log("picksContract", SeatRef(seat), Msg("jass_${Kind.entries[arg.toInt()].name}"), multiple(Kind.JOKER)); set(Kind.entries[arg.toInt()]) }
            "TOPS", "BOTTOMS" -> { topsFirst = opt.id == "TOPS"; stage = "PLAY" }
            else -> playTo(seat, opt.cards.single())
        }
    }

    private fun set(k: Kind) {
        kind = k
        if (k.ordinal < 4) trumps = k.name
        stage = if (k == Kind.SLALOM || k == Kind.GUSTI) "ORDER" else "PLAY"
        turn = picker
    }

    private var lastPoints = -1
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        val side = picker % 2
        lastPoints = winner % 2
        val got = teams[side].sumOf { pipsOf(it) } + if (lastPoints == side) 5 else 0
        val won = teams[side].sumOf { tricks[it] }
        // Points turn round in a Misère, and all nine tricks are worth a hundred more.
        val raw = if (kind == Kind.MISERE) (if (won == 0) 257 else 157 - got) else if (won == 9) 257 else got
        val k = raw / 10 * multiple(row!!)
        for (x in teams[side]) points[x] = k
        log("coiffeurCounts", teams[side].map { SeatRef(it) }, raw, raw / 10, multiple(row!!), k)
        over = true
        if (used.sumOf { it.size } + 1 >= 20) crownBest()
    }

    override fun carryOut() = (0..1).joinToString("|") { side -> (if (picker >= 0 && picker % 2 == side) used[side] + row!!.ordinal else used[side]).joinToString(",") }
    override val target: Int? get() = null
    override fun status(viewer: Int) = if (stage != "PLAY") Msg("coiffeurChoose", SeatRef(turn)) else Msg("contractGameStatus", SeatRef(turn), SeatRef(picker), Msg(if (kind == Kind.SLALOM || kind == Kind.GUSTI) (if (tops) "jass_TOPS" else "jass_BOTTOMS") else "jass_${kind!!.name}"))
    override fun trickNote(x: Int) = Msg("pointsNote", teams[x % 2].sumOf { pipsOf(it) })
    override fun appetite(seat: Int) = if (kind == Kind.MISERE && seat % 2 == picker % 2) -1.0 else 1.0

    private fun hope(x: Int, k: Kind): Double {
        val h = hands[x]
        return when (k) {
            Kind.TOPS -> h.count { it.rank == 14 } * 1.6 + h.count { it.rank == 13 } * 0.8 + h.count { it.rank == 12 } * 0.4
            Kind.BOTTOMS -> h.count { it.rank == 6 } * 1.6 + h.count { it.rank == 7 } * 0.8 + h.count { it.rank == 8 } * 0.4
            Kind.SLALOM, Kind.GUSTI -> (hope(x, Kind.TOPS) + hope(x, Kind.BOTTOMS)) * 0.75
            Kind.MISERE -> 5.5 - h.count { it.rank >= 12 } * 0.8
            Kind.JOKER -> Kind.entries.filter { it != Kind.JOKER }.maxOf { hope(x, it) } - 0.8
            else -> h.filter { it.suit == k.name }.sumOf { if (it.rank == 11) 2.2 else if (it.rank == 9) 1.6 else 0.8 } + h.count { it.suit != k.name && it.rank == 14 } * 0.7
        }
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "PASS" -> 0.0
        "PICK" -> Kind.entries[opt.id.substringAfter(':').toInt()].let { k -> hope(seat, k) - 3.6 - multiple(k) * 0.12 + asked * 0.15 }
        "AS" -> hope(seat, Kind.entries[opt.id.substringAfter(':').toInt()])
        "TOPS" -> hope(seat, Kind.TOPS)
        "BOTTOMS" -> hope(seat, Kind.BOTTOMS)
        else -> super.value(seat, opt, rng)
    }
}

private val nightDrops = setOf("dealerChoosesContract", "doublingEnabled", "contractCount")

internal val nightGames: Map<String, GameSpec> = mapOf(
    "canadian-salad" to GameSpec(drops = nightDrops, houseRules = listOf(GameRules.pick("roundsPerMatch", 1, listOf(1, 2, 3), "Times Through the List", "How often the whole list of Deals is played."))) { SaladGame(it, medley = false) },
    "custom-medley" to GameSpec(drops = nightDrops, houseRules = listOf(GameRules.pick("contractsEach", 7, listOf(3, 5, 7), "Contracts Each", "How many contracts every dealer picks before the Match ends."))) { SaladGame(it, medley = true) },
    "coiffeur-jass" to GameSpec(drops = nightDrops, houseRules = listOf(GameRules.flag("equalMultipliers", false, "Equal Contracts", "Every contract counts once instead of being multiplied by its place on the list."))) { CoiffeurGame(it) }
)
