package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.model.HouseRuleSpec
import kotlin.random.Random

/**
 * What the cards of one matching game do. Everything here is about a card on its own; [MatchGame] knows how the
 * effects play out.
 */
class CardPowers(
    /** Cards that may be played on anything and then name a suit. */
    val wild: (Card) -> Boolean = { false },
    /** A wild card that may not be played on its own kind. */
    val wildOnWild: Boolean = true,
    /** Cards the next Player has to pick up. */
    val draws: (Card) -> Int = { 0 },
    val skips: (Card) -> Boolean = { false },
    val again: (Card) -> Boolean = { false },
    val reverses: (Card) -> Boolean = { false },
    /** Answers a pick-up without adding to it: the penalty is gone. */
    val blocks: (Card, top: Card) -> Boolean = { _, _ -> false },
    /** Sends the pick-up to the Player before instead of the next one. */
    val backward: (Card) -> Boolean = { false },
    /** Asks for a rank instead of a suit. */
    val demands: (Card) -> Boolean = { false },
    /** Has to be covered at once by a card of its suit or rank. */
    val needsCover: (Card) -> Boolean = { false },
    /** Everybody else picks up one card. */
    val market: (Card) -> Boolean = { false },
    /** Jokers and the like: fit on anything and leave the next Player free. */
    val free: (Card) -> Boolean = { false },
    /** Cards with which nobody may go out. */
    val noFinish: (Card) -> Boolean = { false },
    /** Its Player swaps hands with somebody. */
    val swaps: (Card) -> Boolean = { false },
    /** All hands move on by one Seat. */
    val rotates: (Card) -> Boolean = { false }
)

/** How a matching game is dealt, talked and scored. */
class MatchStyle(
    val powers: CardPowers,
    val hand: (Int) -> Int = { 7 },
    val worth: (Card) -> Int,
    /** Several cards of one rank may go down together. */
    val multi: Boolean = false,
    /** Skips can be answered with another skip card and add up. */
    val stackSkips: Boolean = false,
    /** Cards drawn when the last card was not announced; 0 for games without an announcement. */
    val callPenalty: Int = 0,
    /** The announcement is due a turn early, and without it nobody may go out. */
    val callFirst: Boolean = false,
    /** Everybody keeps their own leftover points (low score wins) instead of the winner taking them all. */
    val penalties: Boolean = false,
    /** Going over the target knocks a Player out and the last one left wins. */
    val knockout: Boolean = false,
    /** A Player with this many cards is out of the Deal. */
    val bust: Int = 0,
    /** Going out is worth one win, whatever the others are left with. */
    val countsWins: Boolean = false
)

enum class MatchKind { EIGHTS, HOLLYWOOD, OCHO, SHIFT, SWITCH, MAU, WHOT, KADI, AGONIA, MACAU, MATATU, INTER, TUTI, CHAHAR, ONE_CARD, BRIDGE, BUILT }

