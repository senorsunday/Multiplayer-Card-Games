package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

enum class OpenKind { SEVEN_BRIDGE, HOOLA, TONG_ITS }

/**
 * Rummies with open melds and claims on the discard: Seven Bridge (sevens stand alone, chi and pon), Hoola (sevens, "thank
 * you" and "stop") and Tong-its (draw fights, hidden fours and burnt hands).
 */
class OpenRummyGame(s: GameSetup, private val kind: OpenKind) : RummyBase(s) {
    private val tong = kind == OpenKind.TONG_ITS
    private val melds = MeldRules(distinctSuits = true, aceHigh = kind == OpenKind.HOOLA, wild = { false })
    private class Down(val owner: Int, var meld: MeldRules.Meld, val hidden: Boolean = false)
    private val table = mutableListOf<Down>()
    private val opened = BooleanArray(n)
    private val openedNow = BooleanArray(n)
    private var mover = 0
    private val claimers = mutableListOf<Int>()
    /** Card just claimed, which has to be melded before anything else. */
    private var must: Card? = null
    /** Tong-its: Seats whose melds were laid off on since their last turn, who may not call a draw. */
    private val blocked = BooleanArray(n)
    private var caller = -1
    private val fighters = mutableListOf<Int>()
    private val challenged = mutableListOf<Int>()
    private var pot = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 } ?: listOf(0, -1, 0)

    init {
        dealFrom(stock, if (tong) 12 else 7)
        mover = if (tong) dealer else nextSeat(dealer)
        turn = mover
        if (tong) { hands[dealer] += stock.removeAt(stock.size - 1); drawn = true }
        else discard += stock.removeAt(stock.size - 1)
        if (kind == OpenKind.HOOLA && rule("fourSevensInstantWin", true)) (0 until n).firstOrNull { x -> hands[x].count { it.rank == 7 } == 4 }?.let { log("fourSevens", SeatRef(it)); finish(it, 2) }
    }

    override val recycle get() = !tong
    private fun seven(cards: List<Card>) = !tong && cards.size == 1 && cards[0].rank == 7
    private fun legal(cards: List<Card>): MeldRules.Meld? = melds.meld(cards) ?: if (seven(cards)) MeldRules.Meld(true, cards) else if (!tong && cards.size == 2 && cards.any { it.rank == 7 } && cards[0].suit == cards[1].suit && kotlin.math.abs(cards[0].rank - cards[1].rank) == 1) MeldRules.Meld(true, cards.sortedBy { it.rank }) else null
    private fun grow(m: MeldRules.Meld, c: Card): MeldRules.Meld? = melds.extend(m, c) ?: if (m.run || m.cards.size == 1) legal(m.cards + c)?.takeIf { it.run } else null

    /** The hand laid out as cheaply as possible, sevens standing alone where the game lets them. */
    private fun plan(cards: List<Card>): List<List<Card>> {
        val (m, rest) = melds.arrange(cards, 2500, ::pips)
        return m + if (tong) emptyList() else rest.filter { it.rank == 7 }.map { listOf(it) }
    }

    private fun canClaim(x: Int, c: Card): Boolean {
        val pool = hands[x]
        if (!tong && c.rank == 7 && kind == OpenKind.HOOLA) return true
        val with = melds.meldsWith(c, pool + c, emptyList())
        if (kind != OpenKind.SEVEN_BRIDGE) return with.isNotEmpty() || opened[x] && table.any { grow(it.meld, c) != null }
        // Pon from anyone, chi only from the Player on the right.
        return with.any { m -> m.map { it.rank }.distinct().size == 1 || nextSeat(mover) == x }
    }

    override fun selectable(seat: Int) = when {
        !drawn || caller >= 0 -> emptySet()
        // A card taken from the discards is melded or laid off first, with whatever goes with it.
        must != null -> super.selectable(seat)
        else -> hands[seat].map { it.id }.toSet()
    }
    override fun options(seat: Int): List<Opt> = buildList {
        if (caller >= 0) { add(Opt("FOLD", Msg("fold"))); if (opened[seat]) add(Opt("FIGHT", Msg("fight"), strong = true)); return@buildList }
        if (claimers.isNotEmpty()) { add(Opt("CLAIM", Msg("claimCard", discard.last()), strong = true)); add(Opt("NO", Msg("pass"))); return@buildList }
        if (!drawn) {
            add(Opt("STOCK", Msg("drawStock"), strong = true))
            if (discard.isNotEmpty() && canClaim(seat, discard.last())) add(Opt("TAKE", Msg("takeCard", discard.last())))
            if (kind == OpenKind.HOOLA && turnsTaken >= n) add(Opt("STOP", Msg("callStop")))
            if (tong && opened[seat] && !blocked[seat] && turnsTaken >= n) add(Opt("DRAWFIGHT", Msg("callDraw")))
            return@buildList
        }
        val claimed = must
        if (claimed != null) {
            melds.meldsWith(claimed, hands[seat], emptyList()).forEach { add(Opt("MELD", Msg("layMeld", it), it)) }
            if (!tong && claimed.rank == 7) add(Opt("MELD", Msg("layMeld", listOf(claimed)), listOf(claimed)))
            if (opened[seat]) table.forEachIndexed { i, d -> if (!d.hidden && grow(d.meld, claimed) != null) add(Opt("ADD:${claimed.id}:$i", Msg("addToMeld", d.meld.cards), listOf(claimed))) }
            return@buildList
        }
        for (m in plan(hands[seat])) if (tong || m.size < hands[seat].size || kind == OpenKind.HOOLA) add(Opt("MELD", Msg("layMeld", m), m))
        if (tong) for (g in hands[seat].groupBy { it.rank }.values) if (g.size == 4) add(Opt("SECRET:${g[0].rank}", Msg("secretFour", g)))
        // Laying off comes after your own first meld, except on a seven where it is always open.
        if (opened[seat] || tong) for (c in hands[seat]) table.forEachIndexed { i, d -> if (!d.hidden && grow(d.meld, c) != null && !(kind == OpenKind.SEVEN_BRIDGE && hands[seat].size == 1)) add(Opt("ADD:${c.id}:$i", Msg("addToMeld", d.meld.cards), listOf(c), button = false)) }
        hands[seat].forEach { add(discardOpt(it)) }
    }

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = emptySet()
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        val base = super.match(seat, cards)
        if (!drawn || must != null || caller >= 0 || legal(cards) == null || !hands[seat].containsAll(cards) || base.any { it.id == "MELD" }) return base
        if (kind == OpenKind.SEVEN_BRIDGE && cards.size == hands[seat].size) return base
        return base + Opt("MELD", Msg("layMeld", cards), cards, button = false)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "STOCK" -> {
                val c = draw() ?: return showdown(-1)
                hands[seat] += c
                drawn = true
                log("drawsFromStock", SeatRef(seat))
            }
            "TAKE", "CLAIM" -> {
                val c = discard.removeAt(discard.size - 1)
                hands[seat] += c
                must = c
                claimers.clear()
                mover = seat
                turn = seat
                drawn = true
                log("takesDiscard", SeatRef(seat), c)
            }
            "NO" -> { claimers.removeAt(0); turn = claimers.firstOrNull() ?: nextSeat(mover).also { mover = it } }
            "STOP" -> { log("callsStop", SeatRef(seat)); showdown(seat) }
            "DRAWFIGHT" -> { caller = seat; log("callsDraw", SeatRef(seat)); fighters += seat; challenged += (1 until n).map { (seat + it) % n }; turn = challenged[0] }
            "FIGHT", "FOLD" -> {
                challenged.removeAt(0)
                log(if (opt.id == "FIGHT") "fights" else "folds", SeatRef(seat))
                if (opt.id == "FIGHT") fighters += seat
                if (challenged.isNotEmpty()) turn = challenged[0] else showdown(caller)
            }
            "MELD", "SECRET" -> {
                val cards = if (opt.id.startsWith("SECRET")) hands[seat].filter { it.rank == opt.id.substringAfter(':').toInt() } else opt.cards
                take(seat, cards)
                table += Down(seat, legal(cards)!!, hidden = opt.id.startsWith("SECRET"))
                if (!opened[seat]) openedNow[seat] = true
                opened[seat] = true
                must = null
                if (opt.id.startsWith("SECRET")) log("laysHidden", SeatRef(seat)) else log("melds", SeatRef(seat), cards)
                if (hands[seat].isEmpty()) goOut(seat)
            }
            "ADD" -> {
                val d = table[opt.id.substringAfterLast(':').toInt()]
                take(seat, opt.cards)
                d.meld = grow(d.meld, opt.cards[0])!!
                must = null
                if (d.owner != seat) blocked[d.owner] = true
                log("addsTo", SeatRef(seat), opt.cards[0])
                if (hands[seat].isEmpty()) goOut(seat)
            }
            else -> {
                toss(seat, opt.cards[0])
                if (hands[seat].isEmpty()) return goOut(seat)
                openedNow[seat] = false
                blocked[seat] = false
                drawn = false
                if (++turnsTaken > n * 60) return showdown(-1)
                val next = nextSeat(seat)
                // Claims go round from the discarder; the next Player simply decides on their turn.
                mover = seat
                if (!tong) claimers += (2 until n).map { (seat + it) % n }.filter { canClaim(it, discard.last()) }
                if (claimers.isEmpty()) { mover = next; turn = next } else turn = claimers[0]
            }
        }
    }

    private fun goOut(x: Int) { log(if (tong) "saysTongits" else "goesOut", SeatRef(x)); finish(x, if (openedNow[x] && !tong) 2 else 1) }
    private fun load(x: Int) = hands[x].sumOf { pips(it) }

    /** Hands are compared after a call, or when the stock is out. */
    private fun showdown(by: Int) {
        if (tong) {
            val who = if (by >= 0) fighters else (0 until n).filter { opened[it] }.ifEmpty { (0 until n).toList() }
            val low = who.minOf { load(it) }
            val best = who.filter { load(it) == low }
            // Level hands: a challenger beats the caller, and without a call the last to draw wins.
            val w = if (by >= 0) best.firstOrNull { it != by } ?: by else best.firstOrNull { it == mover } ?: best[0]
            return finish(w, if (by >= 0 && fighters.size > 1) 3 else 0)
        }
        val low = (0 until n).minOf { load(it) }
        if (by >= 0 && (0 until n).any { it != by && load(it) <= load(by) }) {
            // A stop that somebody ties or beats has failed, and pays for everybody.
            val w = (0 until n).filter { it != by && load(it) == low }.minBy { (it - by + n) % n }
            val sum = (0 until n).filter { it != w }.sumOf { load(it) }
            points[w] = sum
            points[by] = -sum
            log("winsHandFor", listOf(SeatRef(w)), sum)
            over = true
        } else finish(if (by >= 0) by else (0 until n).minBy { load(it) }, 1)
    }

    private fun finish(w: Int, times: Int) {
        over = true
        if (tong) {
            // One each for the win, three for tongits or a won fight, then the bonuses.
            val base = if (hands[w].isEmpty() || times == 3) 3 else 1
            val aces = (hands[w] + table.filter { it.owner == w }.flatMap { it.meld.cards }).count { it.rank == 14 }
            val fours = table.count { it.owner == w && it.hidden } + hands[w].groupBy { it.rank }.values.count { it.size == 4 }
            for (x in 0 until n) if (x != w) {
                val pay = base + aces + (if (rule("secretFourOfAKindBonus", true)) fours * 3 else 0) + if (rule("sunogBurnPenalty", true) && !opened[x]) 1 else 0
                points[x] -= pay
                points[w] += pay
            }
            // The jackpot goes to whoever wins twice running.
            val streak = if (pot[1] == w) pot[2] + 1 else 1
            var jack = pot[0] + (if (s.dealNumber == 1) 2 else 1) * n
            for (x in 0 until n) points[x] -= if (s.dealNumber == 1) 2 else 1
            if (streak >= 2) { points[w] += jack; log("winsPot", SeatRef(w), jack); jack = 0 }
            pot = listOf(jack, w, if (jack == 0) 0 else streak)
            log("winsHandFor", listOf(SeatRef(w)), base)
            return
        }
        for (x in 0 until n) if (x != w) {
            val sevens = hands[x].count { it.rank == 7 }
            var by = times
            if (kind == OpenKind.HOOLA && !opened[x]) by *= 2
            if (kind == OpenKind.SEVEN_BRIDGE && rule("sevensDouble", true)) repeat(sevens) { by *= 2 }
            val pay = counted(x, load(x), by)
            points[w] += pay
            if (kind == OpenKind.HOOLA) points[x] -= pay
        }
        log("winsHandFor", listOf(SeatRef(w)), points[w])
    }

    override fun carryOut() = if (tong) pot.joinToString(",") else ""
    override val target: Int? get() = if (kind == OpenKind.SEVEN_BRIDGE) rule("matchTarget", 200) else null
    override fun status(viewer: Int) = must?.let { Msg("forcedToTake", SeatRef(turn), it) }
        ?: if (caller >= 0) Msg("fightStatus", SeatRef(caller), SeatRef(turn)) else Msg("handTotalStatus", SeatRef(turn), load(viewer))
    override fun rows(viewer: Int) = table.map { d -> SeatRow(d.owner, if (d.hidden && viewer != d.owner && !over) d.meld.cards.mapIndexed { i, c -> faceDown(i, c) } else d.meld.cards) } +
        (0 until n).filter { x -> table.none { it.owner == x } }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int) = hands[seat] to Msg("deadwoodNote", load(seat))
    override fun layOut(cards: List<Card>) = plan(cards).let { p -> (cards - p.flatten().toSet()).let { rest -> HandLayout(p.mapNotNull { legal(it) }, rest, rest.sumOf { pips(it) }) } }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "MELD" -> 80.0 + opt.cards.sumOf { pips(it) }
        "SECRET" -> 300.0
        "ADD" -> 60.0 + pips(opt.cards[0])
        "TAKE" -> 6.0
        "CLAIM" -> 3.0
        "STOP" -> if (load(seat) <= 7 && (0 until n).all { it == seat || hands[it].size * 5 > load(seat) }) 9.0 else -9.0
        "DRAWFIGHT" -> if (load(seat) <= 8) 9.0 else -9.0
        "FIGHT" -> if (load(seat) <= 10) 3.0 else -3.0
        "TOSS" -> opt.cards[0].let { c -> pips(c) * 0.35 - melds.fit(c, hands[seat]) - (if (!tong && c.rank == 7) 20 else 0) }
        else -> 0.0
    }
}

