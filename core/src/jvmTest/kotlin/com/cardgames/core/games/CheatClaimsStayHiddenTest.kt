package com.cardgames.core.games

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** In Cheat a claim lies face down. Its cards show when somebody doubts it, and not before. */
class CheatClaimsStayHiddenTest {

    private val cheat = DefaultFamilyRegistry.create().allPresets().single { it.id == "cheat" }

    private fun table(seed: Long) = TableMatchController(
        "m$seed", cheat, cheat.defaultRuleset, PlayMode.SOLO_AI,
        (0 until 4).map { Seat(it, "p$it", "P$it", isAi = it > 0) }, explicitInitialSeed = seed
    )

    private fun TableUiSnapshot.isFaceDown() = tableCards.all { TableGame.isFaceDown(it) }

    @Test
    fun nobodySeesTheCardsOfAClaim() {
        val hub = table(1L)
        val claimed = hub.snapshot(0).handCards.take(2)
        assertTrue(hub.playSelectedCards(0, claimed))
        for (viewer in 0..3) {
            val view = hub.snapshot(viewer)
            assertEquals("two backs for Seat $viewer", 2, view.tableCards.size)
            assertTrue("Seat $viewer sees ${view.tableCards.map { it.displayName }}", view.isFaceDown())
            assertFalse(view.recentLog.any { line -> claimed.any { it.displayName in line } })
        }
        var moves = 0
        while (!hub.isDealComplete() && moves++ < 60) {
            val turn = hub.snapshot(0).activeSeatIndex
            assertTrue("after $moves moves", hub.snapshot(0).isFaceDown())
            if (!hub.autoPlayForTimeout(turn)) break
        }
        assertTrue("only $moves moves", moves > 10)
    }

    @Test
    fun aDoubtTurnsTheClaimedCardsUp() {
        val hub = table(2L)
        val claimed = hub.snapshot(0).handCards.filter { it.rank != 2 }.take(2)
        assertTrue(hub.playSelectedCards(0, claimed))
        assertTrue(hub.triggerAction(1, "CHALLENGE"))
        val log = hub.snapshot(0).recentLog
        val shown = GameText("en") { "P$it" }.render(Msg("doubtsPlay", SeatRef(1), SeatRef(0), claimed))
        assertEquals(listOf(shown, "Bluff caught! P0 picks up 2."), log.takeLast(2))
        assertTrue(hub.snapshot(0).tableCards.isEmpty())
    }
}
