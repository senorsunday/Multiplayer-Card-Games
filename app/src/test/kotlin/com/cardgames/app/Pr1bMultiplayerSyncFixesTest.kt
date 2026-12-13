package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.MultiplayerSessionCoordinator
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.RemoteRelayTransport
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class Pr1bMultiplayerSyncFixesTest {

    /** Simulates a strict Star relay where guests only talk to hostPeerId, never directly to each other. */
    private class StarRelayBus(private val hostPeerId: String) {
        private val endpoints = linkedMapOf<String, StarEndpoint>()
        private val deliveredTo = linkedMapOf<String, MutableList<Pair<String, TableMessage>>>()

        fun deliveredMessagesFor(peerId: String): List<Pair<String, TableMessage>> =
            deliveredTo[peerId]?.toList().orEmpty()

        private fun deliver(targetPeerId: String, fromPeerId: String, message: TableMessage) {
            val ep = endpoints[targetPeerId] ?: return
            deliveredTo.getOrPut(targetPeerId) { mutableListOf() } += fromPeerId to message
            ep.listener?.invoke(fromPeerId, message)
        }

        inner class StarEndpoint(override val localPeerId: String) : PeerTransport {
            var listener: ((String, TableMessage) -> Unit)? = null
            override fun sendToPeer(targetPeerId: String, message: TableMessage) {
                if (localPeerId != hostPeerId && targetPeerId != hostPeerId) return
                deliver(targetPeerId, localPeerId, message)
            }
            override fun broadcast(message: TableMessage) {
                if (localPeerId != hostPeerId) {
                    deliver(hostPeerId, localPeerId, message)
                } else {
                    for (id in endpoints.keys.toList()) {
                        if (id != hostPeerId) deliver(id, hostPeerId, message)
                    }
                }
            }
            override fun setMessageListener(listener: (String, TableMessage) -> Unit) {
                this.listener = listener
            }
            override fun connectedPeerIds(): Set<String> =
                if (localPeerId == hostPeerId) endpoints.keys - hostPeerId else setOf(hostPeerId)
        }

        fun endpointFor(peerId: String): StarEndpoint = endpoints.getOrPut(peerId) { StarEndpoint(peerId) }
    }

    @Test
    fun starRoomForwardsRuleVotesAndPreservesSeatMovePrivacyAtTransportBoundary() {
        val hostProf = Ed25519.createProfile("Host")
        val guest1Prof = Ed25519.createProfile("Guest1")
        val guest2Prof = Ed25519.createProfile("Guest2")

        val bus = StarRelayBus(hostProf.publicKeyHex)
        val hostCoord = MultiplayerSessionCoordinator(hostProf)
        val g1Coord = MultiplayerSessionCoordinator(guest1Prof)
        val g2Coord = MultiplayerSessionCoordinator(guest2Prof)

        val hostMoves = mutableListOf<Triple<String, Int, String>>()
        val g2Approved = mutableListOf<Pair<String, String>>()
        val hostApproved = mutableListOf<Pair<String, String>>()

        hostCoord.onRemoteSeatMove = { m, s, a -> hostMoves += Triple(m, s, a) }
        hostCoord.onRuleProposalApproved = { k, v -> hostApproved += k to v }
        g2Coord.onRuleProposalApproved = { k, v -> g2Approved += k to v }

        val preset = DefaultFamilyRegistry.create().getPreset("egyptian-ratscrew")!!
        val dropInRuleset = preset.defaultRuleset.copy(matchMode = MatchMode.DROP_IN, ruleLockEnabled = false)
        val code = hostCoord.hostRoom(preset, dropInRuleset, expectedSeatCount = 3, TransportChannelKind.INTERNET_WEBRTC)
        hostCoord.attachTransport(bus.endpointFor(hostProf.publicKeyHex), TransportChannelKind.INTERNET_WEBRTC)
        g1Coord.attachTransport(bus.endpointFor(guest1Prof.publicKeyHex), TransportChannelKind.INTERNET_WEBRTC)
        g2Coord.attachTransport(bus.endpointFor(guest2Prof.publicKeyHex), TransportChannelKind.INTERNET_WEBRTC)

        g1Coord.joinRoom(code, hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = true)
        g2Coord.joinRoom(code, hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = true)

        val seats = listOf(
            Seat(0, hostProf.publicKeyHex, "Host"),
            Seat(1, guest1Prof.publicKeyHex, "Guest1"),
            Seat(2, guest2Prof.publicKeyHex, "Guest2")
        )
        hostCoord.broadcastLobbyStart(
            matchId = "star-m1",
            preset = preset,
            ruleset = dropInRuleset,
            seats = seats
        )

        // 1. Host proposes a house rule, Guest 1 approves -> majority (2/3) reached and forwarded to Guest 2
        val propId = hostCoord.proposeHouseRule("slapSandwiches", "false")
        g1Coord.voteHouseRule(propId, approve = true)
        assertEquals(listOf("slapSandwiches" to "false"), hostApproved)
        assertEquals(listOf("slapSandwiches" to "false"), g2Approved)

        // 2. Guest 1 initiates a proposal -> forwarded through Star host to Guest 2, and Host's vote resolves it everywhere
        val g1PropId = g1Coord.proposeHouseRule("burnOnFalseSlap", "false")
        hostCoord.voteHouseRule(g1PropId, approve = true)
        assertEquals(listOf("slapSandwiches" to "false", "burnOnFalseSlap" to "false"), hostApproved)
        assertEquals(listOf("slapSandwiches" to "false", "burnOnFalseSlap" to "false"), g2Approved)

        // 3. Guest 2's core CardTableSession must ALSO have accepted the host-relayed guest proposal/vote
        //    (when all 3 seated humans approve, CardTableSession updates its ruleset).
        g2Coord.voteHouseRule(g1PropId, approve = true)
        assertEquals(
            "Core CardTableSession on Star guest must apply host-relayed guest proposal once unanimous",
            "false",
            g2Coord.tableSession?.ruleset?.houseRules?.get("burnOnFalseSlap")
        )

        // 4. Send a valid SeatMove from Guest 1 -> Host receives it, and Guest 2 receives NO raw SeatMove
        //    at the transport boundary (recorded before endpoint listener dispatch).
        g1Coord.broadcastMove(matchId = "star-m1", seatIndex = 1, encodedAction = "PLAY:1:0")
        assertEquals(
            "Host must receive Guest 1's SeatMove",
            listOf(Triple("star-m1", 1, "PLAY:1:0")),
            hostMoves
        )
        assertTrue(
            "Host transport endpoint must receive Guest 1's SeatMove",
            bus.deliveredMessagesFor(hostProf.publicKeyHex).any {
                it.first == guest1Prof.publicKeyHex && it.second is TableMessage.SeatMove
            }
        )
        assertTrue(
            "Guest 2 transport endpoint must NEVER receive raw SeatMove messages from the Star Hub",
            bus.deliveredMessagesFor(guest2Prof.publicKeyHex).none { it.second is TableMessage.SeatMove }
        )
    }

    @Test
    fun spectatorSwitchClearsClaimedSeatAndResolvedProposalsHistoryIsAtomicAndClearedOnLeave() {
        val hostProf = Ed25519.createProfile("Host")
        val guestProf = Ed25519.createProfile("Guest")
        val bus = StarRelayBus(hostProf.publicKeyHex)

        val hostCoord = MultiplayerSessionCoordinator(hostProf)
        val guestCoord = MultiplayerSessionCoordinator(guestProf)
        val preset = DefaultFamilyRegistry.create().getPreset("spades")!!
        val code = hostCoord.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 4, TransportChannelKind.INTERNET_WEBRTC)
        hostCoord.attachTransport(bus.endpointFor(hostProf.publicKeyHex), TransportChannelKind.INTERNET_WEBRTC)
        guestCoord.attachTransport(bus.endpointFor(guestProf.publicKeyHex), TransportChannelKind.INTERNET_WEBRTC)

        guestCoord.joinRoom(code, hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = true)
        guestCoord.setLocalReady(ready = true, claimedSeatIndex = 2)
        assertEquals(guestProf.publicKeyHex, hostCoord.roomState.value.claimedSeats[2])

        // Guest switches to spectator -> seat claim must be cleared
        guestCoord.joinRoom(code, hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, asSpectator = true, sendHello = true)
        assertNull("Spectator switch must release claimed seat", hostCoord.roomState.value.claimedSeats[2])

        // Resolve 35 proposals on a solo host -> proposal #33+ must still be accepted
        var firstProposalId = ""
        for (i in 1..35) {
            val id = hostCoord.proposeHouseRule("rule$i", "v$i")
            if (i == 1) firstProposalId = id
        }
        assertTrue(
            "35th proposal must be registered and resolved after earlier proposals resolved",
            hostCoord.roomState.value.activeRuleProposals.any { it.key == "rule35" && it.approved == true }
        )
        assertTrue(
            "Trimmed resolved proposal ID must remain recorded in roomState.resolvedRuleProposalIds",
            firstProposalId in hostCoord.roomState.value.resolvedRuleProposalIds
        )

        // Leaving the room must clear resolved proposal history cleanly
        hostCoord.leaveRoom()
        assertTrue(
            "leaveRoom must clear resolvedRuleProposalIds",
            hostCoord.roomState.value.resolvedRuleProposalIds.isEmpty()
        )
    }

    @Test
    fun meshReconnectDefersHostMigrationUntilSurvivingChannelsReadyAndStarPreservesDesignatedHost() {
        val hostProf = Ed25519.createProfile("Host")
        // Ensure lexicographically ordered peer IDs so guestA < guestB deterministically
        val p1 = Ed25519.createProfile("Guest1")
        val p2 = Ed25519.createProfile("Guest2")
        val (guestAProf, guestBProf) = if (p1.publicKeyHex < p2.publicKeyHex) p1 to p2 else p2 to p1

        val tA = RemoteRelayTransport(guestAProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = guestAProf.privateKeyHex)
        val tB = RemoteRelayTransport(guestBProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = guestBProf.privateKeyHex)
        try {
            val transports = mapOf(guestAProf.publicKeyHex to tA, guestBProf.publicKeyHex to tB)
            val queuedEnvelopes = mutableListOf<Triple<String, String, JSONObject>>()
            tA.relayEnvelopeSenderForTests = { target, payload ->
                queuedEnvelopes += Triple(guestAProf.publicKeyHex, target, JSONObject(payload.toString()))
                true
            }
            tB.relayEnvelopeSenderForTests = { target, payload ->
                queuedEnvelopes += Triple(guestBProf.publicKeyHex, target, JSONObject(payload.toString()))
                true
            }
            fun drainEnvelopes() {
                while (queuedEnvelopes.isNotEmpty()) {
                    val (from, to, payload) = queuedEnvelopes.removeAt(0)
                    transports[to]?.handleRelayPayload(from, payload)
                }
            }

            val coordA = MultiplayerSessionCoordinator(guestAProf)
            val coordB = MultiplayerSessionCoordinator(guestBProf)
            coordA.attachTransport(tA, TransportChannelKind.INTERNET_WEBRTC)
            coordB.attachTransport(tB, TransportChannelKind.INTERNET_WEBRTC)
            coordA.joinRoom("MESH01", hostPeerId = hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = false)
            coordB.joinRoom("MESH01", hostPeerId = hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = false)

            // Establish initial Mesh key exchange with host and between guests (so both know all peers)
            val hostT = RemoteRelayTransport(hostProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = hostProf.privateKeyHex)
            try {
                val allTransports = transports + (hostProf.publicKeyHex to hostT)
                hostT.relayEnvelopeSenderForTests = { target, payload ->
                    queuedEnvelopes += Triple(hostProf.publicKeyHex, target, JSONObject(payload.toString()))
                    true
                }
                tA.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(hostProf.publicKeyHex, guestAProf.publicKeyHex, guestBProf.publicKeyHex))
                tB.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(hostProf.publicKeyHex, guestAProf.publicKeyHex, guestBProf.publicKeyHex))
                while (queuedEnvelopes.isNotEmpty()) {
                    val (from, to, payload) = queuedEnvelopes.removeAt(0)
                    allTransports[to]?.handleRelayPayload(from, payload)
                }
                assertTrue(hostProf.publicKeyHex in tA.connectedPeerIds())
                assertTrue(guestBProf.publicKeyHex in tA.connectedPeerIds())
                // Exchange greetings so both guests have each other in connectedPeers
                coordA.sendPeerHelloNow(guestBProf.publicKeyHex)
                coordB.sendPeerHelloNow(guestAProf.publicKeyHex)
                drainEnvelopes()
            } finally {
                hostT.closeAll()
            }

            // Simulate local outage on both guests while Host H leaves permanently
            tA.disconnectAllRelayPeers()
            tB.disconnectAllRelayPeers()
            queuedEnvelopes.clear()

            // Both reconnect to the Mesh room with peers = [A, B] (Host H is absent).
            // Envelopes are queued, NOT drained yet, so key exchange hasn't completed yet.
            tA.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            tB.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))

            // Host departure must be deferred until surviving peer channel (A <-> B) finishes kx!
            assertFalse(
                "Guest A must not elect host before surviving peer channel is ready",
                coordA.roomState.value.isHost
            )

            // Complete key exchanges and deliver resulting encrypted HostMigration broadcast
            drainEnvelopes()

            assertTrue("Guest A must become the elected Mesh host after channel is ready", coordA.roomState.value.isHost)
            assertEquals(guestAProf.publicKeyHex, coordA.roomState.value.hostPeerId)
            assertFalse("Guest B must remain a guest", coordB.roomState.value.isHost)
            assertEquals(
                "Guest B must receive A's HostMigration over the ready encrypted channel and agree on host A",
                guestAProf.publicKeyHex,
                coordB.roomState.value.hostPeerId
            )

            // Now verify Star reconnect preserves designated host even when absent from peers list
            val starGuestProf = Ed25519.createProfile("StarGuest")
            val starHostProf = Ed25519.createProfile("StarHost")
            val starT = RemoteRelayTransport(starGuestProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = starGuestProf.privateKeyHex)
            val starHostT = RemoteRelayTransport(starHostProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = starHostProf.privateKeyHex)
            try {
                val starQ = mutableListOf<Triple<String, String, JSONObject>>()
                starT.relayEnvelopeSenderForTests = { target, payload ->
                    starQ += Triple(starGuestProf.publicKeyHex, target, JSONObject(payload.toString()))
                    true
                }
                starHostT.relayEnvelopeSenderForTests = { target, payload ->
                    starQ += Triple(starHostProf.publicKeyHex, target, JSONObject(payload.toString()))
                    true
                }
                val starCoord = MultiplayerSessionCoordinator(starGuestProf)
                starCoord.attachTransport(starT, TransportChannelKind.INTERNET_WEBRTC)
                starCoord.joinRoom("STAR01", hostPeerId = starHostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = false)

                // Connect to Star host initially
                starT.handleReconnectRoomReady(starHostProf.publicKeyHex, "star", listOf(starHostProf.publicKeyHex, starGuestProf.publicKeyHex))
                while (starQ.isNotEmpty()) {
                    val (from, to, payload) = starQ.removeAt(0)
                    (if (to == starHostProf.publicKeyHex) starHostT else starT).handleRelayPayload(from, payload)
                }
                assertTrue(starHostProf.publicKeyHex in starT.connectedPeerIds())

                // Outage + Star guest reconnects while Star host is absent (peers contains only guest)
                starT.disconnectAllRelayPeers()
                starQ.clear()
                starT.handleReconnectRoomReady(starHostProf.publicKeyHex, "star", listOf(starGuestProf.publicKeyHex))
                assertFalse(
                    "Star reconnect must keep designated host in membership rather than marking it departed",
                    starHostProf.publicKeyHex in starCoord.roomState.value.disconnectedPeerIds
                )
                assertFalse(
                    "Star guest must NEVER promote itself to host when designated Star host is absent",
                    starCoord.roomState.value.isHost
                )
                assertEquals(starHostProf.publicKeyHex, starCoord.roomState.value.hostPeerId)
            } finally {
                starT.closeAll()
                starHostT.closeAll()
            }
        } finally {
            tA.closeAll()
            tB.closeAll()
        }
    }

    @Test
    fun asyncStartupFailureClearsProvisionalRoomAndInMatchFailurePreservesTakeovers() {
        val dir = Files.createTempDirectory("mcg_pr1b_vm_test").toFile()
        val hub = InMemoryTransportHub()
        val stopCalls = AtomicInteger(0)
        val capturedOnReady = AtomicReference<((String?) -> Unit)?>(null)
        val capturedOnError = AtomicReference<((String) -> Unit)?>(null)
        var returnNullTransport = false

        val factory = object : LiveTransportFactory {
            override fun hostTransport(
                kind: TransportChannelKind,
                profile: PlayerProfile,
                settings: NetworkSettings,
                starTopology: Boolean,
                maxPeers: Int,
                isPublic: Boolean,
                presetId: String?,
                roomCode: String?,
                onRoomReady: (roomCode: String?) -> Unit,
                onError: (String) -> Unit
            ): PeerTransport? {
                capturedOnReady.set(onRoomReady)
                capturedOnError.set(onError)
                if (returnNullTransport) {
                    onError("USB port busy")
                    return null
                }
                return hub.createTransport(profile.publicKeyHex)
            }

            override fun joinTransport(
                kind: TransportChannelKind,
                roomCode: String,
                profile: PlayerProfile,
                settings: NetworkSettings,
                onJoined: (hostPeerId: String?) -> Unit,
                onError: (String) -> Unit
            ): PeerTransport? = null

            override fun stopActiveTransport() {
                stopCalls.incrementAndGet()
            }
        }

        val vm = AppViewModel(repository = LocalPersistenceRepository(dir), transportFactory = factory)
        try {
            val preset = vm.registry.getPreset("spades")!!

            // 1. Async LAN NSD startup error (before onRoomReady) must clear provisional room and stop transport
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, expectedSeats = 4))
            assertTrue(vm.uiState.value.roomState.isActive)
            capturedOnError.get()!!.invoke("NSD registration failed")
            assertFalse(
                "Async startup error before onRoomReady must clear provisional room",
                vm.uiState.value.roomState.isActive
            )
            assertEquals("NSD registration failed", vm.uiState.value.roomState.lastError)
            assertTrue("Failed async startup must stop transport", stopCalls.get() >= 1)

            // 2. Error AFTER onRoomReady must NOT tear down the live room
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, expectedSeats = 4))
            capturedOnReady.get()!!.invoke(null)
            capturedOnError.get()!!.invoke("Transient post-startup error")
            assertTrue(
                "Error after successful startup must keep room active",
                vm.uiState.value.roomState.isActive
            )

            // 3. In-match synchronous host switch failure must preserve active match context & pending takeovers
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "Host"),
                Seat(1, "guest-1", "Guest1")
            )
            vm.startMatch(preset, preset.defaultRuleset, PlayMode.PASS_AND_PLAY, seats)
            var takeoverCancelled = false
            vm.sessionCoordinator.scheduleAfter = { _, _ -> ({ takeoverCancelled = true }) }
            val existingTransport = hub.createTransport(vm.uiState.value.profile.publicKeyHex)
            vm.sessionCoordinator.attachTransport(existingTransport, TransportChannelKind.LOCAL_LAN)
            vm.sessionCoordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 2, TransportChannelKind.LOCAL_LAN)
            vm.sessionCoordinator.updateActiveMatchContext((vm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId, seats)
            hub.simulateDisconnect("guest-1")
            assertTrue("guest-1" in vm.sessionCoordinator.roomState.value.disconnectedPeerIds)

            vm.prepareLiveSyncSwitch()
            returnNullTransport = true
            assertFalse(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.USB_DIRECT_P2P, expectedSeats = 2))
            assertFalse(
                "Failed in-match host switch must not cancel pending seat takeovers",
                takeoverCancelled
            )
            assertFalse(vm.uiState.value.roomState.isActive)
            assertEquals("USB port busy", vm.uiState.value.roomState.lastError)
            assertTrue(
                "Failed in-match host switch must restore disconnectedPeerIds recovery state",
                "guest-1" in vm.sessionCoordinator.roomState.value.disconnectedPeerIds
            )
        } finally {
            vm.leaveP2pRoom()
            dir.deleteRecursively()
        }
    }
}
