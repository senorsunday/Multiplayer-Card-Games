package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Durak: one Player is attacked, everybody else may throw in ranks already on the table, and the defender beats
 * every card or picks them all up. With transfers the defender may pass the attack on by adding its rank; the
 * [kyiv] way allows that even after some cards have been beaten, and a trump may be shown instead of played.
 */
class DurakGame(s: GameSetup, private val kyiv: Boolean) : TableGame(s) {
    private class Bout(val attack: Card, val by: Int, var beaten: Card? = null)

    private val stock = s.deck.toMutableList()
    private val trumpCard: Card
    private val trumpSuit: String
    private val table = mutableListOf<Bout>()
    private var attacker = 0
    private var defender = 0
    /** Most cards that may be thrown at this defender. */
    private var limit = 6
    private var taking = false
    private val done = BooleanArray(n)
    private val shownTrumps = HashSet<Int>()
    private var bouts = 0
    private val partners = rule("partners", false) && n % 2 == 0 && n > 2
    override val teams = if (partners) listOf((0 until n step 2).toList(), (1 until n step 2).toList()) else null

    init {
        // The bottom card of the stock names trumps and is drawn last.
        trumpCard = stock[0]
        trumpSuit = trumpCard.suit
        dealFrom(stock, 6)
        attacker = (0 until n).minBy { x -> hands[x].filter { it.suit == trumpSuit }.minOfOrNull { it.rank } ?: 99 }
        begin()
    }

    private fun alive(x: Int) = hands[x].isNotEmpty()
    private fun rival(a: Int, b: Int) = a != b && (!partners || a % 2 != b % 2)
    private fun begin() {
        table.clear()
        taking = false
        done.fill(false)
        shownTrumps.clear()
        defender = nextSeat(attacker) { alive(it) && rival(it, attacker) }
        setLimit()
        turn = attacker
    }
    private fun setLimit() { limit = minOf(if (bouts == 0 && rule("firstBoutFive", true)) 5 else 6, hands[defender].size + table.count { it.beaten != null }) }

    private fun beats(c: Card, a: Card) = if (c.suit == a.suit) c.rank > a.rank else c.suit == trumpSuit
    private val open get() = table.filter { it.beaten == null }
    private fun ranks() = table.flatMap { listOfNotNull(it.attack.rank, it.beaten?.rank) }.toSet()
    private fun room() = table.size < limit

    private fun target() = nextSeat(defender) { alive(it) && rival(it, defender) }
    private fun mayPass(c: Card, shown: Boolean): Boolean {
        if (!rule("durakPassingEnabled", kyiv) || taking || open.isEmpty()) return false
        if (!kyiv && table.any { it.beaten != null }) return false
        if (open.none { it.attack.rank == c.rank } || !kyiv && open.map { it.attack.rank }.distinct().size > 1) return false
        val next = target()
        if (next == defender || next == attacker && liveSeats.count { alive(it) } > 2 && partners) return false
        return open.size + (if (shown) 0 else 1) <= hands[next].size && table.size + (if (shown) 0 else 1) <= 6
    }

