package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.HubHandover
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HubHandoverTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(presetId: String, moves: Int): TableMatchController {
        val preset = registry.getPreset(presetId)!!
        val seats = List(preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers) {
            Seat(it, "p$it", "P$it", isAi = it > 0, aiDifficultyTier = 3, aiRunnerPeerId = if (it > 0) "p0" else null)
        }
        return TableMatchController("m-$presetId", preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats, explicitInitialSeed = 11L).also { t ->
            t.setSeatBotTakeover(0, true)
            repeat(moves) { if (!t.isDealComplete()) t.stepAiTurnIfNeeded() }
        }
    }

    private fun moved(table: TableMatchController): TableMatchController? {
        val packed = HubHandover.pack(table, "p9", emptyList()) ?: return null
        val message = TableMessage.TableHandover(table.matchId, "h", packed.state, packed.pendingRulesetCode)
        val received = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(message)) as TableMessage.TableHandover
        val copy = checkNotNull(HubHandover.unpack(received, registry, table.playMode)) { "${table.preset.id} arrived but can't be rebuilt" }
        assertEquals(table.preset.id, packed.fingerprint, HubHandover.fingerprint(copy))
        return copy
    }

    @Test
    fun everyGameCanMoveMidDeal() {
        val stuck = registry.allPresets().map { it.id }.filter { id -> moved(table(id, moves = 9)) == null }
        assertEquals(emptyList<String>(), stuck)
    }

    @Test
    fun finishedDealMovesWithItsScoresAndGoesOn() {
        for (id in listOf("spades", "hearts", "gin-rummy", "cribbage")) {
            val table = table(id, moves = 2_000)
            assertTrue(id, table.isDealComplete())
            val copy = checkNotNull(moved(table)) { id }
            assertEquals(id, table.cumulativeScores.toMap(), copy.cumulativeScores.toMap())
            copy.startNewDeal(explicitSeed = 5L)
            assertEquals(id, table.dealNumber + 1, copy.dealNumber)
        }
    }

    @Test
    fun fingerprintTellsTablesApart() {
        val table = table("spades", moves = 6)
        assertEquals(HubHandover.fingerprint(table), HubHandover.fingerprint(table("spades", moves = 6)))
        assertNotEquals(HubHandover.fingerprint(table), HubHandover.fingerprint(table("spades", moves = 7)))
        val base = table.exportResyncState()
        val otherDeal = TableMatchController.fromResyncState(base.copy(dealSeed = 12L, actionHistory = emptyList()), table.preset, table.playMode)
        assertNotEquals(HubHandover.fingerprint(table), HubHandover.fingerprint(otherDeal))
    }
}
