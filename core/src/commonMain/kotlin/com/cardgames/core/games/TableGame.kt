package com.cardgames.core.games

import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.CardNames
import com.cardgames.core.deck.Card
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.Ruleset
import kotlin.math.abs
import kotlin.random.Random

/**
 * Localizable table text: a key in the `games` section of the gameplay bundles plus its arguments.
 * Arguments may be [SeatRef], [SuitRef], [Card], a list of cards, another [Msg], a number or plain text.
 */
class Msg(val key: String, vararg val args: Any) {
    /** Every card it names, in the order it names them. */
    val cards: List<Card> get() = args.flatMap { cardsIn(it) }

    /** Whether it tells everyone which cards somebody just played, laid down or turned up. */
    val showsPlay: Boolean get() = key in PLAYS && cards.isNotEmpty()

    private fun cardsIn(arg: Any?): List<Card> = when (arg) {
        is Card -> listOf(arg)
        is Collection<*> -> arg.flatMap { cardsIn(it) }
        is Msg -> arg.cards
        else -> emptyList()
    }

    private companion object {
        /** The messages for a move with cards. Those for cards dealt, shown at the end or turned up for trumps are not among them. */
        val PLAYS = setOf(
            "playsCard", "playsCards", "playsBomb", "beatsCard", "attacksWith", "throwsTwin",
            "trails", "captures", "takesPileWith",
            "discards", "discardsCards", "takesDiscard", "melds", "meldsFor", "meldsUpcard", "addsTo", "laysOnTable", "winsWith",
            "flips", "turnsCard", "covers", "callsRank", "cardsShown", "toFoundationBy", "loadsRival", "playsPayoff",
            "saysSnip", "saysSnap", "saysSnorem", "handsOver", "swapsFor", "winsPrize", "takesCards", "trickDiscarded",
            "doubtsPlay", "callsLiarOn",
            "cardFits", "cardBreaks", "replacesSlot", "turnsUpSlot", "fillsPlace", "findsPair", "starterIs"
        )
    }
}

/** Rendered as the display name of the Player in that Seat. */
data class SeatRef(val seat: Int)

/** Rendered as the suit's localized name. */
data class SuitRef(val suit: String)

/** Rendered as a rank index (A, K, 10, ...). */
data class RankRef(val rank: Int)

/**
 * One thing a Seat may do now. With [cards], selecting exactly those cards from the hand performs it;
 * a [button] is also shown for options that are not simply "play this card".
 */
class Opt(
    val id: String,
    val label: Msg,
    val cards: List<Card> = emptyList(),
    val button: Boolean = cards.isEmpty(),
    val strong: Boolean = false
)

/** Cards and a note shown beside a Seat for everyone (melds, piles, lives, tricks). */
class SeatRow(val seat: Int, val cards: List<Card>, val note: Msg? = null)

/** Cards of the table that lie on one another or belong together, and what to write under them. */
class CardPile(val cards: List<Card>, val label: Msg? = null)

/** Everything a Deal starts from. The same setup always replays to the same Deal. */
class GameSetup(
    val presetId: String,
    val rules: Ruleset,
    val seatCount: Int,
    /** The shuffled deck. */
    val deck: List<Card>,
    val dealer: Int,
    val dealNumber: Int,
    /** Match totals before this Deal. */
    val scores: List<Int>,
    /** What the previous Deal's [TableGame.carryOut] returned; empty on the first Deal of a Match. */
    val carry: String,
    /** Play-Chips in front of each Seat, for games settled in chips. */
    val stacks: List<Long>,
    /** Seats not in this Deal (busted out of a chip game). */
    val sittingOut: Set<Int>,
    /** Seats an AI plays. Only races use it, to keep the clock on the AIs while people react. */
    val ai: Set<Int>,
    /** For shuffles and coin flips the rules call for. AI choices never draw from it. */
    val rng: Random
)

/**
 * A Deal of one card game played by its own rules, hosted by [com.cardgames.core.engine.TableMatchController].
 *
 * A game lists what a Seat may do ([options]) and carries one of those out ([apply]). The table UI, AI
 * Players, timeouts, pause/resume and Seat Views all work from that list, so a move that is not listed
 * can never be made. Implementations are mutable but must not change anything outside [apply].
 */
