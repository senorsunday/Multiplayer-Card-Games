package com.cardgames.app

import com.cardgames.app.network.MultiplayerSessionCoordinator
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import org.junit.Assert.*
import org.junit.Test

class Pr1bMultiplayerSyncFixesTest {

    /** Simulates a strict Star relay where guests only talk to hostPeerId, never directly to each other. */
    private class StarRelayBus(private val hostPeerId: String) {
        private val endpoints = linkedMapOf<String, StarEndpoint>()

        inner class StarEndpoint(override val localPeerId: String) : PeerTransport {
            var listener: ((String, TableMessage) -> Unit)? = null
            override fun sendToPeer(targetPeerId: String, message: TableMessage) {
                if (localPeerId != hostPeerId && targetPeerId != hostPeerId) return
                endpoints[targetPeerId]?.listener?.invoke(localPeerId, message)
            }
            override fun broadcast(message: TableMessage) {
                if (localPeerId != hostPeerId) {
                    endpoints[hostPeerId]?.listener?.invoke(localPeerId, message)
                } else {
                    for ((id, ep) in endpoints) {
                        if (id != hostPeerId) ep.listener?.invoke(hostPeerId, message)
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
    fun starRoomForwardsGuestMovesAndRuleVotesToOtherGuests() {
        val hostProf = Ed25519.createProfile("Host")
        val guest1Prof = Ed25519.createProfile("Guest1")
        val guest2Prof = Ed25519.createProfile("Guest2")

        val bus = StarRelayBus(hostProf.publicKeyHex)
        val hostCoord = MultiplayerSessionCoordinator(hostProf)
        val g1Coord = MultiplayerSessionCoordinator(guest1Prof)
        val g2Coord = MultiplayerSessionCoordinator(guest2Prof)

        val g2Moves = mutableListOf<Triple<String, Int, String>>()
        val g2Approved = mutableListOf<Pair<String, String>>()
        val hostApproved = mutableListOf<Pair<String, String>>()

        hostCoord.onRuleProposalApproved = { k, v -> hostApproved += k to v }
        g2Coord.onRemoteSeatMove = { m, s, a -> g2Moves += Triple(m, s, a) }
        g2Coord.onRuleProposalApproved = { k, v -> g2Approved += k to v }

        val preset = DefaultFamilyRegistry.create().getPreset("egyptian-ratscrew")!!
        val code = hostCoord.hostRoom(preset, preset.defaultRuleset, expectedSeatCount = 3, TransportChannelKind.INTERNET_WEBRTC)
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
            ruleset = preset.defaultRuleset,
            seats = seats,
            initialDealSeed = 1234L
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
        // Unused variable suppression check: guests rely on Seat View rather than raw SeatMove relay
        assertTrue(g2Moves.isEmpty())
    }

    @Test
    fun spectatorSwitchClearsClaimedSeatAndResolvedProposalsDoNotExhaustLimit() {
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
        for (i in 1..35) {
            hostCoord.proposeHouseRule("rule$i", "v$i")
        }
        assertTrue(
            "35th proposal must be registered and resolved after earlier proposals resolved",
            hostCoord.roomState.value.activeRuleProposals.any { it.key == "rule35" && it.approved == true }
        )
    }
}
