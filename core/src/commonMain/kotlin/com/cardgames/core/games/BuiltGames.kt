package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.HouseRuleSpec
import com.cardgames.core.model.Ruleset
import kotlin.math.abs
import kotlin.random.Random

/**
 * The parts Players put together in the Game Builder. Every part is a rule some catalog game already plays, and
 * each kind of game reads its parts from the house rules of its Ruleset, so a built game travels, pauses and
 * replays like any other.
 */
internal object BuiltRules {
    const val TRICKS = "custom-tricks"
    const val MATCHING = "custom-matching"
    const val CLIMBING = "custom-climbing"
    const val RUMMY = "custom-rummy"

    const val DECK = "gameDeck"
    const val HAND = "dealtCards"

    private const val JOKERS = DeckSystemIds.FRENCH_54_JOKERS

    private fun deck(vararg ids: String) = GameRules.pick(DECK, ids[0], ids.toList(), "Deck", "The cards the game is played with. More packs are added when the table needs them.")
    private fun hand(default: Int, vararg sizes: Int) =
        GameRules.pick(HAND, default, sizes.toList(), "Cards Dealt", if (0 in sizes) "Cards each Player starts with. All shares out the whole deck." else "Cards each Player starts with.")
    private fun rank(key: String, default: Int, label: String, description: String) = GameRules.pick(key, default, listOf(0) + (2..14), label, description)
    private fun flag(key: String, on: Boolean, label: String, description: String) = GameRules.flag(key, on, label, description)

    val tricks = listOf(
        deck(DeckSystemIds.FRENCH_52, DeckSystemIds.STRIPPED_36, DeckSystemIds.STRIPPED_32, DeckSystemIds.FIVE_SUIT_65),
        hand(0, 0, 5, 7, 10, 13),
        flag("drawAfterTrick", false, "Draw After Each Trick", "Everybody draws a card after each trick until the stock runs out. Needs cards left over from the deal."),
        GameRules.pick("passCount", 0, listOf(0, 1, 2, 3), "Pass Cards", "Everybody passes this many cards to the left before play."),
        flag("partnersPlay", false, "Partners", "With four or six Players, every other Seat plays on the same side. Other tables play alone."),
        GameRules.pick("trumpMode", "TURNED_UP", listOf("NO_TRUMP", "TURNED_UP", "FIXED", "CHOSEN"), "Trumps", "How the trump suit is found. The fixed suit is Spades; a chosen one is named by the Player after the dealer."),
        flag("mustFollowSuit", true, "Must Follow Suit", "Whoever holds the suit led has to play it."),
        flag("mustTrumpIn", false, "Must Trump", "Whoever cannot follow suit has to play a trump."),
        flag("mustBeatTrick", false, "Must Beat The Trick", "Whoever can beat the best card of the trick has to."),
        flag("mustBreakTrump", false, "Must Break Trump", "Nobody leads a trump until one has been played on another suit."),
        flag("aceTenPointOrder", false, "Ace-Ten Rank Order", "The Ten ranks just below the Ace."),
        flag("bowersEnabled", false, "Right & Left Bowers", "The Jack of trumps is the best card, and the other Jack of its color comes second."),
        flag("reverseRankOrder", false, "Low Cards Win", "The lowest card of a suit is the best one."),
        GameRules.pick("trickPoints", "TRICKS", listOf("TRICKS", "CARDS", "HEARTS"), "What Scores", "Every trick counts 1. Card points: Ace 11, Ten 10, King 4, Queen 3, Jack 2. Penalty cards: each Heart 1 and the Queen of Spades 13."),
        GameRules.pick("lastTrickBonus", 0, listOf(0, 1, 5, 10), "Last Trick Bonus", "Extra points for the last trick."),
        flag("takeFewest", false, "Fewest Points Win", "The points count against whoever takes them, and the lowest total wins the Match."),
        flag("exactBids", false, "Exact Bids", "Everybody says how many tricks they will take. Being exactly right is worth 10 points; when the fewest points win, being wrong costs 10."),
        GameRules.target(50, 0, 10, 25, 50, 100, 200, 500)
    )

    /** Rules that give one rank a power, wild cards first. */
    val powerKeys = listOf("wildRank", "drawTwoRank", "drawThreeRank", "skipRank", "turnRank", "againRank", "coverRank", "marketRank", "swapRank", "rotateRank")

