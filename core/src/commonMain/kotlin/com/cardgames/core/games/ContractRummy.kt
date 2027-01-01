package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** One Deal's contract: how many sets and runs to lay down first, by size. */
class Contract(val cards: Int, val sets: List<Int>, val runs: List<Int> = emptyList(), val pure: Boolean = false, val goOut: Boolean = false)

enum class ContractKind { SHANGHAI, KALOOKI, CONTINENTAL, CARIOCA, TELEFUNKEN }

/**
 * Contract rummies: every Deal asks for its own sets and runs before anything else may be laid down, unwanted discards
 * can be bought out of turn, and the lowest total after the last contract wins.
 */
class ContractRummyGame(s: GameSetup, private val kind: ContractKind) : RummyBase(s) {
    private val contracts = CONTRACTS.getValue(kind)
    private val contract = contracts[(s.dealNumber - 1) % contracts.size]
    private val meldRules = MeldRules(
        minRun = if (kind == ContractKind.TELEFUNKEN) 7 else 4,
        maxRun = if (kind == ContractKind.TELEFUNKEN) 14 else 13,
        maxWild = if (kind == ContractKind.CARIOCA || kind == ContractKind.TELEFUNKEN) 1 else 2,
        minNatural = 2,
        sparseWilds = kind == ContractKind.KALOOKI
    )
    private class Down(val owner: Int, var meld: MeldRules.Meld)
    private val table = mutableListOf<Down>()
    private val open = BooleanArray(n)
    private val openedNow = BooleanArray(n)
    /** Telefunken buys with chips for the whole Match; the others allow a few each Deal. */
    private val tokens: IntArray = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == n && kind == ContractKind.TELEFUNKEN }?.toIntArray()
        ?: IntArray(n) { rule("buysAllowed", when (kind) { ContractKind.CARIOCA -> 0; ContractKind.TELEFUNKEN -> 7; else -> 3 }) }
    private val buyers = mutableListOf<Int>()
    private var mover = nextSeat(dealer)
    /** Telefunken's sixth Deal starts with a free exchange. */
    private var swapping = kind == ContractKind.TELEFUNKEN && s.dealNumber == 6
    private var swapped = 0

    init {
        dealFrom(stock, contract.cards)
        discard += stock.removeAt(stock.size - 1)
        turn = mover
    }

    private fun cost(c: Card): Int = when {
        c.suit == "JOKER" -> if (kind == ContractKind.TELEFUNKEN) 15 else if (kind == ContractKind.SHANGHAI) 25 else 50
        c.rank == 14 -> when (kind) { ContractKind.KALOOKI -> if (isRed(c)) 1 else 15; ContractKind.TELEFUNKEN -> 11; ContractKind.SHANGHAI -> 15; else -> 20 }
        c.rank >= 10 -> 10
        kind == ContractKind.SHANGHAI -> 5
        else -> c.rank
    }

    /** Fills the contract from [hand] leaving the least behind, or null. */
    private fun fill(hand: List<Card>): List<List<Card>>? {
        val wants = contract.sets.map { false to it } + contract.runs.map { true to it }
        val wilds = hand.filter { it.suit == "JOKER" }.let { if (contract.pure) emptyList() else it }
        val real = hand.filter { it.suit != "JOKER" }
        var best: List<List<Card>>? = null
        var least = Int.MAX_VALUE
        var steps = 0
        fun candidates(run: Boolean, size: Int, left: List<Card>, jokers: List<Card>): List<List<Card>> {
            if (!run) return left.groupBy { it.rank }.values.mapNotNull { g ->
                val pick = if (contract.pure) g.distinctBy { it.suit } else g
                val need = (size - pick.size).coerceAtLeast(0)
                if (need > minOf(meldRules.maxWild, jokers.size) || pick.size < 2) null else pick.take(size) + jokers.take(need)
            }
            val out = mutableListOf<List<Card>>()
            for (g in left.groupBy { it.suit }.values) for (high in listOf(false, true)) {
                val at = g.associateBy { if (high) it.rank else low(it) }
                for (from in 1..14 - size + 1) {
                    if (from == 1 && high) continue
                    if (!high && from + size - 1 > 13) continue
                    if (high && from + size - 1 < 14) continue
                    val got = (from until from + size).mapNotNull { at[it] }
                    val need = size - got.size
                    if (need <= minOf(meldRules.maxWild, jokers.size) && got.size >= 2) out += got + jokers.take(need)
                }
            }
            return out
        }
        fun go(i: Int, left: List<Card>, jokers: List<Card>, got: List<List<Card>>) {
            if (++steps > 4000) return
            if (i == wants.size) {
                val v = (left + jokers).sumOf { cost(it) }
                if (contract.goOut && !clears(left + jokers, got)) return
                if (v < least) { least = v; best = got }
                return
            }
            val (run, size) = wants[i]
            for (m in candidates(run, size, left, jokers)) {
                if (meldRules.meld(m) == null) continue
                // Kalooki wants every set a new rank and every run a new suit.
                val twin = got.withIndex().any { (k, o) -> wants[k].first == run && (if (run) o.first { it.suit != "JOKER" }.suit == m.first { it.suit != "JOKER" }.suit else o[0].rank == m[0].rank) }
                if (twin && kind != ContractKind.CONTINENTAL && kind != ContractKind.SHANGHAI) continue
                go(i + 1, left - m.toSet(), jokers - m.toSet(), got + listOf(m))
            }
        }
        go(0, real, wilds, emptyList())
        return best
    }

    /** In a "go out at once" contract everything but a discard must fit on the new melds. */
    private fun clears(rest: List<Card>, melds: List<List<Card>>): Boolean {
        val now = melds.mapNotNull { meldRules.meld(it) }.toMutableList()
        val left = rest.toMutableList()
        var moved = true
        while (moved) {
            moved = false
            for (c in left.toList()) { val i = now.indices.firstOrNull { meldRules.extend(now[it], c) != null } ?: continue; now[i] = meldRules.extend(now[i], c)!!; left.remove(c); moved = true }
        }
        return left.size <= 1
    }

    private fun lays(x: Int): List<Opt> = buildList {
        if (!open[x]) { fill(hands[x])?.let { f -> add(Opt("DOWN", Msg("layContract", f.flatten()), strong = true)) }; return@buildList }
        for (c in hands[x]) table.forEachIndexed { i, d -> if (meldRules.extend(d.meld, c) != null) add(Opt("ADD:${c.id}:$i", Msg("addToMeld", d.meld.cards), listOf(c), button = false)) }
        if (moreMelds) meldRules.arrange(hands[x], 1500, ::cost).first.filter { meldRules.meld(it) != null }.forEach { add(Opt("MELD", Msg("layMeld", it), it, button = true)) }
    }

    private val moreMelds get() = kind == ContractKind.KALOOKI || kind == ContractKind.TELEFUNKEN
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (swapping || drawn && open[seat] && moreMelds) emptySet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>) = when {
        swapping -> listOf(exchange(cards))
        drawn && open[seat] && moreMelds && cards.size > 2 && meldRules.meld(cards) != null -> listOf(Opt("MELD", Msg("layMeld", cards), cards, button = false))
        else -> super.match(seat, cards)
    }
    private fun exchange(cards: List<Card>) = Opt("SWAP", Msg("exchangeCards", cards.size), cards, button = false)

    override fun selectable(seat: Int) = when {
        // A Joker can't be thrown in Kalooki, so without your contract on the table it only goes with one.
        drawn && !swapping && kind == ContractKind.KALOOKI && !open[seat] -> super.selectable(seat)
        swapping || drawn -> hands[seat].map { it.id }.toSet()
        else -> emptySet()
    }
    override fun options(seat: Int): List<Opt> = when {
        swapping -> listOf(Opt("KEEP", Msg("standPat"), strong = true)) + hands[seat].map { exchange(listOf(it)) }
        buyers.isNotEmpty() -> listOf(Opt("BUY", Msg("buyCard", discard.last(), tokens[seat]), strong = true), Opt("NO", Msg("pass")))
        !drawn -> buildList {
            add(Opt("STOCK", Msg("drawStock"), strong = true))
            if (discard.isNotEmpty() && !(kind == ContractKind.KALOOKI && open[seat])) add(Opt("TAKE", Msg("takeCard", discard.last())))
        }
        else -> lays(seat) + hands[seat].filter { kind != ContractKind.KALOOKI || it.suit != "JOKER" || hands[seat].all { c -> c.suit == "JOKER" } }.map { discardOpt(it) }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "SWAP", "KEEP" -> {
                if (opt.id == "SWAP") {
                    take(seat, opt.cards)
                    val back = List(opt.cards.size) { stock.removeAt(stock.size - 1) }
                    stock.addAll(0, opt.cards)
                    hands[seat] += back
                    log("exchanges", SeatRef(seat), opt.cards.size)
                }
                if (++swapped == n) { swapping = false; stock.shuffle(s.rng); turn = mover } else turn = nextSeat(seat)
            }
            "STOCK" -> {
                buyers += (1 until n).map { (seat + it) % n }.filter { !open[it] && tokens[it] > 0 && discard.isNotEmpty() }
                if (buyers.isEmpty()) stockDraw(seat) else turn = buyers[0]
            }
            "BUY" -> {
                val c = discard.removeAt(discard.size - 1)
                tokens[seat]--
                hands[seat] += c
                draw()?.let { hands[seat] += it }
                log("buys", SeatRef(seat), c)
                buyers.clear()
                stockDraw(mover)
            }
            "NO" -> { buyers.removeAt(0); if (buyers.isEmpty()) stockDraw(mover) else turn = buyers[0] }
            "TAKE" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; drawn = true; log("takesDiscard", SeatRef(seat), c) }
            "DOWN" -> {
                for (m in fill(hands[seat])!!) { take(seat, m); table += Down(seat, meldRules.meld(m)!!) }
                open[seat] = true
                openedNow[seat] = true
                log("goesDown", SeatRef(seat))
                if (hands[seat].isEmpty()) finish(seat)
            }
            "ADD" -> {
                val d = table[opt.id.substringAfterLast(':').toInt()]
                take(seat, opt.cards)
                d.meld = meldRules.extend(d.meld, opt.cards[0])!!
                log("addsTo", SeatRef(seat), opt.cards[0])
                if (hands[seat].isEmpty()) finish(seat)
            }
            "MELD" -> { take(seat, opt.cards); table += Down(seat, meldRules.meld(opt.cards)!!); log("melds", SeatRef(seat), opt.cards); if (hands[seat].isEmpty()) finish(seat) }
            else -> {
                toss(seat, opt.cards[0])
                if (hands[seat].isEmpty()) return finish(seat)
                openedNow[seat] = false
                drawn = false
                if (++turnsTaken > n * 60) return finish(-1)
                mover = nextSeat(seat)
                turn = mover
            }
        }
    }

    private fun stockDraw(x: Int) {
        turn = x
        drawn = true
        val c = draw() ?: return finish(-1)
        hands[x] += c
        log("drawsFromStock", SeatRef(x))
    }

    private fun finish(w: Int) {
        // Going down and out in one turn doubles what the others pay in Kalooki.
        val twice = w >= 0 && openedNow[w] && kind == ContractKind.KALOOKI && rule("superKalooki", true)
        for (x in 0 until n) points[x] = hands[x].sumOf { cost(it) } * if (twice) 2 else 1
        if (w >= 0) log(if (twice) "closesInHand" else "goesOut", SeatRef(w)) else log("noWinner")
        over = true
        if (s.dealNumber >= contracts.size) crownBest()
    }

    override fun carryOut() = if (kind == ContractKind.TELEFUNKEN) tokens.joinToString(",") else ""
    override val lowerWins get() = true
    override val target: Int? get() = null
    override fun status(viewer: Int): Msg {
        val sets = contract.sets.joinToString(" + ")
        val runs = contract.runs.joinToString(" + ")
        val c = if (runs.isEmpty()) Msg("contractSets", sets) else if (sets.isEmpty()) Msg("contractRuns", runs) else Msg("contractIs", sets, runs)
        return Msg("contractStatus", SeatRef(turn), s.dealNumber, c)
    }
    override fun rows(viewer: Int) = table.map { SeatRow(it.owner, it.meld.cards) } + (0 until n).filter { x -> table.none { it.owner == x } }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int) = hands[seat] to Msg("deadwoodNote", hands[seat].sumOf { cost(it) })
    override fun layOut(cards: List<Card>) = meldRules.layOut(cards, ::cost)

    private fun use(c: Card, hand: List<Card>): Double {
        if (c.suit == "JOKER") return 40.0
        val same = hand.count { it != c && it.rank == c.rank }
        val near = hand.filter { it != c && it.suit == c.suit }.map { x -> minOf(kotlin.math.abs(low(x) - low(c)), kotlin.math.abs(x.rank - c.rank)) }.distinct().count { it in 1..3 }
        return (if (contract.sets.isNotEmpty()) same * 3.0 else 0.0) + (if (contract.runs.isNotEmpty()) near * 2.2 else 0.0)
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "DOWN", "MELD" -> 100.0
        "ADD" -> 60.0 + cost(opt.cards[0])
        "TAKE" -> discard.last().let { c -> if (open[seat]) (if (table.any { meldRules.extend(it.meld, c) != null }) 5.0 else -5.0) else if (fill(hands[seat] + c) != null) 50.0 else use(c, hands[seat]) - 3.5 }
        "BUY" -> use(discard.last(), hands[seat]) - 6.5
        "SWAP" -> if (hands[seat].count { it.rank == opt.cards[0].rank } == 1) 1.0 else -5.0
        "TOSS" -> opt.cards[0].let { c -> cost(c) * 0.12 - use(c, hands[seat]) * (if (open[seat]) 0.0 else 1.0) }
        else -> 0.0
    }

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        if (swapping) hands[seat].filter { c -> c.suit != "JOKER" && hands[seat].count { it.rank == c.rank } < 2 }.let { if (it.isNotEmpty()) return exchange(it) }
        return super.choose(seat, tier, rng)
    }

    companion object {
        private fun c(cards: Int, sets: Int, runs: Int, goOut: Boolean = false) = Contract(cards, List(sets) { 3 }, List(runs) { 4 }, goOut = goOut)
        val CONTRACTS = mapOf(
            ContractKind.SHANGHAI to listOf(c(10, 2, 0), c(10, 1, 1), c(10, 0, 2), c(10, 3, 0), c(12, 2, 1), c(12, 1, 2), c(12, 0, 3, goOut = true)),
            ContractKind.CONTINENTAL to listOf(c(11, 2, 0), c(11, 1, 1), c(11, 0, 2), c(11, 3, 0), c(11, 2, 1), c(11, 1, 2), c(13, 0, 3)),
            ContractKind.CARIOCA to listOf(c(11, 2, 0), c(11, 1, 1), c(11, 0, 2), c(11, 3, 0), c(11, 2, 1), c(11, 1, 2), c(12, 0, 3)),
            ContractKind.KALOOKI to listOf(c(9, 3, 0), c(10, 2, 1), c(11, 1, 2), c(12, 0, 3), c(12, 4, 0), c(13, 3, 1), c(14, 2, 2), c(15, 1, 3), c(16, 0, 4)),
            ContractKind.TELEFUNKEN to listOf(
                Contract(11, listOf(3), pure = true), Contract(11, listOf(3, 3)), Contract(11, listOf(4)), Contract(11, listOf(4, 4)),
                Contract(11, listOf(5)), Contract(11, listOf(5, 5)), Contract(11, listOf(3), listOf(7), goOut = true))
        )
    }
}

