package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.HubHandover
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HubHandoverTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(presetId: String, moves: Int): TableMatchController {
        val preset = registry.getPreset(presetId)!!
        val seats = List(preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers) {
            Seat(it, "p$it", "P$it", isAi = it > 0, aiDifficultyTier = 3, aiRunnerPeerId = if (it > 0) "p0" else null)
        }
        return TableMatchController("m-$presetId", preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats, explicitInitialSeed = 11L).also { t ->
            t.botHeldSeats += 0
            repeat(moves) { if (!t.isDealComplete()) t.stepAiTurnIfNeeded() }
        }
    }

    private fun moved(table: TableMatchController): TableMatchController? {
        val packed = HubHandover.pack(table, "p9", emptyList()) ?: return null
        val message = TableMessage.TableHandover(table.matchId, "h", packed.state, packed.pendingRulesetCode)
        val received = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(message)) as TableMessage.TableHandover
        val copy = assertNotNull(HubHandover.unpack(received, registry, table.playMode), "${table.preset.id} arrived but can't be rebuilt")
        assertEquals(packed.fingerprint, HubHandover.fingerprint(copy), table.preset.id)
        return copy
    }

    @Test
    fun everyGameCanMoveMidDeal() {
        val stuck = registry.allPresets().map { it.id }.filter { id -> moved(table(id, moves = 9)) == null }
        assertEquals(emptyList(), stuck)
    }

    @Test
    fun finishedDealMovesWithItsScoresAndGoesOn() {
        for (id in listOf("spades", "hearts", "gin-rummy", "cribbage")) {
            val table = table(id, moves = 2_000)
            assertTrue(table.isDealComplete(), id)
            val copy = assertNotNull(moved(table), id)
            assertEquals(table.cumulativeScores.toMap(), copy.cumulativeScores.toMap(), id)
            copy.startNewDeal(explicitSeed = 5L)
            assertEquals(table.dealNumber + 1, copy.dealNumber, id)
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