/** Machiavelli: play from hand onto a shared table that may be rebuilt at will, as long as everything ends up melded. */
class MachiavelliGame(s: GameSetup) : RummyBase(s) {
    private val melds = MeldRules(distinctSuits = true, wild = { false })
    private var table: List<List<Card>> = emptyList()
    private var played = false

    init { dealFrom(stock, rule("initialHandSize", 15).coerceAtMost(104 / n - 2)); turn = nextSeat(dealer) }

    override fun layOut(cards: List<Card>) = melds.layOut(cards, null)

    /** The table rebuilt to take in [cards], or null when no arrangement works. */
    private fun rebuild(cards: List<Card>): List<List<Card>>? {
        // Try the simple ways first: a new meld, or an extension.
        melds.meld(cards)?.let { return table + listOf(it.cards) }
        if (cards.size == 1) for ((i, m) in table.withIndex()) melds.meld(m + cards)?.let { return table.toMutableList().also { t -> t[i] = it.cards } }
        val suits = cards.map { it.suit }.toSet()
        val ranks = cards.map { it.rank }.toSet()
        // Only melds near the new cards need to move; widen the circle once.
        for (wide in listOf(false, true)) {
            val near = table.filter { m -> wide || m.any { it.rank in ranks || it.suit in suits && ranks.any { r -> kotlin.math.abs(it.rank - r) <= 2 } } }.take(if (wide) 9 else 6)
            val pool = near.flatten() + cards
            melds.split(pool, 300)?.let { got -> return (table - near.toSet()) + got.map { melds.meld(it)!!.cards } }
        }
        return null
    }

