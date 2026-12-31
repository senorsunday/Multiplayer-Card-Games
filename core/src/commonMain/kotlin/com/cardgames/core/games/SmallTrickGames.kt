package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/** Cucumber: play as high as the best card or your lowest; only the last trick hurts. */
class CucumberGame(s: GameSetup) : TrickGame(s) {
    private val lives = Lives(s, 2)
    override fun inPlay(seat: Int) = lives.alive(seat)
    private val limit = rule("cucumberLimit", 21)

    init { dealFrom(s.deck.toMutableList(), 7); turn = nextSeat(dealer) }

    // Suits mean nothing, and of equal cards the last one played counts.
    override fun beats(c: Card, best: Card) = c.rank >= best.rank
    override val ledSuit: String? get() = null
    override fun legal(seat: Int): List<Card> {
        if (trick.isEmpty()) return hands[seat]
        val top = trick.maxOf { it.second.rank }
        val low = hands[seat].minBy { it.rank }
        return hands[seat].filter { it.rank >= top || it.rank == low.rank }
    }

    override fun options(seat: Int) = cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) = playTo(seat, opt.cards.single())
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        val k = cards.first { it.first == winner }.second.rank
        points[winner] += k
        log("takesPenalty", SeatRef(winner), k)
        // Matching the losing card is worth as much the other way.
        for ((x, c) in cards) if (x != winner && c.rank == k) points[x] -= k
        for (x in liveSeats) if (s.scores[x] + points[x] >= limit) {
            lives.left[x]--
            if (lives.alive(x)) {
                val others = (0 until n).filter { it != x && lives.alive(it) && s.scores[it] + points[it] < limit }
                val back = others.maxOfOrNull { s.scores[it] + points[it] } ?: 0
                points[x] = back - s.scores[x]
                log("getsCucumber", SeatRef(x), back)
            } else log("isOut", SeatRef(x))
        }
        champion = lives.survivor
        over = true
    }

    override fun carryOut() = lives.encode()
    override val lowerWins get() = true
    override val target: Int? get() = null
    override fun trickNote(x: Int) = if (lives.left[x] == 1) Msg("cucumberNote") else null
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.single()
        val h = hands[seat]
        // Spend high cards early, but keep a low one for the end.
        val low = h.minOf { it.rank }
        return if (c.rank == low && h.count { it.rank == low } == 1) -20.0 + (if (h.size <= 2 && trick.isNotEmpty()) 0 else 0) - low * 0.1 else c.rank * 1.0
    }
}

/** Rolling Stone: follow suit or pick the whole trick up; first to run out wins. */
class RollingStoneGame(s: GameSetup) : TrickGame(s) {
    init {
        // Eight cards each: the pack starts at the 7, 5 or 3 for four, five or six Players.
        dealAll(s.deck.without { it.rank < 15 - 2 * n })
        turn = nextSeat(dealer)
    }

    private var turns = 0
    private fun stuck(x: Int) = trick.isNotEmpty() && hands[x].none { it.suit == ledSuit }
    override fun options(seat: Int): List<Opt> = if (stuck(seat)) listOf(Opt("PICKUP", Msg("pickUpTrick", trick.size), strong = true)) else cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) {
        // The stone could roll for ever: after thirty rounds the shortest hand takes it.
        if (++turns > n * 30) { log("stoneStops"); return win((0 until n).minBy { hands[it].size }) }
        if (opt.id == "PICKUP") {
            log("picksUpTrick", SeatRef(seat), trick.size)
            hands[seat] += trick.map { it.second }
            lastTrick = trick.toList()
            trick.clear()
            turn = if (rule("pickerLeads", true)) seat else nextSeat(seat)
            return
        }
        val c = opt.cards.single()
        playTo(seat, c)
        if (!over && hands[seat].isEmpty()) win(seat)
    }

    private fun win(x: Int) { if (over) return; points[x] = 1; log("goesOut", SeatRef(x)); over = true }
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) = Unit
    override val unit get() = "wins"
    override val target: Int? get() = null
    override fun trickNote(x: Int) = Msg("cardCount", hands[x].size)
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.singleOrNull() ?: return 0.0
        // A suit I hold a lot of is one the others soon run out of, and playing from it keeps the short ones to follow with.
        return if (trick.isEmpty()) hands[seat].count { it.suit == c.suit } * 1.0 + c.rank * 0.05 else c.rank * 0.2
    }
}

/** Linger Longer: only the trick winner draws, and the last Player holding cards wins. */
class LingerLongerGame(s: GameSetup) : TrickGame(s) {
    private val stock = s.deck.toMutableList()
    private val waste = mutableListOf<Card>()
    private val out = BooleanArray(n)
    private var size = 0

