package com.cardgames.core

import com.cardgames.core.engine.DealScoreEntry
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.HubHandover
import com.cardgames.core.multiplayer.RemoteMoveGate
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.protocol.PausedMatchProtobufCodec
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import com.cardgames.core.storage.PausedMatchSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A new Match at a table that just finished one: its Deals count from 1 again. */
class RematchTest {
    private val registry = DefaultFamilyRegistry.create()

    /** A table that has just finished a whole Match of [presetId]: Seat 0 is the Hub's, Seat 1 a Guest's. */
    private fun finishedMatch(presetId: String): TableMatchController {
        val preset = registry.getPreset(presetId)!!
        val n = preset.recommendedPlayers.first().coerceAtLeast(2)
        val seats = (0 until n).map { Seat(it, "p$it", "P$it", isAi = it > 1) }
        val hub = TableMatchController("m-$presetId", preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, seats, explicitInitialSeed = 77)
        var steps = 0
        while (!hub.snapshot().isMatchOver) {
            assertTrue("$presetId never ends", steps++ < 60_000)
            if (hub.isDealComplete()) hub.triggerAction(0, "NEXT_DEAL:${1000L + steps}") else hub.playOne()
        }
        return hub
    }

    private fun TableMatchController.playOne() {
        if (!stepAiTurnIfNeeded()) assertTrue(autoPlayForTimeout(snapshot().activeSeatIndex))
    }

    private fun send(hub: TableMatchController, guest: TableMatchController?): TableMatchController {
        val wire = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(SeatViews.forSeat(hub, 1))) as TableMessage.SeatView
        return SeatViews.guestTable(guest, wire, PlayMode.WEBRTC_P2P)
    }

    @Test
    fun guestsFollowTheHubIntoTheNextMatch() {
        for (id in listOf("hearts", "crazy-eights", "gin-rummy", "cribbage", "spades")) {
            val hub = finishedMatch(id)
            var guest = send(hub, null)
            assertTrue(id, guest.snapshot().isMatchOver)
            val late = SeatViews.forSeat(hub, 1)
            // The Guest asks for the next Match itself, as the button on its screen does.
            assertTrue(id, guest.triggerAction(1, "NEXT_DEAL"))
            val ask = SeatViews.pendingMoves(guest).single()
            val sequence = RemoteMoveGate.sequenceOf(guest.dealNumber, guest.currentActionCount() - 1)
            assertEquals(id, RemoteMoveGate.Verdict.APPLY, RemoteMoveGate.check(hub, 1, ask, sequence))
            assertTrue(id, hub.applySerializedAction(RemoteMoveGate.parse(ask)!!.forHub(hubSeed = 5)))
            assertEquals(id, 1, hub.dealNumber)
            guest = send(hub, guest)
            fun assertSame(where: String) {
                val here = hub.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
                val there = guest.snapshot()
                assertEquals("$id $where", here.handCards, there.handCards)
                assertEquals("$id $where", here.cumulativeScores, there.cumulativeScores)
                assertEquals("$id $where", hub.dealNumber, guest.dealNumber)
                assertFalse("$id $where", there.isMatchOver)
            }
            assertSame("after the first deal")
            repeat(4) {
                hub.playOne()
                guest = send(hub, guest)
                assertSame("after move $it")
            }
            // A view of the finished Match that arrives late still changes nothing.
            guest = SeatViews.guestTable(guest, late, PlayMode.WEBRTC_P2P)
            assertSame("after a late view")
        }
    }

    @Test
    fun aRematchStaysNewAfterTheHubReloadsOrHandsOver() {
        val hub = finishedMatch("crazy-eights")
        hub.triggerAction(0, "NEXT_DEAL:9")
        hub.playOne()
        val guest = send(hub, null)
        val reloaded = reopen(hub)
        val handedOver = HubHandover.unpack(
            TableMessage.TableHandover(hub.matchId, "h1", state = HubHandover.pack(hub, "p1", emptyList())!!.state),
            registry, PlayMode.LAN_TCP_P2P
        )
        for (next in listOf(reloaded, handedOver!!)) {
            assertEquals(hub.matchRound, next.matchRound)
            next.playOne()
            val seen = send(next, guest)
            assertEquals(next.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).tableCards, seen.snapshot().tableCards)
        }
    }

    private fun reopen(table: TableMatchController): TableMatchController {
        val saved: PausedMatchSnapshot = PausedMatchProtobufCodec.decodeList(
            PausedMatchProtobufCodec.encodeList(listOf(table.exportPausedSnapshot()))
        ).single()
        return TableMatchController.fromPausedSnapshot(saved, table.preset, table.ruleset)
    }

    @Test
    fun theScoreSheetStartsAgainWithEachMatch() {
        val table = finishedMatch("hearts")
        val first = table.snapshot().dealScoreLedger
        assertEquals((1..first.size).toList(), first.map { it.dealNumber })
        table.triggerAction(0, "NEXT_DEAL:31")
        assertEquals(emptyList<DealScoreEntry>(), table.snapshot().dealScoreLedger)
        while (!table.isDealComplete()) table.playOne()
        val sheet = table.snapshot().dealScoreLedger
        assertEquals(1, sheet.size)
        assertEquals(table.snapshot().cumulativeScores, sheet.single().totalsBySeat)
    }

    @Test
    fun aSavedMatchKeepsItsScoreSheet() {
        val table = finishedMatch("hearts")
        val sheet = table.snapshot().dealScoreLedger
        assertTrue(sheet.size > 1)
        assertEquals(sheet, reopen(table).snapshot().dealScoreLedger)
        table.triggerAction(0, "NEXT_DEAL:31")
        while (!table.isDealComplete()) table.playOne()
        table.triggerAction(0, "NEXT_DEAL:32")
        table.playOne()
        assertNotNull(table.snapshot().dealScoreLedger.singleOrNull())
        assertEquals(table.snapshot().dealScoreLedger, reopen(table).snapshot().dealScoreLedger)
    }
}
