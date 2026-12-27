package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.multiplayer.TvParty
import com.cardgames.core.multiplayer.TvPartyLink
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import com.cardgames.core.table.QuickCallout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPartyTest {
    private class FakeLink : TvPartyLink {
        var opened = 0
        val sent = mutableListOf<Pair<String, TableMessage.PartyState>>()
        val watched = mutableListOf<String>()
        var stopped = 0
        override fun openRoom() { opened++ }
        override fun send(peerId: String, message: TableMessage) { sent += peerId to message as TableMessage.PartyState }
        override fun watchTable(roomCode: String) { watched += roomCode }
        override fun stopWatching() { stopped++ }
        fun last(peer: String) = sent.last { it.first == peer }.second
    }

    private val link = FakeLink()
    private val party = TvParty(link) {}

    private fun join(id: String, name: String = id, at: Long = 0) = party.onPhoneMessage(id, TableMessage.PartyUpdate(name), at)
    private fun openTable(id: String, code: String, at: Long = 0) =
        party.onPhoneMessage(id, TableMessage.PartyUpdate(id, code, "go_fish"), at)

    private fun party(vararg ids: String) {
        party.start()
        party.onRoomOpen("PARTY1", 0)
        ids.forEach { join(it) }
    }

    @Test
    fun firstPhoneToJoinIsHostAndEveryoneIsToldWho() {
        party("ana", "ben", "cy")
        assertEquals("ana", party.host?.peerId)
        assertTrue(link.last("ana").youAreHost)
        assertFalse(link.last("cy").youAreHost)
        assertEquals("ana", link.last("cy").hostName)
        assertEquals(listOf("ana", "ben", "cy"), link.last("ben").playerNames)
    }

    @Test
    fun onlyTheHostsTableIsShownAndPassedOn() {
        party("ana", "ben")
        openTable("ben", "BENS01")
        assertNull(party.tableCode)
        openTable("ana", "table1")
        assertEquals(listOf("TABLE1"), link.watched)
        assertEquals("TABLE1", link.last("ben").tableRoomCode)
        assertEquals("go_fish", link.last("ben").presetId)
        // Saying the same thing again changes nothing on screen.
        openTable("ana", "TABLE1")
        assertEquals(1, link.watched.size)
        join("ana")
        assertNull(party.tableCode)
        assertEquals(1, link.stopped)
        assertEquals("", link.last("ben").tableRoomCode)
    }

    @Test
    fun leavingHostHandsOverAtOnceAndADroppedHostAfterAWhile() {
        party("ana", "ben", "cy")
        party.onPhoneMessage("ana", TableMessage.PartyUpdate("ana", leaving = true), 0)
        assertEquals("ben", party.host?.peerId)
        assertTrue(link.last("ben").youAreHost)

        party.onPhoneDisconnected("ben", 1_000)
        party.tick(1_000 + TvParty.HOST_AWAY_MS - 1)
        assertEquals("ben", party.host?.peerId)
        party.tick(1_000 + TvParty.HOST_AWAY_MS)
        assertEquals("cy", party.host?.peerId)
        // Back later: a player again, not the host.
        join("ben", at = 60_000)
        assertEquals(listOf("cy", "ben"), party.players.map { it.peerId })
    }

    @Test
    fun hostWhoComesBackInTimeKeepsTheParty() {
        party("ana", "ben")
        party.onPhoneDisconnected("ana", 0)
        assertTrue(party.host!!.isAway)
        join("ana", at = 10_000)
        party.tick(500_000)
        assertEquals("ana", party.host?.peerId)
        assertFalse(party.host!!.isAway)
    }

    @Test
    fun aRunningTableOutlastsAShortHostDropThenEndsWithIt() {
        party("ana", "ben")
        openTable("ana", "TABLE1")
        party.onPhoneDisconnected("ana", 0)
        party.tick(TvParty.HOST_AWAY_MS + 1)
        assertEquals("TABLE1", party.tableCode)
        party.tick(TvParty.PLAYER_AWAY_MS)
        assertEquals("ben", party.host?.peerId)
        assertNull(party.tableCode)
    }

    @Test
    fun handoverSkipsPhonesThatHaveDroppedOut() {
        party("ana", "ben", "cy")
        party.onPhoneDisconnected("ben", 0)
        party.onPhoneMessage("ana", TableMessage.PartyUpdate("ana", leaving = true), 1_000)
        assertEquals("cy", party.host?.peerId)
    }

    @Test
    fun aTvThatLosesItsOwnConnectionTriesAgainAndKeepsEveryonesPlace() {
        party("ana", "ben")
        party.onRoomFailed("offline", 0)
        party.tick(TvParty.RETRY_MS - 1)
        assertEquals(1, link.opened)
        party.tick(TvParty.RETRY_MS)
        assertEquals(2, link.opened)
        party.tick(1_000_000)
        assertEquals(2, party.players.size)
        party.onRoomOpen("PARTY1", 1_000_000)
        party.tick(1_000_001)
        assertEquals(listOf("ana", "ben"), party.players.map { it.peerId })
        join("ana", at = 1_000_500)
        assertEquals("ana", party.host?.peerId)
    }

    @Test
    fun aFailedTableConnectionIsRetriedButAnAbsentHubIsWaitedFor() {
        party("ana")
        openTable("ana", "TABLE1")
        party.onTableHostLost()
        party.tick(10_000)
        assertEquals(1, link.watched.size)
        party.onTableFailed("offline", 10_000)
        party.tick(10_000 + TvParty.RETRY_MS)
        assertEquals(listOf("TABLE1", "TABLE1"), link.watched)
    }

    @Test
    fun theTvShowsOnlySpectatorViews() {
        val preset = DefaultFamilyRegistry.create().allPresets().first { it.minPlayers <= 3 && it.maxPlayers >= 3 }
        val hub = TableMatchController(
            matchId = "m1", preset = preset, ruleset = preset.defaultRuleset, playMode = PlayMode.PASS_AND_PLAY,
            seats = (0..2).map { Seat(seatIndex = it, peerId = "p$it", displayName = "P$it", isAi = false) },
            explicitInitialSeed = 42L
        )
        party("ana")
        openTable("ana", "TABLE1")
        party.onTableMessage(SeatViews.forSeat(hub, 1))
        assertNull(party.table)
        party.onTableMessage(SeatViews.forSeat(hub, SeatViews.SPECTATOR))
        val snap = party.table!!.snapshot()
        assertTrue(snap.isSpectatorView)
        assertTrue(snap.handCards.isEmpty())
        assertTrue(party.tableConnected)

        // The TV also shows what Players call out, but not from a table that it has left.
        party.onTableMessage(TableMessage.Callout("m0", 2, QuickCallout.NICE_PLAY))
        assertTrue(party.callouts.isEmpty())
        party.onTableMessage(TableMessage.Callout("m1", 2, QuickCallout.NICE_PLAY))
        assertEquals(listOf(2 to QuickCallout.NICE_PLAY), party.callouts.map { it.seatIndex to it.callout })
    }

    @Test
    fun anOpenTableCanBeShownWithoutAParty() {
        party.showTable(" abc123 ")
        assertEquals(listOf("ABC123"), link.watched)
        assertEquals(0, link.opened)
        party.showTable("no!")
        assertEquals(1, link.watched.size)
    }

    @Test
    fun onlyTheHostLearnsWhichPhoneIsWhichAndWhoIsAway() {
        party("ana", "ben", "cy")
        party.onPhoneDisconnected("ben", 0)
        assertEquals(listOf("ana", "", "cy"), link.last("ana").playerIds)
        assertTrue(link.last("cy").playerIds.isEmpty())
    }

    @Test
    fun aPhoneThatMistookThePartyForATableIsToldAndNotCounted() {
        party()
        party.onPhoneMessage("ana", TableMessage.PeerHello("PARTY1", "ana", "Ana"), 0)
        assertTrue(party.players.isEmpty())
        assertEquals(-1, link.last("ana").yourIndex)
    }

    @Test
    fun badTableCodesAreIgnored() {
        party("ana")
        openTable("ana", "../x")
        assertNull(party.tableCode)
    }

    @Test
    fun partyMessagesSurviveTheWire() {
        val update = TableMessage.PartyUpdate("Zoë", "ABC123", "go_fish", leaving = true)
        assertEquals(update, TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(update)))
        val state = TableMessage.PartyState(listOf("Zoë", "", "Bo"), 0, 2, "ABC123", "go_fish", listOf("a", "", "c"))
        assertEquals(state, TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(state)))
        val empty = TableMessage.PartyState(emptyList(), -1, -1)
        assertEquals(empty, TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(empty)))
    }
}
