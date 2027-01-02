package com.cardgames.core.engine

import com.cardgames.core.platform.Synchronized
import com.cardgames.core.platform.currentTimeMillis
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.BalanceHouseRules
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.CodedText
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.crypto.sha256Hex
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.families.*
import com.cardgames.core.games.*
import com.cardgames.core.model.*
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.storage.AcceptedTurnReplyGuard
import com.cardgames.core.storage.CompendiumRestoreState
import com.cardgames.core.storage.LoanBalances
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.DealReplayRecorder
import com.cardgames.core.storage.PausedMatchSnapshot
import com.cardgames.core.table.CardPick
import com.cardgames.core.table.QuickCallout
import kotlin.random.Random

data class TableActionButton(
    val id: String,
    val label: String,
    val emphasized: Boolean = false
)

/**
 * Structured outcome for [TableMatchController.playSelectedCardsWithResult] (Issue #21).
 */
data class PlayResult(
    val accepted: Boolean,
    val reason: String? = null
)

/**
 * Publicly visible face-up cards belonging to a specific seat (e.g., Stud up-cards, revealed Golf slots) (Issues #40, #41).
 */
data class RevealedSeatCards(
    val seatIndex: Int,
    val displayName: String,
    val cards: List<Card>,
    val statusNote: String? = null,
    val isViewer: Boolean = false,
    /** True for a row added by the Open Hands house rule (a Player's live hand, not a public meld or up-card). */
    val isOpenHand: Boolean = false
)

/** [count] cards of [TableUiSnapshot.tableCards] from [start] on that lie together, with the [label] to write under them. */
data class TablePile(val start: Int, val count: Int, val label: String? = null)

/**
 * Context-aware quick chat / callout options filtered strictly to the active game (Issue #39).
 */
object TableCalloutCatalog {
    fun calloutsFor(preset: PresetMetadata, playMode: PlayMode): List<QuickCallout> {
        val result = mutableListOf<QuickCallout>()
        when (preset.id) {
            "hanafuda-koi-koi" -> result += QuickCallout.KOI_KOI
            "go-stop-hwatu" -> {
                result += QuickCallout.GO
                result += QuickCallout.STOP
            }
            "gin-rummy", "oklahoma-gin", "hollywood-gin", "knock-rummy" -> result += QuickCallout.GIN
            "truco" -> {
                result += QuickCallout.TRUCO
                result += QuickCallout.ENVIDO
            }
            "scopa", "scopone", "escoba", "basra" -> result += QuickCallout.SCOPA
            "color-shift", "crazy-eights", "mau-mau", "switch-last-card", "one-card-korean", "kenyan-kadi", "ocho-loco" ->
                result += QuickCallout.LAST_CARD
            "cheat", "liars-deck", "verish-ne-verish", "mentiroso" -> result += QuickCallout.I_DOUBT_IT
            "yaniv" -> result += QuickCallout.YANIV
        }
        if (playMode != PlayMode.SOLO_AI) {
            result += QuickCallout.NICE_PLAY
            result += QuickCallout.THINKING
            if (preset.familyId == PokerVyingEngine.FAMILY_ID) {
                result += QuickCallout.NICE_HAND
            }
            result += QuickCallout.GOOD_GAME
        } else if (result.isEmpty()) {
            // In Solo vs AI, keep only a minimal non-cluttered reaction if no game-specific callout applies
            result += QuickCallout.NICE_PLAY
        }
        return result.distinct()
    }
}

/**
 * Human-readable per-seat row inside [DealSummary] with optional visual revealed cards (Issues #22, #40, #41).
 */
data class DealSeatSummary(
    val seatIndex: Int,
    val displayName: String,
    val isAi: Boolean,
    val dealDelta: Int,
    val newTotal: Int,
    val isWinner: Boolean,
    val revealedCards: List<Card> = emptyList(),
    val handDescription: String? = null,
    val netProfit: Long? = null
)

/**
 * Human-readable Deal completion summary replacing raw Map.toString() logs (Issues #22, #40, #41).
 */
data class DealSummary(
    val dealNumber: Int,
    val headline: String,
    val unitLabel: String,
    val rows: List<DealSeatSummary>,
    val boardCards: List<Card> = emptyList(),
    val boardLabel: String? = null,
    val extraCards: List<Card> = emptyList(),
    val extraCardsLabel: String? = null
)

/**
 * Brief tap-to-dismiss / auto-dismissed mid-deal tabletop event popup (Issues #28, #43).
 */
data class TableEventPopup(
    val id: Long,
    val title: String,
    val detail: String
)

/**
 * Legal raise range for the active player during Poker betting turns (Issue #44).
 */
data class PokerRaiseBounds(
    val minRaiseTo: Long,
    val maxRaiseTo: Long,
    val toCall: Long,
    val currentBet: Long,
    val potSize: Long,
    val stack: Long,
    val isFixedLimit: Boolean
) {
    /** The highest raise there is puts in the whole stack. Pot-limit can stop it short of that. */
    val reachesAllIn: Boolean get() = maxRaiseTo >= currentBet - toCall + stack

    /** Raising by the pot, or by one [part] of it, as it stands once the bet is called. */
    fun potRaiseTo(part: Int = 1): Long = (currentBet + maxOf(1L, (potSize + toCall) / part)).coerceIn(minRaiseTo, maxOf(minRaiseTo, maxRaiseTo))
}

/** Per-deal delta and running total record for the multi-deal Match Score Ledger (Issue #57). */
data class DealScoreEntry(
    val dealNumber: Int,
    val deltasBySeat: Map<Int, Int>,
    val totalsBySeat: Map<Int, Int>
)

data class TableUiSnapshot(
    val matchId: String,
    val dealNumber: Int,
    val preset: PresetMetadata,
    val ruleset: Ruleset,
    val playMode: PlayMode,
    val fairPlayMode: FairPlayMode,
    val seats: List<Seat>,
    val viewingSeatIndex: Int,
    val activeSeatIndex: Int,
    val awaitingPrivacyHandoffForSeat: Int?,
    val statusBanner: String,
    val tableCards: List<Card>,
    val handCards: List<Card>,
    val legalCardIds: Set<Int>,
    val faceDownHandIndices: Set<Int>,
    val actionButtons: List<TableActionButton>,
    val cumulativeScores: Map<Int, Int>,
    val dealComplete: Boolean,
    val recentLog: List<String>,
    val phase: TablePhase = TablePhase.PLAYING,
    val canPlayCardsNow: Boolean = true,
    val playActionLabel: String = "Play",
    val cardPlayDisabledHint: String? = null,
    val lastDealSummary: DealSummary? = null,
    val latestPopup: TableEventPopup? = null,
    val visibleSeatCards: List<RevealedSeatCards> = emptyList(),
    val lastCompletedTrickCards: List<Pair<String, Card>> = emptyList(),
    val lastCompletedTrickLabel: String? = null,
    val seatChipStacks: Map<Int, Long> = emptyMap(),
    val eliminatedSeats: Set<Int> = emptySet(),
    val totalDebtBySeat: Map<Int, Long> = emptyMap(),
    val matchChampionSeat: Int? = null,
    val pokerRaiseBounds: PokerRaiseBounds? = null,
    val dealerSeatIndex: Int = 0,
    val seatStreetBets: Map<Int, Long> = emptyMap(),
    val currentPotChips: Long? = null,
    val canUndo: Boolean = false,
    val partnershipScores: List<Pair<String, Int>> = emptyList(),
    val matchTargetScore: Int? = null,
    val matchWinnerHeadline: String? = null,
    /** Who won the finished Match: partners win together, and so do Players level at the top. Empty while it goes on. */
    val matchWinnerSeats: Set<Int> = emptySet(),
    val cribbageTargetScore: Int? = null,
    val dealScoreLedger: List<DealScoreEntry> = emptyList(),
    val activeTrumpSuit: String? = null,
    val heartsPassDirection: String? = null,
    val botHeldSeats: Set<Int> = emptySet(),
    val blindLevel: Int = 1,
    val currentStartingBet: Long? = null,
    val isSpectatorView: Boolean = false,
    /** Cards each seat holds right now; hand sizes are public at a real table. Empty when the game has no hands. */
    val seatHandCounts: Map<Int, Int> = emptyMap(),
    /** Points each seat has earned so far in this Deal, before they reach [cumulativeScores] (Go Fish books). */
    val liveDealScores: Map<Int, Int> = emptyMap(),
    /** Which cards the viewer may pick for the move they can make now. */
    val cardPick: CardPick = CardPick(),
    /** How the table may arrange the viewer's hand. */
    val handOrder: HandOrder = HandOrder.SUIT_OR_RANK,
    /** Matches this table finished before the one it shows ([TableMatchController.matchRound]). */
    val matchRound: Int = 0,
    /** On a Guest's table: this Player has made their move, and the Hub hasn't answered it yet. */
    val moveMade: Boolean = false,
    /** Which of [tableCards] form a pile or need a word to say what they are; the others lie one by one. */
    val tablePiles: List<TablePile> = emptyList()
) {
    /** True once the Match has a winner: a target score reached, or one Player with all the chips. */
    val isMatchOver: Boolean get() = dealComplete && (matchWinnerHeadline != null || matchChampionSeat != null)
}

/**
 * Unified playable Match & Deal controller bridging ALL 10 Game Families and dedicated per-mechanic
 * sub-engines (Interactive Bidding, Compendium Contract Selection, Sevens/Cinquillo, Cribbage,
 * Thirty-One/51, Cuckoo, Speed, War/Rang Milanti/Money) to UI and P2P sessions.
 *
 * Supports deterministic event-sourced pause/resume via [exportPausedSnapshot] and [fromPausedSnapshot].
 *
 * The screen reads a table while moves from other devices arrive on threads of their own, so whatever
 * changes the table and whatever looks through its cards takes turns ([Synchronized]). It calls nothing
 * outside itself meanwhile, so no caller's lock can wait on it in a circle.
 */