    init {
        dealFrom(stock, n)
        // The dealer's last card shows trumps.
        val up = hands[dealer].last()
        if (rule("playWithTrumps", true)) { trumps = up.suit; log("trumpIs", SuitRef(up.suit)) } else log("noTrumpsThisTime")
        turn = nextSeat(dealer)
        size = n
    }

    override fun plays(seat: Int) = !out[seat]
    override val trickSize get() = size
    override fun options(seat: Int) = cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) = playTo(seat, opt.cards.single())
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        waste += cards.map { it.second }
        val alive = (0 until n).filter { !out[it] && (hands[it].isNotEmpty()) }
        // Everybody dry together: the trick decides it.
        if (alive.isEmpty() || alive == listOf(winner)) return win(winner)
        if (stock.isEmpty()) { stock += waste.shuffled(s.rng); waste.forEach { playedCards -= it.id }; waste.clear() }
        hands[winner] += stock.removeAt(stock.size - 1)
        for (x in 0 until n) if (!out[x] && hands[x].isEmpty()) { out[x] = true; log("isOut", SeatRef(x)) }
        size = (0 until n).count { !out[it] }
        (0 until n).singleOrNull { !out[it] }?.let { return win(it) }
        if (tricksPlayed > 400) win((0 until n).filter { !out[it] }.maxBy { hands[it].size })
    }

    private fun win(x: Int) {
        points[x] = maxOf(1, hands[x].size)
        log("lingersLongest", SeatRef(x), points[x])
        over = true
    }

    override val target: Int? get() = null
    override fun trickNote(x: Int) = if (out[x]) Msg("outNote") else Msg("cardCount", hands[x].size)
}

/** Mate: ten moves with twenty cards; a card that can be answered in neither suit nor rank gives mate. */
class MateGame(s: GameSetup) : TrickGame(s) {
    private val order = listOf("DIAMONDS", "HEARTS", "SPADES", "CLUBS")
    private val leader = if (s.dealNumber % 4 in 0..1) 0 else 1
    private val fore = arrayOfNulls<Card>(2)
    private var asking = 0
    private var move = 1

    init {
        val pack = s.deck.filterTo(mutableListOf()) { it.rank == 7 || it.rank in listOf(10, 12, 13, 14) }
        val before = s.carry.split(",").filter { it.isNotEmpty() }
        if (s.dealNumber % 2 == 0 && before.size == 10) {
            // Second game of a pair: the same hands, swapped.
            hands[1] += pack.filter { it.code in before }
            hands[0] += pack.filter { it.code !in before }
        } else { hands[0] += pack.take(10); hands[1] += pack.drop(10) }
        turn = leader
        asking = if (rule("foreplacing", true)) 2 else 0
    }

    private val start = hands[0].map { it.code }
    override fun carryOut() = start.joinToString(",")
    private fun mateValue(c: Card) = when (c.rank) { 14 -> 11; 10 -> 10; 13 -> 4; 12 -> 3; else -> 7 }
    override fun power(c: Card) = tenHigh(c)
    override fun beats(c: Card, best: Card) = if (c.suit == best.suit) power(c) > power(best) else order.indexOf(c.suit) > order.indexOf(best.suit)
    override fun legal(seat: Int): List<Card> {
        val led = trick.firstOrNull()?.second ?: return hands[seat]
        return hands[seat].filter { it.suit == led.suit }.ifEmpty { hands[seat].filter { it.rank == led.rank } }
    }

    override fun options(seat: Int): List<Opt> {
        if (asking == 0) return cardOpts(seat)
        val first = fore[1 - seat]
        return listOf(Opt("KEEP", Msg("noForeplace"), strong = true)) + hands[seat].filter { first == null || it.suit != first.suit && it.rank != first.rank }.map { Opt("FORE:${it.id}", Msg("foreplace", it), listOf(it), button = false) }
    }

    override fun apply(seat: Int, opt: Opt) {
        if (asking > 0) {
            if (opt.id != "KEEP") { fore[seat] = opt.cards[0]; take(seat, opt.cards); log("foreplaces", SeatRef(seat), opt.cards[0]) }
            turn = if (--asking == 0) leader else 1 - seat
            return
        }
        val c = opt.cards.single()
        val lead = trick.isEmpty()
        playTo(seat, c)
        if (!lead || over) return
        val other = 1 - seat
        if (legal(other).isNotEmpty()) return
        val times = when {
            fore[seat] == null -> move
            move == 10 -> 22
            else -> move + 1
        }
        points[seat] = mateValue(c) * times
        log("givesMate", SeatRef(seat), c, points[seat])
        over = true
        close()
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        move++
        if (hands.all { it.isEmpty() }) {
            log("stalemate")
            over = true
            return close()
        }
        // The only foreplacer uses the card of the ninth move once more for the tenth.
        for (x in 0..1) if (hands[x].isEmpty()) hands[x] += cards.first { it.first == x }.second
    }