private fun styleOf(kind: MatchKind, s: GameSetup): MatchStyle {
    fun on(key: String, default: Boolean) = s.rules.boolRule(key, default)
    fun courts(eight: Int, ace: Int = 1) = { c: Card -> if (c.rank == 8) eight else if (c.rank == 14) ace else minOf(c.rank, 10) }
    return when (kind) {
        MatchKind.EIGHTS -> MatchStyle(CardPowers(
            wild = { it.rank == 8 },
            draws = { if (it.rank == 2 && on("twosDrawTwo", false)) 2 else 0 },
            skips = { it.rank == 12 && on("queensSkip", false) },
            reverses = { it.rank == 14 && on("acesReverse", false) }), hand = { if (it == 2) 7 else 5 }, worth = courts(50))
        MatchKind.HOLLYWOOD -> MatchStyle(CardPowers(wild = { it.rank == 8 }), hand = { if (it == 2) 7 else 5 }, worth = courts(20, 15))
        MatchKind.OCHO -> MatchStyle(CardPowers(wild = { it.rank == 8 }, draws = { if (it.rank == 2) 2 else 0 }, skips = { it.rank == 11 }, reverses = { it.rank == 14 }),
            worth = courts(50), callPenalty = 2)
        MatchKind.SHIFT -> MatchStyle(CardPowers(
            wild = { it.suit == "WILD" },
            draws = { when (it.attr("action")) { "DRAW_2" -> 2; "WILD_DRAW_4" -> 4; else -> 0 } },
            skips = { it.attr("action") == "SKIP" }, reverses = { it.attr("action") == "REVERSE" },
            swaps = { it.rank == 7 && it.suit != "WILD" && on("sevenSwapHands", false) }, rotates = { it.rank == 0 && on("zeroRotateHands", false) }),
            worth = { if (it.suit == "WILD") 50 else if (it.rank >= 10) 20 else it.rank }, callPenalty = 2)
        MatchKind.SWITCH -> MatchStyle(CardPowers(
            wild = { it.rank == 14 },
            draws = { if (it.rank == 2) 2 else if (it.rank == 11 && !isRed(it)) 5 else 0 },
            blocks = { c, top -> c.rank == 11 && isRed(c) && top.rank == 11 },
            skips = { it.rank == 8 }, reverses = { it.rank == 13 }), worth = courts(10), callPenalty = 2)
        MatchKind.MAU -> MatchStyle(CardPowers(wild = { it.rank == 11 }, wildOnWild = false, draws = { if (it.rank == 7) 2 else 0 }, skips = { it.rank == 8 }),
            hand = { 5 }, worth = { when (it.rank) { 11 -> 20; 14 -> 11; 10 -> 10; 13 -> 4; 12 -> 3; else -> 0 } }, callPenalty = 1, penalties = true)
        MatchKind.WHOT -> MatchStyle(CardPowers(
            wild = { it.rank == 20 }, draws = { when (it.rank) { 2 -> 2; 5 -> 3; else -> 0 } },
            skips = { it.rank == 8 }, again = { it.rank == 1 }, market = { it.rank == 14 }),
            hand = { 5 }, worth = { if (it.suit == "STARS") it.rank * 2 else it.rank }, callPenalty = 2, penalties = true)
        MatchKind.KADI -> MatchStyle(CardPowers(
            wild = { it.rank == 14 }, draws = { if (it.suit == "JOKER") 5 else if (it.rank in 2..3) it.rank else 0 },
            blocks = { c, _ -> c.rank == 14 }, skips = { it.rank == 11 }, reverses = { it.rank == 13 },
            needsCover = { it.rank == 12 || it.rank == 8 }, free = { it.suit == "JOKER" },
            noFinish = { it.suit == "JOKER" || it.rank in setOf(2, 3, 8, 11, 12, 13, 14) }),
            hand = { 4 }, worth = { if (it.suit == "JOKER") 50 else pips(it) }, multi = true, callFirst = true)
        MatchKind.AGONIA -> MatchStyle(CardPowers(wild = { it.rank == 14 }, wildOnWild = false, draws = { if (it.rank == 7) 2 else 0 }, again = { it.rank == 8 }, skips = { it.rank == 9 }),
            worth = { if (it.rank == 14) 11 else pips(it) }, penalties = true)
        MatchKind.MACAU -> MatchStyle(CardPowers(
            wild = { it.rank == 14 }, draws = { if (it.rank in 2..3) it.rank else if (it.rank == 13 && it.suit in setOf("HEARTS", "SPADES")) 5 else 0 },
            backward = { it.rank == 13 && it.suit == "SPADES" }, skips = { it.rank == 4 }, demands = { it.rank == 11 }),
            hand = { 5 }, worth = { pips(it) }, multi = true, stackSkips = true, callPenalty = 5)
        MatchKind.MATATU -> MatchStyle(CardPowers(wild = { it.rank == 14 }, draws = { if (it.rank == 2) 2 else 0 }, skips = { it.rank == 11 || it.rank == 8 }),
            worth = { when (it.rank) { 14 -> 15; 2 -> 20; else -> it.rank } })
        MatchKind.INTER -> MatchStyle(CardPowers(wild = { it.rank == 11 }, draws = { if (it.rank == 7) 2 else 0 }, skips = { it.rank == 14 }),
            hand = { 5 }, worth = { if (it.rank == 11) 20 else if (it.rank == 14) 11 else pips(it) }, penalties = true, knockout = true)
        MatchKind.TUTI -> MatchStyle(CardPowers(wild = { it.rank == 7 }, draws = { if (it.rank == 2) 2 else 0 }, skips = { it.rank == 1 }), hand = { 4 }, worth = { it.rank })
        MatchKind.CHAHAR -> MatchStyle(CardPowers(wild = { it.rank == 11 }, draws = { if (it.rank == 7) 2 else 0 }, again = { it.rank == 8 }, skips = { it.rank == 14 }, reverses = { it.rank == 10 }),
            hand = { 5 }, worth = { pips(it) }, callPenalty = 2)
        MatchKind.ONE_CARD -> MatchStyle(CardPowers(
            wild = { it.rank == 7 && it.suit != "JOKER" }, wildOnWild = true,
            draws = { if (it.suit == "JOKER") (if (it.rank == 15) 7 else 5) else if (it.rank == 2) 2 else if (it.rank == 14) (if (it.suit == "SPADES") 5 else 3) else 0 },
            blocks = { c, top -> c.rank == 3 && (c.suit == top.suit || top.suit == "JOKER") }, skips = { it.rank == 11 }, reverses = { it.rank == 12 }, again = { it.rank == 13 },
            free = { it.suit == "JOKER" }), hand = { if (it <= 4) 7 else 5 }, worth = { if (it.suit == "JOKER") 20 else pips(it) }, callPenalty = 1, bust = 20)
        MatchKind.BRIDGE -> MatchStyle(CardPowers(
            wild = { it.rank == 12 }, draws = { when { it.rank == 7 -> 2; it.rank == 8 -> 1; it.rank == 13 && it.suit == "SPADES" -> 4; else -> 0 } },
            skips = { it.rank == 14 }, needsCover = { it.rank == 6 }), hand = { if (it > 4) 4 else 5 },
            worth = { when (it.rank) { 11 -> 2; 12 -> if (it.suit == "SPADES") 40 else 20; 13 -> 4; 14 -> 11; 10 -> 10; else -> 0 } }, penalties = true, knockout = true)
        MatchKind.BUILT -> builtMatchStyle(s)
    }
}

