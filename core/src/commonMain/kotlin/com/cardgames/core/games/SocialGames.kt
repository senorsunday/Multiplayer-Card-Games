package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Old Maid / Babanuki: draw blind from your neighbour, drop pairs, and don't be left with the odd Joker. */
class OldMaidGame(s: GameSetup) : TableGame(s) {
    private val mystery = rule("mysteryOddCard", false)

    init {
        // One Joker stays in, so exactly one card can never pair.
        val d = s.deck.toMutableList()
        // With a mystery card both Jokers go, and a card nobody has seen leaves its twin without a partner.
        if (mystery) { d.removeAll { it.suit == "JOKER" }; d.removeAt(s.rng.nextInt(d.size)) } else d.remove(d.first { it.suit == "JOKER" })
        dealAll(d)
        for (i in 0 until n) dropPairs(i)
        turn = nextSeat(dealer) { hands[it].isNotEmpty() }
        finishIfOne()
    }

    private fun source(seat: Int) = nextSeat(seat, -1) { hands[it].isNotEmpty() }

    private fun dropPairs(seat: Int) {
        for ((_, cs) in hands[seat].filter { it.suit != "JOKER" }.groupBy { it.rank }) hands[seat].removeAll(cs.take(cs.size / 2 * 2))
    }

    private fun finishIfOne(): Boolean {
        val left = (0 until n).filter { hands[it].isNotEmpty() }
        if (left.size > 1) return false
        for (x in left) {
            points[x] = -1
            if (mystery) log("leftWithOddCard", SeatRef(x), hands[x][0]) else log("leftWithJoker", SeatRef(x))
        }
        over = true
        return true
    }

    override val handOrder get() = HandOrder.RANK
    override fun options(seat: Int) = hands[source(seat)].indices.map { Opt("DRAW:$it", Msg("drawNth", it + 1)) }

    override fun apply(seat: Int, opt: Opt) {
        val from = source(seat)
        val c = hands[from].removeAt(opt.id.substringAfter(':').toInt())
        val before = hands[seat].size
        hands[seat] += c
        dropPairs(seat)
        // The next Player draws blind, so the hand is mixed first.
        hands[seat].shuffle(s.rng)
        log(if (hands[seat].size < before) "drawsAndPairs" else "drawsFrom", SeatRef(seat), SeatRef(from))
        if (!finishIfOne()) turn = nextSeat(seat) { hands[it].isNotEmpty() }
    }

    override val unit get() = "wins"
    override fun status(viewer: Int) = Msg("drawFromStatus", SeatRef(turn), SeatRef(source(turn)))
}

/**
 * Getaway (Bhabhi / Thulla): follow suit and the trick is thrown away; break suit and whoever has the
 * highest card of the suit led picks the trick up. Everyone who runs out gets away; the last is Bhabhi.
 */
class GetawayGame(s: GameSetup) : TableGame(s) {
    private val trick = mutableListOf<Pair<Int, Card>>()
    private val waste = mutableListOf<Card>()
    private var first = true
    private var tricks = 0
    private val takeNeighbour = rule("takeNeighbourHand", false)

    init {
        dealAll(s.deck.toMutableList())
        val opener = s.deck.filter { it.suit == "SPADES" }.maxBy { it.rank }
        turn = (0 until n).first { opener in hands[it] }
    }

