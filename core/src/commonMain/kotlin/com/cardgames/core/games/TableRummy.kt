package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.model.HouseRuleSpec
import kotlin.random.Random

enum class TableRummyKind { FIVE_HUNDRED, SCALA, ARLINGTON }

/**
 * Rummies with melds on the table that anybody may add to: 500 Rum (dig into the discards, cards score where they
 * lie), Scala 40 (forty points to open, Jokers can be redeemed) and Arlington (no discard pile, seven hands).
 */
class TableRummyGame(s: GameSetup, private val kind: TableRummyKind) : RummyBase(s) {
    private class Down(var meld: MeldRules.Meld, val owner: Int)
    private val scala = kind == TableRummyKind.SCALA
    private val five = kind == TableRummyKind.FIVE_HUNDRED
    private val arlington = kind == TableRummyKind.ARLINGTON
    private val melds = MeldRules(distinctSuits = scala, maxSet = if (scala || five) 4 else 8, aceLow = true, maxWild = if (scala) 1 else 2, wild = { it.suit == "JOKER" || arlington && it.rank == 2 })
    private val table = mutableListOf<Down>()
    private val opened = BooleanArray(n)
    private val openedThisTurn = BooleanArray(n)
    /** 500 Rum: what each Seat has laid on the table. */
    private val laid = List(n) { mutableListOf<Pair<Card, Int>>() }
    /** The card a dig into the pile was made for. */
    private var must: Card? = null
    private val goal = rule("matchTarget", 0)

    override fun inPlay(seat: Int) = seat !in s.sittingOut && !(scala && goal > 0 && s.scores[seat] >= goal)

