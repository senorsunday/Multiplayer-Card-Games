package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.model.HouseRuleSpec
import kotlin.random.Random

enum class CanastaKind { CLASSIC, SAMBA, BOLIVIA, HAND_AND_FOOT, BURACO, TRANCA, BIRIBA }

/**
 * The canasta family: sides build melds of seven on a shared table, may sweep the discard pile, and need finished
 * canastas (and in some games a second hand) before anyone can go out.
 */
class CanastaGame(s: GameSetup, private val kind: CanastaKind) : TableGame(s) {
    private class Pile(var cards: List<Card>, val run: Boolean, val wilds: Boolean = false)

    private val pots = kind == CanastaKind.BURACO || kind == CanastaKind.TRANCA || kind == CanastaKind.BIRIBA
    private val foot = kind == CanastaKind.HAND_AND_FOOT
    /** Three-pack games in which natural runs count as canastas of their own. */
    private val three = kind == CanastaKind.SAMBA || kind == CanastaKind.BOLIVIA
    override val teams: List<List<Int>>? = when { n == 4 -> listOf(listOf(0, 2), listOf(1, 3)); n == 6 -> List(3) { listOf(it, it + 3) }; else -> null }
    private val sides = teams?.size ?: n
    private fun side(x: Int) = if (teams == null) x else x % sides
    private val melds = List(sides) { mutableListOf<Pile>() }
    private val stock = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    /** Second hands: one each in Hand and Foot, two on the table in the pot games. */
    private val second = MutableList(n) { mutableListOf<Card>() }
    private val spare = mutableListOf<List<Card>>()
    private val tookPot = BooleanArray(sides)
    private val redThrees = List(sides) { mutableListOf<Card>() }
    private var drawn = false
    private var frozen = false
    private var bonusSuit: String? = null
    private var wentOut = -1
    private var turns = 0
    /** Melds waiting to reach the opening minimum were all laid in this turn, so a whole hand at once is seen. */
    private val meldedBefore = BooleanArray(sides)

    private val rules7 = MeldRules(minRun = 3, maxRun = if (kind == CanastaKind.BIRIBA) 13 else if (three) 7 else 13, aceLow = pots,
        maxWild = when (kind) { CanastaKind.CLASSIC, CanastaKind.HAND_AND_FOOT -> 3; CanastaKind.SAMBA, CanastaKind.BOLIVIA -> 2; else -> 1 }, minNatural = 2, wild = { isWild(it) })

    private fun isWild(c: Card) = c.suit == "JOKER" || c.rank == 2
    private fun redThree(c: Card) = c.rank == 3 && isRed(c)
    private fun blackThree(c: Card) = c.rank == 3 && !isRed(c)
    private val setsAside get() = kind == CanastaKind.CLASSIC || three || kind == CanastaKind.TRANCA

    init {
        val size = when (kind) { CanastaKind.CLASSIC -> if (n == 2) 15 else if (n == 3) 13 else 11; CanastaKind.SAMBA, CanastaKind.BOLIVIA -> 15; else -> 11 }
        dealFrom(stock, size)
        if (foot) repeat(11) { for (x in 0 until n) second[x] += stock.removeAt(stock.size - 1) }
        if (pots) repeat(2) { spare += List(11) { stock.removeAt(stock.size - 1) } }
        if (kind == CanastaKind.BIRIBA) bonusSuit = stock.last { it.suit != "JOKER" }.suit.also { log("bonusSuit", SuitRef(it)) }
        if (setsAside) for (x in 0 until n) layThrees(x)
        flip()
        turn = nextSeat(dealer)
    }

    private fun flip() {
        do {
            val c = stock.removeAt(stock.size - 1)
            discard += c
            if (isWild(c) || redThree(c)) frozen = true
        } while (!pots && (isWild(discard.last()) || discard.last().rank == 3) && stock.isNotEmpty())
    }