    private fun playing(cards: List<Card>) = Opt("PLAY", Msg("layOnTable", cards), cards, button = false)
    override fun options(seat: Int): List<Opt> = buildList {
        plans.getOrPut(seat) { melds.arrange(hands[seat], 1500, ::pips).first }.forEach { add(playing(it)) }
        for (c in hands[seat]) if (rebuildCached(listOf(c)) != null) add(playing(listOf(c)))
        add(if (played) Opt("END", Msg("endTurn"), strong = true) else Opt("DRAW", Msg("drawAndPass"), strong = true))
    }

    /** The melds each hand holds by itself, until the next move. */
    private val plans = HashMap<Int, List<List<Card>>>()
    private val cache = HashMap<Set<Int>, List<List<Card>>?>()
    private fun rebuildCached(cards: List<Card>): List<List<Card>>? {
        val key = cards.map { it.id }.toSet()
        if (key !in cache) cache[key] = rebuild(cards)
        return cache[key]
    }

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = emptySet()
    override fun match(seat: Int, cards: List<Card>) = if (hands[seat].containsAll(cards) && cards.isNotEmpty() && rebuildCached(cards) != null) listOf(playing(cards)) else emptyList()
    override fun selectable(seat: Int) = hands[seat].map { it.id }.toSet()

