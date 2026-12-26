package com.cardgames.web

import com.cardgames.core.protocol.LocalRecordsCodec
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalStatsRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.MatchOutcome
import kotlin.io.encoding.Base64

/**
 * This Player's statistics and Deal replays, kept in localStorage. Every change starts from what is
 * stored now, and each replay has a key of its own, so two tabs don't undo each other's records.
 */
object PlayRecords {
    private const val STATS = "mcg.stats.v1"
    private const val REPLAY = "mcg.replay.v1."
    /** As many as the Android app keeps. */
    private const val MAX_REPLAYS = 100
    /** A browser gives the site about five million characters, and saved Matches need room too. */
    private const val MAX_REPLAY_CHARS = 1_500_000

    /** The statistics since this browser refused to store them, so that this tab still shows them. */
    private var unstored: LocalStatsRecord? = null
    val isStored: Boolean get() = unstored == null

    fun stats(): LocalStatsSnapshot = current().total()

    fun recordMatch(outcome: MatchOutcome) {
        val next = current().with(outcome)
        unstored = if (Browser.storageTrySet(STATS, Base64.encode(LocalRecordsCodec.encodeStats(next)))) null else next
    }

    private fun current(): LocalStatsRecord = unstored ?: runCatching {
        LocalRecordsCodec.decodeStats(Base64.decode(Browser.storageGet(STATS).orEmpty()))
    }.getOrDefault(LocalStatsRecord())

    /** The recorded Deals, latest first. One that can't be read is left out. */
    fun replays(): List<DealReplayRecord> = replayKeys().asReversed().mapNotNull { key ->
        runCatching { LocalRecordsCodec.decodeReplay(Base64.decode(Browser.storageGet(key).orEmpty())) }.getOrNull()
    }

    /** Stores [replay]; the oldest ones make room for it. */
    fun recordDeal(replay: DealReplayRecord) {
        val text = Base64.encode(LocalRecordsCodec.encodeReplay(replay))
        if (text.length > MAX_REPLAY_CHARS) return
        val older = replayKeys()
        val sizes = older.associateWith { Browser.storageGet(it)?.length ?: 0 }
        var room = MAX_REPLAY_CHARS - text.length
        older.asReversed().forEachIndexed { i, key ->
            room -= sizes.getValue(key)
            if (room < 0 || i >= MAX_REPLAYS - 1) Browser.storageRemove(key)
        }
        Browser.storageTrySet(REPLAY + replay.completedAtEpochMs + "." + replay.dealId, text)
    }

    fun clear() {
        unstored = null
        Browser.storageRemove(STATS)
        replayKeys().forEach(Browser::storageRemove)
    }

    /**
     * Removes the oldest replays to free at least [chars], when something that matters more doesn't fit.
     * False, with nothing removed, when all of them together wouldn't free that much.
     */
    fun makeRoom(chars: Int): Boolean {
        val keys = replayKeys()
        val sizes = keys.map { it.length + (Browser.storageGet(it)?.length ?: 0) }
        if (keys.isEmpty() || sizes.sum() < chars) return false
        var freed = 0
        for ((key, size) in keys.zip(sizes)) {
            if (freed >= chars) break
            Browser.storageRemove(key)
            freed += size
        }
        return true
    }

    /** Oldest first: a key starts with when its Deal ended. */
    private fun replayKeys(): List<String> =
        Browser.storageKeys().filter { it.startsWith(REPLAY) }.sortedBy { it.removePrefix(REPLAY).substringBefore('.').toLongOrNull() ?: 0L }
}