    init {
        // Arlington: the two packs share a single Joker.
        if (arlington) stock.filter { it.suit == "JOKER" }.drop(1).let { stock -= it.toSet() }
        dealFrom(stock, if (five) (if (n == 2) 13 else 7) else 13)
        if (!arlington) discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer)
    }
    override val recycle get() = scala

    private fun isWild(c: Card) = melds.wild(c)
    /** Points of a card, an Ace counting one under a Two. */
    private fun worth(c: Card, m: MeldRules.Meld? = null): Int {
        if (isWild(c)) return m?.let { standsFor(it, c) }?.let { rankWorth(it, it == 1) } ?: 25
        return rankWorth(c.rank, m != null && c.rank == 14 && m.run && m.cards.indexOf(c) == 0)
    }
    private fun rankWorth(r: Int, lowAce: Boolean) = if (r == 14 || r == 1) (if (lowAce) 1 else if (five) 15 else 11) else minOf(r, 10)
    private fun standsFor(m: MeldRules.Meld, c: Card): Int? {
        val real = m.cards.filter { !isWild(it) }
        if (!m.run) return real.first().rank
        val anchor = m.cards.indexOfFirst { !isWild(it) }
        val rank = m.cards[anchor].rank.let { if (it == 14 && m.cards.size > anchor + 1) 1 else it }
        return rank + m.cards.indexOf(c) - anchor
    }
    private fun value(m: MeldRules.Meld) = m.cards.sumOf { worth(it, m) }

    private fun plan(x: Int): List<List<Card>> = melds.arrange(hands[x], 2500) { worth(it) }.first
    private fun opening(x: Int): List<List<Card>>? = plan(x).takeIf { p -> p.isNotEmpty() && p.sumOf { value(melds.meld(it)!!) } >= rule("openingMeldPoints", 40) }

    private fun grow(d: Down, c: Card): MeldRules.Meld? = if (d.meld.run) melds.asRun(d.meld.cards + c, if (scala) 1 else 2) else melds.asSet(d.meld.cards + c, if (scala) 1 else 2)
    /** The stand-in in [d] that [c] may replace. */
    private fun swap(d: Down, c: Card): Card? = if (isWild(c)) null else d.meld.cards.firstOrNull { w -> isWild(w) && (d.meld.cards - w + c).let { cs -> if (d.meld.run) c.suit == d.meld.cards.first { !isWild(it) }.suit && standsFor(d.meld, w).let { r -> r == c.rank || r == 1 && c.rank == 14 } else melds.asSet(cs) != null && cs.count { it.rank == c.rank } == cs.size - cs.count { isWild(it) } } }

    /** A dig is allowed when the lowest card taken can go into a meld at once. */
    private fun digs(x: Int): List<Int> = if (!five) emptyList() else discard.indices.filter { i ->
        if (i < discard.size - 1 && !rule("deepDiscardPick", true)) return@filter false
        val c = discard[i]
        i == discard.size - 1 && discard.size - i == 1 || table.any { grow(it, c) != null } || melds.meldsWith(c, hands[x] + discard.drop(i), emptyList()).isNotEmpty()
    }

    override fun selectable(seat: Int): Set<Int> = when {
        !drawn -> emptySet()
        due(seat).isNotEmpty() -> super.selectable(seat)
        // Nothing is thrown away in Arlington, so without a meld only cards that go on the table's melds can be picked.
        arlington && plan(seat).none { leaves(seat, it.size) } -> super.selectable(seat)
        else -> hands[seat].mapTo(HashSet()) { it.id }
    }
    /** What [x] can do with the card it dug for, which comes before anything else. */
    private fun due(x: Int): List<Opt> = must?.let { c ->
        melds.meldsWith(c, hands[x], emptyList()).distinctBy { m -> m.map { it.id }.toSet() }.map { m -> Opt("MELD", Msg("layMeld", m), m) } +
            table.withIndex().filter { (_, d) -> grow(d, c) != null }.map { (i, d) -> Opt("ADD:$i:${c.id}", Msg("addToMeld", d.meld.cards), listOf(c)) }
    }.orEmpty()
    /** Someone has to be left with a card to throw, except where going out by melding is allowed. */
    private fun leaves(x: Int, k: Int) = !scala || hands[x].size - k >= 1

    override fun options(seat: Int): List<Opt> = buildList {
        val h = hands[seat]
        if (!drawn) {
            if (stock.isNotEmpty() || recycle) add(Opt("STOCK", Msg("drawStock"), strong = true)) else add(Opt("END", Msg("endDeal"), strong = true))
            if (five) for (i in digs(seat)) add(Opt("DIG:$i", Msg("digFor", discard[i], discard.size - i)))
            // In Scala 40 the discard is only for Players who have opened or open with it.
            if (scala && discard.isNotEmpty() && (opened[seat] || opensWith(seat, discard.last()))) add(Opt("TAKE", Msg("takeCard", discard.last())))
            return@buildList
        }
        addAll(due(seat))
        if (isNotEmpty()) return@buildList
        if (scala && !opened[seat]) opening(seat)?.let { if (it.sumOf { m -> m.size } < h.size) add(Opt("OPEN", Msg("openWith", it.flatten()), strong = true)) }
        else {
            for (m in plan(seat)) if (leaves(seat, m.size)) add(Opt("MELD", Msg("layMeld", m), m))
            for (c in h) table.forEachIndexed { i, d ->
                if (leaves(seat, 1) && (!arlington || opened[seat]) && grow(d, c) != null) add(Opt("ADD:$i:${c.id}", Msg("addToMeld", d.meld.cards), listOf(c), button = false))
                if ((scala || arlington && opened[seat]) && swap(d, c) != null) add(Opt("SWAP:$i:${c.id}", Msg("swapJoker", c), listOf(c)))
            }
        }
        if (arlington) add(Opt("PASS", Msg("endTurn"), strong = none { it.strong })) else for (c in h) add(discardOpt(c))
    }
    private fun opensWith(x: Int, c: Card): Boolean {
        val p = melds.arrange(hands[x] + c, 1500) { worth(it) }.first
        return p.any { c in it } && p.sumOf { value(melds.meld(it)!!) } >= rule("openingMeldPoints", 40)
    }

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = emptySet()
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        val base = super.match(seat, cards)
        if (!drawn || !hands[seat].containsAll(cards) || scala && !opened[seat] || must != null && must !in cards || base.any { it.id == "MELD" }) return base
        return if (melds.meld(cards) != null && leaves(seat, cards.size)) base + Opt("MELD", Msg("layMeld", cards), cards, button = false) else base
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "END" -> return settle(-1)
            "STOCK" -> {
                val c = draw() ?: return settle(-1)
                hands[seat] += c
                drawn = true
                log("drawsFromStock", SeatRef(seat))
            }
            "TAKE" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; drawn = true; log("takesDiscard", SeatRef(seat), c) }
            "DIG" -> {
                val i = p[1].toInt()
                val got = discard.drop(i)
                repeat(got.size) { discard.removeAt(discard.size - 1) }
                hands[seat] += got
                // Only a dig below the top card has to be used at once.
                must = got[0].takeIf { got.size > 1 }
                drawn = true
                log(if (got.size == 1) "takesDiscard" else "digsFor", SeatRef(seat), if (got.size == 1) got[0] else got)
            }
            "OPEN" -> { opening(seat)!!.forEach { lay(seat, it) }; opened[seat] = true; openedThisTurn[seat] = true }
            "MELD" -> { lay(seat, opt.cards); if (!opened[seat]) openedThisTurn[seat] = true; opened[seat] = true }
            "ADD" -> {
                val d = table[p[1].toInt()]
                take(seat, opt.cards)
                d.meld = grow(d, opt.cards[0])!!
                laid[seat] += opt.cards[0] to worth(opt.cards[0], d.meld)
                if (must == opt.cards[0]) must = null
                log("addsTo", SeatRef(seat), opt.cards[0])
            }
            "SWAP" -> {
                val d = table[p[1].toInt()]
                val w = swap(d, opt.cards[0])!!
                take(seat, opt.cards)
                d.meld = MeldRules.Meld(d.meld.run, d.meld.cards.map { if (it == w) opt.cards[0] else it })
                hands[seat] += w
                log("redeemsJoker", SeatRef(seat), opt.cards[0])
            }
            else -> {
                if (p[0] == "TOSS") toss(seat, opt.cards[0])
                if (hands[seat].isEmpty()) return settle(seat)
                openedThisTurn[seat] = false
                must = null
                drawn = false
                if (++turnsTaken > n * 70) return settle(-1)
                turn = nextSeat(seat)
                return
            }
        }
        if (hands[seat].isEmpty()) settle(seat)
    }

    private fun lay(x: Int, cards: List<Card>) {
        val m = melds.meld(cards)!!
        take(x, cards)
        table += Down(m, x)
        for (c in cards) laid[x] += c to worth(c, m)
        if (must in cards) must = null
        log("melds", SeatRef(x), cards)
    }

    private fun settle(w: Int) {
        over = true
        val low = if (w >= 0) w else liveSeats.minBy { x -> hands[x].sumOf { worth(it) } }
        if (w >= 0) log("goesOut", SeatRef(w)) else log("deadHand")
        when (kind) {
            TableRummyKind.FIVE_HUNDRED -> for (x in 0 until n) points[x] = laid[x].sumOf { it.second } - hands[x].sumOf { worth(it) }
            TableRummyKind.SCALA -> {
                // Opening and going out in the same turn doubles what everybody else is left with.
                val twice = if (w >= 0 && openedThisTurn[w]) { log("closesInHand", SeatRef(w)); 2 } else 1
                for (x in liveSeats) if (x != low) points[x] = hands[x].sumOf { worth(it) } * twice
                if (goal > 0) {
                    val still = liveSeats.filter { s.scores[it] + points[it] < goal }
                    for (x in liveSeats - still.toSet()) log("isOut", SeatRef(x))
                    if (still.size <= 1) champion = still.firstOrNull() ?: low
                }
            }
            TableRummyKind.ARLINGTON -> {
                for (x in 0 until n) points[x] = laid[x].sumOf { it.second } - hands[x].sumOf { worth(it) }
                if (w >= 0) { val b = if (s.dealNumber <= 3) 100 else (s.dealNumber - 2) * 100; points[w] += b; log("goingOutBonus", SeatRef(w), b) }
                if (s.dealNumber >= rule("dealsPerMatch", 7)) crownBest()
            }
        }
    }

    override val lowerWins get() = scala
    override val target: Int? get() = if (five) goal.takeIf { it > 0 } else null
    override fun table(viewer: Int) = if (five) discard.takeLast(12) else discard.takeLast(1)
    override fun status(viewer: Int) = must?.takeIf { due(turn).isNotEmpty() }?.let { Msg("forcedToTake", SeatRef(turn), it) }
        ?: Msg("handTotalStatus", SeatRef(turn), hands[viewer].sumOf { worth(it) })
    override fun rows(viewer: Int) = table.map { SeatRow(it.owner, it.meld.cards) } + (0 until n).map { SeatRow(it, emptyList(), if (inPlay(it)) Msg("cardCount", hands[it].size) else Msg("outNote")) }
    override fun reveal(seat: Int) = hands[seat] to Msg("deadwoodNote", hands[seat].sumOf { worth(it) })
    override fun layOut(cards: List<Card>) = melds.layOut(cards) { worth(it) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "OPEN" -> 200.0
        "MELD" -> 100.0 + opt.cards.sumOf { worth(it) } - opt.cards.count { isWild(it) } * 5
        "SWAP" -> 95.0
        "ADD" -> 80.0 + worth(opt.cards[0])
        "TAKE" -> if (!opened[seat] || table.any { grow(it, discard.last()) != null } || melds.meldsWith(discard.last(), hands[seat] + discard.last(), emptyList()).isNotEmpty()) 6.0 else -3.0
        "DIG" -> { val got = discard.drop(opt.id.substringAfter(':').toInt()); val gain = melds.arrange(hands[seat] + got, 900) { worth(it) }.first.flatten().sumOf { worth(it) } - plan(seat).flatten().sumOf { worth(it) }; gain * 0.3 - got.size * 1.1 }
        "TOSS" -> opt.cards[0].let { c -> 20.0 + worth(c) * 0.25 - melds.fit(c, hands[seat]) - (if (isWild(c)) 60 else 0) - (if (table.any { grow(it, c) != null }) 5 else 0) }
        else -> 0.0
    }
}

