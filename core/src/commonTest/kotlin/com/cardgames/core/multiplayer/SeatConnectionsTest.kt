package com.cardgames.core.multiplayer

import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SeatConnectionsTest {
    @Test
    fun everyConnectionSitsInExactlyOneBucket() {
        assertEquals(
            listOf(ConnectionKind.PASS_AND_PLAY, ConnectionKind.SPLIT_TABLE),
            ConnectionKind.inBucket(ConnectionBucket.LOCAL)
        )
        assertTrue(ConnectionKind.QR_SCAN.bucket == ConnectionBucket.SAME_ROOM)
        assertTrue(ConnectionKind.MESSENGER_TURN_CODES.bucket == ConnectionBucket.REMOTE)
        for (mode in PlayMode.entries) ConnectionKind.fromLegacyPlayMode(mode) // every legacy mode maps
    }

    @Test
    fun realTimeGamesRefuseTurnByTurnAndPassAndPlay() {
        val refused = ConnectionKind.entries.filterNot { it.isAllowedFor(PlayTempo.REAL_TIME_REFLEX) }
        assertEquals(
            setOf(ConnectionKind.PASS_AND_PLAY, ConnectionKind.NFC_TAP, ConnectionKind.QR_SCAN, ConnectionKind.AUDIO_MODEM, ConnectionKind.MESSENGER_TURN_CODES),
            refused.toSet()
        )
        assertTrue(ConnectionKind.entries.all { it.isAllowedFor(PlayTempo.TURN_BASED) })
        assertTrue(ConnectionKind.RELAY_ROOM_CODE.isLatencySensitiveIn(PlayTempo.REAL_TIME_REFLEX))
        assertFalse(ConnectionKind.SAME_WIFI.isLatencySensitiveIn(PlayTempo.REAL_TIME_REFLEX))
    }

    @Test
    fun browserOffersOnlyWhatABrowserCanDo() {
        val browser = ConnectionKind.availableOn(ClientPlatform.BROWSER, PlayTempo.TURN_BASED).toSet()
        assertFalse(ConnectionKind.NEARBY in browser)
        assertFalse(ConnectionKind.USB_CABLE in browser)
        assertFalse(ConnectionKind.SAME_WIFI in browser)
        assertTrue(ConnectionKind.RELAY_ROOM_CODE in browser)
    }

    @Test
    fun mixedTableValidates() {
        val ok = SeatConnectionPolicy.validate(
            humanSeats = setOf(0, 1, 2, 3),
            aiSeats = setOf(4),
            connections = mapOf(
                0 to ConnectionKind.PASS_AND_PLAY,
                1 to ConnectionKind.PASS_AND_PLAY,
                2 to ConnectionKind.SAME_WIFI,
                3 to ConnectionKind.RELAY_ROOM_CODE
            ),
            tempo = PlayTempo.TURN_BASED
        )
        assertEquals(emptyList(), ok)
        assertEquals(
            listOf(ConnectionRefusal.NO_HUMAN_PLAYER),
            SeatConnectionPolicy.validate(emptySet(), setOf(0, 1), emptyMap(), PlayTempo.TURN_BASED)
        )
        assertEquals(
            listOf(ConnectionRefusal.NOT_ALLOWED_FOR_TEMPO),
            SeatConnectionPolicy.validate(setOf(0, 1), emptySet(), mapOf(0 to ConnectionKind.SPLIT_TABLE, 1 to ConnectionKind.MESSENGER_TURN_CODES), PlayTempo.REAL_TIME_REFLEX)
        )
    }

    @Test
    fun switchWaitsForSafePointAndHoldsSeat() {
        val c = ConnectionSwitchCoordinator(
            mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.RELAY_ROOM_CODE),
            PlayTempo.TURN_BASED,
            holdGraceMs = 1_000
        )
        // Seat 1's live link has joined, so a human is still connected while seat 0 is held.
        assertTrue(c.onConnected(1, nowMs = 0).isEmpty())
        // Seat 0 asks during its own turn: queued. A live target is held until its link reports in.
        assertIs<ConnectionEvent.SwitchQueued>(
            c.requestSwitch(0, ConnectionKind.BROWSER_DIRECT_INVITE, atSafePoint = ConnectionSwitchCoordinator.isSafePoint(PlayTempo.TURN_BASED, 0, 0, false), nowMs = 0)
        )
        assertEquals(ConnectionKind.PASS_AND_PLAY, c.connectionOf(0))
        val applied = c.onSafePoint(0, nowMs = 10)
        assertIs<ConnectionEvent.SwitchApplied>(applied)
        assertTrue(c.isHeld(0))
        assertTrue(c.isTimerPaused(0))
        assertTrue(c.blocksAiTakeover(0))
        // Reconnects in time: released.
        assertEquals(listOf<ConnectionEvent>(ConnectionEvent.SeatResumed(0)), c.onConnected(0, nowMs = 500))
        assertFalse(c.isHeld(0))
        assertTrue(c.log.size >= 3)
    }

    @Test
    fun liveSeatThatNeverJoinedDoesNotKeepMatchRunning() {
        val c = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.RELAY_ROOM_CODE, 1 to ConnectionKind.BROWSER_DIRECT_INVITE), PlayTempo.TURN_BASED, holdGraceMs = 100)
        assertTrue(c.onConnected(0, 0).isEmpty())
        val events = c.onDisconnected(0, 0)
        assertTrue(ConnectionEvent.SeatHeld(0) in events)
        assertTrue(ConnectionEvent.MatchPaused in events)
    }

    @Test
    fun switchIntoLocalNeedsPrivacyHandoff() {
        val c = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.RELAY_ROOM_CODE, 1 to ConnectionKind.PASS_AND_PLAY), PlayTempo.TURN_BASED)
        val e = c.requestSwitch(0, ConnectionKind.PASS_AND_PLAY, atSafePoint = true, nowMs = 0)
        assertIs<ConnectionEvent.SwitchApplied>(e)
        assertTrue(e.needsPrivacyHandoff)
        assertFalse(c.isHeld(0))
    }

    @Test
    fun realTimeSwitchesWaitForDealBoundaryAndRefuseTurnCodes() {
        val c = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.SPLIT_TABLE, 1 to ConnectionKind.RELAY_ROOM_CODE), PlayTempo.REAL_TIME_REFLEX)
        assertEquals(
            ConnectionEvent.SwitchRefused(1, ConnectionRefusal.NOT_ALLOWED_FOR_TEMPO),
            c.requestSwitch(1, ConnectionKind.MESSENGER_TURN_CODES, atSafePoint = true, nowMs = 0)
        )
        assertFalse(ConnectionSwitchCoordinator.isSafePoint(PlayTempo.REAL_TIME_REFLEX, 1, activeSeatIndex = 0, dealComplete = false))
        assertIs<ConnectionEvent.SwitchQueued>(c.requestSwitch(1, ConnectionKind.SPLIT_TABLE, atSafePoint = false, nowMs = 0))
        assertEquals(1, c.onDealBoundary(nowMs = 5).size)
        assertEquals(ConnectionKind.SPLIT_TABLE, c.connectionOf(1))
    }

    @Test
    fun holdExpiresToAiAndMatchPausesWithoutHumans() {
        val c = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.RELAY_ROOM_CODE, 1 to ConnectionKind.BROWSER_DIRECT_INVITE), PlayTempo.TURN_BASED, holdGraceMs = 100)
        // Live seats count as connected only once their links join.
        assertTrue(c.onConnected(0, 0).isEmpty())
        assertTrue(c.onConnected(1, 0).isEmpty())
        assertEquals(listOf<ConnectionEvent>(ConnectionEvent.SeatHeld(0)), c.onDisconnected(0, 0))
        val events = c.onDisconnected(1, 0)
        assertTrue(ConnectionEvent.MatchPaused in events)
        assertTrue(c.isPaused)
        assertTrue(ConnectionEvent.HoldExpired(0) in c.tick(150))
        assertFalse(c.blocksAiTakeover(0))
        val back = c.onConnected(1, 200)
        assertTrue(ConnectionEvent.MatchResumed in back)
        assertFalse(c.isPaused)
    }

    @Test
    fun turnCodeSeatsAreNeverOnALiveHold() {
        val c = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.RELAY_ROOM_CODE), PlayTempo.TURN_BASED, holdGraceMs = 100)
        assertIs<ConnectionEvent.SwitchApplied>(c.requestSwitch(1, ConnectionKind.MESSENGER_TURN_CODES, atSafePoint = true, nowMs = 0))
        assertFalse(c.isHeld(1))
        assertTrue(c.tick(1_000).none { it is ConnectionEvent.HoldExpired })
        assertTrue(c.onDisconnected(1, 1_000).isEmpty())
    }

    @Test
    fun aNewLiveConnectionGetsAFreshHoldAfterAnExpiredOne() {
        val c = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.RELAY_ROOM_CODE), PlayTempo.TURN_BASED, holdGraceMs = 100)
        c.onDisconnected(1, 0)
        assertTrue(ConnectionEvent.HoldExpired(1) in c.tick(150))
        assertFalse(c.blocksAiTakeover(1))
        c.requestSwitch(1, ConnectionKind.BROWSER_DIRECT_INVITE, atSafePoint = true, nowMs = 200)
        assertTrue(c.blocksAiTakeover(1))
        assertTrue(ConnectionEvent.HoldExpired(1) in c.tick(350))
    }

    @Test
    fun switchingASeatOntoThisScreenEndsAPause() {
        val c = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.RELAY_ROOM_CODE, 1 to ConnectionKind.BROWSER_DIRECT_INVITE), PlayTempo.TURN_BASED)
        c.onDisconnected(0, 0)
        c.onDisconnected(1, 0)
        assertTrue(c.isPaused)
        val ev = assertIs<ConnectionEvent.SwitchApplied>(c.requestSwitch(0, ConnectionKind.PASS_AND_PLAY, atSafePoint = true, nowMs = 10))
        assertTrue(ev.matchResumed)
        assertFalse(c.isPaused)
    }

    @Test
    fun queuedSplitSwitchesCantOverfillTheScreen() {
        val seats = mapOf(
            0 to ConnectionKind.SPLIT_TABLE, 1 to ConnectionKind.SPLIT_TABLE, 2 to ConnectionKind.SPLIT_TABLE,
            3 to ConnectionKind.RELAY_ROOM_CODE, 4 to ConnectionKind.RELAY_ROOM_CODE
        )
        val c = ConnectionSwitchCoordinator(seats, PlayTempo.REAL_TIME_REFLEX)
        assertIs<ConnectionEvent.SwitchQueued>(c.requestSwitch(3, ConnectionKind.SPLIT_TABLE, atSafePoint = false, nowMs = 0))
        // The queued switch holds the fourth place, so another request is refused straight away.
        assertEquals(
            ConnectionEvent.SwitchRefused(4, ConnectionRefusal.SPLIT_TABLE_FULL),
            c.requestSwitch(4, ConnectionKind.SPLIT_TABLE, atSafePoint = true, nowMs = 0)
        )
        assertIs<ConnectionEvent.SwitchApplied>(c.onDealBoundary(5).single())
        assertEquals(4, c.currentConnections().count { it.value == ConnectionKind.SPLIT_TABLE })
    }

    @Test
    fun hubRelayAuthorisesLinksAndDeduplicates() {
        val hub = HubRelay()
        hub.bind("cam-lan", 2)
        hub.bind("dee-relay", 3)
        val bad = hub.acceptFromLink("cam-lan", 3, "play:1")
        assertIs<HubRelay.Outcome.Rejected>(bad)
        val ok = hub.acceptFromLink("cam-lan", 2, "play:1")
        assertIs<HubRelay.Outcome.Accepted>(ok)
        assertEquals(setOf("dee-relay"), ok.forwardTo)
        val local = hub.acceptLocal(0, "play:2")
        assertIs<HubRelay.Outcome.Accepted>(local)
        assertEquals(setOf("cam-lan", "dee-relay"), local.forwardTo)

        val rx = HubRelay.Receiver()
        assertTrue(rx.shouldApply(1))
        assertFalse(rx.shouldApply(1))
        assertTrue(rx.shouldApply(2))
        assertFailsWith<IllegalStateException> { rx.shouldApply(5) }
    }
}