/**
 * Match the top card's suit or rank and get rid of your cards. The cards' powers, the announcement of the last
 * card and the scoring come from the game's own [MatchStyle].
 */
class MatchGame(s: GameSetup, private val kind: MatchKind) : TableGame(s) {
    private val style = styleOf(kind, s)
    private val p = style.powers
    private val goal = rule("matchTarget", 0)
    private val stock = s.deck.toMutableList()
    private val pile = mutableListOf<Card>()
    private val suits = s.deck.map { it.suit }.filter { it != "JOKER" && it != "WILD" && it != "WILD_SYMBOL" }.distinct().sorted()
    private var suit: String? = null
    private var dir = 1
    /** Cards waiting to be picked up by whoever is to play. */
    private var pending = 0
    /** Turns waiting to be missed by whoever is to play (Macau). */
    private var frozen = 0
    private val missing = IntArray(n)
    private var demand: Int? = null
    private var demandLeft = 0
    private var naming: Card? = null
    private var ranking = false
    private var covering = false
    private var drew = false
    private val said = BooleanArray(n)
    private val bust = BooleanArray(n)
    /** Color Shift: who played a Wild +4, and whether they held the colour it covered. */
    private var bluff: Pair<Int, Boolean>? = null
    private var swapping = false
    private var bridge = false
    private var turns = 0
    /** Matatu: the suit whose Seven ends the round. */
    private var cutter: Card? = null

    override fun inPlay(seat: Int) = seat !in s.sittingOut && !bust[seat] && !(style.knockout && goal > 0 && s.scores[seat] > goal)

    init {
        dealFrom(stock, rule("initialHandSize", 0).takeIf { it > 0 } ?: style.hand((0 until n).count { inPlay(it) }))
        if (kind == MatchKind.MATATU) cutter = stock.first { it.rank != 7 }.also { stock.remove(it) }
        // The first card up is always a plain one.
        val first = stock.lastOrNull { plain(it) } ?: stock.last()
        stock.remove(first)
        pile += first
        suit = first.suit
        turn = nextSeat(dealer)
        // The dealer's turned card counts as played in the Bridge family.
        if (kind == MatchKind.BRIDGE) log("turnsUpCard", first)
    }

    private fun plain(c: Card) = !p.wild(c) && p.draws(c) == 0 && !p.skips(c) && !p.again(c) && !p.reverses(c) && !p.demands(c) && !p.needsCover(c) && !p.market(c) && !p.free(c)
    private val stacking get() = rule("stackDrawPenalties", kind != MatchKind.SHIFT)
    private val top get() = pile.last()

    private fun fits(c: Card): Boolean {
        if (pending > 0) {
            if (p.blocks(c, top)) return true
            if (!stacking || p.draws(c) == 0) return false
            return when (kind) {
                MatchKind.SHIFT -> c.attr("action") == "WILD_DRAW_4" || c.attr("action") == top.attr("action")
                // An attack is answered by one at least as strong.
                MatchKind.ONE_CARD -> p.draws(c) >= p.draws(top) && (p.free(c) || p.free(top) || c.rank == top.rank || c.suit == suit)
                MatchKind.KADI -> p.free(c) || p.free(top) || c.rank == top.rank || c.suit == suit
                MatchKind.MACAU -> c.rank == top.rank || c.suit == suit
                MatchKind.BUILT -> true
                MatchKind.WHOT, MatchKind.SWITCH -> c.rank == top.rank
                else -> c.rank == top.rank
            }
        }
        if (frozen > 0) return p.skips(c)
        if (covering) return c.suit == top.suit || c.rank == top.rank || p.free(c) || kind == MatchKind.BRIDGE && p.wild(c)
        demand?.let { d -> return c.rank == d || p.demands(c) && c.rank == top.rank }
        if (p.free(c) || suit == null) return true
        if (p.wild(c)) return p.wildOnWild || !p.wild(top)
        return c.suit == suit || c.rank == top.rank && !p.wild(top)
    }

    private fun mayFinish(x: Int, c: Card) = !p.noFinish(c) && (!style.callFirst || said[x])
    private fun mayPlay(x: Int, cards: List<Card>): Boolean {
        if (!fits(cards[0])) return false
        if (cards.size > 1 && (!style.multi || cards.map { it.rank }.distinct().size > 1 || cards.any { p.wild(it) || p.free(it) })) return false
        return cards.size < hands[x].size || mayFinish(x, cards.last())
    }

    private fun play(cards: List<Card>) = Opt("PLAY", if (cards.size == 1) Msg("playCard", cards[0]) else Msg("playCards", cards), cards, button = false)

    override fun mayAct(seat: Int) = seat == turn || jumps(seat).isNotEmpty()
    private fun jumps(x: Int): List<Card> = if (kind != MatchKind.SHIFT || over || x == turn || !rule("jumpInEnabled", false) || naming != null || swapping || pending > 0 || bluff != null || drew) emptyList()
        else hands[x].filter { it.suit == top.suit && it.rank == top.rank && it.suit != "WILD" }