    override fun options(seat: Int): List<Opt> = buildList {
        val hand = hands[seat]
        val led = trick.firstOrNull()?.second?.suit
        val legal = when {
            led == null && first -> listOf(hand.filter { it.suit == "SPADES" }.maxBy { it.rank })
            led == null -> hand
            else -> hand.filter { it.suit == led }.ifEmpty { hand }
        }
        legal.forEach { add(Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it))) }
        val left = nextSeat(seat) { hands[it].isNotEmpty() }
        if (takeNeighbour && led == null && !first && left != seat && holders() > 2) add(Opt("TAKE_HAND", Msg("takeHandOf", SeatRef(left))))
    }.map { if (it.cards.isEmpty()) it else Opt(it.id, it.label, it.cards, false) }

    private fun holders() = (0 until n).count { hands[it].isNotEmpty() }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "TAKE_HAND") {
            val left = nextSeat(seat) { hands[it].isNotEmpty() }
            hands[seat] += hands[left]
            hands[left].clear()
            log("takesHandOf", SeatRef(seat), SeatRef(left))
            finish()
            return
        }
        val c = opt.cards.single()
        take(seat, listOf(c))
        trick += seat to c
        val led = trick[0].second.suit
        val next = nextSeat(seat) { x -> hands[x].isNotEmpty() && trick.none { it.first == x } }
        val everyone = next == seat || trick.any { it.first == next }
        val broke = c.suit != led
        if (!everyone && (!broke || first)) {
            turn = next
            return
        }
        val top = trick.filter { it.second.suit == led }.maxBy { it.second.rank }.first
        val cards = trick.map { it.second }
        if (broke && !first) {
            hands[top] += cards
            log("takesCards", SeatRef(top), cards)
        } else {
            waste += cards
            log("trickDiscarded", SeatRef(top), cards)
        }
        trick.clear()
        first = false
        tricks++
        if (finish()) return
        turn = top
        if (hands[top].isEmpty()) {
            // The Player with the lead has run dry: they lead a card drawn blind from the waste.
            hands[top] += waste.removeAt(s.rng.nextInt(waste.size))
            log("drawsFromWaste", SeatRef(top))
        }
    }

    private fun finish(): Boolean {
        val left = (0 until n).filter { hands[it].isNotEmpty() }
        // Two Players can shuttle one suit for ever; the longer hand is Bhabhi after 300 tricks.
        if (left.size > 1 && tricks < 300) return false
        val loser = left.maxByOrNull { hands[it].size } ?: turn
        points[loser] = -1
        log("isBhabhi", SeatRef(loser))
        over = true
        return true
    }

    override val unit get() = "wins"
    override fun table(viewer: Int) = trick.map { it.second }
    override fun status(viewer: Int) = Msg("leadsOrFollows", SeatRef(turn), holders())

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.firstOrNull() ?: return -5.0
        val led = trick.firstOrNull()?.second?.suit
        return when {
            led == null -> -c.rank * 0.2 - waste.count { it.suit == c.suit } * 0.4
            c.suit != led -> c.rank.toDouble()
            // Ducking is only useful while someone behind may break suit.
            trick.any { it.second.suit == led && it.second.rank > c.rank } -> c.rank * 0.3 + 3
            else -> -c.rank * 0.1
        }
    }
}

/** GOPS: sealed bids for each Diamond turned up. The highest bid nobody matched takes the prize. */
class GopsGame(s: GameSetup) : TableGame(s) {
    private val prizes: MutableList<Card>
    private val bids = arrayOfNulls<Card>(n)
    private val rollover = rule("tieRolloverPrize", true)
    private val stake = mutableListOf<Card>()
    private val won = List(n) { mutableListOf<Card>() }
    private var lastBids: List<Card> = emptyList()

    init {
        val suits = listOf("SPADES", "HEARTS", "CLUBS")
        for (i in 0 until n) {
            // A fourth Player's suit comes from the second pack.
            hands[i] += s.deck.filter { it.suit == suits[i % 3] && it.copyIndex == i / 3 }.sortedBy { worth(it) }
        }
        prizes = s.deck.filter { it.suit == "DIAMONDS" && it.copyIndex == 0 }.toMutableList()
        stake += prizes.removeAt(0)
        turn = nextSeat(dealer)
    }

    private fun worth(c: Card) = if (c.rank == 14) 1 else c.rank

    override fun options(seat: Int) = hands[seat].map { Opt("BID:${it.id}", Msg("playCard", it), listOf(it), button = false) }

    override fun apply(seat: Int, opt: Opt) {
        bids[seat] = opt.cards.single()
        take(seat, opt.cards)
        log("bidsSealed", SeatRef(seat))
        turn = nextSeat(seat)
        if (bids.any { it == null }) return
        lastBids = bids.map { it!! }
        val by = (0 until n).groupBy { worth(bids[it]!!) }
        val winner = by.filterValues { it.size == 1 }.maxByOrNull { it.key }?.value?.single()
        if (winner != null) {
            log("winsPrize", SeatRef(winner), lastBids[winner], stake.toList())
            points[winner] += stake.sumOf { worth(it) }
            won[winner] += stake
            stake.clear()
        } else {
            log("bidsTied", stake.toList())
            if (!rollover) stake.clear()
        }
        bids.fill(null)
        if (prizes.isEmpty()) over = true else stake += prizes.removeAt(0)
    }

    override fun table(viewer: Int) = stake.toList()
    override fun status(viewer: Int) = Msg("prizeStatus", stake.sumOf { worth(it) }, prizes.size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, lastBids.getOrNull(it)?.let { c -> listOf(c) }.orEmpty(), Msg("pointsNote", points[it])) }
    override fun reveal(seat: Int) = won[seat] to Msg("pointsNote", points[seat])

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        // Bid near the prize's worth, with a jitter so the pattern can't be read.
        val want = stake.sumOf { worth(it) }.coerceAtMost(13) + rng.nextInt(-2, 3)
        return -kotlin.math.abs(worth(opt.cards[0]) - want).toDouble()
    }
}

