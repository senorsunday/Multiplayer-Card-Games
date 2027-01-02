package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.families.EvaluatedHand
import com.cardgames.core.families.HandCategory
import com.cardgames.core.families.PokerVyingEngine
import kotlin.random.Random

/** Chip games against a bank: the house, or with [seatBank] the Seat dealing. */
abstract class BankingGame(s: GameSetup, protected val seatBank: Boolean) : TableGame(s) {
    override val handOrder get() = HandOrder.FIXED
    protected val stake = IntArray(n)
    protected val banker = if (!seatBank) -1 else if (inPlay(dealer)) dealer else nextSeat(dealer)
    protected val players get() = liveSeats.filter { it != banker }
    private val unitBet = rule("ante", 5)
    protected var staking = true
        private set
    protected val bet = Array(n) { "" }

    protected fun money(x: Int) = (s.stacks[x] + points[x]).toInt()

    /** The bank can only cover what the banker holds. */
    private fun room(seat: Int): Int {
        val left = if (banker < 0) Int.MAX_VALUE else money(banker) / cover - stake.sum()
        return minOf(money(seat) / (if (banker < 0) reserve else 1), left).coerceAtLeast(0)
    }

    /** Largest multiple of a stake the bank may owe. */
    protected open val cover get() = 1
    /** Largest multiple of the stake a Player may still need. */
    protected open val reserve get() = 1
    protected open val sides: List<Pair<String, Msg>> get() = emptyList()

    protected fun startStakes() { turn = nextSeat(if (banker >= 0) banker else dealer) { it != banker && inPlay(it) } }

    protected fun stakeOptions(x: Int): List<Opt> {
        val most = room(x)
        val sizes = listOf(1, 2, 5, 10, 20).map { it * unitBet }.filter { it <= most }.ifEmpty { listOfNotNull(most.takeIf { it > 0 }) }
        if (sides.isEmpty()) return sizes.map { Opt("STAKE:$it", Msg("betAmount", it)) }.ifEmpty { listOf(Opt("STAKE:0", Msg("sitOut"))) }
        if (bet[x].isEmpty()) return sides.map { (id, label) -> Opt("SIDE:$id", Msg("betOn", label)) }
        return sizes.map { Opt("STAKE:$it", Msg("betAmount", it)) }.ifEmpty { listOf(Opt("STAKE:0", Msg("sitOut"))) }
    }

    protected fun applyStake(x: Int, opt: Opt) {
        val v = opt.id.substringAfter(':')
        if (opt.id.startsWith("SIDE")) { bet[x] = v; return }
        stake[x] = v.toInt()
        val side = sides.firstOrNull { it.first == bet[x] }?.second
        if (side != null) log("betsOn", SeatRef(x), stake[x], side) else log("stakes", SeatRef(x), stake[x])
        val next = nextSeat(x) { it != banker && inPlay(it) }
        if (next == nextSeat(if (banker >= 0) banker else dealer) { it != banker && inPlay(it) }) { staking = false; dealHands() } else turn = next
    }

    protected abstract fun dealHands()

    /** Pays [x] [k] chips from the bank (or collects them when negative). */
    protected fun pay(x: Int, k: Int) {
        points[x] += k
        if (banker >= 0) points[banker] -= k
        log(if (k > 0) "winsChips" else if (k < 0) "losesChips" else "getsStakeBack", SeatRef(x), kotlin.math.abs(k))
    }

    override val unit get() = "chips"
    override val target: Int? get() = null
    private fun side(x: Int): Msg? = if (stake[x] == 0) null else sides.firstOrNull { it.first == bet[x] }?.second
    protected fun stakeNote(x: Int): Msg {
        if (x == banker) return Msg("bankerNote")
        return side(x)?.let { Msg("betSideNote", stake[x], it, money(x)) } ?: Msg("stakeNote", stake[x], money(x))
    }
    /** What [x] did in the Deal, for its result. */
    protected fun betNote(x: Int): Msg? = if (x == banker) Msg("bankerNote") else side(x)?.let { Msg("betPlaced", stake[x], it) }
    protected fun stakeValue(x: Int, opt: Opt, rng: Random) = opt.id.substringAfter(':').toIntOrNull().let { k -> if (k == null) rng.nextDouble() else 1.0 - kotlin.math.abs(k - money(x) * 0.03) / (unitBet * 5.0) }
}