abstract class TableGame(val s: GameSetup) {
    val n: Int = s.seatCount
    val rules: Ruleset get() = s.rules
    val dealer: Int get() = s.dealer
    val hands: List<MutableList<Card>> = List(n) { mutableListOf() }

    /** Points (or Play-Chips) each Seat has gained or lost in this Deal. */
    val points = IntArray(n)
    var turn: Int = 0
    var over: Boolean = false

    /** Set when the whole Match is decided (last life lost, target reached under the game's own rule). */
    var champion: Int? = null
        protected set(value) {
            field = value
            champions = listOfNotNull(value)
        }

    /** Everybody who won the decided Match: [champion], and whoever shares the win with them. */
    var champions: List<Int> = emptyList()
        private set

    /** Gives the Match to whoever of [among] has the best total. Everybody level at the top shares it. */
    protected fun crownBest(among: Iterable<Int> = 0 until n, total: (Int) -> Int = { s.scores[it] + points[it] }) {
        val best = if (lowerWins) among.minOf(total) else among.maxOf(total)
        val level = among.filter { total(it) == best }
        crown(level)
    }

    /** Gives the Match to all of [winners], the one whose total the table shows first. */
    protected fun crown(winners: List<Int>) {
        champion = winners.first()
        champions = winners
    }

    /** The latest finished trick with who played what, for the table to show; null [finishedTrickWinner] means nobody won it. */
    var finishedTrick: List<Pair<Int, Card>> = emptyList()
        private set
    var finishedTrickWinner: Int? = null
        private set
    var finishedTricks = 0
        private set

    protected fun finishTrick(cards: List<Pair<Int, Card>>, winner: Int?) {
        finishedTrick = cards
        finishedTrickWinner = winner
        finishedTricks++
    }

    private val pendingLog = mutableListOf<Msg>()

    fun log(key: String, vararg args: Any) {
        pendingLog += Msg(key, *args)
    }

    /** What [count] points of [seat] come to when they count [times] over. The log shows the sum, so that the result can be followed. */
    protected fun counted(seat: Int, count: Int, times: Int): Int {
        if (times > 1 && count != 0) log("coiffeurScores", SeatRef(seat), count, times, count * times)
        return count * times
    }

    fun drainLog(): List<Msg> = pendingLog.toList().also { pendingLog.clear() }

    /** Legal options for [seat], assuming [mayAct]. Must not be empty while it is that Seat's turn. */
    abstract fun options(seat: Int): List<Opt>

    abstract fun apply(seat: Int, opt: Opt)

    /** Whether [seat] may act now. Races let anyone act; [turn] is then the Seat the AI clock is on. */
    open fun mayAct(seat: Int): Boolean = seat == turn

    /**
     * Whether everybody is moving at once, so a move from another device still counts when others moved while it was on
     * its way. Only for games where an option's id and cards mean the same whatever the others did, or stop being legal.
     */
    open val playsAtOnce: Boolean get() = false

    /** Options performed by selecting [cards]; games with free-form melds or combinations override it. */
    open fun match(seat: Int, cards: List<Card>): List<Opt> {
        val ids = cards.mapTo(HashSet()) { it.id }
        return options(seat).filter { o -> o.cards.size == ids.size && o.cards.all { it.id in ids } }
    }

    open fun selectable(seat: Int): Set<Int> = options(seat).flatMapTo(HashSet()) { o -> o.cards.map { it.id } }

    /**
     * How many cards one move of [seat] can take, given its [listed] options; empty when any number may work.
     * A game whose [match] accepts more than it lists has to say so here, or the table won't let them be picked.
     */
    open fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = listed.mapTo(HashSet()) { it.cards.size } - 0

    /** Whether every move of [seat] that takes several cards takes cards of one rank. */
    open fun picksOneRank(seat: Int): Boolean = false

    /** How the table may arrange the hand [handView] returns. */
    open val handOrder: HandOrder get() = HandOrder.SUIT_OR_RANK

    open fun table(viewer: Int): List<Card> = emptyList()
    /** The cards of [table] that form a pile, a build or a row, or need a word to say what they are. The others lie one by one. */
    open fun piles(viewer: Int): List<CardPile> = emptyList()
    open fun status(viewer: Int): Msg = Msg("turnOf", SeatRef(turn))
    open fun rows(viewer: Int): List<SeatRow> = emptyList()
    /** [rows] for somebody without a Seat, where they differ from what the Players see. */
    open fun publicRows(): List<SeatRow>? = null