    val matching = listOf(
        deck(DeckSystemIds.FRENCH_52, JOKERS, DeckSystemIds.STRIPPED_36, DeckSystemIds.STRIPPED_32),
        hand(7, 4, 5, 7, 9),
        rank("wildRank", 8, "Wild Rank", "Fits on anything, and its Player names the suit that follows."),
        rank("drawTwoRank", 2, "Draw Two Rank", "The next Player picks up two cards."),
        rank("drawThreeRank", 0, "Draw Three Rank", "The next Player picks up three cards."),
        rank("skipRank", 0, "Skip Rank", "The next Player misses a turn."),
        rank("turnRank", 0, "Reverse Rank", "The direction of play turns around."),
        rank("againRank", 0, "Play Again Rank", "The same Player has another turn."),
        rank("coverRank", 0, "Cover Rank", "Its Player has to cover it at once with a card of its suit or rank."),
        rank("marketRank", 0, "Everybody Draws Rank", "Everybody else draws a card, and the same Player has another turn."),
        rank("swapRank", 0, "Swap Hands Rank", "Its Player swaps hands with somebody."),
        rank("rotateRank", 0, "Rotate Hands Rank", "All hands move one Seat in the direction of play."),
        flag("stackDrawPenalties", true, "Stack Draw Penalties", "A pick-up card may be answered with another one, and the cards add up."),
        flag("drawUntilPlayable", false, "Draw Until Playable", "Keep drawing until a card fits. Off: draw one card."),
        flag("severalAtOnce", false, "Several At Once", "Cards of one rank may be played together."),
        flag("lastCardCall", false, "Call The Last Card", "Whoever forgets to announce their last card picks up two."),
        flag("plainFinish", false, "Finish On A Plain Card", "Nobody may go out with a card that has a power."),
        GameRules.pick("goingOut", "WINNER", listOf("WINNER", "OWN", "WIN"), "Going Out", "What a Deal is worth: the winner scores the points left in the other hands, everybody keeps their own points and the lowest total wins, or the winner scores 1."),
        GameRules.target(100, 0, 3, 5, 10, 50, 100, 200, 500)
    )

    val climbing = listOf(
        deck(DeckSystemIds.FRENCH_52, JOKERS, DeckSystemIds.STRIPPED_36),
        hand(0, 0, 7, 10, 13),
        flag("twosHigh", true, "Twos High", "Twos rank above Aces."),
        flag("jokersStandIn", false, "Wild Jokers", "A Joker may stand for any card in a combination."),
        flag("suitsBreakTies", false, "Suits Break Ties", "Between equal ranks the higher suit wins: Diamonds, Clubs, Hearts, Spades."),
        GameRules.pick("shortestRun", 0, listOf(0, 3, 5), "Shortest Run", "Cards of consecutive ranks may be played together, at least this many."),
        flag("pairRuns", false, "Runs Of Pairs", "Two or more consecutive pairs may be played together."),
        flag("fullHouses", false, "Full Houses", "Three of a kind may carry a pair."),
        flag("fourBombs", false, "Bombs", "Four of a kind beats every other play."),
        flag("revolutionEnabled", false, "Revolution", "Four of a kind turns the order of the ranks upside down."),
        flag("eightStopsTrick", false, "Eights Stop The Trick", "A play with an Eight clears the table and its Player leads again."),
        flag("matchRankSkipsNext", false, "Matching Skips", "Playing the same rank as the last play is allowed and skips the next Player."),
        flag("passIsFinal", true, "A Pass Is Final", "Whoever passes is out until the table is cleared."),
        flag("mustBeatIfAble", false, "Must Beat If Able", "Nobody may pass while holding a play that beats the table."),
        flag("lowCardOpens", true, "Lowest Card Opens", "Every Deal starts with the lowest card. Off: only the first Deal does."),
        GameRules.pick("climbScore", "PLACES", listOf("PLACES", "WIN", "LEFT"), "How Places Score", "Each place counts a point for every Player behind it, only the first one out scores 1, or the Deal stops there and every card left costs a point."),
        GameRules.target(10, 0, 3, 5, 10, 25, 50, 100)
    )