/** Oicho-Kabu: two cards, an optional third, last digit closest to nine. The banker takes level scores. */
class KabuGame(s: GameSetup) : BankingGame(s, seatBank = true) {
    private val stock = s.deck.toMutableList()
    override val cover get() = 3
    init { startStakes() }

    override fun dealHands() {
        dealFrom(stock, 2)
        turn = banker
        step()
    }

    private fun digit(x: Int) = hands[x].sumOf { it.rank } % 10
    private fun special(x: Int): String? {
        val r = hands[x].map { it.rank }.sorted()
        return when {
            rule("arashiEnabled", true) && r.size == 3 && r.distinct().size == 1 -> "ARASHI"
            // 4-1 belongs to the Players, 9-1 to the banker.
            r == listOf(1, 4) && x != banker -> "SHIPPIN"
            r == listOf(1, 9) && x == banker -> "KUPPIN"
            else -> null
        }
    }

    private fun step() {
        if (special(banker) == "KUPPIN") return finish()
        var x = turn
        while (true) {
            x = nextSeat(x)
            turn = x
            // Seven or more stands, three or less must draw.
            if (special(x) == null) {
                if (digit(x) <= 3) { hands[x] += stock.removeAt(stock.size - 1); log("mustDraw", SeatRef(x)) }
                else if (digit(x) < 7) return
            }
            if (x == banker) return finish()
        }
    }

    override fun options(seat: Int) = if (staking) stakeOptions(seat) else listOf(Opt("DRAW", Msg("drawCard")), Opt("STAND", Msg("stand")))
    override fun apply(seat: Int, opt: Opt) {
        if (staking) return applyStake(seat, opt)
        if (opt.id == "DRAW") { hands[seat] += stock.removeAt(stock.size - 1); log("drawsFromStock", SeatRef(seat)) } else log("stands", SeatRef(seat))
        if (seat == banker) finish() else step()
    }

    private fun finish() {
        val b = special(banker)
        for (x in players) {
            val p = special(x)
            val k = when {
                p == "ARASHI" && (b != "ARASHI" || hands[x][0].rank > hands[banker][0].rank) -> 3
                b == "ARASHI" -> -3
                b == "KUPPIN" -> -1
                p == "SHIPPIN" -> 2
                digit(x) > digit(banker) -> 1
                else -> -1
            }
            pay(x, k * stake[x].coerceAtMost(if (k < 0) money(x) / -k else stake[x]))
        }
        over = true
    }

    override fun status(viewer: Int) = Msg(if (staking) "stakeStatus" else "turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = liveSeats.map { x -> SeatRow(x, if (staking) emptyList() else hands[x].take(1), stakeNote(x)) }
    override fun reveal(seat: Int) = hands[seat] to if (hands[seat].isEmpty()) null else Msg("handCounts", digit(seat).toString())
    override fun value(seat: Int, opt: Opt, rng: Random) = if (staking) stakeValue(seat, opt, rng) else if (opt.id == "DRAW") 5.4 - digit(seat) else 0.0
}

/** Ochko: Jack 2, Queen 3, King 4, Ace 11; two Aces beat everything and the banker wins level scores. */
class OchkoGame(s: GameSetup) : BankingGame(s, seatBank = true) {
    private val stock = s.deck.toMutableList()
    init { startStakes() }

    private fun v(c: Card) = when (c.rank) { 11 -> 2; 12 -> 3; 13 -> 4; 14 -> 11; else -> c.rank }
    private fun total(x: Int) = hands[x].sumOf { v(it) }
    private fun golden(x: Int) = rule("twoAcesGoldenPoint", true) && hands[x].size == 2 && hands[x].all { it.rank == 14 }
    private fun settled(x: Int) = golden(x) || total(x) >= 21

    override fun dealHands() {
        dealFrom(stock, 2)
        turn = banker
        step()
    }

