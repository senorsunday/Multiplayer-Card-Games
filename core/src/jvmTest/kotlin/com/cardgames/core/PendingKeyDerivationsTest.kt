package com.cardgames.core

import com.cardgames.core.protocol.PendingKeyDerivations
import org.junit.Assert.*
import org.junit.Test

class PendingKeyDerivationsTest {
    @Test
    fun anOldDerivationFinishingAfterARejoinKeepsTheNewOnesGreeting() {
        val pending = PendingKeyDerivations<String>(maxFrames = 8, ttlMs = 10_000.0)
        val old = pending.start("bob")
        // Bob leaves and rejoins; a new derivation starts and his greeting arrives before its key.
        pending.forget("bob")
        val fresh = pending.start("bob")
        assertTrue(pending.hold("bob", "PeerHello", nowMs = 1.0))
        // The old derivation's callback lands now: it must not settle, or drop, the new one's state.
        assertNull(pending.finish("bob", old, nowMs = 2.0))
        assertTrue(pending.isDeriving("bob"))
        assertEquals(listOf("PeerHello"), pending.finish("bob", fresh, nowMs = 3.0))
        assertFalse(pending.isDeriving("bob"))
    }

    @Test
    fun heldFramesAreBoundedExpireAndNeedADerivation() {
        val pending = PendingKeyDerivations<Int>(maxFrames = 2, ttlMs = 100.0)
        assertFalse("no derivation, nothing held", pending.hold("eve", 1, 0.0))
        val gen = pending.start("eve")
        assertTrue(pending.hold("eve", 1, 0.0))
        assertTrue(pending.hold("eve", 2, 90.0))
        assertFalse("at most maxFrames", pending.hold("eve", 3, 90.0))
        assertEquals("the stale frame is dropped", listOf(2), pending.finish("eve", gen, 150.0))
    }
}
