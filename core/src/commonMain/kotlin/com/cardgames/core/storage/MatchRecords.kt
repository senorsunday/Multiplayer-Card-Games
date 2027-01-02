package com.cardgames.core.storage

import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.Seat

/**
 * What one Match counts for in the statistics of the Player on this device. [isFinished] is true once
 * the Match has a winner; until then a later outcome of the same Match takes this one's place.
 */
data class MatchOutcome(
    val matchId: String,
    val familyId: String,
    val presetId: String,
    val opponentPeerKeys: List<String>,
    val won: Boolean,
    val dealsPlayed: Int,
    val scoreOrPot: Long,
    val isFinished: Boolean,
    /** What the [opponentPeerKeys] that are a Player's own called themselves at this Match. */
    val opponentNames: Map<String, String> = emptyMap()
)

/**
 * What to call the Player recorded under [key]: their name where [names] has it, else their Seat. A
 * record from an older version, which kept no names, shows the start of a stranger's key.
 */
fun recordedPlayerName(key: String, names: Map<String, String>, localeTag: String): String {
    names[key]?.takeIf { it.isNotBlank() }?.let { return it }
    val seat = SEAT_KEY.matchEntire(key) ?: return if (key.length > 20) key.take(8) + "…" else key
    val label = GameplayLocalization.app("seatFormat", localeTag, seat.groupValues[2].toInt() + 1)
    return if (seat.groupValues[1] == "ai") "🤖 $label" else label
}

/** The keys of Players without one of their own, which count Seats from 0. */
private val SEAT_KEY = Regex("(ai|seat|web-seat|turn-seat|awaiting-seat|open|local-human)-(\\d{1,3})")

/** Decides which Matches count, for whom and as what. Every app asks here, so their statistics agree. */
object LocalMatchOutcome {
    /**
     * The outcome of [controller]'s Match as it stands for the Player with [myPeerId], or null when it
     * doesn't count for them: no Deal has been played, or they only watch.
     *
     * A Guest plays the Seat its table is seen from. On the Hub it's the Seat with the Player's own key,
     * else the first human Seat on this screen, since a saved Match can hold an identity from before.
     * [opponentKey] says who sits at another Seat, for the head-to-head record.
     */
    fun of(
        controller: TableMatchController,
        myPeerId: String,
        opponentKey: (Seat) -> String = { it.peerId }
    ): MatchOutcome? {
        if (controller.dealNumber <= 1 && !controller.isDealComplete()) return null
        val mine = localSeat(controller, myPeerId)?.seatIndex ?: return null
        // All from one look at the table, which a move that arrives meanwhile can't change.
        val shown = controller.snapshot()
        val myScore = shown.cumulativeScores[mine] ?: 0
        val others = shown.cumulativeScores.filterKeys { it != mine }.values
        val best = if (controller.isLowerScoreBetter) myScore <= (others.minOrNull() ?: myScore) else myScore >= (others.maxOrNull() ?: 0)
        // Some games end a Match another way than by the most points, such as Buck Euchre's sweep, and
        // partners, or Players level at the top, win together.
        val winners = shown.matchWinnerSeats.takeIf { shown.isMatchOver }.orEmpty()
        val opponents = controller.seats.filter { it.seatIndex != mine && it.peerId != myPeerId }
        return MatchOutcome(
            matchId = controller.matchId,
            familyId = controller.ruleset.familyId,
            presetId = controller.ruleset.presetId,
            opponentPeerKeys = opponents.map(opponentKey),
            won = if (winners.isEmpty()) best else mine in winners,
            dealsPlayed = shown.dealNumber,
            scoreOrPot = myScore.toLong(),
            isFinished = shown.isMatchOver,
            // A Seat's key stands for whoever sat there over the years, so it takes nobody's name.
            opponentNames = opponents.associate { opponentKey(it) to it.displayName }.filter { (key, name) -> !SEAT_KEY.matches(key) && name.isNotBlank() }
        )
    }

    private fun localSeat(controller: TableMatchController, myPeerId: String): Seat? {
        val humans = controller.seats.filter { !it.isAi }
        if (controller.isSeatViewMirror) {
            val view = controller.snapshot()
            return if (view.isSpectatorView) null else humans.firstOrNull { it.seatIndex == view.viewingSeatIndex }
        }
        val onScreen = controller.screenSharingSeats
        val here = if (onScreen == null) humans else humans.filter { it.seatIndex in onScreen }
        return here.firstOrNull { it.peerId == myPeerId } ?: when {
            controller.playMode.isLiveNetworked -> null
            onScreen == null -> here.firstOrNull { it.seatIndex == 0 }
            else -> here.minByOrNull { it.seatIndex }
        }
    }
}

/**
 * The statistics as they are stored: [settled] totals, plus the [recent] Matches still kept one by one,
 * oldest first. A Match that is saved, resumed and left again replaces its own entry, so it counts once
 * with its latest result. Only the oldest entries are added to the totals for good.
 */
data class LocalStatsRecord(
    val settled: LocalStatsSnapshot = LocalStatsSnapshot(),
    val recent: List<MatchOutcome> = emptyList()
) {
    /** Records [outcome]; a Match that goes on after it had a winner starts a new entry. */
    fun with(outcome: MatchOutcome): LocalStatsRecord {
        val kept = recent.filterNot { it.matchId == outcome.matchId && !it.isFinished } +
            outcome.opponentPeerKeys.distinct().take(MAX_OPPONENTS)
                .let { keys -> outcome.copy(opponentPeerKeys = keys, opponentNames = outcome.opponentNames.filterKeys { it in keys }) }
        val overflow = (kept.size - MAX_RECENT).coerceAtLeast(0)
        return LocalStatsRecord(kept.take(overflow).fold(settled, ::add), kept.drop(overflow))
    }

    /** Everything recorded, for showing. */
    fun total(): LocalStatsSnapshot = recent.fold(settled, ::add)

    companion object {
        /** More than the 20 saved Matches a device keeps, so a Match that can go on is still replaceable. */
        const val MAX_RECENT = 60
        const val MAX_OPPONENTS = 32
        /** Games, families or opponents kept; past it, the least played make room. */
        const val MAX_ENTRIES = 500

        private fun add(stats: LocalStatsSnapshot, o: MatchOutcome): LocalStatsSnapshot {
            val headToHead = o.opponentPeerKeys.fold(stats.headToHeadByPeerKey) { map, key -> bump(map, key, o) }
            return LocalStatsSnapshot(
                byFamily = bump(stats.byFamily, o.familyId, o),
                byPreset = bump(stats.byPreset, o.presetId, o),
                headToHeadByPeerKey = headToHead,
                namesByPeerKey = (stats.namesByPeerKey + o.opponentNames).filterKeys { it in headToHead }
            )
        }

        private fun bump(map: Map<String, StatBucket>, key: String, o: MatchOutcome): Map<String, StatBucket> {
            val updated = map + (key to (map[key] ?: StatBucket()).plus(o.won, o.dealsPlayed, o.scoreOrPot))
            if (updated.size <= MAX_ENTRIES) return updated
            return updated.entries.sortedByDescending { it.value.dealsPlayed }.take(MAX_ENTRIES).associate { it.key to it.value }
        }
    }
}