    val rummy = listOf(
        deck(DeckSystemIds.FRENCH_52, JOKERS),
        hand(10, 7, 10, 13),
        rank("wildRank", 0, "Wild Rank", "Stands for any card in a set or run."),
        GameRules.pick("meldKinds", "BOTH", listOf("BOTH", "SETS", "RUNS"), "Melds", "What the cards are collected into: sets of one rank, runs of one suit, or both."),
        GameRules.pick("shortestMeld", 3, listOf(3, 4), "Shortest Meld", "Cards a set or run needs at least. Sets never need more than three."),
        GameRules.pick("closeLimit", 10, listOf(0, 5, 10, 25), "Closing Limit", "Most deadwood a hand may hold to close."),
        flag("takeDiscards", true, "Take The Discard", "The last card thrown away may be taken instead of a card from the stock."),
        flag("layOffCards", true, "Lay Off", "The others may add their loose cards to the melds of whoever closes."),
        GameRules.pick("closeBonus", 10, listOf(0, 10, 25), "Clean Hand Bonus", "Extra points for closing with every card melded."),
        GameRules.pick("undercut", 10, listOf(0, 10, 25), "Undercut Bonus", "Points the closer loses when somebody holds as little or less."),
        GameRules.pick("rummyScore", "WINNER", listOf("WINNER", "OWN", "WIN"), "Going Out", "What a Deal is worth: the winner scores the points left in the other hands, everybody keeps their own points and the lowest total wins, or the winner scores 1."),
        GameRules.target(100, 0, 3, 5, 10, 50, 100, 200, 500)
    )

    val specs: Map<String, List<HouseRuleSpec>> = mapOf(TRICKS to tricks, MATCHING to matching, CLIMBING to climbing, RUMMY to rummy)

    /** Packs needed to deal everybody their cards with [spare] of them left over. */
    fun packs(rules: Ruleset, presetId: String, n: Int): Int {
        val p = Parts(rules, specs.getValue(presetId))
        val size = when (p.text(DECK)) { JOKERS -> 54; DeckSystemIds.STRIPPED_36 -> 36; DeckSystemIds.STRIPPED_32 -> 32; DeckSystemIds.FIVE_SUIT_65 -> 65; else -> 52 }
        val hand = p.number(HAND)
        val need = when (presetId) {
            MATCHING -> n * hand + size / 3
            RUMMY -> n * (hand + 4)
            CLIMBING -> n * if (hand == 0) 6 else hand
            // The turned-up trump comes out of the deck as well.
            else -> n * (if (hand == 0) 4 else hand) + 1
        }
        return (need + size - 1) / size
    }
}

/** Reads the parts of a built game. A value the part does not offer (an edited share code) counts as its default. */
internal class Parts(private val rules: Ruleset, specs: List<HouseRuleSpec>) {
    private val byKey = specs.associateBy { it.key }
    fun text(key: String): String = byKey.getValue(key).let { p -> rules.houseRules[key]?.takeIf { it in p.allowedValues } ?: p.defaultValue }
    fun number(key: String): Int = text(key).toInt()
    fun on(key: String): Boolean = text(key) == "true"
}

/** A trick game put together from parts. */
class BuiltTrickGame(s: GameSetup) : TrickCallGame(s) {
    private val p = Parts(s.rules, BuiltRules.tricks)
    private val scoring = p.text("trickPoints")
    private val fewest = p.on("takeFewest")
    private val bidding = p.on("exactBids")
    private val passing = p.number("passCount")
    private val breaking = p.on("mustBreakTrump")
    private val bowers = p.on("bowersEnabled")
    private val lastBonus = p.number("lastTrickBonus")
    override val teams = if (p.on("partnersPlay") && (n == 4 || n == 6)) listOf((0 until n step 2).toList(), (1 until n step 2).toList()) else null

    private val stock = s.deck.toMutableList()
    private val size = p.number(BuiltRules.HAND).let { if (it == 0) stock.size / n else it }
    private val given = arrayOfNulls<List<Card>>(n)
    private var stage = "TRUMP"
    private var broken = false
    private var lastWinner = -1

    /** Every rank's place in its suit, 14 for the best one. */
    private val level: Map<Int, Int> = run {
        val tens = p.on("aceTenPointOrder")
        val low = p.on("reverseRankOrder")
        s.deck.distinctBy { it.rank }.sortedByDescending { c -> (if (tens) tenHigh(c) else c.rank) * (if (low) -1 else 1) }.withIndex().associate { (i, c) -> c.rank to 14 - i }
    }

