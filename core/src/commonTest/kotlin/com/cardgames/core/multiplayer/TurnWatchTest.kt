package com.cardgames.core.multiplayer

import com.cardgames.core.multiplayer.TurnWatch.Step
import kotlin.test.Test
import kotlin.test.assertEquals

class TurnWatchTest {
    private val watch = TurnWatch()

    @Test
    fun aTurnThatComesWhileAwayIsAlertedOnce() {
        assertEquals(Step.NOTHING, watch.update(isTurn = false, isAway = true))
        assertEquals(Step.ALERT, watch.update(isTurn = true, isAway = true))
        assertEquals(Step.NOTHING, watch.update(isTurn = true, isAway = true))
    }

    @Test
    fun comingBackWithdrawsTheAlertAndLeavingAgainStaysQuiet() {
        watch.update(isTurn = true, isAway = true)
        assertEquals(Step.WITHDRAW, watch.update(isTurn = true, isAway = false))
        assertEquals(Step.NOTHING, watch.update(isTurn = true, isAway = true))
    }

    @Test
    fun aTurnSeenBeforeLeavingIsNoNews() {
        assertEquals(Step.NOTHING, watch.update(isTurn = true, isAway = false))
        assertEquals(Step.NOTHING, watch.update(isTurn = true, isAway = true))
    }

    @Test
    fun aTurnThatPassesWhileAwayTakesItsAlertAlongAndTheNextOneAlertsAgain() {
        watch.update(isTurn = true, isAway = true)
        assertEquals(Step.WITHDRAW, watch.update(isTurn = false, isAway = true))
        assertEquals(Step.ALERT, watch.update(isTurn = true, isAway = true))
    }
}