    override fun options(seat: Int): List<Opt> {
        if (seat != turn) return jumps(seat).map { Opt("JUMP", Msg("jumpIn", it), listOf(it), button = true) }
        if (naming != null) return suits.map { Opt("SUIT:$it", Msg("nameSuit", SuitRef(it))) }
        if (ranking) return (5..10).map { Opt("RANK:$it", Msg("demandRank", RankRef(it))) } + Opt("RANK:0", Msg("demandNothing"))
        if (swapping) return (0 until n).filter { it != seat && inPlay(it) }.map { Opt("SWAP:$it", Msg("swapHandsWith", SeatRef(it))) }
        return buildList {
            if (bluff != null && pending > 0) add(Opt("CHALLENGE", Msg("challengeWild")))
            for (c in hands[seat]) if (mayPlay(seat, listOf(c))) add(play(listOf(c)))
            if (style.multi) for (g in hands[seat].groupBy { it.rank }.values) for (k in 2..g.size) for (first in g) (listOf(first) + (g - first).take(k - 1)).let { if (mayPlay(seat, it)) add(play(it)) }
            if (!said[seat] && calls() && (hands[seat].size == 2 || style.callFirst && hands[seat].size in 1..4)) add(Opt("SAY", Msg("sayLastCard"), strong = true))
            if (bridge) add(Opt("BRIDGE", Msg("callBridge")))
            when {
                pending > 0 -> add(Opt("DRAW", Msg("pickUpCards", pending), strong = true))
                frozen > 0 -> add(Opt("MISS", Msg("missTurns", frozen), strong = true))
                drew && !untilFits() || stock.isEmpty() && pile.size < 2 -> add(Opt("PASS", Msg("pass"), strong = true))
                untilFits() && any { it.id == "PLAY" } && kind != MatchKind.BRIDGE -> add(Opt("DRAW", Msg("drawStock")))
                else -> add(Opt("DRAW", Msg("drawStock"), strong = true))
            }
        }
    }
    private fun calls() = style.callPenalty > 0 || style.callFirst
    /** Drawing goes on until something fits: always for a cover in Bridge, by house rule elsewhere. */
    private fun untilFits() = kind == MatchKind.BRIDGE && covering || rule("drawUntilPlayable", kind == MatchKind.EIGHTS || kind == MatchKind.HOLLYWOOD)

    override fun picksOneRank(seat: Int) = true
    override fun match(seat: Int, cards: List<Card>) = if (cards.size > 1 && seat == turn && naming == null && !ranking && !swapping) {
        // The card that fits goes down first and the last one names what follows.
        val order = cards.firstOrNull { fits(it) }?.let { f -> listOf(f) + (cards - f) }
        if (order != null && mayPlay(seat, order)) listOf(play(order)) else emptyList()
    } else super.match(seat, cards)

    private fun draw(x: Int, k: Int): Int {
        var got = 0
        repeat(k) {
            if (stock.isEmpty()) {
                // In Whot an empty market ends the game; everywhere else the pile is turned over.
                if (kind == MatchKind.WHOT || pile.size < 2) return got
                val t = pile.removeAt(pile.size - 1)
                stock += pile.shuffled(s.rng)
                pile.clear()
                pile += t
            }
            hands[x] += stock.removeAt(stock.size - 1)
            got++
        }
        if (got > 0) said[x] = false
        return got
    }

    override fun apply(seat: Int, opt: Opt) {
        val v = opt.id.substringAfter(':')
        when (opt.id.substringBefore(':')) {
            "SAY" -> { said[seat] = true; log("saysLastCard", SeatRef(seat)); return }
            "SUIT" -> { suit = v; naming.let { naming = null; log("namesSuit", SeatRef(seat), SuitRef(v)); after(seat, listOf(it!!)) } }
            "RANK" -> {
                ranking = false
                demand = v.toInt().takeIf { it > 0 }
                demandLeft = liveSeats.size
                demand?.let { log("demandsRank", SeatRef(seat), RankRef(it)) }
                advance(seat, 1)
            }
            "SWAP" -> {
                val o = v.toInt()
                val mine = hands[seat].toList()
                hands[seat].clear(); hands[seat] += hands[o]
                hands[o].clear(); hands[o] += mine
                swapping = false
                log("swapsHands", SeatRef(seat), SeatRef(o))
                advance(seat, 1)
            }
            "CHALLENGE" -> {
                val (by, guilty) = bluff!!
                bluff = null
                if (guilty) { draw(by, 4); log("bluffCaught", SeatRef(by), 4); pending = 0 } else { val k = draw(seat, pending + 2); log("challengeFails", SeatRef(seat), k); pending = 0; advance(seat, 1) }
            }
            "BRIDGE" -> { log("callsBridge", SeatRef(seat)); finish(null) }
            "MISS" -> { missing[seat] = frozen - 1; log("missesTurn", SeatRef(seat)); frozen = 0; advance(seat, 1) }
            "PASS" -> { log("passes", SeatRef(seat)); if (stock.isEmpty() && pile.size < 2 && ++stuck >= n * 2) return finish(null); if (covering) covering = false; advance(seat, 1) }
            "DRAW" -> {
                if (pending > 0) {
                    val k = draw(seat, pending)
                    log("picksUp", SeatRef(seat), k)
                    pending = 0
                    bluff = null
                    if (empty(k == 0)) return
                    if (checkBust(seat)) return
                    // One Card and Agonia let nobody play after picking up; nor does any other game here.
                    return advance(seat, 1)
                }
                val k = draw(seat, 1)
                log("drawsFromStock", SeatRef(seat))
                if (empty(k == 0)) return
                if (checkBust(seat)) return
                drew = true
                if (kind == MatchKind.WHOT) return advance(seat, 1)
            }
            "JUMP" -> { log("jumpsIn", SeatRef(seat)); turn = seat; put(seat, opt.cards) }
            else -> put(seat, opt.cards)
        }
    }
    private var stuck = 0
    /** The card the latest play went onto. */
    private var under: Card = pile.last()