/** Tonk: five cards, spreads that anybody may hit, and dropping with what you hope is the lowest hand. */
class TonkGame(s: GameSetup) : RummyBase(s) {
    private class Spread(var meld: MeldRules.Meld, val owner: Int)
    private val melds = MeldRules(distinctSuits = true, aceHigh = false, wild = { false })
    private val spreads = mutableListOf<Spread>()
    /** Turns a Seat still has to wait before dropping, after being hit. */
    private val wait = IntArray(n)

    init {
        dealFrom(stock, rule("initialHandSize", 5))
        discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer)
        // Forty-nine or fifty dealt is a tonk at once and pays double.
        val tonks = (0 until n).filter { load(it) in rule("tonkAutoWin", 49)..50 }
        if (tonks.isNotEmpty()) { if (tonks.size == 1) { log("dealtTonk", SeatRef(tonks[0]), load(tonks[0])); pay(tonks[0], 2) } else { log("deadHand"); over = true } }
    }
    override val recycle get() = false
    private fun load(x: Int) = hands[x].sumOf { pips(it) }

    override fun selectable(seat: Int) = if (drawn) hands[seat].mapTo(HashSet()) { it.id } else emptySet()
    override fun options(seat: Int): List<Opt> = buildList {
        if (!drawn) {
            add(Opt("STOCK", Msg("drawStock"), strong = true))
            if (discard.isNotEmpty()) add(Opt("TAKE", Msg("takeCard", discard.last())))
            if (wait[seat] == 0) add(Opt("DROP", Msg("dropWith", load(seat))))
            return@buildList
        }
        for (m in melds.arrange(hands[seat], 600, ::pips).first) add(Opt("SPREAD", Msg("layMeld", m), m))
        for (c in hands[seat]) spreads.forEachIndexed { i, x -> if (melds.extend(x.meld, c) != null) add(Opt("HIT:$i:${c.id}", Msg("hitSpread", x.meld.cards), listOf(c))) }
        hands[seat].forEach { add(discardOpt(it)) }
    }
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = emptySet()
    override fun match(seat: Int, cards: List<Card>): List<Opt> = super.match(seat, cards).ifEmpty { if (drawn && cards.size >= 3 && hands[seat].containsAll(cards) && melds.meld(cards) != null) listOf(Opt("SPREAD", Msg("layMeld", cards), cards)) else emptyList() }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "DROP" -> {
                val low = hands.minOf { h -> h.sumOf { pips(it) } }
                log("dropsHand", SeatRef(seat), load(seat))
                // The one who dropped has to be lowest alone; otherwise they pay the winner double.
                val rivals = (0 until n).filter { it != seat && load(it) <= load(seat) }
                if (rivals.isEmpty()) return pay(seat, 1)
                val w = rivals.minBy { load(it) }
                pay(w, 1)
                points[seat] -= 1
                points[w] += 1
                log("caughtDropping", SeatRef(seat), SeatRef(w), low)
                return
            }
            "STOCK" -> {
                val c = draw() ?: return pay((0 until n).minBy { load(it) }, 1)
                hands[seat] += c
                drawn = true
                log("drawsFromStock", SeatRef(seat))
            }
            "TAKE" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; drawn = true; log("takesDiscard", SeatRef(seat), c) }
            "SPREAD" -> { take(seat, opt.cards); spreads += Spread(melds.meld(opt.cards)!!, seat); log("melds", SeatRef(seat), opt.cards); if (hands[seat].isEmpty()) return tonk(seat) }
            "HIT" -> {
                val x = spreads[opt.id.split(":")[1].toInt()]
                take(seat, opt.cards)
                x.meld = melds.extend(x.meld, opt.cards[0])!!
                if (x.owner != seat && rule("hitBlocksDrop", true)) wait[x.owner]++
                log("addsTo", SeatRef(seat), opt.cards[0])
                if (hands[seat].isEmpty()) return tonk(seat)
            }
            else -> {
                toss(seat, opt.cards[0])
                if (hands[seat].isEmpty()) { log("goesOut", SeatRef(seat)); return pay(seat, 1) }
                drawn = false
                if (wait[seat] > 0) wait[seat]--
                if (stock.isEmpty()) { log("stockOut"); return pay((0 until n).minBy { load(it) }, 1) }
                turn = nextSeat(seat)
            }
        }
    }
    /** Every card gone without a discard. */
    private fun tonk(x: Int) { log("tonk", SeatRef(x)); pay(x, 2) }
    private fun pay(w: Int, k: Int) { for (x in 0 until n) if (x != w) { points[x] -= k; points[w] += k }; log("winsHandFor", listOf(SeatRef(w)), k); over = true }

    override fun status(viewer: Int) = Msg("handTotalStatus", SeatRef(turn), load(viewer))
    override fun rows(viewer: Int) = spreads.map { SeatRow(it.owner, it.meld.cards) } + (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int) = hands[seat] to Msg("deadwoodNote", load(seat))
    override fun layOut(cards: List<Card>) = melds.layOut(cards, ::pips)
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "DROP" -> { val limit = 6.0 + (0 until n).filter { it != seat }.minOf { hands[it].size } * 1.6; limit - load(seat) }
        "SPREAD", "HIT" -> 80.0
        "TAKE" -> { val c = discard.last(); if (melds.meldsWith(c, hands[seat] + c, emptyList()).isNotEmpty() || spreads.any { melds.extend(it.meld, c) != null }) 5.0 else if (pips(c) <= 2) 0.6 else -1.0 }
        "TOSS" -> pips(opt.cards[0]) * 0.8 - melds.fit(opt.cards[0], hands[seat]) * 0.7 + 10
        else -> 0.0
    }
}