    private fun step() {
        var x = turn
        while (true) {
            if (x == banker && turn == banker && done) return finish()
            x = nextSeat(x)
            turn = x
            done = x == banker
            if (x == banker && players.all { total(it) > 21 && !golden(it) }) return finish()
            if (!settled(x)) return
        }
    }
    private var done = false

    override fun options(seat: Int) = if (staking) stakeOptions(seat) else listOf(Opt("HIT", Msg("drawCard")), Opt("STAND", Msg("stand"), strong = true))
    override fun apply(seat: Int, opt: Opt) {
        if (staking) return applyStake(seat, opt)
        if (opt.id == "HIT") {
            hands[seat] += stock.removeAt(stock.size - 1)
            log("drawsFromStock", SeatRef(seat))
            if (total(seat) > 21) log("busts", SeatRef(seat), total(seat))
            if (total(seat) < 21) return
        } else log("stands", SeatRef(seat))
        if (seat == banker) finish() else step()
    }

    private fun finish() {
        val b = total(banker)
        for (x in players) {
            val t = total(x)
            val win = when {
                golden(x) -> 1
                golden(banker) -> -1
                t > 21 -> -1
                b > 21 || t > b -> 1
                t == b && !rule("bankerWinsTies", true) -> 0
                else -> -1
            }
            pay(x, win * stake[x])
        }
        over = true
    }

    override fun status(viewer: Int) = if (!staking && hands[viewer].isNotEmpty()) Msg("ochkoStatus", SeatRef(turn), total(viewer)) else Msg("stakeStatus", SeatRef(turn))
    override fun rows(viewer: Int) = liveSeats.map { x -> SeatRow(x, emptyList(), Msg("bankRow", stakeNote(x), hands[x].size)) }
    override fun reveal(seat: Int) = hands[seat] to if (hands[seat].isEmpty()) null else Msg("handCounts", total(seat).toString())
    override fun value(seat: Int, opt: Opt, rng: Random) = if (staking) stakeValue(seat, opt, rng) else if (opt.id == "HIT") (if (seat == banker) 15.5 else 16.0) - total(seat) else 0.0
}

/**
 * Baccarat. Punto Banco: bet on either hand or a tie against the house and the draws are fixed. Chemin de Fer:
 * the dealing Seat banks, the largest punter plays the Player hand, and both sides may choose on a five.
 */
class BaccaratGame(s: GameSetup) : BankingGame(s, seatBank = s.rules.boolRule("rotatingPlayerBanker", false)) {
    private val stock = s.deck.toMutableList()
    private val punto = mutableListOf<Card>()
    private val banco = mutableListOf<Card>()
    private var punter = -1
    init { startStakes() }

    override val sides get() = if (seatBank) emptyList() else listOf("PLAYER" to Msg("onPlayer"), "BANKER" to Msg("onBanker"), "TIE" to Msg("onTie"))
    private fun v(c: List<Card>) = PokerVyingEngine.evaluateBaccaratHand(c).total
    private fun card() = stock.removeAt(stock.size - 1)

    override fun dealHands() {
        repeat(2) { punto += card(); banco += card() }
        log("baccaratDeal", punto.size)
        if (v(punto) >= 8 || v(banco) >= 8) return finish()
        if (!seatBank) {
            if (v(punto) <= 5) punto += card()
            if (bankDraws()) banco += card()
            return finish()
        }
        // The largest stake plays for all the punters.
        punter = players.maxBy { stake[it] }
        hands[punter] += punto
        hands[banker] += banco
        when (v(punto)) {
            in 0..4 -> { punto += card(); toBanker() }
            5 -> turn = punter
            else -> toBanker()
        }
    }

    /** The fixed table for the banker's third card. */
    private fun bankDraws(): Boolean {
        val b = v(banco)
        val third = punto.getOrNull(2)?.let { v(listOf(it)) } ?: return b <= 5
        return when (b) { in 0..2 -> true; 3 -> third != 8; 4 -> third in 2..7; 5 -> third in 4..7; 6 -> third in 6..7; else -> false }
    }

    private fun toBanker() { if (v(banco) >= 7) finish() else turn = banker }