enum class ProgressiveKind { THREE_THIRTEEN, FIVE_STAR, PIFE }

/**
 * Whole-hand rummies: keep everything hidden until the entire hand melds. Three Thirteen and Five-Star grow from three to
 * thirteen cards with that rank wild; in Pife everybody but the winner loses a life.
 */
class WholeHandGame(s: GameSetup, private val kind: ProgressiveKind) : RummyBase(s) {
    private val pife = kind == ProgressiveKind.PIFE
    private val lives = Lives(s, if (pife) rule("lives", 5) else 1)
    private val size = if (pife) 9 else (s.dealNumber - 1) % 11 + 3
    private val vira: Card?
    private val wildRank: Int
    private val wildSuit: String?
    private val melds: MeldRules
    private var closer = -1
    private var left = 0

    override fun inPlay(seat: Int) = seat !in s.sittingOut && (!pife || lives.alive(seat))

    init {
        if (kind == ProgressiveKind.FIVE_STAR) {
            // Threes to Kings in five suits twice over, with six Aces standing in as the Jokers.
            var j = 0
            val cards = stock.mapNotNull { c -> if (c.rank == 14) (if (j < 6) c.copy(suit = "JOKER", rank = 15, code = "JK${++j}", displayName = "Joker") else null) else c.takeIf { it.rank >= 3 } }
            stock.clear()
            stock += cards
        }
        dealFrom(stock, size)
        vira = if (pife) stock.removeAt(stock.size - 1) else null
        // The Vira makes the next card of its suit wild.
        wildRank = vira?.let { if (it.rank == 14) 2 else it.rank + 1 } ?: size
        wildSuit = vira?.suit
        melds = MeldRules(distinctSuits = pife, maxRun = if (pife) 4 else 13, aceHigh = kind != ProgressiveKind.THREE_THIRTEEN, wild = { it.suit == "JOKER" || it.rank == wildRank && (wildSuit == null || it.suit == wildSuit) })
        discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer)
        if (pife) log("wildIs", vira!!)
    }

    private fun cost(c: Card) = when {
        c.suit == "JOKER" -> 50
        melds.wild(c) -> if (kind == ProgressiveKind.FIVE_STAR) 20 else pips(c)
        kind == ProgressiveKind.FIVE_STAR -> c.rank
        c.rank == 14 && rule("acesFifteen", false) -> 15
        else -> pips(c)
    }

    private val memo = HashMap<Set<Int>, Int>()
    private fun dead(cards: List<Card>) = memo.getOrPut(cards.mapTo(HashSet()) { it.id }) { melds.arrange(cards, 1500) { maxOf(1, cost(it)) }.second.sumOf { cost(it) } }
    private fun whole(cards: List<Card>) = dead(cards) == 0

    override fun options(seat: Int): List<Opt> {
        if (!drawn) return listOfNotNull(Opt("STOCK", Msg("drawStock"), strong = true), discard.lastOrNull()?.let { Opt("TAKE", Msg("takeCard", it)) })
        return hands[seat].flatMap { c ->
            // Going out is a choice, made with the discard that leaves the whole hand melded.
            if (closer < 0 && whole(hands[seat] - c)) listOf(Opt("OUT:${c.id}", Msg("goOutWith", c), listOf(c), button = true, strong = true), discardOpt(c)) else listOf(discardOpt(c))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "STOCK" -> { val c = draw() ?: return finish(); hands[seat] += c; drawn = true; log("drawsFromStock", SeatRef(seat)) }
            "TAKE" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; drawn = true; log("takesDiscard", SeatRef(seat), c) }
            else -> {
                toss(seat, opt.cards[0])
                drawn = false
                if (opt.id.startsWith("OUT")) {
                    closer = seat
                    left = liveSeats.size
                    log("goesOut", SeatRef(seat))
                    if (pife || !rule("finalTurns", true)) return finish()
                }
                if (closer >= 0 && --left <= 0) return finish()
                if (++turnsTaken > n * 80) return finish()
                turn = nextSeat(seat)
            }
        }
    }

    private fun finish() {
        over = true
        if (pife) {
            if (closer < 0) { log("noWinner"); return }
            for (x in liveSeats) if (x != closer) { lives.left[x]--; points[x] = -1; log(if (lives.alive(x)) "losesLife" else "isOut", SeatRef(x)) }
            champion = lives.survivor
            return
        }
        for (x in 0 until n) points[x] = if (x == closer) 0 else melds.arrange(hands[x], 6000) { maxOf(1, cost(it)) }.second.sumOf { cost(it) }
        if (s.dealNumber >= 11) crownBest()
    }

    override fun carryOut() = if (pife) lives.encode() else ""
    override val lowerWins get() = !pife
    override val target: Int? get() = null
    override fun status(viewer: Int) = if (closer >= 0) Msg("lastTurnOf", SeatRef(turn)) else if (vira != null) Msg("wildCardStatus", SeatRef(turn), SuitRef(vira.suit), RankRef(wildRank)) else Msg("wildRankStatus", SeatRef(turn), RankRef(wildRank))
    override fun rows(viewer: Int) = if (pife) (0 until n).map { SeatRow(it, emptyList(), Msg("livesLeft", lives.left[it])) } else emptyList()
    override fun reveal(seat: Int) = hands[seat].toList() to if (pife || hands[seat].isEmpty()) null else Msg("deadwoodNote", points[seat])

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "OUT" -> 1000.0
        "TAKE" -> discard.last().let { c -> if (melds.wild(c)) 50.0 else dead(hands[seat]) - hands[seat].minOf { dead(hands[seat] + c - it) } - 3.0 + melds.fit(c, hands[seat]) * 0.3 }
        "TOSS" -> opt.cards[0].let { c -> -dead(hands[seat] - c) * 1.0 - melds.fit(c, hands[seat]) * 0.8 + cost(c) * 0.05 }
        else -> 0.0
    }
}