    init {
        val turned = stock.first()
        dealFrom(stock, size)
        if (p.on("drawAfterTrick")) repeat(stock.size % n) { stock.removeAt(stock.size - 1) } else stock.clear()
        turn = nextSeat(dealer)
        when (p.text("trumpMode")) {
            "TURNED_UP" -> { trumps = turned.suit; log("trumpTurned", turned); begin() }
            "FIXED" -> { trumps = "SPADES"; log("trumpIs", SuitRef("SPADES")); begin() }
            "NO_TRUMP" -> { log("noTrumpsThisTime"); begin() }
        }
    }

    /** Moves on to the next thing to settle before play. */
    private fun begin() {
        stage = if (passing > 0 && given.any { it == null }) "PASS" else if (bidding && bids.any { it < 0 }) "BID" else "PLAY"
        turn = nextSeat(dealer)
    }

    private fun left(c: Card) = bowers && trumps != null && c.rank == 11 && c.suit != trumps && c.suit in blackOrRed && trumps in blackOrRed && isRed(c) == (trumps == "HEARTS" || trumps == "DIAMONDS")
    override fun suitOf(c: Card) = if (left(c)) trumps!! else c.suit
    override fun power(c: Card) = if (bowers && trumps != null && c.rank == 11 && c.suit == trumps) 16 else if (left(c)) 15 else level.getValue(c.rank)
    override fun pip(c: Card) = when (scoring) {
        "CARDS" -> schafkopfPips(c)
        "HEARTS" -> if (c.suit == "HEARTS") 1 else if (c.suit == "SPADES" && c.rank == 12) 13 else 0
        else -> 0
    }

    override val mustFollow = p.on("mustFollowSuit")
    override val mustTrump = p.on("mustTrumpIn")
    override val mustHead = p.on("mustBeatTrick")
    override val mustOvertrump get() = mustHead
    override fun legal(seat: Int): List<Card> {
        val h = hands[seat]
        if (trick.isEmpty()) return if (breaking && !broken) h.filter { !isTrump(it) }.ifEmpty { h } else h
        if (mustFollow || !mustHead) return super.legal(seat)
        // Free to play anything, but a card that beats the trick has to be used.
        val best = trick[winningIndex(trick)].second
        return h.filter { beats(it, best) }.ifEmpty { h }
    }

    override val calling get() = stage == "BID"
    override val phase get() = when (stage) { "PLAY" -> GamePhase.PLAYING; "PASS" -> GamePhase.PASSING; else -> GamePhase.BIDDING }
    private val suits = s.deck.map { it.suit }.distinct().sorted()
    private fun pass(cards: List<Card>, button: Boolean) = Opt("PASS", Msg("passCards", cards), cards, button = button)
    override fun selectable(seat: Int) = if (stage == "PASS") hands[seat].mapTo(HashSet()) { it.id } else super.selectable(seat)
    override fun match(seat: Int, cards: List<Card>) = if (stage != "PASS") super.match(seat, cards) else if (cards.size == passing && hands[seat].containsAll(cards)) listOf(pass(cards, false)) else emptyList()
    override fun options(seat: Int): List<Opt> = when (stage) {
        "TRUMP" -> suits.map { Opt("TRUMP:$it", Msg("trumpsAre", SuitRef(it))) }
        "PASS" -> listOf(pass(hands[seat].sortedByDescending { unwanted(seat, it) }.take(passing), true))
        "BID" -> bidOpts(0..size + stock.size / n)
        else -> cardOpts(seat)
    }

    override fun apply(seat: Int, opt: Opt) {
        when (stage) {
            "TRUMP" -> { trumps = opt.id.substringAfter(':'); log("makesTrumps", SeatRef(seat), SuitRef(trumps!!)); begin() }
            "PASS" -> {
                given[seat] = opt.cards
                log("passesCards", SeatRef(seat), SeatRef((seat + 1) % n), passing)
                turn = nextSeat(seat)
                if (given.any { it == null }) return
                for (x in 0 until n) take(x, given[x]!!)
                for (x in 0 until n) hands[(x + 1) % n] += given[x]!!
                begin()
            }
            "BID" -> { bids[seat] = opt.id.substringAfter(':').toInt(); log("bidsPoints", SeatRef(seat), bids[seat]); if (bids.any { it < 0 }) turn = nextSeat(seat) else begin() }
            else -> { val c = opt.cards.single(); if (isTrump(c)) broken = true; playTo(seat, c) }
        }
    }

