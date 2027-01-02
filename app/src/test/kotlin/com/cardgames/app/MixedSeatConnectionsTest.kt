package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.CompositePeerTransport
import com.cardgames.app.network.MixedSeatHub
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import org.junit.Assert.*
import com.cardgames.core.multiplayer.ConnectionEvent
import org.junit.Test
import java.nio.file.Files

/**
 * Android Hub tables where each human Player has their own connection: several live transports at
 * once, turn codes next to live Seats, and Connection Switches that wait for a Safe Point.
 */
class MixedSeatConnectionsTest {

    private val dirs = mutableListOf<java.io.File>()

    private fun newViewModel(name: String, factory: LiveTransportFactory? = null): AppViewModel {
        val dir = Files.createTempDirectory("mcg_mixed_test").toFile().also { dirs += it }
        val repo = LocalPersistenceRepository(dir)
        repo.saveProfile(repo.loadOrCreateProfile().copy(displayName = name))
        return AppViewModel(repository = repo, transportFactory = factory)
    }

    /** Hosts each kind on its own in-memory network, like separate radios. */
    private class FakeHubFactory(private val hubs: Map<TransportChannelKind, InMemoryTransportHub>) : LiveTransportFactory {
        val started = mutableListOf<TransportChannelKind>()
        /** Starts of a kind that fail first, as when a permission is still missing. */
        val failuresLeft = mutableMapOf<TransportChannelKind, Int>()

        override fun hostTransport(
            kind: TransportChannelKind, profile: PlayerProfile, settings: NetworkSettings, starTopology: Boolean,
            maxPeers: Int, isPublic: Boolean, presetId: String?, roomCode: String?,
            onRoomReady: (roomCode: String?) -> Unit, onError: (String) -> Unit
        ): PeerTransport? = null

        override fun joinTransport(
            kind: TransportChannelKind, roomCode: String, profile: PlayerProfile, settings: NetworkSettings,
            onJoined: (hostPeerId: String?) -> Unit, onError: (String) -> Unit
        ): PeerTransport? = null

        override fun hostAdditionalTransport(
            kind: TransportChannelKind, profile: PlayerProfile, settings: NetworkSettings, maxPeers: Int,
            presetId: String?, roomCode: String?, onRoomReady: (roomCode: String?) -> Unit, onError: (String) -> Unit
        ): PeerTransport? {
            val hub = hubs[kind] ?: return null
            if (failuresLeft[kind]?.let { it > 0 } == true) {
                failuresLeft[kind] = failuresLeft.getValue(kind) - 1
                onError("Wi-Fi permission denied")
                return null
            }
            started += kind
            onRoomReady(if (kind == TransportChannelKind.INTERNET_WEBRTC) "RLY234" else null)
            return hub.createTransport(profile.publicKeyHex)
        }

        override fun stopActiveTransport() = Unit
    }

    private fun AppViewModel.table(): TableMatchController = (uiState.value.screen as AppScreen.ActiveTable).controller
    private fun AppViewModel.id(): String = uiState.value.profile.publicKeyHex

    private fun joinAsGuest(vm: AppViewModel, hub: InMemoryTransportHub, kind: TransportChannelKind, hostId: String, roomCode: String) {
        vm.sessionCoordinator.attachTransport(hub.createTransport(vm.id()), kind)
        vm.sessionCoordinator.joinRoom(roomCode, hostPeerId = hostId, transportKind = kind)
    }

    /** A Guest plays its first legal card (or its first action) from its Seat View, as a Player would. */
    private fun guestMove(vm: AppViewModel): Boolean {
        val snap = vm.table().snapshot()
        val card = snap.handCards.firstOrNull { it.id in snap.legalCardIds }
        if (card != null) {
            vm.toggleCardSelection(card)
            return vm.playSelectedCards()
        }
        val action = snap.actionButtons.firstOrNull() ?: return false
        return vm.triggerTableAction(action.id)
    }

    @Test
    fun compositeRoutesPerMember() {
        val lan = InMemoryTransportHub(starHostPeerId = "hub")
        val relay = InMemoryTransportHub()
        val composite = CompositePeerTransport("hub")
        composite.addMember(TransportChannelKind.LOCAL_LAN, lan.createTransport("hub"))
        composite.addMember(TransportChannelKind.INTERNET_WEBRTC, relay.createTransport("hub"))
        val got = mutableListOf<Pair<String, String>>()
        composite.setMessageListener { from, msg -> got += from to msg::class.simpleName!! }
        val bob = lan.createTransport("bob")
        val dan = relay.createTransport("dan")
        val bobGot = mutableListOf<TableMessage>()
        val danGot = mutableListOf<TableMessage>()
        bob.setMessageListener { _, m -> bobGot += m }
        dan.setMessageListener { _, m -> danGot += m }

        val move = TableMessage.SeatMove("m", 1, 1, "ACT:1:X")
        bob.broadcast(move)
        assertEquals(listOf("bob" to "SeatMove"), got)
        assertEquals(TransportChannelKind.LOCAL_LAN, composite.kindOf("bob"))
        assertEquals(setOf("bob", "dan"), composite.connectedPeerIds())

        composite.sendToPeer("dan", TableMessage.ResyncRequest("m", "hub", "Hub"))
        assertEquals(1, danGot.size)
        assertTrue(bobGot.isEmpty())

        composite.broadcast(move)
        assertEquals(1, bobGot.size)
        assertEquals(2, danGot.size)

        composite.removeMember(TransportChannelKind.INTERNET_WEBRTC)
        assertEquals(setOf("bob"), composite.connectedPeerIds())
    }