    /** Red Threes are laid out at once and replaced. */
    private fun layThrees(x: Int) {
        while (true) {
            val r = hands[x].filter { redThree(it) }
            if (r.isEmpty()) return
            hands[x].removeAll(r)
            redThrees[side(x)] += r
            log("laysRedThree", SeatRef(x))
            repeat(r.size) { if (stock.isNotEmpty()) hands[x] += stock.removeAt(stock.size - 1) }
        }
    }

    // ---- Card and canasta values ----

    private fun worth(c: Card): Int = if (pots) when { c.suit == "JOKER" -> 30; c.rank == 2 -> 20; c.rank == 14 -> 15; c.rank >= 8 -> 10; else -> 5 }
        else when { c.suit == "JOKER" -> 50; c.rank == 2 || c.rank == 14 -> 20; c.rank >= 8 -> 10; else -> 5 }

    /** A Two standing in its own place in a run of its suit is not a wild card. */
    private fun clean(p: Pile): Boolean {
        val w = p.cards.filter { isWild(it) }
        if (w.isEmpty()) return true
        if (!p.run || !pots) return false
        val two = w.singleOrNull()?.takeIf { it.rank == 2 } ?: return false
        val i = p.cards.indexOf(two)
        val first = p.cards.firstOrNull { !isWild(it) } ?: return false
        return two.suit == first.suit && (i == 0 && p.cards[1].rank == 3 || i == 1 && p.cards[0].rank == 14 && p.cards[2].rank == 3)
    }
    private fun bonus(p: Pile): Int {
        if (p.cards.size < 7) return 0
        return when (kind) {
            CanastaKind.CLASSIC, CanastaKind.HAND_AND_FOOT -> if (clean(p)) 500 else 300
            CanastaKind.SAMBA, CanastaKind.BOLIVIA -> if (p.wilds) 2500 else if (p.run) 1500 else if (clean(p)) 500 else 300
            CanastaKind.BURACO, CanastaKind.TRANCA -> if (clean(p)) 200 else 100
            CanastaKind.BIRIBA -> (if (p.run && p.cards.size >= 13) 500 else if (clean(p)) 200 else 100) * (if (p.run && p.cards.firstOrNull { !isWild(it) }?.suit == bonusSuit && rule("koziBonusSuit", true)) 2 else 1)
        }
    }
    private fun canastas(t: Int) = melds[t].filter { it.cards.size >= 7 }

    private fun mayGoOut(t: Int): Boolean {
        val c = canastas(t)
        return when (kind) {
            CanastaKind.CLASSIC -> c.size >= rule("canastasToGoOut", if (n == 2) 2 else 1)
            CanastaKind.SAMBA -> c.size >= 2
            CanastaKind.BOLIVIA -> c.size >= 2 && c.any { it.run }
            // Both partners must have reached their second hand.
            CanastaKind.HAND_AND_FOOT -> (teams?.get(t) ?: listOf(t)).all { second[it].isEmpty() } && c.any { clean(it) } && c.any { !clean(it) }
            // Clean or dirty: any finished canastra lets a side go out.
            else -> tookPot[t] && c.isNotEmpty()
        }
    }

    // ---- Melding ----

    private val minimum: Int get() {
        val sc = s.scores[teams?.get(side(turn))?.get(0) ?: turn]
        return when (kind) {
            CanastaKind.CLASSIC -> if (sc < 0) 15 else if (sc < 1500) 50 else if (sc < 3000) 90 else 120
            CanastaKind.SAMBA -> if (sc < 0) 15 else if (sc < 1500) 50 else if (sc < 3000) 90 else if (sc < 7000) 120 else 150
            CanastaKind.BOLIVIA -> if (sc < 0) 15 else if (sc < 1500) 50 else if (sc < 3000) 90 else if (sc < 5000) 120 else 150
            CanastaKind.HAND_AND_FOOT -> listOf(50, 90, 120, 150)[minOf(s.dealNumber, 4) - 1]
            else -> 0
        }
    }
    private val openNeed get() = if (melds[side(turn)].isEmpty()) minimum else 0