    private fun side(x: Int) = teams?.first { x in it } ?: listOf(x)
    private fun taken(x: Int) = side(x).sumOf { tricks[it] }
    private fun wanted(x: Int) = side(x).sumOf { maxOf(0, bids[it]) }
    private fun worth(x: Int) = side(x).sumOf { if (scoring == "TRICKS") tricks[it] else pipsOf(it) } + if (lastWinner in side(x)) lastBonus else 0

    override fun trickDone(winner: Int, cards: List<Pair<Int, Card>>) {
        if (stock.isNotEmpty()) { for (i in 0 until n) hands[(winner + i) % n] += stock.removeAt(stock.size - 1); return }
        if (hands.any { it.isNotEmpty() }) return
        over = true
        lastWinner = winner
        for (x in 0 until n) {
            points[x] = worth(x)
            if (!bidding) continue
            val hit = taken(x) == wanted(x)
            if (side(x).first() == x) log(if (hit) "meetsQuota" else "missesQuota", side(x).map { SeatRef(it) }, taken(x), wanted(x))
            if (hit != fewest) points[x] += 10
        }
    }

    override val lowerWins get() = fewest
    override val target: Int? get() = p.number("matchTarget").takeIf { it > 0 }
    override fun wants(x: Int) = if (bidding) taken(x) < wanted(x) else !fewest
    override fun trickNote(x: Int) = if (bidding) super.trickNote(x) else if (scoring == "TRICKS") Msg("tricksNote", tricks[x]) else Msg("pointsNote", pipsOf(x))
    override fun status(viewer: Int) = when (stage) { "TRUMP" -> Msg("choosesTrumps", SeatRef(turn)); "PASS" -> Msg("passToStatus", SeatRef(turn), passing, SeatRef((turn + 1) % n)); else -> super.status(viewer) }

    // ---- AI ----

    override val trickBase get() = if (bidding) 6.0 else if (scoring == "TRICKS") 4.0 else 0.5
    override fun gain(c: Card) = if (bidding) 0.0 else super.gain(c)
    /** How much an AI would rather not hold [c]. */
    private fun unwanted(x: Int, c: Card): Double = (power(c) + (if (isTrump(c)) 10 else 0)) * (if (fewest) 1.0 else -1.0) + (if (fewest) pip(c) * 1.5 else -pip(c) * 0.5) - hands[x].count { suitOf(it) == suitOf(c) } * 0.3
    /** Tricks still to come from the stock count as an even share. */
    override fun hope(x: Int) = trickHope(hands[x], trumps, n, { suitOf(it) }, { power(it) }) * 13.0 / maxOf(13, size) + stock.size / n.toDouble() / n
    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (stage) {
        "TRUMP" -> opt.id.substringAfter(':').let { t -> hands[seat].filter { it.suit == t }.sumOf { 4.0 + level.getValue(it.rank) * 0.3 } }
        "PASS" -> 0.0
        "BID" -> -abs(opt.id.substringAfter(':').toInt() - hope(seat))
        else -> super.value(seat, opt, rng)
    }

    private companion object { val blackOrRed = setOf("CLUBS", "SPADES", "HEARTS", "DIAMONDS") }
}

/** What the cards of a matching game put together from parts do. */
internal fun builtMatchStyle(s: GameSetup): MatchStyle {
    val p = Parts(s.rules, BuiltRules.matching)
    val ranks = BuiltRules.powerKeys.associateWith { p.number(it) }
    fun has(key: String): (Card) -> Boolean = ranks.getValue(key).let { r -> { c: Card -> r > 0 && c.rank == r && c.suit != "JOKER" } }
    val wild = has("wildRank")
    val two = has("drawTwoRank")
    val three = has("drawThreeRank")
    val powers = ranks.values.toSet()
    val plain = p.on("plainFinish")
    return MatchStyle(
        CardPowers(
            wild = wild, draws = { if (two(it)) 2 else if (three(it)) 3 else 0 }, skips = has("skipRank"), reverses = has("turnRank"), again = has("againRank"),
            needsCover = has("coverRank"), market = has("marketRank"), swaps = has("swapRank"), rotates = has("rotateRank"),
            free = { it.suit == "JOKER" }, noFinish = { plain && (it.suit == "JOKER" || it.rank in powers) }
        ),
        hand = { p.number(BuiltRules.HAND) }, worth = { if (it.suit == "JOKER" || wild(it)) 50 else pips(it) },
        multi = p.on("severalAtOnce"), callPenalty = if (p.on("lastCardCall")) 2 else 0, penalties = p.text("goingOut") == "OWN", countsWins = p.text("goingOut") == "WIN"
    )
}

