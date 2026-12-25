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
    fun ballotsAreSignedHeldUntilTheirProposalAndScopedToOneMatch() {
        val hostProf = Ed25519.createProfile("Host")
        val aProf = Ed25519.createProfile("A")
        val bProf = Ed25519.createProfile("B")
        val hub = InMemoryTransportHub()
        val hostCoord = MultiplayerSessionCoordinator(hostProf, hub.createTransport(hostProf.publicKeyHex))
        val aT = hub.createTransport(aProf.publicKeyHex)
        val bT = hub.createTransport(bProf.publicKeyHex)
        val preset = DefaultFamilyRegistry.create().getPreset("egyptian-ratscrew")!!
        val rules = preset.defaultRuleset.copy(matchMode = MatchMode.DROP_IN, ruleLockEnabled = false)
        hostCoord.hostRoom(preset, rules, expectedSeatCount = 3, TransportChannelKind.INTERNET_WEBRTC)
        val seats = listOf(
            Seat(0, hostProf.publicKeyHex, "Host"),
            Seat(1, aProf.publicKeyHex, "A"),
            Seat(2, bProf.publicKeyHex, "B")
        )
        hostCoord.broadcastLobbyStart("ballot-m1", preset, rules, seats)
        fun proposal(id: String, matchId: String) = TableMessage.HouseRuleProposal(
            id, "slapSandwiches", "false", aProf.publicKeyHex,
            signatureHex = com.cardgames.core.protocol.HouseRuleAuth.signProposal(aProf, id, "slapSandwiches", "false", matchId),
            matchId = matchId
        )
        fun vote(id: String, matchId: String) = com.cardgames.core.protocol.HouseRuleAuth
            .proposalDigestHex(matchId, aProf.publicKeyHex, id, "slapSandwiches", "false").let { digest ->
                TableMessage.HouseRuleVote(
                    id, bProf.publicKeyHex, approve = false,
                    signatureHex = com.cardgames.core.protocol.HouseRuleAuth.signVote(bProf, id, false, digest, 1),
                    proposalDigestHex = digest, revision = 1
                )
            }
        fun votesOn(id: String) = hostCoord.roomState.value.activeRuleProposals.firstOrNull { it.proposalId == id }?.votes

        // A signed vote that outruns its proposal is held, then counted once the proposal arrives.
        bT.broadcast(vote("early", "ballot-m1"))
        assertNull(votesOn("early"))
        aT.broadcast(proposal("early", "ballot-m1"))
        assertEquals(false, votesOn("early")?.get(bProf.publicKeyHex))

        // An unsigned ballot from another device is refused, whatever the deal mode.
        aT.broadcast(proposal("unsigned", "ballot-m1"))
        bT.broadcast(TableMessage.HouseRuleVote("unsigned", bProf.publicKeyHex, approve = false))
        assertNull(votesOn("unsigned")?.get(bProf.publicKeyHex))
        aT.broadcast(TableMessage.HouseRuleProposal("unsigned-prop", "slapSandwiches", "true", aProf.publicKeyHex, matchId = "ballot-m1"))
        assertNull(hostCoord.roomState.value.activeRuleProposals.firstOrNull { it.proposalId == "unsigned-prop" })

        // A ballot still open when the next Match starts closes with the old Match.
        aT.broadcast(proposal("carry", "ballot-m1"))
        assertNotNull(votesOn("carry"))
        hostCoord.broadcastLobbyStart("ballot-m2", preset, rules, seats)
        assertNull("An open ballot from the previous Match must be dropped", votesOn("carry"))
        bT.broadcast(vote("carry", "ballot-m1"))
        assertNull(votesOn("carry"))
    }

    @Test
    fun earlyVotesOutliveTheFirstMatchSyncAndLobbyBallotsCloseWhenItStarts() {
        val hostProf = Ed25519.createProfile("Host")
        val aProf = Ed25519.createProfile("A")
        val bProf = Ed25519.createProfile("B")
        val hub = InMemoryTransportHub()
        val hostCoord = MultiplayerSessionCoordinator(hostProf, hub.createTransport(hostProf.publicKeyHex))
        val aT = hub.createTransport(aProf.publicKeyHex)
        val bT = hub.createTransport(bProf.publicKeyHex)
        val preset = DefaultFamilyRegistry.create().getPreset("egyptian-ratscrew")!!
        val rules = preset.defaultRuleset.copy(matchMode = MatchMode.DROP_IN, ruleLockEnabled = false)
        val code = hostCoord.hostRoom(preset, rules, expectedSeatCount = 3, TransportChannelKind.INTERNET_WEBRTC)
        // A second Player in the lobby, so a lobby ballot stays open until they vote.
        val cProf = Ed25519.createProfile("C")
        MultiplayerSessionCoordinator(cProf, hub.createTransport(cProf.publicKeyHex))
            .joinRoom(code, hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = true)
        val auth = com.cardgames.core.protocol.HouseRuleAuth
        fun votesOn(id: String) = hostCoord.roomState.value.activeRuleProposals.firstOrNull { it.proposalId == id }?.votes

        // A ballot opened in the lobby, before any Match.
        val lobbyId = hostCoord.proposeHouseRule("burnOnFalseSlap", "false")
        assertNull(hostCoord.roomState.value.activeRuleProposals.single { it.proposalId == lobbyId }.approved)
        // B's signed vote for the first Match's proposal arrives before this device learns that Match.
        val digest = auth.proposalDigestHex("first-m", aProf.publicKeyHex, "first", "slapSandwiches", "false")
        bT.broadcast(
            TableMessage.HouseRuleVote(
                "first", bProf.publicKeyHex, approve = false,
                signatureHex = auth.signVote(bProf, "first", false, digest, 1),
                proposalDigestHex = digest, revision = 1
            )
        )
        val seats = listOf(
            Seat(0, hostProf.publicKeyHex, "Host"),
            Seat(1, aProf.publicKeyHex, "A"),
            Seat(2, bProf.publicKeyHex, "B")
        )
        hostCoord.broadcastLobbyStart("first-m", preset, rules, seats)
        assertNull("A lobby ballot must close when the Match starts", votesOn(lobbyId))
        aT.broadcast(
            TableMessage.HouseRuleProposal(
                "first", "slapSandwiches", "false", aProf.publicKeyHex,
                signatureHex = auth.signProposal(aProf, "first", "slapSandwiches", "false", "first-m"),
                matchId = "first-m"
            )
        )
        assertEquals("The held vote must survive the first sync and count", false, votesOn("first")?.get(bProf.publicKeyHex))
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
        hostCoord.onRuleProposalApproved = { _, k, v -> hostApproved += k to v }
        g2Coord.onRuleProposalApproved = { _, k, v -> g2Approved += k to v }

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

        // 3b. Host cannot forge an unsigned HouseRuleProposal attributed to Guest 1
        bus.endpointFor(hostProf.publicKeyHex).broadcast(
            TableMessage.HouseRuleProposal("forged-star-prop", "slapDoubles", "false", guest1Prof.publicKeyHex, signatureHex = "")
        )
        assertTrue(
            "Guest 2 coordinator must reject unsigned host-relayed guest proposal",
            g2Coord.roomState.value.activeRuleProposals.none { it.proposalId == "forged-star-prop" }
        )
        g2Coord.voteHouseRule("forged-star-prop", approve = true)
        assertNotEquals(
            "Guest 2 CardTableSession must not apply unsigned host-relayed guest proposal",
            "false",
            g2Coord.tableSession?.ruleset?.houseRules?.get("slapDoubles")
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
    fun aPeerListedAgainAfterAnOutageIsReportedIfItLeavesBeforeItsKeyExchange() {
        val aProf = Ed25519.createProfile("A")
        val bProf = Ed25519.createProfile("B")
        val tA = RemoteRelayTransport(aProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = aProf.privateKeyHex)
        val tB = RemoteRelayTransport(bProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = bProf.privateKeyHex)
        try {
            tA.scheduleDeferredFlush = { _, _ -> }
            tB.scheduleDeferredFlush = { _, _ -> }
            val queue = mutableListOf<Triple<String, String, JSONObject>>()
            tA.relayEnvelopeSenderForTests = { target, payload -> queue += Triple(aProf.publicKeyHex, target, JSONObject(payload.toString())); true }
            tB.relayEnvelopeSenderForTests = { target, payload -> queue += Triple(bProf.publicKeyHex, target, JSONObject(payload.toString())); true }
            val byId = mapOf(aProf.publicKeyHex to tA, bProf.publicKeyHex to tB)
            val departedAtA = mutableListOf<String>()
            tA.setConnectionLifecycleListener(onPeerDisconnected = { departedAtA += it }, onReconnected = {})
            val members = listOf(aProf.publicKeyHex, bProf.publicKeyHex)
            tA.handleReconnectRoomReady(bProf.publicKeyHex, "mesh", members)
            tB.handleReconnectRoomReady(bProf.publicKeyHex, "mesh", members)
            while (queue.isNotEmpty()) queue.removeAt(0).let { (from, to, payload) -> byId[to]?.handleRelayPayload(from, payload) }
            assertTrue(bProf.publicKeyHex in tA.connectedPeerIds())

            // A's link drops; on rejoining, B is listed again but leaves before its key exchange finishes.
            tA.disconnectAllRelayPeers()
            queue.clear()
            // A room-ready callback from a socket already retired must change nothing: B stays in the
            // outage history for the real reconciliation below.
            tA.handleReconnectRoomReady(aProf.publicKeyHex, "star", listOf(aProf.publicKeyHex), gen = -1)
            assertTrue(departedAtA.isEmpty())
            fun field(name: String) = RemoteRelayTransport::class.java.getDeclaredField(name).apply { isAccessible = true }.get(tA)
            assertEquals("A stale callback must not change the Hub", bProf.publicKeyHex, field("activeHostId"))
            assertEquals("A stale callback must not change the topology", "mesh", field("activeTopology"))
            tA.handleReconnectRoomReady(bProf.publicKeyHex, "mesh", members)
            assertTrue(departedAtA.isEmpty())
            tA.handlePeerLeft(bProf.publicKeyHex)
            assertEquals("B's departure must still be reported", listOf(bProf.publicKeyHex), departedAtA)
        } finally {
            tA.closeAll()
            tB.closeAll()
        }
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
            val pendingTimeoutsA = mutableListOf<() -> Unit>()
            val pendingTimeoutsB = mutableListOf<() -> Unit>()
            tA.scheduleDeferredFlush = { _, task -> pendingTimeoutsA += task }
            tB.scheduleDeferredFlush = { _, task -> pendingTimeoutsB += task }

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
            pendingTimeoutsA.clear()
            pendingTimeoutsB.clear()

            // Both reconnect to the Mesh room with peers = [A, B] (Host H is absent).
            // Controllable scheduler holds the fallback timeout so this check never races wall clock.
            tA.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            tB.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))

            assertEquals("Mesh reconnect with departed host must schedule a deferred fallback timeout", 1, pendingTimeoutsA.size)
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

            // Now verify Star reconnect preserves designated host even after any deferred timeout runs
            val starGuestProf = Ed25519.createProfile("StarGuest")
            val starHostProf = Ed25519.createProfile("StarHost")
            val starT = RemoteRelayTransport(starGuestProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = starGuestProf.privateKeyHex)
            val starHostT = RemoteRelayTransport(starHostProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = starHostProf.privateKeyHex)
            try {
                val starTimeouts = mutableListOf<() -> Unit>()
                starT.scheduleDeferredFlush = { _, task -> starTimeouts += task }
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
                starTimeouts.clear()
                starT.handleReconnectRoomReady(starHostProf.publicKeyHex, "star", listOf(starGuestProf.publicKeyHex))
                // Execute any scheduled fallback timeouts while Star host stays absent
                starTimeouts.forEach { it() }
                assertTrue(
                    "Star reconnect with only designated host absent must not schedule a host departure timeout",
                    starTimeouts.isEmpty()
                )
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
    fun meshFallbackTimeoutReplaysMigrationToLatePeerAndReconcilesReturningOriginalHost() {
        val hostProf = Ed25519.createProfile("Host")
        val p1 = Ed25519.createProfile("Guest1")
        val p2 = Ed25519.createProfile("Guest2")
        val (guestAProf, guestBProf) = if (p1.publicKeyHex < p2.publicKeyHex) p1 to p2 else p2 to p1

        val hostT = RemoteRelayTransport(hostProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = hostProf.privateKeyHex)
        val tA = RemoteRelayTransport(guestAProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = guestAProf.privateKeyHex)
        val tB = RemoteRelayTransport(guestBProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = guestBProf.privateKeyHex)
        try {
            val timeoutsA = mutableListOf<() -> Unit>()
            val timeoutsB = mutableListOf<() -> Unit>()
            tA.scheduleDeferredFlush = { _, task -> timeoutsA += task }
            tB.scheduleDeferredFlush = { _, task -> timeoutsB += task }

            val allTransports = mapOf(
                hostProf.publicKeyHex to hostT,
                guestAProf.publicKeyHex to tA,
                guestBProf.publicKeyHex to tB
            )
            val envelopes = mutableListOf<Triple<String, String, JSONObject>>()
            for ((id, tr) in allTransports) {
                tr.relayEnvelopeSenderForTests = { target, payload ->
                    envelopes += Triple(id, target, JSONObject(payload.toString()))
                    true
                }
            }
            fun drainAll(targets: Set<String> = allTransports.keys) {
                while (envelopes.isNotEmpty()) {
                    val (from, to, payload) = envelopes.removeAt(0)
                    if (to in targets) {
                        allTransports[to]?.handleRelayPayload(from, payload)
                    }
                }
            }

            val preset = DefaultFamilyRegistry.create().getPreset("spades")!!
            val hostCoord = MultiplayerSessionCoordinator(hostProf)
            val coordA = MultiplayerSessionCoordinator(guestAProf)
            val coordB = MultiplayerSessionCoordinator(guestBProf)
            hostCoord.attachTransport(hostT, TransportChannelKind.INTERNET_WEBRTC)
            coordA.attachTransport(tA, TransportChannelKind.INTERNET_WEBRTC)
            coordB.attachTransport(tB, TransportChannelKind.INTERNET_WEBRTC)

            val code = hostCoord.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 3, TransportChannelKind.INTERNET_WEBRTC)
            coordA.joinRoom(code, hostPeerId = hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = false)
            coordB.joinRoom(code, hostPeerId = hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = false)

            val allIds = listOf(hostProf.publicKeyHex, guestAProf.publicKeyHex, guestBProf.publicKeyHex)
            hostT.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", allIds)
            tA.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", allIds)
            tB.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", allIds)
            drainAll()
            coordA.sendPeerHelloNow(hostProf.publicKeyHex)
            coordB.sendPeerHelloNow(hostProf.publicKeyHex)
            coordA.sendPeerHelloNow(guestBProf.publicKeyHex)
            coordB.sendPeerHelloNow(guestAProf.publicKeyHex)
            drainAll()

            // Outage across all three peers; Guest A and Guest B reconnect without Host H
            hostT.disconnectAllRelayPeers()
            tA.disconnectAllRelayPeers()
            tB.disconnectAllRelayPeers()
            envelopes.clear()
            timeoutsA.clear()
            timeoutsB.clear()

            tA.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            tB.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))

            // 1. Trigger Guest A's fallback timeout BEFORE Guest B completes key exchange!
            assertEquals(1, timeoutsA.size)
            timeoutsA.removeAt(0).invoke()
            assertTrue("Fallback timeout must allow Guest A to become host when survivor stalls", coordA.roomState.value.isHost)
            assertFalse("Guest B has not completed kx yet so still sees original host", coordB.roomState.value.hostPeerId == guestAProf.publicKeyHex)

            // 2. Now Guest B finishes key exchange with Guest A -> Guest A replays HostMigration to Guest B
            drainAll(setOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            assertEquals(
                "Late-connecting Mesh peer must receive replayed HostMigration upon channel completion",
                guestAProf.publicKeyHex,
                coordB.roomState.value.hostPeerId
            )

            // 3. Original Mesh host H now reconnects to the lobby after its outage -> takes it back, and A steps down
            tA.handlePeerJoined(hostProf.publicKeyHex)
            tB.handlePeerJoined(hostProf.publicKeyHex)
            hostT.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", allIds)
            drainAll()
            assertTrue("A returning lobby host keeps the lobby it never gave up", hostCoord.roomState.value.isHost)
            assertFalse("The stand-in host must step down", coordA.roomState.value.isHost)
            for (coord in listOf(hostCoord, coordA, coordB)) {
                assertEquals("Everyone must agree on the original host", hostProf.publicKeyHex, coord.roomState.value.hostPeerId)
            }
        } finally {
            hostT.closeAll()
            tA.closeAll()
            tB.closeAll()
        }
    }

    @Test
    fun briefPeerRejoinAndLeaveBeforeKeyExchangeStillReportsDeparture() {
        val localProf = Ed25519.createProfile("Local")
        val survivorProf = Ed25519.createProfile("Survivor")
        val flappyProf = Ed25519.createProfile("Flappy")

        val tLocal = RemoteRelayTransport(localProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = localProf.privateKeyHex)
        val tSurv = RemoteRelayTransport(survivorProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = survivorProf.privateKeyHex)
        val tFlappy = RemoteRelayTransport(flappyProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = flappyProf.privateKeyHex)
        try {
            val scheduledTimeouts = mutableListOf<() -> Unit>()
            tLocal.scheduleDeferredFlush = { _, task -> scheduledTimeouts += task }
            val departures = mutableListOf<String>()
            tLocal.setConnectionLifecycleListener(
                onPeerDisconnected = { departures += it },
                onReconnected = {}
            )

            val transports = mapOf(
                localProf.publicKeyHex to tLocal,
                survivorProf.publicKeyHex to tSurv,
                flappyProf.publicKeyHex to tFlappy
            )
            val envelopes = mutableListOf<Triple<String, String, JSONObject>>()
            for ((id, tr) in transports) {
                tr.relayEnvelopeSenderForTests = { target, payload ->
                    envelopes += Triple(id, target, JSONObject(payload.toString()))
                    true
                }
            }
            fun drain(targets: Set<String> = transports.keys) {
                while (envelopes.isNotEmpty()) {
                    val (from, to, payload) = envelopes.removeAt(0)
                    if (to in targets) transports[to]?.handleRelayPayload(from, payload)
                }
            }

            // Connect initially to both Survivor and Flappy
            tLocal.handleReconnectRoomReady(
                localProf.publicKeyHex,
                "mesh",
                listOf(localProf.publicKeyHex, survivorProf.publicKeyHex, flappyProf.publicKeyHex)
            )
            drain()
            assertTrue(flappyProf.publicKeyHex in tLocal.connectedPeerIds())

            // Local outage, then reconnect with only Survivor present (Flappy absent -> deferred departure)
            tLocal.disconnectAllRelayPeers()
            envelopes.clear()
            scheduledTimeouts.clear()
            departures.clear()

            tLocal.handleReconnectRoomReady(
                localProf.publicKeyHex,
                "mesh",
                listOf(localProf.publicKeyHex, survivorProf.publicKeyHex)
            )

            // Flappy briefly rejoins (peer_joined) BEFORE completing kx
            tLocal.handlePeerJoined(flappyProf.publicKeyHex)

            // Survivor completes kx AND fallback timeout fires while Flappy is back in the room negotiating kx:
            // Flappy must NOT be falsely reported as departed while present in room!
            drain(setOf(localProf.publicKeyHex, survivorProf.publicKeyHex))
            scheduledTimeouts.forEach { it() }
            assertFalse(
                "Peer back in room negotiating kx must not trigger a stale timeout departure",
                flappyProf.publicKeyHex in departures
            )

            // Now Flappy leaves BEFORE finishing kx -> departure MUST be reported!
            tLocal.handlePeerLeft(flappyProf.publicKeyHex)
            assertTrue(
                "Peer that rejoined briefly and left before kx completed must still report departure",
                flappyProf.publicKeyHex in departures
            )
        } finally {
            tLocal.closeAll()
            tSurv.closeAll()
            tFlappy.closeAll()
        }
    }

    @Test
    fun asyncStartupFailureClearsProvisionalRoomAndInMatchFailurePreservesTakeovers() {
        val dir = Files.createTempDirectory("mcg_pr1b_vm_test").toFile()
        val hub = InMemoryTransportHub()
        val stopAllCalls = AtomicInteger(0)
        val stoppedSpecific = mutableListOf<PeerTransport>()
        var currentTransport: PeerTransport? = null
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
                val t = hub.createTransport(profile.publicKeyHex)
                currentTransport = t
                return t
            }

            override fun joinTransport(
                kind: TransportChannelKind,
                roomCode: String,
                profile: PlayerProfile,
                settings: NetworkSettings,
                onJoined: (hostPeerId: String?) -> Unit,
                onError: (String) -> Unit
            ): PeerTransport? {
                val t = hub.createTransport(profile.publicKeyHex)
                currentTransport = t
                onJoined("remote-host")
                return t
            }

            override fun stopActiveTransport() {
                stopAllCalls.incrementAndGet()
                currentTransport = null
            }

            override fun stopTransportIfActive(transport: PeerTransport) {
                if (currentTransport === transport) {
                    stoppedSpecific += transport
                    currentTransport = null
                }
            }
        }

        val vm = AppViewModel(repository = LocalPersistenceRepository(dir), transportFactory = factory)
        try {
            val preset = vm.registry.getPreset("spades")!!

            // 1. Async Nearby/LAN startup error (before onRoomReady) must clear provisional room and stop only that transport
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.NEARBY_P2P, expectedSeats = 4))
            val firstTransport = currentTransport!!
            assertTrue(vm.uiState.value.roomState.isActive)
            capturedOnError.get()!!.invoke("Nearby advertising failed")
            assertFalse(
                "Async startup error before onRoomReady must clear provisional room",
                vm.uiState.value.roomState.isActive
            )
            assertEquals("Nearby advertising failed", vm.uiState.value.roomState.lastError)
            assertEquals(listOf(firstTransport), stoppedSpecific)

            // 1b. Stale startup error after transitioning to joinDiscoveredLobby must NOT reset the join or stop its transport
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, expectedSeats = 4))
            val staleErrorCb = capturedOnError.get()!!
            val staleHostTransport = currentTransport!!
            vm.joinDiscoveredLobby(
                com.cardgames.app.network.DiscoveredLobby(
                    id = "disc-lan-1",
                    channel = TransportChannelKind.LOCAL_LAN,
                    hostName = "RemoteHost",
                    presetId = preset.id,
                    roomCode = "JOIN01"
                )
            )
            val joinTransport = currentTransport!!
            assertNotSame(staleHostTransport, joinTransport)
            val stopCountBeforeStale = stopAllCalls.get()
            staleErrorCb.invoke("Late stale host failure")
            assertTrue("Stale host error must not tear down active joined room", vm.uiState.value.roomState.isActive)
            assertEquals("JOIN01", vm.uiState.value.roomState.roomCode)
            assertSame("Stale host error must not stop the successor join transport", joinTransport, currentTransport)
            assertEquals(stopCountBeforeStale, stopAllCalls.get())

            // 2. Error AFTER onRoomReady must NOT tear down the live room
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, expectedSeats = 4))
            capturedOnReady.get()!!.invoke(null)
            capturedOnError.get()!!.invoke("Transient post-startup error")
            assertTrue(
                "Error after successful startup must keep room active",
                vm.uiState.value.roomState.isActive
            )

            // 3. In-match synchronous host switch failure by original Hub must preserve host authority &
            //    allow pending reconnect-grace AI takeover timer to still complete locally.
            val seats = listOf(
                Seat(0, vm.uiState.value.profile.publicKeyHex, "Host"),
                Seat(1, "guest-1", "Guest1")
            )
            vm.startMatch(preset, preset.defaultRuleset, PlayMode.PASS_AND_PLAY, seats)
            var takeoverCancelled = false
            val scheduledTakeover = AtomicReference<(() -> Unit)?>(null)
            vm.sessionCoordinator.scheduleAfter = { _, task ->
                scheduledTakeover.set(task)
                ({ takeoverCancelled = true })
            }
            val existingTransport = hub.createTransport(vm.uiState.value.profile.publicKeyHex)
            vm.sessionCoordinator.attachTransport(existingTransport, TransportChannelKind.LOCAL_LAN)
            vm.sessionCoordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 2, TransportChannelKind.LOCAL_LAN)
            vm.sessionCoordinator.updateActiveMatchContext((vm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId, seats)
            hub.simulateDisconnect("guest-1")
            assertTrue("guest-1" in vm.sessionCoordinator.roomState.value.disconnectedPeerIds)
            assertNotNull("Disconnect must schedule reconnect-grace AI takeover", scheduledTakeover.get())

            vm.prepareLiveSyncSwitch()
            returnNullTransport = true
            assertFalse(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.USB_DIRECT_P2P, expectedSeats = 2))
            assertFalse(
                "Failed in-match host switch must not cancel pending seat takeovers",
                takeoverCancelled
            )
            assertFalse(vm.uiState.value.roomState.isActive)
            assertTrue(
                "Failed in-match switch by original Hub must preserve isHost so pending takeover can still complete",
                vm.sessionCoordinator.roomState.value.isHost
            )
            assertEquals("USB port busy", vm.uiState.value.roomState.lastError)
            assertTrue(
                "Failed in-match host switch must restore disconnectedPeerIds recovery state",
                "guest-1" in vm.sessionCoordinator.roomState.value.disconnectedPeerIds
            )
            // Fire the pending grace timer now: original Hub must still assign AI to Seat 1 locally!
            scheduledTakeover.get()!!.invoke()
            assertTrue(
                "Original Hub's pending reconnect-grace timer must still complete AI takeover after failed switch",
                1 in vm.sessionCoordinator.roomState.value.botHeldSeats
            )

            // 3b. Reconnect-grace timer firing DURING startup (before failure rollback) must stay recorded in botHeldSeats
            returnNullTransport = false
            vm.sessionCoordinator.attachTransport(existingTransport, TransportChannelKind.LOCAL_LAN)
            vm.sessionCoordinator.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 2, TransportChannelKind.LOCAL_LAN)
            vm.sessionCoordinator.updateActiveMatchContext((vm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId, seats)
            val activeMatchId = (vm.uiState.value.screen as AppScreen.ActiveTable).controller.matchId
            // Start without the earlier hold, so the rollback below can only keep one made during startup.
            vm.sessionCoordinator.broadcastBotTakeover(activeMatchId, 1, false)
            assertFalse(1 in vm.sessionCoordinator.roomState.value.botHeldSeats)
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.NEARBY_P2P, expectedSeats = 2))
            assertTrue(vm.sessionCoordinator.roomState.value.isActive)
            assertFalse(1 in vm.sessionCoordinator.roomState.value.botHeldSeats)
            // Simulate a Seat 1 takeover completing while Nearby startup is still pending
            vm.sessionCoordinator.markPeerDisconnected("guest-1", seatIndex = 1, matchId = activeMatchId)
            assertTrue(1 in vm.sessionCoordinator.roomState.value.botHeldSeats)
            capturedOnError.get()!!.invoke("Nearby start failed mid-match")
            assertFalse("The failed Nearby attempt must have rolled back", vm.sessionCoordinator.roomState.value.isActive)
            assertEquals("Nearby start failed mid-match", vm.sessionCoordinator.roomState.value.lastError)
            assertTrue(
                "AI hold completed during startup must survive startup-failure rollback",
                1 in vm.sessionCoordinator.roomState.value.botHeldSeats
            )

            // 4. Failed in-match host switch by a Guest (even with overlapping provisional host attempts!)
            //    must NOT grant host takeover authority
            vm.sessionCoordinator.joinRoom("GUES01", hostPeerId = "remote-hub", TransportChannelKind.LOCAL_LAN, sendHello = false)
            assertFalse(vm.sessionCoordinator.roomState.value.isHost)
            // First overlapping provisional host attempt (Internet) — never calls onRoomReady
            returnNullTransport = false
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, expectedSeats = 2))
            // Second overlapping provisional host attempt (Nearby) — fails before onRoomReady
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.NEARBY_P2P, expectedSeats = 2))
            capturedOnError.get()!!.invoke("Nearby failed after overlapping Internet attempt")
            assertFalse(
                "Overlapping failed host attempts by a Guest must still restore isHost = false",
                vm.sessionCoordinator.roomState.value.isHost
            )
            assertEquals("remote-hub", vm.sessionCoordinator.roomState.value.hostPeerId)

            // 5. Late lobby Internet startup failure AFTER startMatch must preserve active Match context
            vm.leaveP2pRoom()
            vm.openLobby(preset, preset.defaultRuleset)
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, expectedSeats = 2))
            val lateInternetError = capturedOnError.get()!!
            vm.startMatch(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            assertTrue(vm.sessionCoordinator.hasActiveMatch())
            lateInternetError.invoke("Signaling timeout after Match started")
            assertFalse("The late Internet failure must have rolled back", vm.sessionCoordinator.roomState.value.isActive)
            assertEquals("Signaling timeout after Match started", vm.sessionCoordinator.roomState.value.lastError)
            assertTrue(
                "Late lobby startup failure after startMatch must preserve active Match context",
                vm.sessionCoordinator.hasActiveMatch()
            )
            assertTrue(
                "Late lobby startup failure after startMatch must keep local Hub authority",
                vm.sessionCoordinator.roomState.value.isHost
            )

            // 6. A Match started during a pending Internet attempt, then a replacement Nearby attempt
            //    that fails: the locally created Match keeps this device as its Hub.
            vm.leaveP2pRoom()
            vm.openLobby(preset, preset.defaultRuleset)
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, expectedSeats = 2))
            vm.startMatch(preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            assertTrue(vm.hostP2pRoom(preset, preset.defaultRuleset, PlayMode.NEARBY_P2P, expectedSeats = 2))
            capturedOnError.get()!!.invoke("Nearby advertising failed")
            assertFalse(vm.sessionCoordinator.roomState.value.isActive)
            assertEquals("Nearby advertising failed", vm.sessionCoordinator.roomState.value.lastError)
            assertTrue(
                "A replacement attempt's failure must keep the locally created Match's Hub identity",
                vm.sessionCoordinator.roomState.value.isHost
            )
            assertEquals(vm.uiState.value.profile.publicKeyHex, vm.sessionCoordinator.roomState.value.hostPeerId)
        } finally {
            vm.leaveP2pRoom()
            dir.deleteRecursively()
        }
    }

    @Test
    fun electedMeshHubRemainsDiscoverableAfterMatchStartForLateSurvivor() {
        val hostProf = Ed25519.createProfile("Host")
        val p1 = Ed25519.createProfile("Guest1")
        val p2 = Ed25519.createProfile("Guest2")
        val (guestAProf, guestBProf) = if (p1.publicKeyHex < p2.publicKeyHex) p1 to p2 else p2 to p1

        val hostT = RemoteRelayTransport(hostProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = hostProf.privateKeyHex)
        val tA = RemoteRelayTransport(guestAProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = guestAProf.privateKeyHex)
        val tB = RemoteRelayTransport(guestBProf.publicKeyHex, NetworkSettings(), localPrivateKeyHex = guestBProf.privateKeyHex)
        try {
            val timeoutsA = mutableListOf<() -> Unit>()
            tA.scheduleDeferredFlush = { _, task -> timeoutsA += task }
            tB.scheduleDeferredFlush = { _, _ -> }

            val allTransports = mapOf(
                hostProf.publicKeyHex to hostT,
                guestAProf.publicKeyHex to tA,
                guestBProf.publicKeyHex to tB
            )
            val envelopes = mutableListOf<Triple<String, String, JSONObject>>()
            for ((id, tr) in allTransports) {
                tr.relayEnvelopeSenderForTests = { target, payload ->
                    envelopes += Triple(id, target, JSONObject(payload.toString()))
                    true
                }
            }
            fun drainAll(targets: Set<String> = allTransports.keys) {
                while (envelopes.isNotEmpty()) {
                    val (from, to, payload) = envelopes.removeAt(0)
                    if (to in targets) allTransports[to]?.handleRelayPayload(from, payload)
                }
            }

            val preset = DefaultFamilyRegistry.create().getPreset("spades")!!
            val hostCoord = MultiplayerSessionCoordinator(hostProf)
            val coordA = MultiplayerSessionCoordinator(guestAProf)
            val coordB = MultiplayerSessionCoordinator(guestBProf)
            val bSeatViews = mutableListOf<TableMessage.SeatView>()
            coordB.onSeatViewReceived = { bSeatViews += it }

            hostCoord.attachTransport(hostT, TransportChannelKind.INTERNET_WEBRTC)
            coordA.attachTransport(tA, TransportChannelKind.INTERNET_WEBRTC)
            coordB.attachTransport(tB, TransportChannelKind.INTERNET_WEBRTC)
            val code = hostCoord.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 3, TransportChannelKind.INTERNET_WEBRTC)
            coordA.joinRoom(code, hostPeerId = hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = false)
            coordB.joinRoom(code, hostPeerId = hostProf.publicKeyHex, TransportChannelKind.INTERNET_WEBRTC, sendHello = false)

            val allIds = listOf(hostProf.publicKeyHex, guestAProf.publicKeyHex, guestBProf.publicKeyHex)
            hostT.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", allIds)
            tA.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", allIds)
            tB.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", allIds)
            drainAll()
            coordA.sendPeerHelloNow(guestBProf.publicKeyHex)
            coordB.sendPeerHelloNow(guestAProf.publicKeyHex)
            drainAll()

            // Outage; Guest A & B reconnect without Host H. A wins lobby election on timeout.
            hostT.disconnectAllRelayPeers()
            tA.disconnectAllRelayPeers()
            tB.disconnectAllRelayPeers()
            envelopes.clear()
            timeoutsA.clear()

            tA.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            tB.handleReconnectRoomReady(hostProf.publicKeyHex, "mesh", listOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            timeoutsA.removeAt(0).invoke()
            assertTrue(coordA.roomState.value.isHost)

            // Elected Hub A starts the Match BEFORE Guest B finishes key exchange!
            val seats = listOf(
                Seat(0, guestAProf.publicKeyHex, "GuestA"),
                Seat(1, guestBProf.publicKeyHex, "GuestB")
            )
            coordA.broadcastLobbyStart(
                matchId = "match-after-failover",
                preset = preset,
                ruleset = preset.defaultRuleset,
                seats = seats
            )

            // Now Guest B finishes key exchange with A -> must still receive replayed HostMigration!
            drainAll(setOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            assertEquals(
                "Late survivor finishing kx after Match start must still converge on elected Hub A",
                guestAProf.publicKeyHex,
                coordB.roomState.value.hostPeerId
            )

            // And Guest B must accept SeatView messages from elected Hub A!
            coordA.sendSeatView(
                guestBProf.publicKeyHex,
                TableMessage.SeatView("match-after-failover", seatIndex = 1, dealNumber = 1, position = 0, view = byteArrayOf(1, 2, 3))
            )
            drainAll(setOf(guestAProf.publicKeyHex, guestBProf.publicKeyHex))
            assertEquals(
                "Late survivor must accept SeatViews from elected Hub A after replayed HostMigration",
                1,
                bSeatViews.size
            )
        } finally {
            hostT.closeAll()
            tA.closeAll()
            tB.closeAll()
        }
    }
}
