package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TablePhase
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.RemoteMoveGate
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.protocol.SeatViewCodec
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SeatViewTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun hubFor(presetId: String, seed: Int, guestSeat: Int = 1): TableMatchController? {
        val preset = registry.getPreset(presetId) ?: return null
        val n = (preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers).coerceAtLeast(2).coerceAtMost(preset.maxPlayers)
        if (guestSeat >= n) return null
        val seats = (0 until n).map { Seat(it, "p$it", "P$it", isAi = it != 0 && it != guestSeat) }
        return runCatching {
            TableMatchController("m-$presetId", preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, seats, Random(seed))
        }.getOrNull()
    }

    private fun TableUiSnapshot.allCards(): List<Card> =
        tableCards + handCards + lastCompletedTrickCards.map { it.second } +
            (lastDealSummary?.let { s -> s.boardCards + s.extraCards + s.rows.flatMap { it.revealedCards } } ?: emptyList())

    @Test
    fun aSeatViewSurvivesTheWireForEveryGame() {
        var checked = 0
        for (preset in registry.allPresets()) {
            val hub = hubFor(preset.id, 7) ?: continue
            hub.stepAllPendingAiTurns(8)
            val message = SeatViews.forSeat(hub, 1)
            val wire = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(message)) as TableMessage.SeatView
            assertEquals(message, wire)
            val expected = hub.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
            val decoded = SeatViewCodec.decode(wire.view)
            assertEquals(preset.id, expected.copy(ruleset = decoded.ruleset), decoded)
            assertEquals(preset.id, expected.ruleset.presetId, decoded.ruleset.presetId)
            checked++
        }
        assertTrue("checked $checked games", checked > 50)
    }

    @Test
    fun aGuestsViewHoldsNoOtherSeatsHiddenCards() {
        var checked = 0
        for (preset in registry.allPresets()) {
            for (seed in 1..3) {
                val hub = hubFor(preset.id, seed) ?: continue
                val guest = SeatViewCodec.decode(SeatViews.forSeat(hub, 1).view)
                val spectator = SeatViewCodec.decode(SeatViews.forSeat(hub, SeatViews.SPECTATOR).view)
                assertTrue(preset.id, spectator.handCards.isEmpty())
                assertTrue(preset.id, spectator.isSpectatorView)
                for (other in hub.seats.indices) {
                    if (other == 1) continue
                    val otherView = hub.snapshot(defaultViewerSeat = other, forceViewerSeat = true)
                    // Cards another Seat has shown (face up in its hand) are public.
                    val shown = guest.visibleSeatCards.filter { it.seatIndex == other }.flatMap { it.cards }.toSet()
                    val hidden = otherView.handCards.toSet() - shown - guest.tableCards.toSet()
                    val leaked = (guest.allCards() + guest.visibleSeatCards.filter { it.seatIndex != other }.flatMap { it.cards })
                        .filter { it in hidden && it !in guest.handCards }
                    assertTrue("${preset.id} seed $seed: Seat ${other}'s ${leaked.map { it.code }} visible to Seat 1", leaked.isEmpty())
                    val spectatorLeaked = spectator.allCards().filter { it in hidden }
                    assertTrue("${preset.id}: spectator sees ${spectatorLeaked.map { it.code }}", spectatorLeaked.isEmpty())
                }
                checked++
            }
        }
        assertTrue(checked > 50)
    }

    @Test
    fun aGuestPlaysAWholeHeartsDealFromSeatViewsAlone() {
        val hub = requireNotNull(hubFor("hearts", 11))
        hub.stepAllPendingAiTurns()
        var guest: TableMatchController? = null
        var guestMoves = 0
        var steps = 0
        while (!hub.isDealComplete() && steps++ < 2_000) {
            if (hub.stepAiTurnIfNeeded()) continue
            val view = SeatViews.forSeat(hub, 1)
            guest = SeatViews.guestTable(guest, view, PlayMode.LAN_TCP_P2P)
            assertTrue(guest.isSeatViewMirror)
            assertEquals(0L, guest.currentDealSeed())
            val snap = guest.snapshot()
            val active = hub.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).activeSeatIndex
            if (active != 1) {
                // Seat 0 is the Hub's own Local Seat here.
                assertTrue(hub.autoPlayForTimeout(active))
                continue
            }
            val before = guest.currentActionHistory().size
            val played = when {
                snap.phase == TablePhase.PASSING -> guest.playSelectedCards(1, snap.handCards.take(3))
                snap.legalCardIds.isNotEmpty() -> guest.playSelectedCards(1, snap.handCards.filter { it.id in snap.legalCardIds }.take(1))
                snap.actionButtons.isNotEmpty() -> guest.triggerAction(1, snap.actionButtons.first().id)
                else -> false
            }
            assertTrue("the Guest could move at step $steps", played)
            // Nothing more can be played until the Hub answers.
            assertTrue(guest.snapshot().legalCardIds.isEmpty())
            assertFalse(guest.playSelectedCards(1, snap.handCards.take(1)))
            val intent = guest.currentActionHistory().drop(before).single()
            val sequence = RemoteMoveGate.sequenceOf(view.dealNumber, view.position)
            assertEquals(RemoteMoveGate.Verdict.APPLY, RemoteMoveGate.check(hub, 1, intent, sequence))
            if (hub.applySerializedAction(intent)) guestMoves++ else assertTrue(hub.autoPlayForTimeout(1))
        }
        assertTrue(hub.isDealComplete())
        assertTrue("guest moves $guestMoves", guestMoves >= 10)
        val last = SeatViews.guestTable(guest, SeatViews.forSeat(hub, 1), PlayMode.LAN_TCP_P2P)
        assertTrue(last.isDealComplete())
        assertEquals(hub.cumulativeScores, last.cumulativeScores)
        // A Guest's table runs nothing itself.
        assertFalse(last.applySerializedAction("ACT:1:NEXT_DEAL"))
        assertFalse(last.stepAiTurnIfNeeded())
    }
}