    private fun close() { if (s.dealNumber % 4 == 0) { val t = List(2) { s.scores[it] + points[it] }; if (t[0] != t[1]) champion = if (t[0] > t[1]) 0 else 1 } }
    override val target: Int? get() = null
    override fun status(viewer: Int) = Msg("mateStatus", SeatRef(turn), move)
    override fun trickNote(x: Int) = fore[x]?.let { Msg("foreplacedNote", it) }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id == "KEEP") return 1.0
        if (opt.id.startsWith("FORE")) return -1.0
        val c = opt.cards.single()
        val mine = hands[seat] - c
        val theirs = hands[1 - seat]
        // Both hands can be worked out from the pack, so the AI may count them.
        if (trick.isEmpty()) {
            val answers = theirs.filter { it.suit == c.suit }.ifEmpty { theirs.filter { it.rank == c.rank } }
            if (answers.isEmpty()) return 100.0 + mateValue(c)
            return -answers.size + if (answers.all { !beats(it, c) }) 2.0 else 0.0
        }
        val win = beats(c, trick[0].second)
        val threat = mine.count { m -> theirs.none { it != trick[0].second && (it.suit == m.suit || it.rank == m.rank) } }
        val danger = theirs.count { t -> mine.none { it.suit == t.suit || it.rank == t.rank } }
        return if (win) threat * 10.0 + 1.0 else -danger * 10.0
    }
}

/** Calypso: four deals from a four-pack shoe, everybody with a trump suit of their own to build up from Ace to Two. */
class CalypsoGame(s: GameSetup) : TrickGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val own = listOf("SPADES", "DIAMONDS", "HEARTS", "CLUBS")
    private val shoe = s.deck.toMutableList()
    private val building = List(4) { mutableMapOf<Int, Card>() }
    private val done = IntArray(4)
    private val spare = IntArray(2)
    private var hand = 0

    init { begin() }
    private fun begin() { hand++; dealFrom(shoe, 13); turn = (dealer + hand) % 4; if (hand > 1) log("nextHand", hand) }

    /** A personal trump only counts as one when another suit was led, or when its owner led it. */
    override fun winningIndex(cards: List<Pair<Int, Card>>): Int {
        val led = cards[0].second.suit
        fun trumping(i: Int) = cards[i].second.suit == own[cards[i].first] && (i == 0 || cards[i].second.suit != led)
        val t = cards.indices.filter { trumping(it) }
        val pool = t.ifEmpty { cards.indices.filter { cards[it].second.suit == led } }
        return pool.maxBy { cards[it].second.rank * 10 - it }
    }

    override fun options(seat: Int) = cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) = playTo(seat, opt.cards.single())
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val left = cards.map { it.second }.toMutableList()
        // Own cards first, then the partner's; a finished Calypso can take more from the same trick.
        var moved = true
        while (moved) {
            moved = false
            for (x in listOf(winner, (winner + 2) % 4)) for (c in left.toList()) if (c.suit == own[x] && c.rank !in building[x]) {
                building[x][c.rank] = c
                left.remove(c)
                moved = true
                if (building[x].size == 13) {
                    building[x].clear()
                    val k = listOf(500, 750, 1000)[minOf(done[x]++, 2)]
                    for (t in teams[x % 2]) points[t] += k
                    log("completesCalypso", SeatRef(x), k)
                }
            }
        }
        spare[winner % 2] += left.size
        if (hands.any { it.isNotEmpty() }) return
        if (hand < 4) return begin()
        for (side in 0..1) {
            val k = teams[side].sumOf { building[it].size } * 20 + spare[side] * 10
            for (t in teams[side]) points[t] += k
            if (k > 0) log("cardPointsWon", teams[side].map { SeatRef(it) }, k)
        }
        over = true
    }

    override val target: Int? get() = null
    override fun status(viewer: Int) = Msg("calypsoStatus", SeatRef(turn), hand, SuitRef(own[viewer]))
    override fun trickNote(x: Int) = Msg("calypsoNote", SuitRef(own[x]), building[x].size, done[x])
    override fun gain(c: Card): Double { val x = own.indexOf(c.suit); return if (c.rank in building[x]) 1.0 else 4.0 }
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val c = opt.cards.single()
        val at = trick.isNotEmpty() && winningIndex(trick + (seat to c)) == trick.size
        val foe = trick.isNotEmpty() && !allies(seat, trick[winningIndex(trick)].first)
        val mine = own.indexOf(c.suit) % 2 == seat % 2
        val pot = trick.sumOf { gain(it.second) }
        return when {
            trick.isEmpty() -> if (c.suit == own[seat]) 3.0 + c.rank * 0.1 else if (mine) 0.0 else -c.rank * 0.05
            at -> (if (foe) pot * 0.6 else -1.0) - c.rank * 0.05 + (if (mine) 1.0 else 0.0)
            foe -> if (mine) -gain(c) else -c.rank * 0.05
            else -> (if (mine) gain(c) else 0.0) - c.rank * 0.03
        }
    }
}