    override fun apply(seat: Int, opt: Opt) {
        plans.clear()
        if (opt.id == "PLAY") {
            table = rebuildCached(opt.cards)!!
            cache.clear()
            take(seat, opt.cards)
            played = true
            log("laysOnTable", SeatRef(seat), opt.cards)
            if (hands[seat].isEmpty()) return finish(seat)
            return
        }
        if (opt.id == "DRAW") {
            val c = draw()
            if (c != null) { hands[seat] += c; turnsTaken = 0; log("drawsFromStock", SeatRef(seat)) } else if (++turnsTaken >= n) return finish((0 until n).minBy { x -> hands[x].sumOf { pips(it) } })
        } else turnsTaken = 0
        played = false
        turn = nextSeat(seat)
    }

    private fun finish(w: Int) {
        for (x in 0 until n) if (x != w) points[x] = -hands[x].sumOf { pips(it) }
        log("goesOut", SeatRef(w))
        over = true
    }

    override val target: Int? get() = null
    override fun table(viewer: Int) = table.flatten()
    override fun piles(viewer: Int) = table.map { CardPile(it) }
    override fun status(viewer: Int) = Msg("stockStatus", SeatRef(turn), stock.size)
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun value(seat: Int, opt: Opt, rng: Random) = if (opt.id == "PLAY") 5.0 + opt.cards.size else 0.0
}
