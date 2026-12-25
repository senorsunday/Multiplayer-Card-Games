package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Shared trick play for games with their own rules: one card each, a winner, and piles of captured cards. A game
 * says how its cards rank, what has to be followed and what a trick is worth.
 */
abstract class TrickGame(s: GameSetup) : TableGame(s) {
    /** Cards of the current trick with the Seat that played each. */
    protected val trick = mutableListOf<Pair<Int, Card>>()
    /** The finished trick, shown beside each Seat until the next lead. */
    protected var lastTrick: List<Pair<Int, Card>> = emptyList()
    protected val tricks = IntArray(n)
    protected val captured = List(n) { mutableListOf<Card>() }
    protected val playedCards = HashSet<Int>()
    protected var trumps: String? = null
    protected var tricksPlayed = 0

    /** Seats taking part in the play, in Seat order. */
    protected open fun plays(seat: Int): Boolean = inPlay(seat)
    protected open val trickSize: Int get() = (0 until n).count { plays(it) }

    /** The suit a card belongs to for following. */
    protected open fun suitOf(c: Card): String = c.suit
    /** Strength inside its suit; only compared between cards of one suit. */
    protected open fun power(c: Card): Int = c.rank
    protected open fun pip(c: Card): Int = 0
    protected open val ledSuit: String? get() = trick.firstOrNull()?.let { suitOf(it.second) }

    protected fun isTrump(c: Card) = trumps != null && suitOf(c) == trumps

    /** Whether [c] would take the trick from [best]. Level cards leave it with the earlier one. */
    protected open fun beats(c: Card, best: Card): Boolean =
        if (suitOf(c) == suitOf(best)) power(c) > power(best) else isTrump(c)

    protected open fun winningIndex(cards: List<Pair<Int, Card>>): Int {
        var best = 0
        for (i in 1 until cards.size) if (beats(cards[i].second, cards[best].second)) best = i
        return best
    }

    protected open val mustFollow get() = true
    protected open val mustTrump get() = false
    /** Beat the best card of the suit led when able. */
    protected open val mustHead get() = false
    protected open val mustOvertrump get() = false

