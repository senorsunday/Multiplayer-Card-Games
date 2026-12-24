package com.cardgames.app

import com.cardgames.app.network.RelayTvLink.Companion.endsConnection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayTvLinkTest {
    @Test
    fun aFailureBeforeTheRoomOpensEndsTheConnection() {
        assertTrue(endsConnection("timeout", joined = false))
        assertTrue(endsConnection("room not found", joined = false))
    }

    @Test
    fun aDropTheTransportIsRetryingDoesNot() {
        assertFalse(endsConnection("Connection reset", joined = true))
        assertFalse(endsConnection("rate limit exceeded", joined = true))
        assertFalse(endsConnection("Relay reconnect failed: timeout", joined = true))
    }

    @Test
    fun aRoomThatIsGoneOrRetriesRunningOutDoes() {
        assertTrue(endsConnection("Relay reconnect failed: room not found", joined = true))
        assertTrue(endsConnection("Lost connection to signaling relay after 4 attempts", joined = true))
    }
}
