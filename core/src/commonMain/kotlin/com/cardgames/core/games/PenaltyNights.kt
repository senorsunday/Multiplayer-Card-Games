package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.model.HouseRuleSpec
import kotlin.random.Random

enum class PenaltyKind { KEIN_STICH, ROSBIRATSCHKA, LORUM }

/** What one Deal of a penalty evening is about; [term] names it in the message bundles. */
private enum class Penalty(val term: String) {
    TRICKS("noTricks"), HEARTS("noHearts"), QUEENS("noQueens"), JACKS("noJacks"), HEART_KING("noHeartKing"),
    /** Rows from the Jacks in both directions. */
    DOMINO("dominoes"),
    /** A shared running count to a hundred. */
    HUNDRED("hundred"),
    /** Runs of up to four cards in one suit. */
    QUADS("quads"),
    /** The next rank in any suit, or a pass. */
    TRAIN("train"),
    /** Rows from the first card led, upwards and round the corner. */
    LAYOUT("lorum")
}

/**
 * Central European penalty evenings with 32 cards and a fixed list of Deals: Kein Stich, Rosbiratschka and Lorum. The trick
 * Deals have no trumps and follow suit; the others are layouts and races to an empty hand.
 */
class PenaltyNight(s: GameSetup, private val kind: PenaltyKind) : TrickGame(s) {
    private val list = when (kind) {
        PenaltyKind.KEIN_STICH -> listOf(Penalty.TRICKS, Penalty.HEARTS, Penalty.QUEENS, Penalty.HEART_KING, Penalty.DOMINO)
        PenaltyKind.ROSBIRATSCHKA -> listOf(Penalty.TRICKS, Penalty.HEARTS, Penalty.JACKS, Penalty.HEART_KING, Penalty.HUNDRED, Penalty.DOMINO)
        PenaltyKind.LORUM -> listOf(Penalty.HEARTS, Penalty.QUEENS, Penalty.TRICKS, Penalty.QUADS, Penalty.TRAIN, Penalty.HEART_KING, Penalty.LAYOUT)
    }
    private val length = if (kind == PenaltyKind.LORUM) rule("dealsPerMatch", 28) else list.size * rule("roundsPerMatch", 1)
    /** Lorum's dealer deals the whole list before the next one takes over. */
    private val host = if (kind == PenaltyKind.LORUM) (dealer - (s.dealNumber - 1) + (s.dealNumber - 1) / 7).mod(n) else dealer
    private val deal = list[(s.dealNumber - 1) % list.size]
    private val pack = when {
        kind != PenaltyKind.ROSBIRATSCHKA || n == 4 -> s.deck.filter { it.rank >= 7 }
        n == 3 -> s.deck.filter { it.rank >= 9 }
        n == 5 -> s.deck.without { it.rank == 6 && it.suit == "DIAMONDS" }
        else -> s.deck
    }
    private val ranks = pack.map { it.rank }.distinct().sorted()
    private val tricky = deal.ordinal <= Penalty.HEART_KING.ordinal

    private var pot = if (kind == PenaltyKind.LORUM) s.carry.toIntOrNull() ?: 0 else 0
    private val laid = mutableListOf<Card>()
    private val finished = mutableListOf<Int>()
    private var start = 11
    private var count = 0
    /** Seats that have passed since the last card, and the cards of the present run. */
    private var idle = 0
    private val run = mutableListOf<Card>()

    init {
        dealAll(pack.toMutableList())
        log("dishIs", Msg("term_${deal.term}"))
        turn = nextSeat(host)
        if (deal == Penalty.DOMINO && kind == PenaltyKind.KEIN_STICH) turn = hands.indexOfFirst { h -> h.any { it.rank == 11 && it.suit == "CLUBS" } }
    }

    // ---- Moves ----

