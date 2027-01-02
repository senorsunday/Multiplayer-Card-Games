package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.storage.LocalMatchOutcome
import com.cardgames.core.storage.recordedPlayerName
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMatchOutcomeTest {
    private val registry = DefaultFamilyRegistry.create()
    private val me = "a".repeat(64)
    private val soloSeats = listOf(Seat(0, me, "You")) + (1..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }

    private fun table(
        seats: List<Seat> = soloSeats,
        mode: PlayMode = PlayMode.SOLO_AI,
        deal: Int = 2,
        scores: List<Int> = listOf(12, 45, 60, 80),
        game: String = "hearts"
    ): TableMatchController {
        val preset = registry.getPreset(game)!!
        return TableMatchController("m-1", preset, preset.defaultRuleset, mode, seats, Random(7)).apply {
            startNewDeal(explicitDealNumber = deal)
            scores.forEachIndexed { seat, score -> cumulativeScores[seat] = score }
        }
    }

    @Test
    fun theLowestScoreWinsAtHeartsAndTheHighestLoses() {
        val won = LocalMatchOutcome.of(table(), me)!!
        assertTrue(won.won)
        assertEquals(listOf("m-1", "trick-taking", "hearts"), listOf(won.matchId, won.familyId, won.presetId))
        assertEquals(listOf("ai-1", "ai-2", "ai-3"), won.opponentPeerKeys)
        assertEquals(2, won.dealsPlayed)
        assertEquals(12L, won.scoreOrPot)
        assertFalse("nobody has reached 100 yet", won.isFinished)
        assertFalse(LocalMatchOutcome.of(table(scores = listOf(90, 45, 60, 80)), me)!!.won)
    }

    @Test
    fun aMatchLeftDuringItsFirstDealDoesNotCount() {
        assertNull(LocalMatchOutcome.of(table(deal = 1), me))
    }

    @Test
    fun onASharedScreenItIsThePlayersOwnSeatThatCounts() {
        val seats = listOf(Seat(0, me, "You"), Seat(1, "seat-1", "Kim"), Seat(2, "seat-2", "Bot", isAi = true), Seat(3, "seat-3", "Bot 3", isAi = true))
        assertFalse(LocalMatchOutcome.of(table(seats, PlayMode.PASS_AND_PLAY, scores = listOf(50, 3, 20, 20)), me)!!.won)
        // A saved Match can hold the identity this device had before: Seat 0 is still the Player's.
        assertTrue(LocalMatchOutcome.of(table(seats, PlayMode.PASS_AND_PLAY, scores = listOf(3, 50, 20, 20)), "b".repeat(64))!!.won)
    }

    @Test
    fun aHubCountsASeatOnItsOwnScreenAndNeverSomeoneElses() {
        val seats = listOf(Seat(0, "seat-0", "Kim"), Seat(1, "seat-1", "You"), Seat(2, "ai-2", "Bot", isAi = true), Seat(3, "ai-3", "Bot 3", isAi = true))
        val hub = table(seats, PlayMode.PASS_AND_PLAY, scores = listOf(50, 3, 20, 20))
        hub.screenSharingSeats = setOf(1)
        val outcome = LocalMatchOutcome.of(hub, me, opponentKey = { if (it.seatIndex == 0) "kims-key" else it.peerId })!!
        assertTrue("Seat 1 is the one on this screen", outcome.won)
        assertEquals(listOf("kims-key", "ai-2", "ai-3"), outcome.opponentPeerKeys)
        assertEquals(mapOf("kims-key" to "Kim"), outcome.opponentNames)

        hub.screenSharingSeats = emptySet()
        assertNull("a table that only shows the game has no Player of its own", LocalMatchOutcome.of(hub, me))
    }

    @Test
    fun aGuestCountsTheSeatItPlaysAndASpectatorNothing() {
        val seats = listOf(Seat(0, "h".repeat(64), "Host"), Seat(1, "1".repeat(64), "Two"), Seat(2, me, "You"), Seat(3, "3".repeat(64), "Four"))
        val hub = table(seats, PlayMode.WEBRTC_P2P, scores = listOf(20, 5, 0, 1))
        fun seenFrom(seat: Int) = SeatViews.guestTable(null, SeatViews.forSeat(hub, seat, shareKeys = false), PlayMode.WEBRTC_P2P)
        assertTrue(LocalMatchOutcome.of(seenFrom(2), me)!!.won)
        assertFalse(LocalMatchOutcome.of(seenFrom(0), me)!!.won)
        assertNull(LocalMatchOutcome.of(seenFrom(SeatViews.SPECTATOR), me))
        assertNull("a Hub of a live room without a Seat of its own", LocalMatchOutcome.of(hub, "b".repeat(64)))
    }

    @Test
    fun aMatchPlayedToItsTargetIsFinishedAndTheNextDealStartsAnother() {
        val controller = table(deal = 1, scores = emptyList(), game = "gin-rummy", seats = soloSeats.take(2))
        var steps = 0
        fun playOut() {
            while (!controller.isDealComplete() && steps++ < 200_000) {
                if (!controller.stepAiTurnIfNeeded()) controller.autoPlayForTimeout(controller.snapshot().activeSeatIndex)
            }
        }
        playOut()
        while (!controller.snapshot().isMatchOver && steps < 200_000) {
            assertFalse(LocalMatchOutcome.of(controller, me)!!.isFinished)
            controller.startNewDeal()
            playOut()
        }
        val end = LocalMatchOutcome.of(controller, me)!!
        assertTrue(end.isFinished)
        assertEquals(controller.cumulativeScores[0]!! >= controller.cumulativeScores[1]!!, end.won)
        controller.startNewDeal()
        assertEquals(1, controller.dealNumber)
        assertNull("nothing of the next Match is played yet", LocalMatchOutcome.of(controller, me))
    }

    /** In the JVM's tests, since the website loads its words at start-up and its tests have none. */
    @Test
    fun aPlayerWithoutANameIsShownByTheirSeat() {
        val keys = listOf("ai-1", "seat-0", "local-human-2", "turn-seat-1")
        assertEquals(listOf("🤖 Seat 2", "Seat 1", "Seat 3", "Seat 2"), keys.map { recordedPlayerName(it, emptyMap(), "en") })
        assertEquals("Platz 1", recordedPlayerName("seat-0", emptyMap(), "de"))
    }
}
