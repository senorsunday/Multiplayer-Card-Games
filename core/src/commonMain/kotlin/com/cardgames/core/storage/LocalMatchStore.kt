package com.cardgames.core.storage

import com.cardgames.core.engine.DealScoreEntry
import com.cardgames.core.model.*

/**
 * Serializable snapshot of a paused Structured Match for concurrent local pause/resume.
 */
data class PausedMatchSnapshot(
    val matchId: String,
    val rulesetCode: String,
    val familyId: String,
    val presetId: String,
    val fairPlayMode: FairPlayMode,
    val dealNumber: Int,
    val savedAtEpochMs: Long,
    val playMode: PlayMode = PlayMode.SOLO_AI,
    val seats: List<Seat> = emptyList(),
    val cumulativeScoresBySeat: Map<Int, Int> = emptyMap(),
    val dealSeed: Long = 0L,
    val dealActionHistory: List<String> = emptyList(),
    val recentEvents: List<String> = emptyList(),
    /** Spades sandbags each team carried into the paused deal (team index -> bags). */
    val spadesBagsByTeam: Map<Int, Int> = emptyMap(),
    /** Play-Chip loans owed at the start of the paused deal; the replay re-adds the deal's own. */
    val loans: LoanBalances = LoanBalances(),
    /** Cumulative scores at the start of the paused deal (seatIndex -> score), so replay uses exact pre-deal scores. */
    val dealStartScoresBySeat: Map<Int, Int> = emptyMap(),
    /** Pre-deal Compendium dealer and remaining contract pools so replay restores Seat 1+ dealer deals cleanly. */
    val compendiumState: CompendiumRestoreState? = null,
    /** Highest turn-code sequence number sent or accepted by this Hub, preserved across restarts. */
    val turnSequenceHighWaterMark: Int = 0,
    /** Last accepted non-committing turn-code reply guard at the paused position, preserved across restarts. */
    val acceptedTurnReplyGuard: AcceptedTurnReplyGuard? = null,
    /** Lives, levels or pots the paused Deal of a preset with its own rules started from. */
    val gameCarry: String = "",
    /** Each finished Deal's points and totals, for the score sheet. */
    val dealScoreLedger: List<DealScoreEntry> = emptyList(),
    /** Matches this table finished before the paused one. */
    val matchRound: Int = 0,
    /** How Players on other devices get back to the table; null when everyone plays on this screen. */
    val hosted: HostedTable? = null,
    /** Rules that wait for the next Deal, such as blinds that went up during this one; blank when none do. */
    val pendingRulesetCode: String = "",
    /** How often the blinds have gone up, counting from 1. */
    val blindLevel: Int = 1
)

/**
 * Guard for the latest accepted non-committing turn-code reply at a deal/position/seat,
 * persisted across pause/resume so delayed older replies cannot reopen canceled choices.
 */
data class AcceptedTurnReplyGuard(
    val dealNumber: Int,
    val actionCount: Int,
    val seatIndex: Int,
    val turnSequence: Int
)

/**
 * Pre-deal Compendium state carried in snapshots and resyncs so replaying a deal starts from the
 * exact active dealer, completed-deal count, and remaining contract pools.
 */
data class CompendiumRestoreState(
    val activeDealerSeat: Int = 0,
    val completedDeals: Int = 0,
    val availableContractIdsPerDealer: Map<Int, List<String>> = emptyMap()
)

/**
 * Play-Chip loans still owed: to the Bank by Seat, and to other Seats by (borrower, lender).
 * Snapshots carry the balances at the start of a deal, since replaying the deal re-adds its own loans.
 */
data class LoanBalances(
    val bankBySeat: Map<Int, Long> = emptyMap(),
    val peerByBorrowerLender: Map<Pair<Int, Int>, Long> = emptyMap()
) {
    val isEmpty: Boolean get() = bankBySeat.values.all { it <= 0L } && peerByBorrowerLender.values.all { it <= 0L }
}

/**
 * Privacy-preserving Deal replay record.
 * Unshown folded Poker/Vying Hands are never stored; Real-Time Deals store concise event summaries.
 */
data class DealReplayRecord(
    val dealId: String,
    val matchId: String,
    val familyId: String,
    val presetId: String,
    val isRealTimeSummaryOnly: Boolean,
    val events: List<String>,
    val shownHandsByPeer: Map<String, List<String>>, // Only Showdown/revealed hands
    val redactedFoldedPeers: Set<String>,
    val scoreDeltasByPeer: Map<String, Int>,
    val completedAtEpochMs: Long,
    val auditDeckCommitmentHash: String? = null,
    /** Deck the card codes belong to. Null when unknown; viewers then show raw text. */
    val deckSystemId: String? = null,
    /** What the Players in the maps above were called. Empty in replays from older versions. */
    val namesByPeer: Map<String, String> = emptyMap()
)

data class StatBucket(
    val dealsPlayed: Int = 0,
    val matchesWon: Int = 0,
    val matchesLost: Int = 0,
    val currentWinStreak: Int = 0,
    val bestWinStreak: Int = 0,
    val highestScoreOrPot: Long = 0L
) {
    /** This bucket with one more Match in it. */
    fun plus(won: Boolean, deals: Int, scoreOrPot: Long): StatBucket {
        val streak = if (won) currentWinStreak + 1 else 0
        return StatBucket(
            dealsPlayed = dealsPlayed + deals,
            matchesWon = matchesWon + if (won) 1 else 0,
            matchesLost = matchesLost + if (won) 0 else 1,
            currentWinStreak = streak,
            bestWinStreak = maxOf(bestWinStreak, streak),
            highestScoreOrPot = maxOf(highestScoreOrPot, scoreOrPot)
        )
    }
}