/**
 * Asking for one exact card at a time.
 *  - Quartets: you must hold another card of its rank; four of a rank make a Quartet.
 *  - Literature: two teams, eight half-suits (2-7 and 9-A). You must hold a card of the half-suit and may
 *    only ask the other team; a team claims a half-suit by placing all six cards.
 * A hit asks again; a miss passes the turn to the Player asked.
 */
class AskCardGame(s: GameSetup, private val literature: Boolean) : TableGame(s) {
    private val setOf = HashMap<Card, Int>()
    private val setSize = if (literature) 6 else 4
    private val won = List(n) { mutableListOf<Int>() }
    private val open = mutableSetOf<Int>()
    /** Public knowledge: which Seats may still hold each card. */
    private val maybe = HashMap<Card, MutableSet<Int>>()
    private val cards: List<Card>
    private var draft: Card? = null
    private var placing = -1
    private val placed = LinkedHashMap<Card, Int>()

    init {
        cards = s.deck.filter { !literature || it.rank != 8 }
        for (c in cards) setOf[c] = setIndex(c)
        open += setOf.values
        dealAll(cards.toMutableList())
        for (c in cards) maybe[c] = (0 until n).toMutableSet()
        turn = nextSeat(dealer)
        if (!literature) for (i in 0 until n) layQuartets(i)
        settleTurn()
    }

    private fun setIndex(c: Card) = if (!literature) c.rank else SUITS.indexOf(c.suit) * 2 + (if (c.rank > 8) 1 else 0)
    private fun setName(k: Int): Any = if (!literature) RankRef(k) else Msg(if (k % 2 == 1) "highHalf" else "lowHalf", SuitRef(SUITS[k / 2]))
    private fun cardsOf(k: Int) = cards.filter { setOf[it] == k }.sortedWith(compareBy({ it.rank }, { it.suit }))
    override val teams get() = if (literature) listOf((0 until n).filter { it % 2 == 0 }, (0 until n).filter { it % 2 == 1 }) else null
    private fun rivals(seat: Int) = (0 until n).filter { it != seat && hands[it].isNotEmpty() && (!literature || it % 2 != seat % 2) }

    private fun layQuartets(seat: Int) {
        for (k in open.toList()) {
            if (hands[seat].count { setOf[it] == k } < setSize) continue
            hands[seat].removeAll { setOf[it] == k }
            award(seat, k)
        }
    }

    private fun award(seat: Int, k: Int) {
        open -= k
        won[seat] += k
        for (c in cardsOf(k)) for (h in hands) h.remove(c)
        if (literature) for (x in teams!![seat % 2]) points[x]++ else points[seat]++
        log("completesSet", SeatRef(seat), setName(k))
    }

    /** Skips Seats with no cards; the Deal ends when every set is claimed. */
    private fun settleTurn() {
        if (open.isEmpty()) {
            over = true
            return
        }
        if (hands[turn].isEmpty()) {
            // Literature passes the turn to a partner who still has cards, if there is one.
            val mate = if (literature) nextSeat(turn) { it % 2 == turn % 2 && hands[it].isNotEmpty() } else turn
            turn = if (hands[mate].isNotEmpty()) mate else nextSeat(turn) { hands[it].isNotEmpty() }
        }
    }