    private fun after(r: Int) = ranks[(ranks.indexOf(r) + 1) % ranks.size]
    private fun fits(c: Card): Boolean = when (deal) {
        Penalty.DOMINO -> {
            val row = laid.filter { it.suit == c.suit }
            if (laid.isEmpty()) c.rank == 11 && (kind == PenaltyKind.ROSBIRATSCHKA || c.suit == "CLUBS") else c.rank == 11 || row.any { kotlin.math.abs(it.rank - c.rank) == 1 }
        }
        Penalty.LAYOUT -> laid.isEmpty() || laid.filter { it.suit == c.suit }.let { row -> if (row.isEmpty()) c.rank == start else after(row.last().rank) == c.rank }
        Penalty.TRAIN -> run.isEmpty() || c.rank == after(run.last().rank)
        else -> true
    }

    override fun options(seat: Int): List<Opt> {
        if (tricky) return cardOpts(seat)
        val cards = hands[seat].filter { fits(it) }.map { cardOpt(it) }
        return when {
            deal == Penalty.TRAIN && run.isNotEmpty() -> cards + Opt("PASS", Msg("pass"), strong = cards.isEmpty())
            else -> cards.ifEmpty { listOf(Opt("PASS", Msg("cannotPlay"), strong = true)) }
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "PASS") {
            log(if (deal == Penalty.TRAIN) "passes" else "cannotPlayLog", SeatRef(seat))
            if (deal == Penalty.LAYOUT) { points[seat]--; pot++ }
            turn = nextSeat(seat) { it !in finished }
            // Nobody can carry the train on: whoever played last starts a new one.
            if (deal == Penalty.TRAIN && ++idle == n - 1) { run.clear(); idle = 0 }
            return
        }
        val c = opt.cards.single()
        if (tricky) return playTo(seat, c)
        lay(seat, c)
        when (deal) {
            Penalty.HUNDRED -> {
                val before = count
                count += schafkopfPips(c)
                val k = (if (before <= 25 && count > 25) 1 else 0) + (if (before <= 50 && count > 50) 2 else 0) + (if (before <= 100 && count > 100) 5 else 0)
                if (k > 0) { points[seat] += k; log("crossesCount", SeatRef(seat), count, k) }
                if (count > 100) return finish()
                turn = nextSeat(seat) { hands[it].isNotEmpty() }
            }
            Penalty.QUADS -> {
                var who = seat
                var at = c
                run.clear()
                run += c
                // The next card of the suit follows by itself, whoever has it, up to four cards.
                while (hands[who].isNotEmpty() && run.size < 4) {
                    val next = pack.first { it.suit == at.suit && it.rank == after(at.rank) }
                    who = (0 until n).firstOrNull { next in hands[it] } ?: break
                    lay(who, next)
                    run += next
                    at = next
                }
                turn = who
                if (hands[who].isEmpty()) collect(who)
            }
            Penalty.TRAIN -> { run += c; idle = 0; if (hands[seat].isEmpty()) collect(seat) else turn = nextSeat(seat) }
            Penalty.LAYOUT -> {
                if (laid.size == 1) { start = c.rank; log("startsFrom", RankRef(c.rank)) }
                if (hands[seat].isEmpty()) { points[seat] += pot; if (pot > 0) log("winsPot", SeatRef(seat), pot); pot = 0; collect(seat) } else turn = nextSeat(seat)
            }
            else -> {
                if (hands[seat].isEmpty()) { finished += seat; log("goesOut", SeatRef(seat)) }
                if (finished.size == n - 1) {
                    val last = (0 until n).first { it !in finished }
                    if (kind == PenaltyKind.ROSBIRATSCHKA) points[last] += 8 else (finished + last).forEachIndexed { i, x -> points[x] += listOf(100, 50, 10, 0)[i] }
                    return finish()
                }
                turn = nextSeat(seat) { it !in finished }
            }
        }
    }

    private fun lay(seat: Int, c: Card) {
        take(seat, listOf(c))
        laid += c
        log("playsCard", SeatRef(seat), c)
    }

    /** Out first: a chip for every card the others still hold. */
    private fun collect(w: Int) {
        log("goesOut", SeatRef(w))
        for (x in 0 until n) if (x != w) { points[x] -= hands[x].size; points[w] += hands[x].size }
        finish()
    }