    private fun empty(none: Boolean): Boolean {
        if (kind != MatchKind.WHOT || !none && stock.isNotEmpty()) return false
        log("marketEmpty")
        finish(null)
        return true
    }

    private fun checkBust(x: Int): Boolean {
        if (style.bust == 0 || hands[x].size < style.bust) return false
        bust[x] = true
        log("bustsOut", SeatRef(x), hands[x].size)
        if (liveSeats.size == 1) { finish(liveSeats[0]); return true }
        stock += hands[x].shuffled(s.rng)
        hands[x].clear()
        advance(x, 1)
        return true
    }

    private fun put(seat: Int, cards: List<Card>) {
        val before = suit
        val c = cards.last()
        val held = hands[seat].any { it !in cards && it.suit == before }
        val answered = pending > 0
        take(seat, cards)
        // Kept now, because a penalty draw further down can turn the pile over into the stock.
        under = pile.last()
        val prior = if (cards.size > 1) cards[cards.size - 2] else under
        pile += cards
        stuck = 0
        covering = false
        log(if (cards.size == 1) "playsCard" else "playsCards", SeatRef(seat), if (cards.size == 1) c else cards)
        if (demand != null && c.rank != demand) { demand = null }
        suit = if (p.free(c)) null else if (p.wild(c)) before else c.suit
        bluff = if (c.attr("action") == "WILD_DRAW_4") seat to held else null
        bridge = false
        // Four of a rank in a row lets whoever finished the set stop the Deal.
        if (kind == MatchKind.BRIDGE && rule("bridgeCall", true) && pile.size >= 4 && pile.takeLast(4).all { it.rank == c.rank }) bridge = true
        if (calls() && !style.callFirst && hands[seat].size == 1 && !said[seat]) { val k = draw(seat, style.callPenalty); log("forgotLastCard", SeatRef(seat), k) }
        if (kind == MatchKind.MATATU && c.rank == 7 && c.suit == cutter!!.suit && hands[seat].sumOf { style.worth(it) } <= rule("cutLimit", 25)) { log("cutsRound", SeatRef(seat)); return finish(null) }
        if (hands[seat].isEmpty()) {
            if (p.draws(c) > 0 && kind in setOf(MatchKind.SHIFT, MatchKind.BRIDGE)) { val o = nextSeat(seat, dir); val k = draw(o, pending + p.draws(c)); log("picksUp", SeatRef(o), k) }
            // A card that makes its player go again can't be the last one in these two games.
            val again = p.again(c) && (kind == MatchKind.AGONIA || kind == MatchKind.ONE_CARD)
            if (!p.needsCover(c) && !again) return finish(seat)
        }
        if (p.wild(c) && !(answered && p.blocks(c, prior))) { naming = c; return }
        after(seat, cards)
    }

    /** Works out what the played [cards] do to the table. */
    private fun after(seat: Int, cards: List<Card>) {
        val c = cards.last()
        val was = pending
        if (was > 0 && p.blocks(c, under)) { pending = 0; suit = if (kind == MatchKind.KADI) pile.dropLast(cards.size).lastOrNull { !p.free(it) }?.suit else c.suit; log("blocksPenalty", SeatRef(seat)); return advance(seat, 1) }
        if (p.needsCover(c)) { covering = true; drew = false; return }
        if (p.demands(c)) { ranking = true; return }
        if (p.swaps(c)) { swapping = true; return }
        if (p.rotates(c)) {
            val seats = liveSeats
            val old = seats.associateWith { hands[it].toList() }
            for (x in seats) nextSeat(x, dir).let { hands[it].clear(); hands[it] += old.getValue(x) }
            log("rotatesHands")
        }
        if (p.market(c)) { for (x in liveSeats) if (x != seat) draw(x, 1); log("generalMarket"); if (empty(false)) return; drew = false; turnOver(); return }
        pending += cards.sumOf { p.draws(it) }
        if (cards.count { p.reverses(it) } % 2 == 1) { dir = -dir; log("directionTurns") }
        val twoLeft = liveSeats.size == 2
        val back = p.backward(c)
        when {
            back -> { advance(seat, 1, -dir); return }
            style.stackSkips && p.skips(c) -> { frozen += cards.size; advance(seat, 1) }
            cards.any { p.again(it) } || twoLeft && cards.count { p.reverses(it) } % 2 == 1 && kind in setOf(MatchKind.SHIFT, MatchKind.KADI) -> { drew = false; turnOver() }
            p.skips(c) -> { var x = seat; repeat(cards.size) { x = nextSeat(x, dir); log("skipped", SeatRef(x)) }; advance(seat, 1 + cards.size) }
            else -> advance(seat, 1)
        }
    }

