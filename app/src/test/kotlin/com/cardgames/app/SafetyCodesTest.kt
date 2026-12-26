package com.cardgames.app

import com.cardgames.app.network.CompositePeerTransport
import com.cardgames.app.network.MultiplayerRoomState
import com.cardgames.app.network.SafetyCodeSource
import com.cardgames.app.network.SafetyCodeToCompare
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.network.safetyCodesToCompare
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The codes a Host and their guests compare out loud: who sees which, and that the two match. */
class SafetyCodesTest {
    private val rooms = mutableListOf<RelayRoom>()

    @After
    fun closeTransports() = rooms.forEach { r -> r.peers.forEach { it.transport.closeAll() } }

    private fun room(vararg names: String): RelayRoom =
        RelayRoom(names.map { RelayPeer(Ed25519.createProfile(it)) }).also { rooms += it }

    private fun RelayPeer.codes(): List<SafetyCodeToCompare> = safetyCodesToCompare(state, coordinator.safetyCodes.value)

    @Test
    fun hostAndEachGuestSeeTheSameCode() {
        val room = room("Hana", "Bob", "Cleo", "Dee")
        val (host, bob, cleo, dee) = room.peers
        room.join(host)
        assertEquals("Nobody to compare with yet", emptyList<SafetyCodeToCompare>(), host.codes())
        room.join(bob)
        room.join(cleo)
        room.join(dee, asSpectator = true)

        val shown = host.codes().associate { it.name to it.code }
        assertEquals(setOf("Bob", "Cleo", "Dee"), shown.keys)
        assertEquals(listOf(SafetyCodeToCompare(null, shown.getValue("Bob"))), bob.codes())
        assertEquals(listOf(SafetyCodeToCompare(null, shown.getValue("Cleo"))), cleo.codes())
        assertEquals(listOf(SafetyCodeToCompare(null, shown.getValue("Dee"))), dee.codes())
        assertEquals("Each pair has its own code", 3, shown.values.toSet().size)
    }

    @Test
    fun aCodeGoesWithItsConnectionAndANewOneComesWithTheNext() {
        val room = room("Hana", "Bob")
        val (host, bob) = room.peers
        room.join(host)
        room.join(bob)
        val first = host.codes().single().code

        room.drop(bob)
        assertEquals(emptyList<SafetyCodeToCompare>(), host.codes())
        assertEquals(emptyList<SafetyCodeToCompare>(), bob.codes())

        room.join(bob)
        val second = host.codes().single().code
        assertNotEquals("A new connection has new keys", first, second)
        assertEquals(second, bob.codes().single().code)

        bob.coordinator.leaveRoom()
        assertEquals(emptyMap<String, String>(), bob.coordinator.safetyCodes.value)
    }

    @Test
    fun guestsCompareWithTheNewHostAfterAHandoff() {
        val room = room("Hana", "Bob", "Cleo")
        val (host, bob, cleo) = room.peers
        room.peers.forEach { room.join(it) }
        assertTrue(host.coordinator.transferHostTo(bob.id))
        room.deliver()
        room.assertHost(bob)

        val shown = bob.codes().associate { it.name to it.code }
        assertEquals(setOf("Hana", "Cleo"), shown.keys)
        assertEquals(listOf(SafetyCodeToCompare(null, shown.getValue("Hana"))), host.codes())
        assertEquals(listOf(SafetyCodeToCompare(null, shown.getValue("Cleo"))), cleo.codes())
    }

    @Test
    fun nothingIsShownWithoutARoom() {
        val codes = mapOf("host" to "123-456")
        assertEquals(emptyList<SafetyCodeToCompare>(), safetyCodesToCompare(MultiplayerRoomState(hostPeerId = "host"), codes))
    }

    private class CodedTransport(transport: PeerTransport, private var codes: Map<String, String>) :
        PeerTransport by transport, SafetyCodeSource {
        private var listener: () -> Unit = {}
        override fun safetyCodes() = codes
        override fun setSafetyCodesListener(listener: () -> Unit) {
            this.listener = listener
        }

        fun change(codes: Map<String, String>) {
            this.codes = codes
            listener()
        }
    }

    /** On a mixed table the Host must read out the code of the connection the Player is really on. */
    @Test
    fun mixedTableShowsTheCodeOfTheConnectionInUse() {
        val lanHub = InMemoryTransportHub()
        val relayHub = InMemoryTransportHub()
        val lan = CodedTransport(lanHub.createTransport("hub"), mapOf("bob" to "111-111"))
        val relay = CodedTransport(relayHub.createTransport("hub"), mapOf("bob" to "222-222", "cleo" to "333-333"))
        val bobOnLan = lanHub.createTransport("bob")
        val bobOnRelay = relayHub.createTransport("bob")
        val cleoOnRelay = relayHub.createTransport("cleo")
        for (guest in listOf(bobOnLan, bobOnRelay, cleoOnRelay)) guest.setMessageListener { _, _ -> }
        val composite = CompositePeerTransport("hub")
        var latest = emptyMap<String, String>()
        composite.setSafetyCodesListener { latest = composite.safetyCodes() }
        composite.addMember(TransportChannelKind.LOCAL_LAN, lan)
        composite.addMember(TransportChannelKind.INTERNET_WEBRTC, relay)

        val move = TableMessage.SeatMove("m", 1, 1, "ACT:1:X")
        bobOnLan.sendToPeer("hub", move)
        assertEquals(mapOf("bob" to "111-111", "cleo" to "333-333"), latest)
        bobOnRelay.sendToPeer("hub", move)
        assertEquals(mapOf("bob" to "222-222", "cleo" to "333-333"), latest)

        relay.change(mapOf("bob" to "444-444"))
        assertEquals(mapOf("bob" to "444-444"), latest)
        composite.removeMember(TransportChannelKind.INTERNET_WEBRTC)
        assertEquals(mapOf("bob" to "111-111"), latest)
    }
}