/** Kowah: two threes of a kind and an identical pair, shown as "Checki", then wait for the pair's third twin. */
class KowahGame(s: GameSetup) : RummyBase(s) {
    private val twin = arrayOfNulls<Card>(n)
    /** A revealed or discarded card a waiting Player may claim. */
    private var shown: Card? = null
    private var shownBy = -1
    private var fromStock = false

    init {
        // Ace to nine of three suits and the pictures of clubs, four times over.
        val d = stock.filter { if (it.suit == "CLUBS") it.rank in 11..13 else low(it) <= 9 }
        stock.clear()
        stock += d
        dealFrom(stock, 8)
        turn = nextSeat(dealer)
    }

    override val recycle get() = false
    /** Only threes of a kind go together in Kowah. */
    override fun layOut(cards: List<Card>): HandLayout {
        val threes = cards.groupBy { it.rank }.values.flatMap { g -> g.chunked(3).filter { it.size == 3 } }
        return HandLayout(threes.map { MeldRules.Meld(false, it) }, cards - threes.flatten().toSet(), null)
    }
    private fun same(a: Card, b: Card) = a.rank == b.rank && a.suit == b.suit

    /** Pairs [hand] could show, when the other six cards are two threes of a kind. */
    private fun pairs(hand: List<Card>): List<Card> {
        if (hand.size != 8) return emptyList()
        return hand.groupBy { it.suit to it.rank }.values.filter { it.size >= 2 }.filter { g -> (hand - g.take(2).toSet()).groupBy { it.rank }.values.all { it.size % 3 == 0 } }.map { it[0] }
    }

