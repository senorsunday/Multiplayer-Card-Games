package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.games.TableGame
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A TV or a Spectator watches from no Seat, so the middle of its table holds only what every Player sees there. */
class SpectatorTableTest {
    private val presets = DefaultFamilyRegistry.create().allPresets().associateBy { it.id }

    @Test
    fun `a card the host draws in private stays off the TV`() {
        for (id in listOf("six-card-golf", "nine-card-golf", "golf-grid", "cabo-cambio", "four-card-peek-swap", "hokm")) {
            val preset = presets.getValue(id)
            var private = 0
            for (seed in 1L..8L) {
                val seats = (0 until preset.minPlayers.coerceAtLeast(2)).map { Seat(it, "p$it", "P$it", isAi = true) }
                val hub = TableMatchController("tv$seed", preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats, explicitInitialSeed = seed)
                var steps = 0
                while (!hub.isDealComplete() && steps++ < 150) {
                    val views = seats.map { open(hub, it.seatIndex) }
                    val everybody = views.reduce { a, b -> a.intersect(b) }
                    if (views[0] != everybody) private++
                    val tv = SeatViews.guestTable(null, SeatViews.forSeat(hub, SeatViews.SPECTATOR), PlayMode.WEBRTC_P2P).snapshot(isSpectator = true)
                    assertEquals("$id seed $seed step $steps", everybody, tv.tableCards.filterNot { TableGame.isFaceDown(it) }.map { it.id }.toSet())
                    hub.stepAiTurnIfNeeded()
                }
            }
            assertTrue("$id: the host never held a card of its own", private > 0)
        }
    }

    private fun open(hub: TableMatchController, seat: Int) =
        hub.snapshot(seat, forceViewerSeat = true).tableCards.filterNot { TableGame.isFaceDown(it) }.map { it.id }.toSet()
}