/** Reverse Hearts: the penalty cards of Hearts are what everybody is after. */
class ReverseHeartsGame(s: GameSetup) : TrickGame(s) {
    private val offset = listOf(1, n - 1, if (n == 4) 2 else 0, 0)[(s.dealNumber - 1) % 4]
    private val given = arrayOfNulls<List<Card>>(n)
    private val diamonds = rule("jackOfDiamondsBonus", true)
    private var first: Card? = null

    init { dealAll(evenDeck(s.deck, n)); if (offset == 0) begin() else turn = nextSeat(dealer) }
    private val passing get() = offset != 0 && given.any { it == null }

    private fun begin() {
        // The lowest club opens the play.
        first = hands.flatten().filter { it.suit == "CLUBS" }.minBy { it.rank }
        turn = hands.indexOfFirst { first in it }
    }

    override fun pip(c: Card) = if (c.suit == "HEARTS") 1 else if (c.suit == "SPADES" && c.rank == 12) 13 else if (diamonds && c.suit == "DIAMONDS" && c.rank == 11) 10 else 0
    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        if (tricksPlayed == 0 && trick.isEmpty()) return listOf(first!!)
        val l = super.legal(seat)
        // Hearts may not be led until one has been played.
        if (trick.isEmpty() && captured.all { p -> p.none { it.suit == "HEARTS" } }) return h.filter { it.suit != "HEARTS" }.ifEmpty { h }
        return l
    }

    private fun best(x: Int) = hands[x].sortedBy { it.rank + pip(it) * 2 }.take(3)
    private fun passOpt(cards: List<Card>, button: Boolean) = Opt("PASS", Msg("passCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (passing) hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (passing) (if (cards.size == 3 && hands[seat].containsAll(cards)) listOf(passOpt(cards, false)) else emptyList()) else super.match(seat, cards)
    override fun options(seat: Int) = if (passing) listOf(passOpt(best(seat), true)) else cardOpts(seat)
    override val phase get() = if (passing) GamePhase.PASSING else GamePhase.PLAYING

    override fun apply(seat: Int, opt: Opt) {
        if (!passing) return playTo(seat, opt.cards.single())
        given[seat] = opt.cards
        log("hasPassed", SeatRef(seat))
        if (passing) { turn = nextSeat(seat); return }
        for (x in 0 until n) take(x, given[x]!!)
        for (x in 0 until n) hands[(x + offset) % n] += given[x]!!
        begin()
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (hands.any { it.isNotEmpty() }) return
        for (x in 0 until n) points[x] = pipsOf(x)
        (0 until n).singleOrNull { points[it] == 0 }?.takeIf { rule("reverseMoon", true) }?.let { points[it] = 26; log("reverseMoon", SeatRef(it)) }
        over = true
    }

    override fun trickNote(x: Int) = Msg("pointsNote", pipsOf(x))
    override val trickBase get() = 0.6
}

/** Toepen: win the last of four tricks, or knock until the others fold. */
class ToepenGame(s: GameSetup) : TrickGame(s) {
    private val limit = rule("matchTarget", 15)
    private val stock = s.deck.toMutableList()
    private val folded = BooleanArray(n)
    private var stake = 1
    private var knocker = -1
    private var swaps = true
    private var asked = 0
    private var bluff = -1
    private val thrown = mutableListOf<Card>()
    private val doubters = mutableListOf<Int>()
    private val answering = mutableListOf<Int>()
    private var back = 0
    private var poverty = false

    init {
        dealFrom(stock, 4)
        turn = nextSeat(dealer)
        // Nobody can go lower than one life, so a poor Player makes the Deal cost two from the start.
        if (rule("poverty", true) && (0 until n).any { left(it) == 1 }) poverty = true
        if (stock.size < 4) begin()
    }

    private fun left(x: Int) = limit - s.scores[x] - points[x]
    override fun plays(seat: Int) = !folded[seat]
    override fun power(c: Card) = if (c.rank in 7..10) c.rank + 20 else c.rank

    private fun begin() {
        swaps = false
        turn = nextSeat(dealer)
        if (poverty) {
            stake = 2
            back = turn
            knocker = (0 until n).first { left(it) == 1 }
            answering += (0 until n).map { (turn + it) % n }.filter { left(it) > 1 }
            log("poverty", SeatRef(knocker))
            answering.firstOrNull()?.let { turn = it }
        }
    }

    override fun options(seat: Int): List<Opt> = when {
        doubters.isNotEmpty() -> listOf(Opt("LET", Msg("acceptSwap"), strong = true), Opt("DOUBT", Msg("challengeSwap")))
        swaps -> listOf(Opt("KEEP", Msg("keepHand"), strong = true)) + if (stock.size >= 4) listOf(Opt("SWAP", Msg("swapBadHand"))) else emptyList()
        answering.isNotEmpty() -> listOf(Opt("STAY", Msg("stayFor", stake), strong = true), Opt("FOLD", Msg("foldFor", maxOf(1, stake - 1))))
        else -> cardOpts(seat) + if (knocker != seat && stake < left(seat) && left(seat) > 1) listOf(Opt("KNOCK", Msg("knockTo", stake + 1))) else emptyList()
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id) {
            "KEEP" -> nextAsk(seat)
            "SWAP" -> {
                thrown.clear()
                thrown += hands[seat]
                hands[seat].clear()
                repeat(4) { hands[seat] += stock.removeAt(stock.size - 1) }
                bluff = seat
                log("swapsHand", SeatRef(seat))
                doubters += (1 until n).map { (seat + it) % n }
                turn = doubters[0]
            }
            "LET" -> { doubters.removeAt(0); if (doubters.isEmpty()) nextAsk(bluff) else turn = doubters[0] }
            "DOUBT" -> {
                val lied = thrown.any { it.rank in 7..10 }
                val loser = if (lied) bluff else seat
                points[loser]++
                log("doubtsSwap", SeatRef(seat), thrown, SeatRef(loser))
                doubters.clear()
                if (left(loser) <= 0) return settle()
                nextAsk(bluff)
            }
            "KNOCK" -> {
                stake++
                knocker = seat
                back = seat
                log("knocksTo", SeatRef(seat), stake)
                answering += (1 until n).map { (seat + it) % n }.filter { !folded[it] }
                turn = answering[0]
            }
            "STAY", "FOLD" -> {
                answering.removeAt(0)
                if (opt.id == "FOLD") {
                    folded[seat] = true
                    points[seat] += maxOf(1, stake - 1)
                    log("folds", SeatRef(seat))
                    // The cards of a folded Player leave the trick with them.
                    trick.removeAll { it.first == seat && trick.size > 1 && trick[0].first != seat }
                }
                val up = (0 until n).filter { !folded[it] }
                if (up.size == 1) { log("winsHand", listOf(SeatRef(up[0]))); return settle() }
                if (answering.isNotEmpty()) { turn = answering[0]; return }
                turn = if (folded[back]) nextSeat(back) { plays(it) } else back
                // Nobody left to play to this trick after the folds.
                if (trick.isNotEmpty() && (0 until n).all { x -> folded[x] || trick.any { it.first == x } }) finishTrick()
            }
            else -> playTo(seat, opt.cards.single())
        }
    }

    override val trickSize get() = (0 until n).count { !folded[it] || trick.any { t -> t.first == it } }
    private fun finishTrick() {
        val w = trick[winningIndex(trick)].first.let { if (folded[it]) nextSeat(it) { x -> plays(x) } else it }
        lastTrick = trick.toList()
        trick.clear()
        turn = w
        trickDone(w, lastTrick)
    }

    private fun nextAsk(from: Int) {
        if (++asked >= n) return begin()
        turn = nextSeat(from)
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        val w = if (folded[winner]) nextSeat(winner) { plays(it) } else winner
        turn = w
        if (hands[w].isNotEmpty()) return
        for (x in 0 until n) if (!folded[x] && x != w) points[x] += stake
        log("winsHandFor", listOf(SeatRef(w)), stake)
        settle()
    }

    private fun settle() {
        over = true
        // The first to use up every life loses the Match; whoever has lost fewest wins it.
        if ((0 until n).any { left(it) <= 0 }) crownBest()
    }

    override val lowerWins get() = true
    override val target: Int? get() = null
    override fun status(viewer: Int) = Msg("toepenStatus", SeatRef(turn), stake)
    override fun trickNote(x: Int) = if (folded[x]) Msg("foldedNote") else Msg("livesLeft", left(x))
    private fun might(x: Int) = hands[x].sumOf { if (power(it) >= 30) 3.0 else if (power(it) >= 28) 1.6 else if (power(it) >= 27) 0.8 else 0.0 } / maxOf(1, hands[x].size)
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id) {
        "SWAP" -> if (hands[seat].none { it.rank in 7..10 }) 4.0 else if (might(seat) < 0.5) 0.3 - rng.nextDouble() * 2 else -3.0
        "DOUBT" -> rng.nextDouble() * 1.4 - 1.2
        "KNOCK" -> (might(seat) - 1.7) * 6 + rng.nextDouble() * 2 - 1
        "FOLD" -> (0.75 - might(seat)) * 4 + stake * 0.2 + if (hands[seat].size < 2 && trick.any { it.first == seat && trick[winningIndex(trick)].first == seat }) -9 else 0
        // Early tricks only matter for the lead, so good cards wait for the end.
        else -> opt.cards.singleOrNull()?.let { c -> if (hands[seat].size <= 2) rate(seat, c) + (if (trick.isEmpty()) power(c) * 0.05 else 0.0) else 0.4 - power(c) * 0.05 } ?: 0.0
    }
}