    override fun options(seat: Int): List<Opt> = buildList {
        if (placing >= 0) {
            val next = cardsOf(placing).first { it !in placed && it !in hands[seat] }
            teams!![seat % 2].filter { it != seat }.forEach { add(Opt("PLACE:$it", Msg("cardIsWith", next, SeatRef(it)))) }
            add(Opt("BACK", Msg("back")))
            return@buildList
        }
        val d = draft
        if (d != null) {
            for (c in cardsOf(setOf.getValue(d))) if (c !in hands[seat]) {
                for (r in rivals(seat)) add(Opt("ASK:${c.id}:$r", Msg("askFor", SeatRef(r), c)))
            }
            add(Opt("BACK", Msg("back")))
            return@buildList
        }
        if (rivals(seat).isNotEmpty()) {
            for (c in hands[seat].distinctBy { setOf[it] }) add(Opt("SET:${setOf[c]}", Msg("askWithin", setName(setOf.getValue(c)))))
        }
        if (literature) for (k in open.sorted()) add(Opt("CLAIM:$k", Msg("claimSet", setName(k))))
    }

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = setOf(1)
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        val k = cards.map { setOf[it] }.distinct().singleOrNull() ?: return emptyList()
        return options(seat).filter { it.id == "SET:$k" }
    }

    override fun selectable(seat: Int) =
        if (draft == null && placing < 0 && rivals(seat).isNotEmpty()) hands[seat].map { it.id }.toSet() else emptySet()

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "BACK" -> {
                draft = null
                placing = -1
                placed.clear()
            }
            "SET" -> draft = hands[seat].first { setOf[it] == p[1].toInt() }
            "CLAIM" -> {
                placing = p[1].toInt()
                finishClaim(seat)
            }
            "PLACE" -> {
                placed[cardsOf(placing).first { it !in placed && it !in hands[seat] }] = p[1].toInt()
                finishClaim(seat)
            }
            "ASK" -> {
                val c = cards.first { it.id == p[1].toInt() }
                val who = p[2].toInt()
                draft = null
                if (c in hands[who]) {
                    hands[who].remove(c)
                    hands[seat] += c
                    maybe[c] = mutableSetOf(seat)
                    log("handsOver", SeatRef(who), c, SeatRef(seat))
                    if (!literature) layQuartets(seat)
                } else {
                    maybe.getValue(c).removeAll(setOf(who, seat))
                    log("doesNotHave", SeatRef(who), c, SeatRef(seat))
                    turn = if (rule("missPassesLeft", false)) nextSeat(seat) else who
                }
                settleTurn()
            }
        }
    }

    private fun finishClaim(seat: Int) {
        val need = cardsOf(placing)
        if (need.any { it !in placed && it !in hands[seat] }) return
        val right = need.all { it in hands[seat] || it in hands[placed[it] ?: seat] }
        val ours = need.all { c -> teams!![seat % 2].any { c in hands[it] } }
        log(if (right) "claimRight" else "claimWrong", SeatRef(seat), setName(placing))
        // Some tables score a set for nobody when the side held it all but named the wrong hands.
        if (!right && ours && rule("misplacedClaimVoid", false)) {
            open -= placing
            for (c in need) for (h in hands) h.remove(c)
            log("setCancelled", setName(placing))
        } else award(if (right) seat else nextSeat(seat), placing)
        placing = -1
        placed.clear()
        settleTurn()
    }

    override fun status(viewer: Int) = Msg("askStatus", SeatRef(turn), open.size)
    override fun rows(viewer: Int) = (0 until n).map { x ->
        SeatRow(x, emptyList(), if (won[x].isEmpty()) Msg("cardCount", hands[x].size) else Msg("askSeat", hands[x].size, won[x].map { setName(it) }))
    }

    /** Seats that could hold [c] as far as [seat] can tell. */
    private fun holders(c: Card, seat: Int) =
        if (c in hands[seat]) setOf(seat) else maybe.getValue(c).filter { it != seat && hands[it].isNotEmpty() }.toSet()

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        val opts = options(seat)
        if (placing >= 0) {
            val next = cardsOf(placing).first { it !in placed && it !in hands[seat] }
            val mates = holders(next, seat).filter { it % 2 == seat % 2 }
            return opts.firstOrNull { it.id == "PLACE:${mates.minOrNull()}" } ?: opts.first()
        }
        if (literature && draft == null) {
            // Claim what is certain; with nobody left to ask, claim whatever is most nearly known.
            val sure = open.filter { k -> cardsOf(k).all { c -> holders(c, seat).let { h -> h.size == 1 && h.first() % 2 == seat % 2 } } }
            val pick = sure.firstOrNull() ?: open.takeIf { rivals(seat).isEmpty() }?.minByOrNull { k -> cardsOf(k).sumOf { holders(it, seat).size } }
            if (pick != null) return opts.first { it.id == "CLAIM:$pick" }
        }
        fun chance(c: Card, who: Int): Double = holders(c, seat).let { if (who in it) 1.0 / it.size else 0.0 }
        if (draft != null) {
            // A set held complete has nothing to ask for: go back and claim it.
            return opts.filter { it.id.startsWith("ASK") }.maxByOrNull {
                val p = it.id.split(":")
                chance(cards.first { c -> c.id == p[1].toInt() }, p[2].toInt()) + rng.nextDouble() * 0.02
            } ?: opts.first()
        }
        val sets = opts.filter { it.id.startsWith("SET") }
        if (sets.isEmpty()) return opts.first()
        return sets.maxBy { o ->
            val k = o.id.substringAfter(':').toInt()
            val best = cardsOf(k).filter { it !in hands[seat] }.maxOfOrNull { c -> rivals(seat).maxOf { chance(c, it) } } ?: -1.0
            // Nothing left to win here: claim it instead of asking in circles.
            best + hands[seat].count { setOf[it] == k } * 0.12 + rng.nextDouble() * 0.05
        }.let { o ->
            val k = o.id.substringAfter(':').toInt()
            val hopeless = cardsOf(k).none { c -> c !in hands[seat] && rivals(seat).any { chance(c, it) > 0 } }
            if (literature && hopeless) opts.first { it.id == "CLAIM:$k" } else o
        }
    }

    private companion object {
        val SUITS = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")
    }
}