    /** [cards] as a new meld of this game, or null. */
    private fun asMeld(cards: List<Card>, limit: Int = rules7.maxWild): Pile? {
        if (cards.size < 3) return null
        if (cards.all { isWild(it) }) return if (kind == CanastaKind.BOLIVIA && cards.size <= 7) Pile(cards, false, true) else null
        val real = cards.filter { !isWild(it) }
        val threes = real.any { it.rank == 3 }
        rules7.asSet(cards, limit)?.let { m ->
            if (threes && !pots) return null
            if (kind == CanastaKind.TRANCA && threes) return null
            if (kind == CanastaKind.BIRIBA && !rule("setsAllowed", true)) return null
            // Never more wild cards than natural ones.
            if (cards.size - real.size > real.size) return null
            return Pile(m.cards.sortedBy { isWild(it) }, false)
        }
        if (!pots && !three) return null
        // Runs in the three-pack games are natural; in the others one wild card may fill a gap.
        if (three && real.size != cards.size || three && threes) return null
        if (pots) {
            // A Two may take its own place and leave room for one more wild card.
            for (two in cards.filter { it.rank == 2 && it.suit == real[0].suit }) {
                val m = MeldRules(maxRun = 13, maxWild = 1, minNatural = 2, wild = { it.id != two.id && isWild(it) }).asRun(cards)
                if (m != null) return Pile(m.cards, true)
            }
        }
        return rules7.asRun(cards, limit)?.let { Pile(it.cards, true) }
    }
    private fun grown(p: Pile, add: List<Card>): Pile? {
        if (p.wilds) return if (add.all { isWild(it) } && p.cards.size + add.size <= 7) Pile(p.cards + add, false, true) else null
        if (three && p.run && p.cards.size + add.size > 7) return null
        // A finished samba or bolivia is closed; ordinary canastas take more natural cards.
        val m = asMeld(p.cards + add) ?: return null
        return if (m.run == p.run) m else null
    }

    /** One meld per rank in Canasta; elsewhere several piles of a rank may stand side by side. */
    private fun taken(t: Int, m: Pile) = !m.run && !m.wilds && !foot && !pots && !three && melds[t].any { !it.run && !it.wilds && rankOf(it) == rankOf(m) }
    private fun rankOf(p: Pile) = p.cards.first { !isWild(it) }.rank

    private fun value(cards: List<Card>) = cards.sumOf { worth(it) }

    /** Whether [x] may be left holding [left] cards after melding: enough to throw one, unless they can go out. */
    private fun leaves(x: Int, left: Int, t: Int = side(x)): Boolean = left >= 2 || waiting(x) || mayGoOut(t)
    /** A second hand still to be picked up. */
    private fun waiting(x: Int) = foot && second[x].isNotEmpty() || pots && !tookPot[side(x)] && spare.isNotEmpty()

    /** Melds worth making from [cards], natural first; wild cards fill up what is one short. */
    private fun plan(cards: List<Card>, everything: Boolean): List<List<Card>> {
        val out = mutableListOf<List<Card>>()
        val pool = cards.toMutableList()
        if (pots || three) while (true) {
            val real = pool.filter { !isWild(it) && !(it.rank == 3 && !pots) }
            val best = real.groupBy { it.suit }.values.flatMap { su ->
                val by = su.associateBy { it.rank }
                (3..14).mapNotNull { st -> generateSequence(st) { it + 1 }.takeWhile { it in by }.map { by.getValue(it) }.toList().takeIf { it.size >= 3 && asMeld(it) != null } }
            }.maxByOrNull { it.size } ?: break
            out += best
            pool -= best.toSet()
        }
        val wild = pool.filter { isWild(it) }.sortedBy { worth(it) }.toMutableList()
        for (g in pool.filter { !isWild(it) }.groupBy { it.rank }.values.sortedByDescending { g -> value(g) }) {
            if (g.size >= 3 && asMeld(g) != null) out += g
            else if (g.size == 2 && everything && wild.isNotEmpty() && asMeld(g + wild[0]) != null) out += g + wild.removeAt(0)
        }
        if (kind == CanastaKind.BOLIVIA && wild.size >= 3) out += wild.take(7)
        return out
    }