    // ---- Trick Deals ----

    /** Units a card is worth to the Deal's penalty, before the game's own price. */
    private fun units(c: Card): Int = when (deal) {
        Penalty.HEARTS -> if (c.suit != "HEARTS") 0 else if (kind == PenaltyKind.ROSBIRATSCHKA && n == 3 && c.rank >= 13) 2 else 1
        Penalty.QUEENS -> if (c.rank != 12) 0 else if (kind == PenaltyKind.LORUM) listOf("CLUBS", "SPADES", "DIAMONDS", "HEARTS").indexOf(c.suit) + 1 else 1
        Penalty.JACKS -> if (c.rank == 11) 1 else 0
        Penalty.HEART_KING -> if (c.suit == "HEARTS" && c.rank == 13) 1 else 0
        else -> 0
    }
    private val got = IntArray(n)
    private val march get() = kind == PenaltyKind.KEIN_STICH && rule("marchBonus", true) && tricks.count { it > 0 } == 1

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val end = hands.all { it.isEmpty() }
        got[winner] += if (deal != Penalty.TRICKS) cards.sumOf { units(it.second) } else if (kind == PenaltyKind.ROSBIRATSCHKA && (end && n >= 5 || tricksPlayed == 1 && n == 6)) 2 else 1
        val gone = deal != Penalty.TRICKS && got.sum() == pack.sumOf { units(it) }
        if (!end && (!gone || march)) return
        if (end && march) {
            log("sweepsAll", SeatRef(winner))
            for (x in 0 until n) points[x] = if (x == winner) 50 else -30
            return finish()
        }
        when (kind) {
            PenaltyKind.KEIN_STICH -> { val price = when (deal) { Penalty.QUEENS -> 10; Penalty.HEART_KING -> 40; else -> 5 }; for (x in 0 until n) points[x] = -got[x] * price }
            PenaltyKind.ROSBIRATSCHKA -> settle()
            PenaltyKind.LORUM -> share()
        }
        finish()
    }

    /** Rosbiratschka doubles the price as soon as somebody stayed clean, and rewards taking the lot. */
    private fun settle() {
        if (deal == Penalty.HEART_KING) { for (x in 0 until n) points[x] = got[x] * 8; return }
        val price = (if (deal == Penalty.JACKS) 2 else 1) * if (got.any { it == 0 }) 2 else 1
        val all = got.indices.singleOrNull { got[it] > 0 }
        for (x in 0 until n) points[x] = if (all == x) -8 else got[x] * price
        if (all != null) log("tookEverything", SeatRef(all))
    }

    /** Lorum: the clean Players share what the others pay, and somebody who takes everything is paid by all. */
    private fun share() {
        if (deal == Penalty.HEART_KING) { val x = got.indexOfFirst { it > 0 }; points[x] = -10; pot += 10; log("paysPot", SeatRef(x), 10); return }
        val total = got.sum()
        val clean = (0 until n).filter { got[it] == 0 }
        if (clean.size == n - 1) {
            val w = got.indexOfFirst { it > 0 }
            for (x in clean) { points[x] = -total; points[w] += total }
            log("tookEverything", SeatRef(w))
            return
        }
        for (x in 0 until n) points[x] = -got[x]
        if (clean.isEmpty()) { pot += total; log("potStays", pot) } else for (x in clean) points[x] = total / clean.size
    }

    private fun finish() {
        over = true
        log("dishIs", Msg("term_${deal.term}"))
        if (s.dealNumber >= length) crownBest()
    }

    override fun carryOut() = if (kind == PenaltyKind.LORUM) "$pot" else ""
    override val lowerWins get() = kind == PenaltyKind.ROSBIRATSCHKA
    override val target: Int? get() = null

    // ---- Table ----

    override fun table(viewer: Int): List<Card> = when (deal) {
        Penalty.DOMINO -> NIGHT_SUITS.flatMap { su -> laid.filter { it.suit == su }.sortedBy { it.rank }.let { r -> listOfNotNull(r.firstOrNull(), r.lastOrNull()).distinct() } }
        Penalty.LAYOUT -> NIGHT_SUITS.mapNotNull { su -> laid.lastOrNull { it.suit == su } }
        Penalty.QUADS, Penalty.TRAIN -> run.toList()
        Penalty.HUNDRED -> laid.takeLast(1)
        else -> super.table(viewer)
    }
    override fun piles(viewer: Int) = if (deal == Penalty.DOMINO) table(viewer).groupBy { it.suit }.values.map { CardPile(it) } else super.piles(viewer)
    override fun status(viewer: Int): Msg {
        val name = Msg("term_${deal.term}")
        return Msg("contractDealStatus", SeatRef(turn), if (deal == Penalty.HUNDRED) Msg("bonusScored", name, count) else if (kind == PenaltyKind.LORUM && pot > 0) Msg("nameAndPot", name, pot) else name, s.dealNumber, length)
    }
    override fun trickNote(x: Int): Msg? = if (!tricky) Msg("cardCount", hands[x].size) else if (deal == Penalty.TRICKS) Msg("tricksNote", tricks[x]) else Msg("penaltyNote", got[x])

    // ---- AI ----

    override fun appetite(seat: Int) = if (tricksPlayed >= 4 && tricks[seat] == tricksPlayed) 1.0 else -1.0
    override fun gain(c: Card) = units(c) * when (deal) { Penalty.HEART_KING -> 10.0; Penalty.QUEENS, Penalty.JACKS -> 4.0; else -> 1.5 }
    override val trickBase get() = if (deal == Penalty.TRICKS) 3.0 else 0.1
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.singleOrNull() ?: return -1.0
        val h = hands[seat]
        return when (deal) {
            Penalty.HUNDRED -> { val to = count + schafkopfPips(c); (if (count <= 25 && to > 25) -8.0 else if (count <= 50 && to > 50) -16.0 else if (to > 100) -40.0 else 0.0) + schafkopfPips(c) * 0.3 }
            Penalty.DOMINO -> h.count { it.suit == c.suit && (if (c.rank > 11) it.rank > c.rank else if (c.rank < 11) it.rank < c.rank else true) }.toDouble()
            Penalty.LAYOUT, Penalty.QUADS -> generateSequence(c.rank) { after(it) }.drop(1).take(4).takeWhile { r -> h.any { it.suit == c.suit && it.rank == r } }.count() + (if (deal == Penalty.LAYOUT && laid.isEmpty()) h.count { it.rank == c.rank } * 0.8 else 0.0)
            Penalty.TRAIN -> 1.0 + (if (h.any { it.rank == after(c.rank) }) 0.5 else 0.0) + h.count { it.rank == c.rank } * 0.2
            else -> super.value(seat, opt, rng)
        }
    }
}