/** Two-handed All Fours with a stock: California Jack shows the next card, Shasta Sam keeps it hidden. */
class StockAllFoursGame(s: GameSetup, private val open: Boolean) : TrickGame(s) {
    private val stock = s.deck.toMutableList()

    init {
        dealFrom(stock, 6)
        trumps = stock.last().suit
        log("trumpIs", SuitRef(trumps!!))
        // Shasta Sam only shows the card for trumps, then buries it.
        if (!open) stock.add(0, stock.removeAt(stock.size - 1))
        turn = nextSeat(dealer)
    }

    override fun pip(c: Card) = when (c.rank) { 10 -> 10; 14 -> 4; 13 -> 3; 12 -> 2; 11 -> 1; else -> 0 }
    /** Trumping is always allowed, even with cards of the suit led. */
    override fun legal(seat: Int): List<Card> {
        val led = ledSuit ?: return hands[seat]
        return if (hands[seat].any { it.suit == led }) hands[seat].filter { it.suit == led || isTrump(it) } else hands[seat]
    }

    override fun options(seat: Int) = cardOpts(seat)
    override fun apply(seat: Int, opt: Opt) = playTo(seat, opt.cards.single())
    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (stock.isNotEmpty()) for (x in listOf(winner, 1 - winner)) {
            val c = stock.removeAt(stock.size - 1)
            hands[x] += c
            if (open && x == winner) log("drawsCard", SeatRef(x), c) else log("drawsFromStock", SeatRef(x))
        }
        if (hands.any { it.isNotEmpty() }) return
        fun owner(rank: Int) = (0..1).first { x -> captured[x].any { it.suit == trumps && it.rank == rank } }
        // Counted in order, so the first to the target wins even when both would pass it.
        val awards = mutableListOf(owner(14) to "fourHigh", owner(2) to "fourLow", owner(11) to "fourJack")
        val g = List(2) { pipsOf(it) }
        if (g[0] != g[1]) awards += (if (g[0] > g[1]) 0 else 1) to "fourGame"
        val goal = target
        for ((x, key) in awards) {
            points[x]++
            log("scoresFor", SeatRef(x), 1, Msg(key))
            if (goal != null && champion == null && s.scores[x] + points[x] >= goal) champion = x
        }
        over = true
    }

    override fun table(viewer: Int) = trick.map { it.second } + if (open && trick.isEmpty()) stock.takeLast(1) else emptyList()
    override fun piles(viewer: Int) = listOfNotNull(stock.lastOrNull()?.let { CardPile(listOf(it), Msg("pileStock")) })
    override fun status(viewer: Int) = if (open && stock.isNotEmpty()) Msg("stockShows", SeatRef(turn), stock.last(), stock.size) else Msg("stockStatus", SeatRef(turn), stock.size)
    override fun trickNote(x: Int) = Msg("pointsNote", pipsOf(x))
    private fun prize(c: Card) = pip(c) * 0.6 + (if (c.suit == trumps) 3 + c.rank * 0.15 else 0.0) + (if (c.suit == trumps && c.rank in listOf(2, 11, 14)) 5 else 0)
    override fun gain(c: Card) = pip(c) * 0.6 + if (c.suit == trumps && c.rank in listOf(2, 11)) 6 else 0
    override val trickBase get() = if (open && stock.isNotEmpty()) prize(stock.last()) - 2.0 else 1.0
}