    override fun layOut(cards: List<Card>): HandLayout {
        val got = plan(cards, everything = true)
        val rest = cards - got.flatten().toSet()
        return HandLayout(got.map { MeldRules.Meld(asMeld(it)!!.run, it) }, rest, value(rest))
    }

    /** Several melds laid together to reach the opening minimum. */
    private fun opener(x: Int, fixed: List<List<Card>> = emptyList(), from: List<Card> = hands[x]): List<List<Card>>? {
        val t = side(x)
        val need = openNeed - fixed.sumOf { value(it) }
        if (need <= 0) return fixed
        for (all in listOf(false, true)) {
            val got = fixed.toMutableList()
            val ranks = fixed.map { f -> f.firstOrNull { !isWild(it) }?.rank }.toMutableSet()
            for (m in plan(from - fixed.flatten().toSet(), all)) {
                val r = m.firstOrNull { !isWild(it) }?.rank
                if (asMeld(m)!!.run || ranks.add(r)) got += m
                if (got.sumOf { value(it) } >= openNeed && leaves(x, from.size - got.sumOf { it.size }, t)) return got
            }
        }
        return null
    }

    // ---- Taking the pile ----

    /** The meld the top discard would join, with the cards it needs from hand; null when the pile may not be taken. */
    private fun pileMeld(x: Int): List<Card>? {
        val c = discard.lastOrNull() ?: return null
        val t = side(x)
        if (kind == CanastaKind.BURACO || kind == CanastaKind.BIRIBA) return emptyList()
        if (blackThree(c) || redThree(c) || isWild(c) && !pots) return null
        val same = hands[x].filter { !isWild(it) && it.rank == c.rank }
        if (kind == CanastaKind.TRANCA) {
            // The top card has to be used straight away.
            if (melds[t].any { grown(it, listOf(c)) != null }) return listOf(c)
            if (!isWild(c)) rules7.meldsWith(c, hands[x].filter { !isWild(it) } + c, emptyList()).firstOrNull { asMeld(it) != null }?.let { return it }
            return null
        }
        if (same.size >= 2) return listOf(c) + same.take(2)
        if (foot || frozen || three || melds[t].isEmpty()) return null
        val w = hands[x].filter { isWild(it) }.minByOrNull { worth(it) }
        if (melds[t].any { !it.run && grown(it, listOf(c)) != null }) return listOf(c)
        return if (same.size == 1 && w != null) listOf(c, same[0], w) else null
    }

    private fun takeable(x: Int): List<List<Card>>? {
        val m = pileMeld(x) ?: return null
        if (m.size < 3 || openNeed == 0) return listOf(m)
        // Opening with the pile counts only the top card, not the rest of it.
        return opener(x, listOf(m), hands[x] + discard.last())
    }

