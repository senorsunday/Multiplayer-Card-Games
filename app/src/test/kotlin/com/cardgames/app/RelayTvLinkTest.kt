package com.cardgames.app

import com.cardgames.app.network.HubFollower
import com.cardgames.app.network.RelayTvLink.Companion.endsConnection
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.protocol.HostHandoffAuth
import com.cardgames.core.protocol.TableMessage.HostMigration
import org.junit.Assert.assertEquals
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

    private val hub = Ed25519.createProfile("Hub")
    private val next = Ed25519.createProfile("Next")
    private val other = Ed25519.createProfile("Other")
    private val room = setOf(hub.publicKeyHex, next.publicKeyHex, other.publicKeyHex)

    @Test
    fun theTvFollowsASignedHandoffDuringAMatchWhoeverDeliversIt() {
        val follower = HubFollower("ROOM42", hub.publicKeyHex)
        val handoff = HostHandoffAuth.grant(hub, "ROOM42", next.publicKeyHex, term = 1)
        assertTrue(follower.follow(next.publicKeyHex, handoff, room, matchStarted = true))
        assertEquals(next.publicKeyHex, follower.peerId)
        assertFalse(follower.follow(next.publicKeyHex, handoff, room, matchStarted = true))
    }

    @Test
    fun nobodyElseCanTakeTheTableDuringAMatch() {
        val follower = HubFollower("ROOM42", hub.publicKeyHex)
        val claim = HostMigration("ROOM42", other.publicKeyHex, 1)
        assertFalse(follower.follow(other.publicKeyHex, claim, room - hub.publicKeyHex, matchStarted = true))
        val forged = HostHandoffAuth.grant(other, "ROOM42", other.publicKeyHex, term = 1).copy(grantedByPeerId = hub.publicKeyHex)
        assertFalse(follower.follow(other.publicKeyHex, forged, room, matchStarted = true))
        val otherRoom = HostHandoffAuth.grant(hub, "ROOM99", next.publicKeyHex, term = 1)
        assertFalse(follower.follow(next.publicKeyHex, otherRoom, room, matchStarted = true))
        assertEquals(hub.publicKeyHex, follower.peerId)
    }

    @Test
    fun aLobbyCanChooseANewHostOnlyOnceTheOldOneHasLeft() {
        val follower = HubFollower("ROOM42", hub.publicKeyHex)
        val claim = HostMigration("ROOM42", next.publicKeyHex, 1)
        assertFalse(follower.follow(next.publicKeyHex, claim, room, matchStarted = false))
        assertTrue(follower.follow(next.publicKeyHex, claim, room - hub.publicKeyHex, matchStarted = false))
    }
}