    override fun options(seat: Int) = if (staking) stakeOptions(seat) else listOf(Opt("DRAW", Msg("drawCard")), Opt("STAND", Msg("stand")))
    override fun apply(seat: Int, opt: Opt) {
        if (staking) return applyStake(seat, opt)
        val h = if (seat == banker) banco else punto
        if (opt.id == "DRAW") { h += card(); log("drawsCard", SeatRef(seat), h.last()) } else log("stands", SeatRef(seat))
        if (seat == banker) finish() else toBanker()
    }

    private fun finish() {
        val p = v(punto)
        val b = v(banco)
        log("baccaratResult", p, b)
        for (x in players) pay(x, when {
            seatBank -> if (p > b) stake[x] else if (p < b) -stake[x] else 0
            bet[x] == "TIE" -> if (p == b) stake[x] * 8 else -stake[x]
            p == b -> 0
            (bet[x] == "PLAYER") == (p > b) -> if (bet[x] == "BANKER" && rule("bankerCommission", true)) stake[x] - (stake[x] + 19) / 20 else stake[x]
            else -> -stake[x]
        })
        over = true
    }

    override fun handView(viewer: Int): List<Card> = emptyList()
    override fun table(viewer: Int): List<Card> = when {
        over -> punto + banco
        viewer == punter -> punto
        viewer == banker -> banco + punto.drop(2)
        else -> punto.drop(2)
    }
    override fun piles(viewer: Int) = listOf(CardPile(punto.toList(), Msg("onPlayer")), CardPile(banco.toList(), Msg("onBanker")))
    override fun status(viewer: Int): Msg = if (staking) Msg("stakeStatus", SeatRef(turn)) else Msg("baccaratStatus", SeatRef(turn), if (turn == viewer) v(if (viewer == banker) banco else punto).toString() else "?")
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), stakeNote(it)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = emptyList<Card>() to betNote(seat)
    override fun decidingCards() = if (punto.isEmpty()) null else
        listOf(Msg("sideScores", Msg("onPlayer"), v(punto)) to punto.toList(), Msg("sideScores", Msg("onBanker"), v(banco)) to banco.toList())
    override fun value(seat: Int, opt: Opt, rng: Random) = when {
        staking -> if (opt.id == "SIDE:TIE") -1.0 else stakeValue(seat, opt, rng)
        seat == banker -> if ((opt.id == "DRAW") == bankDraws()) 1.0 else 0.0
        else -> rng.nextDouble()
    }
}

/** Red Dog: two posts, a stake that may be doubled, and a third card that should fall between them. */
class RedDogGame(s: GameSetup) : BankingGame(s, seatBank = false) {
    private val stock = s.deck.toMutableList()
    private val posts = mutableListOf<Card>()
    private var spread = 0
    private var asked = 0
    override val reserve get() = 2
    init { startStakes() }

    override fun dealHands() {
        repeat(2) { posts += stock.removeAt(stock.size - 1) }
        log("postsShown", posts.toList())
        spread = kotlin.math.abs(posts[0].rank - posts[1].rank) - 1
        if (spread <= 0) return finish()
        turn = nextSeat(dealer)
    }

    override fun options(seat: Int) = if (staking) stakeOptions(seat) else listOf(Opt("STAY", Msg("keepStake")), Opt("DOUBLE", Msg("doubleStake", stake[seat] * 2), strong = true))
    override fun apply(seat: Int, opt: Opt) {
        if (staking) return applyStake(seat, opt)
        if (opt.id == "DOUBLE") { stake[seat] *= 2; log("doublesStake", SeatRef(seat), stake[seat]) }
        if (++asked == players.size) finish() else turn = nextSeat(seat)
    }

    private fun finish() {
        val third = if (spread == 0) null else stock.removeAt(stock.size - 1).also { posts += it; log("thirdCard", it) }
        val k = when {
            // Neighbours push; a pair pays eleven to one on a third of its kind and otherwise pushes.
            third == null -> 0
            spread < 0 -> if (third.rank == posts[0].rank) 11 else 0
            third.rank in minOf(posts[0].rank, posts[1].rank) + 1 until maxOf(posts[0].rank, posts[1].rank) -> when (spread) { 1 -> 5; 2 -> 4; 3 -> 2; else -> 1 }
            else -> -1
        }
        for (x in players) pay(x, stake[x] * k)
        over = true
    }