class TableMatchController(
    val matchId: String,
    val preset: PresetMetadata,
    var ruleset: Ruleset,
    val playMode: PlayMode,
    val seats: List<Seat>,
    private val rng: Random = Random.Default,
    autoStartFirstDeal: Boolean = true,
    explicitInitialSeed: Long? = null
) {
    val fairPlayMode: FairPlayMode = FairPlayResolver.resolve(preset.playTempo, seats.size)

    /** Active UI locale code (English until the app sets it). */
    var localeTag: String = "en"

    var dealNumber: Int = 0
        private set

    /**
     * Matches finished at this table before the current one. A rematch counts its Deals from 1 again,
     * so this is what tells its first Deal from the one the last Match opened with.
     */
    var matchRound: Int = 0
        private set
    val seatChipStacks: MutableMap<Int, Long> = seats.associate { seat ->
        val initChips = when {
            seat.playChips > 0L -> seat.playChips
            ruleset.startingPlayChips > 0L -> ruleset.startingPlayChips
            else -> 0L
        }
        seat.seatIndex to initChips
    }.toMutableMap()
    val cumulativeScores: MutableMap<Int, Int> = seats.associate { seat ->
        val initScore = if (
            ruleset.familyId == PokerVyingEngine.FAMILY_ID &&
            !TrucoTableSubEngine.isTrucoPreset(preset.id) &&
            ruleset.startingPlayChips > 0L
        ) {
            (seatChipStacks[seat.seatIndex] ?: ruleset.startingPlayChips).toInt()
        } else 0
        seat.seatIndex to initScore
    }.toMutableMap()
    val eliminatedSeats: MutableSet<Int> = mutableSetOf()
    val bankDebtBySeat: MutableMap<Int, Long> = seats.associate { it.seatIndex to 0L }.toMutableMap()
    val peerDebtLedger: MutableMap<Pair<Int, Int>, Long> = linkedMapOf()
    var matchChampionSeat: Int? = null
        private set
    private data class MatchVictoryRecord(
        /** Everybody who won: more than one Seat when partners win, or when the best total was level. */
        val winnerSeats: List<Int>,
        val winnerTeamNames: List<String> = emptyList(),
        val score: Int,
        val unitKey: String,
        val skunkMultiplier: Int = 1
    )

    private var matchVictory: MatchVictoryRecord? = null
    val matchTargetWinnerHeadline: String?
        get() = matchVictory?.let { formatMatchVictory(it, localeTag) }

    /** True when lower cumulative scores win (e.g. Hearts penalty avoidance and Golf). */
    val isLowerScoreBetter: Boolean
        get() {
            if (heartsPassState != null || trickState != null || trickBiddingState != null) {
                return ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name
            }
            if (golfState != null) return true
            game?.let { return it.lowerWins }
            if (!isSeatViewMirror) return false
            if (GameRegistry.has(preset.id)) {
                // A Guest's table runs no deal, so a throwaway one tells which way this game scores.
                return TableMatchController("score-direction", preset, ruleset, PlayMode.SOLO_AI, seats, Random(1)).isLowerScoreBetter
            }
            val engine = TableEngineRouting.engineFor(preset, ruleset)
            return (ruleset.familyId == TrickTakingEngine.FAMILY_ID &&
                ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name) ||
                (ruleset.familyId == MemoryGridEngine.FAMILY_ID &&
                    engine != TableEngine.THIRTY_ONE &&
                    engine != TableEngine.CUCKOO)
        }
    private var dealStartChipStacks: Map<Int, Long> = seatChipStacks.toMap()

    private sealed class LogArg {
        data class Literal(val value: Any) : LogArg()
        data class Seat(val seatIndex: Int) : LogArg()
        data class Suit(val suitId: String) : LogArg()
        data class Preset(val presetId: String, val fallback: String) : LogArg()
        data class ActionKey(val key: String) : LogArg()
        data class ResultUnit(val canonicalUnit: String) : LogArg()
        data class PassDirection(val canonicalDirection: String) : LogArg()
        data class CompendiumContractName(val contractId: String, val fallback: String) : LogArg()
    }

    private sealed class LogEntry {
        data class Keyed(val section: String, val key: String, val args: List<LogArg> = emptyList()) : LogEntry()
        data class GoFish(val event: GoFishEvent) : LogEntry()
        data class Truco(val seatIndex: Int?, val event: TrucoEvent) : LogEntry()
        data class War(val seatIndex: Int, val event: WarEvent) : LogEntry()
        data class MatchVictory(val record: MatchVictoryRecord) : LogEntry()
        data class Raw(val text: String) : LogEntry()
        data class Game(val msg: Msg) : LogEntry()
    }

    private val eventLog = mutableListOf<LogEntry>()
    private val dealActionHistory = mutableListOf<String>()
    private var currentDealSeed: Long = 0L
    private var currentDeckAuditHash: String? = null
    private var dealRng: Random = rng
    private var isReplaying: Boolean = false

    private var dealScored: Boolean = false
    private var lastHumanSeatViewed: Int = 0
    private var awaitingHandoffSeat: Int? = null

    /**
     * Seats whose human Players share this device's screen (Local Seat Connections) on a mixed
     * table. Null means every human Seat is on this screen, as in a classic Pass-and-Play Match.
     * Pass-and-Play handoffs only rotate between these Seats, so a Remote or Same-room Player's
     * hand is never shown here. Update it after a Connection Switch.
     */
    var screenSharingSeats: Set<Int>? = null
        set(value) {
            val old = field
            val viewedBefore = lastHumanSeatViewed
            field = value
            lastHumanSeatViewed = screenSeatOr(viewedBefore)
            if (awaitingHandoffSeat?.let { !isScreenSeat(it) } == true) awaitingHandoffSeat = null
            // The Seat on show left this screen and another Local Seat takes its place, or a screen
            // that showed no Seat now shows one: that Player confirms the handoff before their hand
            // appears, even while a remote Seat is on turn.
            val newOnScreen = old != null && (
                (viewedBefore in old && lastHumanSeatViewed != viewedBefore) || lastHumanSeatViewed !in old
            )
            if (newOnScreen && isScreenSeat(lastHumanSeatViewed) && playMode == PlayMode.PASS_AND_PLAY && !isDealComplete()) {
                awaitingHandoffSeat = lastHumanSeatViewed
            }
            updatePrivacyHandoffIfNeeded()
        }

    /**
     * For a controller rebuilt from [previous]'s state (after a Seat change): carry over which hand
     * this screen was showing and any handoff still owed, then apply [screenSeats]. Replaying the
     * moves alone can't know which Seats shared the screen, so it may pick another viewed Seat.
     */
    @Synchronized
    fun continueScreenViewFrom(previous: TableMatchController, screenSeats: Set<Int>?) {
        screenSharingSeats = previous.screenSharingSeats
        lastHumanSeatViewed = previous.lastHumanSeatViewed
        awaitingHandoffSeat = previous.awaitingHandoffSeat
        screenSharingSeats = screenSeats
    }

    /** True when this screen has no Local Seat at all (a Hub showing the table only). */
    private val hasNoScreenSeat: Boolean get() = screenSharingSeats?.isEmpty() == true

    private fun isScreenSeat(seatIndex: Int): Boolean =
        seats.firstOrNull { it.seatIndex == seatIndex }?.isAi == false &&
            (screenSharingSeats?.contains(seatIndex) ?: true)

    /** [seatIndex] if it's a screen Seat, otherwise the first screen Seat (or [seatIndex] if none). */
    private fun screenSeatOr(seatIndex: Int): Int {
        val sharing = screenSharingSeats ?: return seatIndex
        return if (seatIndex in sharing) seatIndex else sharing.minOrNull() ?: seatIndex
    }
    private var lastDealSummary: DealSummary? = null
    private var lastDealHeadlineLog: LogEntry? = null
    private var latestPopup: TableEventPopup? = null
    private var popupSeq: Long = 0L
    private var lastCompletedTrickCards: List<Pair<String, Card>> = emptyList()
    private var lastCompletedTrickLabel: String? = null
    private var lastCompletedTrickTrucoEvent: TrucoEvent? = null
    private var lastCompletedTrickNote: Msg? = null
    /** The last cards anybody played in this Deal, with who played them as [CodedText]: a whole trick where it finished one. */
    private var lastPlay: Pair<String, List<Card>>? = null

    // Per-family & sub-engine active Deal states
    private var trickBiddingState: TrickBiddingState? = null
    private var heartsPassState: HeartsPassState? = null
    private var trickState: TrickTakingDealState? = null
    private var pokerState: PokerDealState? = null
    private var blackjackState: BlackjackTableDealState? = null
    private var trucoState: TrucoTableDealState? = null
    private var matchingState: MatchingSheddingState? = null
    private var pendingWildCard: Pair<Int, Card>? = null
    private var pendingSevenSwap: Pair<Int, Card>? = null
    private data class PendingFishingCapture(
        val seatIndex: Int,
        val handCard: Card,
        val options: List<List<Card>>,
        val token: String,
        val page: Int = 0
    )
    private data class PendingNinetyNineChoice(
        val seatIndex: Int,
        val card: Card,
        val token: String
    )

    private var climbingState: ClimbingDealState? = null
    private var durakState: DurakDealState? = null
    private var fishingState: FishingDealState? = null
    private var pendingFishingCapture: PendingFishingCapture? = null
    private var ratscrewState: RatscrewState? = null
    private var speedState: SpeedDealState? = null
    private var warState: WarDealState? = null
    private var rummyState: RummyDealState? = null
    private var cheatState: CheatDealState? = null
    private var goFishState: GoFishDealState? = null
    /** A Deal of a preset with its own [TableGame] rules. */
    private var game: TableGame? = null
    /** By Seat, a card selection in [game] that fits several options, until that Player picks one. */
    private val gamePicks = linkedMapOf<Int, List<Card>>()
    /** What the last finished [game] Deal handed to the next one (lives, levels, pots). */
    private var gameCarry: String = ""
    private var dealStartGameCarry: String = ""
    private var golfState: GolfDealState? = null
    private var thirtyOneState: ThirtyOneDealState? = null
    private var cuckooState: CuckooDealState? = null
    private var ninetyNineState: NinetyNineDealState? = null
    private var pendingNinetyNineChoice: PendingNinetyNineChoice? = null
    private var promptGeneration: String = nextPromptGeneration()
    private var nextChoiceToken: Int = 0
    private var lastAcceptedReplyKey: Triple<Int, Int, Int>? = null
    private var lastAcceptedReplySeq: Int = Int.MIN_VALUE
    /** Highest turn-code sequence sent or accepted by this Hub, carried across pause/resume. */
    var turnSequenceHighWaterMark: Int = 0
        private set

    fun noteTurnSequence(sequence: Int) {
        if (sequence > turnSequenceHighWaterMark) turnSequenceHighWaterMark = sequence
    }
    private var sevensState: SevensDealState? = null
    private var cribbageState: CribbageDealState? = null
    private var compendiumState: CompendiumMatchState? = null
    private var dealStartCompendiumState: CompendiumMatchState? = null
    private var pendingCompendiumDeck: List<Card> = emptyList()
    private var isExecutingAutomatedTurn: Boolean = false
    private val spadesBagsByTeam: MutableMap<Int, Int> = mutableMapOf(0 to 0, 1 to 0)
    private var dealStartSpadesBags: Map<Int, Int> = spadesBagsByTeam.toMap()
    private var dealStartScores: Map<Int, Int> = emptyMap()
    /** Loans owed when this deal started (after any bust loans), for snapshots that replay the deal. */
    private var dealStartLoans: LoanBalances = LoanBalances()

    private fun nextPromptToken(): String = "$promptGeneration-${++nextChoiceToken}"

    private fun currentLoans() = LoanBalances(
        bankBySeat = bankDebtBySeat.filterValues { it > 0L },
        peerByBorrowerLender = peerDebtLedger.filterValues { it > 0L }
    )

    private fun restoreLoans(loans: LoanBalances, seatIndices: IntRange) {
        for ((seat, owed) in loans.bankBySeat) if (seat in seatIndices && owed > 0L) bankDebtBySeat[seat] = owed
        for ((key, owed) in loans.peerByBorrowerLender) {
            if (key.first in seatIndices && key.second in seatIndices && key.first != key.second && owed > 0L) peerDebtLedger[key] = owed
        }
    }
    private val dealScoreLedger = mutableListOf<DealScoreEntry>()

    private fun restoreLedger(entries: List<DealScoreEntry>) {
        for (entry in entries) {
            if (dealScoreLedger.any { it.dealNumber == entry.dealNumber }) continue
            dealScoreLedger += DealScoreEntry(
                dealNumber = entry.dealNumber,
                deltasBySeat = entry.deltasBySeat.filterKeys { it in seats.indices },
                totalsBySeat = entry.totalsBySeat.filterKeys { it in seats.indices }
            )
        }
    }
    /** Seats that an AI plays for now. Replaced, never changed in place: the screen reads it while the network writes. */
    @kotlin.concurrent.Volatile
    var botHeldSeats: Set<Int> = emptySet()
        private set
    var blindLevel: Int = 1
        private set
    var lastDealDeckCopies: Int = 1
        private set
    var lastDealDeckSize: Int = 0
        private set

    init {
        if (autoStartFirstDeal) {
            startNewDeal(explicitSeed = explicitInitialSeed)
        }
    }

    fun currentDealSeed(): Long = currentDealSeed

    /**
     * Moves made this Deal. On a [isSeatViewMirror] table the Hub's moves aren't known here, only
     * how many there were: they show as empty entries, followed by this device's own moves the Hub
     * hasn't answered yet.
     */
    @Synchronized
    fun currentActionHistory(): List<String> {
        val m = mirror ?: return dealActionHistory.toList()
        return List(m.position) { "" } + m.pending
    }

    /**
     * Whether a move [seat] made [position] moves into this Deal still counts now, though others have moved since. It
     * does where everybody plays at once and [seat] itself hasn't moved since; the game's rules then judge it as usual.
     */
    @Synchronized
    internal fun acceptsLateMove(seat: Int, position: Int, playsCards: Boolean): Boolean =
        mirror == null && position in 0 until dealActionHistory.size && (game?.playsAtOnce ?: (speedState != null && playsCards)) &&
            dealActionHistory.drop(position).none { it.split(":", limit = 3).getOrNull(1) == seat.toString() }

    /** How many moves [currentActionHistory] holds, without building it. */
    fun currentActionCount(): Int = mirror?.let { it.position + it.pending.size } ?: dealActionHistory.size

    /**
     * On a Guest's table, whether it already shows exactly [view] at [position]. A Hub answers a move
     * at the same position when it refused it or asks a follow-up choice (a wild card's suit), so a
     * same-position view is new only if it differs from the one shown.
     */
    @Synchronized
    fun showsSeatView(view: TableUiSnapshot, position: Int): Boolean =
        mirror?.let { it.position == position && it.view == view } == true

    /** On a Guest's table, the moves sent to the Hub that its latest Seat View doesn't show yet. */
    @Synchronized
    fun pendingMirrorMoves(): List<String> = mirror?.pending?.toList().orEmpty()

    /** On a Guest's table, the Hub position its latest Seat View showed; null on a table that runs the deal. */
    val seatViewPosition: Int? get() = mirror?.position

    /** A Guest's table: what the Hub's latest Seat View shows, with moves sent back as intents. */
    private class SeatViewMirror(var view: TableUiSnapshot, var position: Int) {
        val pending = mutableListOf<String>()
    }

    private var mirror: SeatViewMirror? = null

    /**
     * True on a Guest's table that follows the Hub's Seat Views ([applySeatView]) instead of running
     * the deal: it never sees the deal seed or other Players' hidden cards. Moves made here are
     * recorded in [currentActionHistory] for the Guest to send; the Hub applies them and answers
     * with a new Seat View.
     */
    val isSeatViewMirror: Boolean get() = mirror != null

    /**
     * On a Guest's table, whether the latest Seat View answered this Seat's move by leaving the table
     * as it was: the Hub didn't take the move (cards that don't go together, say).
     */
    var moveRefused: Boolean = false
        private set

    /**
     * Shows the Hub's latest [view] of this table, [position] moves into Deal [TableUiSnapshot.dealNumber].
     * Returns false when the view needs a new table (a different Match, game or Seats).
     */
    @Synchronized
    fun applySeatView(view: TableUiSnapshot, position: Int): Boolean {
        val m = mirror ?: return false
        if (view.matchId != matchId || view.preset.id != preset.id || view.seats != seats) return false
        moveRefused = m.pending.isNotEmpty() && position == m.position && view == m.view
        m.view = view
        m.position = position
        m.pending.clear()
        syncFromSeatView(view)
        return true
    }

    private fun syncFromSeatView(view: TableUiSnapshot) {
        ruleset = view.ruleset
        matchRound = view.matchRound
        dealNumber = view.dealNumber
        cumulativeScores.clear()
        cumulativeScores.putAll(view.cumulativeScores)
        botHeldSeats = view.botHeldSeats.toSet()
        seatChipStacks.clear()
        seatChipStacks.putAll(view.seatChipStacks)
        eliminatedSeats.clear()
        eliminatedSeats.addAll(view.eliminatedSeats)
        dealScoreLedger.clear()
        dealScoreLedger.addAll(view.dealScoreLedger)
        matchChampionSeat = view.matchChampionSeat
    }

    /** Records a move made on a [isSeatViewMirror] table, for the Hub to apply. */
    private fun mirrorIntent(m: SeatViewMirror, seatIndex: Int, entry: String): PlayResult {
        if (seatIndex != m.view.viewingSeatIndex || m.view.isSpectatorView) {
            return PlayResult(false, "You can only move for your own Seat.")
        }
        if (m.pending.isNotEmpty()) return PlayResult(false, "Waiting for the host…")
        m.pending += entry
        moveRefused = false
        return PlayResult(true)
    }

    /** Outcome predicted on a [isSeatViewMirror] for a queued turn-code reply before the Hub answers. */
    enum class MirrorReplyStatus {
        /** The queued move finishes this turn-code exchange. */
        TURN_DONE,
        /** The queued move definitely requires another round-trip with the Hub (choice prompt, page change, or cancel). */
        AWAITS_FOLLOW_UP,
        /** The mirror lacks state needed to tell whether the Hub will open a follow-up choice (e.g. Totit or Casita Robada). */
        UNKNOWN
    }

    /** True when [turnSequence] is from an older turn view than an already-accepted non-committing reply at this position. */
    @Synchronized
    fun isStaleTurnReply(seatIndex: Int, turnSequence: Int): Boolean {
        val key = lastAcceptedReplyKey ?: return false
        return key == Triple(dealNumber, currentActionCount(), seatIndex) && turnSequence <= lastAcceptedReplySeq
    }

    /** Records an accepted turn-code reply so delayed older replies at the same position cannot reopen canceled choices. */
    @Synchronized
    fun recordAcceptedTurnReply(seatIndex: Int, positionBefore: Int, turnSequence: Int) {
        noteTurnSequence(turnSequence)
        if (currentActionCount() == positionBefore) {
            val key = Triple(dealNumber, positionBefore, seatIndex)
            lastAcceptedReplySeq = if (lastAcceptedReplyKey == key) maxOf(lastAcceptedReplySeq, turnSequence) else turnSequence
            lastAcceptedReplyKey = key
        } else {
            lastAcceptedReplyKey = null
            lastAcceptedReplySeq = Int.MIN_VALUE
        }
    }

    /** Seat currently mid-choice (wild suit, 7-swap, fishing capture, or 99 value), or null if none. */
    @Synchronized
    fun pendingChoiceSeatIndex(): Int? = unrecordedChoiceSeatIndex() ?: gamePicks.keys.firstOrNull()

    /** Seat mid-choice on a card that isn't in [dealActionHistory] yet. One of [gamePicks] is: selecting its cards counts as a move. */
    private fun unrecordedChoiceSeatIndex(): Int? =
        pendingWildCard?.first
            ?: pendingSevenSwap?.first
            ?: pendingFishingCapture?.seatIndex
            ?: pendingNinetyNineChoice?.seatIndex

    /** Copies transient uncommitted interactive choices from [other] onto this controller. */
    @Synchronized
    fun copyPendingChoicesFrom(other: TableMatchController) {
        pendingWildCard = other.pendingWildCard
        pendingSevenSwap = other.pendingSevenSwap
        pendingFishingCapture = other.pendingFishingCapture
        pendingNinetyNineChoice = other.pendingNinetyNineChoice
        gamePicks.clear()
        gamePicks.putAll(other.gamePicks)
        promptGeneration = other.promptGeneration
        nextChoiceToken = other.nextChoiceToken
        lastAcceptedReplyKey = other.lastAcceptedReplyKey
        lastAcceptedReplySeq = other.lastAcceptedReplySeq
        turnSequenceHighWaterMark = maxOf(turnSequenceHighWaterMark, other.turnSequenceHighWaterMark)
    }

    /**
     * Classifies whether the queued move on a [isSeatViewMirror] will require another round-trip
     * with the Hub before the Seat's turn completes, or whether the mirror lacks state to decide.
     */
    @Synchronized
    fun pendingMirrorReplyStatus(): MirrorReplyStatus {
        val m = mirror ?: return MirrorReplyStatus.TURN_DONE
        val entry = m.pending.lastOrNull() ?: return MirrorReplyStatus.TURN_DONE
        val parts = entry.split(":", limit = 3)
        if (parts.size < 3) return MirrorReplyStatus.TURN_DONE
        val kind = parts[0]
        val seatIdx = parts[1].toIntOrNull() ?: return MirrorReplyStatus.TURN_DONE
        val payload = parts[2]
        // Whether a move ends the turn, or a selection fits several options, is only known to the Hub.
        if (TableEngineRouting.engineFor(m.view.preset, m.view.ruleset) == TableEngine.GAME) {
            return if (kind == "ACT" && payload == GAME_PICK_CANCEL) MirrorReplyStatus.AWAITS_FOLLOW_UP else MirrorReplyStatus.UNKNOWN
        }
        if (kind == "ACT") {
            val needsFollowUp = payload == "FISHING_CAPTURE_CANCEL" ||
                payload.startsWith("FISHING_CAPTURE_CANCEL:") ||
                payload.startsWith("FISHING_CAPTURE_PAGE:") ||
                payload == "NN_VALUE_CANCEL" ||
                payload.startsWith("NN_VALUE_CANCEL:")
            return if (needsFollowUp) MirrorReplyStatus.AWAITS_FOLLOW_UP else MirrorReplyStatus.TURN_DONE
        }
        if (kind != "PLAY") return MirrorReplyStatus.TURN_DONE
        val cardId = payload.split(",").firstOrNull()?.toIntOrNull() ?: return MirrorReplyStatus.TURN_DONE
        val card = m.view.handCards.firstOrNull { it.id == cardId } ?: return MirrorReplyStatus.TURN_DONE
        val rs = m.view.ruleset
        val engine = TableEngineRouting.engineFor(m.view.preset, rs)
        return when {
            rs.familyId == LayoutAddingEngine.FAMILY_ID && engine == TableEngine.NINETY_NINE ->
                if (LayoutAddingEngine.hasNinetyNineValueChoice(card)) MirrorReplyStatus.AWAITS_FOLLOW_UP else MirrorReplyStatus.TURN_DONE
            rs.familyId == FishingEngine.FAMILY_ID -> classifyFishingMirrorPlay(m.view, seatIdx, card)
            rs.familyId == SheddingClimbingEngine.FAMILY_ID && engine == TableEngine.MATCHING -> {
                val hasOtherCards = m.view.handCards.size > 1
                val isWild = SheddingClimbingEngine.isWildMatchingCard(card, rs)
                val isSevenSwap = rs.boolRule("sevenSwapHands", false) && card.rank == 7 && m.view.seats.size > 1
                if (hasOtherCards && (isWild || isSevenSwap)) MirrorReplyStatus.AWAITS_FOLLOW_UP else MirrorReplyStatus.TURN_DONE
            }
            else -> MirrorReplyStatus.TURN_DONE
        }
    }

    private fun classifyFishingMirrorPlay(view: TableUiSnapshot, seatIdx: Int, card: Card): MirrorReplyStatus {
        val rs = view.ruleset
        fun probe(turnsTaken: Int) = FishingDealState(
            ruleset = rs,
            seatCount = view.seats.size,
            hands = mapOf(seatIdx to view.handCards),
            tablePool = view.tableCards,
            stock = emptyList(),
            captured = emptyMap(),
            sweeps = emptyMap(),
            activeSeatIndex = seatIdx,
            koiKoiCalls = emptyMap(),
            lastYakuPoints = emptyMap(),
            turnsTaken = turnsTaken
        )
        // Totit's capture rule depends on turnsTaken (which a SeatView omits): if opening-round and
        // later-round rules disagree, report UNKNOWN so the UI doesn't falsely claim the turn is done.
        if (rs.presetId == "totit") {
            val openingMulti = FishingEngine.legalCaptureOptions(probe(0), seatIdx, card).size > 1
            val laterMulti = FishingEngine.legalCaptureOptions(probe(view.seats.size), seatIdx, card).size > 1
            return when {
                openingMulti && laterMulti -> MirrorReplyStatus.AWAITS_FOLLOW_UP
                !openingMulti && !laterMulti -> MirrorReplyStatus.TURN_DONE
                else -> MirrorReplyStatus.UNKNOWN
            }
        }
        // Casita Robada's rival-bundle steal depends on opponents' top captured card (omitted from SeatView).
        if (rs.presetId == "casita-robada" && rs.boolRule("stealOpponentBundle", true)) {
            val tableMulti = FishingEngine.legalCaptureOptions(probe(0), seatIdx, card).size > 1
            return if (tableMulti) MirrorReplyStatus.UNKNOWN else MirrorReplyStatus.TURN_DONE
        }
        return if (FishingEngine.legalCaptureOptions(probe(0), seatIdx, card).size > 1) {
            MirrorReplyStatus.AWAITS_FOLLOW_UP
        } else {
            MirrorReplyStatus.TURN_DONE
        }
    }

    /**
     * True on a [isSeatViewMirror] when the queued move will require another round-trip with the
     * Hub before the Seat's turn is complete (for example cancelling/paging a choice, or playing a
     * card that opens a Fishing capture, 99 value, wild-suit, or 7-swap decision).
     */
    @Synchronized
    fun pendingMirrorMoveAwaitsFollowUp(): Boolean =
        pendingMirrorReplyStatus() == MirrorReplyStatus.AWAITS_FOLLOW_UP

    /** A line of the `logs` messages as [CodedText], for [emitPopup]. */
    private fun codedLog(key: String, vararg args: Any?): String = GameplayLocalization.log(key, CodedText.LOCALE, *args)

    /** One of the `events` messages as [CodedText]. */
    private fun codedEvent(key: String, vararg args: Any?): String = GameplayLocalization.event(key, CodedText.LOCALE, *args)

    private fun codedSeat(seatIndex: Int): String = CodedText.seat(seatIndex)

    /** [text] in the language [loc]: a [CodedText] is written out, plain text stays as it is. */
    private fun shown(text: String, loc: String): String = CodedText.render(text, loc, ::seatName)

    private fun cardName(card: Card, loc: String): String = com.cardgames.core.catalog.CardNames.translate(card.displayName, loc) ?: card.displayName

    /** Temporarily hands a human seat to AI (AFK / reconnect hold) or reclaims it (Issues #54, #59). */
    @Synchronized
    fun setSeatBotTakeover(seatIndex: Int, holding: Boolean) {
        if (holding == (seatIndex in botHeldSeats)) return
        botHeldSeats = if (holding) botHeldSeats + seatIndex else botHeldSeats - seatIndex
        logKey(if (holding) "botHoldingLogFormat" else "reclaimedSeatLogFormat", LogArg.Seat(seatIndex))
    }

    /** Escalates Poker blinds/starting bet by 2× (Issue #54). Returns new starting bet or null if N/A. */
    @Synchronized
    fun escalateBlinds(): Long? {
        if (ruleset.familyId != PokerVyingEngine.FAMILY_ID || TrucoTableSubEngine.isTrucoPreset(preset.id)) {
            return null
        }
        // A Guest's table gets the new blinds from the Hub.
        if (mirror != null) return null
        // The Deal in progress keeps the blinds it was dealt with: replaying it (Undo, a saved game) has to
        // come to the same pot.
        val rules = pendingRuleset ?: ruleset
        val currentBet = PokerVyingEngine.effectiveStartingBet(rules).coerceAtLeast(1L)
        val nextBet = (currentBet * 2L).coerceAtMost(maxOf(currentBet * 2L, ruleset.startingPlayChips.coerceAtLeast(1000L)))
        blindLevel += 1
        val raised = rules.withHouseRule("startingBet", nextBet.toString())
        if (isDealComplete()) {
            ruleset = raised
            pendingRuleset = null
        } else pendingRuleset = raised
        logKey("blindsEscalatedLogFormat", blindLevel, nextBet)
        emitPopup(
            codedLog("blindsUpTitleFormat", blindLevel),
            codedLog("blindsUpDetailFormat", nextBet)
        )
        return nextBet
    }

    /** A Drop-In rule change approved mid-deal; it takes effect when the next deal starts. */
    var pendingRuleset: Ruleset? = null
        private set

    /**
     * Applies [updated] from the next deal on. A deal in progress keeps the rules it started with
     * (target score, scoring, chips), so an update made mid-deal waits in [pendingRuleset].
     */
    @Synchronized
    fun applyUpdatedRulesetForNextDeal(updated: Ruleset) {
        if (isDealComplete()) {
            ruleset = updated
            pendingRuleset = null
        } else pendingRuleset = updated
        logKey("rulesUpdatedLogFormat", updated.houseRules.size)
    }

    /** Changes one house rule from the next deal on, and keeps every other change that waits for it. */
    fun applyHouseRuleForNextDeal(key: String, value: String) =
        applyUpdatedRulesetForNextDeal((pendingRuleset ?: ruleset).withHouseRule(key, value))

    /**
     * Carries an approved change still waiting for the next deal over to a table rebuilt from a resync
     * state (which doesn't record it). Call it after the rebuild, so the deal in progress keeps its rules.
     */
    fun carryPendingRulesetFrom(previous: TableMatchController) {
        pendingRuleset = previous.pendingRuleset
    }

    private fun usesPersistentChips(): Boolean =
        ruleset.familyId == PokerVyingEngine.FAMILY_ID &&
            !TrucoTableSubEngine.isTrucoPreset(preset.id) &&
            ruleset.startingPlayChips > 0L

    fun loanAmount(): Long =
        maxOf(100L, (ruleset.startingPlayChips / 2L).takeIf { it > 0L } ?: 500L)

    @Synchronized
    fun totalDebtForSeat(seatIndex: Int): Long {
        val bank = bankDebtBySeat[seatIndex] ?: 0L
        val peer = peerDebtLedger.entries.filter { it.key.first == seatIndex }.sumOf { it.value }
        return bank + peer
    }

    @Synchronized
    fun borrowFromBank(seatIndex: Int): Boolean {
        if (!usesPersistentChips()) return false
        val mode = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
        if (mode !in setOf("BANK_LOAN", "PEER_OR_BANK_LOAN")) return false
        val amount = loanAmount()
        val updatedStack = (seatChipStacks[seatIndex] ?: 0L) + amount
        seatChipStacks[seatIndex] = updatedStack
        cumulativeScores[seatIndex] = updatedStack.toInt()
        bankDebtBySeat[seatIndex] = (bankDebtBySeat[seatIndex] ?: 0L) + amount
        eliminatedSeats.remove(seatIndex)
        matchChampionSeat = null
        logKey("bankLoanDetailFormat", LogArg.Seat(seatIndex), amount)
        emitPopup(
            codedLog("bankLoanTitle"),
            codedLog("bankLoanDetailFormat", codedSeat(seatIndex), amount)
        )
        return true
    }

    @Synchronized
    fun borrowFromPeer(borrowerSeat: Int, lenderSeat: Int): Boolean {
        if (!usesPersistentChips() || borrowerSeat == lenderSeat) return false
        val mode = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
        if (mode != "PEER_OR_BANK_LOAN") return false
        val amount = loanAmount()
        val lenderStack = seatChipStacks[lenderSeat] ?: 0L
        if (lenderStack <= amount) return false
        val newLenderStack = lenderStack - amount
        val newBorrowerStack = (seatChipStacks[borrowerSeat] ?: 0L) + amount
        seatChipStacks[lenderSeat] = newLenderStack
        seatChipStacks[borrowerSeat] = newBorrowerStack
        cumulativeScores[lenderSeat] = newLenderStack.toInt()
        cumulativeScores[borrowerSeat] = newBorrowerStack.toInt()
        val key = borrowerSeat to lenderSeat
        peerDebtLedger[key] = (peerDebtLedger[key] ?: 0L) + amount
        eliminatedSeats.remove(borrowerSeat)
        matchChampionSeat = null
        logKey("playerLoanDetailFormat", LogArg.Seat(borrowerSeat), amount, LogArg.Seat(lenderSeat))
        emitPopup(
            codedLog("playerLoanTitle"),
            codedLog("playerLoanDetailFormat", codedSeat(borrowerSeat), amount, codedSeat(lenderSeat))
        )
        return true
    }

    /**
     * Repays peer loans first and then Bank debt using surplus chips above the minimum table bet (Issue #46).
     */
    @Synchronized
    fun repayLoans(seatIndex: Int): Boolean {
        if (!usesPersistentChips()) return false
        val totalDebt = totalDebtForSeat(seatIndex)
        if (totalDebt <= 0L) return false
        val currentStack = seatChipStacks[seatIndex] ?: 0L
        val reserve = PokerVyingEngine.effectiveStartingBet(ruleset)
        var available = (currentStack - reserve).coerceAtLeast(0L)
        if (available <= 0L) return false

        var repaidTotal = 0L
        // 1. Repay peer lenders first
        val peerEntries = peerDebtLedger.entries.filter { it.key.first == seatIndex && it.value > 0L }.toList()
        for ((key, owed) in peerEntries) {
            if (available <= 0L) break
            val pay = minOf(owed, available)
            available -= pay
            repaidTotal += pay
            val remaining = owed - pay
            if (remaining <= 0L) peerDebtLedger.remove(key) else peerDebtLedger[key] = remaining
            val lenderSeat = key.second
            val newLenderStack = (seatChipStacks[lenderSeat] ?: 0L) + pay
            seatChipStacks[lenderSeat] = newLenderStack
            cumulativeScores[lenderSeat] = newLenderStack.toInt()
        }
        // 2. Repay Bank debt with any remaining surplus
        val bankOwed = bankDebtBySeat[seatIndex] ?: 0L
        if (available > 0L && bankOwed > 0L) {
            val pay = minOf(bankOwed, available)
            available -= pay
            repaidTotal += pay
            val remaining = bankOwed - pay
            if (remaining <= 0L) bankDebtBySeat.remove(seatIndex) else bankDebtBySeat[seatIndex] = remaining
        }
        if (repaidTotal <= 0L) return false

        val newStack = currentStack - repaidTotal
        seatChipStacks[seatIndex] = newStack
        cumulativeScores[seatIndex] = newStack.toInt()
        logKey("loanRepaidDetailFormat", LogArg.Seat(seatIndex), repaidTotal)
        emitPopup(
            codedLog("loanRepaidTitle"),
            codedLog("loanRepaidDetailFormat", codedSeat(seatIndex), repaidTotal)
        )
        return true
    }

    /**
     * Solo-only Undo Last Move: returns true when there is a human (Seat 0) action in the current
     * unfinished deal that can be deterministically rolled back (Issue #48).
     */
    @Synchronized
    fun canUndoLastHumanMove(): Boolean {
        if (mirror != null || playMode != PlayMode.SOLO_AI || isDealComplete()) return false
        return unrecordedChoiceSeatIndex() == 0 || lastHumanMoveIndex() >= 0
    }

    /** Where Seat 0's last move is in [dealActionHistory], or -1. Cards they selected and then cancelled moved nothing. */
    private fun lastHumanMoveIndex(): Int {
        var cancelled = false
        for (i in dealActionHistory.indices.reversed()) {
            val parts = dealActionHistory[i].split(":", limit = 3)
            if (parts.size < 3 || parts[1].toIntOrNull() != 0) continue
            when {
                parts[2] == GAME_PICK_CANCEL || parts[2] == "GF_CANCEL" -> cancelled = true
                cancelled -> cancelled = false
                else -> return i
            }
        }
        return -1
    }

    /**
     * Deterministically undoes back to immediately before Seat 0's most recent move in the current
     * deal by replaying the trimmed action log from the saved deal seed (Issue #48). While a card
     * still waits for its follow-up choice, only that card goes back to the hand.
     */
    @Synchronized
    fun undoLastHumanMove(): Boolean {
        if (!canUndoLastHumanMove()) return false
        if (unrecordedChoiceSeatIndex() == 0) {
            pendingWildCard = null
            pendingSevenSwap = null
            pendingFishingCapture = null
            pendingNinetyNineChoice = null
            announceMoveUndone()
            return true
        }
        val lastHumanIdx = lastHumanMoveIndex()
        if (lastHumanIdx < 0) return false
        val trimmedHistory = dealActionHistory.take(lastHumanIdx)
        val savedSeed = currentDealSeed
        val savedDealNum = dealNumber
        if (usesPersistentChips() && dealStartChipStacks.isNotEmpty()) {
            for ((k, v) in dealStartChipStacks) {
                seatChipStacks[k] = v
                cumulativeScores[k] = v.toInt()
            }
        }
        // Re-dealing the same deal must not apply a rule change that waits for the next deal.
        val savedPendingRuleset = pendingRuleset
        pendingRuleset = null
        dealStartCompendiumState?.let { compendiumState = it }
        gameCarry = dealStartGameCarry
        startNewDeal(explicitSeed = savedSeed, explicitDealNumber = savedDealNum)
        pendingRuleset = savedPendingRuleset
        for (entry in trimmedHistory) {
            applySerializedAction(entry, recordInHistory = false)
            dealActionHistory += entry
        }
        announceMoveUndone()
        return true
    }

    private fun announceMoveUndone() {
        logKey("moveUndoneTitle")
        emitPopup(
            codedLog("moveUndoneTitle"),
            codedLog("moveUndoneDetail")
        )
    }

    private fun computeDeckSizing(n: Int): Triple<Int, Int, Int?> = deckSizingFor(preset, ruleset, n)

    @Synchronized
    fun startNewDeal(explicitSeed: Long? = null, explicitDealNumber: Int? = null) {
        // A Guest's next Deal comes from the Hub.
        if (mirror != null) return
        pendingRuleset?.let { ruleset = it }
        pendingRuleset = null
        dealNumber = explicitDealNumber ?: (dealNumber + 1)
        dealScored = false
        lastDealSummary = null
        lastDealHeadlineLog = null
        lastCompletedTrickCards = emptyList()
        lastCompletedTrickLabel = null
        lastCompletedTrickTrucoEvent = null
        lastCompletedTrickNote = null
        lastPlay = null
        lastAcceptedReplyKey = null
        lastAcceptedReplySeq = Int.MIN_VALUE
        dealActionHistory.clear()
        clearStates()
        currentDealSeed = explicitSeed ?: rng.nextLong()
        dealRng = Random(currentDealSeed)

        val n = seats.size
        val (requiredPerSeat, reserveCards, explicitCopies) = computeDeckSizing(n)
        val scaled = DeckScaler.buildScaledDeck(
            deckSystemId = deckSystemFor(preset, ruleset, n),
            seatCount = n,
            cardsPerSeat = requiredPerSeat,
            reserveCards = reserveCards,
            explicitCopies = explicitCopies,
            customSuits = customSuitsFor(preset, ruleset)
        )
        lastDealDeckCopies = scaled.copies
        lastDealDeckSize = scaled.cards.size
        var shuffled = scaled.cards.shuffled(dealRng)
        val auditDealNumber = dealNumber
        if (matchVictory != null) {
            for (s in seats) cumulativeScores[s.seatIndex] = 0
            spadesBagsByTeam[0] = 0
            spadesBagsByTeam[1] = 0
            gameCarry = ""
            matchVictory = null
            matchRound++
            dealScoreLedger.clear()
            dealNumber = explicitDealNumber ?: 1
        }
        // After the reset above, so a rematch restored from a pause seats the same dealer.
        val dealerSeat = (dealNumber - 1) % n
        dealStartSpadesBags = spadesBagsByTeam.toMap()
        dealStartGameCarry = gameCarry
        dealStartScores = seats.associate { it.seatIndex to (cumulativeScores[it.seatIndex] ?: 0) }
        val engine = TableEngineRouting.engineFor(preset, ruleset)
        if (ruleset.familyId == CompendiumEngine.FAMILY_ID && engine != TableEngine.GAME) {
            val baseComp = compendiumState ?: CompendiumEngine.createMatch(ruleset, n)
            val preDealComp = if (baseComp.isMatchComplete) CompendiumEngine.createMatch(ruleset, n) else baseComp
            compendiumState = preDealComp
            dealStartCompendiumState = preDealComp
        } else {
            dealStartCompendiumState = null
        }

        fun dealHands(shuffled: List<Card>) {
        if (engine == TableEngine.GAME && ruleset.familyId != PokerVyingEngine.FAMILY_ID) {
            startGame(shuffled, dealerSeat, emptyMap())
            return
        }
        when (ruleset.familyId) {
            TrickTakingEngine.FAMILY_ID -> {
                val presetArg = LogArg.Preset(preset.id, preset.displayName)
                if (TrickBiddingSubEngine.requiresInteractiveBidding(preset.id, ruleset)) {
                    trickBiddingState = TrickBiddingSubEngine.createBiddingState(preset.id, ruleset, n, shuffled, dealerSeat)
                    logKey("dealBiddingOpenedFormat", dealNumber, presetArg)
                } else if (HeartsPassSubEngine.requiresPassing(preset.id, ruleset, n, dealNumber) && shuffled.size >= 52) {
                    val (dirLabel, offset) = HeartsPassSubEngine.passDirectionForDeal(dealNumber)!!
                    val hands = (0 until 4).associateWith { s -> shuffled.subList(s * 13, (s + 1) * 13).toList() }
                    heartsPassState = HeartsPassState(
                        ruleset = ruleset,
                        hands = hands,
                        directionLabel = dirLabel,
                        offset = offset,
                        activeSeatIndex = 0
                    )
                    logKey("dealHeartsPassStartedFormat", dealNumber, presetArg, LogArg.PassDirection(dirLabel))
                } else {
                    trickState = TrickTakingEngine.createDeal(ruleset, n, shuffled, dealerSeatIndex = dealerSeat)
                    val trumpArg: Any = trickState?.trumpSuit?.let { LogArg.Suit(it) } ?: LogArg.Suit("NONE")
                    logKey("dealStartedTrumpFormat", dealNumber, presetArg, trumpArg)
                }
            }
            PokerVyingEngine.FAMILY_ID -> {
                val stacks: Map<Int, Long> = if (usesPersistentChips()) {
                    val mode = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
                    if (matchChampionSeat != null) {
                        for (s in seats) {
                            seatChipStacks[s.seatIndex] = ruleset.startingPlayChips
                            bankDebtBySeat[s.seatIndex] = 0L
                        }
                        eliminatedSeats.clear()
                        peerDebtLedger.clear()
                        matchChampionSeat = null
                    }
                    // Handle any busted seats before dealing according to bankruptcyMode
                    for (s in seats) {
                        val cur = seatChipStacks[s.seatIndex] ?: 0L
                        if (cur <= 0L) {
                            when (mode) {
                                "UNLIMITED_REBUY" -> {
                                    seatChipStacks[s.seatIndex] = ruleset.startingPlayChips
                                    eliminatedSeats.remove(s.seatIndex)
                                    logKey("reboughtChipsFormat", LogArg.Seat(s.seatIndex), ruleset.startingPlayChips)
                                }
                                "BANK_LOAN" -> {
                                    borrowFromBank(s.seatIndex)
                                }
                                "PEER_OR_BANK_LOAN" -> {
                                    val lender = seats
                                        .filter { it.seatIndex != s.seatIndex && (seatChipStacks[it.seatIndex] ?: 0L) > loanAmount() }
                                        .maxByOrNull { seatChipStacks[it.seatIndex] ?: 0L }
                                    if (lender != null) borrowFromPeer(s.seatIndex, lender.seatIndex)
                                    else borrowFromBank(s.seatIndex)
                                }
                                else -> {
                                    eliminatedSeats += s.seatIndex
                                }
                            }
                        }
                    }
                    val active = seats.filter { it.seatIndex !in eliminatedSeats && (seatChipStacks[it.seatIndex] ?: 0L) > 0L }
                    if (active.size < 2) {
                        // Reset for a fresh table if fewer than 2 funded seats remain
                        for (s in seats) seatChipStacks[s.seatIndex] = ruleset.startingPlayChips
                        eliminatedSeats.clear()
                        matchChampionSeat = null
                        seats.associate { it.seatIndex to ruleset.startingPlayChips }
                    } else {
                        active.associate { it.seatIndex to (seatChipStacks[it.seatIndex] ?: ruleset.startingPlayChips) }
                    }
                } else {
                    seats.associate { it.seatIndex to maxOf(it.playChips, 1000L) }
                }
                    dealStartChipStacks = seatChipStacks.toMap()
                    dealStartLoans = currentLoans()
                    val effectiveDealer = if (dealerSeat in stacks.keys) dealerSeat else stacks.keys.min()
                    val presetArg = LogArg.Preset(preset.id, preset.displayName)
                    when {
                        engine == TableEngine.GAME -> startGame(shuffled, effectiveDealer, stacks)
                        engine == TableEngine.BLACKJACK -> {
                            val bet = PokerVyingEngine.effectiveStartingBet(ruleset)
                            blackjackState = BlackjackTableSubEngine.createDeal(
                                ruleset = ruleset,
                                seatIndices = stacks.keys.sorted(),
                                shuffledCards = shuffled,
                                wagerAmount = bet,
                                dealerSeatIndex = effectiveDealer,
                                seatStacks = stacks
                            )
                            logKey("dealStartedWagerFormat", dealNumber, presetArg, bet)
                        }
                        engine == TableEngine.TRUCO -> {
                            trucoState = TrucoTableSubEngine.createDeal(
                                ruleset = ruleset,
                                seatIndices = stacks.keys.sorted(),
                                shuffledCards = shuffled,
                                dealerSeat = effectiveDealer
                            )
                            logKey("dealStartedTrucoFormat", dealNumber, presetArg)
                        }
                        else -> {
                            pokerState = PokerVyingEngine.createPokerDeal(ruleset, stacks, shuffled, dealerSeatIndex = effectiveDealer)
                            logKey("dealStartedPotFormat", dealNumber, presetArg, pokerState?.totalPot ?: 0L)
                        }
                    }
                }
                SheddingClimbingEngine.FAMILY_ID -> {
                    when {
                        engine == TableEngine.DURAK -> {
                            durakState = SheddingClimbingEngine.createDurakDeal(ruleset, n, shuffled)
                        }
                        engine == TableEngine.CLIMBING -> {
                            val perSeat = (shuffled.size / n).coerceAtLeast(1)
                            val hands = (0 until n).associateWith { s -> shuffled.subList(s * perSeat, (s + 1) * perSeat) }
                            val needsStarter = preset.id == "big-two" || preset.id == "pusoy-dos"
                            val starterSuit = ruleset.stringRule("starterSuit", "DIAMONDS")
                            val opener = if (needsStarter) {
                                hands.entries.firstOrNull { (_, h) -> h.any { it.suit == starterSuit && it.rank == 3 } }?.key ?: 0
                            } else 0
                            climbingState = ClimbingDealState(
                                ruleset = ruleset,
                                seatCount = n,
                                hands = hands,
                                activeSeatIndex = opener,
                                mustIncludeStarterCard = needsStarter,
                                starterSuit = starterSuit
                            )
                        }
                        else -> {
                            matchingState = SheddingClimbingEngine.createMatchingDeal(ruleset, n, dealRng, preShuffledCards = shuffled)
                        }
                    }
                    logKey("dealStartedFormat", dealNumber, LogArg.Preset(preset.id, preset.displayName))
                }
                FishingEngine.FAMILY_ID -> {
                    fishingState = FishingEngine.createDeal(ruleset, n, shuffled)
                    logKey("dealStartedFormat", dealNumber, LogArg.Preset(preset.id, preset.displayName))
                }
                RealTimeReflexEngine.FAMILY_ID -> {
                    when {
                        engine == TableEngine.SPEED -> {
                            speedState = SpeedSubEngine.createDeal(ruleset, n, shuffled)
                        }
                        engine == TableEngine.WAR -> {
                            warState = WarSubEngine.createDeal(ruleset, n, shuffled)
                        }
                        else -> {
                            ratscrewState = RealTimeReflexEngine.createRatscrewDeal(ruleset, n, dealRng, preShuffledCards = shuffled)
                        }
                    }
                    logKey("dealStartedFormat", dealNumber, LogArg.Preset(preset.id, preset.displayName))
                }
                RummyMeldingEngine.FAMILY_ID -> {
                    rummyState = RummyMeldingEngine.createDeal(ruleset, n, shuffled)
                    logKey("dealStartedFormat", dealNumber, LogArg.Preset(preset.id, preset.displayName))
                }
                BluffingSocialEngine.FAMILY_ID -> {
                    if (engine == TableEngine.GO_FISH) {
                        goFishState = GoFishSubEngine.createDeal(ruleset, n, shuffled)
                    } else {
                        cheatState = BluffingSocialEngine.createCheatDeal(ruleset, n, shuffled)
                    }
                    logKey("dealStartedFormat", dealNumber, LogArg.Preset(preset.id, preset.displayName))
                }
                MemoryGridEngine.FAMILY_ID -> {
                    when {
                        engine == TableEngine.THIRTY_ONE -> {
                            thirtyOneState = ThirtyOneSubEngine.createDeal(ruleset, n, shuffled)
                        }
                        engine == TableEngine.CUCKOO -> {
                            cuckooState = CuckooSubEngine.createDeal(ruleset, n, shuffled, dealerSeat = dealerSeat)
                        }
                        else -> {
                            golfState = MemoryGridEngine.createGolfDeal(ruleset, n, shuffled)
                        }
                    }
                    logKey("dealStartedFormat", dealNumber, LogArg.Preset(preset.id, preset.displayName))
                }
                LayoutAddingEngine.FAMILY_ID -> {
                    when {
                        engine == TableEngine.CRIBBAGE -> {
                            // Individual Cribbage ends the moment a seat counts out; partnership totals are checked after the deal.
                            val countOut = !isPartnershipTable()
                            cribbageState = CribbageSubEngine.createDeal(
                                ruleset, n, shuffled, dealerSeat = dealerSeat,
                                matchScoresBefore = if (countOut) cumulativeScores.toMap() else emptyMap(),
                                matchTarget = if (countOut) LayoutAddingEngine.cribbageTargetScore(ruleset) else null
                            )
                        }
                        engine == TableEngine.SEVENS -> {
                            sevensState = SevensSubEngine.createDeal(ruleset, n, shuffled)
                        }
                        else -> {
                            ninetyNineState = LayoutAddingEngine.createNinetyNineDeal(ruleset, n, shuffled)
                        }
                    }
                    logKey("dealStartedFormat", dealNumber, LogArg.Preset(preset.id, preset.displayName))
                }
                CompendiumEngine.FAMILY_ID -> {
                    val comp = dealStartCompendiumState ?: CompendiumEngine.createMatch(ruleset, n)
                    compendiumState = comp
                    pendingCompendiumDeck = shuffled
                    val dealerChooses = ruleset.boolRule("dealerChoosesContract", true)
                    val avail = comp.availableContractsPerDealer[comp.activeDealerSeat].orEmpty()
                    if (!dealerChooses && avail.isNotEmpty()) {
                        startCompendiumContract(comp.activeDealerSeat, avail.first().id)
                    } else {
                        logKey("compendiumChooseContractFormat", dealNumber, LogArg.Seat(comp.activeDealerSeat))
                    }
                }
                else -> {
                    trickState = TrickTakingEngine.createDeal(ruleset, n, shuffled)
            }
        }
        }
        val logSizeBeforeDeal = eventLog.size
        dealHands(shuffled)
        // "Redeal hopeless hands": throw the deal in and reshuffle (from the same seeded generator, so every
        // device and replay lands on the same cards) while any Player holds no Ace, picture card or Joker.
        // Each rejected deal's log lines are dropped, so the log describes the deal actually played.
        if (BalanceHouseRules.weakHandRedeal(preset, ruleset)) {
            var redeals = 0
            while (redeals < MAX_WEAK_HAND_REDEALS &&
                seats.any { BalanceHouseRules.isWeakHand(rawHandForSeat(it.seatIndex)) }
            ) {
                redeals++
                while (eventLog.size > logSizeBeforeDeal) eventLog.removeAt(eventLog.size - 1)
                clearStates()
                dealStartCompendiumState?.let { compendiumState = it }
                shuffled = scaled.cards.shuffled(dealRng)
                dealHands(shuffled)
            }
            if (redeals > 0) logKey("redealLogFormat", redeals, section = "balance")
        }
        currentDeckAuditHash = sha256Hex(
            "$matchId|$auditDealNumber|$currentDealSeed|${shuffled.joinToString(",") { it.code }}"
        )
        if (isDealComplete()) {
            finalizeDealIfComplete()
        }
        showOpeningHand()
    }

    private fun startGame(shuffled: List<Card>, dealerSeat: Int, stacks: Map<Int, Long>) {
        val setup = GameSetup(
            presetId = preset.id,
            rules = ruleset,
            seatCount = seats.size,
            deck = shuffled,
            dealer = dealerSeat,
            dealNumber = dealNumber,
            scores = seats.map { cumulativeScores[it.seatIndex] ?: 0 },
            carry = dealStartGameCarry,
            stacks = seats.map { stacks[it.seatIndex] ?: 0L },
            ai = seats.filter { it.isAi }.map { it.seatIndex }.toSet(),
            sittingOut = if (stacks.isEmpty()) emptySet() else seats.map { it.seatIndex }.filter { it !in stacks }.toSet(),
            // A separate stream, so rule shuffles never depend on how many choices an AI has made.
            rng = Random(currentDealSeed xor GAME_RNG_SALT)
        )
        game = GameRegistry.spec(preset.id)!!.create(setup)
        val presetArg = if (GameBuilder.isBuilt(preset.id)) LogArg.Literal(ruleset.displayName) else LogArg.Preset(preset.id, preset.displayName)
        when (val trump = game?.trump) {
            // In Tarot the trumps are a suit of their own, so there is none to name.
            null, "NONE", "TRUMP" -> logKey("dealStartedFormat", dealNumber, presetArg)
            else -> logKey("dealStartedTrumpFormat", dealNumber, presetArg, LogArg.Suit(trump))
        }
        if (MatchRules.isGolden(ruleset, dealNumber)) logKey("goldenDealStarts")
        drainGameLog()
    }

    private fun drainGameLog(): List<Msg> =
        game?.drainLog().orEmpty().onEach { eventLog += LogEntry.Game(it) }

    /**
     * What lies in front of each Seat for a view that sits nowhere. Most of the other Seats see the same rows; one whose
     * view differs knows something the rest don't, or (a Bridge declarer playing the dummy) sees those cards elsewhere.
     */
    private fun publicRows(g: TableGame): List<SeatRow> {
        g.publicRows()?.let { return it }
        val seen = seats.indices.map { g.rows(it) }
        return seats.indices.flatMap { x ->
            seen.filterIndexed { viewer, _ -> viewer != x }.map { rows -> rows.filter { it.seat == x } }
                .groupBy { rows -> rows.flatMap { row -> row.cards.map { it.id } } }.values
                .maxWithOrNull(compareBy({ it.size }, { group -> -group[0].sumOf { it.cards.size } }))?.first().orEmpty()
        }
    }

    /** Where the piles of [g] lie among the [cards] of its table that a view shows. A pile the view sees part of is as long as that part. */
    private fun tablePiles(g: TableGame, viewer: Int, cards: List<Card>, loc: String): List<TablePile> {
        val piles = g.piles(viewer)
        if (piles.isEmpty()) return emptyList()
        val of = HashMap<Int, CardPile>()
        for (pile in piles) for (card in pile.cards) of[card.id] = pile
        val text = gameText(loc)
        return buildList {
            var i = 0
            while (i < cards.size) {
                val pile = of[cards[i].id]
                var end = i + 1
                if (pile != null) {
                    while (end < cards.size && of[cards[end].id] === pile) end++
                    if (end - i > 1 || pile.label != null) add(TablePile(i, end - i, pile.label?.let { text.render(it) }))
                }
                i = end
            }
        }
    }

    /** The middle of the table for a view that sits nowhere: only the cards that every Seat sees there. */
    private fun publicTable(g: TableGame): List<Card> {
        val seen = seats.indices.map { g.table(it) }
        val open = seen.map { cards -> cards.filterNot { TableGame.isFaceDown(it) }.mapTo(HashSet()) { it.id } }
        // The Seat that knows least has the backs where others see a face.
        return seen.minBy { cards -> cards.count { !TableGame.isFaceDown(it) } }.filter { c -> TableGame.isFaceDown(c) || open.all { c.id in it } }
    }

    private fun gameText(loc: String) = GameText(loc) { seatName(it, loc) }

    /** The options [seat] can take now: all of them, or those fitting the cards it just picked. */
    private fun gameOptions(g: TableGame, seat: Int): List<Opt> =
        gamePicks[seat]?.let { g.match(seat, it) } ?: g.options(seat)

    /**
     * What a button for the option at [index] of [listed] sends. Many games give several options one id
     * and tell them apart by their cards, so after the first each also carries its number: `MELD#2`.
     */
    private fun actionIdAt(listed: List<Opt>, index: Int): String {
        val id = listed[index].id
        val before = (0 until index).count { listed[it].id == id }
        return if (before == 0) id else "$id$SAME_ID_MARK${before + 1}"
    }

    /** The option of [listed] that [actionId] from [actionIdAt] names. */
    private fun optionFor(listed: List<Opt>, actionId: String): Opt? =
        listed.indices.firstOrNull { actionIdAt(listed, it) == actionId }?.let { listed[it] }

    /** The action id of [opt] in [listed], where it may be another copy with the same id and cards. */
    private fun actionIdOf(listed: List<Opt>, opt: Opt): String {
        val cards = opt.cards.map { it.id }.toSet()
        val index = listed.indices.firstOrNull { listed[it].id == opt.id && listed[it].cards.map { c -> c.id }.toSet() == cards }
        return if (index == null) opt.id else actionIdAt(listed, index)
    }

    /** Performs a listed option. Nothing changes when the game refuses the move. */
    private fun runGameOption(g: TableGame, seat: Int, opt: Opt) {
        gamePicks.remove(seat)
        val tricksBefore = g.finishedTricks
        g.apply(seat, opt)
        // Where Seats play at once, somebody else's move leaves a Player's open choice alone while it can still be made.
        gamePicks.entries.removeAll { (picker, cards) -> g.over || !g.mayAct(picker) || g.match(picker, cards).isEmpty() }
        val said = drainGameLog()
        if (g.finishedTricks != tricksBefore) {
            lastCompletedTrickCards = g.finishedTrick.map { codedSeat(it.first) to it.second }
            val note = g.finishedTrickWinner?.let { Msg("winsTrick", SeatRef(it)) } ?: Msg("trickSpoiled")
            lastCompletedTrickNote = note
            lastPlay = gameText(CodedText.LOCALE).render(note) to g.finishedTrick.map { it.second }
        } else {
            said.lastOrNull { it.showsPlay }?.let { lastPlay = gameText(CodedText.LOCALE).render(it) to it.cards }
        }
    }

    private fun startCompendiumContract(dealerSeat: Int, contractId: String) {
        val comp = compendiumState ?: return
        val nextComp = CompendiumEngine.selectContract(comp, dealerSeat, contractId)
        compendiumState = nextComp
        val chosen = nextComp.activeContract ?: return
        if (chosen.delegateFamilyId == LayoutAddingEngine.FAMILY_ID) {
            val sevensRules = LayoutAddingFamily.presets.first { it.id == "sevens" }.defaultRuleset
                .copy(deckSystemId = ruleset.deckSystemId)
            sevensState = SevensSubEngine.createDeal(sevensRules, seats.size, pendingCompendiumDeck)
        } else {
            val isTrumps = chosen.id == "trumps" || chosen.id.startsWith("trumps-")
            val subRules = Ruleset(
                id = "comp-${chosen.id}",
                familyId = TrickTakingEngine.FAMILY_ID,
                presetId = "compendium-${chosen.id}",
                displayName = chosen.label,
                deckSystemId = ruleset.deckSystemId,
                houseRules = mapOf(
                    "trumpMode" to if (isTrumps) TrumpMode.FIXED.name else TrumpMode.NO_TRUMP.name,
                    "fixedTrumpSuit" to "SPADES",
                    "mustFollowSuit" to "true",
                    "mustBreakTrump" to if (chosen.id == "no-hearts") "true" else "false",
                    "scoringMode" to ScoringMode.PLAIN_TRICKS.name
                )
            )
            trickState = TrickTakingEngine.createDeal(subRules, seats.size, pendingCompendiumDeck, dealerSeatIndex = dealerSeat)
        }
        logKey("contractSelectedFormat", dealNumber, LogArg.CompendiumContractName(chosen.id, chosen.label))
    }

    @Synchronized
    fun confirmPassAndPlayHandoff() {
        awaitingHandoffSeat = null
        lastHumanSeatViewed = screenSeatOr(activeSeatIndex())
    }

    fun playSelectedCards(seatIndex: Int, cards: List<Card>): Boolean =
        playSelectedCardsWithResult(seatIndex, cards).accepted

    /**
     * Attempts to play [cards] for [seatIndex] and returns a structured [PlayResult] with an
     * actionable human-readable rejection reason whenever a move is not legal (Issue #21).
     */
    @Synchronized
    fun playSelectedCardsWithResult(seatIndex: Int, cards: List<Card>): PlayResult {
        mirror?.let { m ->
            if (cards.isEmpty()) return PlayResult(false, GameplayLocalization.hint("cardCannotPlay", localeTag))
            return mirrorIntent(m, seatIndex, "PLAY:$seatIndex:${cards.joinToString(",") { it.id.toString() }}")
        }
        val loc = this.localeTag
        if (isDealComplete()) {
            return PlayResult(false, GameplayLocalization.hint("dealComplete", loc))
        }
        if (cards.isEmpty()) {
            return PlayResult(false, GameplayLocalization.hint("cardCannotPlay", loc))
        }
        when (currentPhase()) {
            TablePhase.BIDDING -> if (game == null) return PlayResult(false, GameplayLocalization.hint("chooseBidOrTrump", loc))
            TablePhase.CONTRACT_SELECTION -> return PlayResult(false, GameplayLocalization.hint("pickContract", loc))
            TablePhase.DEAL_COMPLETE -> return PlayResult(false, GameplayLocalization.hint("dealComplete", loc))
            TablePhase.PASSING, TablePhase.PLAYING -> Unit
        }
        if (speedState == null && !(game?.mayAct(seatIndex) ?: (seatIndex == activeSeatIndex()))) {
            return PlayResult(false, GameplayLocalization.hint("waitingForFormat", loc, seatName(activeSeatIndex())))
        }
        if (pokerState != null && !pokerState!!.inDrawPhase) {
            return PlayResult(false, GameplayLocalization.hint("bettingRound", loc))
        }
        if (blackjackState != null) {
            return PlayResult(false, GameplayLocalization.hint("useBlackjackButtons", loc))
        }
        if (trucoState?.hasPendingCall == true) {
            return PlayResult(false, GameplayLocalization.hint("respondTruco", loc))
        }
        if (pendingWildCard != null) {
            return PlayResult(false, GameplayLocalization.hint("chooseWildSuit", loc))
        }
        if (pendingSevenSwap != null) {
            return PlayResult(false, GameplayLocalization.hint("chooseSwapOpponent", loc))
        }
        if (pendingFishingCapture != null) {
            return PlayResult(false, GameplayLocalization.hint("chooseCaptureOption", loc))
        }
        if (pendingNinetyNineChoice != null) {
            return PlayResult(false, GameplayLocalization.hint("chooseNinetyNineValue", loc))
        }
        if (cheatState?.pendingWinnerSeat != null) {
            return PlayResult(false, GameplayLocalization.hint("challengeOrAccept", loc))
        }
        if (goFishState?.pendingRank != null) {
            return PlayResult(false, GameplayLocalization.hint("chooseAskTarget", loc))
        }
        if (fishingState?.awaitingKoiKoiDecisionForSeat != null) {
            return PlayResult(false, GameplayLocalization.hint("chooseKoiKoi", loc))
        }
        if (cuckooState != null) {
            return PlayResult(false, GameplayLocalization.hint("useKeepOrSwap", loc))
        }
        if (warState != null || ratscrewState != null) {
            return PlayResult(false, GameplayLocalization.hint("useFlipOrSlap", loc))
        }

        val outcome = runCatching {
            when {
                game != null -> {
                    val g = game!!
                    val fits = g.match(seatIndex, cards)
                    when (fits.size) {
                        0 -> return PlayResult(false, GameplayLocalization.hint(if (g.phase == GamePhase.BIDDING) "chooseBidOrTrump" else "cardCannotPlay", loc))
                        1 -> runGameOption(g, seatIndex, fits.single())
                        else -> gamePicks[seatIndex] = cards
                    }
                }
                heartsPassState != null -> {
                    val prevPass = heartsPassState!!
                    if (cards.size != 3) {
                        return PlayResult(false, "Select exactly 3 cards to pass ${prevPass.directionLabel}.")
                    }
                    val nextPass = HeartsPassSubEngine.submitPass(prevPass, seatIndex, cards)
                    logKey("heartsPassSelectedFormat", LogArg.Seat(seatIndex), LogArg.PassDirection(prevPass.directionLabel))
                    if (nextPass.allSubmitted) {
                        trickState = HeartsPassSubEngine.executePassToTrickDeal(nextPass)
                        heartsPassState = null
                        logKey("heartsPassesExchangedFormat", LogArg.PassDirection(prevPass.directionLabel), LogArg.Seat(trickState!!.activeSeatIndex))
                        emitPopup("Cards Passed ${prevPass.directionLabel}", "${seatName(trickState!!.activeSeatIndex)} holds 2♣ and leads Trick 1.")
                    } else {
                        heartsPassState = nextPass
                    }
                }
                pokerState != null && pokerState!!.inDrawPhase -> {
                    val st = pokerState!!
                    val maxD = PokerVyingEngine.maxDrawDiscards(ruleset)
                    if (cards.size > maxD) {
                        return PlayResult(false, "Select at most $maxD cards to discard and replace.")
                    }
                    pokerState = PokerVyingEngine.applyDrawDiscard(st, seatIndex, cards.map { it.id }.toSet())
                    logKey("discardedDrewFormat", LogArg.Seat(seatIndex), cards.size)
                }
                trucoState != null -> {
                    val prev = trucoState!!
                    val card = cards.first()
                    val next = TrucoTableSubEngine.playCard(prev, seatIndex, card)
                    trucoState = next
                    logKey("playedCardFormat", LogArg.Seat(seatIndex), card.displayName)
                    if (next.trickWinners.size > prev.trickWinners.size) {
                        val completedPlays = prev.currentTrickPlays + (seatIndex to card)
                        lastCompletedTrickCards = completedPlays.map { codedSeat(it.first) to it.second }
                        lastCompletedTrickTrucoEvent = next.lastEvent
                        lastCompletedTrickLabel = if (next.lastEvent == null) next.lastNote else null
                    }
                }
                trickState != null -> {
                    val prev = trickState!!
                    val card = cards.first()
                    val legal = TrickTakingEngine.legalPlays(prev, seatIndex)
                    if (card !in legal) {
                        val leadSuit = prev.currentTrick.firstOrNull()?.card?.suit
                        val reason = if (leadSuit != null && prev.hands[seatIndex].orEmpty().any { it.suit == leadSuit }) {
                            "You must follow the led suit (${leadSuit.lowercase().replaceFirstChar { it.uppercase() }})."
                        } else if (!prev.trumpBroken && prev.trumpSuit != null && card.suit == prev.trumpSuit) {
                            "Trump (${prev.trumpSuit.lowercase().replaceFirstChar { it.uppercase() }}) has not been broken yet."
                        } else {
                            "${card.displayName} cannot be played on this trick — choose a highlighted card."
                        }
                        return PlayResult(false, reason)
                    }
                    val next = TrickTakingEngine.playCard(prev, seatIndex, card)
                    trickState = next
                    logKey("playedCardFormat", LogArg.Seat(seatIndex), card.displayName)
                    if (next.completedTricks > prev.completedTricks) {
                        val winnerSeat = next.activeSeatIndex
                        val completedPlays = prev.currentTrick + TrickPlay(seatIndex, card)
                        lastCompletedTrickCards = completedPlays.map { codedSeat(it.seatIndex) to it.card }
                        lastCompletedTrickLabel = "Trick #${next.completedTricks} won by ${seatName(winnerSeat)}"
                        if (!next.isDealComplete) {
                            emitPopup(
                                title = "${seatName(winnerSeat)} won Trick #${next.completedTricks}",
                                detail = "${seatName(winnerSeat)} leads next (${next.tricksWon[winnerSeat] ?: 1} tricks won)."
                            )
                        }
                    }
                }
                matchingState != null -> {
                    val st = matchingState!!
                    val card = cards.first()
                    val legal = SheddingClimbingEngine.legalMatchingPlays(st, seatIndex)
                    if (card !in legal) {
                        val reason = if (st.pendingDrawPenalty > 0) {
                            "Stack a matching Draw card or tap Draw +${st.pendingDrawPenalty}."
                        } else {
                            "${card.displayName} doesn't match ${st.activeColorOrSuit} or the top rank — play a highlighted card or Draw."
                        }
                        return PlayResult(false, reason)
                    }
                    val isWildPlay = SheddingClimbingEngine.isWildMatchingCard(card, ruleset)
                    val isSevenSwap = ruleset.boolRule("sevenSwapHands", false) && card.rank == 7
                    val isHumanSeat = seats.firstOrNull { it.seatIndex == seatIndex }?.isAi == false
                    val hasOtherCards = st.hands.getValue(seatIndex).size > 1
                    if (isWildPlay && isHumanSeat && hasOtherCards && !isExecutingAutomatedTurn && !isReplaying) {
                        pendingWildCard = seatIndex to card
                        return PlayResult(true)
                    }
                    if (isSevenSwap && isHumanSeat && hasOtherCards && seats.size > 1 && !isExecutingAutomatedTurn && !isReplaying) {
                        pendingSevenSwap = seatIndex to card
                        return PlayResult(true)
                    }
                    val bestSuit = st.hands.getValue(seatIndex)
                        .filter { it.id != card.id && it.suit != "WILD" && it.suit != "WILD_SYMBOL" }
                        .groupingBy { it.suit }.eachCount().maxByOrNull { it.value }?.key
                        ?: st.activeColorOrSuit
                    val swapTarget = if (isSevenSwap && hasOtherCards) {
                        st.hands.entries
                            .filter { it.key != seatIndex }
                            .minByOrNull { it.value.size }?.key
                    } else null
                    matchingState = SheddingClimbingEngine.playMatchingCard(
                        st, seatIndex, card,
                        chosenWildSuitOrColor = bestSuit,
                        swapTargetSeat = swapTarget
                    )
                    if (swapTarget != null) {
                        logKey("shedAndSwappedFormat", LogArg.Seat(seatIndex), card.displayName, LogArg.Seat(swapTarget))
                    } else {
                        logKey("shedCardFormat", LogArg.Seat(seatIndex), card.displayName)
                    }
                }
                durakState != null -> {
                    val st = durakState!!
                    val card = cards.first()
                    val legal = SheddingClimbingEngine.legalDurakPlays(st, seatIndex)
                    if (card !in legal) {
                        val reason = if (st.defendingPhase) {
                            "${card.displayName} cannot beat the open attack card (trump: ${st.trumpSuit})."
                        } else {
                            "${card.displayName} does not match any rank on the table — play a highlighted card or End Bout."
                        }
                        return PlayResult(false, reason)
                    }
                    val wasDefending = st.defendingPhase
                    val next = SheddingClimbingEngine.playDurakCard(st, seatIndex, card)
                    durakState = next
                    logKey(if (wasDefending) "defendedWithFormat" else "attackedWithFormat", LogArg.Seat(seatIndex), card.displayName)
                }
                climbingState != null -> {
                    val prev = climbingState!!
                    val next = SheddingClimbingEngine.playClimbingCombo(prev, seatIndex, cards)
                    climbingState = next
                    logKey("climbedWithFormat", LogArg.Seat(seatIndex), cards.joinToString(" ") { it.displayName })
                    if (next.revolutionActive != prev.revolutionActive) {
                        emitPopup(
                            title = if (next.revolutionActive) "Revolution!" else "Counter-Revolution!",
                            detail = "${seatName(seatIndex)} played 4-of-a-kind — card strength order flipped!"
                        )
                    }
                }
                fishingState != null -> {
                    val prev = fishingState!!
                    val card = cards.first()
                    val isInteractiveHuman = seats.firstOrNull { it.seatIndex == seatIndex }?.isAi == false &&
                        !isExecutingAutomatedTurn && !isReplaying
                    val isLegalTurn = !prev.isDealComplete &&
                        prev.activeSeatIndex == seatIndex &&
                        prev.awaitingKoiKoiDecisionForSeat == null &&
                        card in prev.hands[seatIndex].orEmpty()
                    val captureOptions = if (isLegalTurn) FishingEngine.legalCaptureOptions(prev, seatIndex, card) else emptyList()
                    val canPromptCapture = isLegalTurn && isInteractiveHuman && pendingFishingCapture == null
                    if (canPromptCapture && captureOptions.size > 1) {
                        pendingFishingCapture = PendingFishingCapture(seatIndex, card, captureOptions, nextPromptToken())
                        return PlayResult(true)
                    }
                    if (pendingFishingCapture != null) {
                        return PlayResult(false, "Resolve or cancel the pending capture choice first.")
                    }
                    val chosenCapture = if (captureOptions.size == 1) captureOptions.single() else emptyList()
                    applyFishingPlay(prev, seatIndex, card, chosenCapture)
                }
                speedState != null -> {
                    val card = cards.first()
                    val legal = SpeedSubEngine.legalPlays(speedState!!, seatIndex)
                    if (card !in legal) {
                        return PlayResult(false, "${card.displayName} is not ±1 rank from either center pile.")
                    }
                    speedState = SpeedSubEngine.playCard(speedState!!, seatIndex, card)
                    logPlay("racedCardFormat", seatIndex, card)
                }
                rummyState != null -> {
                    var st = rummyState!!
                    if (!st.hasDrawnThisTurn) st = RummyMeldingEngine.drawFromStock(st, seatIndex)
                    if (cards.size >= 3 && RummyMeldingEngine.supportsTableMelds(ruleset)) {
                        rummyState = RummyMeldingEngine.meldCards(st, seatIndex, cards)
                        logKey("meldedCardsFormat", LogArg.Seat(seatIndex), cards.joinToString(" ") { it.displayName })
                        emitPopup("Table Meld!", "${seatName(seatIndex)} laid down ${cards.joinToString(" ") { it.displayName }}.")
                    } else {
                        rummyState = RummyMeldingEngine.discardCard(st, seatIndex, cards.first())
                        logKey("discardedCardFormat", LogArg.Seat(seatIndex), cards.first().displayName)
                    }
                }
                goFishState != null -> {
                    val ranks = cards.map { it.rank }.distinct()
                    if (ranks.size != 1) return PlayResult(false, "Pick cards of one rank to ask for.")
                    goFishState = GoFishSubEngine.chooseRank(goFishState!!, seatIndex, ranks.single(), ::seatName)
                    if (goFishState!!.pendingRank == null) {
                        goFishState!!.lastEvent?.let { eventLog += LogEntry.GoFish(it) }
                    }
                }
                cheatState != null -> {
                    val expected = cheatState!!.expectedRank
                    cheatState = BluffingSocialEngine.submitCheatClaim(cheatState!!, seatIndex, cards)
                    // These cards lie face down, so the cards an earlier doubt turned up are no longer the last ones seen.
                    lastPlay = null
                    logKey("claimedRankFormat", LogArg.Seat(seatIndex), cards.size, GameText.rankLabel(expected))
                }
                golfState != null -> {
                    val st = golfState!!
                    val slot = st.grids.getValue(seatIndex).indexOf(cards.first()).coerceAtLeast(0)
                    golfState = MemoryGridEngine.swapGridSlot(st, seatIndex, slot, takeDiscard = false)
                    logKey("swappedGridSlotFormat", LogArg.Seat(seatIndex), slot + 1)
                }
                thirtyOneState != null -> {
                    var st = thirtyOneState!!
                    if (!st.hasDrawnThisTurn) st = ThirtyOneSubEngine.drawCard(st, seatIndex, fromDiscard = false)
                    thirtyOneState = ThirtyOneSubEngine.discardCard(st, seatIndex, cards.first())
                    logKey("discardedCardFormat", LogArg.Seat(seatIndex), cards.first().displayName)
                }
                sevensState != null -> {
                    val card = cards.first()
                    val legal = SevensSubEngine.legalPlays(sevensState!!, seatIndex)
                    if (card !in legal) {
                        return PlayResult(false, "${card.displayName} does not connect adjacent to an open suit or anchor.")
                    }
                    sevensState = SevensSubEngine.playCard(sevensState!!, seatIndex, card)
                    logKey("connectedCardFormat", LogArg.Seat(seatIndex), card.displayName)
                }
                cribbageState != null -> {
                    val card = cards.first()
                    val legal = CribbageSubEngine.legalPlays(cribbageState!!, seatIndex)
                    if (card !in legal) {
                        return PlayResult(false, "${card.displayName} would exceed the pegging limit of 31.")
                    }
                    val before = cribbageState!!
                    val after = CribbageSubEngine.playOrDiscardCard(before, seatIndex, card)
                    cribbageState = after
                    if (before.stage == CribbageStage.CRIB_DISCARD) {
                        logKey("discardedToCribFormat", LogArg.Seat(seatIndex))
                        after.starter?.let { starter ->
                            eventLog += LogEntry.Game(Msg("trumpTurned", starter))
                            logPegged(after.dealerSeat, after.pegScores.getValue(after.dealerSeat), starter)
                        }
                    } else {
                        // The count starts again at 0 after 31 or a Go, so it is worked out from the card.
                        val count = before.pegTotal + LayoutAddingEngine.cribbageCardVal(card)
                        logKey("peggedCardFormat", LogArg.Seat(seatIndex), card.displayName, count)
                        val earned = CribbageSubEngine.peggingPoints(before.pegPile + card, count)
                        logPegged(seatIndex, earned, Msg(if (count == 31 && earned == 2) "noddyHitter" else "noddyPlay"))
                        logPegged(seatIndex, after.pegScores.getValue(seatIndex) - before.pegScores.getValue(seatIndex) - earned, Msg("noddyLast"))
                    }
                }
                ninetyNineState != null -> {
                    val st = ninetyNineState!!
                    val card = cards.first()
                    val isInteractiveHuman = seats.firstOrNull { it.seatIndex == seatIndex }?.isAi == false &&
                        !isExecutingAutomatedTurn && !isReplaying
                    val isLegalTurn = st.winnerSeat == null &&
                        st.activeSeatIndex == seatIndex &&
                        card in st.hands[seatIndex].orEmpty()
                    val canPromptValue = isLegalTurn && isInteractiveHuman && pendingNinetyNineChoice == null
                    if (canPromptValue && LayoutAddingEngine.hasNinetyNineValueChoice(card)) {
                        pendingNinetyNineChoice = PendingNinetyNineChoice(seatIndex, card, nextPromptToken())
                        return PlayResult(true)
                    }
                    if (pendingNinetyNineChoice != null) {
                        return PlayResult(false, "Resolve or cancel the pending card value choice first.")
                    }
                    ninetyNineState = LayoutAddingEngine.playNinetyNineCard(st, seatIndex, card)
                    logPlay("playedNinetyNineFormat", seatIndex, card, ninetyNineState!!.runningTotal)
                }
                else -> return PlayResult(false, "Playing cards directly is not available in this phase.")
            }
            if (!isReplaying) {
                dealActionHistory += "PLAY:$seatIndex:${cards.joinToString(",") { it.id.toString() }}"
            }
            finalizeDealIfComplete()
            updatePrivacyHandoffIfNeeded()
            PlayResult(true)
        }
        return outcome.getOrElse { err ->
            PlayResult(false, err.message?.takeIf { it.isNotBlank() } ?: "That combination is not a legal play right now.")
        }
    }

    @Synchronized
    fun triggerAction(seatIndex: Int, actionId: String): Boolean {
        mirror?.let { m -> return mirrorIntent(m, seatIndex, "ACT:$seatIndex:$actionId").accepted }
        val isNextDealAction = actionId == "NEXT_DEAL" || actionId.startsWith("NEXT_DEAL:")
        val isPostDealBankrollAction = actionId == "BORROW_BANK" ||
            actionId.startsWith("BORROW_PEER_") ||
            actionId == "REPAY_LOAN"
        if (isDealComplete() && !isNextDealAction && !isPostDealBankrollAction) return false
        return runCatching {
            when {
                actionId == "NEXT_DEAL" -> startNewDeal()
                actionId.startsWith("NEXT_DEAL:") -> {
                    val explicitSeed = actionId.removePrefix("NEXT_DEAL:").toLongOrNull()
                    startNewDeal(explicitSeed = explicitSeed)
                }
                actionId == "BORROW_BANK" -> {
                    if (!borrowFromBank(seatIndex)) return false
                }
                actionId.startsWith("BORROW_PEER_") -> {
                    val lenderSeat = actionId.removePrefix("BORROW_PEER_").toIntOrNull() ?: return false
                    if (!borrowFromPeer(seatIndex, lenderSeat)) return false
                }
                actionId == "REPAY_LOAN" -> {
                    if (!repayLoans(seatIndex)) return false
                }

                game != null && actionId == GAME_PICK_CANCEL -> {
                    if (gamePicks.remove(seatIndex) == null) return false
                }
                game != null && !isNextDealAction && !isPostDealBankrollAction -> {
                    val g = game!!
                    if (!g.mayAct(seatIndex)) return false
                    val opt = optionFor(gameOptions(g, seatIndex), actionId)
                        ?: g.options(seatIndex).firstOrNull { it.id == actionId } ?: return false
                    runGameOption(g, seatIndex, opt)
                }

                // Interactive Bidding (Issue #11)
                actionId.startsWith("BID_") && trickBiddingState != null -> {
                    val bid = actionId.removePrefix("BID_").toInt()
                    val next = TrickBiddingSubEngine.submitBid(trickBiddingState!!, seatIndex, bid)
                    if (bid == 0) {
                        logKey("bidNilPlacedFormat", LogArg.Seat(seatIndex))
                    } else {
                        logKey("bidPlacedFormat", LogArg.Seat(seatIndex), bid.toString())
                    }
                    if (next.readyToPlay) {
                        trickState = TrickBiddingSubEngine.toTrickTakingDeal(next)
                        trickBiddingState = null
                        val trumpSuit = trickState?.trumpSuit
                        val trumpLabel = trumpSuit ?: "No-Trump"
                        logKey("biddingCompleteTrumpFormat", LogArg.Suit(trumpSuit ?: "NO_TRUMP"))
                        emitPopup("Bidding Complete", "Trump suit is $trumpLabel. ${seatName(trickState!!.activeSeatIndex)} leads.")
                    } else {
                        trickBiddingState = next
                    }
                }
                actionId.startsWith("TRUMP_") && trickBiddingState != null -> {
                    val suit = actionId.removePrefix("TRUMP_")
                    val next = TrickBiddingSubEngine.chooseTrump(trickBiddingState!!, seatIndex, suit)
                    trickState = TrickBiddingSubEngine.toTrickTakingDeal(next)
                    trickBiddingState = null
                    val trumpSuit = trickState?.trumpSuit
                    val trumpLabel = trumpSuit ?: "No-Trump"
                    logKey("calledTrumpFormat", LogArg.Seat(seatIndex), LogArg.Suit(trumpSuit ?: "NO_TRUMP"))
                    emitPopup("Trump Called: $trumpLabel", "${seatName(seatIndex)} named $trumpLabel as trump.")
                }

                // Interactive Compendium Contract Selection & Doubling (Issue #11)
                actionId.startsWith("CONTRACT_") && !ruleset.boolRule("dealerChoosesContract", true) -> return false
                actionId.startsWith("CONTRACT_") && compendiumState != null && compendiumState!!.activeContract == null -> {
                    val contractId = actionId.removePrefix("CONTRACT_")
                    startCompendiumContract(seatIndex, contractId)
                    compendiumState?.activeContract?.let { chosen ->
                        val name = resolveCompendiumContract(chosen.id, chosen.label, CodedText.LOCALE)
                        emitPopup("Contract: $name", "${seatName(seatIndex)} selected $name.")
                    }
                }
                actionId == "DOUBLE_DEALER" && compendiumState != null && compendiumState!!.activeContract != null -> {
                    compendiumState = CompendiumEngine.applyDouble(compendiumState!!, seatIndex, compendiumState!!.activeDealerSeat)
                    logKey("doubledDealerFormat", LogArg.Seat(seatIndex), LogArg.Seat(compendiumState!!.activeDealerSeat))
                    emitPopup("Doubled!", "${seatName(seatIndex)} doubled ${seatName(compendiumState!!.activeDealerSeat)}.")
                }

                // Poker & Vying
                actionId == "CHECK" -> pokerState = PokerVyingEngine.applyAction(pokerState!!, seatIndex, PokerAction.Check).also { logKey("checksFormat", LogArg.Seat(seatIndex)) }
                actionId == "CALL" -> pokerState = PokerVyingEngine.applyAction(pokerState!!, seatIndex, PokerAction.Call).also { logKey("callsFormat", LogArg.Seat(seatIndex)) }
                actionId == "RAISE" || actionId.startsWith("RAISE_TO:") -> {
                    val st = pokerState!!
                    val mySeat = st.seats.getValue(seatIndex)
                    val toCall = (st.currentBet - mySeat.committedThisStreet).coerceAtLeast(0L)
                    if (st.raisesThisStreet >= PokerVyingEngine.maxRaisesPerStreet(ruleset)) {
                        val fallback = if (toCall == 0L) PokerAction.Check else PokerAction.Call
                        pokerState = PokerVyingEngine.applyAction(st, seatIndex, fallback)
                        logKey(if (toCall == 0L) "checksCappedFormat" else "callsCappedFormat", LogArg.Seat(seatIndex))
                    } else {
                        val requestedTo = if (actionId.startsWith("RAISE_TO:")) {
                            actionId.removePrefix("RAISE_TO:").toLongOrNull()
                        } else null
                        val paidAmount = if (requestedTo != null) {
                            (requestedTo - mySeat.committedThisStreet).coerceAtLeast(toCall + st.minRaise)
                        } else {
                            toCall + st.minRaise
                        }
                        val next = PokerVyingEngine.applyAction(st, seatIndex, PokerAction.BetOrRaise(paidAmount))
                        pokerState = next
                        val newTotalBet = next.seats[seatIndex]?.committedThisStreet ?: (mySeat.committedThisStreet + paidAmount)
                        logKey("raisesToFormat", LogArg.Seat(seatIndex), newTotalBet)
                    }
                }
                actionId == "FOLD" -> pokerState = PokerVyingEngine.applyAction(pokerState!!, seatIndex, PokerAction.Fold).also { logKey("foldsFormat", LogArg.Seat(seatIndex)) }
                actionId == "STAND_PAT" && pokerState?.inDrawPhase == true -> {
                    pokerState = PokerVyingEngine.applyDrawDiscard(pokerState!!, seatIndex, emptySet())
                    logKey("standsPatFormat", LogArg.Seat(seatIndex))
                }

                // Blackjack (Hit / Stand / Double Down / Split / Surrender)
                actionId == "BJ_HIT" && blackjackState != null -> {
                    blackjackState = BlackjackTableSubEngine.hit(blackjackState!!, seatIndex)
                    logKey("hitsFormat", LogArg.Seat(seatIndex))
                }
                actionId == "BJ_STAND" && blackjackState != null -> {
                    blackjackState = BlackjackTableSubEngine.stand(blackjackState!!, seatIndex)
                    logKey("standsFormat", LogArg.Seat(seatIndex))
                }
                actionId == "BJ_DOUBLE" && blackjackState != null -> {
                    blackjackState = BlackjackTableSubEngine.doubleDown(blackjackState!!, seatIndex)
                    logKey("doublesDownFormat", LogArg.Seat(seatIndex))
                }
                actionId == "BJ_SPLIT" && blackjackState != null -> {
                    blackjackState = BlackjackTableSubEngine.split(blackjackState!!, seatIndex)
                    logKey("splitsPairFormat", LogArg.Seat(seatIndex))
                }
                actionId == "BJ_SURRENDER" && blackjackState != null -> {
                    blackjackState = BlackjackTableSubEngine.surrender(blackjackState!!, seatIndex)
                    logKey("surrendersFormat", LogArg.Seat(seatIndex))
                }

                // Truco (Envido / Truco / Retruco / Vale Cuatro / Quiero / No Quiero)
                actionId == "TRUCO_ENVIDO" && trucoState != null -> {
                    val next = TrucoTableSubEngine.callEnvido(trucoState!!, seatIndex)
                    trucoState = next
                    next.lastEvent?.let { eventLog += LogEntry.Truco(seatIndex, it) }
                    emitPopup("Envido!", next.lastNote)
                }
                actionId == "TRUCO_RAISE" && trucoState != null -> {
                    val next = TrucoTableSubEngine.callTrucoRaise(trucoState!!, seatIndex)
                    trucoState = next
                    next.lastEvent?.let { eventLog += LogEntry.Truco(seatIndex, it) }
                    emitPopup(next.lastNote, "${seatName(seatIndex)} raised the stakes!")
                }
                actionId == "TRUCO_ACCEPT" && trucoState != null -> {
                    val next = TrucoTableSubEngine.respondToTruco(trucoState!!, seatIndex, accept = true)
                    trucoState = next
                    next.lastEvent?.let { eventLog += LogEntry.Truco(seatIndex, it) }
                }
                actionId == "TRUCO_DECLINE" && trucoState != null -> {
                    val next = TrucoTableSubEngine.respondToTruco(trucoState!!, seatIndex, accept = false)
                    trucoState = next
                    next.lastEvent?.let { eventLog += LogEntry.Truco(seatIndex, it) }
                }

                // Crazy Eights / Color Shift / Whot! interactive wild suit/color choice & 7-Swap-Hands & Jump-In
                (actionId.startsWith("WILD_SUIT:") || actionId.startsWith("CHOOSE_SUIT_")) && matchingState != null -> {
                    val st = matchingState!!
                    val (wildCard, chosen) = if (actionId.startsWith("WILD_SUIT:")) {
                        val rest = actionId.removePrefix("WILD_SUIT:")
                        val sep = rest.indexOf(':')
                        if (sep <= 0) return false
                        val cardId = rest.substring(0, sep).toIntOrNull() ?: return false
                        val suit = rest.substring(sep + 1)
                        val found = st.hands[seatIndex]?.firstOrNull { it.id == cardId }
                            ?: pendingWildCard?.takeIf { it.first == seatIndex && it.second.id == cardId }?.second
                            ?: return false
                        found to suit
                    } else {
                        val pending = pendingWildCard ?: return false
                        if (pending.first != seatIndex) return false
                        pending.second to actionId.removePrefix("CHOOSE_SUIT_")
                    }
                    matchingState = SheddingClimbingEngine.playMatchingCard(st, seatIndex, wildCard, chosenWildSuitOrColor = chosen)
                    pendingWildCard = null
                    logKey("playedWildSuitFormat", LogArg.Seat(seatIndex), wildCard.displayName, LogArg.Suit(chosen))
                }
                actionId.startsWith("SWAP_SEAT:") && matchingState != null -> {
                    val st = matchingState!!
                    val rest = actionId.removePrefix("SWAP_SEAT:")
                    val sep = rest.indexOf(':')
                    if (sep <= 0) return false
                    val cardId = rest.substring(0, sep).toIntOrNull() ?: return false
                    val targetSeat = rest.substring(sep + 1).toIntOrNull() ?: return false
                    val sevenCard = st.hands[seatIndex]?.firstOrNull { it.id == cardId }
                        ?: pendingSevenSwap?.takeIf { it.first == seatIndex && it.second.id == cardId }?.second
                        ?: return false
                    matchingState = SheddingClimbingEngine.playMatchingCard(
                        st, seatIndex, sevenCard, swapTargetSeat = targetSeat
                    )
                    pendingSevenSwap = null
                    logKey("shedAndSwappedFormat", LogArg.Seat(seatIndex), sevenCard.displayName, LogArg.Seat(targetSeat))
                    emitPopup("7-Swap Hands!", "${seatName(seatIndex)} swapped hands with ${seatName(targetSeat)}.")
                }
                actionId == "JUMP_IN" && matchingState != null -> {
                    val st = matchingState!!
                    val jumpCard = st.hands[seatIndex].orEmpty().firstOrNull {
                        SheddingClimbingEngine.canJumpIn(st, it)
                    } ?: return false
                    matchingState = SheddingClimbingEngine.playMatchingCard(st, seatIndex, jumpCard, isJumpIn = true)
                    logKey("jumpedInFormat", LogArg.Seat(seatIndex), jumpCard.displayName)
                    emitPopup("Jump-In!", "${seatName(seatIndex)} jumped in out of turn with ${jumpCard.displayName}.")
                }

                // Durak Bout Completion & Take Cards
                actionId == "DURAK_END_BOUT" && durakState != null -> {
                    val st = durakState!!
                    require(!st.defendingPhase && st.tableBouts.isNotEmpty() && seatIndex == st.attackerSeat) {
                        "Cannot end bout right now"
                    }
                    durakState = SheddingClimbingEngine.finishDurakBout(st, defenderTook = false)
                    logKey("defendedBoutFormat", LogArg.Seat(st.defenderSeat))
                }
                actionId == "DURAK_TAKE" && durakState != null -> {
                    val st = durakState!!
                    require(st.defendingPhase && seatIndex == st.defenderSeat) {
                        "Only defending player may take cards"
                    }
                    durakState = SheddingClimbingEngine.finishDurakBout(st, defenderTook = true)
                    logKey("pickedUpTableFormat", LogArg.Seat(seatIndex))
                }

                // Golf / Cambio Discard-Take, Stock-Discard & Snap Discard
                actionId == "GOLF_TAKE_DISCARD" && golfState != null -> {
                    val st = golfState!!
                    require(st.discardPile.isNotEmpty()) { "Discard pile is empty" }
                    val grid = st.grids.getValue(seatIndex)
                    val rev = st.revealedSlots.getValue(seatIndex)
                    val targetSlot = grid.indices.filter { it in rev }.maxByOrNull {
                        MemoryGridEngine.golfCardPoints(grid[it], ruleset)
                    } ?: grid.indices.firstOrNull { it !in rev } ?: 0
                    golfState = MemoryGridEngine.swapGridSlot(st, seatIndex, targetSlot, takeDiscard = true)
                    logKey("tookDiscardIntoSlotFormat", LogArg.Seat(seatIndex), targetSlot + 1)
                }
                actionId == "GOLF_DISCARD_STOCK" && golfState != null -> {
                    if (golfState!!.stock.isEmpty()) return false
                    golfState = MemoryGridEngine.drawStockAndDiscard(golfState!!, seatIndex)
                    logKey("drewDiscardedStockFormat", LogArg.Seat(seatIndex))
                }
                actionId == "SNAP_DISCARD" && golfState != null -> {
                    val st = golfState!!
                    val top = st.discardPile.lastOrNull() ?: return false
                    val grid = st.grids.getValue(seatIndex)
                    val rev = st.revealedSlots.getValue(seatIndex)
                    val matchSlot = grid.indices.firstOrNull { it in rev && grid[it].rank == top.rank } ?: return false
                    golfState = MemoryGridEngine.applySnapDiscard(st, seatIndex, matchSlot)
                    logKey("snappedDiscardFormat", LogArg.Seat(seatIndex), top.displayName)
                    emitPopup("Snap Discard!", "${seatName(seatIndex)} discarded a matching card.")
                }

                // Rummy Lay-Off onto existing table meld
                actionId == "LAY_OFF" && rummyState != null -> {
                    val st = rummyState!!
                    val target = RummyMeldingEngine.findLayOffTargets(st, seatIndex).firstOrNull() ?: return false
                    rummyState = RummyMeldingEngine.layOffCard(st, seatIndex, target.first, target.second)
                    logKey("laidOffCardFormat", LogArg.Seat(seatIndex), target.first.displayName)
                }

                // Draw / Discard / Knock
                actionId == "DRAW" -> when {
                    matchingState != null -> matchingState = SheddingClimbingEngine.drawOrAcceptPenalty(matchingState!!, seatIndex).also { logKey("drawsCardFormat", LogArg.Seat(seatIndex)) }
                    rummyState != null -> rummyState = RummyMeldingEngine.drawFromStock(rummyState!!, seatIndex).also { logKey("drawsStockFormat", LogArg.Seat(seatIndex)) }
                    thirtyOneState != null -> thirtyOneState = ThirtyOneSubEngine.drawCard(thirtyOneState!!, seatIndex, fromDiscard = false).also { logKey("drawsStockFormat", LogArg.Seat(seatIndex)) }
                    else -> return false
                }
                actionId == "DRAW_DISCARD" -> when {
                    rummyState != null -> rummyState = RummyMeldingEngine.drawFromDiscard(rummyState!!, seatIndex).also { logKey("takesDiscardFormat", LogArg.Seat(seatIndex)) }
                    thirtyOneState != null -> thirtyOneState = ThirtyOneSubEngine.drawCard(thirtyOneState!!, seatIndex, fromDiscard = true).also { logKey("takesDiscardFormat", LogArg.Seat(seatIndex)) }
                    else -> return false
                }
                actionId == "KNOCK" -> when {
                    rummyState != null -> {
                        rummyState = RummyMeldingEngine.knockDeal(rummyState!!, seatIndex)
                        logKey("knocksFormat", LogArg.Seat(seatIndex))
                        emitPopup("${seatName(seatIndex)} Knocked!", "Showdown & deadwood scoring triggered.")
                    }
                    thirtyOneState != null -> {
                        thirtyOneState = ThirtyOneSubEngine.knock(thirtyOneState!!, seatIndex)
                        logKey("knocksFinalLapFormat", LogArg.Seat(seatIndex))
                        emitPopup("${seatName(seatIndex)} Knocked!", "Everyone else gets one final turn.")
                    }
                    else -> return false
                }

                // Pass / Go / Keep / Swap
                actionId == "PASS" -> when {
                    climbingState != null -> climbingState = SheddingClimbingEngine.passClimbingTurn(climbingState!!, seatIndex).also { logKey("passesFormat", LogArg.Seat(seatIndex)) }
                    sevensState != null -> sevensState = SevensSubEngine.passTurn(sevensState!!, seatIndex).also { logKey("passesBlockedFormat", LogArg.Seat(seatIndex)) }
                    cribbageState != null -> {
                        val before = cribbageState!!
                        val after = CribbageSubEngine.sayGo(before, seatIndex)
                        cribbageState = after
                        logKey("saysGoFormat", LogArg.Seat(seatIndex))
                        for ((seat, points) in after.pegScores) logPegged(seat, points - before.pegScores.getValue(seat), Msg("noddyLast"))
                    }
                    else -> return false
                }
                actionId == "KEEP" && cuckooState != null -> {
                    cuckooState = CuckooSubEngine.applyDecision(cuckooState!!, seatIndex, swap = false)
                    logKey("keepsCardFormat", LogArg.Seat(seatIndex))
                }
                actionId == "SWAP" && cuckooState != null -> {
                    cuckooState = CuckooSubEngine.applyDecision(cuckooState!!, seatIndex, swap = true)
                    logKey("swapsCardFormat", LogArg.Seat(seatIndex))
                }

                // Hanafuda Koi-Koi
                actionId == "KOI_KOI" && fishingState != null -> {
                    fishingState = FishingEngine.decideKoiKoi(fishingState!!, seatIndex, continuePlaying = true)
                    logKey("calledKoiKoiFormat", LogArg.Seat(seatIndex))
                    emitPopup("Koi-Koi!", "${seatName(seatIndex)} pushes for a bigger Yaku.")
                }
                actionId == "STOP_YAKU" && fishingState != null -> {
                    fishingState = FishingEngine.decideKoiKoi(fishingState!!, seatIndex, continuePlaying = false)
                    logKey("stoppedYakuFormat", LogArg.Seat(seatIndex))
                    emitPopup("Yaku Banked!", "${seatName(seatIndex)} ended the round to lock in their score.")
                }

                // Scopa / Fishing multi-capture choice
                actionId.startsWith("FISHING_CAPTURE_PAGE:") && pendingFishingCapture != null -> {
                    val pending = pendingFishingCapture ?: return false
                    if (pending.seatIndex != seatIndex) return false
                    val parts = actionId.removePrefix("FISHING_CAPTURE_PAGE:").split(':')
                    if (parts.size != 2) return false
                    val targetPage = parts[0].toIntOrNull() ?: return false
                    val token = parts[1]
                    if (token.isEmpty() || pending.token != token) return false
                    val totalPages = ((pending.options.size + MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE - 1) /
                        MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE).coerceAtLeast(1)
                    if (targetPage !in 0 until totalPages) return false
                    pendingFishingCapture = pending.copy(page = targetPage)
                    return true
                }
                (actionId == "FISHING_CAPTURE_CANCEL" || actionId.startsWith("FISHING_CAPTURE_CANCEL:")) && pendingFishingCapture != null -> {
                    val pending = pendingFishingCapture ?: return false
                    if (pending.seatIndex != seatIndex) return false
                    if (actionId.startsWith("FISHING_CAPTURE_CANCEL:")) {
                        val token = actionId.removePrefix("FISHING_CAPTURE_CANCEL:")
                        if (token.isEmpty() || pending.token != token) return false
                    }
                    pendingFishingCapture = null
                    return true
                }
                actionId.startsWith("FISHING_CAPTURE:") && fishingState != null -> {
                    val st = fishingState!!
                    if (st.isDealComplete || st.activeSeatIndex != seatIndex || st.awaitingKoiKoiDecisionForSeat != null) return false
                    val parts = actionId.removePrefix("FISHING_CAPTURE:").split(':')
                    if (parts.size != 2 && parts.size != 3) return false
                    val cardId = parts[0].toIntOrNull() ?: return false
                    val tableIds = parts[1].split(',').mapNotNull { it.toIntOrNull() }.distinct()
                    if (tableIds.isEmpty()) return false
                    val token = if (parts.size == 3) parts[2].takeIf { it.isNotEmpty() } ?: return false else null
                    val pending = pendingFishingCapture
                    if (!isReplaying) {
                        if (pending == null || pending.seatIndex != seatIndex || pending.handCard.id != cardId) return false
                        if (token != null && pending.token != token) return false
                    } else if (pending != null && pending.seatIndex != seatIndex) {
                        return false
                    }
                    val handCard = st.hands[seatIndex]?.firstOrNull { it.id == cardId }
                        ?: pending?.takeIf { it.seatIndex == seatIndex && it.handCard.id == cardId }?.handCard
                        ?: return false
                    val legalOptions = FishingEngine.legalCaptureOptions(st, seatIndex, handCard)
                    val chosenOption = legalOptions.firstOrNull { opt ->
                        opt.size == tableIds.size && opt.map { it.id }.toSet() == tableIds.toSet()
                    } ?: return false
                    applyFishingPlay(st, seatIndex, handCard, chosenOption)
                    pendingFishingCapture = null
                }

                // 99 interactive value choice (10: ±10, Ace: +1/+11)
                (actionId == "NN_VALUE_CANCEL" || actionId.startsWith("NN_VALUE_CANCEL:")) && pendingNinetyNineChoice != null -> {
                    val pending = pendingNinetyNineChoice ?: return false
                    if (pending.seatIndex != seatIndex) return false
                    if (actionId.startsWith("NN_VALUE_CANCEL:")) {
                        val token = actionId.removePrefix("NN_VALUE_CANCEL:")
                        if (token.isEmpty() || pending.token != token) return false
                    }
                    pendingNinetyNineChoice = null
                    return true
                }
                actionId.startsWith("NN_VALUE:") && ninetyNineState != null -> {
                    val st = ninetyNineState!!
                    if (st.winnerSeat != null || st.activeSeatIndex != seatIndex) return false
                    val parts = actionId.removePrefix("NN_VALUE:").split(':')
                    if (parts.size != 2 && parts.size != 3) return false
                    val cardId = parts[0].toIntOrNull() ?: return false
                    val mode = parts[1]
                    val chooseHigh = when (mode) {
                        "HIGH" -> true
                        "LOW" -> false
                        else -> return false
                    }
                    val token = if (parts.size == 3) parts[2].takeIf { it.isNotEmpty() } ?: return false else null
                    val pending = pendingNinetyNineChoice
                    if (!isReplaying) {
                        if (pending == null || pending.seatIndex != seatIndex || pending.card.id != cardId) return false
                        if (token != null && pending.token != token) return false
                    } else if (pending != null && pending.seatIndex != seatIndex) {
                        return false
                    }
                    val card = st.hands[seatIndex]?.firstOrNull { it.id == cardId }
                        ?: pending?.takeIf { it.seatIndex == seatIndex && it.card.id == cardId }?.card
                        ?: return false
                    if (!LayoutAddingEngine.hasNinetyNineValueChoice(card)) return false
                    val next = LayoutAddingEngine.playNinetyNineCard(st, seatIndex, card, chooseHighOption = chooseHigh)
                    ninetyNineState = next
                    pendingNinetyNineChoice = null
                    logPlay("playedNinetyNineFormat", seatIndex, card, next.runningTotal)
                }

                // Real-Time: Ratscrew, Speed, War
                actionId == "FLIP" -> when {
                    ratscrewState != null -> {
                        val before = ratscrewState!!
                        val after = RealTimeReflexEngine.flipCard(before, seatIndex)
                        ratscrewState = after
                        val award = before.pendingChallengeAwardSeat
                        val pile = if (award == null) before.centerPile else emptyList()
                        fun held(seat: Int) = before.stacks[seat].orEmpty() + if (seat == award) before.centerPile else emptyList()
                        fun takesPile(seat: Int, count: Int) { eventLog += LogEntry.Game(Msg("takesPile", SeatRef(seat), count)) }
                        if (award != null) takesPile(award, before.centerPile.size)
                        // A pile won with a face card leaves the table at once, and the card just turned with it.
                        logPlay("flipsCardFormat", seatIndex, after.centerPile.lastOrNull() ?: held(seatIndex).first())
                        if (after.centerPile.isEmpty()) takesPile(after.stacks.keys.maxBy { after.stacks[it].orEmpty().size - held(it).size }, pile.size + 1)
                    }
                    warState != null -> {
                        warState = WarSubEngine.flipNext(warState!!, seatIndex)
                        val evt = warState!!.lastEvent
                        if (evt != null) {
                            eventLog += LogEntry.War(seatIndex, evt)
                        } else {
                            logKey("flipsCardFormat", LogArg.Seat(seatIndex), "")
                        }
                    }
                    speedState != null -> {
                        speedState = SpeedSubEngine.flipCenterPiles(speedState!!)
                        logKey("freshSpeedPiles")
                    }
                    else -> return false
                }
                actionId == "SLAP" && ratscrewState != null -> {
                    val (next, valid) = RealTimeReflexEngine.applySlap(ratscrewState!!, seatIndex)
                    ratscrewState = next
                    logKey(if (valid) "slappedWonPileFormat" else "falseSlapFormat", LogArg.Seat(seatIndex))
                    emitPopup(
                        title = codedEvent(if (valid) "pileWonTitle" else "falseSlapTitle"),
                        detail = codedLog(if (valid) "slappedWonPileFormat" else "falseSlapFormat", codedSeat(seatIndex))
                    )
                }
                actionId == "CHALLENGE" && cheatState != null -> {
                    val claim = cheatState!!.lastClaim
                    val (next, outcome) = BluffingSocialEngine.challengeLastClaim(cheatState!!, seatIndex)
                    cheatState = next
                    // The doubt turns the claimed cards face up for everyone.
                    if (claim != null) {
                        val doubt = Msg("doubtsPlay", SeatRef(seatIndex), SeatRef(claim.claimantSeat), claim.actualCards)
                        eventLog += LogEntry.Game(doubt)
                        lastPlay = gameText(CodedText.LOCALE).render(doubt) to claim.actualCards
                    }
                    val line = if (outcome.wasBluff) "bluffCaughtFormat" else "claimTruthfulFormat"
                    logKey(line, LogArg.Seat(outcome.penalizedSeat), outcome.cardsPickedUp)
                    emitPopup(
                        title = codedEvent(if (outcome.wasBluff) "bluffCaughtTitle" else "claimTruthfulTitle"),
                        detail = codedLog(line, codedSeat(outcome.penalizedSeat), outcome.cardsPickedUp)
                    )
                }
                actionId.startsWith("GF_RANK:") && goFishState != null -> {
                    val rank = actionId.removePrefix("GF_RANK:").toIntOrNull() ?: return false
                    goFishState = GoFishSubEngine.chooseRank(goFishState!!, seatIndex, rank, ::seatName)
                    if (goFishState!!.pendingRank == null) {
                        goFishState!!.lastEvent?.let { eventLog += LogEntry.GoFish(it) }
                    }
                }
                actionId.startsWith("GF_ASK:") && goFishState != null -> {
                    val parts = actionId.removePrefix("GF_ASK:").split(':')
                    val target = parts.getOrNull(0)?.toIntOrNull() ?: return false
                    val rank = parts.getOrNull(1)?.toIntOrNull() ?: return false
                    goFishState = GoFishSubEngine.ask(goFishState!!, seatIndex, target, rank, ::seatName)
                    goFishState!!.lastEvent?.let { eventLog += LogEntry.GoFish(it) }
                }
                actionId == "GF_CANCEL" && goFishState != null -> {
                    goFishState = GoFishSubEngine.cancelRank(goFishState!!, seatIndex)
                }
                actionId == "GF_FISH" && goFishState != null -> {
                    goFishState = GoFishSubEngine.fishWithoutAsking(goFishState!!, seatIndex, ::seatName)
                    goFishState!!.lastEvent?.let { eventLog += LogEntry.GoFish(it) }
                }
                actionId == "ACCEPT_WIN" && cheatState != null -> {
                    val next = BluffingSocialEngine.acceptPendingWin(cheatState!!, seatIndex)
                    cheatState = next
                    logKey("finalClaimStoodFormat", LogArg.Seat(next.winnerSeat ?: 0))
                }
                else -> return false
            }
            if (!isReplaying && !isNextDealAction) {
                val recordedActionId = when {
                    actionId.startsWith("FISHING_CAPTURE:") -> {
                        val parts = actionId.removePrefix("FISHING_CAPTURE:").split(':')
                        if (parts.size >= 2) "FISHING_CAPTURE:${parts[0]}:${parts[1]}" else actionId
                    }
                    actionId.startsWith("NN_VALUE:") -> {
                        val parts = actionId.removePrefix("NN_VALUE:").split(':')
                        if (parts.size >= 2) "NN_VALUE:${parts[0]}:${parts[1]}" else actionId
                    }
                    else -> actionId
                }
                dealActionHistory += "ACT:$seatIndex:$recordedActionId"
            }
            finalizeDealIfComplete()
            updatePrivacyHandoffIfNeeded()
            true
        }.getOrDefault(false)
    }

    /**
     * Executes one legal turn for the active Seat if it is controlled by an AI Player or temporarily bot-held.
     * Returns true if an automated action was executed.
     */
    @Synchronized
    fun stepAiTurnIfNeeded(): Boolean {
        // A Guest's table never plays: the Hub runs every Bot.
        if (mirror != null || isDealComplete()) return false
        val seatIdx = activeSeatIndex()
        val seat = seats.firstOrNull { it.seatIndex == seatIdx } ?: return false
        if (!seat.isAi && seatIdx !in botHeldSeats) return false
        return executeAutomatedTurn(seatIdx, seat, preferSafeTimeout = false)
    }

    /**
     * Auto-plays a single legal move when a human player's turn timer expires (Issue #54).
     * Prefers safe passive actions (Check/Fold in Poker, Stand in Blackjack) without converting the seat to AI.
     */
    @Synchronized
    fun autoPlayForTimeout(seatIndex: Int): Boolean {
        if (mirror != null || isDealComplete()) return false
        if (activeSeatIndex() != seatIndex) return false
        val seat = seats.firstOrNull { it.seatIndex == seatIndex } ?: return false
        logKey("timeoutAutoPlayFormat", LogArg.Seat(seatIndex))
        return executeAutomatedTurn(seatIndex, seat, preferSafeTimeout = true)
    }

    private fun executeAutomatedTurn(seatIdx: Int, seat: Seat, preferSafeTimeout: Boolean): Boolean {
        val prevAuto = isExecutingAutomatedTurn
        isExecutingAutomatedTurn = true
        if (pendingFishingCapture?.seatIndex == seatIdx) pendingFishingCapture = null
        if (pendingNinetyNineChoice?.seatIndex == seatIdx) pendingNinetyNineChoice = null
        return try {
            executeAutomatedTurnBody(seatIdx, seat, preferSafeTimeout)
        } finally {
            isExecutingAutomatedTurn = prevAuto
        }
    }

    private fun executeAutomatedTurnBody(seatIdx: Int, seat: Seat, preferSafeTimeout: Boolean): Boolean {
        game?.let { g ->
            gamePicks.remove(seatIdx)
            val opt = if (preferSafeTimeout) g.timeoutChoice(seatIdx, dealRng) else g.aiMove(seatIdx, seat.aiDifficultyTier, dealRng)
            return playGameOption(g, seatIdx, opt)
        }
        // On the older engines a turn played without thinking is one played as the weakest AI would.
        val slips = AiSkill.slips(seat.aiDifficultyTier, dealRng)
        val tier = if (slips) AiSkill.LOWEST else seat.aiDifficultyTier

        when {
            trickBiddingState != null -> {
                val st = trickBiddingState!!
                if (!st.allBidsPlaced) {
                    val bid = TrickBiddingSubEngine.chooseAiBid(st, seatIdx, tier, dealRng)
                    triggerAction(seatIdx, "BID_$bid")
                } else if (st.needsTrumpCall) {
                    val trump = TrickBiddingSubEngine.chooseAiTrump(st, seatIdx)
                    triggerAction(seatIdx, "TRUMP_$trump")
                }
            }
            heartsPassState != null -> {
                val st = heartsPassState!!
                val chosen = HeartsPassSubEngine.chooseAiPassCards(st.hands.getValue(seatIdx))
                playSelectedCards(seatIdx, chosen)
            }
            compendiumState != null && compendiumState!!.activeContract == null -> {
                val avail = compendiumState!!.availableContractsPerDealer[seatIdx].orEmpty()
                if (avail.isNotEmpty()) {
                    triggerAction(seatIdx, "CONTRACT_${avail.first().id}")
                }
            }
            blackjackState != null -> {
                val act = if (preferSafeTimeout) "BJ_STAND" else BlackjackTableSubEngine.chooseAiAction(blackjackState!!, seatIdx)
                triggerAction(seatIdx, act)
            }
            trucoState != null -> {
                val st = trucoState!!
                if (st.hasPendingCall) {
                    val bestPow = st.hands[seatIdx].orEmpty().maxOfOrNull { TrucoTableSubEngine.trucoRankPower(it) } ?: 1
                    triggerAction(seatIdx, if (!preferSafeTimeout && (bestPow >= 8 || dealRng.nextFloat() < 0.55f)) "TRUCO_ACCEPT" else "TRUCO_DECLINE")
                } else {
                    val card = TrucoTableSubEngine.chooseAiCard(st, seatIdx)
                    playSelectedCards(seatIdx, listOf(card))
                }
            }
            trickState != null -> {
                val card = TrickTakingAiPlayer(tier, dealRng).chooseCard(trickState!!, seatIdx)
                playSelectedCards(seatIdx, listOf(card))
            }
            pokerState != null -> {
                val st = pokerState!!
                if (st.inDrawPhase) {
                    if (preferSafeTimeout) {
                        triggerAction(seatIdx, "STAND_PAT")
                    } else {
                        val discards = PokerVyingAiPlayer(tier, dealRng).chooseDrawDiscards(st, seatIdx)
                        if (discards.isEmpty()) triggerAction(seatIdx, "STAND_PAT")
                        else playSelectedCards(seatIdx, discards)
                    }
                } else if (preferSafeTimeout) {
                    val ps = st.seats[seatIdx]
                    val toCall = if (ps != null) (st.currentBet - ps.committedThisStreet).coerceAtLeast(0L) else 0L
                    val safeAct = if (toCall == 0L) "CHECK" else "FOLD"
                    if (!triggerAction(seatIdx, safeAct)) {
                        triggerAction(seatIdx, "FOLD")
                    }
                } else {
                    val act = PokerVyingAiPlayer(tier, dealRng).chooseAction(st, seatIdx)
                    val actionId = when (act) {
                        is PokerAction.Check -> "CHECK"
                        is PokerAction.Call -> "CALL"
                        is PokerAction.BetOrRaise, is PokerAction.AllIn -> "RAISE"
                        is PokerAction.Fold -> "FOLD"
                    }
                    if (!triggerAction(seatIdx, actionId)) {
                        pokerState = PokerVyingEngine.applyAction(st, seatIdx, act)
                        when (act) {
                            is PokerAction.Check -> logKey("checksFormat", LogArg.Seat(seatIdx))
                            is PokerAction.Call -> logKey("callsFormat", LogArg.Seat(seatIdx))
                            is PokerAction.BetOrRaise, is PokerAction.AllIn ->
                                logKey("raisesToFormat", LogArg.Seat(seatIdx), pokerState!!.currentBet)
                            is PokerAction.Fold -> logKey("foldsFormat", LogArg.Seat(seatIdx))
                        }
                        finalizeDealIfComplete()
                    }
                }
            }
            matchingState != null -> {
                val (card, _) = SheddingClimbingAiPlayer(tier, dealRng).chooseMatchingPlay(matchingState!!, seatIdx)
                if (card != null) playSelectedCards(seatIdx, listOf(card)) else triggerAction(seatIdx, "DRAW")
            }
            durakState != null -> {
                val st = durakState!!
                val legal = SheddingClimbingEngine.legalDurakPlays(st, seatIdx)
                if (st.defendingPhase) {
                    val pick = legal.minWithOrNull(
                        compareBy<Card> { if (it.suit == st.trumpSuit) 1 else 0 }.thenBy { it.rank }
                    )
                    if (pick != null) playSelectedCards(seatIdx, listOf(pick)) else triggerAction(seatIdx, "DURAK_TAKE")
                } else {
                    val pick = legal.minWithOrNull(
                        compareBy<Card> { if (it.suit == st.trumpSuit) 1 else 0 }.thenBy { it.rank }
                    )
                    if (pick != null) playSelectedCards(seatIdx, listOf(pick)) else triggerAction(seatIdx, "DURAK_END_BOUT")
                }
            }
            climbingState != null -> {
                val play = SheddingClimbingAiPlayer(tier, dealRng).chooseClimbingPlay(climbingState!!, seatIdx)
                if (play != null) playSelectedCards(seatIdx, play) else triggerAction(seatIdx, "PASS")
            }
            fishingState != null -> {
                val st = fishingState!!
                val ai = FishingAiPlayer(tier, dealRng)
                if (st.awaitingKoiKoiDecisionForSeat == seatIdx) {
                    triggerAction(seatIdx, if (ai.shouldCallKoiKoi(st, seatIdx)) "KOI_KOI" else "STOP_YAKU")
                } else {
                    playSelectedCards(seatIdx, listOf(ai.chooseCard(st, seatIdx)))
                }
            }
            speedState != null -> {
                val st = speedState!!
                val legal = SpeedSubEngine.legalPlays(st, seatIdx)
                if (legal.isNotEmpty()) {
                    playSelectedCards(seatIdx, listOf(legal.first()))
                } else if (!SpeedSubEngine.anySeatHasLegalPlay(st)) {
                    triggerAction(seatIdx, "FLIP")
                } else {
                    val nextWithPlay = (1..st.seatCount).map { (seatIdx + it) % st.seatCount }
                        .firstOrNull { SpeedSubEngine.legalPlays(st, it).isNotEmpty() }
                    if (nextWithPlay != null) speedState = st.copy(activeSeatIndex = nextWithPlay)
                }
            }
            warState != null -> {
                triggerAction(seatIdx, "FLIP")
            }
            ratscrewState != null -> {
                val st = ratscrewState!!
                val slappable = RealTimeReflexEngine.isSlappable(st.centerPile, ruleset)
                val seatEmpty = st.stacks[seatIdx].orEmpty().isEmpty() && st.pendingChallengeAwardSeat == null
                if (slappable && (seatEmpty || dealRng.nextInt(10) < tier)) {
                    triggerAction(seatIdx, "SLAP")
                } else {
                    triggerAction(seatIdx, "FLIP")
                }
            }
            rummyState != null -> {
                val st = rummyState!!
                val ai = RummyAiPlayer(tier)
                val currentHand = st.hands.getValue(seatIdx)
                val threshold = RummyMeldingEngine.knockLimit(st)
                val seatMelds = st.tableMelds.filter { it.first == seatIdx }.map { it.second }
                val canKnock = if (ruleset.boolRule("requirePureSequence", false)) {
                    RummyMeldingEngine.findValidIndianRummyDeclaration(currentHand, ruleset, seatMelds, maxDeadwood = threshold) != null
                } else {
                    RummyMeldingEngine.estimateDeadwood(currentHand, ruleset) <= threshold
                }
                if (!st.hasDrawnThisTurn && canKnock) {
                    triggerAction(seatIdx, "KNOCK")
                } else {
                    var drewDiscardId: Int? = null
                    if (!st.hasDrawnThisTurn) {
                        val topDiscard = st.discardPile.lastOrNull()
                        val wantDiscard = topDiscard != null &&
                            st.consecutiveDiscardDraws < 2 &&
                            ai.shouldDrawDiscard(topDiscard, currentHand, ruleset) &&
                            ai.chooseDiscard(currentHand + topDiscard, ruleset).id != topDiscard.id
                        if (wantDiscard) {
                            drewDiscardId = topDiscard.id
                            triggerAction(seatIdx, "DRAW_DISCARD")
                        } else {
                            triggerAction(seatIdx, "DRAW")
                        }
                    }
                    // In non-Gin Rummy presets, AI lays down valid sets/runs and layoffs before discarding
                    if (RummyMeldingEngine.supportsTableMelds(ruleset)) {
                        var meldCur = rummyState!!
                        // Opening minimums (Scala 40): try laying every meld in hand at once first.
                        if (ruleset.intRule("openingMeldPoints", 0) > 0 && meldCur.tableMelds.none { it.first == seatIdx }) {
                            val handNow = meldCur.hands.getValue(seatIdx)
                            val opening = RummyMeldingEngine.extractOptimalMelds(handNow, ruleset).first.flatMap { it.cards }
                            if (opening.size >= 3 && handNow.size > opening.size) {
                                playSelectedCards(seatIdx, opening)
                                meldCur = rummyState!!
                            }
                        }
                        while (!meldCur.isDealComplete) {
                            val meld = RummyMeldingEngine.findFirstMeldInHand(meldCur.hands.getValue(seatIdx), ruleset)
                            if (meld != null && meldCur.hands.getValue(seatIdx).size > meld.size) {
                                playSelectedCards(seatIdx, meld)
                                if (rummyState === meldCur) break // meld refused: stop instead of retrying forever
                                meldCur = rummyState!!
                            } else break
                        }
                        if (!meldCur.isDealComplete && RummyMeldingEngine.findLayOffTargets(meldCur, seatIdx).isNotEmpty()) {
                            triggerAction(seatIdx, "LAY_OFF")
                        }
                    }
                    val cur = rummyState!!
                    if (!cur.isDealComplete) {
                        val handNow = cur.hands.getValue(seatIdx)
                        val candidates = if (drewDiscardId != null && handNow.size > 1) {
                            handNow.filter { it.id != drewDiscardId }
                        } else handNow
                        val discard = ai.chooseDiscard(candidates, ruleset, cur.discardPile)
                        playSelectedCards(seatIdx, listOf(discard))
                    }
                }
            }
            goFishState != null -> {
                val st = goFishState!!
                if (GoFishSubEngine.askableSeats(st, seatIdx).isEmpty()) {
                    triggerAction(seatIdx, "GF_FISH")
                } else {
                    val (rank, target) = GoFishSubEngine.chooseAiAsk(st, seatIdx, tier, dealRng) ?: return false
                    triggerAction(seatIdx, "GF_ASK:$target:$rank")
                }
            }
            cheatState != null -> {
                val st = cheatState!!
                val claim = st.lastClaim?.takeIf { it.claimantSeat != seatIdx }
                val hand = st.hands.getValue(seatIdx)
                val deckCopies = 1 + (st.hands.values.flatten() + st.centerPile).maxOf { it.copyIndex }
                if (st.pendingWinnerSeat != null) {
                    // Doubting the last card costs nothing: believing it ends the Deal just the same.
                    val doubt = if (slips) dealRng.nextFloat() < 0.25f else claim != null
                    triggerAction(seatIdx, if (claim != null && doubt) "CHALLENGE" else "ACCEPT_WIN")
                } else if (claim != null && !slips && BluffingAiPlayer(tier).shouldChallenge(claim.actualCards.size, hand.count { it.rank == claim.declaredRank }, deckCopies)) {
                    triggerAction(seatIdx, "CHALLENGE")
                } else {
                    val matching = hand.filter { it.rank == st.expectedRank }
                    val chosen = when {
                        matching.isEmpty() -> listOf(if (slips) hand.random(dealRng) else hand.maxBy { turnsUntilRank(st, it.rank) })
                        slips -> matching.take(1)
                        else -> matching.take(ruleset.intRule("maxCardsPerClaim", 4))
                    }
                    playSelectedCards(seatIdx, chosen)
                }
            }
            thirtyOneState != null -> {
                val st = thirtyOneState!!
                val curScore = ThirtyOneSubEngine.evaluateHand(st.hands.getValue(seatIdx), ruleset)
                if (!st.hasDrawnThisTurn && st.knockerSeat == null && curScore >= st.targetTotal - 5.0) {
                    triggerAction(seatIdx, "KNOCK")
                } else {
                    if (!st.hasDrawnThisTurn) triggerAction(seatIdx, "DRAW")
                    val afterDraw = thirtyOneState!!
                    if (!afterDraw.dealComplete) {
                        val h = afterDraw.hands.getValue(seatIdx)
                        val candidates = h.filter { it.id != afterDraw.drawnFromDiscardCardId }.ifEmpty { h }
                        val worst = candidates.maxByOrNull { cand -> ThirtyOneSubEngine.evaluateHand(h - cand, ruleset) } ?: candidates.first()
                        playSelectedCards(seatIdx, listOf(worst))
                    }
                }
            }
            cuckooState != null -> {
                val card = cuckooState!!.cards.getValue(seatIdx)
                val threshold = if (tier >= 6) 7 else 6
                val swap = CuckooSubEngine.cuckooRankValue(card) < threshold
                triggerAction(seatIdx, if (swap) "SWAP" else "KEEP")
            }
            golfState != null -> {
                val st = golfState!!
                if (st.stock.isEmpty() && st.discardPile.isNotEmpty()) {
                    triggerAction(seatIdx, "GOLF_TAKE_DISCARD")
                } else {
                    val hiddenSlot = st.grids.getValue(seatIdx).indices.firstOrNull { it !in st.revealedSlots.getValue(seatIdx) } ?: 0
                    val card = st.grids.getValue(seatIdx)[hiddenSlot]
                    playSelectedCards(seatIdx, listOf(card))
                }
            }
            sevensState != null -> {
                val legal = SevensSubEngine.legalPlays(sevensState!!, seatIdx)
                if (legal.isNotEmpty()) playSelectedCards(seatIdx, listOf(legal.first())) else triggerAction(seatIdx, "PASS")
            }
            cribbageState != null -> {
                val st = cribbageState!!
                val card = if (slips) CribbageSubEngine.legalPlays(st, seatIdx).randomOrNull(dealRng) else CribbageSubEngine.chooseAiCard(st, seatIdx)
                if (card != null) playSelectedCards(seatIdx, listOf(card)) else triggerAction(seatIdx, "PASS")
            }
            ninetyNineState != null -> {
                val st = ninetyNineState!!
                val card = LayoutAddingAiPlayer(tier).chooseNinetyNineCard(st.hands.getValue(seatIdx), st.runningTotal, ruleset)
                playSelectedCards(seatIdx, listOf(card))
            }
        }
        updatePrivacyHandoffIfNeeded()
        return true
    }

    /** How long until [rank] is the one to claim again, so how safely a card of it can be spent on a bluff. */
    private fun turnsUntilRank(st: CheatDealState, rank: Int): Int =
        (st.validRanks.indexOf(rank) - st.validRanks.indexOf(st.expectedRank)).mod(st.validRanks.size.coerceAtLeast(1))

    /** Records [opt] the way a Player would perform it, so replays reach the same state. */
    private fun playGameOption(g: TableGame, seat: Int, opt: Opt): Boolean {
        val listed = g.options(seat)
        val sameId = listed.count { it.id == opt.id }
        val ok = if (sameId == 1) triggerAction(seat, opt.id) else {
            playSelectedCards(seat, opt.cards) && (seat !in gamePicks || triggerAction(seat, actionIdOf(gameOptions(g, seat), opt))) ||
                sameId > 1 && triggerAction(seat, actionIdOf(listed, opt))
        }
        updatePrivacyHandoffIfNeeded()
        return ok
    }

    /**
     * One line of advice for the Player at [seatIndex]: the move to make now, or what they are waiting for. It says
     * nothing about a hand this screen doesn't show, and only builds on cards that Player may see.
     */
    @Synchronized
    fun coachHint(seatIndex: Int, localeTag: String = this.localeTag): String {
        fun coach(key: String, vararg args: Any) = GameplayLocalization.format("coach", key, localeTag, *args)
        if (isDealComplete()) return coach("dealOver")
        suggestedMove(seatIndex, localeTag)?.let { return coach("suggests", it) }
        val active = activeSeatIndex()
        return if (mirror != null || active == seatIndex) coach("nothingNow") else coach("waiting", seatName(active, localeTag))
    }

    /** The move a hint names for [seatIndex], in words; null while that Player has none to make on this screen. */
    @Synchronized
    fun suggestedMove(seatIndex: Int, loc: String = localeTag): String? {
        if (mirror != null || isDealComplete() || awaitingHandoffSeat != null || !isScreenSeat(seatIndex) || seatIndex in botHeldSeats) return null
        val text = gameText(loc)
        fun play(cards: List<Card>, label: String = if (cards.size == 1) "playCard" else "playCards") =
            text.render(if (cards.size == 1) Msg(label, cards[0]) else Msg(label, cards))
        val myTurn = activeSeatIndex() == seatIndex
        return when {
            game != null -> {
                val g = game!!
                if (!g.mayAct(seatIndex)) return null
                val picking = seatIndex in gamePicks
                val best = g.advise(seatIndex)
                val open = gameOptions(g, seatIndex)
                val move = if (!picking || open.any { it.id == best.id }) best else open.maxByOrNull { g.value(seatIndex, it, Random(1)) } ?: return null
                text.suggestion(move, g.handView(seatIndex))
            }
            speedState != null -> {
                val st = speedState!!
                SpeedSubEngine.legalPlays(st, seatIndex).firstOrNull()?.let { play(listOf(it)) }
                    ?: GameplayLocalization.action("flipCenterPiles", loc).takeIf { !SpeedSubEngine.anySeatHasLegalPlay(st) }
            }
            ratscrewState != null -> when {
                RealTimeReflexEngine.isSlappable(ratscrewState!!.centerPile, ruleset) -> GameplayLocalization.action("slap", loc)
                myTurn -> GameplayLocalization.action("flipCard", loc)
                else -> null
            }
            cheatState != null && MoveAdvice.cheatDoubt(cheatState!!, seatIndex) -> GameplayLocalization.action("callBluff", loc)
            !myTurn -> null
            cheatState != null -> if (cheatState!!.pendingWinnerSeat != null) null
                else MoveAdvice.cheatPlay(cheatState!!, seatIndex, ruleset.intRule("maxCardsPerClaim", 4)).takeIf { it.isNotEmpty() }?.let { play(it) }
            pokerState != null -> {
                val st = pokerState!!
                if (st.inDrawPhase) MoveAdvice.pokerDraw(st, seatIndex).let {
                    if (it.isEmpty()) GameplayLocalization.action("standPat", loc) else play(it, if (it.size == 1) "discardCard" else "discardCards")
                } else when (val bet = MoveAdvice.pokerBet(st, seatIndex)) {
                    "CALL" -> GameplayLocalization.action("callFormat", loc, st.currentBet - st.seats.getValue(seatIndex).committedThisStreet)
                    else -> GameplayLocalization.action(bet.lowercase(), loc)
                }
            }
            cribbageState != null -> {
                val st = cribbageState!!
                MoveAdvice.cribbageCard(st, seatIndex)?.let { play(listOf(it), if (st.stage == CribbageStage.CRIB_DISCARD) "discardCard" else "playCard") }
                    ?: GameplayLocalization.action("sayGo", loc)
            }
            goFishState != null -> MoveAdvice.goFishAsk(goFishState!!, seatIndex)?.let { (rank, whom) ->
                text.render(Msg("askFor", SeatRef(whom), GoFishSubEngine.rankLabel(rank)))
            } ?: GameplayLocalization.action("goFish", loc)
            ninetyNineState != null -> {
                val st = ninetyNineState!!
                val pending = pendingNinetyNineChoice?.takeIf { it.seatIndex == seatIndex }
                if (pending == null) play(listOf(LayoutAddingAiPlayer(10).chooseNinetyNineCard(st.hands.getValue(seatIndex), st.runningTotal, ruleset)))
                else (if (pending.card.rank == 10) 10 to -10 else 11 to 1).let { (high, low) ->
                    fun total(up: Boolean) = LayoutAddingEngine.nextNinetyNineTotal(st.runningTotal, pending.card, ruleset, chooseHighOption = up)
                    val up = total(true) <= ruleset.intRule("bustCeiling", 99)
                    val step = if (up) high else low
                    GameplayLocalization.action("ninetyNineOptionFormat", loc, if (step > 0) "+$step" else "$step", total(up))
                }
            }
            else -> null
        }
    }

    @Synchronized
    fun stepAllPendingAiTurns(maxSteps: Int = 32) {
        var count = 0
        while (count++ < maxSteps && stepAiTurnIfNeeded()) {
            // Advance until a human Seat is up or Deal finishes
        }
    }

    @Synchronized
    fun currentPhase(): TablePhase = when {
        mirror != null -> mirror!!.view.phase
        isDealComplete() -> TablePhase.DEAL_COMPLETE
        trickBiddingState != null -> TablePhase.BIDDING
        heartsPassState != null -> TablePhase.PASSING
        game != null -> when (game!!.phase) {
            GamePhase.BIDDING -> TablePhase.BIDDING
            GamePhase.PASSING -> TablePhase.PASSING
            GamePhase.PLAYING -> TablePhase.PLAYING
        }
        compendiumState != null && compendiumState!!.activeContract == null -> TablePhase.CONTRACT_SELECTION
        else -> TablePhase.PLAYING
    }

    private fun displaySuitInBanner(rawSuit: String?, loc: String): String {
        if (rawSuit == null) return GameplayLocalization.suitName("NONE", loc)
        if (loc == CodedText.LOCALE) return CodedText.alternate(GameplayLocalization.suitName(rawSuit), "suits", rawSuit.trim().uppercase())
        return GameplayLocalization.suitName(rawSuit, loc)
    }

    @Synchronized
    fun snapshot(
        defaultViewerSeat: Int = 0,
        localeTag: String = this.localeTag,
        isSpectator: Boolean = false,
        forceViewerSeat: Boolean = false
    ): TableUiSnapshot {
        mirror?.let { m ->
            // Until the Hub answers a move made here, nothing else can be played.
            val view = m.view.inLanguage(localeTag)
            return if (m.pending.isEmpty()) view else view.copy(
                legalCardIds = emptySet(),
                actionButtons = emptyList(),
                canPlayCardsNow = false,
                canUndo = false,
                moveMade = true
            )
        }
        val loc = localeTag
        // Every name below goes through this one, so a view made of codes names Seats, not Players.
        fun seatName(seatIndex: Int): String = seatName(seatIndex, loc)
        val active = activeSeatIndex()
        val viewer = if (!forceViewerSeat && playMode == PlayMode.PASS_AND_PLAY) {
            if (isScreenSeat(active)) active else lastHumanSeatViewed
        } else defaultViewerSeat

        var tableCards = emptyList<Card>()
        var tablePiles = emptyList<TablePile>()
        var hand = emptyList<Card>()
        var legalIds = emptySet<Int>()
        var faceDown = emptySet<Int>()
        var gameVerb = "verbPlay"
        var gameCardPick = CardPick()
        val dealPrefix = GameplayLocalization.banner("dealPrefixFormat", loc, dealNumber)
        // Shown instead of a game's own banner when the hand is hidden: many banners describe the hand.
        val publicBanner = "$dealPrefix • ${GameplayLocalization.banner("turnFormat", loc, seatName(active))}"
        var banner = publicBanner
        val buttons = mutableListOf<TableActionButton>()
        val phase = currentPhase()

        when {
            trickBiddingState != null -> {
                val st = trickBiddingState!!
                hand = st.hands[viewer].orEmpty()
                if (!st.allBidsPlaced) {
                    val bidsSummary = st.bids.entries.joinToString(", ") { "${seatName(it.key)}:${it.value}" }
                    banner = "$dealPrefix • ${GameplayLocalization.banner("biddingFormat", loc, seatName(st.activeBidderSeat))}" +
                        if (bidsSummary.isNotBlank()) " • $bidsSummary" else ""
                    if (active == viewer) {
                        for (b in TrickBiddingSubEngine.legalBids(st, viewer).take(8)) {
                            val label = if (b == 0) GameplayLocalization.action("bidNil", loc)
                            else GameplayLocalization.action("bidFormat", loc, b)
                            buttons += TableActionButton("BID_$b", label, emphasized = b == 3)
                        }
                    }
                } else {
                    banner = "$dealPrefix • ${GameplayLocalization.banner("wonAuctionCallTrumpFormat", loc, seatName(st.highestBidderSeat))}"
                    if (active == viewer) {
                        buttons += TableActionButton("TRUMP_SPADES", "♠ ${GameplayLocalization.suitName("SPADES", loc)}", emphasized = true)
                        buttons += TableActionButton("TRUMP_HEARTS", "♥ ${GameplayLocalization.suitName("HEARTS", loc)}")
                        buttons += TableActionButton("TRUMP_DIAMONDS", "♦ ${GameplayLocalization.suitName("DIAMONDS", loc)}")
                        buttons += TableActionButton("TRUMP_CLUBS", "♣ ${GameplayLocalization.suitName("CLUBS", loc)}")
                        buttons += TableActionButton("TRUMP_NT", GameplayLocalization.suitName("NO_TRUMP", loc))
                    }
                }
            }
            heartsPassState != null -> {
                val st = heartsPassState!!
                hand = st.hands[viewer].orEmpty()
                legalIds = if (active == viewer) hand.map { it.id }.toSet() else emptySet()
                banner = "$dealPrefix • ${GameplayLocalization.banner("selectThreeToPassFormat", loc, st.directionLabel)}"
            }
            compendiumState != null && compendiumState!!.activeContract == null -> {
                val comp = compendiumState!!
                val avail = comp.availableContractsPerDealer[comp.activeDealerSeat].orEmpty()
                banner = "$dealPrefix • ${GameplayLocalization.banner("pickContractFormat", loc, seatName(comp.activeDealerSeat))}"
                if (active == viewer && ruleset.boolRule("dealerChoosesContract", true)) {
                    for (c in avail) {
                        buttons += TableActionButton("CONTRACT_${c.id}", c.label, emphasized = c.isPositiveContract)
                    }
                }
            }
            blackjackState != null -> {
                val st = blackjackState!!
                tableCards = if (st.dealerHoleRevealed) st.dealerCards else st.dealerCards.take(1)
                if (st.bankerSeatIndex == viewer) {
                    hand = st.dealerCards
                    val bankerTotal = BlackjackTableSubEngine.evaluateTotal(st.dealerCards).first
                    banner = "$dealPrefix • ${GameplayLocalization.banner("blackjackStatusFormat", loc, bankerTotal, bankerTotal)}"
                } else {
                    val myHands = st.seatHands[viewer].orEmpty()
                    val curHand = myHands.getOrNull(if (active == viewer) st.activeSubHandIndex else 0) ?: myHands.firstOrNull()
                    hand = curHand?.cards.orEmpty()
                    val myTotal = curHand?.let { BlackjackTableSubEngine.evaluateTotal(it.cards).first } ?: 0
                    val dealerShown = BlackjackTableSubEngine.evaluateTotal(tableCards).first
                    banner = "$dealPrefix • ${GameplayLocalization.banner("blackjackStatusFormat", loc, myTotal, dealerShown)}"
                    if (!st.isDealComplete && active == viewer) {
                        buttons += TableActionButton("BJ_HIT", GameplayLocalization.action("hit", loc), emphasized = true)
                        buttons += TableActionButton("BJ_STAND", GameplayLocalization.action("stand", loc))
                        if (BlackjackTableSubEngine.canDoubleDown(st, viewer)) {
                            buttons += TableActionButton("BJ_DOUBLE", GameplayLocalization.action("doubleDown", loc))
                        }
                        if (BlackjackTableSubEngine.canSplit(st, viewer)) {
                            buttons += TableActionButton("BJ_SPLIT", GameplayLocalization.action("split", loc))
                        }
                        if (BlackjackTableSubEngine.canSurrender(st, viewer)) {
                            buttons += TableActionButton("BJ_SURRENDER", GameplayLocalization.action("surrender", loc))
                        }
                    }
                }
            }
            trucoState != null -> {
                val st = trucoState!!
                tableCards = st.currentTrickPlays.map { it.second }
                hand = st.hands[viewer].orEmpty()
                legalIds = if (active == viewer && !st.isDealComplete && !st.hasPendingCall) {
                    hand.map { it.id }.toSet()
                } else emptySet()
                val trucoNote = st.lastEvent?.let { formatTrucoEvent(null, it, loc) } ?: st.lastNote
                banner = "$dealPrefix • ${GameplayLocalization.banner("trucoStatusFormat", loc, st.trucoLevel)}" +
                    if (trucoNote.isNotBlank()) " • $trucoNote" else ""
                if (active == viewer && !st.isDealComplete) {
                    if (st.hasPendingCall) {
                        val acceptLabel = if (st.pendingEnvidoCaller != null) {
                            GameplayLocalization.action("quieroEnvido", loc)
                        } else {
                            GameplayLocalization.action("quieroAccept", loc)
                        }
                        val declineLabel = if (st.pendingEnvidoCaller != null) {
                            GameplayLocalization.action("noQuieroPt", loc)
                        } else {
                            GameplayLocalization.action("noQuieroFold", loc)
                        }
                        buttons += TableActionButton("TRUCO_ACCEPT", acceptLabel, emphasized = true)
                        buttons += TableActionButton("TRUCO_DECLINE", declineLabel)
                    } else {
                        if (!st.envidoPlayed && st.trickWinners.isEmpty() && ruleset.boolRule("envidoEnabled", true)) {
                            buttons += TableActionButton("TRUCO_ENVIDO", GameplayLocalization.action("envido", loc))
                        }
                        if (TrucoTableSubEngine.canCallTrucoRaise(st, viewer)) {
                            buttons += TableActionButton("TRUCO_RAISE", formatTrucoCallName(st.trucoLevel, loc))
                        }
                    }
                }
            }
            trickState != null -> {
                val st = trickState!!
                tableCards = st.currentTrick.map { it.card }
                hand = st.hands[viewer].orEmpty()
                legalIds = if (active == viewer && !st.isDealComplete) TrickTakingEngine.legalPlays(st, viewer).map { it.id }.toSet() else emptySet()
                val compPrefix = compendiumState?.activeContract?.let { "${it.label} • " } ?: ""
                val trumpDisp = displaySuitInBanner(st.trumpSuit, loc)
                banner = "$dealPrefix • ${compPrefix}${GameplayLocalization.banner("trumpTricksFormat", loc, trumpDisp, st.completedTricks, st.totalTricks)}"
                if (compendiumState != null && ruleset.boolRule("doublingEnabled", false) && st.completedTricks == 0 && viewer != compendiumState!!.activeDealerSeat) {
                    buttons += TableActionButton("DOUBLE_DEALER", GameplayLocalization.action("doubleDealer", loc))
                }
            }
            pokerState != null -> {
                val st = pokerState!!
                tableCards = st.communityCards
                hand = st.seats[viewer]?.holeCards.orEmpty()
                val mySeat = st.seats[viewer]
                if (st.inDrawPhase) {
                    val maxD = PokerVyingEngine.maxDrawDiscards(ruleset)
                    legalIds = if (active == viewer && mySeat != null && !mySeat.folded) hand.map { it.id }.toSet() else emptySet()
                    banner = "$dealPrefix • ${GameplayLocalization.banner("drawPhaseFormat", loc, maxD)}"
                    if (!st.dealComplete && active == viewer && mySeat != null && !mySeat.folded) {
                        buttons += TableActionButton("STAND_PAT", GameplayLocalization.action("standPat", loc), emphasized = true)
                    }
                } else {
                    val hasStudUpCards = st.seats.values.any { it.upCards.isNotEmpty() }
                    val streetPrefix = if (hasStudUpCards) {
                        val cardsDealt = st.seats.values.maxOfOrNull { it.holeCards.size + it.upCards.size } ?: 2
                        if (cardsDealt in 2..7) "${GameplayLocalization.event("street$cardsDealt", loc)} • "
                        else "Street ${st.streetIndex + 1} • "
                    } else ""
                    val cap = PokerVyingEngine.maxRaisesPerStreet(ruleset)
                    val raisesCapped = st.raisesThisStreet >= cap
                    val capSuffix = if (raisesCapped) " • ${GameplayLocalization.banner("raisesCapped", loc)}" else ""
                    banner = "$dealPrefix • ${streetPrefix}${GameplayLocalization.banner("pokerPotBetFormat", loc, st.totalPot, st.currentBet)}$capSuffix"
                    if (!st.dealComplete && active == viewer && mySeat != null && !mySeat.folded) {
                        val toCall = st.currentBet - mySeat.committedThisStreet
                        if (toCall == 0L) buttons += TableActionButton("CHECK", GameplayLocalization.action("check", loc), emphasized = true)
                        else buttons += TableActionButton("CALL", GameplayLocalization.action("callFormat", loc, toCall), emphasized = true)
                        if (mySeat.stack > toCall && !raisesCapped) buttons += TableActionButton("RAISE", GameplayLocalization.action("raise", loc))
                        buttons += TableActionButton("FOLD", GameplayLocalization.action("fold", loc))
                    }
                }
            }
            matchingState != null -> {
                val st = matchingState!!
                tableCards = listOfNotNull(st.discardPile.lastOrNull())
                hand = st.hands[viewer].orEmpty()
                val pending = pendingWildCard
                val swapPending = pendingSevenSwap
                if (pending != null && pending.first == viewer) {
                    banner = "$dealPrefix • ${GameplayLocalization.banner("chooseWildSuitFormat", loc, cardName(pending.second, loc))}"
                    val choices = when (ruleset.deckSystemId) {
                        com.cardgames.core.deck.DeckSystemIds.FOUR_COLOR_ACTION_108 -> listOf(
                            "CRIMSON" to "● ${GameplayLocalization.suitName("CRIMSON", loc)}",
                            "COBALT" to "▲ ${GameplayLocalization.suitName("COBALT", loc)}",
                            "EMERALD" to "■ ${GameplayLocalization.suitName("EMERALD", loc)}",
                            "AMBER" to "◆ ${GameplayLocalization.suitName("AMBER", loc)}"
                        )
                        com.cardgames.core.deck.DeckSystemIds.FIVE_SYMBOL_54 -> listOf(
                            "CIRCLES" to "● ${GameplayLocalization.suitName("CIRCLES", loc)}",
                            "TRIANGLES" to "▲ ${GameplayLocalization.suitName("TRIANGLES", loc)}",
                            "CROSSES" to "✚ ${GameplayLocalization.suitName("CROSSES", loc)}",
                            "SQUARES" to "■ ${GameplayLocalization.suitName("SQUARES", loc)}",
                            "STARS" to "★ ${GameplayLocalization.suitName("STARS", loc)}"
                        )
                        else -> listOf(
                            "SPADES" to "♠ ${GameplayLocalization.suitName("SPADES", loc)}",
                            "HEARTS" to "♥ ${GameplayLocalization.suitName("HEARTS", loc)}",
                            "DIAMONDS" to "♦ ${GameplayLocalization.suitName("DIAMONDS", loc)}",
                            "CLUBS" to "♣ ${GameplayLocalization.suitName("CLUBS", loc)}"
                        )
                    }
                    for ((suitKey, suitLabel) in choices) {
                        buttons += TableActionButton("WILD_SUIT:${pending.second.id}:$suitKey", suitLabel, emphasized = suitKey == choices.first().first)
                    }
                } else if (swapPending != null && swapPending.first == viewer) {
                    banner = "$dealPrefix • ${GameplayLocalization.banner("sevenSwapPrompt", loc)}"
                    for (other in seats.filter { it.seatIndex != viewer }) {
                        val otherCount = st.hands[other.seatIndex]?.size ?: 0
                        buttons += TableActionButton(
                            "SWAP_SEAT:${swapPending.second.id}:${other.seatIndex}",
                            GameplayLocalization.action("swapWithFormat", loc, seatName(other.seatIndex), otherCount),
                            emphasized = false
                        )
                    }
                } else {
                    legalIds = if (active == viewer && st.winnerSeat == null) SheddingClimbingEngine.legalMatchingPlays(st, viewer).map { it.id }.toSet() else emptySet()
                    val activeSuitDisp = displaySuitInBanner(st.activeColorOrSuit, loc)
                    banner = "$dealPrefix • ${GameplayLocalization.banner("activeSuitFormat", loc, activeSuitDisp)}" +
                        if (st.pendingDrawPenalty > 0) " • ${GameplayLocalization.banner("drawPenaltyTagFormat", loc, st.pendingDrawPenalty)}" else ""
                    if (active == viewer && st.winnerSeat == null) {
                        val drawLabel = if (st.pendingDrawPenalty > 0) {
                            GameplayLocalization.action("drawPlusFormat", loc, st.pendingDrawPenalty)
                        } else {
                            GameplayLocalization.action("drawOne", loc)
                        }
                        buttons += TableActionButton("DRAW", drawLabel)
                    } else if (ruleset.boolRule("jumpInEnabled", false) && st.winnerSeat == null &&
                        hand.any { SheddingClimbingEngine.canJumpIn(st, it) }
                    ) {
                        buttons += TableActionButton("JUMP_IN", GameplayLocalization.action("jumpIn", loc), emphasized = true)
                    }
                }
            }
            durakState != null -> {
                val st = durakState!!
                tableCards = st.tableBouts.flatMap { listOfNotNull(it.attack, it.defense) }
                hand = st.hands[viewer].orEmpty()
                legalIds = if (active == viewer && !st.isDealComplete) {
                    SheddingClimbingEngine.legalDurakPlays(st, viewer).map { it.id }.toSet()
                } else emptySet()
                val roleNote = if (st.defendingPhase) {
                    GameplayLocalization.banner("defendingFormat", loc, seatName(st.defenderSeat))
                } else {
                    GameplayLocalization.banner("attackingFormat", loc, seatName(st.attackerSeat))
                }
                val trumpDisp = displaySuitInBanner(st.trumpSuit, loc)
                banner = "$dealPrefix • ${GameplayLocalization.banner("durakStatusFormat", loc, trumpDisp, roleNote, st.stock.size)}"
                if (active == viewer && !st.isDealComplete) {
                    if (st.defendingPhase) {
                        buttons += TableActionButton("DURAK_TAKE", GameplayLocalization.action("takeCards", loc), emphasized = legalIds.isEmpty())
                    } else if (st.tableBouts.isNotEmpty()) {
                        buttons += TableActionButton("DURAK_END_BOUT", GameplayLocalization.action("endBout", loc), emphasized = legalIds.isEmpty())
                    }
                }
            }
            climbingState != null -> {
                val st = climbingState!!
                tableCards = st.lastPlay?.cards.orEmpty()
                hand = st.hands[viewer].orEmpty()
                legalIds = if (active == viewer && !st.isDealComplete) {
                    if (st.mustIncludeStarterCard && st.lastPlay == null) {
                        hand.filter { it.suit == st.starterSuit && it.rank == 3 }
                            .map { it.id }.toSet()
                            .ifEmpty { hand.map { it.id }.toSet() }
                    } else {
                        hand.map { it.id }.toSet()
                    }
                } else emptySet()
                val revPrefix = if (st.revolutionActive) GameplayLocalization.banner("revolutionPrefix", loc) else ""
                banner = "$dealPrefix • $revPrefix${GameplayLocalization.banner("toBeatFormat", loc, seatName(active))}"
                if (active == viewer && st.lastPlay != null && !st.isDealComplete) {
                    val mustBeat = ruleset.boolRule("mustBeatIfAble", false) &&
                        SheddingClimbingEngine.hasLegalClimbingResponse(st, viewer)
                    if (!mustBeat) {
                        buttons += TableActionButton("PASS", GameplayLocalization.action("pass", loc))
                    }
                }
            }
            fishingState != null -> {
                val st = fishingState!!
                tableCards = st.tablePool
                hand = st.hands[viewer].orEmpty()
                val capturePending = pendingFishingCapture
                if (capturePending != null && capturePending.seatIndex == viewer) {
                    legalIds = emptySet()
                    banner = "$dealPrefix • ${GameplayLocalization.banner("chooseFishingCaptureFormat", loc, cardName(capturePending.handCard, loc))}"
                    val totalPages = ((capturePending.options.size + MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE - 1) /
                        MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE).coerceAtLeast(1)
                    val page = capturePending.page.coerceIn(0, totalPages - 1)
                    val startIdx = page * MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE
                    val endIdx = minOf(startIdx + MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE, capturePending.options.size)
                    for (idx in startIdx until endIdx) {
                        val opt = capturePending.options[idx]
                        val ids = opt.joinToString(",") { it.id.toString() }
                        val cardsText = opt.joinToString(" + ") { it.displayName }
                        buttons += TableActionButton(
                            id = "FISHING_CAPTURE:${capturePending.handCard.id}:$ids:${capturePending.token}",
                            label = GameplayLocalization.action("captureCardsFormat", loc, shown(cardsText, loc)),
                            emphasized = idx == startIdx
                        )
                    }
                    if (totalPages > 1) {
                        if (page > 0) {
                            buttons += TableActionButton(
                                id = "FISHING_CAPTURE_PAGE:${page - 1}:${capturePending.token}",
                                label = GameplayLocalization.action("prevOptionsFormat", loc, page, totalPages)
                            )
                        }
                        if (page + 1 < totalPages) {
                            buttons += TableActionButton(
                                id = "FISHING_CAPTURE_PAGE:${page + 1}:${capturePending.token}",
                                label = GameplayLocalization.action("nextOptionsFormat", loc, page + 2, totalPages)
                            )
                        }
                    }
                    buttons += TableActionButton("FISHING_CAPTURE_CANCEL:${capturePending.token}", GameplayLocalization.action("cancel", loc))
                } else {
                    legalIds = if (active == viewer && !st.isDealComplete && st.awaitingKoiKoiDecisionForSeat == null) hand.map { it.id }.toSet() else emptySet()
                    banner = "$dealPrefix • ${GameplayLocalization.banner("stockCapturedFormat", loc, st.stock.size, st.captured[viewer]?.size ?: 0)}"
                    if (st.awaitingKoiKoiDecisionForSeat == viewer) {
                        buttons += TableActionButton("KOI_KOI", GameplayLocalization.action("koiKoiContinue", loc), emphasized = true)
                        buttons += TableActionButton("STOP_YAKU", GameplayLocalization.action("stopAndScore", loc))
                    }
                }
            }
            speedState != null -> {
                val st = speedState!!
                tableCards = listOfNotNull(st.leftPile.lastOrNull(), st.rightPile.lastOrNull())
                hand = st.hands[viewer].orEmpty()
                legalIds = if (!st.isDealComplete) SpeedSubEngine.legalPlays(st, viewer).map { it.id }.toSet() else emptySet()
                banner = "$dealPrefix • ${GameplayLocalization.banner("speedStatusFormat", loc, st.leftPile.lastOrNull()?.let { cardName(it, loc) } ?: "—", st.rightPile.lastOrNull()?.let { cardName(it, loc) } ?: "—", st.drawStacks[viewer]?.size ?: 0)}"
                if (!st.isDealComplete && !SpeedSubEngine.anySeatHasLegalPlay(st)) {
                    buttons += TableActionButton("FLIP", GameplayLocalization.action("flipCenterPiles", loc), emphasized = true)
                }
            }
            warState != null -> {
                val st = warState!!
                tableCards = st.centerPile.takeLast(4)
                hand = st.stacks[viewer].orEmpty().take(1)
                faceDown = setOf(0)
                val bankInfo = if (st.bankCards.isNotEmpty()) {
                    " • ${GameplayLocalization.banner("bankFormat", loc, st.bankCards[viewer]?.size ?: 0)}"
                } else ""
                val noteText = st.lastEvent?.let { formatWarEvent(st.activeSeatIndex, it, loc) }
                    ?: st.lastOutcomeNote.ifBlank { GameplayLocalization.banner("flipToBattle", loc) }
                banner = "$dealPrefix • $noteText • ${GameplayLocalization.banner("stackFormat", loc, st.stacks[viewer]?.size ?: 0)}$bankInfo"
                if (!st.isDealComplete) {
                    buttons += TableActionButton("FLIP", GameplayLocalization.action("flipCardBang", loc), emphasized = true)
                }
            }
            ratscrewState != null -> {
                val st = ratscrewState!!
                tableCards = st.centerPile.takeLast(4)
                hand = st.stacks[viewer].orEmpty().take(1)
                faceDown = setOf(0)
                banner = "$dealPrefix • ${GameplayLocalization.banner("pileStackFormat", loc, st.centerPile.size, st.stacks[viewer]?.size ?: 0)}"
                if (st.winnerSeat == null) {
                    if (active == viewer) buttons += TableActionButton("FLIP", GameplayLocalization.action("flipCard", loc), emphasized = true)
                    buttons += TableActionButton("SLAP", GameplayLocalization.action("slap", loc), emphasized = RealTimeReflexEngine.isSlappable(st.centerPile, ruleset))
                }
            }
            rummyState != null -> {
                val st = rummyState!!
                tableCards = listOfNotNull(st.discardPile.lastOrNull())
                hand = st.hands[viewer].orEmpty()
                val dw = RummyMeldingEngine.estimateDeadwood(hand, ruleset)
                legalIds = if (active == viewer && st.hasDrawnThisTurn) hand.map { it.id }.toSet() else emptySet()
                val meldNote = if (st.tableMelds.isNotEmpty()) {
                    " • ${GameplayLocalization.banner("tableMeldsFormat", loc, st.tableMelds.size)}"
                } else ""
                banner = "$dealPrefix • ${GameplayLocalization.banner("rummyStatusFormat", loc, dw, st.stock.size)}$meldNote"
                if (active == viewer && !st.isDealComplete) {
                    if (!st.hasDrawnThisTurn) {
                        buttons += TableActionButton("DRAW", GameplayLocalization.action("drawStock", loc), emphasized = true)
                        if (st.discardPile.isNotEmpty()) buttons += TableActionButton("DRAW_DISCARD", GameplayLocalization.action("takeDiscard", loc))
                    } else if (RummyMeldingEngine.supportsTableMelds(ruleset)) {
                        val layOffs = RummyMeldingEngine.findLayOffTargets(st, viewer)
                        if (layOffs.isNotEmpty()) {
                            buttons += TableActionButton("LAY_OFF", GameplayLocalization.action("layOffFormat", loc, cardName(layOffs.first().first, loc)))
                        }
                    }
                    val canDeclare = !ruleset.boolRule("requirePureSequence", false) ||
                        RummyMeldingEngine.validateIndianRummyDeclaration(
                            RummyMeldingEngine.extractOptimalMelds(hand, ruleset).first,
                            ruleset
                        )
                    if (dw <= RummyMeldingEngine.knockLimit(st) && canDeclare) {
                        val knockLabel = if (dw == 0) GameplayLocalization.action("gin", loc)
                        else GameplayLocalization.action("knockScoreFormat", loc, dw)
                        buttons += TableActionButton("KNOCK", knockLabel, emphasized = true)
                    }
                }
            }
            game != null -> {
                val g = game!!
                val text = gameText(loc)
                hand = g.handView(viewer)
                faceDown = hand.indices.filter { TableGame.isFaceDown(hand[it]) }.toSet()
                tableCards = g.table(viewer)
                banner = "$dealPrefix • ${text.render(g.status(viewer))}"
                if (!g.over && g.mayAct(viewer)) {
                    val picking = viewer in gamePicks
                    if (!picking) legalIds = g.selectable(viewer)
                    val listed = gameOptions(g, viewer)
                    if (!picking) {
                        gameCardPick = CardPick(g.pickSizes(viewer, listed), g.picksOneRank(viewer))
                        gameVerb = playVerb(listed, gameCardPick)
                    }
                    listed.forEachIndexed { i, o ->
                        if (picking || o.button) buttons += TableActionButton(actionIdAt(listed, i), text.render(o.label), o.strong)
                    }
                    if (picking) buttons += TableActionButton(GAME_PICK_CANCEL, GameplayLocalization.action("cancel", loc))
                }
            }
            goFishState != null -> {
                val st = goFishState!!
                hand = st.hands[viewer].orEmpty()
                val note = (st.lastEvent?.let { formatGoFishEvent(it, loc) } ?: st.lastNote)
                    .takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                banner = "$dealPrefix • ${GameplayLocalization.banner("goFishStatusFormat", loc, st.bookCount(viewer), st.stock.size)}$note"
                val myTurn = active == viewer && !st.isDealComplete
                val pending = st.pendingRank
                if (myTurn && pending != null) {
                    banner = "$dealPrefix • ${GameplayLocalization.banner("goFishAskWhomFormat", loc, GoFishSubEngine.rankLabel(pending))}"
                    for (t in GoFishSubEngine.askableSeats(st, viewer)) {
                        buttons += TableActionButton(
                            "GF_ASK:$t:$pending",
                            GameplayLocalization.action("askSeatFormat", loc, seatName(t), st.hands[t]?.size ?: 0),
                            emphasized = false
                        )
                    }
                    buttons += TableActionButton("GF_CANCEL", GameplayLocalization.action("chooseAnotherRank", loc))
                } else if (myTurn && GoFishSubEngine.askableSeats(st, viewer).isEmpty()) {
                    buttons += TableActionButton("GF_FISH", GameplayLocalization.action("goFish", loc), emphasized = true)
                } else if (myTurn) {
                    val askable = GoFishSubEngine.askableRanks(st, viewer)
                    legalIds = hand.filter { it.rank in askable }.map { it.id }.toSet()
                    for (r in askable) {
                        buttons += TableActionButton("GF_RANK:$r", GameplayLocalization.action("askForRankFormat", loc, GoFishSubEngine.rankLabel(r)))
                    }
                }
            }
            cheatState != null -> {
                val st = cheatState!!
                // The last claim lies face down: what the cards really are only shows when somebody doubts it.
                tableCards = st.lastClaim?.actualCards.orEmpty()
                    .mapIndexed { i, card -> TableGame.faceDown(st.centerPile.size + i, card) }
                hand = st.hands[viewer].orEmpty()
                if (st.pendingWinnerSeat != null && st.winnerSeat == null) {
                    legalIds = emptySet()
                    banner = "$dealPrefix • ${GameplayLocalization.banner("cheatEmptiedFormat", loc, seatName(st.pendingWinnerSeat))}"
                    if (st.lastClaim != null && viewer != st.lastClaim.claimantSeat) {
                        buttons += TableActionButton("CHALLENGE", GameplayLocalization.action("callBluff", loc), emphasized = true)
                        buttons += TableActionButton("ACCEPT_WIN", GameplayLocalization.action("acceptWin", loc))
                    }
                } else {
                    legalIds = if (active == viewer && st.winnerSeat == null) hand.map { it.id }.toSet() else emptySet()
                    banner = "$dealPrefix • ${GameplayLocalization.banner("cheatNextRankFormat", loc, GameText.rankLabel(st.expectedRank), st.centerPile.size)}"
                    if (st.lastClaim != null && viewer != st.lastClaim.claimantSeat && st.winnerSeat == null) {
                        buttons += TableActionButton("CHALLENGE", GameplayLocalization.action("callBluff", loc), emphasized = true)
                    }
                }
            }
            thirtyOneState != null -> {
                val st = thirtyOneState!!
                tableCards = listOfNotNull(st.discardPile.lastOrNull())
                hand = st.hands[viewer].orEmpty()
                val suitScore = ThirtyOneSubEngine.evaluateHand(hand, ruleset)
                legalIds = if (active == viewer && st.hasDrawnThisTurn) {
                    hand.filter { it.id != st.drawnFromDiscardCardId }.map { it.id }.toSet()
                } else emptySet()
                banner = "$dealPrefix • ${GameplayLocalization.banner("bestSuitTotalFormat", loc, suitScore.toString(), st.targetTotal.toInt(), st.stock.size)}"
                if (active == viewer && !st.dealComplete) {
                    if (!st.hasDrawnThisTurn) {
                        buttons += TableActionButton("DRAW", GameplayLocalization.action("drawStock", loc), emphasized = true)
                        if (st.discardPile.isNotEmpty()) buttons += TableActionButton("DRAW_DISCARD", GameplayLocalization.action("takeDiscard", loc))
                        if (st.knockerSeat == null) buttons += TableActionButton("KNOCK", GameplayLocalization.action("knock", loc))
                    }
                }
            }
            cuckooState != null -> {
                val st = cuckooState!!
                hand = listOfNotNull(st.cards[viewer])
                banner = "$dealPrefix • ${GameplayLocalization.banner("cuckooStatusFormat", loc, hand.firstOrNull()?.let { cardName(it, loc) } ?: "?")}"
                if (active == viewer && !st.dealComplete) {
                    buttons += TableActionButton("KEEP", GameplayLocalization.action("keepCard", loc), emphasized = true)
                    val swapLabel = if (viewer == st.dealerSeat) {
                        GameplayLocalization.action("swapWithStock", loc)
                    } else {
                        GameplayLocalization.action("swapLeft", loc)
                    }
                    buttons += TableActionButton("SWAP", swapLabel)
                }
            }
            golfState != null -> {
                val st = golfState!!
                tableCards = listOfNotNull(st.discardPile.lastOrNull())
                hand = st.grids[viewer].orEmpty()
                val revealed = st.revealedSlots[viewer].orEmpty()
                faceDown = hand.indices.filterNot { it in revealed }.toSet()
                legalIds = if (active == viewer && !st.isDealComplete) hand.map { it.id }.toSet() else emptySet()
                banner = "$dealPrefix • ${GameplayLocalization.banner("golfPromptFormat", loc, st.stock.size)}"
                if (active == viewer && !st.isDealComplete) {
                    if (st.discardPile.isNotEmpty()) {
                        buttons += TableActionButton("GOLF_TAKE_DISCARD", GameplayLocalization.action("takeTopDiscard", loc))
                    }
                    if (st.stock.isNotEmpty()) {
                        buttons += TableActionButton("GOLF_DISCARD_STOCK", GameplayLocalization.action("drawAndDiscard", loc))
                    }
                }
                // Snapping a matching revealed card is allowed out of turn, so it has its own eligibility check.
                val top = st.discardPile.lastOrNull()
                if (!st.isDealComplete && ruleset.boolRule("snapDiscardEnabled", false) && top != null &&
                    hand.indices.any { it in revealed && hand[it].rank == top.rank }
                ) {
                    buttons += TableActionButton("SNAP_DISCARD", GameplayLocalization.action("snapDiscard", loc), emphasized = true)
                }
            }
            sevensState != null -> {
                val st = sevensState!!
                tableCards = st.playedCards.takeLast(6)
                hand = st.hands[viewer].orEmpty()
                legalIds = if (active == viewer && !st.isDealComplete) SevensSubEngine.legalPlays(st, viewer).map { it.id }.toSet() else emptySet()
                val suitsOpen = st.layoutBySuit.entries.joinToString(" ") { "${it.key.first()}:${it.value.first}-${it.value.last}" }
                val openText = suitsOpen.ifBlank { GameplayLocalization.banner("openFirstAnchor", loc) }
                banner = "$dealPrefix • ${GameplayLocalization.banner("sevensAnchorFormat", loc, ruleset.intRule("anchorRank", 7), openText)}"
                if (active == viewer && !st.isDealComplete && legalIds.isEmpty()) {
                    buttons += TableActionButton("PASS", GameplayLocalization.action("passNoPlay", loc), emphasized = true)
                }
            }
            cribbageState != null -> {
                val st = cribbageState!!
                tableCards = listOfNotNull(st.starter) + st.pegPile.takeLast(4)
                if (st.starter != null) tablePiles = listOf(TablePile(0, 1, GameplayLocalization.event("starterCard", loc)))
                hand = st.hands[viewer].orEmpty()
                legalIds = if (active == viewer && !st.isDealComplete) CribbageSubEngine.legalPlays(st, viewer).map { it.id }.toSet() else emptySet()
                banner = when (st.stage) {
                    CribbageStage.CRIB_DISCARD -> "$dealPrefix • ${GameplayLocalization.banner("cribbageDiscardFormat", loc, seatName(st.dealerSeat))}"
                    CribbageStage.PEGGING -> "$dealPrefix • ${GameplayLocalization.banner("cribbagePeggingFormat", loc, st.pegTotal, st.starter?.let { cardName(it, loc) } ?: "?", st.pegScores[viewer] ?: 0)}"
                    CribbageStage.COMPLETE -> "$dealPrefix • ${GameplayLocalization.banner("cribbageComplete", loc)}"
                }
                if (active == viewer && st.stage == CribbageStage.PEGGING && legalIds.isEmpty()) {
                    buttons += TableActionButton("PASS", GameplayLocalization.action("sayGo", loc), emphasized = true)
                }
            }
            ninetyNineState != null -> {
                val st = ninetyNineState!!
                tableCards = st.discardPile.takeLast(3)
                hand = st.hands[viewer].orEmpty()
                val nnPending = pendingNinetyNineChoice
                val ceiling = ruleset.intRule("bustCeiling", 99)
                if (nnPending != null && nnPending.seatIndex == viewer) {
                    val card = nnPending.card
                    val highTotal = LayoutAddingEngine.nextNinetyNineTotal(st.runningTotal, card, ruleset, chooseHighOption = true)
                    val lowTotal = LayoutAddingEngine.nextNinetyNineTotal(st.runningTotal, card, ruleset, chooseHighOption = false)
                    val highDelta = if (card.rank == 10) "+10" else "+11"
                    val lowDelta = if (card.rank == 10) "-10" else "+1"
                    legalIds = emptySet()
                    banner = "$dealPrefix • ${GameplayLocalization.banner("chooseNinetyNineValueFormat", loc, cardName(card, loc), st.runningTotal, ceiling)}"
                    buttons += TableActionButton(
                        id = "NN_VALUE:${card.id}:HIGH:${nnPending.token}",
                        label = GameplayLocalization.action("ninetyNineOptionFormat", loc, highDelta, highTotal),
                        emphasized = highTotal <= ceiling
                    )
                    buttons += TableActionButton(
                        id = "NN_VALUE:${card.id}:LOW:${nnPending.token}",
                        label = GameplayLocalization.action("ninetyNineOptionFormat", loc, lowDelta, lowTotal),
                        emphasized = highTotal > ceiling
                    )
                    buttons += TableActionButton("NN_VALUE_CANCEL:${nnPending.token}", GameplayLocalization.action("cancel", loc))
                } else {
                    legalIds = if (active == viewer && st.winnerSeat == null) hand.map { it.id }.toSet() else emptySet()
                    banner = "$dealPrefix • ${GameplayLocalization.banner("ninetyNineStatusFormat", loc, st.runningTotal, ceiling, st.lives[viewer] ?: 0)}"
                }
            }
        }

        val canPlayCardsNow: Boolean
        val playActionLabel: String
        val cardPlayDisabledHint: String?
        val isViewerTurn = active == viewer || (speedState != null && !isDealComplete())
        val verbPlay = GameplayLocalization.action("verbPlay", loc)

        when {
            isDealComplete() -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("dealComplete", loc)
            }
            trickBiddingState != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("chooseBidOrTrump", loc)
            }
            compendiumState != null && compendiumState!!.activeContract == null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("pickContract", loc)
            }
            blackjackState != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("useBlackjackButtons", loc)
            }
            trucoState?.hasPendingCall == true -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("respondTruco", loc)
            }
            pendingWildCard != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("chooseWildSuit", loc)
            }
            pendingSevenSwap != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("chooseSwapOpponent", loc)
            }
            pendingFishingCapture != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("chooseCaptureOption", loc)
            }
            pendingNinetyNineChoice != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("chooseNinetyNineValue", loc)
            }
            cheatState?.pendingWinnerSeat != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("challengeOrAccept", loc)
            }
            goFishState?.pendingRank != null -> {
                canPlayCardsNow = false
                playActionLabel = GameplayLocalization.action("verbAskFor", loc)
                cardPlayDisabledHint = GameplayLocalization.hint("chooseAskTarget", loc)
            }
            pokerState != null && !pokerState!!.inDrawPhase -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("bettingRound", loc)
            }
            cuckooState != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("useKeepOrSwap", loc)
            }
            warState != null || ratscrewState != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("useFlipOrSlap", loc)
            }
            fishingState?.awaitingKoiKoiDecisionForSeat != null -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("chooseKoiKoi", loc)
            }
            game != null && viewer in gamePicks -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("chooseCaptureOption", loc)
            }
            game != null && game!!.mayAct(viewer) -> {
                canPlayCardsNow = legalIds.isNotEmpty()
                playActionLabel = GameplayLocalization.action(gameVerb, loc)
                cardPlayDisabledHint = if (legalIds.isEmpty()) GameplayLocalization.hint("useButtons", loc) else null
            }
            !isViewerTurn -> {
                canPlayCardsNow = false
                playActionLabel = verbPlay
                cardPlayDisabledHint = GameplayLocalization.hint("waitingForFormat", loc, seatName(active))
            }
            rummyState != null && !rummyState!!.hasDrawnThisTurn -> {
                canPlayCardsNow = false
                playActionLabel = GameplayLocalization.action("verbDiscard", loc)
                cardPlayDisabledHint = GameplayLocalization.hint("drawFirst", loc)
            }
            thirtyOneState != null && !thirtyOneState!!.hasDrawnThisTurn -> {
                canPlayCardsNow = false
                playActionLabel = GameplayLocalization.action("verbDiscard", loc)
                cardPlayDisabledHint = GameplayLocalization.hint("drawFirst", loc)
            }
            else -> {
                canPlayCardsNow = legalIds.isNotEmpty()
                playActionLabel = when {
                    heartsPassState != null -> GameplayLocalization.action("verbPassThreeFormat", loc, heartsPassState!!.directionLabel)
                    pokerState?.inDrawPhase == true -> GameplayLocalization.action("verbDiscardDraw", loc)
                    rummyState != null && RummyMeldingEngine.supportsTableMelds(ruleset) -> GameplayLocalization.action("verbMeldDiscard", loc)
                    rummyState != null || thirtyOneState != null -> GameplayLocalization.action("verbDiscard", loc)
                    cheatState != null -> GameplayLocalization.action("verbClaim", loc)
                    goFishState != null -> GameplayLocalization.action("verbAskFor", loc)
                    golfState != null -> GameplayLocalization.action("verbSwap", loc)
                    durakState != null -> if (durakState!!.defendingPhase) GameplayLocalization.action("verbDefend", loc) else GameplayLocalization.action("verbAttack", loc)
                    cribbageState?.stage == CribbageStage.CRIB_DISCARD -> GameplayLocalization.action("verbToCrib", loc)
                    cribbageState?.stage == CribbageStage.PEGGING -> GameplayLocalization.action("verbPeg", loc)
                    speedState != null -> GameplayLocalization.action("verbRace", loc)
                    climbingState != null -> GameplayLocalization.action("verbClimb", loc)
                    else -> verbPlay
                }
                cardPlayDisabledHint = if (legalIds.isEmpty()) GameplayLocalization.hint("noLegalCardPlay", loc) else null
            }
        }

        if (isDealComplete()) {
            buttons.clear()
            if (usesPersistentChips()) {
                val mode = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
                val myChips = seatChipStacks[viewer] ?: 0L
                val myDebt = totalDebtForSeat(viewer)
                val minReserve = PokerVyingEngine.effectiveStartingBet(ruleset)
                if (myDebt > 0L && myChips > minReserve) {
                    val repayable = minOf(myDebt, myChips - minReserve)
                    buttons += TableActionButton(
                        id = "REPAY_LOAN",
                        label = GameplayLocalization.action("repayLoanFormat", loc, repayable),
                        emphasized = false
                    )
                }
                val canBorrowNow = myChips <= 0L || myChips < (loanAmount() / 2L)
                if (canBorrowNow && mode in setOf("BANK_LOAN", "PEER_OR_BANK_LOAN")) {
                    if (mode == "PEER_OR_BANK_LOAN") {
                        val lenders = seats
                            .filter { it.seatIndex != viewer && (seatChipStacks[it.seatIndex] ?: 0L) > loanAmount() }
                            .sortedByDescending { seatChipStacks[it.seatIndex] ?: 0L }
                            .take(2)
                        for (lender in lenders) {
                            buttons += TableActionButton(
                                id = "BORROW_PEER_${lender.seatIndex}",
                                label = GameplayLocalization.action("borrowPeerFormat", loc, loanAmount(), seatName(lender.seatIndex)),
                                emphasized = myChips <= 0L
                            )
                        }
                    }
                    buttons += TableActionButton(
                        id = "BORROW_BANK",
                        label = GameplayLocalization.action("borrowBankFormat", loc, loanAmount()),
                        emphasized = myChips <= 0L && buttons.isEmpty()
                    )
                }
            }
            val nextLabel = when {
                matchChampionSeat != null -> GameplayLocalization.action("newTableResetChips", loc)
                matchVictory != null -> GameplayLocalization.action("newMatchResetScores", loc)
                else -> GameplayLocalization.action("startDealFormat", loc, dealNumber + 1)
            }
            buttons += TableActionButton("NEXT_DEAL", nextLabel, emphasized = true)
            val localizedVictory = matchVictory?.let { formatMatchVictory(it, loc) }
            val localizedHeadline = lastDealHeadlineLog?.let { renderLogEntry(it, loc) } ?: lastDealSummary?.headline
            banner = localizedVictory ?: localizedHeadline ?: GameplayLocalization.banner("dealCompleteUpdatedFormat", loc, dealNumber)
        }

        val tableOnlyView = isSpectator || (!forceViewerSeat && hasNoScreenSeat)
        val ruleRevealedSeatCards: List<RevealedSeatCards> = when {
            game != null -> (if (tableOnlyView) publicRows(game!!) else game!!.rows(viewer)).map { row ->
                RevealedSeatCards(
                    seatIndex = row.seat,
                    displayName = seatName(row.seat),
                    cards = row.cards,
                    statusNote = row.note?.let { gameText(loc).render(it) },
                    isViewer = row.seat == viewer
                )
            }
            goFishState != null -> {
                // Every player's books are on the table for all to see, with how many cards they hold.
                val st = goFishState!!
                seats.map { seat ->
                    val books = st.books[seat.seatIndex].orEmpty()
                    val bookList = if (books.isEmpty()) "" else " (${books.joinToString(", ") { GoFishSubEngine.rankLabel(it) }})"
                    RevealedSeatCards(
                        seatIndex = seat.seatIndex,
                        displayName = seatName(seat.seatIndex),
                        cards = emptyList(),
                        statusNote = GameplayLocalization.tableUi(
                            "goFishSeatSummaryFormat", loc, st.hands[seat.seatIndex]?.size ?: 0, books.size
                        ) + bookList,
                        isViewer = seat.seatIndex == viewer
                    )
                }
            }
            blackjackState != null -> {
                val st = blackjackState!!
                seats.mapNotNull { seat ->
                    val sh = st.seatHands[seat.seatIndex].orEmpty()
                    if (sh.isEmpty()) null else {
                        val cards = sh.flatMap { it.cards }
                        val summary = sh.joinToString(" | ") { h ->
                            val tot = BlackjackTableSubEngine.evaluateTotal(h.cards).first
                            when {
                                h.busted -> "Bust ($tot)"
                                h.stood -> "Stand ($tot)"
                                else -> "Total $tot"
                            }
                        }
                        RevealedSeatCards(
                            seatIndex = seat.seatIndex,
                            displayName = seatName(seat.seatIndex),
                            cards = cards,
                            statusNote = summary,
                            isViewer = seat.seatIndex == viewer
                        )
                    }
                }
            }
            rummyState != null && rummyState!!.tableMelds.isNotEmpty() -> {
                rummyState!!.tableMelds.mapIndexed { idx, (ownerSeat, meld) ->
                    RevealedSeatCards(
                        seatIndex = ownerSeat,
                        displayName = "${seatName(ownerSeat)} • Meld #${idx + 1}",
                        cards = meld.cards,
                        statusNote = meld.type.name,
                        isViewer = ownerSeat == viewer
                    )
                }
            }
            pokerState != null -> {
                val st = pokerState!!
                if (st.seats.values.any { it.upCards.isNotEmpty() }) {
                    seats.map { seat ->
                        val ps = st.seats[seat.seatIndex]
                        val note = when {
                            ps == null -> if (seat.seatIndex in eliminatedSeats) GameplayLocalization.event("eliminated", loc) else null
                            ps.folded -> GameplayLocalization.text("games", "foldedNote", loc)
                            ps.allIn -> GameplayLocalization.event("allIn", loc)
                            else -> GameplayLocalization.event("studCardsFormat", loc, ps.holeCards.size, ps.upCards.size)
                        }
                        RevealedSeatCards(
                            seatIndex = seat.seatIndex,
                            displayName = seatName(seat.seatIndex),
                            cards = ps?.upCards.orEmpty(),
                            statusNote = note,
                            isViewer = seat.seatIndex == viewer
                        )
                    }
                } else emptyList()
            }
            // In peek games (Cambio) a "revealed" slot is one its owner has looked at, not one turned face up.
            golfState != null && preset.id in MemoryGridEngine.PRIVATE_PEEK_PRESET_IDS -> emptyList()
            golfState != null -> {
                val st = golfState!!
                seats.filter { it.seatIndex != viewer }.mapNotNull { seat ->
                    val grid = st.grids[seat.seatIndex].orEmpty()
                    val rev = st.revealedSlots[seat.seatIndex].orEmpty()
                    val shown = grid.filterIndexed { idx, _ -> idx in rev }
                    if (shown.isEmpty()) null else RevealedSeatCards(
                        seatIndex = seat.seatIndex,
                        displayName = seatName(seat.seatIndex),
                        cards = shown,
                        statusNote = "${rev.size}/${grid.size} revealed",
                        isViewer = false
                    )
                }
            }
            else -> emptyList()
        }
        // "Open Hands" house rule: every other Player's hand is shown face up beside the table. A table-only
        // view (spectator, or no Local Seat) has no hand of its own, so it shows every hand, the viewer's too.
        val visibleSeatCards: List<RevealedSeatCards> = if (BalanceHouseRules.openHands(preset, ruleset) && !isDealComplete()) {
            ruleRevealedSeatCards + seats.filter { tableOnlyView || it.seatIndex != viewer }.mapNotNull { seat ->
                // Open Hands shows what each player knows of their own cards. In a memory grid that is only
                // the slots they have peeked at or flipped; slots nobody has seen stay face down.
                val cards = golfState?.let { st ->
                    val rev = st.revealedSlots[seat.seatIndex].orEmpty()
                    st.grids[seat.seatIndex].orEmpty().filterIndexed { idx, _ -> idx in rev }
                } ?: rawHandForSeat(seat.seatIndex).filterNot { TableGame.isFaceDown(it) }
                if (cards.isEmpty()) null else RevealedSeatCards(
                    seatIndex = seat.seatIndex,
                    displayName = seatName(seat.seatIndex),
                    cards = cards,
                    statusNote = GameplayLocalization.balance("openHandNote", loc),
                    isViewer = false,
                    isOpenHand = true
                )
            }
        } else ruleRevealedSeatCards

        val liveStacks: Map<Int, Long> = if (usesPersistentChips()) {
            val activePoker = pokerState
            if (activePoker != null && !activePoker.dealComplete) {
                seats.associate { s -> s.seatIndex to (activePoker.seats[s.seatIndex]?.stack ?: seatChipStacks[s.seatIndex] ?: 0L) }
            } else {
                seatChipStacks.toMap()
            }
        } else {
            emptyMap()
        }
        val liveDebt: Map<Int, Long> = if (usesPersistentChips()) {
            seats.associate { s -> s.seatIndex to totalDebtForSeat(s.seatIndex) }
        } else {
            emptyMap()
        }

        // Compute Poker raise slider bounds when viewer can raise (Issue #44)
        val raiseBounds: PokerRaiseBounds? = pokerState?.let { st ->
            val mySeat = st.seats[viewer]
            val cap = PokerVyingEngine.maxRaisesPerStreet(ruleset)
            if (!st.dealComplete && !st.inDrawPhase && active == viewer && mySeat != null && !mySeat.folded && !mySeat.allIn && st.raisesThisStreet < cap) {
                val toCall = (st.currentBet - mySeat.committedThisStreet).coerceAtLeast(0L)
                if (mySeat.stack > toCall) {
                    val limit = runCatching {
                        BettingLimit.valueOf(ruleset.stringRule("bettingLimit", BettingLimit.NO_LIMIT.name))
                    }.getOrDefault(BettingLimit.NO_LIMIT)
                    val maxPaid = when (limit) {
                        BettingLimit.NO_LIMIT -> mySeat.stack
                        BettingLimit.POT_LIMIT -> minOf(mySeat.stack, toCall + st.totalPot + toCall)
                        BettingLimit.FIXED_LIMIT -> minOf(mySeat.stack, toCall + st.minRaise)
                    }
                    val minPaid = minOf(toCall + st.minRaise, maxPaid)
                    PokerRaiseBounds(
                        minRaiseTo = mySeat.committedThisStreet + minPaid,
                        maxRaiseTo = mySeat.committedThisStreet + maxPaid,
                        toCall = toCall,
                        currentBet = st.currentBet,
                        potSize = st.totalPot,
                        stack = mySeat.stack,
                        isFixedLimit = (limit == BettingLimit.FIXED_LIMIT)
                    )
                } else null
            } else null
        }

        val dealerSeat = if (seats.isNotEmpty()) ((dealNumber - 1).coerceAtLeast(0)) % seats.size else 0
        val streetBets: Map<Int, Long> = pokerState?.seats?.mapValues { it.value.committedThisStreet }
            ?.filterValues { it > 0L }.orEmpty()
        val potChips: Long? = pokerState?.totalPot
        val partnershipScoreList = computePartnershipScores(loc, liveDealScores())
        val targetScore = computeTargetMatchScore()
        val cribTarget = if (cribbageState != null) LayoutAddingEngine.cribbageTargetScore(ruleset) else null

        val localizedSummary = lastDealSummary?.let { sum ->
            val unitKey = when (sum.unitLabel) {
                "Play-Chips" -> "unitChips"
                "pts" -> "unitPoints"
                "wins" -> "unitWins"
                else -> null
            }
            sum.copy(
                headline = lastDealHeadlineLog?.let { renderLogEntry(it, loc) } ?: sum.headline,
                unitLabel = if (unitKey == null) sum.unitLabel else shown(CodedText.alternate(sum.unitLabel, "tableUi", unitKey), loc),
                rows = sum.rows.map { it.copy(displayName = seatName(it.seatIndex)) }
            ).mapText { shown(it, loc) }
        }

        val activeTrumpSuit: String? = when {
            trickState?.trumpSuit != null -> trickState!!.trumpSuit
            game != null -> game!!.trump
            durakState != null -> durakState!!.trumpSuit
            matchingState != null -> matchingState!!.activeColorOrSuit
            else -> null
        }
        val heartsPassDir: String? = heartsPassState?.directionLabel
        val currentStartingBet: Long? = if (ruleset.familyId == PokerVyingEngine.FAMILY_ID && !TrucoTableSubEngine.isTrucoPreset(preset.id)) {
            PokerVyingEngine.effectiveStartingBet(pendingRuleset ?: ruleset)
        } else null

        // With no Local Seat the screen is a table view only, like a spectator's.
        val spectating = tableOnlyView
        val pendingHandoff = !spectating && !forceViewerSeat && awaitingHandoffSeat != null
        val redactPrivateHand = spectating || pendingHandoff
        val effectiveHand = if (redactPrivateHand) emptyList() else hand
        val effectiveLegalIds = if (redactPrivateHand) emptySet() else legalIds
        val effectiveFaceDown = if (redactPrivateHand) emptySet() else faceDown
        val effectiveButtons = if (redactPrivateHand) emptyList() else buttons.toList()
        val effectiveCanPlay = if (redactPrivateHand) false else canPlayCardsNow
        val effectiveDisabledHint = if (redactPrivateHand) null else cardPlayDisabledHint
        val cardPick = if (!effectiveCanPlay) CardPick() else if (game != null) gameCardPick else legacyCardPick()
        val effectiveRaiseBounds = if (redactPrivateHand) null else raiseBounds

        // Copies, because the games go on changing their own lists. A screen that finds the very same list as last
        // time takes it for unchanged, and would go on showing a card that was played, and not one that was drawn.
        val shownTable = (if (redactPrivateHand && game != null) publicTable(game!!) else tableCards).toList()

        return TableUiSnapshot(
            matchId = matchId,
            dealNumber = dealNumber,
            preset = preset,
            ruleset = ruleset,
            playMode = playMode,
            fairPlayMode = fairPlayMode,
            seats = seats,
            viewingSeatIndex = viewer,
            activeSeatIndex = active,
            awaitingPrivacyHandoffForSeat = if (spectating || forceViewerSeat) null else awaitingHandoffSeat,
            statusBanner = if (redactPrivateHand) publicBanner else banner,
            tableCards = shownTable,
            handCards = effectiveHand.toList(),
            legalCardIds = effectiveLegalIds,
            faceDownHandIndices = effectiveFaceDown,
            actionButtons = effectiveButtons,
            cumulativeScores = cumulativeScores.toMap(),
            dealComplete = isDealComplete(),
            recentLog = eventLog.takeLast(60).map { renderLogEntry(it, loc) },
            phase = phase,
            canPlayCardsNow = effectiveCanPlay,
            playActionLabel = playActionLabel,
            cardPlayDisabledHint = effectiveDisabledHint,
            lastDealSummary = localizedSummary,
            latestPopup = latestPopup?.let { it.copy(title = shown(it.title, loc), detail = shown(it.detail, loc)) },
            visibleSeatCards = visibleSeatCards.map { it.copy(cards = it.cards.toList()) },
            lastCompletedTrickCards = lastCompletedTrickCards.map { (label, card) -> shown(label, loc) to card },
            lastCompletedTrickLabel = lastCompletedTrickTrucoEvent?.let { formatTrucoEvent(null, it, loc) }
                ?: lastCompletedTrickNote?.let { gameText(loc).render(it) }
                ?: lastCompletedTrickLabel,
            seatChipStacks = liveStacks,
            eliminatedSeats = eliminatedSeats.toSet(),
            totalDebtBySeat = liveDebt,
            matchChampionSeat = matchChampionSeat,
            pokerRaiseBounds = effectiveRaiseBounds,
            dealerSeatIndex = dealerSeat,
            seatStreetBets = streetBets,
            currentPotChips = potChips,
            canUndo = if (spectating) false else canUndoLastHumanMove(),
            partnershipScores = partnershipScoreList,
            matchTargetScore = targetScore,
            matchWinnerHeadline = matchVictory?.let { formatMatchVictory(it, loc) },
            matchWinnerSeats = matchVictory?.winnerSeats.orEmpty().toSet(),
            cribbageTargetScore = cribTarget,
            dealScoreLedger = dealScoreLedger.toList(),
            matchRound = matchRound,
            tablePiles = if (game != null) tablePiles(game!!, viewer, shownTable, loc) else tablePiles,
            activeTrumpSuit = activeTrumpSuit,
            heartsPassDirection = heartsPassDir,
            botHeldSeats = botHeldSeats.toSet(),
            blindLevel = blindLevel,
            currentStartingBet = currentStartingBet,
            isSpectatorView = spectating,
            seatHandCounts = seats.associate { it.seatIndex to rawHandForSeat(it.seatIndex).size }
                .takeIf { counts -> counts.values.any { it > 0 } }.orEmpty(),
            liveDealScores = liveDealScores(),
            cardPick = cardPick,
            handOrder = when {
                game != null -> game!!.handOrder
                goFishState != null || cheatState != null || speedState != null || ninetyNineState != null -> HandOrder.RANK
                warState != null || ratscrewState != null || golfState != null -> HandOrder.FIXED
                else -> HandOrder.SUIT_OR_RANK
            }
        ).withEnglishNotesIn(loc)
    }

    /** The cards one move takes in the games that don't play their own [TableGame]. */
    private fun legacyCardPick(): CardPick = when {
        heartsPassState != null -> CardPick(setOf(3))
        pokerState != null -> CardPick((1..PokerVyingEngine.maxDrawDiscards(ruleset)).toSet())
        cheatState != null -> CardPick((1..ruleset.intRule("maxCardsPerClaim", 4)).toSet())
        goFishState != null || climbingState != null -> CardPick()
        rummyState != null && RummyMeldingEngine.supportsTableMelds(ruleset) -> CardPick()
        else -> CardPick(setOf(1))
    }

    /** What the play button is called when selecting cards makes one of the [listed] moves. */
    private fun playVerb(listed: List<Opt>, pick: CardPick): String {
        val withCards = listed.filter { it.cards.isNotEmpty() }
        // Moves with a button of their own don't need the play button, unless they are only an example of the move.
        val played = withCards.filterNot { it.button }.ifEmpty { withCards }
            // Picking a card can also stand for a move listed without cards, such as asking for its set.
            .ifEmpty { listed.filter { it.label.key in PLAY_VERBS } }
        val keys = played.map { it.label.key }.toSet()
        // One card thrown while other moves take any number means melds can be laid down as well.
        if ("discardCard" in keys && (keys - "discardCard").let { MELD_LABELS.containsAll(it) && (it.isNotEmpty() || pick.sizes.isEmpty()) }) {
            return "verbMeldDiscard"
        }
        return keys.map { PLAY_VERBS[it] ?: "verbPlay" }.distinct().singleOrNull() ?: "verbPlay"
    }

    private fun isPartnershipTable(): Boolean {
        game?.let { return it.teams != null }
        val partnerTags = preset.tags[com.cardgames.core.catalog.CatalogFacets.PARTNERSHIP].orEmpty()
        return "Fixed Partnerships" in partnerTags && seats.size == 4
    }

    /** Points already won in this Deal that count right away: books in Go Fish, pegging in Cribbage. */
    private fun liveDealScores(): Map<Int, Int> = when {
        isDealComplete() -> emptyMap()
        goFishState != null -> GoFishSubEngine.scoreDeal(goFishState!!)
        cribbageState != null -> cribbageState!!.pegScores
        else -> emptyMap()
    }

    private fun logPegged(seat: Int, points: Int, why: Any) {
        if (points > 0) eventLog += LogEntry.Game(Msg("scoresFor", SeatRef(seat), points, why))
    }

    private fun computePartnershipScores(loc: String = localeTag, live: Map<Int, Int> = emptyMap()): List<Pair<String, Int>> {
        if (!isPartnershipTable()) return emptyList()
        game?.teams?.let { sides ->
            // Each member of a side carries the side's score, so it is read once.
            return sides.mapIndexed { i, side ->
                teamName(i, side, loc) to (cumulativeScores[side.first()] ?: 0)
            }
        }
        fun score(seat: Int) = (cumulativeScores[seat] ?: 0) + (live[seat] ?: 0)
        val teamAScore = score(0) + score(2)
        val teamBScore = score(1) + score(3)
        return listOf(
            teamName(0, listOf(0, 2), loc) to teamAScore,
            teamName(1, listOf(1, 3), loc) to teamBScore
        )
    }

    private fun teamName(team: Int, members: List<Int>, loc: String): String =
        GameplayLocalization.event("teamFormat", loc, ('A' + team).toString(), members.joinToString(" & ") { seatName(it, loc) })

    private fun computeTargetMatchScore(): Int? = when {
        game != null -> game!!.target
        cribbageState != null || preset.id.contains("cribbage") -> LayoutAddingEngine.cribbageTargetScore(ruleset)
        preset.id == "spades" -> ruleset.intRule("targetScore", 500)
        preset.id == "hearts" -> ruleset.intRule("targetScore", 100)
        preset.id == "euchre" -> ruleset.intRule("targetScore", 10)
        preset.id == "gin-rummy" -> ruleset.intRule("targetScore", 100)
        preset.id == "truco" || preset.id.startsWith("truco-") -> ruleset.intRule("targetScore", 15)
        else -> null
    }

    private fun exportCompendiumRestoreState(): CompendiumRestoreState? =
        dealStartCompendiumState?.let { comp ->
            CompendiumRestoreState(
                activeDealerSeat = comp.activeDealerSeat,
                completedDeals = comp.completedDeals,
                availableContractIdsPerDealer = comp.availableContractsPerDealer.mapValues { (_, list) -> list.map { it.id } }
            )
        }

    private fun exportDealStartScores(): Map<Int, Int> = when {
        dealScored -> dealStartScores
        usesPersistentChips() -> dealStartChipStacks.mapValues { it.value.toInt() }.ifEmpty { dealStartScores }
        else -> seats.associate { it.seatIndex to (cumulativeScores[it.seatIndex] ?: 0) }
    }

    /** Exports deterministic mid-deal state for a reconnecting P2P peer (Issue #59). */
    @Synchronized
    fun exportResyncState(spectators: List<Spectator> = emptyList()): TableMessage.ResyncState {
        check(mirror == null) { "A Guest's table has no deal to export" }
        return exportResyncStateUnchecked(spectators)
    }

    private fun exportResyncStateUnchecked(spectators: List<Spectator>): TableMessage.ResyncState = TableMessage.ResyncState(
        matchId = matchId,
        presetId = preset.id,
        rulesetCode = RulesetCodec.toShareCode(ruleset),
        dealNumber = dealNumber,
        dealSeed = currentDealSeed,
        actionHistory = dealActionHistory.toList(),
        cumulativeScores = cumulativeScores.toMap(),
        seats = seats.map { seat ->
            if (usesPersistentChips()) {
                seat.copy(playChips = dealStartChipStacks[seat.seatIndex] ?: seatChipStacks[seat.seatIndex] ?: seat.playChips)
            } else seat
        },
        spectators = spectators,
        botHeldSeats = botHeldSeats.toSet(),
        dealScoreLedger = dealScoreLedger.toList(),
        matchRound = matchRound,
        // Bags and loans carried INTO this deal: the replay re-adds the deal's own.
        spadesBagsByTeam = dealStartSpadesBags,
        gameCarry = dealStartGameCarry,
        loans = if (usesPersistentChips()) dealStartLoans else LoanBalances(),
        dealStartScoresBySeat = exportDealStartScores(),
        compendiumState = exportCompendiumRestoreState()
    )

    @Synchronized
    fun exportPausedSnapshot(nowMs: Long = currentTimeMillis()): PausedMatchSnapshot = PausedMatchSnapshot(
        matchId = matchId,
        rulesetCode = RulesetCodec.toShareCode(ruleset),
        familyId = ruleset.familyId,
        presetId = ruleset.presetId,
        fairPlayMode = fairPlayMode,
        dealNumber = dealNumber,
        savedAtEpochMs = nowMs,
        playMode = playMode,
        seats = seats.map { seat ->
            if (usesPersistentChips()) {
                seat.copy(playChips = dealStartChipStacks[seat.seatIndex] ?: seatChipStacks[seat.seatIndex] ?: seat.playChips)
            } else {
                seat
            }
        },
        cumulativeScoresBySeat = cumulativeScores.toMap(),
        dealSeed = currentDealSeed,
        dealActionHistory = dealActionHistory.toList(),
        recentEvents = eventLog.takeLast(20).map { renderLogEntry(it, localeTag) },
        dealScoreLedger = dealScoreLedger.toList(),
        matchRound = matchRound,
        // Bags carried INTO this deal: the restore replays the deal, which re-adds its own bags.
        spadesBagsByTeam = dealStartSpadesBags,
        gameCarry = dealStartGameCarry,
        loans = if (usesPersistentChips()) dealStartLoans else LoanBalances(),
        dealStartScoresBySeat = exportDealStartScores(),
        compendiumState = exportCompendiumRestoreState(),
        turnSequenceHighWaterMark = turnSequenceHighWaterMark,
        acceptedTurnReplyGuard = lastAcceptedReplyKey?.let { (d, pos, seat) ->
            AcceptedTurnReplyGuard(
                dealNumber = d,
                actionCount = pos,
                seatIndex = seat,
                turnSequence = lastAcceptedReplySeq
            )
        },
        pendingRulesetCode = pendingRuleset?.let(RulesetCodec::toShareCode).orEmpty(),
        blindLevel = blindLevel
    )

    @Synchronized
    fun exportReplayRecord(nowMs: Long = currentTimeMillis()): DealReplayRecord {
        val ps = pokerState
        val foldedPeers = ps?.seats?.values?.filter { it.folded }?.mapNotNull { st ->
            seats.firstOrNull { it.seatIndex == st.seatIndex }?.peerId
        }?.toSet().orEmpty()
        val shownHands: Map<String, List<String>> = when {
            ps != null -> {
                val reachedShowdown = ps.dealComplete && ps.seats.values.count { !it.folded } >= 2
                ps.seats.values.mapNotNull { st ->
                    if (st.folded) return@mapNotNull null
                    val peerId = seats.firstOrNull { it.seatIndex == st.seatIndex }?.peerId ?: return@mapNotNull null
                    val visibleCards = if (reachedShowdown) (st.holeCards + st.upCards) else st.upCards
                    if (visibleCards.isEmpty()) null else peerId to visibleCards.map { it.code }
                }.toMap()
            }
            lastDealSummary != null -> lastDealSummary!!.rows.mapNotNull { row ->
                if (row.revealedCards.isEmpty()) null
                else {
                    val peerId = seats.firstOrNull { it.seatIndex == row.seatIndex }?.peerId ?: row.displayName
                    peerId to row.revealedCards.map { it.code }
                }
            }.toMap()
            else -> emptyMap()
        }
        return DealReplayRecorder.recordDeal(
            dealId = "$matchId-deal-$dealNumber",
            matchId = matchId,
            familyId = ruleset.familyId,
            presetId = ruleset.presetId,
            playTempo = preset.playTempo,
            rawEvents = eventLog.map { renderLogEntry(it, localeTag) },
            candidateHandsByPeer = shownHands,
            foldedPeers = foldedPeers,
            scoreDeltasByPeer = lastDealSummary?.rows.orEmpty().sortedBy { it.seatIndex }
                .associate { row -> (seats.firstOrNull { it.seatIndex == row.seatIndex }?.peerId ?: row.displayName) to row.dealDelta },
            completedAtEpochMs = nowMs
        ).copy(
            auditDeckCommitmentHash = currentDeckAuditHash,
            deckSystemId = ruleset.deckSystemId,
            namesByPeer = seats.associate { it.peerId to it.displayName }
        )
    }

    @Synchronized
    fun isDealComplete(): Boolean = when {
        mirror != null -> mirror!!.view.dealComplete
        trickBiddingState != null -> false
        heartsPassState != null -> false
        game != null -> game!!.over
        trickState != null -> trickState!!.isDealComplete
        sevensState != null -> sevensState!!.isDealComplete
        compendiumState != null && compendiumState!!.activeContract == null -> false
        blackjackState != null -> blackjackState!!.isDealComplete
        trucoState != null -> trucoState!!.isDealComplete
        pokerState != null -> pokerState!!.dealComplete
        matchingState != null -> matchingState!!.winnerSeat != null
        durakState != null -> durakState!!.isDealComplete
        climbingState != null -> climbingState!!.isDealComplete
        fishingState != null -> fishingState!!.isDealComplete
        speedState != null -> speedState!!.isDealComplete
        warState != null -> warState!!.isDealComplete
        ratscrewState != null -> ratscrewState!!.winnerSeat != null
        rummyState != null -> rummyState!!.isDealComplete
        cheatState != null -> cheatState!!.winnerSeat != null
        goFishState != null -> goFishState!!.isDealComplete
        thirtyOneState != null -> thirtyOneState!!.dealComplete
        cuckooState != null -> cuckooState!!.dealComplete
        golfState != null -> golfState!!.isDealComplete
        cribbageState != null -> cribbageState!!.isDealComplete
        ninetyNineState != null -> ninetyNineState!!.winnerSeat != null
        else -> false
    }

    private fun activeSeatIndex(): Int = when {
        trickBiddingState != null -> {
            val st = trickBiddingState!!
            if (st.allBidsPlaced) st.highestBidderSeat else st.activeBidderSeat
        }
        heartsPassState != null -> heartsPassState!!.activeSeatIndex
        game != null -> game!!.turn
        compendiumState != null && compendiumState!!.activeContract == null -> compendiumState!!.activeDealerSeat
        blackjackState != null -> blackjackState!!.activeSeatIndex
        trucoState != null -> trucoState!!.activeSeatIndex
        trickState != null -> trickState!!.activeSeatIndex
        pokerState != null -> pokerState!!.activeSeatIndex
        matchingState != null -> matchingState!!.activeSeatIndex
        durakState != null -> durakState!!.activeSeatIndex
        climbingState != null -> climbingState!!.activeSeatIndex
        fishingState != null -> fishingState!!.awaitingKoiKoiDecisionForSeat ?: fishingState!!.activeSeatIndex
        speedState != null -> speedState!!.activeSeatIndex
        warState != null -> warState!!.activeSeatIndex
        ratscrewState != null -> ratscrewState!!.activeSeatIndex
        rummyState != null -> rummyState!!.activeSeatIndex
        cheatState != null -> cheatState!!.activeSeatIndex
        goFishState != null -> goFishState!!.activeSeatIndex
        thirtyOneState != null -> thirtyOneState!!.activeSeatIndex
        cuckooState != null -> cuckooState!!.activeSeatIndex
        golfState != null -> golfState!!.activeSeatIndex
        sevensState != null -> sevensState!!.activeSeatIndex
        cribbageState != null -> cribbageState!!.activeSeatIndex
        ninetyNineState != null -> ninetyNineState!!.activeSeatIndex
        else -> 0
    }

    private fun scoreCompendiumDeal(
        contract: CompendiumContract,
        trick: TrickTakingDealState?,
        sevens: SevensDealState?
    ): Map<Int, Int> {
        val seatIndices = seats.map { it.seatIndex }
        if (contract.delegateFamilyId == LayoutAddingEngine.FAMILY_ID && sevens != null) {
            val payouts = contract.placementPayouts.ifEmpty { listOf(45, 20, 5, -5) }
            val order = seatIndices.sortedWith(
                compareBy<Int> { if (it == sevens.winnerSeat) 0 else 1 }
                    .thenBy { sevens.hands[it]?.size ?: 0 }
            )
            return order.mapIndexed { idx, seat -> seat to (payouts.getOrNull(idx) ?: -5) }.toMap()
        }
        if (trick == null) return seatIndices.associateWith { 0 }
        val isKing = preset.id == "king" || preset.id == "king-rifki-turkish"
        return when {
            contract.id == "no-tricks" -> seatIndices.associateWith { s -> contract.baseMultiplier * (trick.tricksWon[s] ?: 0) }
            contract.id == "no-hearts" -> seatIndices.associateWith { s ->
                trick.capturedCards[s].orEmpty()
                    .filter { it.suit == "HEARTS" }
                    .sumOf { if (!isKing && it.rank == 14) -6 else contract.baseMultiplier }
            }
            contract.id == "no-men" -> seatIndices.associateWith { s ->
                contract.baseMultiplier * trick.capturedCards[s].orEmpty().count { it.rank == 11 || it.rank == 13 }
            }
            contract.id == "no-diamonds" -> seatIndices.associateWith { s ->
                contract.baseMultiplier * trick.capturedCards[s].orEmpty().count { it.suit == "DIAMONDS" }
            }
            contract.id == "no-queens" -> seatIndices.associateWith { s ->
                contract.baseMultiplier * trick.capturedCards[s].orEmpty().count { it.rank == 12 }
            }
            contract.id == "no-king-hearts" -> seatIndices.associateWith { s ->
                if (trick.capturedCards[s].orEmpty().any { it.suit == "HEARTS" && it.rank == 13 }) contract.baseMultiplier else 0
            }
            contract.id == "no-last-two" -> {
                val scores = seatIndices.associateWith { 0 }.toMutableMap()
                val order = trick.trickWinnerOrder
                if (order.size >= 2) {
                    val secondLast = order[order.size - 2]
                    scores[secondLast] = (scores[secondLast] ?: 0) + contract.baseMultiplier
                }
                if (order.isNotEmpty()) {
                    val last = order.last()
                    val lastPen = if (isKing) contract.baseMultiplier else contract.baseMultiplier * 2
                    scores[last] = (scores[last] ?: 0) + lastPen
                }
                scores
            }
            contract.id == "trumps" || contract.id.startsWith("trumps-") ->
                seatIndices.associateWith { s -> contract.baseMultiplier * (trick.tricksWon[s] ?: 0) }
            else -> TrickTakingEngine.scoreDeal(trick)
        }
    }

    private fun finalizeDealIfComplete() {
        if (!isDealComplete() || dealScored) return
        dealScored = true
        val rawDeltas: Map<Int, Int> = when {
            game != null -> settleGame(game!!)
            compendiumState != null && compendiumState!!.activeContract != null ->
                scoreCompendiumDeal(compendiumState!!.activeContract!!, trickState, sevensState)
            trickState != null -> {
                val baseScores = TrickTakingEngine.scoreDeal(trickState!!).toMutableMap()
                if (preset.id == "spades" && seats.size == 4) {
                    val newBags = TrickTakingEngine.computeSpadesPartnershipBags(trickState!!)
                    for ((teamIdx, teamSeats) in listOf(0 to listOf(0, 2), 1 to listOf(1, 3))) {
                        val updatedBags = (spadesBagsByTeam[teamIdx] ?: 0) + (newBags[teamIdx] ?: 0)
                        var remaining = updatedBags
                        while (remaining >= 10) {
                            remaining -= 10
                            for (s in teamSeats) {
                                baseScores[s] = (baseScores[s] ?: 0) - 50
                            }
                            logKey("sandbagPenaltyFormat", if (teamIdx == 0) "Team A" else "Team B")
                        }
                        spadesBagsByTeam[teamIdx] = remaining
                    }
                }
                baseScores
            }
            blackjackState != null -> {
                val netDeltas = BlackjackTableSubEngine.settleNetDeltas(blackjackState!!)
                if (usesPersistentChips()) {
                    val mode = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
                    for (seat in seats) {
                        val delta = netDeltas[seat.seatIndex] ?: 0L
                        val nextStack = ((seatChipStacks[seat.seatIndex] ?: 0L) + delta).coerceAtLeast(0L)
                        seatChipStacks[seat.seatIndex] = nextStack
                        cumulativeScores[seat.seatIndex] = nextStack.toInt()
                        if (nextStack <= 0L && mode == "ELIMINATE") eliminatedSeats += seat.seatIndex
                    }
                }
                netDeltas.mapValues { it.value.toInt() }
            }
            trucoState != null -> TrucoTableSubEngine.totalDealScores(trucoState!!)
            pokerState != null -> {
                val st = pokerState!!
                val payouts = PokerVyingEngine.settlePots(st)
                if (usesPersistentChips()) {
                    val netMap = linkedMapOf<Int, Int>()
                    val mode = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
                    for (seat in seats) {
                        val ps = st.seats[seat.seatIndex]
                        if (ps != null) {
                            val newStack = ps.stack + (payouts[seat.seatIndex] ?: 0L)
                            val startStack = dealStartChipStacks[seat.seatIndex] ?: (ps.stack + ps.totalCommitted)
                            seatChipStacks[seat.seatIndex] = newStack
                            cumulativeScores[seat.seatIndex] = newStack.toInt()
                            netMap[seat.seatIndex] = (newStack - startStack).toInt()
                            if (newStack <= 0L && mode == "ELIMINATE") {
                                if (eliminatedSeats.add(seat.seatIndex)) {
                                    logKey("bustedOutFormat", LogArg.Seat(seat.seatIndex))
                                }
                            }
                        } else {
                            netMap[seat.seatIndex] = 0
                        }
                    }
                    if (mode == "ELIMINATE") {
                        val survivors = seats.filter { it.seatIndex !in eliminatedSeats && (seatChipStacks[it.seatIndex] ?: 0L) > 0L }
                        if (survivors.size == 1) {
                            matchChampionSeat = survivors.single().seatIndex
                        }
                    }
                    netMap
                } else {
                    payouts.mapValues { it.value.toInt() }
                }
            }
            matchingState != null -> mapOf((matchingState!!.winnerSeat ?: 0) to 1)
            durakState != null -> seats.associate { s -> s.seatIndex to if (s.seatIndex == durakState!!.loserSeat) -1 else 1 }
            climbingState != null -> mapOf((climbingState!!.finishOrder.firstOrNull() ?: 0) to 1)
            fishingState != null -> FishingEngine.scoreDeal(fishingState!!)
            speedState != null -> mapOf((speedState!!.winnerSeat ?: 0) to 1)
            warState != null -> mapOf((warState!!.winnerSeat ?: 0) to 1)
            ratscrewState != null -> mapOf((ratscrewState!!.winnerSeat ?: 0) to 1)
            rummyState != null -> RummyMeldingEngine.scoreDeal(rummyState!!)
            cheatState != null -> mapOf((cheatState!!.winnerSeat ?: 0) to 1)
            goFishState != null -> GoFishSubEngine.scoreDeal(goFishState!!)
            thirtyOneState != null -> ThirtyOneSubEngine.scoreDeal(thirtyOneState!!)
            cuckooState != null -> CuckooSubEngine.scoreDeal(cuckooState!!)
            golfState != null -> MemoryGridEngine.scoreGolfDeal(golfState!!)
            sevensState != null -> SevensSubEngine.scoreDeal(sevensState!!)
            cribbageState != null -> CribbageSubEngine.totalDealScores(cribbageState!!)
            ninetyNineState != null -> mapOf((ninetyNineState!!.winnerSeat ?: 0) to 1)
            else -> emptyMap()
        }
        val usesPersistentBetting = (pokerState != null || blackjackState != null || game != null) && usesPersistentChips()
        val deltas: Map<Int, Int> = if (compendiumState != null) {
            val prevComp = compendiumState!!
            dealStartScores = seats.associate { it.seatIndex to (prevComp.cumulativeScores[it.seatIndex] ?: 0) }
            val nextComp = CompendiumEngine.recordDealScores(prevComp, rawDeltas)
            compendiumState = nextComp
            val effective = linkedMapOf<Int, Int>()
            for (seat in seats) {
                val prevTotal = prevComp.cumulativeScores[seat.seatIndex] ?: 0
                val nextTotal = nextComp.cumulativeScores[seat.seatIndex] ?: prevTotal
                cumulativeScores[seat.seatIndex] = nextTotal
                effective[seat.seatIndex] = nextTotal - prevTotal
            }
            effective
        } else {
            if (!usesPersistentBetting) {
                dealStartScores = seats.associate { it.seatIndex to (cumulativeScores[it.seatIndex] ?: 0) }
                val scored = if (game != null) applyMatchRules(rawDeltas) else rawDeltas
                for ((seat, delta) in scored) {
                    cumulativeScores[seat] = (cumulativeScores[seat] ?: 0) + delta
                }
                scored
            } else rawDeltas
        }

        val unitLabel = when {
            game != null -> if (usesPersistentChips() || game!!.unit == "chips") "Play-Chips" else game!!.unit
            pokerState != null || blackjackState != null -> "Play-Chips"
            matchingState != null || durakState != null || climbingState != null || speedState != null ||
                warState != null || ratscrewState != null || cheatState != null || ninetyNineState != null -> "wins"
            else -> "pts"
        }
        val lowerIsBetter = isLowerScoreBetter

        // Check Target-Score Match Victory (Cribbage 121, Spades 500, Hearts 100, Euchre 10, Gin 100, Truco 15)
        val target = computeTargetMatchScore()
        // A game that decided the Match by its own order, such as High before Low, goes before the totals.
        val gameChampions = game?.champions.orEmpty()
        if (gameChampions.isNotEmpty()) {
            if (matchVictory == null && matchChampionSeat == null) matchVictory = victory(gameChampions, unitLabel)
        } else if (target != null && matchVictory == null) {
            val sides = matchSides()
            val totals = sides.map { sideScore(it) }
            if (totals.any { it >= target }) {
                val best = if (lowerIsBetter) totals.min() else totals.max()
                val winners = sides.filterIndexed { i, _ -> totals[i] == best }
                val skunkMult = if (cribbageState != null) {
                    LayoutAddingEngine.cribbageSkunkMultiplier(best, totals.filter { it != best }.maxOrNull() ?: 0, ruleset)
                } else 1
                matchVictory = victory(winners.map { it.first() }, unitLabel, skunkMult)
            }
        }

        if (matchVictory == null && matchChampionSeat == null && game != null) {
            val g = game!!
            MatchRules.ending(ruleset, dealNumber, seats.map { cumulativeScores[it.seatIndex] ?: 0 }, lowerIsBetter, target, g.teams)?.let { end ->
                logKey(if (end.byMercy) "mercyRuleFormat" else "dealLimitFormat", LogArg.Seat(end.winner), dealNumber)
                matchVictory = victory(listOf(end.winner), unitLabel)
            }
        }

        // Golf rounds are played over nine Deals ("holes"): the lowest cumulative score after the ninth wins the match.
        if (matchVictory == null && golfState != null && preset.id in MemoryGridEngine.NINE_HOLE_PRESET_IDS &&
            dealNumber >= ruleset.intRule("matchDeals", 9)
        ) {
            val best = cumulativeScores.values.min()
            matchVictory = victory(cumulativeScores.filterValues { it == best }.keys.sorted(), unitLabel)
        }

        val seatDeltas = seats.associate { it.seatIndex to (deltas[it.seatIndex] ?: 0) }
        val winningDelta = if (lowerIsBetter) {
            seatDeltas.values.minOrNull() ?: 0
        } else {
            seatDeltas.values.maxOrNull() ?: 0
        }
        // Against the house everybody may lose their stake, and the smallest loss is no win.
        val houseWon = usesPersistentChips() && winningDelta <= 0 && seatDeltas.values.any { it < 0 }
        val winnerSeats = if (houseWon) emptyList() else seats.filter { (seatDeltas[it.seatIndex] ?: 0) == winningDelta }
        val signedWinDelta = when {
            winningDelta > 0 -> "+$winningDelta"
            else -> winningDelta.toString()
        }
        val champion = matchChampionSeat
        val victory = matchVictory
        val unitArg = LogArg.ResultUnit(unitLabel)
        // Games such as Old Maid single out who lost: everyone else comes away alike, without points to show for it.
        val loneLoser = seats.singleOrNull { it !in winnerSeats }?.seatIndex?.takeIf { loser ->
            seats.size > 2 && (winningDelta == 0 || unitLabel == "wins" || (seatDeltas[loser] ?: 0) < 0)
        }
        val headlineLogEntry: LogEntry = when {
            victory != null -> LogEntry.MatchVictory(victory)
            champion != null -> LogEntry.Keyed("logs", "wonTableFormat", listOf(LogArg.Seat(champion)))
            houseWon -> LogEntry.Keyed("logs", "nobodyWonDealFormat", listOf(LogArg.Literal(dealNumber)))
            winnerSeats.size == 1 -> {
                val w = winnerSeats.first()
                LogEntry.Keyed(
                    "logs",
                    "wonDealFormat",
                    listOf(LogArg.Seat(w.seatIndex), LogArg.Literal(dealNumber), LogArg.Literal(signedWinDelta), unitArg)
                )
            }
            loneLoser != null -> LogEntry.Keyed(
                "logs", "lostDealFormat", listOf(LogArg.Seat(loneLoser), LogArg.Literal(dealNumber))
            )
            winnerSeats.size in 2 until seats.size -> {
                val names = winnerSeats.joinToString(" & ") { codedSeat(it.seatIndex) }
                LogEntry.Keyed(
                    "logs",
                    "tiedDealFormat",
                    listOf(LogArg.Literal(names), LogArg.Literal(dealNumber), LogArg.Literal(signedWinDelta), unitArg)
                )
            }
            else -> LogEntry.Keyed(
                "logs",
                "finishedDealFormat",
                listOf(LogArg.Literal(dealNumber), LogArg.Literal(signedWinDelta), unitArg)
            )
        }
        val headline = renderLogEntry(headlineLogEntry, localeTag)
        val decided = game?.decidingCards()
        val played = lastPlay.takeIf { decided == null }
        val boardCards: List<Card> = when {
            decided != null -> decided[0].second
            played != null -> played.second
            game != null -> if (usesPersistentChips()) publicTable(game!!).filterNot { TableGame.isFaceDown(it) } else emptyList()
            pokerState != null -> pokerState!!.communityCards
            blackjackState != null -> blackjackState!!.dealerCards
            cribbageState != null -> listOfNotNull(cribbageState!!.starter)
            else -> emptyList()
        }
        val boardLabel: String? = when {
            decided != null -> gameText(CodedText.LOCALE).render(decided[0].first)
            played != null -> played.first
            pokerState != null && pokerState!!.communityCards.isNotEmpty() -> codedEvent("communityBoard")
            blackjackState != null -> {
                val dTot = BlackjackTableSubEngine.evaluateTotal(blackjackState!!.dealerCards).first
                "Dealer Hand ($dTot${if (dTot > 21) " — Bust" else ""})"
            }
            cribbageState?.starter != null -> codedEvent("starterCard")
            else -> null
        }
        val extraCards: List<Card> = when {
            decided != null -> decided.getOrNull(1)?.second.orEmpty()
            cribbageState != null -> cribbageState!!.crib
            else -> emptyList()
        }
        val extraCardsLabel: String? = decided?.getOrNull(1)?.let { gameText(CodedText.LOCALE).render(it.first) } ?: cribbageState?.let { st ->
            if (st.crib.size == 4 && st.starter != null) {
                val cribPts = LayoutAddingEngine.scoreCribbageHand(st.crib, st.starter, isCrib = true)
                codedEvent("cribOfScoreFormat", codedSeat(st.dealerSeat), cribPts)
            } else if (st.crib.isNotEmpty()) {
                codedEvent("cribOfFormat", codedSeat(st.dealerSeat))
            } else null
        }

        val rows = seats.map { seat ->
            val d = seatDeltas[seat.seatIndex] ?: 0
            val (revealed, handDesc) = revealedCardsAndNoteForSeat(seat.seatIndex)
            val netProfitValue = if (usesPersistentChips()) {
                (seatChipStacks[seat.seatIndex] ?: 0L) - totalDebtForSeat(seat.seatIndex)
            } else null
            DealSeatSummary(
                seatIndex = seat.seatIndex,
                displayName = seat.displayName,
                isAi = seat.isAi,
                dealDelta = d,
                newTotal = cumulativeScores[seat.seatIndex] ?: 0,
                // Nobody won a Deal that left everyone level.
                isWinner = winnerSeats.size < seats.size && seat in winnerSeats,
                revealedCards = revealed,
                handDescription = handDesc,
                netProfit = netProfitValue
            )
        }.let { list ->
            if (lowerIsBetter) list.sortedWith(compareBy<DealSeatSummary> { it.dealDelta }.thenBy { it.newTotal })
            else list.sortedWith(compareByDescending<DealSeatSummary> { it.dealDelta }.thenByDescending { it.newTotal })
        }
        lastDealHeadlineLog = headlineLogEntry
        lastDealSummary = DealSummary(
            dealNumber = dealNumber,
            headline = headline,
            unitLabel = unitLabel,
            rows = rows,
            boardCards = boardCards,
            boardLabel = boardLabel,
            extraCards = extraCards,
            extraCardsLabel = extraCardsLabel
        )
        if (dealScoreLedger.none { it.dealNumber == dealNumber }) {
            dealScoreLedger += DealScoreEntry(
                dealNumber = dealNumber,
                deltasBySeat = seatDeltas,
                totalsBySeat = cumulativeScores.toMap()
            )
        }
        eventLog += headlineLogEntry
    }

    /** The points of a finished [game] Deal after the house rules about the whole Match. */
    private fun applyMatchRules(raw: Map<Int, Int>): Map<Int, Int> {
        val points = seats.map { raw[it.seatIndex] ?: 0 }
        val scored = MatchRules.settle(ruleset, dealNumber, seats.map { cumulativeScores[it.seatIndex] ?: 0 }, points, isLowerScoreBetter)
        val golden = if (MatchRules.isGolden(ruleset, dealNumber)) 2 else 1
        if (golden == 2 && points.any { it != 0 }) logKey("goldenDealScored")
        for (seat in seats) {
            val change = scored[seat.seatIndex] - points[seat.seatIndex] * golden
            if (change != 0) logKey(if (change > 0) "catchUpGainFormat" else "catchUpReliefFormat", LogArg.Seat(seat.seatIndex), kotlin.math.abs(change))
        }
        return seats.associate { it.seatIndex to scored[it.seatIndex] }
    }

    /** Who plays for one Match score: the partnerships, or every Seat alone. */
    private fun matchSides(): List<List<Int>> = when {
        !isPartnershipTable() -> seats.map { listOf(it.seatIndex) }
        else -> game?.teams ?: listOf(listOf(0, 2), listOf(1, 3))
    }

    /** Partners of a [game] each carry their side's score; at the older tables a side adds its members up. */
    private fun sideScore(side: List<Int>): Int =
        if (game != null) cumulativeScores[side.first()] ?: 0 else side.sumOf { cumulativeScores[it] ?: 0 }

    /** The Match goes to [winners], and to the partners of each of them. */
    private fun victory(winners: List<Int>, unit: String, skunkMultiplier: Int = 1): MatchVictoryRecord {
        val sides = matchSides()
        val won = winners.map { w -> sides.indexOfFirst { w in it } }.distinct()
        return MatchVictoryRecord(
            winnerSeats = won.flatMap { sides[it] },
            winnerTeamNames = if (isPartnershipTable()) computePartnershipScores(CodedText.LOCALE).let { names -> won.map { names[it].first } } else emptyList(),
            score = sideScore(sides[won.first()]),
            unitKey = unit,
            skunkMultiplier = skunkMultiplier
        )
    }

    /** Applies a finished [game] Deal to stacks or carries, and returns each Seat's change. */
    private fun settleGame(g: TableGame): Map<Int, Int> {
        gameCarry = g.carryOut()
        val deltas = seats.associate { it.seatIndex to g.points[it.seatIndex] }
        if (usesPersistentChips()) {
            val mode = ruleset.stringRule("bankruptcyMode", "UNLIMITED_REBUY")
            for ((seat, delta) in deltas) {
                val stack = ((seatChipStacks[seat] ?: 0L) + delta).coerceAtLeast(0L)
                seatChipStacks[seat] = stack
                cumulativeScores[seat] = stack.toInt()
                if (stack <= 0L && mode == "ELIMINATE" && eliminatedSeats.add(seat)) logKey("bustedOutFormat", LogArg.Seat(seat))
            }
            val survivors = seats.filter { it.seatIndex !in eliminatedSeats }
            if (mode == "ELIMINATE" && survivors.size == 1) matchChampionSeat = survivors.single().seatIndex
        }
        return deltas
    }

    /** The cards a finished Deal shows for a Seat, and a note on them as [CodedText]. */
    private fun revealedCardsAndNoteForSeat(seatIndex: Int): Pair<List<Card>, String?> = when {
        game != null -> game!!.reveal(seatIndex).let { (cards, note) -> cards to (note ?: game!!.tally(seatIndex))?.let { gameText(CodedText.LOCALE).render(it) } }
        blackjackState != null -> {
            val sh = blackjackState!!.seatHands[seatIndex].orEmpty()
            val cards = sh.flatMap { it.cards }
            val desc = sh.joinToString(" | ") { h ->
                val tot = BlackjackTableSubEngine.evaluateTotal(h.cards).first
                when {
                    h.surrendered -> "Surrendered"
                    h.busted -> "Bust ($tot)"
                    BlackjackTableSubEngine.isNaturalBlackjack(h.cards) && sh.size == 1 -> "Natural Blackjack (21)"
                    else -> "Total: $tot"
                }
            }.takeIf { it.isNotBlank() }
            cards to desc
        }
        trucoState != null -> {
            val st = trucoState!!
            val wonTricks = st.trickWinners.count { it == seatIndex }
            val bonus = st.bonusPointsBySeat[seatIndex] ?: 0
            val label = buildString {
                append(if (wonTricks == 1) "$wonTricks trick won" else "$wonTricks tricks won")
                if (bonus > 0) append(" • +$bonus Envido")
            }
            st.hands[seatIndex].orEmpty() to label
        }
        pokerState != null -> {
            val st = pokerState!!
            val ps = st.seats[seatIndex]
            val showdownReached = st.activeUnfoldedSeats.size > 1
            val debt = if (usesPersistentChips()) totalDebtForSeat(seatIndex) else 0L
            val elim = seatIndex in eliminatedSeats
            val suffix = buildString {
                if (elim) append(" • ${codedEvent("eliminated")}")
                if (debt > 0L) append(" • ${codedEvent("debtFormat", debt)}")
            }
            when {
                ps == null -> emptyList<Card>() to (if (elim) codedEvent("eliminated") else null)
                ps.folded -> ps.upCards to ("${codedEvent("foldedHidden")}$suffix")
                !showdownReached -> ps.upCards to ("${codedEvent("wonUncontested")}$suffix")
                else -> {
                    val allPrivateAndUp = ps.holeCards + ps.upCards
                    val desc = runCatching {
                        codedHandName(PokerVyingEngine.evaluateHand(allPrivateAndUp, st.communityCards, ruleset))
                    }.getOrNull()
                    val full = listOfNotNull(desc, suffix.removePrefix(" • ").takeIf { it.isNotBlank() }).joinToString(" • ").takeIf { it.isNotBlank() }
                    allPrivateAndUp to full
                }
            }
        }
        durakState != null -> {
            val st = durakState!!
            val h = st.hands[seatIndex].orEmpty()
            h to if (seatIndex == st.loserSeat) "Durak (left with ${h.size} cards)" else "Escaped!"
        }
        rummyState != null -> {
            val h = rummyState!!.hands[seatIndex].orEmpty()
            val dw = RummyMeldingEngine.estimateDeadwood(h, ruleset)
            h to if (h.isEmpty() || dw == 0) "Gin! (0 deadwood)" else "Deadwood: $dw pts"
        }
        thirtyOneState != null -> {
            val h = thirtyOneState!!.hands[seatIndex].orEmpty()
            val score = if (h.isNotEmpty()) ThirtyOneSubEngine.evaluateHand(h, ruleset) else 0.0
            h to "Hand: $score"
        }
        golfState != null -> {
            val g = golfState!!.grids[seatIndex].orEmpty()
            g to "Grid revealed"
        }
        cheatState != null -> cheatState!!.hands[seatIndex].orEmpty() to null
        cuckooState != null -> {
            val c = cuckooState!!.cards[seatIndex]
            listOfNotNull(c) to c?.displayName
        }
        cribbageState != null -> {
            val st = cribbageState!!
            val orig = st.originalFourCardHands[seatIndex].orEmpty().ifEmpty { st.hands[seatIndex].orEmpty() }
            val showPts = st.showScores[seatIndex] ?: 0
            orig to codedEvent("showPointsFormat", showPts)
        }
        trickState != null -> {
            val st = trickState!!
            val won = st.tricksWon[seatIndex] ?: 0
            val bid = st.bids[seatIndex]
            val label = if (bid != null) "Won $won / Bid $bid" else "$won tricks won"
            emptyList<Card>() to label
        }
        fishingState != null -> {
            val st = fishingState!!
            val cap = st.captured[seatIndex].orEmpty()
            val sw = st.sweeps[seatIndex] ?: 0
            val label = buildString {
                append("${cap.size} captured")
                if (sw > 0) append(if (sw == 1) " • $sw sweep" else " • $sw sweeps")
            }
            cap.take(6) to label
        }
        else -> emptyList<Card>() to null
    }

    /** A poker hand's name as [CodedText]: its category, or the ranking system's own name for it. */
    private fun codedHandName(hand: EvaluatedHand): String = when {
        hand.description == hand.category.label -> GameplayLocalization.text("games", "poker${hand.category.name}", CodedText.LOCALE)
        hand.description == "Lowball" -> codedEvent("lowball")
        hand.description.endsWith("-Card Badugi") ->
            codedEvent("badugiFormat", hand.description.substringBefore('-').toInt())
        else -> hand.description
    }

    /**
     * A new Deal starts on this screen. Whoever holds the device may not be the one who opens, so in
     * Pass-and-Play the opener confirms the handoff before their hand appears, as on any other turn.
     */
    private fun showOpeningHand() {
        awaitingHandoffSeat = null
        // A rematch starts at Deal 1 too, but whoever ended the last match still holds the device.
        val holder = if (dealNumber <= 1 && matchRound == 0) seats.firstOrNull { isScreenSeat(it.seatIndex) }?.seatIndex else lastHumanSeatViewed
        lastHumanSeatViewed = screenSeatOr(if (playMode == PlayMode.PASS_AND_PLAY && holder != null) holder else activeSeatIndex())
        updatePrivacyHandoffIfNeeded()
    }

    private fun updatePrivacyHandoffIfNeeded() {
        if (playMode != PlayMode.PASS_AND_PLAY || isDealComplete()) {
            awaitingHandoffSeat = null
            return
        }
        val active = activeSeatIndex()
        if (isScreenSeat(active) && active != lastHumanSeatViewed) {
            awaitingHandoffSeat = active
        }
    }

    private fun applyFishingPlay(
        prev: FishingDealState,
        seatIndex: Int,
        card: Card,
        chosenTableCapture: List<Card>
    ) {
        val next = FishingEngine.playTurn(prev, seatIndex, card, chosenTableCapture = chosenTableCapture)
        fishingState = next
        if (chosenTableCapture.isNotEmpty()) {
            logKey(
                "capturedCardsFormat",
                LogArg.Seat(seatIndex),
                card.displayName,
                chosenTableCapture.joinToString(" + ") { it.displayName }
            )
        } else {
            logKey("playedCardFormat", LogArg.Seat(seatIndex), card.displayName)
        }
        val gained = (next.captured[seatIndex]?.size ?: 0) - (prev.captured[seatIndex]?.size ?: 0)
        if (next.tablePool.isEmpty() && gained > 0 && !next.isDealComplete) {
            emitPopup(
                title = "Sweep by ${seatName(seatIndex)}!",
                detail = "Cleared the table and captured $gained cards."
            )
        } else if (next.awaitingKoiKoiDecisionForSeat == seatIndex) {
            emitPopup(
                title = "Yaku Completed!",
                detail = "${seatName(seatIndex)} can call Koi-Koi or Stop & Score."
            )
        }
    }

    private fun clearStates() {
        trickBiddingState = null; heartsPassState = null; trickState = null; pokerState = null
        blackjackState = null; trucoState = null; matchingState = null; pendingWildCard = null
        pendingSevenSwap = null; durakState = null; climbingState = null; fishingState = null
        pendingFishingCapture = null; ratscrewState = null; speedState = null; warState = null; rummyState = null
        cheatState = null; goFishState = null; game = null; gamePicks.clear(); golfState = null; thirtyOneState = null; cuckooState = null
        ninetyNineState = null; pendingNinetyNineChoice = null; sevensState = null; cribbageState = null
        pendingCompendiumDeck = emptyList()
    }

    private fun seatName(seatIndex: Int): String =
        seats.firstOrNull { it.seatIndex == seatIndex }?.displayName ?: "Seat $seatIndex"

    /** The Player's name in a text for [loc]; in [CodedText] it is the Seat, whose name the receiver knows. */
    private fun seatName(seatIndex: Int, loc: String): String =
        if (loc == CodedText.LOCALE) CodedText.seat(seatIndex) else seatName(seatIndex)

    private fun log(entry: String) {
        eventLog += LogEntry.Raw(entry)
    }

    /** Logs that [seatIndex] played [card], which the result of the Deal shows if nothing follows it. */
    private fun logPlay(key: String, seatIndex: Int, card: Card, vararg more: Any) {
        logKey(key, LogArg.Seat(seatIndex), card.displayName, *more)
        lastPlay = codedLog(key, codedSeat(seatIndex), card.displayName, *more) to listOf(card)
    }

    private fun logKey(key: String, vararg args: Any, section: String = "logs") {
        eventLog += LogEntry.Keyed(
            section = section,
            key = key,
            args = args.map { arg -> if (arg is LogArg) arg else LogArg.Literal(arg) }
        )
    }

    private fun resolveResultUnit(canonicalUnit: String, loc: String): String = when (canonicalUnit) {
        "Play-Chips" -> GameplayLocalization.tableUi("unitChips", loc)
        "wins" -> GameplayLocalization.tableUi("unitWins", loc)
        "pts" -> GameplayLocalization.tableUi("unitPtsShort", loc)
        else -> canonicalUnit
    }

    private fun formatMatchVictory(record: MatchVictoryRecord, loc: String): String {
        val winnerLabel = (record.winnerTeamNames.map { shown(it, loc) }.ifEmpty { record.winnerSeats.map { seatName(it, loc) } }).joinToString(" & ")
        val unitText = resolveResultUnit(record.unitKey, loc)
        val key = when (record.skunkMultiplier) {
            4 -> "matchVictoryDoubleSkunkFormat"
            2 -> "matchVictorySkunkFormat"
            else -> "matchVictoryFormat"
        }
        return GameplayLocalization.log(key, loc, winnerLabel, record.score, unitText)
    }

    private fun formatTrucoCallName(currentLevel: Int, loc: String): String = when (currentLevel) {
        1 -> GameplayLocalization.action("trucoCallTruco", loc)
        2 -> GameplayLocalization.action("trucoCallRetruco", loc)
        3 -> GameplayLocalization.action("trucoCallValeCuatro", loc)
        else -> GameplayLocalization.action("trucoCallValeCuatroMax", loc)
    }

    private fun resolvePassDirection(canonicalDirection: String, loc: String): String = when (canonicalDirection) {
        "Left" -> GameplayLocalization.tableUi("passDirectionLeft", loc)
        "Right" -> GameplayLocalization.tableUi("passDirectionRight", loc)
        "Across" -> GameplayLocalization.tableUi("passDirectionAcross", loc)
        else -> canonicalDirection
    }

    private fun resolveCompendiumContract(contractId: String, fallback: String, loc: String): String = when {
        contractId == "no-tricks" -> GameplayLocalization.tableUi("contractNoTricks", loc)
        contractId == "no-hearts" -> GameplayLocalization.tableUi("contractNoHearts", loc)
        contractId == "no-diamonds" -> GameplayLocalization.tableUi("contractNoDiamonds", loc)
        contractId == "no-queens" -> GameplayLocalization.tableUi("contractNoQueens", loc)
        contractId == "no-men" -> GameplayLocalization.tableUi("contractNoMen", loc)
        contractId == "no-king-hearts" -> GameplayLocalization.tableUi("contractNoKingHearts", loc)
        contractId == "no-last-two" -> GameplayLocalization.tableUi("contractNoLastTwo", loc)
        contractId == "trumps" -> GameplayLocalization.tableUi("contractTrumps", loc)
        contractId.startsWith("trumps-") -> {
            val round = contractId.removePrefix("trumps-").toIntOrNull()
            if (round != null) GameplayLocalization.tableUi("contractTrumpsRoundFormat", loc, round) else fallback
        }
        contractId == "domino-sevens" -> GameplayLocalization.tableUi("contractDominoSevens", loc)
        contractId == "trix" -> GameplayLocalization.tableUi("contractTrix", loc)
        else -> fallback
    }

    private fun resolveLogArg(arg: LogArg, loc: String): Any = when (arg) {
        is LogArg.Literal -> if (arg.value is String) shown(arg.value, loc) else arg.value
        is LogArg.Seat -> seatName(arg.seatIndex, loc)
        is LogArg.Suit -> displaySuitInBanner(arg.suitId, loc)
        is LogArg.Preset -> if (loc == CodedText.LOCALE) CodedText.preset(arg.presetId)
        else CatalogLocalizationRegistry.resolvePreset(arg.presetId, loc)?.displayName ?: arg.fallback
        is LogArg.ActionKey -> GameplayLocalization.action(arg.key, loc)
        is LogArg.ResultUnit -> resolveResultUnit(arg.canonicalUnit, loc)
        is LogArg.PassDirection -> resolvePassDirection(arg.canonicalDirection, loc)
        is LogArg.CompendiumContractName -> resolveCompendiumContract(arg.contractId, arg.fallback, loc)
    }

    private fun formatGoFishEvent(event: GoFishEvent, loc: String): String = when (event) {
        is GoFishEvent.HandedCards -> {
            var msg = GameplayLocalization.log(
                "goFishHandedFormat",
                loc,
                seatName(event.targetSeat, loc),
                seatName(event.askerSeat, loc),
                event.count,
                GoFishSubEngine.rankLabel(event.rank)
            )
            if (event.bookedRanks.isNotEmpty()) {
                val booksText = event.bookedRanks.joinToString(", ") { GoFishSubEngine.rankLabel(it) }
                msg = GameplayLocalization.log("goFishBooksSuffixFormat", loc, msg, booksText)
            }
            when {
                event.asksAgain -> GameplayLocalization.log("goFishAsksAgainFormat", loc, msg, seatName(event.askerSeat, loc))
                event.nextSeat != null -> GameplayLocalization.log("goFishNextUpFormat", loc, msg, seatName(event.nextSeat, loc))
                else -> msg
            }
        }
        is GoFishEvent.Fished -> {
            val prefix = if (event.targetSeat != null && event.wantedRank != null) {
                GameplayLocalization.log(
                    "goFishSaysFormat",
                    loc,
                    seatName(event.targetSeat, loc),
                    GoFishSubEngine.rankLabel(event.wantedRank)
                )
            } else {
                GameplayLocalization.log("goFishNoOneToAskFormat", loc, seatName(event.askerSeat, loc))
            }
            if (event.stockEmpty) {
                GameplayLocalization.log("goFishStockEmptyFormat", loc, prefix)
            } else {
                var msg = when {
                    event.luckyDraw && event.goesAgain && event.drawnRank != null -> GameplayLocalization.log(
                        "goFishFishesAgainFormat",
                        loc,
                        prefix,
                        seatName(event.askerSeat, loc),
                        GoFishSubEngine.rankLabel(event.drawnRank)
                    )
                    event.luckyDraw && event.drawnRank != null -> GameplayLocalization.log(
                        "goFishFishesWantedFormat",
                        loc,
                        prefix,
                        seatName(event.askerSeat, loc),
                        GoFishSubEngine.rankLabel(event.drawnRank)
                    )
                    else -> GameplayLocalization.log("goFishFishesFormat", loc, prefix, seatName(event.askerSeat, loc))
                }
                if (event.bookedRanks.isNotEmpty()) {
                    val booksText = event.bookedRanks.joinToString(", ") { GoFishSubEngine.rankLabel(it) }
                    msg = GameplayLocalization.log("goFishBooksSuffixFormat", loc, msg, booksText)
                }
                msg
            }
        }
    }

    private fun formatTrucoEvent(seatIndex: Int?, event: TrucoEvent, loc: String): String = when (event) {
        is TrucoEvent.TrickWon ->
            GameplayLocalization.log("trucoTrickWonFormat", loc, seatName(event.winnerSeat, loc), event.trickNumber)
        is TrucoEvent.TrickTied ->
            GameplayLocalization.log("trucoTrickTiedFormat", loc, event.trickNumber)
        is TrucoEvent.EnvidoCalled ->
            GameplayLocalization.log("trucoEnvidoCalledFormat", loc, seatName(seatIndex ?: event.actorSeat, loc))
        is TrucoEvent.TrucoRaised -> GameplayLocalization.log(
            "trucoRaiseCalledFormat",
            loc,
            seatName(seatIndex ?: event.actorSeat, loc),
            formatTrucoCallName(event.currentLevel, loc)
        )
        is TrucoEvent.EnvidoAccepted -> GameplayLocalization.log(
            "trucoEnvidoWonFormat",
            loc,
            seatName(seatIndex ?: event.actorSeat, loc),
            seatName(event.winnerSeat, loc),
            event.score
        )
        is TrucoEvent.EnvidoDeclined ->
            GameplayLocalization.log("trucoEnvidoDeclinedFormat", loc, seatName(seatIndex ?: event.actorSeat, loc))
        is TrucoEvent.TrucoAccepted ->
            GameplayLocalization.log("trucoAcceptedFormat", loc, seatName(seatIndex ?: event.actorSeat, loc), event.newLevel)
        is TrucoEvent.TrucoDeclined ->
            GameplayLocalization.log("trucoDeclinedFormat", loc, seatName(seatIndex ?: event.actorSeat, loc), event.points)
    }

    private fun formatWarEvent(@Suppress("UNUSED_PARAMETER") seatIndex: Int, event: WarEvent, loc: String): String =
        when (event) {
            is WarEvent.BankBoughtCenter -> GameplayLocalization.log(
                "warBankBoughtCenterFormat",
                loc,
                seatName(event.seatIndex, loc),
                event.spentCode,
                event.count
            )
            is WarEvent.BankBoughtOpponent -> GameplayLocalization.log(
                "warBankBoughtPeerFormat",
                loc,
                seatName(event.seatIndex, loc),
                event.spentCode,
                seatName(event.donorSeat, loc),
                event.count
            )
            is WarEvent.PlayedBanked -> GameplayLocalization.log(
                "warPlayedBankedFormat",
                loc,
                seatName(event.seatIndex, loc),
                event.spentCode
            )
            is WarEvent.MatchedPile -> GameplayLocalization.log(
                "warMatchSweptFormat",
                loc,
                event.cardCode,
                event.sweptCount
            )
            is WarEvent.FlippedCard -> GameplayLocalization.log("warFlippedCardFormat", loc, event.cardCode)
            is WarEvent.WarUnresolved -> GameplayLocalization.log("warUnresolved", loc)
            is WarEvent.WarWon -> GameplayLocalization.log("warWonFormat", loc, seatName(event.winnerSeat, loc), event.count)
            is WarEvent.BattleWon -> GameplayLocalization.log("warBattleWonFormat", loc, seatName(event.winnerSeat, loc), event.count)
        }

    /** Renders structured log entries dynamically into [loc]. */
    private fun renderLogEntry(entry: LogEntry, loc: String): String = when (entry) {
        is LogEntry.Keyed -> {
            if (entry.args.isEmpty()) {
                GameplayLocalization.text(entry.section, entry.key, loc)
            } else {
                val resolved = entry.args.map { resolveLogArg(it, loc) }.toTypedArray()
                GameplayLocalization.format(entry.section, entry.key, loc, *resolved)
            }
        }
        is LogEntry.GoFish -> formatGoFishEvent(entry.event, loc)
        is LogEntry.Truco -> formatTrucoEvent(entry.seatIndex, entry.event, loc)
        is LogEntry.War -> formatWarEvent(entry.seatIndex, entry.event, loc)
        is LogEntry.MatchVictory -> formatMatchVictory(entry.record, loc)
        is LogEntry.Raw -> entry.text
        is LogEntry.Game -> gameText(loc).render(entry.msg)
    }

    /** Shows a popup; [title] and [detail] may be [CodedText], so everyone reads them in their own language. */
    private fun emitPopup(title: String, detail: String) {
        if (isReplaying) return
        popupSeq += 1L
        latestPopup = TableEventPopup(
            id = popupSeq,
            title = title,
            detail = detail
        )
    }

    private fun rawHandForSeat(seatIdx: Int): List<Card> = when {
        trickBiddingState != null -> trickBiddingState!!.hands[seatIdx].orEmpty()
        heartsPassState != null -> heartsPassState!!.hands[seatIdx].orEmpty()
        game != null -> game!!.handView(seatIdx)
        trickState != null -> trickState!!.hands[seatIdx].orEmpty()
        trucoState != null -> trucoState!!.hands[seatIdx].orEmpty()
        blackjackState != null -> {
            val bj = blackjackState!!
            if (bj.bankerSeatIndex == seatIdx) bj.dealerCards else bj.seatHands[seatIdx]?.firstOrNull()?.cards.orEmpty()
        }
        pokerState != null -> pokerState!!.seats[seatIdx]?.holeCards.orEmpty()
        matchingState != null -> matchingState!!.hands[seatIdx].orEmpty()
        durakState != null -> durakState!!.hands[seatIdx].orEmpty()
        climbingState != null -> climbingState!!.hands[seatIdx].orEmpty()
        fishingState != null -> fishingState!!.hands[seatIdx].orEmpty()
        speedState != null -> speedState!!.hands[seatIdx].orEmpty()
        rummyState != null -> rummyState!!.hands[seatIdx].orEmpty()
        cheatState != null -> cheatState!!.hands[seatIdx].orEmpty()
        goFishState != null -> goFishState!!.hands[seatIdx].orEmpty()
        thirtyOneState != null -> thirtyOneState!!.hands[seatIdx].orEmpty()
        cuckooState != null -> listOfNotNull(cuckooState!!.cards[seatIdx])
        golfState != null -> golfState!!.grids[seatIdx].orEmpty()
        sevensState != null -> sevensState!!.hands[seatIdx].orEmpty()
        cribbageState != null -> cribbageState!!.hands[seatIdx].orEmpty()
        ninetyNineState != null -> ninetyNineState!!.hands[seatIdx].orEmpty()
        else -> emptyList()
    }

    /**
     * Applies a serialized action (`PLAY:<seat>:<id1,id2>` or `ACT:<seat>:<actionId>`) from
     * either a paused snapshot replay or a live P2P [TableMessage.SeatMove] (Issues #13, #15).
     */
    @Synchronized
    fun applySerializedAction(encoded: String, recordInHistory: Boolean = true): Boolean {
        // A Guest's table doesn't run moves; the Hub's next Seat View shows them.
        if (mirror != null) return false
        val parts = encoded.split(":", limit = 3)
        if (parts.size < 3) return false
        val kind = parts[0]
        val seatIdx = parts[1].toIntOrNull() ?: return false
        val payload = parts[2]
        val prevReplaying = isReplaying
        isReplaying = !recordInHistory
        // A recorded Pass-and-Play move means that human had the device (and had confirmed any
        // handoff to them) BEFORE moving, so the handoff to the next human is re-derived correctly.
        val isPassAndPlayHuman = playMode == PlayMode.PASS_AND_PLAY && isScreenSeat(seatIdx)
        val prevViewed = lastHumanSeatViewed
        val prevAwaiting = awaitingHandoffSeat
        if (isPassAndPlayHuman) {
            lastHumanSeatViewed = seatIdx
            if (awaitingHandoffSeat == seatIdx) awaitingHandoffSeat = null
        }
        return try {
            val applied = when (kind) {
                "PLAY" -> {
                    // Keep the serialized order: passes and multi-card plays depend on it.
                    val ids = payload.split(",").mapNotNull { it.toIntOrNull() }.distinct()
                    val hand = rawHandForSeat(seatIdx)
                    val selected = ids.mapNotNull { id -> hand.firstOrNull { it.id == id } }
                    if (selected.isNotEmpty()) playSelectedCards(seatIdx, selected) else false
                }
                "ACT" -> triggerAction(seatIdx, payload)
                else -> false
            }
            if (!applied && isPassAndPlayHuman) {
                lastHumanSeatViewed = prevViewed
                awaitingHandoffSeat = prevAwaiting
            }
            applied
        } finally {
            isReplaying = prevReplaying
        }
    }

    companion object {
        /** Cap on automatic "Redeal hopeless hands" reshuffles per deal, so a sparse deck can never loop for long. */
        const val MAX_WEAK_HAND_REDEALS = 20

        /** Drops the card selection a Player was asked to resolve. */
        const val GAME_PICK_CANCEL = "PICK_CANCEL"
        private const val SAME_ID_MARK = "#"

        /** Play button names for the moves of a [TableGame] that aren't simply playing a card, by option label. */
        private val PLAY_VERBS: Map<String, String> = listOf(
            "verbDiscard" to listOf("discardCard", "discardCards"),
            "verbPassOn" to listOf("passCard", "passCards", "giveCard", "giveCardTo", "giveAway", "giveBack", "payTribute"),
            "verbBury" to listOf("buryCards", "buryBid"),
            "verbDiscardDraw" to listOf("exchangeCards", "stayAndDraw"),
            "verbSwap" to listOf("swapFor", "replaceWith", "swapAway"),
            "verbAttack" to listOf("attackWith"),
            "verbDefend" to listOf("beatWith"),
            "verbClaim" to listOf("play", "asRank"),
            "verbAskFor" to listOf("askWithin"),
            "verbTurnUp" to listOf("turnUp", "turnUpNth"),
            "verbOffer" to listOf("callOffer", "offerCards")
        ).flatMap { (verb, labels) -> labels.map { it to verb } }.toMap()
        private val MELD_LABELS = setOf("layMeld", "layMeldFor", "addToMeld")
        private const val GAME_RNG_SALT = 0x5DEECE66DL

        /** Page size for multi-capture Fishing prompts so Cancel and all options stay well under SeatViewCodec's 1,024-button cap. */
        const val MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE = 24

        private var promptGenerationCounter: Long = 0L

        private fun nextPromptGeneration(): String {
            val seq = ++promptGenerationCounter
            val rand = Random.nextInt(0, 0x100000).toString(36)
            return "${seq.toString(36)}r$rand"
        }

        private fun restoreCompendiumState(
            saved: CompendiumRestoreState,
            ruleset: Ruleset,
            seats: List<Seat>,
            scores: Map<Int, Int>
        ): CompendiumMatchState {
            val catalogById = CompendiumEngine.defaultContractsForPreset(ruleset.presetId).associateBy { it.id }
            val pools = (0 until seats.size).associateWith { s ->
                saved.availableContractIdsPerDealer[s].orEmpty().mapNotNull { catalogById[it] }
            }
            return CompendiumMatchState(
                ruleset = ruleset,
                seatCount = seats.size,
                availableContractsPerDealer = pools,
                completedDeals = saved.completedDeals.coerceAtLeast(0),
                activeDealerSeat = saved.activeDealerSeat.coerceIn(0, (seats.size - 1).coerceAtLeast(0)),
                activeContract = null,
                doubles = emptyMap(),
                cumulativeScores = seats.associate { it.seatIndex to (scores[it.seatIndex] ?: 0) }
            )
        }

        /**
         * How many cards a Deal of [ruleset] at a [seatCount]-seat table uses, worked out the same way
         * [startNewDeal] builds the deck. A Guest audits a Host-Dealt reveal against this rather than a
         * size the Host claims. Null when the preset is unknown or no deck fits.
         */
        fun dealDeckSize(registry: com.cardgames.core.catalog.FamilyRegistry, ruleset: Ruleset, seatCount: Int): Int? {
            val preset = registry.getPreset(ruleset.presetId) ?: return null
            return runCatching {
                val (perSeat, reserve, copies) = deckSizingFor(preset, ruleset, seatCount)
                DeckScaler.buildScaledDeck(
                    deckSystemFor(preset, ruleset, seatCount), seatCount, perSeat, reserve, copies, customSuitsFor(preset, ruleset)
                ).cards.size
            }.getOrNull()
        }

        /**
         * Cards each seat needs, reserve cards, and any explicit deck-copy count for a [preset] / [ruleset]
         * table of [n] seats (the sizing [DeckScaler] must satisfy when a deal starts).
         */
        /** The deck a Deal uses: the ruleset's, unless the preset's own rules change it with the table size. */
        private fun deckSystemFor(preset: PresetMetadata, ruleset: Ruleset, n: Int): String =
            GameRegistry.spec(preset.id)?.let { it.deck?.invoke(ruleset, n) ?: preset.defaultRuleset.deckSystemId }
                ?: if (ruleset.familyId == PokerVyingEngine.FAMILY_ID) PokerVyingEngine.packFor(ruleset) else ruleset.deckSystemId

        /** Suits swapped in by the lobby; a preset with its own rules always plays its own suits. */
        private fun customSuitsFor(preset: PresetMetadata, ruleset: Ruleset): List<String> =
            if (GameRegistry.has(preset.id)) emptyList() else AdventurousHouseRules.parseCustomSuits(ruleset)

        fun deckSizingFor(preset: PresetMetadata, ruleset: Ruleset, n: Int): Triple<Int, Int, Int?> {
            val explicitCopies = ruleset.deckCopiesOverride ?: ruleset.houseRules["deckCopies"]?.toIntOrNull()
            val engine = TableEngineRouting.engineFor(preset, ruleset)
            if (engine == TableEngine.GAME) {
                return Triple(1, 0, GameRegistry.spec(preset.id)!!.packs(ruleset, n))
            }
            val isHana = ruleset.deckSystemId == com.cardgames.core.deck.DeckSystemIds.HANAFUDA_48
            val (perSeat, reserve) = when (ruleset.familyId) {
                TrickTakingEngine.FAMILY_ID -> {
                    val cps = ruleset.houseRules["cardsPerSeat"]?.toIntOrNull() ?: 1
                    val res = if (ruleset.stringRule("trumpMode", "") == TrumpMode.TURNED_UP.name) 1 else 0
                    cps to res
                }
                PokerVyingEngine.FAMILY_ID -> when {
                    engine == TableEngine.BLACKJACK -> 4 to 6
                    engine == TableEngine.TRUCO -> 3 to 0
                    PokerVyingEngine.isStudRuleset(ruleset) -> {
                        // Reserve one burn per street on top of every seat's full hand.
                        val perSeat = ruleset.intRule("holeCardsPerSeat", 3) + ruleset.intRule("upCardsPerSeat", 4)
                        perSeat to perSeat
                    }
                    PokerVyingEngine.isDrawPokerRuleset(ruleset) -> {
                        ruleset.intRule("holeCardsPerSeat", 5) to 5
                    }
                    else -> {
                        val boardTotal = ruleset.stringRule("communitySchedule", "3,1,1")
                            .split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }.sum()
                        ruleset.intRule("holeCardsPerSeat", 2) to (boardTotal + 3)
                    }
                }
                SheddingClimbingEngine.FAMILY_ID -> {
                    when {
                        engine == TableEngine.DURAK ->
                            ruleset.intRule("initialHandSize", 6) to 0
                        engine == TableEngine.CLIMBING -> 1 to 0
                        else -> ruleset.intRule("initialHandSize", 7).let { if (it == 0) 7 else it } to maxOf(2, n)
                    }
                }
                FishingEngine.FAMILY_ID -> {
                    val hs = ruleset.intRule("initialHandSize", if (isHana) 8 else 3)
                    val ts = ruleset.intRule("initialTableSize", if (isHana) 8 else 4)
                    hs to ts
                }
                RealTimeReflexEngine.FAMILY_ID -> when {
                    engine == TableEngine.SPEED || engine == TableEngine.WAR -> 1 to 0
                    else -> ruleset.intRule("minCardsPerSeat", 8) to 0
                }
                RummyMeldingEngine.FAMILY_ID -> {
                    val defaultHs = when (preset.id) {
                        "gin-rummy" -> 10
                        "tonk" -> 5
                        "indian-rummy", "mahjong-card-rummy" -> 13
                        else -> 7
                    }
                    ruleset.intRule("initialHandSize", defaultHs) to maxOf(4, n * 2)
                }
                BluffingSocialEngine.FAMILY_ID -> 1 to 0
                MemoryGridEngine.FAMILY_ID -> when {
                    engine == TableEngine.THIRTY_ONE -> ruleset.intRule("handSize", 3) to maxOf(2, n)
                    engine == TableEngine.CUCKOO -> 1 to 1
                    else -> {
                        val rows = ruleset.intRule("gridRows", 2).coerceAtLeast(1)
                        val cols = ruleset.intRule("gridCols", if (preset.id == "cabo-cambio") 2 else 3).coerceAtLeast(1)
                        (rows * cols) to maxOf(4, n)
                    }
                }
                LayoutAddingEngine.FAMILY_ID -> when {
                    engine == TableEngine.CRIBBAGE -> (if (n == 2) 6 else 5) to 2
                    engine == TableEngine.SEVENS -> 1 to 0
                    else -> 3 to 6
                }
                CompendiumEngine.FAMILY_ID -> 1 to 0
                else -> 1 to 0
            }
            return Triple(perSeat.coerceAtLeast(1), reserve.coerceAtLeast(0), explicitCopies)
        }

        /**
         * Deterministically restores a paused Match from [PausedMatchSnapshot], preserving exact
         * dealNumber, seats, cumulativeScores, active shuffle seed, and mid-Deal action state (Issue #13).
         */
        fun fromPausedSnapshot(
            snapshot: PausedMatchSnapshot,
            preset: PresetMetadata,
            ruleset: Ruleset
        ): TableMatchController {
            val controller = TableMatchController(
                matchId = snapshot.matchId,
                preset = preset,
                ruleset = ruleset,
                playMode = snapshot.playMode,
                seats = snapshot.seats,
                rng = Random(snapshot.dealSeed),
                autoStartFirstDeal = false
            )
            // Restore scores and persistent chip stacks BEFORE replaying current deal's events
            if (controller.usesPersistentChips() && snapshot.seats.any { it.playChips > 0L }) {
                for (seat in snapshot.seats) {
                    controller.seatChipStacks[seat.seatIndex] = seat.playChips
                }
            }
            for (seat in snapshot.seats) {
                val score = snapshot.dealStartScoresBySeat[seat.seatIndex]
                    ?: snapshot.cumulativeScoresBySeat[seat.seatIndex]
                    ?: 0
                controller.cumulativeScores[seat.seatIndex] = score
            }
            controller.restoreLedger(snapshot.dealScoreLedger)
            controller.matchRound = snapshot.matchRound.coerceAtLeast(0)
            controller.turnSequenceHighWaterMark = snapshot.turnSequenceHighWaterMark.coerceAtLeast(0)
            for ((team, bags) in snapshot.spadesBagsByTeam) controller.spadesBagsByTeam[team] = bags
            controller.restoreLoans(snapshot.loans, snapshot.seats.indices)
            controller.gameCarry = snapshot.gameCarry
            snapshot.compendiumState?.let { savedComp ->
                controller.compendiumState = restoreCompendiumState(savedComp, ruleset, snapshot.seats, controller.cumulativeScores)
            }
            controller.startNewDeal(explicitSeed = snapshot.dealSeed, explicitDealNumber = snapshot.dealNumber.coerceAtLeast(1))
            for ((idx, entry) in snapshot.dealActionHistory.withIndex()) {
                require(controller.applySerializedAction(entry, recordInHistory = false)) {
                    "Unsupported or illegal saved action at index $idx: $entry"
                }
                controller.dealActionHistory += entry
            }
            // Ensure restored cumulative scores match snapshot exactly even if deal was already scored before pausing
            if (snapshot.cumulativeScoresBySeat.isNotEmpty()) {
                for ((k, v) in snapshot.cumulativeScoresBySeat) controller.cumulativeScores[k] = v
            }
            controller.blindLevel = snapshot.blindLevel.coerceAtLeast(1)
            controller.pendingRuleset = snapshot.pendingRulesetCode.takeIf { it.isNotBlank() }
                ?.let { runCatching { RulesetCodec.fromShareCode(it) }.getOrNull() }
            snapshot.acceptedTurnReplyGuard?.let { guard ->
                if (guard.dealNumber == controller.dealNumber && guard.actionCount == controller.currentActionCount()) {
                    controller.lastAcceptedReplyKey = Triple(guard.dealNumber, guard.actionCount, guard.seatIndex)
                    controller.lastAcceptedReplySeq = guard.turnSequence
                    controller.noteTurnSequence(guard.turnSequence)
                }
            }
            return controller
        }

        /**
         * Deterministically restores an in-progress P2P match from a host [TableMessage.ResyncState]
         * payload (Issue #59), replaying the exact seed and action history and restoring bot-held seats.
         */
        /** What [applyAllOrNothing] left: the controller to keep using, and whether the moves went in. */
        class AtomicApplyResult(val controller: TableMatchController, val applied: Boolean)

        /**
         * Applies [entries] to [current] all or nothing, as a turn-code reply needs. The moves are
         * tried on a rebuilt copy first; if one is refused, [current] is untouched. If the copy
         * accepts them but [current] then refuses one part-way, the result holds a rebuild of the
         * state from before the import (same screen view), so no half reply stays applied.
         */
        fun applyAllOrNothing(current: TableMatchController, entries: List<String>): AtomicApplyResult {
            val before = current.exportResyncState()
            val trial = runCatching { fromResyncState(before, current.preset, current.playMode) }.getOrNull()
                ?: return AtomicApplyResult(current, applied = false)
            trial.copyPendingChoicesFrom(current)
            if (!entries.all { trial.applySerializedAction(it) }) return AtomicApplyResult(current, applied = false)
            val viewed = current.lastHumanSeatViewed
            val owedHandoff = current.awaitingHandoffSeat
            val prevWild = current.pendingWildCard
            val prevSwap = current.pendingSevenSwap
            val prevCapture = current.pendingFishingCapture
            val prevNn = current.pendingNinetyNineChoice
            val prevGen = current.promptGeneration
            val prevToken = current.nextChoiceToken
            val prevReplyKey = current.lastAcceptedReplyKey
            val prevReplySeq = current.lastAcceptedReplySeq
            val prevHighWater = current.turnSequenceHighWaterMark
            if (entries.all { current.applySerializedAction(it) }) return AtomicApplyResult(current, applied = true)
            val restored = fromResyncState(before, current.preset, current.playMode)
            restored.localeTag = current.localeTag
            restored.screenSharingSeats = current.screenSharingSeats
            restored.lastHumanSeatViewed = viewed
            restored.awaitingHandoffSeat = owedHandoff
            restored.pendingWildCard = prevWild
            restored.pendingSevenSwap = prevSwap
            restored.pendingFishingCapture = prevCapture
            restored.pendingNinetyNineChoice = prevNn
            restored.promptGeneration = prevGen
            restored.nextChoiceToken = prevToken
            restored.lastAcceptedReplyKey = prevReplyKey
            restored.lastAcceptedReplySeq = prevReplySeq
            restored.turnSequenceHighWaterMark = prevHighWater
            return AtomicApplyResult(restored, applied = false)
        }

        /**
         * A Guest's table that shows [view] ([position] moves into its Deal) and follows the Hub's
         * later Seat Views. See [isSeatViewMirror].
         */
        fun mirrorOf(view: TableUiSnapshot, position: Int, playMode: PlayMode): TableMatchController {
            val controller = TableMatchController(
                matchId = view.matchId,
                preset = view.preset,
                ruleset = view.ruleset,
                playMode = playMode,
                seats = view.seats,
                autoStartFirstDeal = false
            )
            controller.mirror = SeatViewMirror(view, position)
            controller.syncFromSeatView(view)
            return controller
        }

        fun fromResyncState(
            resync: TableMessage.ResyncState,
            preset: PresetMetadata,
            playMode: PlayMode
        ): TableMatchController {
            val ruleset = runCatching { RulesetCodec.fromShareCode(resync.rulesetCode) }
                .getOrElse { preset.defaultRuleset }
            val restoredSeats = resync.seats.take(32).ifEmpty {
                val n = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
                (0 until n).map { idx -> Seat(idx, "seat-$idx", "Player ${idx + 1}", isAi = idx > 0) }
            }
            val controller = TableMatchController(
                matchId = resync.matchId.take(64),
                preset = preset,
                ruleset = ruleset,
                playMode = playMode,
                seats = restoredSeats,
                rng = Random(resync.dealSeed),
                autoStartFirstDeal = false
            )
            if (controller.usesPersistentChips() && restoredSeats.any { it.playChips > 0L }) {
                for (seat in restoredSeats) {
                    controller.seatChipStacks[seat.seatIndex] = seat.playChips
                }
            }
            for ((k, v) in resync.cumulativeScores) {
                if (k in restoredSeats.indices) {
                    controller.cumulativeScores[k] = resync.dealStartScoresBySeat[k] ?: v
                }
            }
            controller.botHeldSeats = resync.botHeldSeats.filterTo(mutableSetOf()) { it in restoredSeats.indices }
            controller.restoreLedger(resync.dealScoreLedger)
            controller.matchRound = resync.matchRound.coerceAtLeast(0)
            for ((team, bags) in resync.spadesBagsByTeam) if (team in 0..1) controller.spadesBagsByTeam[team] = bags.coerceIn(0, 9)
            controller.restoreLoans(resync.loans, restoredSeats.indices)
            controller.gameCarry = resync.gameCarry
            resync.compendiumState?.let { savedComp ->
                controller.compendiumState = restoreCompendiumState(savedComp, ruleset, restoredSeats, controller.cumulativeScores)
            }
            controller.startNewDeal(explicitSeed = resync.dealSeed, explicitDealNumber = resync.dealNumber.coerceIn(1, 100_000))
            // Replay the whole accepted history (the decoder already caps it at MAX_PROTO_ACTIONS).
            for ((idx, entry) in resync.actionHistory.take(com.cardgames.core.protocol.TableMessageProtobufCodec.MAX_PROTO_ACTIONS).withIndex()) {
                require(controller.applySerializedAction(entry, recordInHistory = false)) {
                    "Unsupported or illegal resync action at index $idx: $entry"
                }
                controller.dealActionHistory += entry
            }
            if (resync.cumulativeScores.isNotEmpty()) {
                for ((k, v) in resync.cumulativeScores) {
                    if (k in restoredSeats.indices) controller.cumulativeScores[k] = v
                }
            }
            return controller
        }
    }
}