    @Test
    fun aPinnedPlayerIsHeardAndReachedOnlyOnTheirOwnConnection() {
        val lan = InMemoryTransportHub(starHostPeerId = "hub")
        val usb = InMemoryTransportHub(starHostPeerId = "hub")
        val composite = CompositePeerTransport("hub")
        composite.addMember(TransportChannelKind.LOCAL_LAN, lan.createTransport("hub"))
        composite.addMember(TransportChannelKind.USB_DIRECT, usb.createTransport("hub"))
        val got = mutableListOf<Pair<String, TransportChannelKind?>>()
        composite.setMessageListener { from, _ -> got += from to composite.kindOf(from) }
        val bob = lan.createTransport("bob")
        val impostor = usb.createTransport("bob")
        val bobGot = mutableListOf<TableMessage>()
        val impostorGot = mutableListOf<TableMessage>()
        bob.setMessageListener { _, m -> bobGot += m }
        impostor.setMessageListener { _, m -> impostorGot += m }
        val move = TableMessage.SeatMove("m", 1, 1, "ACT:1:X")

        bob.broadcast(move)
        composite.pinRoute("bob", TransportChannelKind.LOCAL_LAN)
        // Another connection claiming Bob's key is neither heard nor sent his Seat's private traffic.
        impostor.broadcast(move)
        assertEquals(1, got.size)
        assertEquals(TransportChannelKind.LOCAL_LAN, composite.kindOf("bob"))
        composite.sendToPeer("bob", TableMessage.ResyncRequest("m", "hub", "Hub"))
        assertEquals(1, bobGot.size)
        assertTrue(impostorGot.isEmpty())

        // A link claiming a Seat's placeholder as its key is neither heard nor reached.
        val squatter = usb.createTransport("awaiting-seat-2")
        val squatterGot = mutableListOf<TableMessage>()
        squatter.setMessageListener { _, m -> squatterGot += m }
        squatter.broadcast(move)
        assertEquals(1, got.size)
        assertNull(composite.kindOf("awaiting-seat-2"))
        composite.sendToPeer("awaiting-seat-2", TableMessage.ResyncRequest("m", "hub", "Hub"))
        assertTrue(squatterGot.isEmpty())

        // Once his Seat moves on, Bob may be admitted on another connection again.
        composite.unpinRoute("bob")
        impostor.broadcast(move)
        assertEquals(2, got.size)
        assertEquals(TransportChannelKind.USB_DIRECT, composite.kindOf("bob"))
    }

    @Test
    fun clearingPinsInTheLobbyLetsAPlayerRejoinOnAnotherConnection() {
        val lan = InMemoryTransportHub(starHostPeerId = "hub")
        val relay = InMemoryTransportHub(starHostPeerId = "hub")
        val composite = CompositePeerTransport("hub")
        composite.addMember(TransportChannelKind.LOCAL_LAN, lan.createTransport("hub"))
        composite.addMember(TransportChannelKind.INTERNET_WEBRTC, relay.createTransport("hub"))
        val got = mutableListOf<String>()
        composite.setMessageListener { from, _ -> got += from }
        val bobLan = lan.createTransport("bob")
        val move = TableMessage.SeatMove("m", 1, 1, "ACT:1:X")
        bobLan.broadcast(move)
        composite.pinRoute("bob", TransportChannelKind.LOCAL_LAN)
        // Bob's Wi-Fi link drops after the Match; the table returns to its lobby.
        lan.simulateDisconnect("bob")
        composite.clearPins()
        // The old pinned route is forgotten, not left to steer startup back to Wi-Fi.
        assertNull(composite.kindOf("bob"))
        val bobRelay = relay.createTransport("bob")
        val bobRelayGot = mutableListOf<TableMessage>()
        bobRelay.setMessageListener { _, m -> bobRelayGot += m }
        bobRelay.broadcast(move)
        assertEquals(listOf("bob", "bob"), got)
        assertEquals(TransportChannelKind.INTERNET_WEBRTC, composite.kindOf("bob"))
        composite.sendToPeer("bob", TableMessage.ResyncRequest("m", "hub", "Hub"))
        assertEquals(1, bobRelayGot.size)
    }

