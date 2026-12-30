package com.cardgames.core

import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.families.PokerAction
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.families.PokerVyingFamily
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** Short-deck hold'em has no blinds: everybody antes and the button antes twice. */
class ShortDeckAnteTest {
    private val rules = PokerVyingFamily.presets.first { it.id == "short-deck-6-plus" }.defaultRuleset
    private fun deal(players: Int, button: Int) = PokerVyingEngine.createPokerDeal(
        rules, (0 until players).associateWith { 1000L }, DeckSystems.get(DeckSystemIds.STRIPPED_36).buildSinglePack(0, 0).shuffled(Random(1)), button)

    @Test
    fun theButtonPutsInASecondAnteAndTheNextPlayerStarts() {
        for (players in 2..9) for (button in 0 until players) {
            val d = deal(players, button)
            assertEquals("$players Players, button $button", (0 until players).map { if (it == button) 10L else 5L }, (0 until players).map { d.seats.getValue(it).totalCommitted })
            assertEquals("the second ante has to be called", 5L, d.currentBet)
            assertEquals((button + 1) % players, d.activeSeatIndex)
        }
    }

    @Test
    fun everybodyCallsAndTheButtonMayStillRaise() {
        var d = deal(4, 2)
        repeat(3) { d = PokerVyingEngine.applyAction(d, d.activeSeatIndex, PokerAction.Call) }
        assertEquals("the button speaks last", 2, d.activeSeatIndex)
        assertEquals(0, d.communityCards.size)
        d = PokerVyingEngine.applyAction(d, 2, PokerAction.Check)
        assertEquals("then comes the flop", 3, d.communityCards.size)
        assertEquals("four antes, and five more from each", 40L, d.totalPot)
    }
}
