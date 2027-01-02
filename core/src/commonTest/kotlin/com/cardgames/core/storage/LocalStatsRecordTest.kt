package com.cardgames.core.storage

import com.cardgames.core.protocol.LocalRecordsCodec
import com.cardgames.core.protocol.ProtoWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LocalStatsRecordTest {
    private fun outcome(match: String, won: Boolean, deals: Int = 1, finished: Boolean = true, preset: String = "hearts", score: Long = 0L) =
        MatchOutcome(match, "trick-taking", preset, listOf("ai-1", "kim"), won, deals, score, finished, opponentNames = mapOf("kim" to "Kim"))

    private fun LocalStatsRecord.hearts() = total().byPreset.getValue("hearts")

    @Test
    fun aMatchLeftAndResumedCountsOnceWithItsLatestResult() {
        val before = LocalStatsRecord().with(outcome("a", won = true)).with(outcome("b", won = true))
        val left = before.with(outcome("c", won = false, deals = 2, finished = false))
        assertEquals(StatBucket(dealsPlayed = 4, matchesWon = 2, matchesLost = 1, currentWinStreak = 0, bestWinStreak = 2), left.hearts())

        // Behind when it was left, ahead at the end: the streak goes on as if it was never left.
        val finished = left.with(outcome("c", won = true, deals = 5))
        assertEquals(StatBucket(dealsPlayed = 7, matchesWon = 3, matchesLost = 0, currentWinStreak = 3, bestWinStreak = 3), finished.hearts())
        assertEquals(finished.hearts(), finished.total().headToHeadByPeerKey.getValue("kim"))
        assertEquals(finished.hearts(), finished.total().byFamily.getValue("trick-taking"))
    }

    @Test
    fun aMatchPlayedAgainAfterItsEndCountsAsAnother() {
        val once = LocalStatsRecord().with(outcome("a", won = true, deals = 1))
        val again = once.with(outcome("a", won = true, deals = 1))
        assertEquals(2, again.hearts().matchesWon)
        val third = again.with(outcome("a", won = false, deals = 1, finished = false)).with(outcome("a", won = false, deals = 2, finished = false))
        assertEquals(StatBucket(dealsPlayed = 4, matchesWon = 2, matchesLost = 1, currentWinStreak = 0, bestWinStreak = 2), third.hearts())
    }

    @Test
    fun opponentsAreShownByTheNameTheyLastPlayedUnder() {
        val record = LocalStatsRecord().with(outcome("a", won = true))
            .with(outcome("b", won = true).copy(opponentNames = mapOf("kim" to "Kimberly", "stranger" to "Nobody here")))
        assertEquals(mapOf("kim" to "Kimberly"), record.total().namesByPeerKey)

        val key = "3fa9c1d2".repeat(8)
        fun shown(key: String, names: Map<String, String> = emptyMap()) = recordedPlayerName(key, names, "en")
        assertEquals("Kim", shown(key, mapOf(key to "Kim")))
        assertEquals("3fa9c1d2…", shown(key))
        assertEquals(listOf("🤖 Seat 2", "Seat 1", "Seat 3", "Seat 2", "P1"), listOf(shown("ai-1"), shown("seat-0"), shown("local-human-2"), shown("turn-seat-1"), shown("P1")))
        assertEquals("Platz 1", recordedPlayerName("seat-0", emptyMap(), "de"))
    }

    @Test
    fun oldMatchesMoveIntoTheTotalsWithoutChangingThem() {
        val results = List(200) { it % 7 != 0 }
        var record = LocalStatsRecord()
        var expected = StatBucket()
        results.forEachIndexed { i, won ->
            record = record.with(outcome("m$i", won, deals = 1 + i % 3, score = (i * 37 % 101).toLong()))
            expected = expected.plus(won, 1 + i % 3, (i * 37 % 101).toLong())
        }
        assertEquals(LocalStatsRecord.MAX_RECENT, record.recent.size)
        assertEquals(expected, record.hearts())
    }

    @Test
    fun theLeastPlayedGamesMakeRoom() {
        var record = LocalStatsRecord()
        for (i in 1..520) record = record.with(outcome("m$i", won = true, deals = i, preset = "game-$i"))
        val games = record.total().byPreset
        assertEquals(LocalStatsRecord.MAX_ENTRIES, games.size)
        assertTrue("game-520" in games && "game-1" !in games)
    }

    @Test
    fun statisticsComeBackAsTheyWereStored() {
        var record = LocalStatsRecord()
        for (i in 1..70) record = record.with(outcome("m$i", won = i % 3 == 0, deals = i, finished = i % 2 == 0, score = -40L * i))
        assertEquals(record, LocalRecordsCodec.decodeStats(LocalRecordsCodec.encodeStats(record)))
        assertEquals(LocalStatsRecord(), LocalRecordsCodec.decodeStats(ByteArray(0)))
    }

    @Test
    fun replaysComeBackAsTheyWereStored() {
        val replay = DealReplayRecord(
            dealId = "m-deal-2", matchId = "m", familyId = "poker-vying", presetId = "texas-holdem",
            isRealTimeSummaryOnly = false, events = listOf("Kim raises to 50", "", "Déjà vu ♠"),
            shownHandsByPeer = mapOf("kim" to listOf("SA", "H10")), redactedFoldedPeers = setOf("ai-1"),
            scoreDeltasByPeer = mapOf("kim" to 120, "ai-1" to -120), completedAtEpochMs = 1_798_257_600_000L,
            auditDeckCommitmentHash = "abc", deckSystemId = "french-52",
            namesByPeer = mapOf("kim" to "Kim", "ai-1" to "🤖 Comet")
        )
        assertEquals(replay, LocalRecordsCodec.decodeReplay(LocalRecordsCodec.encodeReplay(replay)))

        val long = replay.copy(events = (1..2_500).map { "event $it" })
        val stored = LocalRecordsCodec.decodeReplay(LocalRecordsCodec.encodeReplay(long)).events
        assertEquals(DealReplayRecorder.MAX_STORED_EVENTS, stored.size)
        assertEquals("event 2500", stored.last())
        assertTrue("501" in stored.first())
    }

    @Test
    fun aNewerVersionsFieldsAreSkippedAndGarbageIsRefused() {
        val newer = ProtoWriter().apply {
            writeString(99, "from the future")
            writeRaw(LocalRecordsCodec.encodeStats(LocalStatsRecord().with(outcome("a", won = true))))
        }.toByteArray()
        assertEquals(1, LocalRecordsCodec.decodeStats(newer).hearts().matchesWon)
        assertFailsWith<IllegalArgumentException> { LocalRecordsCodec.decodeReplay(ByteArray(0)) }
    }
}