    override fun table(viewer: Int) = posts.toList()
    override fun status(viewer: Int) = if (staking) Msg("stakeStatus", SeatRef(turn)) else Msg("spreadStatus", SeatRef(turn), spread)
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), stakeNote(it)) }
    override fun value(seat: Int, opt: Opt, rng: Random) = if (staking) stakeValue(seat, opt, rng) else if (opt.id == "DOUBLE") spread - 6.5 else 0.0
}

/** Andar Bahar: cards go to the two sides in turn until one matches the middle card. */
class AndarBaharGame(s: GameSetup) : BankingGame(s, seatBank = false) {
    private val stock = s.deck.toMutableList()
    private val joker = stock.removeAt(stock.size - 1)
    private val piles = List(2) { mutableListOf<Card>() }
    /** A black middle card starts with Andar, a red one with Bahar. */
    private val start = if (isRed(joker)) 1 else 0
    init { startStakes(); log("middleCard", joker) }

    override val sides get() = listOf("0" to Msg("onAndar"), "1" to Msg("onBahar"))
    override fun options(seat: Int) = stakeOptions(seat)
    override fun apply(seat: Int, opt: Opt) = applyStake(seat, opt)
    override fun dealHands() {
        var side = start
        while (true) {
            val c = stock.removeAt(stock.size - 1)
            piles[side] += c
            if (c.rank == joker.rank) break
            side = 1 - side
        }
        log("matchFalls", piles[side].last(), Msg(if (side == 0) "onAndar" else "onBahar"), piles[0].size + piles[1].size)
        for (x in players) pay(x, if (bet[x] != "$side") -stake[x] else if (side == start && rule("firstSideCommission", true)) (stake[x] * 9 + 5) / 10 else stake[x])
        over = true
    }

    override fun table(viewer: Int) = listOf(joker) + piles[0].takeLast(1) + piles[1].takeLast(1)
    override fun piles(viewer: Int) = listOfNotNull(CardPile(listOf(joker), Msg("pileMiddle")), piles[0].lastOrNull()?.let { CardPile(listOf(it), Msg("onAndar")) }, piles[1].lastOrNull()?.let { CardPile(listOf(it), Msg("onBahar")) })
    override fun status(viewer: Int) = Msg("stakeStatus", SeatRef(turn))
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), stakeNote(it)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = emptyList<Card>() to betNote(seat)
    override fun value(seat: Int, opt: Opt, rng: Random) = stakeValue(seat, opt, rng)
}

/** Island Stud: an ante against the house, one dealer card showing; fold or raise twice the ante. */
class IslandStudGame(s: GameSetup) : BankingGame(s, seatBank = false) {
    override val handOrder get() = HandOrder.SUIT_OR_RANK
    private val stock = s.deck.toMutableList()
    private val house = mutableListOf<Card>()
    private val raised = BooleanArray(n)
    private val folded = BooleanArray(n)
    private var asked = 0
    override val reserve get() = 3
    init { startStakes() }

    override fun dealHands() {
        dealFrom(stock, 5)
        repeat(5) { house += stock.removeAt(stock.size - 1) }
        turn = nextSeat(dealer)
    }

    override fun options(seat: Int) = if (staking) stakeOptions(seat) else listOf(Opt("FOLD", Msg("fold")), Opt("RAISE", Msg("raiseBy", stake[seat] * 2), strong = true))
    override fun apply(seat: Int, opt: Opt) {
        if (staking) return applyStake(seat, opt)
        raised[seat] = opt.id == "RAISE"
        folded[seat] = !raised[seat]
        log(if (raised[seat]) "raises" else "folds", SeatRef(seat))
        if (++asked == players.size) finish() else turn = nextSeat(seat)
    }