    override fun options(seat: Int): List<Opt> = buildList {
        val h = hands[seat]
        if (seat == defender) {
            for ((i, b) in table.withIndex()) if (b.beaten == null) for (c in h) if (beats(c, b.attack)) add(Opt("BEAT:$i:${c.id}", Msg("beatWith", b.attack, c), listOf(c), button = open.size > 1 || mayPass(c, false)))
            for (c in h) {
                if (mayPass(c, false)) add(Opt("PASS:${c.id}", Msg("transferWith", c), listOf(c), button = true))
                if (c.suit == trumpSuit && c.id !in shownTrumps && rule("showTrumpTransfers", kyiv) && mayPass(c, true)) add(Opt("SHOW:${c.id}", Msg("transferShowing", c), listOf(c), button = true))
            }
            add(Opt("TAKE", Msg("takeCards", table.size + table.count { it.beaten != null }), strong = true))
            return@buildList
        }
        val r = ranks()
        for (c in h) if (table.isEmpty() || c.rank in r && room()) add(Opt("ATTACK:${c.id}", Msg("attackWith", c), listOf(c), button = false))
        if (table.isNotEmpty()) add(Opt("DONE", Msg(if (taking || seat != attacker) "nothingToAdd" else "endAttack"), strong = true))
    }

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (seat == attacker && table.isEmpty()) (1..limit).toSet() else super.pickSizes(seat, listed)
    override fun picksOneRank(seat: Int) = true
    override fun match(seat: Int, cards: List<Card>): List<Opt> =
        // A lead may be several cards of one rank.
        if (seat == attacker && table.isEmpty() && cards.size in 2..limit && cards.map { it.rank }.distinct().size == 1) listOf(Opt("ATTACK", Msg("playCards", cards), cards, button = false)) else super.match(seat, cards)

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "ATTACK" -> {
                take(seat, opt.cards)
                for (c in opt.cards) { table += Bout(c, seat); log(if (table.size == 1) "attacksWith" else "throwsIn", SeatRef(seat), c) }
                done.fill(false)
                // While the defender is picking up, everyone else may still add cards.
                if (taking) askMore(seat, same = true) else turn = defender
            }
            "DONE" -> { done[seat] = true; askMore(seat, same = false) }
            "BEAT" -> {
                val b = table[p[1].toInt()]
                take(seat, opt.cards)
                b.beaten = opt.cards[0]
                log("beatsCard", SeatRef(seat), b.attack, opt.cards[0])
                if (open.isEmpty()) {
                    if (hands[seat].isEmpty() || !room()) return endBout()
                    done.fill(false)
                    askMore(attacker, same = true)
                }
            }
            "PASS", "SHOW" -> {
                if (p[0] == "PASS") { take(seat, opt.cards); table += Bout(opt.cards[0], seat) } else shownTrumps += opt.cards[0].id
                log(if (p[0] == "PASS") "transfersAttack" else "showsToTransfer", SeatRef(seat), opt.cards[0])
                attacker = seat
                defender = target()
                setLimit()
                turn = defender
            }
            "TAKE" -> {
                taking = true
                log("willTake", SeatRef(seat))
                done.fill(false)
                askMore(attacker, same = true)
            }
        }
    }

    /** Whoever can still add a card gets asked, the attacker first. */
    private fun askMore(from: Int, same: Boolean) {
        val start = if (same) 0 else 1
        if (room()) for (i in start until n + start) {
            val x = (from + i) % n
            if (x == defender || done[x] || !alive(x) || !rival(x, defender)) continue
            if (hands[x].none { it.rank in ranks() }) { done[x] = true; continue }
            turn = x
            return
        }
        endBout()
    }

    private fun endBout() {
        bouts++
        val cards = table.flatMap { listOfNotNull(it.attack, it.beaten) }
        if (taking) { hands[defender] += cards; log("takesCards", SeatRef(defender), cards.size) } else log("beatenOff", SeatRef(defender))
        // The attacker fills up first, then the others, the defender last.
        for (x in (0 until n).map { (attacker + it) % n }.filter { it != defender } + defender) while (hands[x].size < 6 && stock.isNotEmpty()) hands[x] += stock.removeAt(stock.size - 1)
        val left = (0 until n).filter { alive(it) }
        if (left.isEmpty() || (if (partners) left.map { it % 2 }.distinct().size == 1 else left.size == 1)) {
            over = true
            table.clear()
            if (left.isEmpty()) { log("nobodyIsFool"); return }
            for (x in 0 until n) if (if (partners) x % 2 == left[0] % 2 else x == left[0]) points[x] = -1
            log("isFool", SeatRef(left[0]))
            return
        }
        attacker = if (!taking && alive(defender)) defender else nextSeat(defender) { alive(it) }
        begin()
    }

    override val trump: String get() = trumpSuit
    override val unit get() = "wins"
    override fun table(viewer: Int) = (if (stock.isNotEmpty()) listOf(trumpCard) else emptyList()) + table.flatMap { listOfNotNull(it.attack, it.beaten) }
    override fun piles(viewer: Int) = (if (stock.isNotEmpty()) listOf(CardPile(listOf(trumpCard), Msg("pileTrump"))) else emptyList()) + table.map { CardPile(listOfNotNull(it.attack, it.beaten)) }
    override fun status(viewer: Int) = if (taking) Msg("durakTaking", SeatRef(defender), SeatRef(turn)) else if (turn == defender) Msg("durakDefends", SeatRef(turn), open.map { it.attack }) else Msg("durakAttacks", SeatRef(turn), SeatRef(defender))
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, table.filter { it.by == x }.map { it.attack }, if (alive(x)) Msg("cardCount", hands[x].size) else Msg("outNote")) }
    override val handOrder get() = HandOrder.ARRANGED
    override fun handView(viewer: Int) = hands[viewer].sortedWith(compareBy({ it.suit == trumpSuit }, { it.suit }, { it.rank }))

    private fun worth(c: Card) = c.rank + (if (c.suit == trumpSuit) 12 else 0)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val late = stock.size < n * 2
        return when (opt.id.substringBefore(':')) {
            "BEAT" -> 14.0 - worth(opt.cards[0]) * (if (late) 0.35 else 0.62) + table.size * 0.8 + (if (opt.cards[0].rank in ranks()) 0.8 else 0.0)
            "PASS" -> 15.0 - worth(opt.cards[0]) * 0.5
            "SHOW" -> 15.0
            "TAKE" -> 0.0
            "DONE" -> 0.0
            else -> {
                val c = opt.cards[0]
                val pairs = hands[seat].count { it.rank == c.rank }
                if (table.isEmpty()) 30.0 - worth(c) + pairs * 1.5 else (if (taking) 10.5 else 13.5) - worth(c) * (if (late) 0.7 else 1.0) + (if (hands[defender].size <= 2) 6 else 0)
            }
        }
    }
}

private fun durak(kyiv: Boolean) = GameSpec(packs = { _, _ -> 1 }, drops = setOf("mode", "initialHandSize", "kyivMidBoutTransfer", "proyiznyiTrumpPass"), houseRules = listOf(
    GameRules.flag("durakPassingEnabled", kyiv, "Transfers", "The defender may add a card of the attacking rank and pass the whole attack to the next Player."),
    GameRules.flag("showTrumpTransfers", kyiv, "Show A Trump To Transfer", "A trump of the attacking rank may be shown instead of played, once in each attack."),
    GameRules.flag("firstBoutFive", true, "Five In The First Attack", "At most five cards may be thrown in the first attack of a Deal."),
    GameRules.flag("partners", false, "Partners", "With four or six Players, opposite Seats play together and do not attack each other."))) { DurakGame(it, kyiv) }

internal val durakGames: Map<String, GameSpec> = mapOf("durak" to durak(false), "perevodnoy-durak-kyiv" to durak(true))
