package com.cardgames.app

import com.cardgames.app.network.MultiplayerSessionCoordinator
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.RemoteRelayTransport
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.network.WireCodec
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.HostHandoffAuth
import com.cardgames.core.protocol.TableMessage
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Who hosts a lobby after a handoff, an outage or a return (issues #23 and #26). */
class LobbyHostTransferTest {
    private val preset = DefaultFamilyRegistry.create().getPreset("spades")!!

    private inner class Peer(val profile: PlayerProfile) {
        val id: String = profile.publicKeyHex
        val transport = RemoteRelayTransport(id, NetworkSettings(), localPrivateKeyHex = profile.privateKeyHex)
        val coordinator = MultiplayerSessionCoordinator(profile)
        val timers = mutableListOf<() -> Unit>()
        val state get() = coordinator.roomState.value
    }

    /** A relay room: it carries envelopes between the peers present and announces who comes and goes. */
    private inner class Room(size: Int, val topology: String = "mesh") {
        /** The host first, then guests in ID order, so the first guest is the one an election picks. */
        val peers: List<Peer> = List(size) { Ed25519.createProfile("Player$it") }
            .let { all -> listOf(all[0]) + all.drop(1).sortedBy { it.publicKeyHex } }
            .map { Peer(it) }
        var hostId = peers[0].id
        val present = linkedSetOf<Peer>()
        private val envelopes = ArrayDeque<Triple<String, String, JSONObject>>()
        val code: String

        init {
            rooms += this
            for (p in peers) {
                p.transport.scheduleDeferredFlush = { _, task -> p.timers += task }
                p.coordinator.scheduleAfter = { _, task -> p.timers += task; { p.timers -= task } }
                p.transport.relayEnvelopeSenderForTests = { to, payload ->
                    if (p in present) envelopes += Triple(p.id, to, JSONObject(payload.toString()))
                    p in present
                }
                p.coordinator.attachTransport(p.transport, TransportChannelKind.INTERNET_WEBRTC)
            }
            code = peers[0].coordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 4)
        }

        fun ids() = present.map { it.id }

        fun deliver() {
            while (envelopes.isNotEmpty()) {
                val (from, to, payload) = envelopes.removeFirst()
                present.firstOrNull { it.id == to }?.transport?.handleRelayPayload(from, payload)
            }
        }

        fun enter(p: Peer) {
            val others = present.toList()
            present += p
            p.transport.rotateRelayKey() // as every new relay connection does
            p.transport.handleReconnectRoomReady(hostId, topology, ids())
            others.forEach { it.transport.handlePeerJoined(p.id) }
        }

        fun join(p: Peer, asSpectator: Boolean = false) {
            if (p !== peers[0]) p.coordinator.joinRoom(code, hostPeerId = hostId, asSpectator = asSpectator)
            enter(p)
            deliver()
        }

        /** [p] loses its link; the relay tells whoever is still here. */
        fun drop(p: Peer) {
            present -= p
            p.transport.disconnectAllRelayPeers()
            envelopes.removeAll { it.first == p.id || it.second == p.id }
            present.toList().forEach { it.transport.handlePeerLeft(p.id) }
            deliver()
        }

        fun runTimers() {
            for (p in peers) p.timers.toList().also { p.timers.clear() }.forEach { it() }
            deliver()
        }

        fun assertHost(expected: Peer, among: Collection<Peer> = present) {
            for (p in among) {
                assertEquals("${p.profile.displayName} follows the wrong host", expected.id, p.state.hostPeerId)
                assertEquals(p === expected, p.state.isHost)
            }
        }
    }

    private val rooms = mutableListOf<Room>()

    @After
    fun closeTransports() = rooms.forEach { r -> r.peers.forEach { it.transport.closeAll() } }

    private fun openRoom(size: Int, joined: Int = size): Room =
        Room(size).also { room -> room.peers.take(joined).forEach { room.join(it) } }

    @Test
    fun hostHandsLobbyToChosenPlayerAndLaterJoinersFollow() {
        val room = openRoom(4, joined = 3)
        val (host, a, b, late) = room.peers
        assertEquals("Every Player in the app can take over", setOf(a.id, b.id), host.coordinator.hostTransferTargets().keys)
        assertTrue("Only the Host can transfer", a.coordinator.hostTransferTargets().isEmpty())
        assertFalse(a.coordinator.transferHostTo(b.id))

        b.coordinator.setLocalReady(ready = true, claimedSeatIndex = 2)
        room.deliver()
        assertTrue(host.coordinator.transferHostTo(b.id))
        room.deliver()
        room.assertHost(b)
        assertEquals("The new Host sits first and the old one takes their Seat", mapOf(0 to b.id, 2 to host.id), b.state.claimedSeats)
        assertEquals("The new Host keeps the game on show", preset.id, b.state.previewPresetId)
        assertTrue(host.id in b.state.connectedPeers)

        // The relay in service today still names the first Host. Newcomers find the new one, with or without them.
        room.join(late)
        room.assertHost(b)
        room.drop(late)
        room.drop(host)
        room.join(late)
        room.assertHost(b)
    }

    @Test
    fun lobbyPassedAlongAndBackKeepsNewcomersOffAnOldHandoff() {
        val room = openRoom(4, joined = 3)
        val (host, a, b, late) = room.peers
        val handoffs = mutableListOf<TableMessage.HostMigration>()
        for ((from, to) in listOf(host to a, a to b, b to host)) {
            assertTrue(from.coordinator.transferHostTo(to.id))
            room.deliver()
            room.assertHost(to)
            handoffs += HostHandoffAuth.grant(from.profile, room.code, to.id, to.state.hostTerm)
        }
        room.join(late)
        room.assertHost(host)
        // A replays the handoff it once held.
        a.transport.sendToPeer(late.id, handoffs[0])
        room.deliver()
        room.assertHost(host)
    }

    @Test
    fun hostWhoLeavesHandsOverFirstAndDoesNotReclaim() {
        val room = openRoom(3)
        val (host, a, b) = room.peers
        host.coordinator.handOffBeforeLeaving()
        room.deliver()
        host.coordinator.leaveRoom()
        room.drop(host)
        room.assertHost(a)

        // Coming back later, they're an ordinary guest.
        host.coordinator.attachTransport(host.transport, TransportChannelKind.INTERNET_WEBRTC)
        host.coordinator.joinRoom(room.code, hostPeerId = room.hostId)
        room.enter(host)
        room.deliver()
        room.assertHost(a)
        assertEquals(setOf(host.id, b.id), a.coordinator.hostTransferTargets().keys)
    }

    @Test
    fun guestWhoMissedAHandoffFollowsItOnReturn() {
        val room = openRoom(4)
        val (host, a, b) = room.peers
        room.drop(a)
        assertTrue(host.coordinator.transferHostTo(b.id))
        room.deliver()
        room.drop(host)
        room.assertHost(b)
        room.enter(a)
        room.deliver()
        room.runTimers()
        room.assertHost(b)
    }

    @Test
    fun droppedHostIsReplacedAndTakesTheLobbyBackOnReturn() {
        val room = openRoom(4, joined = 3)
        val (host, a, _, late) = room.peers
        room.drop(host)
        room.assertHost(a)
        room.join(late)
        room.assertHost(a)

        room.enter(host)
        room.deliver()
        room.assertHost(host)

        // And the same again: roles settle however often the Host's link drops.
        room.drop(host)
        room.assertHost(a)
        room.enter(host)
        room.deliver()
        room.assertHost(host)
    }

    @Test
    fun everyReplacedHostCanReturnInAnyOrder() {
        val room = openRoom(4)
        val (host, a, b) = room.peers
        room.drop(host)
        room.drop(a)
        room.assertHost(b)
        room.enter(a)
        room.deliver()
        room.assertHost(a)
        room.enter(host)
        room.deliver()
        room.assertHost(host)

        room.drop(host)
        room.drop(a)
        room.enter(host)
        room.deliver()
        room.assertHost(host)
        room.enter(a)
        room.deliver()
        room.assertHost(host)
    }

    @Test
    fun returningHostKeepsTheLobbyAgainstAGuestsClaimAlone() {
        val room = openRoom(4)
        val (host, a, b) = room.peers
        room.drop(host)
        room.enter(host)
        room.deliver()
        room.assertHost(host)
        for (term in listOf(host.state.hostTerm + 1, Int.MAX_VALUE)) {
            a.transport.broadcast(TableMessage.HostMigration(room.code, a.id, term, replacedHostPeerIds = listOf(host.id)))
            a.transport.broadcast(TableMessage.HostMigration("some-match", a.id, term, replacedHostPeerIds = listOf(host.id)))
            // A forged handoff: signed by A, not by the Host it names.
            a.transport.broadcast(HostHandoffAuth.grant(a.profile, room.code, a.id, term).copy(grantedByPeerId = host.id))
            room.deliver()
        }
        assertTrue(host.state.isHost)
        assertEquals(host.id, b.state.hostPeerId)
    }

    @Test
    fun returningHostFollowsAMatchThatStartedWithoutIt() {
        val room = openRoom(4)
        val (host, a, b, c) = room.peers
        room.drop(host)
        room.assertHost(a)
        a.coordinator.broadcastLobbyStart(
            "match-1", preset, preset.defaultRuleset,
            listOf(Seat(0, a.id, "A"), Seat(1, b.id, "B"), Seat(2, c.id, "C"))
        )
        room.deliver()
        assertTrue("No handoff once the Match holds the deal", a.coordinator.hostTransferTargets().isEmpty())

        room.enter(host)
        room.deliver()
        room.runTimers()
        room.assertHost(a)
    }

    @Test
    fun hubDroppingMidMatchIsNotReplaced() {
        val room = openRoom(3)
        val (host, a, b) = room.peers
        host.coordinator.broadcastLobbyStart(
            "match-1", preset, preset.defaultRuleset,
            listOf(Seat(0, host.id, "H"), Seat(1, a.id, "A"), Seat(2, b.id, "B"))
        )
        room.deliver()
        host.coordinator.handOffBeforeLeaving()
        room.deliver()
        room.assertHost(host)
        room.drop(host)
        assertFalse(a.state.isHost || b.state.isHost)
        assertEquals(host.id, a.state.hostPeerId)
    }

    @Test
    fun electionRefusedBecauseTheHostWasStillInViewIsHonouredWhenItGoes() {
        val room = openRoom(3)
        val (host, a, b) = room.peers
        // A sees the Host leave and is elected. B hasn't heard yet.
        room.present -= host
        host.transport.disconnectAllRelayPeers()
        a.transport.handlePeerLeft(host.id)
        room.deliver()
        assertTrue(a.state.isHost)
        assertEquals("B still sees the Host", host.id, b.state.hostPeerId)
        b.transport.handlePeerLeft(host.id)
        room.deliver()
        room.assertHost(a)
    }

    @Test
    fun twoElectionsInOneOutageSettleOnOneHost() {
        val room = openRoom(3)
        val (host, a, b) = room.peers
        // Every link drops, and A and B come back without having met.
        room.peers.forEach { room.present -= it; it.transport.disconnectAllRelayPeers() }
        for (p in listOf(a, b)) {
            room.present += p
            p.transport.handleReconnectRoomReady(room.hostId, "mesh", listOf(p.id))
        }
        assertTrue(a.state.isHost && b.state.isHost)
        a.transport.handlePeerJoined(b.id)
        b.transport.handlePeerJoined(a.id)
        room.deliver()
        room.assertHost(a)
        room.enter(host)
        room.deliver()
        room.assertHost(host)
    }

    @Test
    fun lateDepartureOfAPeerWhoIsBackStartsNoElection() {
        val room = openRoom(3)
        val (host, a) = room.peers
        // The relay lists the Host again, but the new secure channel isn't up when the old departure lands.
        a.transport.disconnectAllRelayPeers()
        a.transport.handleReconnectRoomReady(room.hostId, "mesh", room.ids())
        assertFalse(host.id in a.transport.connectedPeerIds())
        assertFalse(a.transport.confirmDeparture(host.id))
        a.transport.handlePeerLeft(host.id)
        a.timers.toList().forEach { it() }
        assertTrue("Leaving again before the channel is up is still a departure", host.id in a.state.disconnectedPeerIds)

        // With this device's own link down nobody's absence is known: it waits for the next member list.
        val b = room.peers[2]
        b.transport.disconnectAllRelayPeers()
        assertFalse(b.transport.confirmDeparture(host.id))
        assertFalse(b.state.isHost)
    }

    @Test
    fun spectatorsAndBrowserGuestsNeverBecomeHost() {
        val room = Room(4)
        val (host, a, b, c) = room.peers
        room.join(host)
        room.join(a, asSpectator = true)
        room.join(b)
        room.join(c)
        for (p in listOf(host, c)) {
            b.transport.sendToPeer(p.id, TableMessage.PeerHello(room.code, b.id, "B", signsBallots = false, isBrowserGuest = true))
        }
        room.deliver()
        assertEquals(setOf(c.id), host.coordinator.hostTransferTargets().keys)
        assertEquals("The lobby says who can't vote", setOf(b.id), host.state.peersWithoutBallots)
    }

    @Test
    fun starRoomMovesOnlyThroughARelayThatCan() {
        val room = Room(3, topology = "star")
        val (host, a, b) = room.peers
        room.peers.forEach { room.join(it) }
        assertTrue("Today's relay can't move a star room", host.coordinator.hostTransferTargets().isEmpty())
        room.drop(host)
        assertFalse(a.state.isHost || b.state.isHost)
        room.enter(host)
        room.deliver()

        // What a newer relay does: move the seat, then carry the Host's handoff.
        room.hostId = a.id
        val handoff = HostHandoffAuth.grant(host.profile, room.code, a.id, host.state.hostTerm + 1)
        for (p in room.peers) p.transport.handleHostChanged(a.id, if (p === a) "token" else "", room.ids())
        host.transport.sendToPeer(a.id, handoff)
        room.deliver()
        assertTrue(a.state.isHost)
        assertEquals("Guests accept the new Host by the old one's signature", a.id, b.state.hostPeerId)
        assertEquals("Guests reach only the new Host", setOf(a.id), b.transport.connectedPeerIds())
        assertTrue(b.id in a.state.connectedPeers)
    }

    @Test
    fun newFieldsSurviveBothCodecsAndOldAppsReadAsUnableToVote() {
        val p = Ed25519.createProfile("P")
        val messages = listOf(
            HostHandoffAuth.grant(p, "ROOM01", "next", 3, listOf("x", "y")),
            TableMessage.PeerHello("ROOM01", p.publicKeyHex, "P", signsBallots = false, isBrowserGuest = true)
        )
        for (m in messages) {
            assertEquals(m, WireCodec.decode(WireCodec.encode(m)))
            assertEquals(m, WireCodec.decodeLegacyJson(WireCodec.encodeLegacyJson(m)))
        }
        val grant = messages[0] as TableMessage.HostMigration
        assertTrue(HostHandoffAuth.verify(grant, "ROOM01"))
        assertFalse("A handoff is for one room", HostHandoffAuth.verify(grant.copy(matchId = "ROOM02"), "ROOM02"))
        assertFalse(HostHandoffAuth.verify(grant.copy(replacedHostPeerIds = listOf("x")), "ROOM01"))
        val old = JSONObject().put("t", "peer_hello").put("room", "R").put("peerId", "p").put("name", "Old")
        assertFalse((WireCodec.decodeLegacyJson(old.toString().toByteArray()) as TableMessage.PeerHello).signsBallots)
    }
}