    // With one card left that may not be thrown, there is nothing to pick.
    override fun selectable(seat: Int): Set<Int> = if (drawn && super.selectable(seat).isNotEmpty()) hands[seat].mapTo(HashSet()) { it.id } else emptySet()
    override fun options(seat: Int): List<Opt> = buildList {
        val t = side(seat)
        val h = hands[seat]
        if (!drawn) {
            if (stock.isNotEmpty()) add(Opt("STOCK", Msg("drawCards", drawCount()), strong = true))
            if (discard.isNotEmpty() && takeable(seat) != null) add(Opt("PILE", Msg("takePile", if (foot) minOf(7, discard.size) else discard.size)))
            if (stock.isEmpty()) add(Opt("STOP", Msg("endDeal")))
            return@buildList
        }
        if (openNeed > 0) opener(seat)?.let { o -> add(Opt("OPEN", Msg("openWith", o.flatten()), strong = true)) }
        else {
            for (m in plan(h, everything = h.size <= 6)) if (!taken(t, asMeld(m)!!) && leaves(seat, h.size - m.size)) add(meldOpt(m))
            if (leaves(seat, h.size - 1)) for (c in h) melds[t].forEachIndexed { i, p -> if (grown(p, listOf(c)) != null) add(Opt("ADD:$i:${c.id}", Msg("addToMeld", p.cards), listOf(c), button = false)) }
        }
        for (c in h) if (h.size > 1 || waiting(seat) || mayGoOut(t)) add(Opt("TOSS:${c.id}", Msg("discardCard", c), listOf(c), button = false))
        if (isEmpty()) add(Opt("KEEP", Msg("pass")))
    }
    private fun meldOpt(cards: List<Card>) = Opt("MELD", Msg("layMeld", cards), cards)

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = emptySet()
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        if (!drawn || seat != turn || !hands[seat].containsAll(cards)) return super.match(seat, cards)
        val base = super.match(seat, cards).filter { it.id != "MELD" }
        val t = side(seat)
        val m = asMeld(cards)
        val out = base.toMutableList()
        if (m != null && !taken(t, m) && value(cards) >= openNeed && leaves(seat, hands[seat].size - cards.size)) out += meldOpt(cards)
        if (cards.size > 1 && openNeed == 0 && leaves(seat, hands[seat].size - cards.size)) melds[t].forEachIndexed { i, p -> if (grown(p, cards) != null) out += Opt("ADD:$i:0", Msg("addToMeld", p.cards), cards, button = false) }
        return out
    }

    private fun drawCount() = if (kind == CanastaKind.CLASSIC && n > 2 || pots) 1 + (if (kind == CanastaKind.CLASSIC) rule("drawTwo", true).let { if (it) 1 else 0 } else 0) else 2

    override fun apply(seat: Int, opt: Opt) {
        val t = side(seat)
        when (opt.id.substringBefore(':')) {
            "STOP" -> return settle()
            "KEEP" -> return next(seat)
            "STOCK" -> {
                repeat(drawCount()) { if (stock.isNotEmpty()) hands[seat] += stock.removeAt(stock.size - 1) }
                if (setsAside) layThrees(seat)
                drawn = true
                log("drawsFromStock", SeatRef(seat))
            }
            "PILE" -> {
                val lay = takeable(seat)!!
                val c = discard.last()
                val got = if (foot) discard.takeLast(7) else discard.toList()
                hands[seat] += got
                repeat(got.size) { discard.removeAt(discard.size - 1) }
                if (discard.isEmpty()) frozen = false
                drawn = true
                log("takesPile", SeatRef(seat), got.size)
                if (setsAside) hands[seat].filter { redThree(it) }.let { r -> hands[seat].removeAll(r); redThrees[t] += r }
                for (m in lay) if (m.isNotEmpty()) {
                    val i = if (m == listOf(c)) melds[t].indexOfFirst { grown(it, m) != null } else -1
                    if (i >= 0) addTo(seat, i, m) else {
                        val at = melds[t].indexOfFirst { p -> !p.run && !pots && !foot && grown(p, m) != null }
                        if (at >= 0) addTo(seat, at, m) else lay(seat, m)
                    }
                }
            }
            "OPEN" -> opener(seat)!!.forEach { lay(seat, it) }
            "MELD" -> lay(seat, opt.cards)
            "ADD" -> addTo(seat, opt.id.split(":")[1].toInt(), opt.cards)
            else -> {
                val c = opt.cards[0]
                take(seat, listOf(c))
                discard += c
                if (isWild(c)) frozen = true
                log("discards", SeatRef(seat), c)
                if (hands[seat].isEmpty() && !pickUp(seat)) return goOut(seat)
                return next(seat)
            }
        }
        if (drawn && hands[seat].isEmpty() && !pickUp(seat)) goOut(seat)
    }

    private fun lay(x: Int, cards: List<Card>) { take(x, cards); melds[side(x)] += asMeld(cards)!!; log("melds", SeatRef(x), cards) }
    private fun addTo(x: Int, i: Int, cards: List<Card>) {
        val t = side(x)
        take(x, cards)
        val before = melds[t][i].cards.size
        melds[t][i] = grown(melds[t][i], cards)!!
        log("addsTo", SeatRef(x), cards)
        if (before < 7 && melds[t][i].cards.size >= 7) log("canasta", SeatRef(x), bonus(melds[t][i]))
    }

    /** Takes up the second hand when the first is gone. */
    private fun pickUp(x: Int): Boolean {
        if (!waiting(x)) return false
        if (foot) { hands[x] += second[x]; second[x].clear(); log("takesFoot", SeatRef(x)) } else { hands[x] += spare.removeAt(0); tookPot[side(x)] = true; log("takesPot", SeatRef(x)) }
        if (kind == CanastaKind.TRANCA) layThrees(x)
        return true
    }

    private fun goOut(x: Int) { wentOut = x; log("goesOut", SeatRef(x)); settle() }

    private fun next(x: Int) {
        meldedBefore[side(x)] = melds[side(x)].isNotEmpty()
        drawn = false
        turn = nextSeat(x)
        if (++turns > n * 90 || stock.isEmpty() && takeable(turn) == null) settle()
    }

    private fun settle() {
        over = true
        for (t in 0 until sides) {
            val seats = teams?.get(t) ?: listOf(t)
            var k = melds[t].sumOf { value(it.cards) + bonus(it) }
            val reds = redThrees[t].size
            if (kind == CanastaKind.CLASSIC || three) { val r = reds * 100 + if (reds == (if (three) 6 else 4)) 400 else 0; k += if (melds[t].isEmpty()) -r else r }
            if (kind == CanastaKind.TRANCA) k += if (canastas(t).isEmpty()) -reds * 100 else reds * 100
            for (x in seats) {
                k -= hands[x].sumOf { if (foot && redThree(it)) 300 else if (kind == CanastaKind.BOLIVIA && blackThree(it)) 100 else worth(it) } + second[x].sumOf { if (redThree(it)) 300 else worth(it) }
            }
            if (wentOut in seats) k += if (kind == CanastaKind.CLASSIC && !meldedBefore[t] && n == 2) 200 else if (three) 200 else 100
            // A side that never picked up its second hand pays for it.
            if (pots && !tookPot[t]) k -= 100
            for (x in seats) points[x] = k
            log("sideScores", seats.map { SeatRef(it) }, k)
        }
        if (foot && s.dealNumber >= rule("dealsPerMatch", 4)) crownBest()
    }

    override val target: Int? get() = if (foot) null else rule("matchTarget", 5000)
    override fun table(viewer: Int) = discard.takeLast(3)
    override fun status(viewer: Int) = bonusSuit?.let { Msg("suitBonusStatus", SeatRef(turn), stock.size, SuitRef(it)) } ?: Msg(if (openNeed > 0) "openStatus" else "stockStatus", SeatRef(turn), if (openNeed > 0) openNeed else stock.size)
    override fun rows(viewer: Int) = (0 until sides).flatMap { t -> melds[t].map { p -> SeatRow(t, p.cards, if (p.cards.size >= 7) Msg("canastaNote", bonus(p)) else null) } } +
        (0 until n).map { SeatRow(it, emptyList(), Msg(if (waiting(it)) "firstHandNote" else "cardCount", hands[it].size)) }
    override val handOrder get() = HandOrder.ARRANGED
    override fun handView(viewer: Int) = hands[viewer].sortedWith(compareBy({ isWild(it) }, { if (pots || three) it.suit else "" }, { it.rank }))
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to Msg("deadwoodNote", value(hands[seat]))

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        val t = side(seat)
        return when (opt.id.substringBefore(':')) {
            "PILE" -> if (kind == CanastaKind.BURACO || kind == CanastaKind.BIRIBA) discard.size * 0.5 - 2.0 + (if (discard.any { c -> melds[t].any { grown(it, listOf(c)) != null } || h.count { it.rank == c.rank } >= 2 }) 2.5 else 0.0) else 5.0
            "OPEN" -> 200.0
            "MELD" -> 120.0 + value(opt.cards) * 0.1 - opt.cards.count { isWild(it) } * 5
            "ADD" -> {
                val p = melds[t][opt.id.split(":")[1].toInt()]
                val g = grown(p, opt.cards)!!
                100.0 + p.cards.size + (if (g.cards.size == 7) 20 else 0) - (if (opt.cards.any { isWild(it) } && clean(p)) (if (p.cards.size >= 5 || mayGoOut(t) && h.size <= 3) 15 else 140) else 0)
            }
            "TOSS" -> {
                val c = opt.cards[0]
                val near = h.count { it != c && !isWild(it) && (it.rank == c.rank || (pots || three) && it.suit == c.suit && kotlin.math.abs(it.rank - c.rank) <= 2) }
                20.0 - near * 3.0 - (if (isWild(c)) 60 else 0) - worth(c) * 0.03 + (if (blackThree(c) && !pots) 6 else 0) -
                    (0 until sides).count { o -> o != t && melds[o].any { grown(it, listOf(c)) != null } } * 1.5 + (if (redThree(c) && foot) 30 else 0)
            }
            else -> 0.0
        }
    }
}