    protected open fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        val led = ledSuit ?: return h
        if (!mustFollow) return h
        val best = trick[winningIndex(trick)].second
        val same = h.filter { suitOf(it) == led }
        if (same.isNotEmpty()) {
            val up = if (led == trumps) mustOvertrump || mustHead else mustHead
            return if (up) same.filter { beats(it, best) }.ifEmpty { same } else same
        }
        val t = if (mustTrump) h.filter { isTrump(it) } else emptyList()
        if (t.isEmpty()) return h
        return if (mustOvertrump) t.filter { beats(it, best) }.ifEmpty { t } else t
    }

    protected open fun cardOpt(c: Card) = Opt("CARD:${c.id}", Msg("playCard", c), listOf(c), button = false)
    protected fun cardOpts(seat: Int) = legal(seat).map { cardOpt(it) }

    /** Adds [c] to the trick and finishes the trick when everybody has played. */
    protected fun playTo(seat: Int, c: Card) {
        if (trick.isEmpty()) lastTrick = emptyList()
        take(seat, listOf(c))
        playedCards += c.id
        playerCardPlayed(seat, c)
        trick += seat to c
        log("playsCard", SeatRef(seat), c)
        if (trick.size < trickSize) { turn = nextSeat(seat) { plays(it) }; return }
        val w = trick[winningIndex(trick)].first
        val cards = trick.toList()
        lastTrick = cards
        finishTrick(cards, w)
        trick.clear()
        tricks[w]++
        tricksPlayed++
        captured[w] += cards.map { it.second }
        log("winsTrick", SeatRef(w))
        turn = w
        trickDone(w, cards)
    }

    protected open fun playerCardPlayed(seat: Int, c: Card) = Unit

    protected abstract fun trickDone(winner: Int, cards: List<Pair<Int, Card>>)
    protected fun pipsOf(x: Int) = captured[x].sumOf { pip(it) }

    override val trump: String? get() = trumps
    override fun table(viewer: Int) = trick.map { it.second }
    protected open fun trickNote(x: Int): Msg? = Msg("tricksNote", tricks[x])
    override fun rows(viewer: Int) = (0 until n).filter { inPlay(it) }.map { x -> SeatRow(x, (trick.ifEmpty { lastTrick }).filter { it.first == x }.map { it.second }, trickNote(x)) }
    override val handOrder get() = HandOrder.ARRANGED
    override fun handView(viewer: Int): List<Card> = hands[viewer].sortedWith(compareBy({ isTrump(it) }, { suitOf(it) }, { power(it) }))

    // ---- AI ----

    /** 1 to want tricks, -1 to dodge them. */
    protected open fun appetite(seat: Int): Double = 1.0
    protected open fun allies(a: Int, b: Int): Boolean = a == b || teams?.any { a in it && b in it } == true
    /** What a trick is worth beyond its cards. */
    protected open val trickBase get() = 4.0
    protected open fun gain(c: Card): Double = pip(c).toDouble()

    /** Whether nothing still out can beat [c] in its suit. */
    protected fun boss(seat: Int, c: Card): Boolean = s.deck.none { it.id !in playedCards && it !in hands[seat] && suitOf(it) == suitOf(c) && power(it) > power(c) }

    protected fun rate(seat: Int, c: Card): Double {
        val want = appetite(seat)
        val cost = power(c) * 0.12 + if (isTrump(c)) 2.0 else 0.0
        val length = hands[seat].count { suitOf(it) == suitOf(c) }
        if (trick.isEmpty()) {
            if (want > 0) return if (boss(seat, c)) 5.0 + gain(c) * 0.4 + length * 0.2 - (if (isTrump(c)) 1.0 else 0.0) else -cost - gain(c) * 0.5 + (if (length == 1) 0.6 else 0.0)
            return -power(c) * 0.3 - gain(c) * 0.2 - length * 0.1
        }
        val at = winningIndex(trick)
        val takes = winningIndex(trick + (seat to c)) == trick.size
        val last = trick.size == trickSize - 1
        val pot = trick.sumOf { gain(it.second) } + gain(c)
        if (want > 0) {
            val sure = if (last) 1.0 else if (boss(seat, c)) 0.85 else 0.45
            val friend = allies(seat, trick[at].first)
            return when {
                friend && !takes -> gain(c) * (if (last) 0.9 else 0.4) - cost * 0.4
                takes && !friend -> (trickBase + pot) * sure - cost * 0.6
                takes -> gain(c) * 0.3 - cost
                else -> -gain(c) - cost * 0.6
            }
        }
        return if (takes) -(trickBase + pot) * (if (last) 1.0 else 0.6) + power(c) * (if (last) 0.2 else -0.1) else gain(c) * 1.2 + power(c) * 0.3 + (if (length <= 2) 0.5 else 0.0)
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = opt.cards.singleOrNull()?.takeIf { opt.id.startsWith("CARD") }?.let { rate(seat, it) } ?: 0.0
}

/** Ten just below the Ace, as most point-trick games rank it. */
internal fun tenHigh(c: Card) = when (c.rank) { 14 -> 20; 10 -> 19; else -> c.rank }
/** A 11, 10 10, K 4, Q 3, J 2. */
internal fun schafkopfPips(c: Card) = when (c.rank) { 14 -> 11; 10 -> 10; 13 -> 4; 12 -> 3; 11 -> 2; else -> 0 }

/** Removes cards from [deck] by a rule. */
internal fun List<Card>.without(drop: (Card) -> Boolean): MutableList<Card> = filterNotTo(mutableListOf(), drop)

/** The lowest club and diamond spot cards left out so that everybody gets the same number of cards. */
internal fun evenDeck(deck: List<Card>, n: Int): MutableList<Card> {
    val out = listOf("CLUBS" to 2, "DIAMONDS" to 2, "CLUBS" to 3, "DIAMONDS" to 3).take(deck.size % n)
    return deck.without { (it.suit to it.rank) in out }
}
