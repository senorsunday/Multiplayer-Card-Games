package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.TurnWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Whose turn an alert is about, at real tables. */
class TurnWatchTableTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(presetId: String, seats: List<Seat>) = requireNotNull(registry.getPreset(presetId)).let { preset ->
        TableMatchController("turn-watch", preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
    }

    private val people = List(4) { Seat(it, "peer-$it", "Player $it") }

    @Test
    fun onlyTheSeatOnTurnIsWaitedFor() {
        val snapshot = table("crazy-eights", people).snapshot()
        for (seat in people.indices) assertEquals(seat == snapshot.activeSeatIndex, TurnWatch.waitsFor(snapshot, setOf(seat)))
        assertFalse("A spectator has no turn", TurnWatch.waitsFor(snapshot.copy(isSpectatorView = true), setOf(snapshot.activeSeatIndex)))
        assertFalse("The Deal is over", TurnWatch.waitsFor(snapshot.copy(dealComplete = true), setOf(snapshot.activeSeatIndex)))
    }

    @Test
    fun aSeatThatAnAiPlaysForWaitsForNobody() {
        val controller = table("crazy-eights", people)
        val seat = controller.snapshot().activeSeatIndex
        controller.setSeatBotTakeover(seat, true)
        assertFalse(TurnWatch.waitsFor(controller.snapshot(), setOf(seat)))
    }

    @Test
    fun reflexGamesHaveNoTurns() {
        for (preset in registry.allPresets()) {
            assertEquals(preset.id, preset.playTempo != PlayTempo.REAL_TIME_REFLEX, TurnWatch.hasTurns(preset))
        }
    }
}
