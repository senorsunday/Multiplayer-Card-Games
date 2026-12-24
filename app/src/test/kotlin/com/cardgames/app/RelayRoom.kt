package com.cardgames.app

import com.cardgames.app.network.MultiplayerSessionCoordinator
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.RemoteRelayTransport
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayerProfile
import org.json.JSONObject
import org.junit.Assert.assertEquals

internal val roomPreset = DefaultFamilyRegistry.create().getPreset("spades")!!

/** One device in a [RelayRoom]. */
class RelayPeer(val profile: PlayerProfile, val coordinator: MultiplayerSessionCoordinator = MultiplayerSessionCoordinator(profile)) {
    val id: String = profile.publicKeyHex
    val transport = RemoteRelayTransport(id, NetworkSettings(), localPrivateKeyHex = profile.privateKeyHex)
    val timers = mutableListOf<() -> Unit>()
    val state get() = coordinator.roomState.value
}

/** A relay room for tests: it carries envelopes between the [peers] present and announces who comes and goes. */
class RelayRoom(val peers: List<RelayPeer>, val topology: String = "mesh") {
    var hostId = peers[0].id
    val present = linkedSetOf<RelayPeer>()
    private val envelopes = ArrayDeque<Triple<String, String, JSONObject>>()
    val code: String

    init {
        for (p in peers) {
            p.transport.scheduleDeferredFlush = { _, task -> p.timers += task }
            p.coordinator.scheduleAfter = { _, task -> p.timers += task; { p.timers -= task } }
            p.transport.relayEnvelopeSenderForTests = { to, payload ->
                if (p in present) envelopes += Triple(p.id, to, JSONObject(payload.toString()))
                p in present
            }
            p.transport.relayCommandSenderForTests = { command ->
                if (command.getString("type") == "transfer_host") moveHostSeat(command.getString("target"))
                true
            }
            p.coordinator.attachTransport(p.transport, TransportChannelKind.INTERNET_WEBRTC)
        }
        code = peers[0].coordinator.hostRoom(roomPreset, roomPreset.defaultRuleset, expectedSeatCount = 4)
    }

    fun ids() = present.map { it.id }

    fun deliver() {
        while (envelopes.isNotEmpty()) {
            val (from, to, payload) = envelopes.removeFirst()
            // A star room's guests reach only its host.
            if (topology == "star" && from != hostId && to != hostId) continue
            present.firstOrNull { it.id == to }?.transport?.handleRelayPayload(from, payload)
        }
    }

    /** What a relay that supports it does when the host asks to move the room's host seat. */
    fun moveHostSeat(to: String) {
        hostId = to
        for (p in present.toList()) p.transport.handleHostChanged(to, if (p.id == to) "token" else "", ids())
    }

    fun enter(p: RelayPeer) {
        val others = present.toList()
        present += p
        p.transport.rotateRelayKey() // as every new relay connection does
        p.transport.handleReconnectRoomReady(hostId, topology, ids())
        others.forEach { it.transport.handlePeerJoined(p.id) }
    }

    fun join(p: RelayPeer, asSpectator: Boolean = false) {
        if (p !== peers[0]) p.coordinator.joinRoom(code, hostPeerId = hostId, asSpectator = asSpectator)
        enter(p)
        deliver()
    }

    /** [p] loses its link; the relay tells whoever is still here. */
    fun drop(p: RelayPeer) {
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

    fun assertHost(expected: RelayPeer, among: Collection<RelayPeer> = present) {
        for (p in among) {
            assertEquals("${p.profile.displayName} follows the wrong host", expected.id, p.state.hostPeerId)
            assertEquals(p === expected, p.state.isHost)
        }
    }
}