    /** The cards [viewer] holds, as they may see them: unknown cards are [faceDown] placeholders. */
    open fun handView(viewer: Int): List<Card> = hands[viewer]

    /** Cards shown for [seat] once the Deal is over. */
    open fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to null

    /** What [seat] took or bid, from the note beside it, where that helps to tell how its points came about. */
    fun tally(seat: Int): Msg? = rows(seat).firstOrNull { it.seat == seat }?.note?.takeIf { note ->
        note.key in TALLIES && !(note.key == "pointsNote" && note.args.firstOrNull() == abs(points[seat]))
    }

    /** [cards] laid out into melds, for explaining a hand; null in a game without melds. */
    open fun layOut(cards: List<Card>): HandLayout? = null

    /**
     * The cards of the table that decided a finished Deal, in up to two groups with a heading each. The result shows them
     * above the Seats, for they often come after the last choice and nothing else would show them. By default it shows the
     * last cards somebody played ([Msg.showsPlay]) or, in a game for chips without any, the cards lying open on the table.
     */
    open fun decidingCards(): List<Pair<Msg, List<Card>>>? = null

    open val trump: String? get() = null
    open val phase: GamePhase get() = GamePhase.PLAYING

    /** How the AI rates an option; higher is better. */
    open fun value(seat: Int, opt: Opt, rng: Random): Double = 0.0

    /** The move an AI of [tier] (1..10) makes: the one it would [choose], unless its attention slips. */
    fun aiMove(seat: Int, tier: Int, rng: Random): Opt =
        if (AiSkill.slips(tier, rng)) slip(seat, rng) else choose(seat, tier, rng)

    /**
     * A Deal only ends once somebody has collected a finished hand or cleared their piles. Random moves would drag it
     * out for everybody, so a slip here is a poorer pick and not any pick.
     */
    protected open val collecting: Boolean get() = false

    /** A move made without thinking. Games that list only a "do it for me" button say here what doing it badly looks like. */
    protected open fun slip(seat: Int, rng: Random): Opt {
        val opts = options(seat)
        fun best(from: List<Opt>, count: Int) =
            from.map { it to value(seat, it, rng) + rng.nextDouble() * 0.01 }.sortedByDescending { it.second }.take(count).random(rng).first
        // A beginner is a step out in the bidding, not ten: a wild bid would spoil the Deal for a partner too.
        if (phase == GamePhase.BIDDING) return best(opts, 3)
        if (collecting) return best(opts, (opts.size / 3).coerceAtLeast(2))
        // Beginners mostly play whatever card goes, and only now and then draw, pass or call for no reason.
        val cards = opts.filter { it.cards.isNotEmpty() }
        return (if (cards.isEmpty() || rng.nextInt(4) == 0) opts else cards).random(rng)
    }

    /** The option an AI of [tier] (1..10) picks when it pays attention. */
    open fun choose(seat: Int, tier: Int, rng: Random): Opt =
        options(seat).maxBy { value(seat, it, rng) + rng.nextDouble() * 0.01 }

    /** The option taken when a Player's turn timer runs out. */
    open fun timeoutChoice(seat: Int, rng: Random): Opt = choose(seat, 10, rng)

    /**
     * The option a hint suggests to [seat]: what the strongest AI picks most often. It must not depend on a card
     * the Player can't see; `CoachHintTest` shuffles those and expects the same answer.
     */
    fun advise(seat: Int): Opt =
        (1..5).map { choose(seat, 10, Random(it)) }.groupBy { o -> o.id to o.cards.map { it.id } }.values.maxBy { it.size }[0]

    /** `chips` settles in Play-Chips, `wins` counts Deals won, anything else is points. */
    open val unit: String get() = "pts"
    open val lowerWins: Boolean get() = false

    /** Match ends when a Seat's total reaches this; null for open-ended play. */
    open val target: Int? get() = rules.houseRules["matchTarget"]?.toIntOrNull()?.takeIf { it > 0 }

    /** Fixed or Deal-long sides that share one Match score. Every member scores the same points. */
    open val teams: List<List<Int>>? get() = null

