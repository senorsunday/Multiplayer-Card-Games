package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import kotlin.random.Random
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class Pr1cdUiStatsAndScoringFixesTest {

    @Test
    fun tableMatchControllerIdentifiesLowerScoreWinsGames() {
        val registry = DefaultFamilyRegistry.create()
        val seats = listOf(
            Seat(0, "p0", "Alice"),
            Seat(1, "p1", "Bob", isAi = true),
            Seat(2, "p2", "Cara", isAi = true),
            Seat(3, "p3", "Dan", isAi = true)
        )

        val hearts = registry.getPreset("hearts")!!
        val heartsCtrl = TableMatchController("m-hearts", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats, Random(1))
        assertTrue("Hearts should mark lower cumulative score as winning", heartsCtrl.isLowerScoreBetter)

        val golf = registry.getPreset("six-card-golf")!!
        val golfCtrl = TableMatchController("m-golf", golf, golf.defaultRuleset, PlayMode.SOLO_AI, seats, Random(2))
        assertTrue("Six-Card Golf should mark lower cumulative score as winning", golfCtrl.isLowerScoreBetter)

        val spades = registry.getPreset("spades")!!
        val spadesCtrl = TableMatchController("m-spades", spades, spades.defaultRuleset, PlayMode.SOLO_AI, seats, Random(3))
        assertFalse("Spades should mark higher cumulative score as winning", spadesCtrl.isLowerScoreBetter)

        val thirtyOne = registry.getPreset("thirty-one")!!
        val thirtyOneCtrl = TableMatchController("m-31", thirtyOne, thirtyOne.defaultRuleset, PlayMode.SOLO_AI, seats, Random(4))
        assertFalse("Thirty-One should not be marked lower-score-wins", thirtyOneCtrl.isLowerScoreBetter)
    }

    @Test
    fun aGuestsTableKnowsWhetherLowScoresWin() {
        val registry = DefaultFamilyRegistry.create()
        val seats = (0..3).map { Seat(it, "p$it", "P$it") }
        for (preset in registry.allPresets().filter { 4 in it.minPlayers..it.maxPlayers }) {
            val hub = TableMatchController("m", preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats, Random(1))
            val guest = SeatViews.guestTable(null, SeatViews.forSeat(hub, seatIndex = 2, shareKeys = false), PlayMode.SMS_MMS_RCS)
            assertEquals(preset.id, hub.isLowerScoreBetter, guest.isLowerScoreBetter)
        }
    }

    /** The app's multiplayer tests rely on this: an Ace asks for its value before the move counts. */
    @Test
    fun aNinetyNineValueChoiceWaitsWithoutCountingAsAMove() {
        val preset = DefaultFamilyRegistry.create().getPreset("ninety-nine")!!
        val seats = (0..1).map { Seat(it, "p$it", "P$it") }
        val (hub, card) = (1L..200L).firstNotNullOf { seed ->
            val c = TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS, seats, Random(seed))
            c.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).let { s ->
                if (s.activeSeatIndex == 0) c.playSelectedCards(0, listOf(s.handCards.first { it.id in s.legalCardIds && it.rank in 5..8 || it == s.handCards.last() }))
            }
            val snap = c.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
            snap.handCards.firstOrNull { snap.activeSeatIndex == 1 && it.rank == 14 && it.id in snap.legalCardIds }?.let { c to it }
        }
        val before = hub.currentActionCount()
        assertTrue(hub.applySerializedAction("PLAY:1:${card.id}"))
        assertEquals(before, hub.currentActionCount())
        assertTrue(hub.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).actionButtons.any { it.id.startsWith("NN_VALUE:") })
    }
}