/** Booray: stay or fold, draw, and take the most tricks; no trick at all costs the pot. */
class BoorayGame(s: GameSetup) : TrickGame(s) {
    private val stock = s.deck.toMutableList()
    private val thrown = mutableListOf<Card>()
    private val folded = BooleanArray(n)
    private var deciding = true
    private var acted = 0
    private val before = s.carry.split("|")
    private var pot = before.getOrNull(0)?.toIntOrNull() ?: 0
    /** Seats that paid the pot or split it last time do not ante. */
    private val free = before.getOrNull(1).orEmpty().split(",").mapNotNull { it.toIntOrNull() }.toSet()
    private var nextFree = setOf<Int>()
    private val shown: Card

    init {
        for (x in 0 until n) if (x !in free) { points[x]--; pot++ }
        dealFrom(stock, 5)
        shown = hands[dealer].last()
        trumps = shown.suit
        log("trumpIs", SuitRef(shown.suit))
        turn = nextSeat(dealer)
    }

    override fun plays(seat: Int) = !folded[seat]
    override val mustTrump get() = true
    override val mustHead get() = true
    override val mustOvertrump get() = true

    /** Three tricks that cannot be lost bind their holder to play the highest trump. */
    private fun cinch(x: Int): Boolean {
        val outs = s.deck.filter { it.suit == trumps && it.id !in playedCards && it !in hands[x] }.maxOfOrNull { it.rank } ?: 0
        return tricks[x] + hands[x].count { it.suit == trumps && it.rank > outs } >= 3
    }