private val canastaKeys = setOf("deucesWild", "jokersWild", "frozenPileEnabled", "initialHandSize", "deckCopies", "sequencesAllowed", "wildCanastaAllowed", "blackThreeLocksDiscard")
private fun canasta(kind: CanastaKind, packs: (Int) -> Int, vararg rules: HouseRuleSpec) =
    GameSpec(packs = { _, n -> packs(n) }, drops = canastaKeys, houseRules = rules.toList()) { CanastaGame(it, kind) }

internal val canastaGames: Map<String, GameSpec> = mapOf(
    "canasta" to canasta(CanastaKind.CLASSIC, { if (it > 4) 3 else 2 }, GameRules.flag("drawTwo", true, "Draw Two", "Draw two cards from the stock each turn. Off: one card with three or more Players."), GameRules.pick("canastasToGoOut", 1, listOf(1, 2), "Canastas To Go Out", "Finished canastas a side needs before anyone may go out."), GameRules.target(5000, 3000, 5000, 8500)),
    "samba-canasta" to canasta(CanastaKind.SAMBA, { 3 }, GameRules.target(10000, 5000, 10000)),
    "bolivia-canasta" to canasta(CanastaKind.BOLIVIA, { 3 }, GameRules.target(15000, 7500, 15000)),
    "hand-and-foot" to canasta(CanastaKind.HAND_AND_FOOT, { it + 1 }, GameRules.pick("dealsPerMatch", 4, listOf(2, 4, 6), "Deals per Match", "Number of Deals in a Match.")),
    "buraco" to canasta(CanastaKind.BURACO, { 2 }, GameRules.target(3000, 1500, 2000, 3000)),
    "tranca-brazil" to GameSpec(packs = { _, _ -> 2 }, drops = canastaKeys, houseRules = listOf(GameRules.target(3000, 1500, 3000, 5000))) { CanastaGame(it, CanastaKind.TRANCA) },
    "biriba-greek" to canasta(CanastaKind.BIRIBA, { 2 }, GameRules.flag("koziBonusSuit", true, "Kozi Suit", "A run in the turned-up suit is worth double."), GameRules.flag("setsAllowed", true, "Sets Allowed", "Melds of one rank count. Off: runs only."), GameRules.pick("matchTarget", 3050, listOf(2050, 3050, 5050), "Match Target", "Total score that ends the Match. 0 plays on until you stop."))
)