    /** State the next Deal needs (lives, levels, pots); stored with paused Matches. */
    open fun carryOut(): String = ""

    // ---- Helpers shared by games ----

    fun rule(key: String, default: Boolean): Boolean = rules.boolRule(key, default)
    fun rule(key: String, default: Int): Int = rules.intRule(key, default)
    fun rule(key: String, default: String): String = rules.stringRule(key, default)

    open fun inPlay(seat: Int): Boolean = seat !in s.sittingOut

    /** The next Seat after [from] that satisfies [ok] (or [from] itself if none does). */
    inline fun nextSeat(from: Int, step: Int = 1, ok: (Int) -> Boolean = { inPlay(it) }): Int {
        var x = from
        repeat(n) {
            x = (x + step + n) % n
            if (ok(x)) return x
        }
        return from
    }

    val liveSeats: List<Int> get() = (0 until n).filter { inPlay(it) }

    /** Deals [count] cards to every live Seat from [from], starting left of the dealer. */
    fun dealFrom(from: MutableList<Card>, count: Int) {
        repeat(count) {
            for (i in 1..n) {
                val seat = (dealer + i) % n
                if (inPlay(seat) && from.isNotEmpty()) hands[seat] += from.removeAt(from.size - 1)
            }
        }
    }

    fun dealAll(from: MutableList<Card>) {
        var seat = nextSeat(dealer)
        while (from.isNotEmpty()) {
            hands[seat] += from.removeAt(from.size - 1)
            seat = nextSeat(seat)
        }
    }

    protected fun take(seat: Int, cards: List<Card>) {
        for (c in cards) check(hands[seat].remove(c)) { "Card not in hand" }
    }

    companion object {
        /** Notes beside a Seat that still say something once the Deal is over. */
        private val TALLIES = setOf(
            "tricksNote", "tricksOfNote", "declarerNote", "pointsNote", "callerNote", "dashNote", "nilNote", "friendNote",
            "kontraNote", "reNote", "hakemNote", "landlordNote", "tensNote", "thirdsNote", "meldTricksNote", "wonNote",
            "placeNote", "sitsOut", "calypsoNote", "penaltyNote", "demonNote", "musShows", "foldedNote"
        )

        /** Placeholder for a card its viewer may not see. The id names the position, never the card. */
        fun faceDown(slot: Int, like: Card): Card =
            Card(FACE_DOWN_BASE + slot, like.deckSystemId, 0, "HIDDEN", 0, "??", "?", mapOf("hidden" to "true"))

        const val FACE_DOWN_BASE = 1_000_000
        fun isFaceDown(card: Card): Boolean = card.id >= FACE_DOWN_BASE
    }
}

/** Lives (or other per-Seat counters) carried from Deal to Deal; a Seat at zero is out of the Match. */
class Lives(s: GameSetup, start: Int) {
    val left: IntArray = s.carry.substringBefore("|").split(",").mapNotNull { it.toIntOrNull() }
        .takeIf { it.size == s.seatCount }?.toIntArray() ?: IntArray(s.seatCount) { start }

    fun alive(seat: Int): Boolean = left[seat] > 0
    val survivor: Int? get() = left.indices.filter { left[it] > 0 }.singleOrNull()
    fun encode(): String = left.joinToString(",")
}

/** A one-Deal Match-of-lives game: Seats without a life left are dealt out, the last one standing wins the Match. */
abstract class LivesGame(s: GameSetup, lives: Int) : TableGame(s) {
    val lives = Lives(s, lives)
    override fun inPlay(seat: Int): Boolean = seat !in s.sittingOut && lives.alive(seat)
    override fun carryOut(): String = lives.encode()

    /** Takes [count] lives and ends the Deal, deciding the Match when one Seat is left. */
    protected fun loseLives(seats: List<Int>, count: Int = 1) {
        // If everyone left would go out together, the round is replayed instead.
        val out = (0 until n).filter { lives.alive(it) }
        if (out.all { it in seats && lives.left[it] <= count }) log("everyoneTied") else for (x in seats) {
            lives.left[x] = (lives.left[x] - count).coerceAtLeast(0)
            points[x] -= count
            log(if (lives.alive(x)) "losesLife" else "isOut", SeatRef(x))
        }
        champion = lives.survivor
        over = true
    }