    override fun legal(seat: Int): List<Card> {
        val l = super.legal(seat)
        val t = l.filter { isTrump(it) }
        if (t.isEmpty() || !cinch(seat) || trick.size == trickSize - 1 && trick.isNotEmpty()) return l
        return if (trick.isEmpty() || t.size == l.size) listOf(t.maxBy { it.rank }) else l
    }

    private fun swap(cards: List<Card>, button: Boolean) = Opt("DRAW", if (cards.isEmpty()) Msg("stayAndKeep") else Msg("stayAndDraw", cards.size), cards, button = button, strong = button)
    override fun selectable(seat: Int) = if (deciding) hands[seat].map { it.id }.toSet() else super.selectable(seat)
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (deciding) (1..hands[seat].size).toSet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>) = if (deciding) (if (hands[seat].containsAll(cards)) listOf(swap(cards, false)) else emptyList()) else super.match(seat, cards)
    private fun junk(x: Int) = hands[x].filter { !isTrump(it) && it.rank < 13 }
    override fun options(seat: Int): List<Opt> {
        if (!deciding) return cardOpts(seat)
        // An Ace turned up keeps the dealer in.
        val stuck = seat == dealer && shown.rank == 14 || acted == n - 1 && folded.count { it } == n - 1
        return listOfNotNull(swap(emptyList(), true), junk(seat).takeIf { it.isNotEmpty() }?.let { swap(it, true) }, if (stuck) null else Opt("FOLD", Msg("fold")))
    }

    override fun apply(seat: Int, opt: Opt) {
        if (!deciding) return playTo(seat, opt.cards.single())
        if (opt.id == "FOLD") { folded[seat] = true; thrown += hands[seat]; hands[seat].clear(); log("folds", SeatRef(seat)) } else {
            take(seat, opt.cards)
            repeat(opt.cards.size) {
                if (stock.isEmpty()) { stock += thrown.shuffled(s.rng); thrown.clear() }
                if (stock.isNotEmpty()) hands[seat] += stock.removeAt(stock.size - 1)
            }
            thrown += opt.cards
            log("staysDraws", SeatRef(seat), opt.cards.size)
        }
        turn = nextSeat(seat)
        if (++acted < n) return
        deciding = false
        val up = (0 until n).filter { !folded[it] }
        if (up.size == 1) { points[up[0]] += pot; log("winsPot", SeatRef(up[0]), pot); pot = 0; over = true; return }
        turn = nextSeat(dealer) { plays(it) }
    }

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if ((0 until n).any { hands[it].isNotEmpty() }) return
        val up = (0 until n).filter { !folded[it] }
        val top = up.maxOf { tricks[it] }
        val best = up.filter { tricks[it] == top }
        val size = pot
        val bourre = up.filter { tricks[it] == 0 }
        if (best.size == 1) { points[best[0]] += pot; log("winsPot", SeatRef(best[0]), pot); pot = 0; nextFree = emptySet() } else { log("potStays", pot); nextFree = best.toSet() }
        val due = rule("potLimit", 0).let { if (it > 0) minOf(it, size) else size }
        for (x in bourre) { points[x] -= due; pot += due; log("isBourre", SeatRef(x), due) }
        nextFree = nextFree + bourre
        over = true
    }

    override fun carryOut() = "$pot|${nextFree.joinToString(",")}"
    override val unit get() = "chips"
    override val target: Int? get() = null
    override fun status(viewer: Int) = Msg(if (deciding) "decidePot" else "potStatus", SeatRef(turn), pot)
    override fun trickNote(x: Int) = if (folded[x]) Msg("foldedNote") else if (deciding) null else Msg("tricksNote", tricks[x])
    private fun might(x: Int) = hands[x].sumOf { c -> if (isTrump(c)) 0.45 + (c.rank - 6).coerceAtLeast(0) * 0.09 else if (c.rank == 14) 0.45 else if (c.rank == 13) 0.2 else 0.0 }
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id) {
        "FOLD" -> 1.15 + (n - folded.count { it }) * 0.05 - might(seat)
        "DRAW" -> if (junk(seat).size == opt.cards.size) 0.3 else 0.0
        else -> super.value(seat, opt, rng)
    }
}