/**
 * Conquian: the turned card never goes into a hand. It is melded with cards from the hand or passed on, a card
 * that fits the opponent's melds can be forced on them, and eleven cards on the table win.
 */
class ConquianGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val melds = MeldRules(distinctSuits = true, aceHigh = false, maxRun = 10, wild = { false })
    private val table = List(2) { mutableListOf<MeldRules.Meld>() }
    private var up: Card? = null
    private val dead = mutableListOf<Card>()
    /** Turned from the stock (both may have it) or thrown by the opponent. */
    private var second = false
    private var tossing = false
    private var forced = false

    init { dealFrom(stock, 10); turn = nextSeat(dealer); turnUp() }

    override fun layOut(cards: List<Card>) = melds.layOut(cards, null)

    private fun turnUp() {
        if (stock.isEmpty()) { log("deadHand"); over = true; return }
        up = stock.removeAt(stock.size - 1)
        second = false
        log("turnsUpCard", up!!)
    }

    private fun uses(x: Int, c: Card): List<Pair<Int, List<Card>>> = melds.meldsWith(c, hands[x] + c, emptyList()).map { -1 to (it - c) } +
        table[x].flatMapIndexed { i, m -> if (melds.extend(m, c) != null) listOf(i to emptyList<Card>()) else emptyList() }

    override fun selectable(seat: Int) = if (tossing) hands[seat].mapTo(HashSet()) { it.id } else super.selectable(seat)
    override fun options(seat: Int): List<Opt> = buildList {
        if (tossing) {
            hands[seat].forEach { add(Opt("TOSS:${it.id}", Msg("discardCard", it), listOf(it), button = false)) }
            // Cards may also be laid from the hand while it is your turn to throw.
            for (m in melds.arrange(hands[seat], 600) { 1 }.first) if (m.size < hands[seat].size) add(Opt("LAY", Msg("layMeld", m), m))
            for (c in hands[seat]) table[seat].forEachIndexed { i, m -> if (hands[seat].size > 1 && melds.extend(m, c) != null) add(Opt("ADD:$i:${c.id}", Msg("addToMeld", m.cards), listOf(c))) }
            return@buildList
        }
        val c = up!!
        for ((i, with) in uses(seat, c)) add(if (i >= 0) Opt("USE:$i", Msg("addUpcard", c, table[seat][i].cards)) else Opt("MELD:" + with.joinToString("-") { "${it.id}" }, Msg("meldUpcard", (with + c).sortedBy { low(it) }), with, button = true))
        if (!forced || isEmpty()) add(Opt("PASS", Msg("passCard2", c), strong = true))
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "PASS" -> {
                log("passes", SeatRef(seat))
                forced = false
                if (!second) {
                    // The other Player may use the card; if they do not either, they turn the next one.
                    second = true
                    turn = 1 - seat
                } else { dead += up!!; turnUp() }
            }
            "USE", "MELD" -> {
                val c = up!!
                if (opt.id.startsWith("USE")) { val i = opt.id.substringAfter(':').toInt(); table[seat][i] = melds.extend(table[seat][i], c)!! } else { take(seat, opt.cards); table[seat] += melds.meld(opt.cards + c)!! }
                log("meldsUpcard", SeatRef(seat), c)
                up = null
                forced = false
                if (done(seat)) return
                tossing = true
            }
            "LAY" -> { take(seat, opt.cards); table[seat] += melds.meld(opt.cards)!!; log("melds", SeatRef(seat), opt.cards); done(seat) }
            "ADD" -> { val i = opt.id.split(":")[1].toInt(); take(seat, opt.cards); table[seat][i] = melds.extend(table[seat][i], opt.cards[0])!!; log("addsTo", SeatRef(seat), opt.cards[0]); done(seat) }
            else -> {
                val c = opt.cards[0]
                take(seat, listOf(c))
                log("discards", SeatRef(seat), c)
                tossing = false
                up = c
                second = true
                turn = 1 - seat
                // A card that fits the opponent's melds has to be taken.
                forced = rule("forcedMeldOnDiscard", true) && table[turn].any { melds.extend(it, c) != null }
                if (forced) log("forcedToTake", SeatRef(turn), c)
            }
        }
    }

    private fun laid(x: Int) = table[x].sumOf { it.cards.size }
    private fun done(x: Int): Boolean {
        if (laid(x) < 11) return false
        // A tied Deal before this one doubles the stake.
        points[x] = 1 + (s.carry.toIntOrNull() ?: 0)
        log("melds11", SeatRef(x))
        over = true
        return true
    }
    override fun carryOut() = if (points.all { it == 0 }) "${(s.carry.toIntOrNull() ?: 0) + 1}" else "0"
    override val unit get() = "wins"
    override fun table(viewer: Int) = listOfNotNull(up)
    override fun status(viewer: Int) = up?.let { Msg("upcardStatus", SeatRef(turn), it) } ?: Msg("tossStatus", SeatRef(turn))
    override fun rows(viewer: Int) = (0..1).flatMap { x -> table[x].map { SeatRow(x, it.cards) } + SeatRow(x, emptyList(), Msg("laidNote", laid(x), hands[x].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "USE" -> 6.0
        "MELD" -> 5.0 + opt.cards.size - (hands[seat] - opt.cards.toSet()).let { r -> if (laid(seat) + opt.cards.size + 1 == 10 && r.isEmpty()) 9 else 0 }
        "LAY", "ADD" -> if (laid(seat) + opt.cards.size >= 11) 100.0 else 25.0
        "TOSS" -> 10.0 - melds.fit(opt.cards[0], hands[seat]) + (if (rule("forcedMeldOnDiscard", true) && table[1 - seat].any { melds.extend(it, opt.cards[0]) != null }) (if (laid(1 - seat) == 9) 3.0 else -4.0) else 0.0)
        else -> 0.0
    }
}

private val openKeys = setOf("initialHandSize", "jokersWild", "deucesWild", "deckCopies", "layoffsEnabled", "openingMeldPoints", "noDiscardPile", "tonkAutoWin")
private fun open(kind: TableRummyKind, packs: (Int) -> Int, vararg rules: HouseRuleSpec) = GameSpec(packs = { _, n -> packs(n) }, drops = openKeys, houseRules = rules.toList()) { TableRummyGame(it, kind) }

internal val tableRummyGames: Map<String, GameSpec> = mapOf(
    "classic-rummy-500" to open(TableRummyKind.FIVE_HUNDRED, { if (it > 4) 2 else 1 }, GameRules.flag("deepDiscardPick", true, "Dig Into The Discards", "Take any discard with everything above it, if the lowest card taken is melded at once."), GameRules.target(500, 250, 500, 1000)),
    "scala-40" to open(TableRummyKind.SCALA, { if (it > 5) 3 else 2 }, GameRules.pick("openingMeldPoints", 40, listOf(30, 40, 50), "Opening Points", "Points the first melds of a Player have to add up to."), GameRules.pick("matchTarget", 101, listOf(101, 151, 201), "Knockout Score", "A Player who goes over this is out; the last one left wins.")),
    "arlington-rummy" to open(TableRummyKind.ARLINGTON, { 2 }, GameRules.pick("dealsPerMatch", 7, listOf(3, 5, 7), "Deals Per Match", "How many Deals decide the Match.")),
    "tonk" to GameSpec(drops = openKeys, houseRules = listOf(GameRules.pick("initialHandSize", 5, listOf(5, 7), "Cards Dealt", "Cards each Player starts with."), GameRules.flag("hitBlocksDrop", true, "Hits Delay A Drop", "Whoever has a spread hit must wait a turn before dropping."), GameRules.target(0, 0, 10, 20, 50))) { TonkGame(it) },
    "conquian" to GameSpec(drops = openKeys, houseRules = listOf(GameRules.flag("forcedMeldOnDiscard", true, "Forcing", "A discard that fits the opponent's melds has to be taken by them."), GameRules.target(3, 1, 3, 5, 10))) { ConquianGame(it) }
)