    private fun turnOver() { if (++turns > n * 120) { log("noWinner"); finish(null) } }

    private fun advance(seat: Int, steps: Int, way: Int = dir) {
        drew = false
        covering = false
        turn = seat
        repeat(steps) { turn = nextSeat(turn, way) }
        if (demand != null && --demandLeft < 0) demand = null
        // Turns still owed from an earlier Four are sat out without a choice.
        var guard = 0
        while (missing[turn] > 0 && pending == 0 && guard++ < n * 8) { missing[turn]--; log("missesTurn", SeatRef(turn)); turn = nextSeat(turn, dir) }
        if (guard > 0) frozen = 0
        turnOver()
    }

    private fun left(x: Int) = hands[x].sumOf { style.worth(it) }

    /** Settles the Deal; without a [winner] the lowest count left takes it. */
    private fun finish(winner: Int?) {
        if (over) return
        over = true
        val seats = (0 until n).filter { it !in s.sittingOut && !(style.knockout && goal > 0 && s.scores[it] > goal) }
        val w = winner ?: seats.filter { !bust[it] }.minBy { left(it) }
        log(if (winner != null) "goesOut" else "lowestCount", SeatRef(w))
        when {
            style.penalties -> {
                for (x in seats) points[x] = left(x)
                val c = top
                if (kind == MatchKind.BRIDGE && winner != null && c.rank == 12) { points[w] = -style.worth(c); log("bonusScored", c, points[w]) }
                // Going out with a Jack is "Mau-Mau" and doubles what everybody else is left with.
                if (kind == MatchKind.MAU && winner != null && c.rank == 11) {
                    log("mauMau", SeatRef(w))
                    for (x in seats) points[x] = counted(x, points[x], 2)
                }
                if (style.knockout && goal > 0) {
                    for (x in seats) {
                        if (kind == MatchKind.BRIDGE && s.scores[x] + points[x] == goal) { points[x] = -s.scores[x]; log("exactlyBack", SeatRef(x), goal) }
                        if (s.scores[x] + points[x] > goal) log("isOut", SeatRef(x))
                    }
                    val still = seats.filter { s.scores[it] + points[it] <= goal }
                    if (still.size == 1) champion = still[0] else if (still.isEmpty()) crownBest(seats)
                }
            }
            kind == MatchKind.HOLLYWOOD -> hollywood(w, seats.sumOf { left(it) } - left(w))
            unit == "wins" -> points[w] = 1
            else -> points[w] = seats.sumOf { left(it) } - left(w)
        }
    }

    /** Three columns: a first win counts in one, a second in two, later ones in all three; a full column closes. */
    private var columns = s.carry.split(";").mapNotNull { r -> r.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }?.toIntArray() }.takeIf { it.size == n } ?: List(n) { IntArray(4) }
    private fun hollywood(w: Int, k: Int) {
        val open = (1..3).filter { col -> columns.none { it[col] >= goal } }
        columns[w][0]++
        for (col in open) if (columns[w][0] >= col) { columns[w][col] += k; points[w] += k; log("columnScore", SeatRef(w), k, col) }
        if ((1..3).all { col -> columns.any { it[col] >= goal } }) crownBest { x -> (1..3).count { columns[x][it] >= goal } * 100_000 + s.scores[x] + points[x] }
    }
    override fun carryOut() = if (kind == MatchKind.HOLLYWOOD) columns.joinToString(";") { it.joinToString(",") } else ""

    override val unit get() = if (style.countsWins || kind in setOf(MatchKind.TUTI, MatchKind.CHAHAR, MatchKind.KADI, MatchKind.MACAU, MatchKind.ONE_CARD, MatchKind.SWITCH)) "wins" else "pts"
    override val lowerWins get() = style.penalties
    override val target: Int? get() = if (style.knockout || kind == MatchKind.HOLLYWOOD) null else goal.takeIf { it > 0 }

    override fun table(viewer: Int) = pile.takeLast(3) + listOfNotNull(cutter)
    override fun piles(viewer: Int) = listOfNotNull(CardPile(pile.takeLast(3)), cutter?.let { CardPile(listOf(it), Msg("pileTurnedUp")) })
    override fun status(viewer: Int): Msg = when {
        naming != null || ranking || swapping -> Msg("choosing", SeatRef(turn))
        pending > 0 -> Msg("pickUpStatus", SeatRef(turn), pending)
        frozen > 0 -> Msg("frozenStatus", SeatRef(turn), frozen)
        demand != null -> Msg("demandStatus", SeatRef(turn), RankRef(demand!!))
        covering -> Msg("coverStatus", SeatRef(turn), top)
        suit != null -> Msg("suitStatus", SeatRef(turn), SuitRef(suit!!))
        else -> Msg("turnOf", SeatRef(turn))
    }
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { x -> SeatRow(x, emptyList(), if (!inPlay(x)) Msg("outNote") else if (said[x]) Msg("lastCardNote", hands[x].size) else Msg("cardCount", hands[x].size)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to Msg("handCounts", left(seat).toString())

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val h = hands[seat]
        return when (opt.id.substringBefore(':')) {
            "SAY" -> if (style.callFirst && h.size > 2) (if (h.map { it.rank }.distinct().size <= 2) 60.0 else -60.0) else if (rng.nextInt(30) == 0) -80.0 else 60.0
            "SUIT" -> h.count { it.suit == opt.id.substringAfter(':') } * 1.0
            "RANK" -> h.count { it.rank == opt.id.substringAfter(':').toInt() } * 2.0 + (if (opt.id == "RANK:0") 0.5 else 0.0)
            "SWAP" -> -hands[opt.id.substringAfter(':').toInt()].size.toDouble()
            "CHALLENGE" -> rng.nextDouble() - 0.8 + 0.01
            "BRIDGE" -> 14.0 - left(seat)
            "PLAY", "JUMP" -> {
                val c = opt.cards.last()
                val rest = h.filter { it !in opt.cards }
                val near = hands[nextSeat(seat, dir)].size
                20.0 + opt.cards.size * 3 + rest.count { it.suit == c.suit } * 0.5 + style.worth(c) * 0.06 +
                    (if (p.wild(c) || p.free(c)) -4.0 else 0.0) + (if (p.draws(c) > 0 || p.skips(c)) (if (near <= 2) 4.0 else -0.5) else 0.0) +
                    (if ((p.needsCover(c) || rest.isEmpty() && p.again(c) && kind in setOf(MatchKind.AGONIA, MatchKind.ONE_CARD)) && rest.none { it.suit == c.suit || it.rank == c.rank }) -8.0 else 0.0)
            }
            "MISS", "DRAW" -> 1.0
            else -> 0.0
        }
    }
    // Even beginners seldom forget what everybody at the table is shouting.
    override fun slip(seat: Int, rng: Random): Opt = options(seat).firstOrNull { it.id == "SAY" && rng.nextInt(4) > 0 } ?: super.slip(seat, rng)
}

