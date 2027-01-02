package com.cardgames.app.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostLinkTest {
    @Test
    fun aPlayerWhoComesBackOnANewConnectionReplacesTheOldOne() {
        val players = ProvenPlayers()
        assertEquals(ProvenPlayers.Bound(taken = true), players.bind("first", "bob"))
        // Bob's phone dropped off, but this end hasn't noticed yet.
        assertEquals(ProvenPlayers.Bound(taken = true, replaced = "first"), players.bind("second", "bob"))
        assertEquals("second", players.connectionOf("bob"))
        assertNull("The old connection says nothing for Bob any more", players.playerOn("first"))
        assertNull("Its end isn't Bob leaving", players.remove("first"))
        assertEquals(setOf("bob"), players.players())
        assertEquals("bob", players.remove("second"))
        assertTrue(players.players().isEmpty())
    }

    @Test
    fun aConnectionStaysWithTheFirstPlayerWhoProvedAKeyOnIt() {
        val players = ProvenPlayers()
        players.bind("first", "bob")
        assertTrue("The same proof again changes nothing", players.bind("first", "bob").taken)
        assertFalse(players.bind("first", "eve").taken)
        assertEquals("bob", players.playerOn("first"))
        assertNull(players.connectionOf("eve"))
    }

    @Test
    fun aLostHostIsToldOnceAndToAListenerThatComesLate() {
        val signal = LostSignal()
        var told = 0
        signal.listen { told++ }
        signal.lost()
        signal.lost()
        assertEquals(1, told)
        signal.listen { told += 10 }
        assertEquals(11, told)
        signal.reset()
        signal.listen { told += 100 }
        assertEquals(11, told)
    }
}