    protected fun livesRow(seat: Int, cards: List<Card> = emptyList()): SeatRow = SeatRow(seat, cards, Msg("livesLeft", lives.left[seat]))
}

/** How the table arranges a hand, and so whether sorting it is worth offering. */
enum class HandOrder {
    /** By suit or by rank, as the Player likes. */
    SUIT_OR_RANK,
    /** The game's own arrangement, such as trumps together or melds first, or by rank. */
    ARRANGED,
    /** Suits don't matter in this game, so always by rank. */
    RANK,
    /** Always as the game gives it: places in a grid or on piles, or cards by their strength. */
    FIXED
}

enum class GamePhase { BIDDING, PASSING, PLAYING }

/** Renders [Msg] text for a locale. */
class GameText(private val locale: String, private val seatName: (Int) -> String) {
    fun render(m: Msg): String =
        if (m.args.isEmpty()) GameplayLocalization.text("games", m.key, locale)
        else GameplayLocalization.format("games", m.key, locale, *m.args.map { arg(it) }.toTypedArray())

    /**
     * What [opt] does, with every card it takes. A card lying face down in [hand] is called by its place there.
     */
    fun suggestion(opt: Opt, hand: List<Card>): String {
        fun coach(key: String, vararg args: Any) = GameplayLocalization.format("coach", key, locale, *args)
        fun name(c: Card): String {
            val at = if (TableGame.isFaceDown(c)) hand.indexOfFirst { it.id == c.id } else -1
            return if (at < 0) named(cardLabel(c)) else coach("cardAt", at + 1)
        }
        fun mentioned(a: Any?): List<Card> = when (a) { is Card -> listOf(a); is Msg -> a.args.flatMap { mentioned(it) }; is Iterable<*> -> a.flatMap { mentioned(it) }; else -> emptyList() }
        val told = mentioned(opt.label).map { it.id }
        val move = render(Msg(opt.label.key, *opt.label.args.map { if (it is Card) name(it) else it }.toTypedArray()))
        // Laying a card on a place in a grid takes nothing from there, and the label already says where it goes.
        val rest = if (opt.label.key in ONTO_A_PLACE) "" else opt.cards.filter { it.id !in told }.map { name(it) }
            // Role cards are already called by their name.
            .filterNot { told.isEmpty() && move.contains(it, ignoreCase = true) }.joinToString(" ")
        return if (rest.isEmpty()) move else if (told.isEmpty()) "$move: $rest" else coach("usingCards", move, rest)
    }

    private fun arg(a: Any): Any = when (a) {
        is SeatRef -> seatName(a.seat)
        is SuitRef -> GameplayLocalization.suitName(a.suit, locale)
        is RankRef -> rankLabel(a.rank)
        is Card -> named(cardLabel(a))
        // "Bid 80" is what a button says; in "P1 bids 80" the number is enough.
        is Msg -> when (a.key) {
            "bidPoints" -> arg(a.args[0])
            "bidPointsSuit" -> render(Msg("bidTricks", *a.args))
            else -> render(a)
        }
        is List<*> -> a.joinToString(if (a.all { it is Card || it is String }) " " else ", ") {
            if (it == null) "" else if (it is Card) cardLabel(it) else arg(it).toString()
        }.let(::named)
        is Int, is Long, is String -> a
        else -> a.toString()
    }

    /** [cards], one or several labels, with those that are names in this language. */
    private fun named(cards: String): String = CardNames.translate(cards, locale) ?: cards

    companion object {
        private val ONTO_A_PLACE = setOf("placeInCell", "putInPlace")
        private val glyphs = AdventurousHouseRules.ALL_SUIT_OPTIONS.associate { it.id to it.glyph }

        fun rankLabel(rank: Int): String = when (rank) {
            1, 14 -> "A"
            11 -> "J"
            12 -> "Q"
            13 -> "K"
            else -> rank.toString()
        }

        /** Short index such as `10♠`; packs with their own names (roles, flowers, trumps) keep them. */
        fun cardLabel(card: Card): String {
            val glyph = glyphs[card.suit] ?: return card.displayName
            return card.code.drop(1).ifEmpty { rankLabel(card.rank) } + glyph
        }
    }
}