private val NIGHT_SUITS = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")
private fun nightRounds(default: Int, vararg options: Int): HouseRuleSpec =
    GameRules.pick("roundsPerMatch", default, options.toList(), "Times Through the List", "How often the whole list of Deals is played.")

internal val penaltyNightGames: Map<String, GameSpec> = mapOf(
    "kein-stich" to GameSpec(houseRules = listOf(nightRounds(1, 1, 2, 3),
        GameRules.flag("marchBonus", true, "March", "Winning every trick of a Deal earns 50 and costs the others 30 each."))) { PenaltyNight(it, PenaltyKind.KEIN_STICH) },
    "rosbiratschka" to GameSpec(deck = { _, n -> if (n >= 5) com.cardgames.core.deck.DeckSystemIds.STRIPPED_36 else com.cardgames.core.deck.DeckSystemIds.STRIPPED_32 }, houseRules = listOf(nightRounds(1, 1, 2, 3))) { PenaltyNight(it, PenaltyKind.ROSBIRATSCHKA) },
    "lorum" to GameSpec(houseRules = listOf(GameRules.pick("dealsPerMatch", 28, listOf(7, 14, 28), "Deals per Match", "Number of Deals in a Match."))) { PenaltyNight(it, PenaltyKind.LORUM) }
)