    private fun bonus(e: EvaluatedHand) = when (e.category) {
        HandCategory.STRAIGHT_FLUSH -> if (e.scoreVector.any { it == 14 }) 100 else 50
        HandCategory.FOUR_OF_A_KIND -> 20
        HandCategory.FULL_HOUSE -> 7
        HandCategory.FLUSH -> 5
        HandCategory.STRAIGHT -> 4
        HandCategory.THREE_OF_A_KIND -> 3
        HandCategory.TWO_PAIR -> 2
        else -> 1
    }

    private fun finish() {
        val h = pokerRank(house)
        val ranks = house.map { it.rank }
        // The dealer needs Ace-King or better to play.
        val plays = h.category != HandCategory.HIGH_CARD || (14 in ranks && 13 in ranks)
        log(if (plays) "dealerQualifies" else "dealerFails", house.toList())
        for (x in players) {
            if (stake[x] == 0) continue
            if (!raised[x]) { pay(x, -stake[x]); continue }
            val e = pokerRank(hands[x])
            val c = e.compareTo(h)
            pay(x, if (!plays) stake[x] else if (c > 0) stake[x] + stake[x] * 2 * bonus(e) else if (c < 0) -3 * stake[x] else 0)
        }
        over = true
    }

    override fun table(viewer: Int) = if (over) house.toList() else house.mapIndexed { i, c -> if (i == 0) c else faceDown(i, c) }
    override fun status(viewer: Int) = Msg(if (staking) "stakeStatus" else "turnOf", SeatRef(turn))
    override fun rows(viewer: Int) = liveSeats.map { SeatRow(it, emptyList(), if (folded[it]) Msg("foldedNote") else stakeNote(it)) }
    override fun decidingCards() = if (house.isEmpty()) null else listOf(Msg("dealerHand", Msg("poker${pokerRank(house).category.name}")) to house.toList())
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to if (folded[seat]) Msg("foldedNote") else if (hands[seat].size == 5) Msg("poker${pokerRank(hands[seat]).category.name}") else null
    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (staking) return stakeValue(seat, opt, rng)
        val e = pokerRank(hands[seat])
        val r = hands[seat].map { it.rank }
        val good = e.category != HandCategory.HIGH_CARD || (14 in r && 13 in r && (12 in r || house[0].rank in r))
        return if ((opt.id == "RAISE") == good) 1.0 else 0.0
    }
}

/** Chinese Poker: set 13 cards as a front of three, a middle and a back of five, each at least as strong as the last. */
class ChinesePokerGame(s: GameSetup) : TableGame(s) {
    private val rowsOf = List(n) { mutableListOf<List<Card>>() }
    private val royalties = rule("royaltiesEnabled", true)
    init { dealFrom(s.deck.toMutableList(), 13); turn = nextSeat(dealer) }

    private fun front(c: List<Card>): EvaluatedHand {
        val g = c.groupBy { it.rank }.entries.sortedWith(compareByDescending<Map.Entry<Int, List<Card>>> { it.value.size }.thenByDescending { it.key })
        return when (g[0].value.size) {
            3 -> EvaluatedHand(HandCategory.THREE_OF_A_KIND, listOf(3, g[0].key))
            2 -> EvaluatedHand(HandCategory.ONE_PAIR, listOf(1, g[0].key, g[1].key))
            else -> EvaluatedHand(HandCategory.HIGH_CARD, listOf(0) + g.map { it.key })
        }
    }

    private fun legal(r: List<List<Card>>) = PokerVyingEngine.isValidChinesePokerSplit(r[0], r[1], r[2], com.cardgames.core.model.Ruleset("cp", PokerVyingEngine.FAMILY_ID, "cp", "cp", "french-52"))
    private fun left(x: Int) = hands[x].filter { c -> rowsOf[x].none { c in it } }

