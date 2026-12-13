package com.cardgames.core

import com.cardgames.core.engine.DealScoreEntry
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.ConnectionEvent
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.multiplayer.ConnectionSwitchCoordinator
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.protocol.PausedMatchProtobufCodec
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import com.cardgames.core.protocol.UltrasonicAcousticModem
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Regression tests for the release PR's review findings in the protocol and multiplayer code. */
class PrFiveNetworkReviewFixesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun seats(n: Int) = (0 until n).map { i ->
        Seat(i, if (i == 0) "human-0" else "ai-$i", if (i == 0) "You" else "AI ${i + 1}", isAi = i > 0, playChips = 400L)
    }

    @Test
    fun loansCarriedIntoADealSurvivePauseAndResync() {
        val holdem = requireNotNull(registry.getPreset("texas-holdem"))
        val rules = holdem.defaultRuleset.copy(startingPlayChips = 400L).withHouseRule("bankruptcyMode", "PEER_OR_BANK_LOAN")
        val ctrl = TableMatchController("loans-1", holdem, rules, PlayMode.SOLO_AI, seats(3), Random(5))
        ctrl.seatChipStacks[0] = 0L
        ctrl.seatChipStacks[1] = 900L
        assertTrue(ctrl.borrowFromBank(0))
        assertTrue(ctrl.borrowFromPeer(borrowerSeat = 0, lenderSeat = 1))
        ctrl.startNewDeal(explicitSeed = 6L)
        val owed = ctrl.totalDebtForSeat(0)
        assertEquals(400L, owed)

        val paused = PausedMatchProtobufCodec.decodeList(PausedMatchProtobufCodec.encodeList(listOf(ctrl.exportPausedSnapshot()))).single()
        val resumed = TableMatchController.fromPausedSnapshot(paused, holdem, rules)
        assertEquals(owed, resumed.totalDebtForSeat(0))
        assertEquals(200L, resumed.peerDebtLedger[0 to 1])

        val resync = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(ctrl.exportResyncState())) as TableMessage.ResyncState
        val rejoined = TableMatchController.fromResyncState(resync, holdem, PlayMode.SOLO_AI)
        assertEquals(owed, rejoined.totalDebtForSeat(0))
        assertEquals(200L, rejoined.peerDebtLedger[0 to 1])
    }

    @Test
    fun resyncKeepsTheSpadesBagsCarriedIntoTheDeal() {
        val spades = requireNotNull(registry.getPreset("spades"))
        val all = (0 until 4).map { Seat(it, "ai-$it", "Bot ${it + 1}", isAi = true) }
        val rules = spades.defaultRuleset.withHouseRule("targetScore", "5000")
        val original = TableMatchController("bags-resync", spades, rules, PlayMode.SOLO_AI, all, Random(909))
        var sawCarried = false
        for (deal in 1..12) {
            if (deal > 1) assertTrue(original.triggerAction(0, "NEXT_DEAL"))
            repeat(2) { assertTrue(original.stepAiTurnIfNeeded()) }
            val state = original.exportResyncState()
            val decoded = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(state)) as TableMessage.ResyncState
            assertEquals(state.spadesBagsByTeam, decoded.spadesBagsByTeam)
            if (decoded.spadesBagsByTeam.values.any { it > 0 }) sawCarried = true
            val rebuilt = TableMatchController.fromResyncState(decoded, spades, PlayMode.SOLO_AI)
            assertEquals("deal $deal bags after resync", original.exportPausedSnapshot().spadesBagsByTeam, rebuilt.exportPausedSnapshot().spadesBagsByTeam)
            var guard = 0
            while (!original.isDealComplete() && guard++ < 400) assertTrue(original.stepAiTurnIfNeeded())
            if (sawCarried) break
        }
        assertTrue("The match must carry bags into a later deal", sawCarried)
    }

    @Test
    fun resyncBytesKeepTheLatestLedgerEntriesOfALongMatch() {
        val ledger = (1..300).map { DealScoreEntry(dealNumber = it, deltasBySeat = mapOf(0 to 1), totalsBySeat = mapOf(0 to it)) }
        val state = TableMessage.ResyncState("m", "hearts", "", 301, 1L, emptyList(), mapOf(0 to 300), emptyList(), emptyList(), dealScoreLedger = ledger)
        val decoded = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(state)) as TableMessage.ResyncState
        assertEquals((45..300).toList(), decoded.dealScoreLedger.map { it.dealNumber })
        val tooLong = state.copy(actionHistory = List(TableMessageProtobufCodec.MAX_PROTO_ACTIONS + 1) { "ACT:0:PASS" })
        assertThrows(IllegalArgumentException::class.java) { TableMessageProtobufCodec.encode(tooLong) }
    }

    @Test
    fun spacePaddedQrTextIsRejectedQuickly() {
        val text = "MCGT2Q:" + "  0".repeat(100_000)
        val started = System.nanoTime()
        MessageTurnCodec.extractCode(text)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("extractCode took $ms ms", ms < 2_000)
    }

    @Test
    fun switchingTheLastConnectedHumanAwayPausesAtOnce() {
        val switcher = ConnectionSwitchCoordinator(mapOf(0 to ConnectionKind.PASS_AND_PLAY), PlayTempo.TURN_BASED)
        val ev = switcher.requestSwitch(0, ConnectionKind.RELAY_ROOM_CODE, atSafePoint = true, nowMs = 1_000L)
        assertTrue(ev is ConnectionEvent.SwitchApplied && ev.matchPaused)
        assertTrue(switcher.isPaused)
    }

    @Test
    fun oneFeedCallWithEveryBurstStillDecodesThePacket() {
        val band = UltrasonicAcousticModem.AcousticBand.AUDIBLE_FALLBACK
        val payload = ByteArray(UltrasonicAcousticModem.MAX_CHUNK_BYTES * 5) { (it * 7).toByte() }
        val bursts = UltrasonicAcousticModem.modulatePacket(UltrasonicAcousticModem.PacketType.JOIN_INVITE, payload, band, packetId = 3)
        val recording = ShortArray(bursts.sumOf { it.size } + band.symbolSamples * 2)
        var offset = 0
        for (b in bursts) { b.copyInto(recording, offset); offset += b.size }
        var packet: UltrasonicAcousticModem.DecodedPacket? = null
        UltrasonicAcousticModem.StreamDemodulator(band).feed(recording, onPacket = { packet = it })
        assertArrayEquals(payload, packet?.payload)
    }
}