    @Test
    fun mixedSeatHubBindsPeersToSeatsOnTheirOwnTransport() {
        val hub = MixedSeatHub(
            mapOf(
                0 to ConnectionKind.PASS_AND_PLAY,
                1 to ConnectionKind.SAME_WIFI,
                2 to ConnectionKind.RELAY_ROOM_CODE,
                3 to ConnectionKind.MESSENGER_TURN_CODES,
                4 to ConnectionKind.PASS_AND_PLAY
            ),
            PlayTempo.TURN_BASED
        )
        assertEquals(setOf(TransportChannelKind.LOCAL_LAN, TransportChannelKind.INTERNET_WEBRTC), hub.requiredTransports())
        assertEquals(setOf(1, 2), hub.awaitingSeats())
        assertEquals(setOf(0, 4), hub.localSeats())
        assertEquals(setOf(3), hub.turnCodeSeats())
        assertNull("A Nearby device can't take a Wi-Fi Seat", hub.bindLivePeer("nina", TransportChannelKind.OFFLINE_NEARBY))
        assertEquals(2, hub.bindLivePeer("dan", TransportChannelKind.INTERNET_WEBRTC))
        assertEquals(1, hub.bindLivePeer("bob", TransportChannelKind.LOCAL_LAN))
        assertEquals("Rejoining keeps the same Seat", 1, hub.bindLivePeer("bob", TransportChannelKind.LOCAL_LAN))
        assertTrue(hub.bindTurnCodeSigner(3, "carol"))
        assertFalse("Another key can't answer for Carol", hub.bindTurnCodeSigner(3, "mallory"))
        assertTrue(MixedSeatHub.isMixed(hub.connections()))
        assertFalse(MixedSeatHub.isMixed(mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.PASS_AND_PLAY)))
        assertEquals(PlayMode.PASS_AND_PLAY, MixedSeatHub.controllerPlayMode(hub.connections()))
    }

    @Test
    fun anUnfitClaimDoesNotTakeAnotherGuestsClaimedSeat() {
        val hub = MixedSeatHub(
            mapOf(
                0 to ConnectionKind.PASS_AND_PLAY,
                1 to ConnectionKind.SAME_WIFI,
                2 to ConnectionKind.SAME_WIFI
            ),
            PlayTempo.TURN_BASED
        )
        // Ann claimed the Local Seat 0, which a Wi-Fi device can't take; Ben claimed Seat 2.
        assertNull("A claim that doesn't fit binds nothing", hub.bindLivePeer("ann", TransportChannelKind.LOCAL_LAN, preferredSeat = 0, fallback = false))
        assertEquals(2, hub.bindLivePeer("ben", TransportChannelKind.LOCAL_LAN, preferredSeat = 2, fallback = false))
        // Ann then takes what's left on her connection.
        assertEquals(1, hub.bindLivePeer("ann", TransportChannelKind.LOCAL_LAN))
    }

    @Test
    fun aSeatThatSwitchesConnectionsWaitsForItsOwnPlayer() {
        val hub = MixedSeatHub(
            mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.SAME_WIFI),
            PlayTempo.TURN_BASED
        )
        assertEquals(1, hub.bindLivePeer("bob", TransportChannelKind.LOCAL_LAN))
        // Bob's Seat moves to the room-code relay; Mallory, also in the room, greets first.
        assertTrue(hub.requestSwitch(1, ConnectionKind.RELAY_ROOM_CODE, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        assertNull("another key doesn't take Bob's Seat", hub.bindLivePeer("mallory", TransportChannelKind.INTERNET_WEBRTC))
        assertNull("nor by claiming it", hub.bindLivePeer("mallory", TransportChannelKind.INTERNET_WEBRTC, preferredSeat = 1))
        assertEquals("Bob gets his Seat back on the new connection", 1, hub.bindLivePeer("bob", TransportChannelKind.INTERNET_WEBRTC))
        // Handing the Seat to someone else is the Hub's explicit choice.
        assertTrue(hub.rebindSeatOwner(1, "bob", "mallory"))
        assertEquals("mallory", hub.ownerOf(1))
    }

    @Test
    fun aPlayersSeatMovedToTheBrowserHostIsHandedOnOnlyByTheHub() {
        val hub = MixedSeatHub(
            mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.SAME_WIFI, 2 to ConnectionKind.SAME_WIFI),
            PlayTempo.TURN_BASED
        )
        assertEquals(1, hub.bindLivePeer("bob", TransportChannelKind.LOCAL_LAN))
        assertEquals(2, hub.bindLivePeer("cara", TransportChannelKind.LOCAL_LAN))
        assertNull("a connected Player's Seat can't be released", hub.releaseSeat(1))
        assertTrue(hub.requestSwitch(1, ConnectionKind.WIFI_BROWSER_HOST, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        // The Seat still has Bob, so the table PIN alone doesn't let a browser take it.
        assertEquals("bob", hub.ownerOf(1))
        assertNull("the Hub's own Seat is never released", hub.releaseSeat(MixedSeatHub.HUB_SEAT))
        assertEquals("bob", hub.releaseSeat(1))
        assertNull(hub.ownerOf(1))
        assertTrue("the Seat still waits for whoever joins it next", 1 in hub.awaitingSeats())
        assertNull("releasing twice changes nothing", hub.releaseSeat(1))
        assertEquals("cara keeps her Seat", "cara", hub.ownerOf(2))
    }

    @Test
    fun aBrowserPlayersSeatSwitchedAwayFromTheBrowserHostIsHandedOnOnlyByTheHub() {
        val hub = MixedSeatHub(
            mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.WIFI_BROWSER_HOST),
            PlayTempo.TURN_BASED
        )
        assertTrue(hub.markBrowserJoined(1))
        assertTrue(hub.requestSwitch(1, ConnectionKind.SAME_WIFI, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        assertTrue(hub.isHeldForItsPlayer(1))
        assertNull("the first device to join doesn't take the browser Player's Seat", hub.bindLivePeer("mallory", TransportChannelKind.LOCAL_LAN))
        assertTrue("the Hub can hand it on", 1 in hub.releasableSeats())
        assertEquals("", hub.releaseSeat(1))
        assertFalse(hub.isHeldForItsPlayer(1))
        assertEquals("once released, whoever joins next takes it", 1, hub.bindLivePeer("dan", TransportChannelKind.LOCAL_LAN))
    }

    @Test
    fun aKeptBrowserSeatSwitchedBackGoesToItsBrowserPlayerAgain() {
        val hub = MixedSeatHub(
            mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.WIFI_BROWSER_HOST),
            PlayTempo.TURN_BASED
        )
        assertTrue(hub.markBrowserJoined(1))
        assertTrue(hub.requestSwitch(1, ConnectionKind.SAME_WIFI, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        assertTrue(hub.isHeldForItsPlayer(1))
        assertTrue(hub.requestSwitch(1, ConnectionKind.WIFI_BROWSER_HOST, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        hub.returnToItsBrowserPlayer(1)
        assertFalse(hub.isHeldForItsPlayer(1))
        assertFalse("their browser holds it again, so it isn't waiting", 1 in hub.awaitingSeats())
    }

    @Test
    fun aBrowserSeatEmptiedByAStoppedBrowserHostIsStillKeptOnASwitch() {
        val hub = MixedSeatHub(
            mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.WIFI_BROWSER_HOST, 2 to ConnectionKind.WIFI_BROWSER_HOST),
            PlayTempo.TURN_BASED
        )
        assertTrue(hub.markBrowserJoined(1))
        assertTrue(hub.markBrowserSeatsWaiting())
        assertTrue("a browser can still rejoin it with the table PIN", 1 in hub.awaitingSeats())
        assertTrue(hub.requestSwitch(1, ConnectionKind.SAME_WIFI, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        assertTrue(hub.requestSwitch(2, ConnectionKind.SAME_WIFI, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        assertTrue(hub.isHeldForItsPlayer(1))
        assertFalse("a Seat no browser ever joined stays open", hub.isHeldForItsPlayer(2))
        assertEquals("the first device takes only the open Seat", 2, hub.bindLivePeer("mallory", TransportChannelKind.LOCAL_LAN))
    }

    @Test
    fun aBrowserPlayersSeatSwitchedToTurnCodesIsntTakenByTheFirstSigner() {
        val hub = MixedSeatHub(
            mapOf(0 to ConnectionKind.PASS_AND_PLAY, 1 to ConnectionKind.WIFI_BROWSER_HOST),
            PlayTempo.TURN_BASED
        )
        assertTrue(hub.markBrowserJoined(1))
        val turnCode = ConnectionKind.availableOn(com.cardgames.core.multiplayer.ClientPlatform.ANDROID, PlayTempo.TURN_BASED)
            .first { it.cadence == com.cardgames.core.multiplayer.ConnectionCadence.TURN_BY_TURN }
        assertTrue(hub.requestSwitch(1, turnCode, atSafePoint = true, nowMs = 0L) is ConnectionEvent.SwitchApplied)
        assertFalse(hub.bindTurnCodeSigner(1, "mallory"))
        assertEquals("", hub.releaseSeat(1))
        assertTrue(hub.bindTurnCodeSigner(1, "dan"))
    }

    @Test
    fun browserPlayersFromTheLobbyDontLeaveTheirSeatsWaiting() {
        val hub = MixedSeatHub(
            mapOf(
                0 to ConnectionKind.PASS_AND_PLAY,
                1 to ConnectionKind.WIFI_BROWSER_HOST,
                2 to ConnectionKind.WIFI_BROWSER_HOST,
                3 to ConnectionKind.SAME_WIFI
            ),
            PlayTempo.TURN_BASED
        )
        assertEquals(setOf(1, 2, 3), hub.awaitingSeats())
        // Seat 1 registered in the lobby; the match start marks it, as a reconnect would again.
        assertTrue(hub.markBrowserJoined(1))
        assertFalse("Marking twice is harmless", hub.markBrowserJoined(1))
        assertFalse("Only Browser Host Seats take browser Players", hub.markBrowserJoined(3))
        assertEquals(setOf(2, 3), hub.awaitingSeats())
        assertNull("A Wi-Fi device can't take a browser Seat", hub.bindLivePeer("eve", TransportChannelKind.LOCAL_WEB_HOST))
    }

    @Test
    fun aSeatConnectionThatFailedToStartCanBeRetriedAlone() {
        val lan = InMemoryTransportHub()
        val relay = InMemoryTransportHub()
        val factory = FakeHubFactory(mapOf(TransportChannelKind.LOCAL_LAN to lan, TransportChannelKind.INTERNET_WEBRTC to relay))
        factory.failuresLeft[TransportChannelKind.LOCAL_LAN] = 1
        val host = newViewModel("Alice", factory)
        val bob = newViewModel("Bob")
        try {
            val preset = host.registry.getPreset("whist")!!
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, "", "Bob"), Seat(2, "", "Dan"), Seat(3, "", "Cy", isAi = true))
            val kinds = mapOf(1 to ConnectionKind.SAME_WIFI, 2 to ConnectionKind.RELAY_ROOM_CODE)
            assertNull(host.startMatchWithSeatConnections(preset, preset.defaultRuleset, seats, kinds))
            assertEquals("Only the relay started", listOf(TransportChannelKind.INTERNET_WEBRTC), factory.started)
            assertEquals(setOf(1), host.uiState.value.seatConnections!!.failedSeats)

            // The permission is granted now: retrying starts Wi-Fi only, and the relay keeps running.
            host.retryFailedSeatConnections()
            assertEquals(listOf(TransportChannelKind.INTERNET_WEBRTC, TransportChannelKind.LOCAL_LAN), factory.started)
            assertTrue(host.uiState.value.seatConnections!!.failedSeats.isEmpty())
            joinAsGuest(bob, lan, TransportChannelKind.LOCAL_LAN, host.id(), host.sessionCoordinator.roomState.value.roomCode)
            assertEquals(bob.id(), host.table().seats[1].peerId)
        } finally {
            dirs.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun aPlayerBackOnTheirConnectionFindsTheSeatAsTheyLeftIt() {
        val relay = InMemoryTransportHub()
        val host = newViewModel("Alice", FakeHubFactory(mapOf(TransportChannelKind.INTERNET_WEBRTC to relay)))
        val bob = newViewModel("Bob")
        try {
            val preset = host.registry.getPreset("gin-rummy")!!
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, "", "Bob"))
            assertNull(host.startMatchWithSeatConnections(preset, preset.defaultRuleset, seats, mapOf(1 to ConnectionKind.RELAY_ROOM_CODE)))
            val roomCode = host.sessionCoordinator.roomState.value.roomCode
            fun comeBack() {
                relay.simulateDisconnect(bob.id())
                relay.simulateReconnect(bob.id())
                bob.sessionCoordinator.sendPeerHelloNow()
                bob.requestMidGameResync()
            }
            joinAsGuest(bob, relay, TransportChannelKind.INTERNET_WEBRTC, host.id(), roomCode)
            assertEquals("Bob joined and took Seat 2.", host.uiState.value.pendingInviteNotice)
            host.clearInviteNotice()

            bob.toggleAfkBotTakeover()
            assertEquals(setOf(1), host.table().botHeldSeats)
            comeBack()
            assertEquals("An AI still plays for Bob", setOf(1), host.table().botHeldSeats)
            assertNull("A lost connection is no new Player", host.uiState.value.pendingInviteNotice)

            bob.toggleAfkBotTakeover()
            assertTrue(host.table().botHeldSeats.isEmpty())
            comeBack()
            assertTrue(host.table().botHeldSeats.isEmpty())

            host.table().setSeatBotTakeover(1, true)
            val drawn = host.uiState.value.tableTick
            bob.sessionCoordinator.sendPeerHelloNow()
            assertTrue(host.table().botHeldSeats.isEmpty())
            assertTrue("The host's screen shows it", host.uiState.value.tableTick > drawn)
        } finally {
            listOf(host, bob).forEach { it.leaveP2pRoom() }
        }
    }

    @Test
    fun hubPlaysOneMatchOverWifiRelayAndTurnCodesAtOnce() {
        val lan = InMemoryTransportHub()
        val relay = InMemoryTransportHub()
        val factory = FakeHubFactory(mapOf(TransportChannelKind.LOCAL_LAN to lan, TransportChannelKind.INTERNET_WEBRTC to relay))
        val host = newViewModel("Alice", factory)
        val bob = newViewModel("Bob")
        val dan = newViewModel("Dan")
        val carol = newViewModel("Carol")
        try {
            val preset = host.registry.getPreset("whist")!!
            val seats = listOf(
                Seat(0, host.id(), "Alice"),
                Seat(1, "", "Bob"),
                Seat(2, "", "Dan"),
                Seat(3, "", "Carol")
            )
            val kinds = mapOf(1 to ConnectionKind.SAME_WIFI, 2 to ConnectionKind.RELAY_ROOM_CODE, 3 to ConnectionKind.MESSENGER_TURN_CODES)
            val timedRules = preset.defaultRuleset.copy(
                turnTimer = preset.defaultRuleset.turnTimer.copy(enabled = true, secondsPerTurn = 30)
            )
            assertNull(host.startMatchWithSeatConnections(preset, timedRules, seats, kinds))
            assertEquals(listOf(TransportChannelKind.LOCAL_LAN, TransportChannelKind.INTERNET_WEBRTC), factory.started)
            val view = host.uiState.value.seatConnections!!
            assertEquals(ConnectionKind.SAME_WIFI, view.connections[1])
            assertEquals("Room code RLY234", view.joinInfo[2])
            assertTrue("Unjoined live Seats are held for their Player, not played by an AI", host.table().botHeldSeats.isEmpty())
            assertEquals(setOf(1, 2), view.waitingSeats)
            assertTrue(view.statuses[1]!!.startsWith("Not joined yet"))

            val roomCode = host.sessionCoordinator.roomState.value.roomCode
            joinAsGuest(bob, lan, TransportChannelKind.LOCAL_LAN, host.id(), roomCode)
            joinAsGuest(dan, relay, TransportChannelKind.INTERNET_WEBRTC, host.id(), roomCode)
            assertEquals(bob.id(), host.table().seats[1].peerId)
            assertEquals(dan.id(), host.table().seats[2].peerId)
            assertTrue(host.table().botHeldSeats.isEmpty())
            assertTrue(host.uiState.value.seatConnections!!.waitingSeats.isEmpty())
            assertEquals("Bob sees his own Seat", 1, bob.localSeatIndexFor(bob.table()))
            assertEquals(2, dan.localSeatIndexFor(dan.table()))

            var turnCodeRounds = 0
            var stuck = false
            repeat(48) {
                val c = host.table()
                if (c.isDealComplete() || stuck) return@repeat
                val before = c.currentActionHistory().size
                when (c.snapshot().activeSeatIndex) {
                    0 -> assertTrue(host.triggerTurnTimeoutAutoPlay())
                    1 -> {
                        assertTrue(
                            "A connected live Seat runs the Turn Timer",
                            com.cardgames.app.isTurnTimerEligible(c.snapshot(), host.uiState.value.seatConnections)
                        )
                        assertTrue(guestMove(bob))
                    }
                    2 -> assertTrue(guestMove(dan))
                    3 -> {
                        assertFalse(
                            "The Hub never times Carol's turn-code turn",
                            com.cardgames.app.isTurnTimerEligible(c.snapshot(), host.uiState.value.seatConnections)
                        )
                        assertTrue("The Hub offers Carol's turn", host.uiState.value.pendingTurnSyncPrompt)
                        val code = host.exportCurrentTurnCode()!!
                        assertNotNull(carol.importTurnCode(code))
                        // Carol sees only her own hand and makes one move; a turn with a follow-up
                        // choice comes back to her in the Hub's next code.
                        assertTrue(carol.table().isSeatViewMirror)
                        assertEquals(c.snapshot(defaultViewerSeat = 3, forceViewerSeat = true).handCards, carol.table().snapshot().handCards)
                        if (!guestMove(carol)) {
                            // A blocked hand (empty stock, nothing playable) has no move to send.
                            stuck = true
                            return@repeat
                        }
                        val reply = carol.exportCurrentTurnCode()!!
                        val imported = host.importTurnCode(reply)
                        assertNotNull("Hub accepts Carol's reply: ${host.uiState.value.pendingInviteNotice}", imported)
                        turnCodeRounds++
                    }
                }
                if (c.currentActionHistory().size == before) stuck = true
                // Guests follow the Hub's Seat Views: same position, and only their own hand.
                assertEquals("Bob stays in step", c.currentActionHistory().size, bob.table().currentActionHistory().size)
                assertEquals("Dan stays in step", c.currentActionHistory().size, dan.table().currentActionHistory().size)
                assertEquals(c.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).handCards, bob.table().snapshot().handCards)
                assertEquals(c.snapshot(defaultViewerSeat = 2, forceViewerSeat = true).handCards, dan.table().snapshot().handCards)
            }
            assertFalse("Every turn moved the game on", stuck)
            assertTrue("Carol played by turn code", turnCodeRounds >= 3)
            assertEquals(carol.id(), host.table().seats[3].peerId)
            assertFalse("Turn-code Seats never run the Turn Timer", host.uiState.value.seatConnections!!.turnCodeSeats.isEmpty())
        } finally {
            dirs.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun connectionSwitchWaitsForTheSeatsSafePoint() {
        val lan = InMemoryTransportHub()
        val factory = FakeHubFactory(mapOf(TransportChannelKind.LOCAL_LAN to lan))
        val host = newViewModel("Alice", factory)
        val bob = newViewModel("Bob")
        try {
            val preset = host.registry.getPreset("whist")!!
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, "", "Bob"), Seat(2, "", "Cy"), Seat(3, "", "Di"))
            val kinds = mapOf(1 to ConnectionKind.SAME_WIFI, 2 to ConnectionKind.PASS_AND_PLAY, 3 to ConnectionKind.PASS_AND_PLAY)
            assertNull(host.startMatchWithSeatConnections(preset, preset.defaultRuleset, seats, kinds))
            joinAsGuest(bob, lan, TransportChannelKind.LOCAL_LAN, host.id(), host.sessionCoordinator.roomState.value.roomCode)
            assertEquals(bob.id(), host.table().seats[1].peerId)

            // Play until it's Bob's turn, then ask to bring him onto this screen: that waits for his move.
            var guard = 0
            while (host.table().snapshot().activeSeatIndex != 1 && guard++ < 10) {
                if (host.table().snapshot().awaitingPrivacyHandoffForSeat != null) host.confirmPassAndPlayHandoff()
                assertTrue("seat ${host.table().snapshot().activeSeatIndex}", host.triggerTurnTimeoutAutoPlay())
            }
            assertEquals(1, host.table().snapshot().activeSeatIndex)
            assertNull(host.requestSeatConnectionSwitch(1, ConnectionKind.PASS_AND_PLAY))
            assertEquals("Queued, not applied mid-turn", ConnectionKind.SAME_WIFI, host.uiState.value.seatConnections!!.connections[1])
            assertEquals(ConnectionKind.PASS_AND_PLAY, host.uiState.value.seatConnections!!.pending[1])

            var bobGuard = 0
            while (host.table().snapshot().activeSeatIndex == 1 && bobGuard++ < 6) {
                assertTrue(guestMove(bob))
            }
            val after = host.uiState.value.seatConnections!!
            assertEquals("Applied once Bob's turn ended", ConnectionKind.PASS_AND_PLAY, after.connections[1])
            assertTrue(1 in after.localSeats)
            assertEquals("local-human-1", host.table().seats[1].peerId)
            assertNotEquals("Bob's old device no longer owns the Seat", bob.id(), bob.table().seats[1].peerId)

            // A Seat that isn't on turn switches at once; to a live kind it waits for its Player,
            // and the Hub may let an AI hold it meanwhile.
            val notOnTurn = listOf(1, 2, 3).first { it != host.table().snapshot().activeSeatIndex }
            assertNull(host.requestSeatConnectionSwitch(notOnTurn, ConnectionKind.SAME_WIFI))
            assertEquals(ConnectionKind.SAME_WIFI, host.uiState.value.seatConnections!!.connections[notOnTurn])
            assertTrue(notOnTurn in host.uiState.value.seatConnections!!.waitingSeats)
            assertFalse(notOnTurn in host.table().botHeldSeats)
            host.letAiHoldSeat(notOnTurn, true)
            assertTrue(notOnTurn in host.table().botHeldSeats)

            assertNotNull("Seat 1 can't leave this device", host.requestSeatConnectionSwitch(0, ConnectionKind.SAME_WIFI))
        } finally {
            dirs.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun theTablePinAloneDoesntHandABrowserGuestAPlayersSwitchedSeat() {
        val lan = InMemoryTransportHub()
        val factory = FakeHubFactory(mapOf(TransportChannelKind.LOCAL_LAN to lan))
        val host = newViewModel("Alice", factory)
        val bob = newViewModel("Bob")
        try {
            val preset = host.registry.getPreset("whist")!!
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, "", "Bob"), Seat(2, "", "Cy"), Seat(3, "", "Di"))
            val kinds = mapOf(1 to ConnectionKind.SAME_WIFI, 2 to ConnectionKind.PASS_AND_PLAY, 3 to ConnectionKind.PASS_AND_PLAY)
            assertNull(host.startMatchWithSeatConnections(preset, preset.defaultRuleset, seats, kinds))
            joinAsGuest(bob, lan, TransportChannelKind.LOCAL_LAN, host.id(), host.sessionCoordinator.roomState.value.roomCode)
            assertEquals(bob.id(), host.table().seats[1].peerId)
            // Play on until Bob isn't on turn, so his Seat can move to the Browser Host at once.
            var guard = 0
            while (host.table().snapshot().activeSeatIndex == 1 && guard++ < 6) assertTrue(guestMove(bob))
            // A rule change approved mid-deal waits for the next deal; the switch's rebuild keeps it waiting.
            val live = host.table().ruleset
            host.table().applyUpdatedRulesetForNextDeal(live.copy(houseRules = live.houseRules + ("test-pending-rule" to "on")))
            val pending = host.table().pendingRuleset
            assertNotNull(pending)
            assertNull(host.requestSeatConnectionSwitch(1, ConnectionKind.WIFI_BROWSER_HOST))
            assertEquals(ConnectionKind.WIFI_BROWSER_HOST, host.uiState.value.seatConnections!!.connections[1])
            assertEquals(pending, host.table().pendingRuleset)
            assertEquals("the deal in progress keeps its rules", live, host.table().ruleset)
            assertEquals(setOf(1), host.uiState.value.seatConnections!!.ownedWaitingSeats)

            // Someone who knows the table PIN joins from a browser: Bob's Seat, and his hand, stay his.
            val bridge = host.browserHostBridgeForTest()
            val refused = bridge.joinBrowserPlayer("Mallory", null)
            assertFalse("no Seat for a PIN-only guest", refused.ok)
            assertNull(refused.token)
            assertFalse(1 in host.uiState.value.webHostPlayers)

            // The Hub lets someone else take it: now the next browser guest gets Seat 1 and its view.
            host.releaseMixedSeat(1)
            assertTrue(host.uiState.value.seatConnections!!.ownedWaitingSeats.isEmpty())
            assertTrue("Bob's key holds no Seat on the table either", host.table().seats.none { it.peerId == bob.id() })
            val joined = bridge.joinBrowserPlayer("Mallory", null)
            assertTrue(joined.ok)
            assertEquals(1, joined.seatIndex)
            val (seat, table) = bridge.seatAndTableForToken(joined.token!!)!!
            assertEquals(1, seat.first)
            assertNotNull(table)

            // The Seat moves on: Mallory's token grants nothing now, and the PIN-less token gets no
            // fresh Seat. But it is parked, not revoked, so her page keeps it for the Seat's return.
            while (host.table().snapshot().activeSeatIndex == 1 && guard++ < 12) assertTrue(host.triggerTurnTimeoutAutoPlay())
            assertNull(host.requestSeatConnectionSwitch(1, ConnectionKind.SAME_WIFI))
            assertNull(bridge.resolveSeatForToken(joined.token!!))
            assertNull("a parked token sees no hand", bridge.seatAndTableForToken(joined.token!!))
            assertTrue(bridge.isParkedToken(joined.token!!))
            assertEquals(null to true, bridge.seatTableOrParked(joined.token!!))
            val stale = bridge.joinBrowserPlayer("Mallory", joined.token, pinVerified = false)
            assertFalse(stale.ok)
            assertNull(stale.token)
            // Switched back to the Browser Host, the Seat is Mallory's again through the same token.
            // Her page polls /api/state throughout: every answer has her Seat or says the token is
            // parked, never neither (which would make the page drop the token).
            while (host.table().snapshot().activeSeatIndex == 1 && guard++ < 18) assertTrue(host.triggerTurnTimeoutAutoPlay())
            val server = com.cardgames.app.network.LocalWebHostServer(indexHtmlProvider = { ByteArray(0) }, bridge = bridge)
            val started = java.util.concurrent.CountDownLatch(1)
            val port = java.util.concurrent.atomic.AtomicInteger(-1)
            server.start(preferredPort = 0, bindAddress = java.net.InetAddress.getByName("127.0.0.1"),
                onStarted = { p, _ -> port.set(p); started.countDown() }, onError = { started.countDown() })
            try {
                assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS))
                assertTrue(port.get() > 0)
                fun pollState(): org.json.JSONObject {
                    val conn = java.net.URL("http://127.0.0.1:${port.get()}/api/state?token=${joined.token}")
                        .openConnection() as java.net.HttpURLConnection
                    conn.connectTimeout = 3000
                    conn.readTimeout = 3000
                    return org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                }
                val whileParked = pollState()
                assertTrue(whileParked.isNull("seatIndex"))
                assertTrue(whileParked.getBoolean("parked"))
                assertFalse("a parked token sees no hand", whileParked.optJSONObject("match")?.has("handCards") == true &&
                    whileParked.getJSONObject("match").getJSONArray("handCards").length() > 0)
                val stop = java.util.concurrent.atomic.AtomicBoolean(false)
                val neither = java.util.concurrent.atomic.AtomicInteger(0)
                val polls = java.util.concurrent.atomic.AtomicInteger(0)
                val pollError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
                val poller = Thread {
                    try {
                        while (!stop.get()) {
                            val st = pollState()
                            polls.incrementAndGet()
                            if (st.isNull("seatIndex") && !st.getBoolean("parked")) neither.incrementAndGet()
                        }
                    } catch (t: Throwable) {
                        pollError.set(t)
                    }
                }.apply { start() }
                fun awaitPolls(target: Int) {
                    val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
                    while (polls.get() < target && pollError.get() == null && System.nanoTime() < deadline) Thread.sleep(5)
                    pollError.get()?.let { throw AssertionError("polling /api/state failed", it) }
                    assertTrue("the page kept polling", polls.get() >= target)
                }
                try {
                    awaitPolls(3)
                    assertNull(host.requestSeatConnectionSwitch(1, ConnectionKind.WIFI_BROWSER_HOST))
                    awaitPolls(polls.get() + 3)
                } finally {
                    stop.set(true)
                    poller.join(5000)
                }
                pollError.get()?.let { throw AssertionError("polling /api/state failed", it) }
                assertEquals("no poll answered with neither a Seat nor parked", 0, neither.get())
                val back = pollState()
                assertEquals(1, back.getInt("seatIndex"))
                assertFalse(back.getBoolean("parked"))
            } finally {
                server.stop()
            }
            assertEquals(1, bridge.resolveSeatForToken(joined.token!!)?.first)
            assertFalse(bridge.isParkedToken(joined.token!!))

            // Parked again, then the Browser Host stops and the token is gone. Back on the Browser
            // Host nothing proves who its Player is, so the PIN alone doesn't open it: the Seat stays
            // kept until the Hub hands it on.
            while (host.table().snapshot().activeSeatIndex == 1 && guard++ < 24) assertTrue(host.triggerTurnTimeoutAutoPlay())
            assertNull(host.requestSeatConnectionSwitch(1, ConnectionKind.SAME_WIFI))
            assertTrue(bridge.isParkedToken(joined.token!!))
            host.stopLocalWebHost()
            while (host.table().snapshot().activeSeatIndex == 1 && guard++ < 30) assertTrue(host.triggerTurnTimeoutAutoPlay())
            assertNull(host.requestSeatConnectionSwitch(1, ConnectionKind.WIFI_BROWSER_HOST))
            assertEquals(setOf(1), host.uiState.value.seatConnections!!.ownedWaitingSeats)
            assertFalse(host.browserHostBridgeForTest().joinBrowserPlayer("Eve", null).ok)
            host.releaseMixedSeat(1)
            assertTrue(host.uiState.value.seatConnections!!.ownedWaitingSeats.isEmpty())
            val rejoined = host.browserHostBridgeForTest().joinBrowserPlayer("Mallory", null)
            assertTrue(rejoined.ok)
            assertEquals(1, rejoined.seatIndex)

            // A per-player table isn't saved for Resume: a saved match would lose its connections.
            host.autoSaveActiveMatchIfNeeded()
            assertTrue(host.uiState.value.pausedMatches.none { it.matchId == host.table().matchId })
        } finally {
            dirs.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun mixedTablesStillNeedAHumanAndRealTimeGamesRefuseTurnCodes() {
        val host = newViewModel("Alice")
        try {
            val preset = host.registry.allPresets().first { it.playTempo == PlayTempo.REAL_TIME_REFLEX }
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, "", "Bob"))
            assertNotNull(host.validateSeatConnections(preset, seats, mapOf(1 to ConnectionKind.MESSENGER_TURN_CODES)))
            assertFalse(ConnectionKind.MESSENGER_TURN_CODES in host.seatConnectionChoices(preset))
            val aiHub = listOf(Seat(0, "ai-0", "Bot", isAi = true), Seat(1, "", "Bob"))
            assertNotNull(host.validateSeatConnections(preset, aiHub, mapOf(1 to ConnectionKind.SAME_WIFI)))
        } finally {
            dirs.forEach { it.deleteRecursively() }
        }
    }
}