    override fun handView(viewer: Int) = left(viewer)
    override fun selectable(seat: Int) = left(seat).map { it.id }.toSet()
    override fun options(seat: Int): List<Opt> = listOf(Opt("AUTO", Msg("arrangeForMe"), strong = true)) + if (rowsOf[seat].isEmpty()) emptyList() else listOf(Opt("BACK", Msg("startOver")))
    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = setOf(if (rowsOf[seat].isEmpty()) 3 else 5)
    override fun match(seat: Int, cards: List<Card>) = when {
        rowsOf[seat].isEmpty() && cards.size == 3 -> listOf(Opt("ROW", Msg("asFrontRow"), cards, button = false))
        rowsOf[seat].size == 1 && cards.size == 5 -> listOf(Opt("ROW", Msg("asMiddleRow"), cards, button = false))
        else -> emptyList()
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id) {
            "BACK" -> { rowsOf[seat].clear(); return }
            "AUTO" -> { rowsOf[seat].clear(); rowsOf[seat] += arrange(hands[seat]) }
            else -> {
                rowsOf[seat] += opt.cards.toList()
                if (rowsOf[seat].size < 2) return
                rowsOf[seat] += left(seat)
            }
        }
        log("setsRows", SeatRef(seat))
        if (seat == dealer) finish() else turn = nextSeat(seat)
    }

    private fun eval(row: Int, c: List<Card>) = if (row == 0) front(c) else pokerRank(c)

    /** Royalty points for a legal hand's big rows. */
    private fun royalty(row: Int, e: EvaluatedHand): Int = when (row) {
        0 -> if (e.category == HandCategory.THREE_OF_A_KIND) 3 else 0
        else -> when (e.category) { HandCategory.FULL_HOUSE -> if (row == 1) 2 else 0; HandCategory.FOUR_OF_A_KIND -> 4 * (if (row == 1) 2 else 1); HandCategory.STRAIGHT_FLUSH -> 5 * (if (row == 1) 2 else 1); else -> 0 }
    }

    private fun finish() {
        val ok = List(n) { legal(rowsOf[it]) }
        for (x in 0 until n) if (!ok[x]) log("foulsRows", SeatRef(x))
        for (a in 0 until n) for (b in a + 1 until n) {
            var net = when {
                ok[a] && ok[b] -> (0..2).sumOf { r -> eval(r, rowsOf[a][r]).compareTo(eval(r, rowsOf[b][r])).coerceIn(-1, 1) }
                ok[a] -> 3
                ok[b] -> -3
                else -> 0
            }
            val scoop = if (ok[a] && ok[b]) (0..2).map { r -> eval(r, rowsOf[a][r]).compareTo(eval(r, rowsOf[b][r])) }.let { l -> l.all { it > 0 } || l.all { it < 0 } } else ok[a] != ok[b]
            if (scoop && rule("scoopBonusEnabled", true)) net *= 2
            if (royalties) net += (0..2).sumOf { r -> (if (ok[a]) royalty(r, eval(r, rowsOf[a][r])) else 0) - (if (ok[b]) royalty(r, eval(r, rowsOf[b][r])) else 0) }
            points[a] += net
            points[b] -= net
        }
        over = true
    }

    /** Strongest back first, then the best middle that stays below it. */
    private fun arrange(cards: List<Card>): List<List<Card>> {
        fun five(c: List<Card>) = combos(c, 5).map { it to pokerRank(it) }.sortedByDescending { it.second }
        var best: List<List<Card>>? = null
        var top = -1.0
        for ((back, be) in five(cards).distinctBy { it.second.category to it.second.scoreVector }.take(14)) {
            val rest = cards - back.toSet()
            for ((mid, me) in five(rest).distinctBy { it.second.category to it.second.scoreVector }.take(10)) {
                if (me > be) continue
                val fr = rest - mid.toSet()
                val fe = front(fr)
                if (fe > me) continue
                val v = be.category.ordinal * 1.0 + me.category.ordinal * 1.7 + fe.category.ordinal * 3.0 + (fe.scoreVector[1]) * 0.12 + (me.scoreVector.getOrNull(1) ?: 0) * 0.05
                if (v > top) { top = v; best = listOf(fr, mid, back) }
            }
        }
        return best!!
    }

    private fun <T> combos(l: List<T>, k: Int): List<List<T>> = if (k == 0) listOf(emptyList()) else if (l.size < k) emptyList() else combos(l.drop(1), k - 1).map { listOf(l[0]) + it } + combos(l.drop(1), k)

    override val target: Int? get() = rule("matchTarget", 0).takeIf { it > 0 }
    override fun table(viewer: Int) = rowsOf[viewer].flatten()
    override fun piles(viewer: Int) = rowsOf[viewer].mapIndexed { i, row -> CardPile(row, Msg(listOf("rowFront", "rowMiddle", "rowBack")[i])) }
    override fun status(viewer: Int) = when { viewer != turn -> Msg("turnOf", SeatRef(turn)); rowsOf[viewer].isEmpty() -> Msg("pickFront"); else -> Msg("pickMiddle") }
    override fun reveal(seat: Int) = rowsOf[seat].flatten() to rowsOf[seat].takeIf { it.size == 3 }?.let { r -> Msg("threeRows", (0..2).map { Msg("poker${eval(it, r[it]).category.name}") }.let { l -> l[0] }, Msg("poker${eval(1, r[1]).category.name}"), Msg("poker${eval(2, r[2]).category.name}")) }
    override fun value(seat: Int, opt: Opt, rng: Random) = if (opt.id == "AUTO") 1.0 else -9.0
}