/** A climbing game put together from parts. */
class BuiltClimbGame(s: GameSetup) : ClimbGame(s) {
    private val p = Parts(s.rules, BuiltRules.climbing)
    private val twosHigh = p.on("twosHigh")
    private val jokers = p.on("jokersStandIn")
    private val suited = p.on("suitsBreakTies")
    private val run = p.number("shortestRun")
    private val pairRuns = p.on("pairRuns")
    private val houses = p.on("fullHouses")
    private val fours = p.on("fourBombs")
    private val skips = p.on("matchRankSkipsNext")
    private val scoring = p.text("climbScore")
    private var upside = false

    init {
        val stock = s.deck.toMutableList()
        p.number(BuiltRules.HAND).let { if (it == 0) dealAll(stock) else dealFrom(stock, it) }
        if (s.dealNumber == 1 || p.on("lowCardOpens")) {
            val low = hands.flatten().minBy { fine(it) * 1000L + it.id }
            turn = hands.indexOfFirst { low in it }
            opener = low
        } else turn = nextSeat(dealer)
    }

    override fun wild(c: Card) = jokers && c.suit == "JOKER"
    private fun base(c: Card) = if (c.suit == "JOKER") c.rank + 2 else if (c.rank == 2 && twosHigh) 15 else c.rank
    override fun order(c: Card): Int { val o = base(c); return if (upside && c.suit != "JOKER") 17 - o else o }
    private fun fine(c: Card) = order(c) * 4 + maxOf(0, suitsUp.indexOf(c.suit))
    override val passIsFinal = p.on("passIsFinal")
    override val mustBeat = p.on("mustBeatIfAble")

    /** The key of a combination whose rank is [rank]; with suits in play its best card of that rank breaks ties. */
    private fun key(cards: List<Card>, rank: Int) = if (!suited) rank else rank * 4 + (cards.filter { !wild(it) && order(it) == rank }.maxOfOrNull { suitsUp.indexOf(it.suit) } ?: 0).coerceAtLeast(0)
    private fun runKey(cards: List<Card>, width: Int, top: Int) = key(cards, if (upside) 17 - (top - cards.size / width + 1) else top)

    override fun read(cards: List<Card>): List<Combo> {
        val out = mutableListOf<Combo>()
        val low = if (twosHigh) 3 else 2
        if (same(cards)) {
            val shape = when (cards.size) { 1 -> Shape.SINGLE; 2 -> Shape.PAIR; 3 -> Shape.TRIPLE; else -> Shape.QUAD }
            out += Combo(cards, shape, key(cards, setKey(cards)), if (fours && cards.size >= 4) cards.size - 3 else 0)
        }
        if (run > 0) runTop(cards, 1, run, low, 14)?.let { out += Combo(cards, Shape.RUN, runKey(cards, 1, it)) }
        if (pairRuns && cards.size >= 4) runTop(cards, 2, 2, low, 14)?.let { out += Combo(cards, Shape.PAIR_RUN, runKey(cards, 2, it)) }
        if (houses) fullHouse(cards)?.let { out += Combo(cards, Shape.FULL_HOUSE, key(cards, it)) }
        return out
    }

    private fun level(c: Combo, p: Combo) = skips && c.shape == p.shape && c.cards.size == p.cards.size && (if (suited) c.key / 4 == p.key / 4 else c.key == p.key)
    override fun beats(c: Combo, p: Combo) = level(c, p) || super.beats(c, p)
    override fun picksOneRank(seat: Int) = run == 0 && !pairRuns && !houses && !jokers

    override fun played(seat: Int, c: Combo, was: Combo?) {
        val same = was != null && level(c, was)
        if (p.on("revolutionEnabled") && c.shape == Shape.QUAD) {
            upside = !upside
            log("revolution")
            // The play on the table is measured by the new order as well.
            prev = read(c.cards).first { it.shape == c.shape }
        }
        changed()
        if (p.on("eightStopsTrick") && c.cards.any { it.rank == 8 }) { log("clearsPile", SeatRef(seat)); return clear(seat) }
        if (same) log("skipsNext")
        onward(seat, if (same) 1 else 0)
    }

