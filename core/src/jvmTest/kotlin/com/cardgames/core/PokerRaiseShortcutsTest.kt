package com.cardgames.core

import com.cardgames.core.engine.PokerRaiseBounds
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The raise dialog's "Pot" and "All-In" buttons are what a poker player means by them. */
class PokerRaiseShortcutsTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(id: String, limit: String, chips: Long = 1000L) = registry.getPreset(id)!!.let { p ->
        TableMatchController(
            "raise", p, p.defaultRuleset.copy(startingPlayChips = chips).withHouseRule("bettingLimit", limit), PlayMode.PASS_AND_PLAY,
            (0 until 3).map { Seat(it, "p$it", "P$it", playChips = chips) }, explicitInitialSeed = 7
        )
    }

    private fun TableMatchController.bounds(): PokerRaiseBounds {
        if (snapshot().awaitingPrivacyHandoffForSeat != null) confirmPassAndPlayHandoff()
        return snapshot().pokerRaiseBounds!!
    }

    @Test
    fun aPotSizedRaiseIsTheMostAPotLimitAllowsAndNotAllIn() {
        val b = table("omaha", "POT_LIMIT").bounds()
        assertEquals("calls first, then raises by everything in the pot", b.currentBet + b.potSize + b.toCall, b.potRaiseTo())
        assertEquals(b.maxRaiseTo, b.potRaiseTo())
        assertFalse(b.reachesAllIn)
        assertTrue(b.potRaiseTo(part = 2) in b.minRaiseTo until b.maxRaiseTo)
    }

    @Test
    fun raisingToTheTopWithoutALimitIsAllIn() {
        val t = table("texas-holdem", "NO_LIMIT")
        val b = t.bounds()
        assertTrue(b.reachesAllIn)
        val seat = t.snapshot().activeSeatIndex
        assertTrue(t.triggerAction(seat, "RAISE_TO:${b.maxRaiseTo}"))
        assertEquals(1000L, t.snapshot().seatStreetBets[seat])
    }

    @Test
    fun aShortStackGetsThereUnderAPotLimitToo() {
        val b = table("omaha", "POT_LIMIT", chips = 40L).bounds()
        assertTrue("$b", b.reachesAllIn == (b.maxRaiseTo == 40L))
        assertTrue("$b", b.potRaiseTo() <= b.maxRaiseTo)
    }
}