    override fun options(seat: Int): List<Opt> {
        shown?.let { c -> return listOf(Opt("CLAIM", Msg("claimCard", c), strong = true), Opt("LET", Msg("pass"))) }
        if (!drawn) return listOfNotNull(Opt("STOCK", Msg("drawStock"), strong = true), discard.lastOrNull()?.let { Opt("TAKE", Msg("takeCard", it)) })
        return hands[seat].flatMap { c ->
            val p = if (twin[seat] == null) pairs(hands[seat] - c) else emptyList()
            listOf(discardOpt(c)) + p.map { Opt("CHECKI:${c.id}:${it.id}", Msg("sayChecki", it, c), listOf(c), button = true, strong = true) }
        }
    }

    private fun waiting(c: Card, but: Int) = (1 until n).map { (but + it) % n }.firstOrNull { x -> twin[x]?.let { same(it, c) } == true }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "STOCK" -> {
                val c = draw() ?: run { log("noWinner"); over = true; return }
                hands[seat] += c
                drawn = true
                if (twin[seat]?.let { same(it, c) } == true) return win(seat, 3, c)
                val open = twin.any { it != null }
                log(if (open) "drawsCard" else "drawsFromStock", SeatRef(seat), *(if (open) arrayOf<Any>(c) else emptyArray()))
                offer(c, seat, true)
            }
            "TAKE" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; drawn = true; log("takesDiscard", SeatRef(seat), c); if (twin[seat]?.let { same(it, c) } == true) win(seat, 2, c) }
            "CLAIM" -> { hands[shownBy].remove(shown!!); discard.remove(shown!!); hands[seat] += shown!!; win(seat, if (fromStock) 1 else 2, shown!!) }
            "LET" -> { val stockCard = fromStock; shown = null; if (stockCard) turn = shownBy else next(shownBy) }
            else -> {
                if (opt.id.startsWith("CHECKI")) {
                    twin[seat] = hands[seat].first { it.id == opt.id.substringAfterLast(':').toInt() }
                    log("saysChecki", SeatRef(seat), twin[seat]!!)
                }
                val c = opt.cards[0]
                toss(seat, c)
                // Breaking up the hand gives Checki back.
                if (twin[seat] != null && pairs(hands[seat]).none { same(it, twin[seat]!!) }) twin[seat] = null
                drawn = false
                if (!offer(c, seat, false)) next(seat)
            }
        }
    }

    private fun offer(c: Card, by: Int, stockCard: Boolean): Boolean {
        val x = waiting(c, by) ?: return false
        shown = c
        shownBy = by
        fromStock = stockCard
        turn = x
        return true
    }

    private fun next(x: Int) { drawn = false; turn = nextSeat(x) }
    private fun win(x: Int, times: Int, c: Card) {
        log("winsWith", SeatRef(x), c, times)
        for (y in 0 until n) if (y != x) { points[y] -= times; points[x] += times }
        over = true
    }

    override val target: Int? get() = null
    override fun rows(viewer: Int) = (0 until n).filter { twin[it] != null }.map { x -> SeatRow(x, hands[x].filter { same(it, twin[x]!!) }.take(2), Msg("checkiNote")) }
    private fun score(h: List<Card>): Double {
        val g = h.groupBy { it.rank }.values.map { it.size }.sortedDescending()
        val pair = h.groupBy { it.suit to it.rank }.values.any { it.size >= 2 }
        return g.take(3).sumOf { minOf(it, 3) * minOf(it, 3) * 1.0 } + (if (pair) 3 else 0) + if (pairs(h).isNotEmpty()) 40 else 0
    }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "CLAIM", "CHECKI" -> 500.0
        "TAKE" -> discard.last().let { c -> if (twin[seat]?.let { same(it, c) } == true) 500.0 else if (twin[seat] != null) -5.0 else hands[seat].maxOf { score(hands[seat] + c - it) } - score(hands[seat]) - 3.0 }
        "TOSS" -> score(hands[seat] - opt.cards[0]) - (if (twin[seat] != null && pairs(hands[seat] - opt.cards[0]).none { same(it, twin[seat]!!) }) 100 else 0)
        else -> 0.0
    }
}