private val keeps = setOf("bankruptcyMode")
private val stakeRule = GameRules.pick("ante", 5, listOf(1, 5, 10, 25), "Smallest Stake", "The least a Player may stake on a Deal.")

internal val bankingGames: Map<String, GameSpec> = mapOf(
    "oicho-kabu" to GameSpec(chips = true, keeps = keeps, drops = setOf("holeCardsPerSeat"), houseRules = listOf(stakeRule, GameRules.flag("arashiEnabled", true, "Arashi", "Three of a kind beats everything and pays three times the stake."))) { KabuGame(it) },
    "ochko-twenty-one" to GameSpec(chips = true, keeps = keeps, drops = setOf("holeCardsPerSeat", "targetTotal", "ochkoCourtValues"), houseRules = listOf(stakeRule,
        GameRules.flag("twoAcesGoldenPoint", true, "Golden Point", "Two Aces beat every other hand."),
        GameRules.flag("bankerWinsTies", true, "Banker Wins Ties", "Level scores go to the banker. Off: the stake is returned."))) { OchkoGame(it) },
    "baccarat-punto-banco" to GameSpec(chips = true, keeps = keeps, packs = { _, _ -> 6 }, drops = setOf("holeCardsPerSeat", "deckCopies"), houseRules = listOf(stakeRule,
        GameRules.flag("rotatingPlayerBanker", false, "Chemin De Fer", "The dealing Player banks and may choose to draw. Off: Punto Banco, where everyone bets against the house and draws are fixed."),
        GameRules.flag("bankerCommission", true, "Banker Commission", "In Punto Banco a winning Banker bet pays 5% commission."))) { BaccaratGame(it) },
    "red-dog-acey-deucey" to GameSpec(chips = true, keeps = keeps, drops = setOf("holeCardsPerSeat"), houseRules = listOf(stakeRule)) { RedDogGame(it) },
    "andar-bahar" to GameSpec(chips = true, keeps = keeps, drops = setOf("holeCardsPerSeat", "alternatingMatchDeal"), houseRules = listOf(stakeRule,
        GameRules.flag("firstSideCommission", true, "First Side Pays 0.9", "The side dealt to first wins slightly more often, so it pays nine for ten."))) { AndarBaharGame(it) },
    "island-stud" to GameSpec(chips = true, keeps = keeps, drops = setOf("holeCardsPerSeat", "dealerQualifiesAceKing"), houseRules = listOf(stakeRule)) { IslandStudGame(it) },
    "chinese-poker" to GameSpec(rowSizes = listOf(3, 5, 5), drops = setOf("holeCardsPerSeat"), houseRules = listOf(
        GameRules.flag("scoopBonusEnabled", true, "Scoop Doubles", "Winning all three rows counts double."),
        GameRules.flag("royaltiesEnabled", true, "Royalties", "Bonus points for three of a kind in front and for big middles and backs."),
        GameRules.target(0, 0, 20, 50))) { ChinesePokerGame(it) }
)