internal val smallTrickGames: Map<String, GameSpec> = mapOf(
    "cucumber-agurk" to GameSpec(drops = setOf("avoidLastTrick", "cardsPerSeat", "trumpMode", "mustFollowSuit"), houseRules = listOf(GameRules.pick("cucumberLimit", 21, listOf(21, 30), "Cucumber At", "Penalty points that cost a Player their Cucumber."))) { CucumberGame(it) },
    "rolling-stone" to GameSpec(deck = { _, n -> if (n <= 4) com.cardgames.core.deck.DeckSystemIds.STRIPPED_32 else com.cardgames.core.deck.DeckSystemIds.FRENCH_52 }, drops = setOf("pickupTrickOnVoid", "trumpMode", "mustFollowSuit"), houseRules = listOf(GameRules.flag("pickerLeads", true, "Pick Up and Lead", "Whoever picks up a trick leads the next one. Off: the Player after them leads."))) { RollingStoneGame(it) },
    "linger-longer" to GameSpec(packs = { _, n -> if (n <= 6) 1 else 2 }, drops = setOf("winnerDrawsFromStock", "trumpMode", "mustFollowSuit"), houseRules = listOf(GameRules.flag("playWithTrumps", true, "Trumps", "The last card dealt makes its suit trumps. Off: the highest card of the suit led always wins."))) { LingerLongerGame(it) },
    "mate-capellen" to GameSpec(drops = setOf("foreplacingEnabled", "followRankWhenVoid", "cardsPerSeat", "trumpMode", "mustFollowSuit"), houseRules = listOf(GameRules.flag("foreplacing", true, "Foreplacing", "Each Player may set one card aside before the first move for a higher score."))) { MateGame(it) },
    "calypso" to GameSpec(packs = { _, _ -> 4 }, drops = setOf("personalTrumpPerSeat", "trumpMode", "mustFollowSuit")) { CalypsoGame(it) },
    "reverse-hearts" to GameSpec(drops = setOf("reverseHeartsPositive", "trumpMode", "mustFollowSuit"), houseRules = listOf(
        GameRules.flag("jackOfDiamondsBonus", true, "Jack of Diamonds", "Capturing the Jack of Diamonds scores 10."),
        GameRules.flag("reverseMoon", true, "Reverse Moon", "The only Player to take no points at all scores 26."),
        GameRules.target(100, 50, 100, 150))) { ReverseHeartsGame(it) },
    "toepen" to GameSpec(drops = setOf("tenHighJackLow", "cardsPerSeat", "trumpMode", "mustFollowSuit"), houseRules = listOf(
        GameRules.flag("poverty", true, "Poverty", "When somebody has one life left, the Deal starts at two and the others may fold first."),
        GameRules.pick("matchTarget", 15, listOf(10, 15), "Match Target", "Lives lost that end the Match."))) { ToepenGame(it) },
    "california-jack" to GameSpec(drops = setOf("faceUpStock", "cardsPerSeat", "trumpMode", "mustFollowSuit"), houseRules = listOf(GameRules.target(10, 7, 10, 11))) { StockAllFoursGame(it, open = true) },
    "shasta-sam" to GameSpec(drops = setOf("faceUpStock", "cardsPerSeat", "trumpMode", "mustFollowSuit"), houseRules = listOf(GameRules.target(10, 7, 10, 11))) { StockAllFoursGame(it, open = false) },
    "booray-bourre" to GameSpec(drops = setOf("mustHeadTrick", "cardsPerSeat", "trumpMode", "mustFollowSuit"), houseRules = listOf(GameRules.pick("potLimit", 0, listOf(0, 10, 20, 50), "Pot Limit", "The most a Player without a trick has to pay. 0 is no limit."))) { BoorayGame(it) }
)