    override fun finished(): Boolean {
        if (scoring == "PLACES") {
            if (outs.size < n - 1) return false
            outs += (0 until n).first { it !in outs }
            outs.forEachIndexed { i, x -> points[x] = n - 1 - i }
            log("finishingOrder", outs.map { SeatRef(it) })
        } else if (scoring == "WIN") points[outs[0]] = 1 else for (x in 0 until n) points[x] = hands[x].size
        over = true
        return true
    }

    override val lowerWins get() = scoring == "LEFT"
    override val unit get() = if (scoring == "WIN") "wins" else "pts"
    override val target: Int? get() = p.number("matchTarget").takeIf { it > 0 }
    override fun status(viewer: Int) = if (upside) Msg("upsideDown", super.status(viewer)) else super.status(viewer)

    private companion object { val suitsUp = listOf("DIAMONDS", "CLUBS", "HEARTS", "SPADES") }
}

/** A rummy game put together from parts: draw, throw, and close with little enough left over. */
class BuiltRummyGame(s: GameSetup) : RummyBase(s) {
    private val p = Parts(s.rules, BuiltRules.rummy)
    private val wildRank = p.number("wildRank")
    private val limit = p.number("closeLimit")
    private val scoring = p.text("rummyScore")
    private val melds = p.text("meldKinds").let { kinds ->
        val least = p.number("shortestMeld")
        // A shape nobody can reach switches that kind of meld off.
        MeldRules(minRun = if (kinds == "SETS") NEVER else least, minSet = if (kinds == "RUNS") NEVER else 3, distinctSuits = true, minNatural = 2,
            wild = { it.suit == "JOKER" || it.rank == wildRank })
    }
    private var picked: Card? = null

    init {
        dealFrom(stock, p.number(BuiltRules.HAND))
        discard += stock.removeAt(stock.size - 1)
        turn = nextSeat(dealer)
    }

    private fun cost(c: Card) = if (c.suit == "JOKER") 20 else pips(c)
    private class Layout(val melds: List<List<Card>>, val rest: List<Card>, val dead: Int)
    private val cache = HashMap<Set<Int>, Layout>()
    private fun layout(cards: List<Card>): Layout = cache.getOrPut(cards.mapTo(HashSet()) { it.id }) {
        melds.arrange(cards, 1500, ::cost).let { (m, r) -> Layout(m, r, r.sumOf { cost(it) }) }
    }

    /** All but the card just taken from the discards, which may not go straight back. */
    override fun selectable(seat: Int) = if (drawn) hands[seat].filter { it != picked }.mapTo(HashSet()) { it.id } else emptySet()
    private fun mayClose(x: Int, c: Card) = layout(hands[x] - c).dead <= limit
    private fun close(x: Int, c: Card): Opt { val d = layout(hands[x] - c).dead; return Opt("CLOSE:${c.id}", Msg(if (d == 0) "closeClean" else "closeWith", c, d), listOf(c), button = true, strong = true) }
    override fun options(seat: Int): List<Opt> = if (!drawn) buildList {
        add(Opt("STOCK", Msg("drawStock"), strong = true))
        if (p.on("takeDiscards")) discard.lastOrNull()?.let { add(Opt("TAKE", Msg("takeCard", it))) }
    } else {
        val may = hands[seat].filter { it != picked }
        // The cheapest close is offered as a button; any other throw that closes can be picked by hand.
        listOfNotNull(may.filter { mayClose(seat, it) }.minWithOrNull(compareBy({ layout(hands[seat] - it).dead }, { -cost(it) }))?.let { close(seat, it) }) + may.map { discardOpt(it) }
    }
    override fun match(seat: Int, cards: List<Card>): List<Opt> {
        val base = super.match(seat, cards)
        val c = cards.singleOrNull() ?: return base
        return if (drawn && c != picked && c in hands[seat] && base.none { it.id.startsWith("CLOSE") } && mayClose(seat, c)) base + close(seat, c) else base
    }

    override fun apply(seat: Int, opt: Opt) {
        when (opt.id.substringBefore(':')) {
            "STOCK" -> { hands[seat] += draw() ?: return nobody(); drawn = true; picked = null; log("drawsFromStock", SeatRef(seat)) }
            "TAKE" -> { val c = discard.removeAt(discard.size - 1); hands[seat] += c; picked = c; drawn = true; log("takesDiscard", SeatRef(seat), c) }
            "CLOSE" -> { toss(seat, opt.cards[0]); log("closes", SeatRef(seat), layout(hands[seat]).dead); settle(seat) }
            else -> {
                toss(seat, opt.cards[0])
                drawn = false
                picked = null
                if (++turnsTaken > n * 60) return nobody()
                turn = nextSeat(seat)
            }
        }
    }