/**
 * Sampen: two packs. A card is turned, whoever holds its exact twin throws it and puts out any card of their own
 * as the next one to match.
 */
class SampenGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val pile = mutableListOf<Card>()
    private var turned: Card? = null
    init { dealFrom(stock, rule("initialHandSize", 7)); turn = nextSeat(dealer); flip() }

    private fun twin(x: Int) = turned?.let { t -> hands[x].firstOrNull { it.suit == t.suit && it.rank == t.rank } }

    /** Turns cards until somebody holds the twin. */
    private fun flip() {
        while (stock.isNotEmpty()) {
            val c = stock.removeAt(stock.size - 1)
            pile += c
            turned = c
            log("turnsUpCard", c)
            val x = (0 until n).map { (turn + it) % n }.firstOrNull { twin(it) != null }
            if (x != null) { turn = x; return }
        }
        val least = hands.minOf { it.size }
        val best = (0 until n).filter { hands[it].size == least }
        for (x in best) points[x] = 1
        log("fewestCards", best.map { SeatRef(it) })
        over = true
    }

    override fun options(seat: Int): List<Opt> = twin(seat)?.let { listOf(Opt("TWIN", Msg("throwTwin", it), listOf(it), button = true, strong = true)) }
        ?: hands[seat].map { Opt("NEXT:${it.id}", Msg("putOut", it), listOf(it), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        take(seat, opt.cards)
        pile += opt.cards
        log(if (opt.id == "TWIN") "throwsTwin" else "putsOut", SeatRef(seat), opt.cards[0])
        if (hands[seat].isEmpty()) { points[seat] = 1; log("goesOut", SeatRef(seat)); over = true; return }
        if (opt.id == "TWIN") { turned = null; return }
        turned = opt.cards[0]
        val x = (0 until n).firstOrNull { twin(it) != null }
        if (x != null) turn = x else flip()
    }

    override val unit get() = "wins"
    override fun table(viewer: Int) = pile.takeLast(3)
    override fun piles(viewer: Int) = listOf(CardPile(pile.takeLast(3)))
    override fun status(viewer: Int) = Msg(if (turned == null) "putOutStatus" else "twinStatus", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    // A card whose twin is in the same hand comes straight back.
    override fun value(seat: Int, opt: Opt, rng: Random) = hands[seat].count { it.suit == opt.cards[0].suit && it.rank == opt.cards[0].rank } * 5.0
}

private val stackRule = GameRules.flag("stackDrawPenalties", true, "Stack Draw Penalties", "A pick-up card may be answered with another one, and the cards add up.")
private val untilRule = GameRules.flag("drawUntilPlayable", true, "Draw Until Playable", "Keep drawing until a card fits. Off: draw one card.")
private val oneRule = GameRules.flag("drawUntilPlayable", false, "Draw Until Playable", "Keep drawing until a card fits. Off: draw one card.")

private val handRule = GameRules.pick("initialHandSize", 0, listOf(0, 5, 7, 9), "Cards Dealt", "Cards each Player starts with. 0 deals the usual number.")

private val oldKeys = setOf("mode", "wildRank", "twosDrawTwo", "stackDrawPenalties", "initialHandSize", "jacksSkip", "queensReverse", "sevensDrawTwo", "eightsSkip", "fivesDrawThree", "threesDrawThree",
    "jokersDrawFive", "eightsPlayAgain", "ninesSkip", "acesReverse", "foursSkipTurn", "jacksDemandRank", "cutterTrumpEnabled", "acesSkip", "tensReverse", "hollywoodThreeColumnScoring", "jokersAttack",
    "threeShieldsAttack", "kingPlaysAgain", "deckCopies", "exactDuplicateMatch", "sixMustBeCovered", "kingOfSpadesDrawFour", "exact101ResetsZero")

private fun matching(kind: MatchKind, vararg rules: HouseRuleSpec): GameSpec = GameSpec(
    packs = { r, n -> r.deckSystemId.let { d -> if (d == "french-52") 52 else if (d == "french-54-jokers" || d == "five-symbol-54") 54 else if (d == "stripped-32") 32 else if (d == "stripped-36") 36 else if (d == "latin-40") 40 else 108 }
        .let { size -> (n * maxOf(7, r.intRule("initialHandSize", 0)) + size / 3 + size - 1) / size } },
    drops = oldKeys, houseRules = rules.toList() + if (kind == MatchKind.WHOT) handRule.copy(allowedValues = listOf("0", "4", "7")) else handRule) { MatchGame(it, kind) }

internal val matchingGames: Map<String, GameSpec> = mapOf(
    "crazy-eights" to matching(MatchKind.EIGHTS, untilRule, GameRules.flag("twosDrawTwo", false, "Twos Draw Two", "A Two makes the next Player pick up two cards."),
        GameRules.flag("queensSkip", false, "Queens Skip", "A Queen makes the next Player miss a turn."),
        GameRules.flag("acesReverse", false, "Aces Reverse", "An Ace turns the direction of play."), stackRule.copy(defaultValue = "false"), GameRules.target(100, 0, 100, 200, 500)),
    "hollywood-eights" to matching(MatchKind.HOLLYWOOD, untilRule, GameRules.pick("matchTarget", 100, listOf(50, 100, 200), "Column Target", "Points that close each of the three columns.")),
    "ocho-loco" to matching(MatchKind.OCHO, stackRule, oneRule, GameRules.target(200, 100, 200, 500)),
    "color-shift" to matching(MatchKind.SHIFT, stackRule.copy(defaultValue = "false"),
        GameRules.flag("jumpInEnabled", false, "Jump-In", "Anyone holding exactly the card on top may play it out of turn."),
        GameRules.flag("sevenSwapHands", false, "Seven Swaps Hands", "After a Seven, swap hands with a Player of your choice."),
        GameRules.flag("zeroRotateHands", false, "Zero Rotates Hands", "After a Zero, all hands move one Seat in the direction of play."), oneRule, GameRules.target(500, 0, 200, 500)),
    "switch-last-card" to matching(MatchKind.SWITCH, stackRule, oneRule, GameRules.target(5, 1, 3, 5, 10)),
    "mau-mau" to matching(MatchKind.MAU, stackRule, oneRule, GameRules.target(100, 50, 100, 200)),
    "west-african-shapes" to matching(MatchKind.WHOT, stackRule, GameRules.target(100, 50, 100, 200)),
    "kenyan-kadi" to matching(MatchKind.KADI, stackRule, GameRules.target(3, 1, 3, 5)),
    "agonia-greek" to matching(MatchKind.AGONIA, stackRule, oneRule, GameRules.target(50, 50, 100)),
    "macau-polish" to matching(MatchKind.MACAU, stackRule, GameRules.target(3, 1, 3, 5)),
    "matatu-uganda" to matching(MatchKind.MATATU, stackRule, oneRule, GameRules.pick("cutLimit", 25, listOf(25, 50, 500), "Cutting Limit", "The Seven of the cutter suit only ends the round if at most this many points are left in the hand that plays it."), GameRules.target(200, 100, 200, 500)),
    "inter-cameroon" to matching(MatchKind.INTER, stackRule, oneRule, GameRules.pick("matchTarget", 151, listOf(101, 151, 201), "Knockout Score", "A Player who goes over this is out; the last one left wins.")),
    "tuta-moroccan" to matching(MatchKind.TUTI, stackRule, oneRule, GameRules.target(5, 1, 3, 5, 10)),
    "chahar-barg-persian" to matching(MatchKind.CHAHAR, stackRule, oneRule, GameRules.target(5, 1, 3, 5, 10)),
    "one-card-korean" to matching(MatchKind.ONE_CARD, stackRule, GameRules.target(3, 1, 3, 5)),
    "sto-odyn-bridge" to matching(MatchKind.BRIDGE, stackRule.copy(defaultValue = "false"), GameRules.flag("bridgeCall", true, "Bridge", "Whoever lays the fourth card of one rank in a row may stop the Deal at once."),
        GameRules.pick("matchTarget", 101, listOf(101, 151, 201), "Knockout Score", "A Player who goes over this is out; the last one left wins.")),
    "sampen" to GameSpec(packs = { _, n -> if (n > 6) 4 else 2 }, drops = oldKeys - "initialHandSize", houseRules = listOf(GameRules.pick("initialHandSize", 7, listOf(5, 7, 10), "Cards Dealt", "Cards each Player starts with."), GameRules.target(5, 1, 3, 5, 10))) { SampenGame(it) }
)