data class LocalStatsSnapshot(
    val byFamily: Map<String, StatBucket> = emptyMap(),
    val byPreset: Map<String, StatBucket> = emptyMap(),
    val headToHeadByPeerKey: Map<String, StatBucket> = emptyMap(),
    /** What those opponents called themselves when they last played here; a key that is only a Seat's has none. */
    val namesByPeerKey: Map<String, String> = emptyMap()
)

object DealReplayRecorder {
    /** Events kept per stored replay; readers accept exactly what writers keep. */
    const val MAX_STORED_EVENTS = 2000

    /**
     * At most [MAX_STORED_EVENTS] of [events]: the most recent ones (which hold the Deal's result),
     * preceded by a line saying how many earlier events were left out.
     */
    fun boundedEvents(events: List<String>): List<String> {
        if (events.size <= MAX_STORED_EVENTS) return events
        val kept = events.takeLast(MAX_STORED_EVENTS - 1)
        return listOf("… ${events.size - kept.size} earlier events not stored …") + kept
    }

    /**
     * Constructs a privacy-preserving DealReplayRecord guaranteeing folded peers' private cards
     * are stripped even if mistakenly supplied by callers.
     */
    fun recordDeal(
        dealId: String,
        matchId: String,
        familyId: String,
        presetId: String,
        playTempo: PlayTempo,
        rawEvents: List<String>,
        candidateHandsByPeer: Map<String, List<String>>,
        foldedPeers: Set<String>,
        scoreDeltasByPeer: Map<String, Int>,
        completedAtEpochMs: Long
    ): DealReplayRecord {
        val isRealTime = playTempo == PlayTempo.REAL_TIME_REFLEX
        val sanitizedHands = candidateHandsByPeer.filterKeys { it !in foldedPeers }
        // A race logs far more than anyone reads back, so its summary keeps how the Deal ended.
        val storedEvents = if (isRealTime) rawEvents.takeLast(25) else rawEvents
        return DealReplayRecord(
            dealId = dealId,
            matchId = matchId,
            familyId = familyId,
            presetId = presetId,
            isRealTimeSummaryOnly = isRealTime,
            events = storedEvents,
            shownHandsByPeer = sanitizedHands,
            redactedFoldedPeers = foldedPeers,
            scoreDeltasByPeer = scoreDeltasByPeer,
            completedAtEpochMs = completedAtEpochMs
        )
    }
}

/**
 * In-memory / pluggable local Match, Ruleset, Replay, and Stats store (Issue #7 core contract).
 */
class LocalCardStore {
    private val savedRulesets = linkedMapOf<String, Ruleset>()
    private val pausedMatches = linkedMapOf<String, PausedMatchSnapshot>()
    private val dealHistory = mutableListOf<DealReplayRecord>()
    private val familyStats = linkedMapOf<String, StatBucket>()
    private val presetStats = linkedMapOf<String, StatBucket>()
    private val h2hStats = linkedMapOf<String, StatBucket>()
    val favoritePresetIds = linkedSetOf<String>()

    fun saveRuleset(ruleset: Ruleset) {
        savedRulesets[ruleset.id] = ruleset
    }

    fun listRulesets(): List<Ruleset> = savedRulesets.values.toList()

    fun savePausedMatch(snapshot: PausedMatchSnapshot) {
        pausedMatches[snapshot.matchId] = snapshot
    }

    fun getPausedMatch(matchId: String): PausedMatchSnapshot? = pausedMatches[matchId]

    fun listPausedMatches(): List<PausedMatchSnapshot> =
        pausedMatches.values.sortedByDescending { it.savedAtEpochMs }

    fun removePausedMatch(matchId: String) {
        pausedMatches.remove(matchId)
    }

    fun recordCompletedDeal(record: DealReplayRecord) {
        dealHistory += record
    }

    fun listDealHistory(presetId: String? = null): List<DealReplayRecord> =
        if (presetId == null) dealHistory.toList() else dealHistory.filter { it.presetId == presetId }

    fun recordMatchOutcome(
        familyId: String,
        presetId: String,
        opponentPeerKeys: Collection<String>,
        localWon: Boolean,
        dealsPlayed: Int,
        highlightScoreOrPot: Long = 0L
    ) {
        familyStats[familyId] = (familyStats[familyId] ?: StatBucket()).plus(localWon, dealsPlayed, highlightScoreOrPot)
        presetStats[presetId] = (presetStats[presetId] ?: StatBucket()).plus(localWon, dealsPlayed, highlightScoreOrPot)
        for (peerKey in opponentPeerKeys) {
            h2hStats[peerKey] = (h2hStats[peerKey] ?: StatBucket()).plus(localWon, dealsPlayed, highlightScoreOrPot)
        }
    }

    fun statsSnapshot(): LocalStatsSnapshot = LocalStatsSnapshot(
        byFamily = familyStats.toMap(),
        byPreset = presetStats.toMap(),
        headToHeadByPeerKey = h2hStats.toMap()
    )
}
