package com.cardgames.core

import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.storage.*
import org.junit.Assert.*
import org.junit.Test

class LocalStoreAndStatsTest {

    @Test
    fun concurrentPausedMatchesFoldedHandRedactionAndHeadToHeadStats() {
        val store = LocalCardStore()

        // Pause two concurrent Structured Matches
        store.savePausedMatch(
            PausedMatchSnapshot("match-a", "MCG1:aaa", "trick-taking", "spades", FairPlayMode.PRIVATE_SHUFFLING, 4, 1000L)
        )
        store.savePausedMatch(
            PausedMatchSnapshot("match-b", "MCG1:bbb", "fishing-capturing", "hanafuda-koi-koi", FairPlayMode.PRIVATE_SHUFFLING, 6, 2000L)
        )
        assertEquals(listOf("match-b", "match-a"), store.listPausedMatches().map { it.matchId })

        // DealReplayRecorder strips folded peer's hand permanently
        val replay = DealReplayRecorder.recordDeal(
            dealId = "deal-poker-9",
            matchId = "match-p",
            familyId = "poker-vying",
            presetId = "texas-holdem",
            playTempo = PlayTempo.TURN_BASED,
            rawEvents = listOf("p1 raises 50", "p2 folds", "p3 calls"),
            candidateHandsByPeer = mapOf("p1" to listOf("SA", "HA"), "p2" to listOf("C7", "D2"), "p3" to listOf("SK", "HK")),
            foldedPeers = setOf("p2"),
            scoreDeltasByPeer = mapOf("p1" to 120, "p2" to -10, "p3" to -110),
            completedAtEpochMs = 3000L
        )
        store.recordCompletedDeal(replay)
        val stored = store.listDealHistory("texas-holdem").single()
        assertEquals("deal-poker-9", stored.dealId)
        assertFalse(stored.isRealTimeSummaryOnly)
        assertNull("Folded hand must never be stored in replay", stored.shownHandsByPeer["p2"])
        assertEquals(listOf("SA", "HA"), stored.shownHandsByPeer["p1"])
        assertEquals(listOf("SK", "HK"), stored.shownHandsByPeer["p3"])
        assertTrue("p2" in stored.redactedFoldedPeers)
        assertEquals(listOf("p1 raises 50", "p2 folds", "p3 calls"), stored.events)

        // Real-Time replay stores concise summary only (the last 25 events)
        val rtReplay = DealReplayRecorder.recordDeal(
            dealId = "deal-ers-1",
            matchId = "match-rt",
            familyId = "real-time-reflex",
            presetId = "egyptian-ratscrew",
            playTempo = PlayTempo.REAL_TIME_REFLEX,
            rawEvents = (1..60).map { "event-$it" },
            candidateHandsByPeer = emptyMap(),
            foldedPeers = emptySet(),
            scoreDeltasByPeer = mapOf("p1" to 1),
            completedAtEpochMs = 4000L
        )
        assertTrue(rtReplay.isRealTimeSummaryOnly)
        assertEquals((36..60).map { "event-$it" }, rtReplay.events)

        // Stats broken down by Family, Preset, and Ed25519 peer head-to-head
        store.recordMatchOutcome("poker-vying", "texas-holdem", listOf("peer-bob-pubkey"), localWon = true, dealsPlayed = 12, highlightScoreOrPot = 840L)
        store.recordMatchOutcome("poker-vying", "texas-holdem", listOf("peer-bob-pubkey"), localWon = true, dealsPlayed = 8, highlightScoreOrPot = 1200L)
        val stats = store.statsSnapshot()
        assertEquals(2, stats.byFamily["poker-vying"]?.matchesWon)
        assertEquals(2, stats.byPreset["texas-holdem"]?.bestWinStreak)
        assertEquals(1200L, stats.headToHeadByPeerKey["peer-bob-pubkey"]?.highestScoreOrPot)
    }

    @Test
    fun aReplayShowsWhatItsOwnDealScored() {
        val hearts = DefaultFamilyRegistry.create().getPreset("hearts")!!
        val table = TableMatchController(
            "replay", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI,
            (0..3).map { Seat(it, "p$it", "P$it", isAi = true) }, explicitInitialSeed = 5
        )
        repeat(3) { deal ->
            if (deal > 0) table.triggerAction(0, "NEXT_DEAL:$deal")
            val before = (0..3).associateWith { table.cumulativeScores[it] ?: 0 }
            while (!table.isDealComplete()) table.stepAiTurnIfNeeded()
            val expected = (0..3).associate { "p$it" to table.cumulativeScores.getValue(it) - before.getValue(it) }
            val replay = table.exportReplayRecord()
            assertEquals(expected, replay.scoreDeltasByPeer)
            assertEquals((0..3).associate { "p$it" to "P$it" }, replay.namesByPeer)
        }
    }

    @Test
    fun aRaceReplayTellsHowItEnded() {
        val race = DefaultFamilyRegistry.create().getPreset("california-speed")!!
        val table = TableMatchController(
            "race", race, race.defaultRuleset, PlayMode.SOLO_AI,
            (0..1).map { Seat(it, "p$it", "P$it", isAi = true) }, explicitInitialSeed = 5
        )
        while (!table.isDealComplete()) table.stepAiTurnIfNeeded()
        val events = table.exportReplayRecord().events
        assertEquals(25, events.size)
        assertTrue(events.toString(), events.any { "won Deal #1" in it || "Match Victory" in it })
    }
}