    private fun nobody() { log("deadHand"); over = true }

    /** What [x] is left with after laying off on the melds in [on]. */
    private fun remains(x: Int, on: List<List<Card>>): Int {
        val base = layout(hands[x])
        if (!p.on("layOffCards")) return base.dead
        val table = on.mapNotNull { melds.meld(it) }.toMutableList()
        val rest = base.rest.sortedByDescending { cost(it) }.toMutableList()
        while (rest.any { c -> table.indices.any { i -> melds.extend(table[i], c)?.also { table[i] = it; rest -= c } != null } }) Unit
        return rest.sumOf { cost(it) }
    }

    private fun settle(k: Int) {
        over = true
        val mine = layout(hands[k])
        val dead = (0 until n).map { if (it == k) mine.dead else remains(it, mine.melds) }
        val rival = (0 until n).filter { it != k }.minBy { dead[it] }
        // Closing with nothing left over cannot be undercut.
        val w = if (mine.dead > 0 && dead[rival] <= mine.dead) rival else k
        val extra = if (w != k) p.number("undercut") else if (mine.dead == 0) p.number("closeBonus") else 0
        when (scoring) {
            "WIN" -> points[w] = 1
            "OWN" -> { for (x in 0 until n) points[x] = dead[x]; if (w != k) points[k] += extra else points[k] -= extra }
            else -> points[w] = dead.sumOf { maxOf(0, it - dead[w]) } + extra
        }
        log(if (w == k) (if (mine.dead == 0) "goesGin" else "winsKnock") else "undercuts", SeatRef(w), if (scoring == "OWN") extra else points[w])
    }

    override val lowerWins get() = scoring == "OWN"
    override val unit get() = if (scoring == "WIN") "wins" else "pts"
    override val target: Int? get() = p.number("matchTarget").takeIf { it > 0 }
    override fun status(viewer: Int) = Msg("knockStatus", SeatRef(turn), if (hands[viewer].isEmpty()) 0 else layout(hands[viewer]).dead, limit)
    override fun rows(viewer: Int) = (0 until n).filter { it != viewer }.map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = layout(hands[seat]).let { l -> (l.melds.flatten() + l.rest) to Msg("deadwoodNote", l.dead) }
    override fun handView(viewer: Int) = layout(hands[viewer]).let { l -> l.melds.flatten() + l.rest.sortedWith(compareBy({ it.suit }, { it.rank })) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id.substringBefore(':')) {
        "TAKE" -> {
            val c = discard.last()
            val now = layout(hands[seat]).dead
            if (melds.wild(c)) 5.0 else if (hands[seat].minOf { layout(hands[seat] - it + c).dead } < now - 3 && layout(hands[seat] + c).melds.any { c in it }) 4.0 else -1.0
        }
        "CLOSE" -> { val d = layout(hands[seat] - opt.cards[0]).dead; if (d == 0) 150.0 else if (d <= 5 || turnsTaken < n * 6) 100.0 - d else 40.0 - d }
        "TOSS" -> opt.cards[0].let { c -> val l = layout(hands[seat] - c); 30.0 - l.dead * 0.6 - melds.fit(c, l.rest + c) * 0.8 + cost(c) * 0.1 - (if (melds.wild(c)) 40 else 0) }
        else -> 0.0
    }

    private companion object { const val NEVER = 99 }
}

private fun built(id: String, create: (GameSetup) -> TableGame) = GameSpec(
    packs = { r, n -> BuiltRules.packs(r, id, n) },
    deck = { r, _ -> Parts(r, BuiltRules.specs.getValue(id)).text(BuiltRules.DECK) },
    houseRules = BuiltRules.specs.getValue(id),
    create = create
)

internal val builtGames: Map<String, GameSpec> = mapOf(
    BuiltRules.TRICKS to built(BuiltRules.TRICKS) { BuiltTrickGame(it) },
    BuiltRules.MATCHING to built(BuiltRules.MATCHING) { MatchGame(it, MatchKind.BUILT) },
    BuiltRules.CLIMBING to built(BuiltRules.CLIMBING) { BuiltClimbGame(it) },
    BuiltRules.RUMMY to built(BuiltRules.RUMMY) { BuiltRummyGame(it) }
)
