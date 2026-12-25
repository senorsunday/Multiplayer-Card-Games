package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.*
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.InMemoryTransportHub
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Getting back to a room that is still open, and what its lobby lets the Host start. */
class OpenRoomNavigationTest {
    private fun withViewModel(check: (AppViewModel) -> Unit) {
        val dir = Files.createTempDirectory("mcg_open_room_test").toFile()
        try {
            check(AppViewModel(repository = LocalPersistenceRepository(dir)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun anOpenRoomLeavesOnlyModesThatSeatItsPlayers() {
        val offered = listOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.WEBRTC_P2P, PlayMode.LAN_TCP_P2P, PlayMode.LOCAL_WEB_HOST)
        assertEquals("No room: every mode", offered, lobbyPlayModes(MultiplayerRoomState(), offered))
        val hosting = MultiplayerRoomState(isActive = true, isHost = true, transportKind = TransportChannelKind.LOCAL_LAN)
        assertEquals(
            "A Host keeps the room's mode and can add browser guests",
            listOf(PlayMode.LAN_TCP_P2P, PlayMode.LOCAL_WEB_HOST),
            lobbyPlayModes(hosting, offered)
        )
        assertEquals(listOf(PlayMode.LAN_TCP_P2P), lobbyPlayModes(hosting.copy(isHost = false), offered))
        assertEquals(
            "The room's mode stays even when the game doesn't list it",
            listOf(PlayMode.BLUETOOTH_P2P),
            lobbyPlayModes(hosting.copy(transportKind = TransportChannelKind.BLUETOOTH), listOf(PlayMode.SOLO_AI))
        )
    }

    @Test
    fun hostReturnsToTheirRoomWithTheGameAndRulesTheyChose() = withViewModel { vm ->
        val hearts = vm.registry.getPreset("hearts")!!
        val rules = hearts.defaultRuleset.copy(startingPlayChips = 777L)
        vm.returnToRoom()
        assertEquals("Without a room there is nowhere to return to", AppScreen.Home, vm.uiState.value.screen)

        vm.openLobby(hearts, rules)
        assertTrue(vm.hostP2pRoom(hearts, rules, PlayMode.WEBRTC_P2P, expectedSeats = 4))
        val code = vm.uiState.value.roomState.roomCode
        vm.sessionCoordinator.broadcastRulesPreview(hearts.id, rules, 4)
        vm.navigateHome()
        assertTrue("Going home keeps the room open", vm.uiState.value.roomState.isActive)

        vm.returnToRoom()
        val lobby = vm.uiState.value.screen as AppScreen.Lobby
        assertEquals(hearts.id, lobby.preset.id)
        assertEquals(777L, lobby.ruleset.startingPlayChips)
        assertEquals(PlayMode.WEBRTC_P2P, lobby.initialPlayMode)
        assertEquals(4, lobby.initialSeatCount)
        assertEquals(code, vm.uiState.value.roomState.roomCode)
    }

    @Test
    fun aGuestWhoLeavesATableCanGoStraightBack() = withViewModel { host ->
        withViewModel { guest ->
            val hostId = host.uiState.value.profile.publicKeyHex
            val guestId = guest.uiState.value.profile.publicKeyHex
            val hub = InMemoryTransportHub()
            guest.sessionCoordinator.attachTransport(hub.createTransport(guestId), TransportChannelKind.INTERNET_WEBRTC)
            host.sessionCoordinator.attachTransport(hub.createTransport(hostId), TransportChannelKind.INTERNET_WEBRTC)
            val spades = host.registry.getPreset("spades")!!
            val code = host.sessionCoordinator.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4)
            guest.sessionCoordinator.joinRoom(code, hostPeerId = hostId)
            val seats = listOf(Seat(0, hostId, "Alice"), Seat(1, guestId, "Bob")) +
                (2..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
            host.startMatch(spades, spades.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            assertTrue((guest.uiState.value.screen as AppScreen.ActiveTable).controller.isSeatViewMirror)

            guest.pauseAndExitTable()
            assertEquals(AppScreen.Home, guest.uiState.value.screen)
            assertFalse(guest.uiState.value.roomState.isActive)
            assertEquals(LeftTable(code, "spades", asSpectator = false), guest.uiState.value.leftTable)

            assertTrue(guest.rejoinLeftTable())
            assertEquals(code, guest.uiState.value.roomState.roomCode)
            assertTrue(guest.uiState.value.roomState.isActive)
            guest.leaveP2pRoom()
            assertNull("Leaving the lobby on purpose offers nothing", guest.uiState.value.leftTable)
        }
    }

    @Test
    fun leavingTheRoomClearsTheWayBack() = withViewModel { vm ->
        val spades = vm.registry.getPreset("spades")!!
        assertTrue(vm.hostP2pRoom(spades, spades.defaultRuleset, PlayMode.WEBRTC_P2P, expectedSeats = 4))
        vm.leaveP2pRoom()
        assertNull(vm.uiState.value.leftTable)
        assertFalse("Nothing to rejoin", vm.rejoinLeftTable())
        vm.returnToRoom()
        assertEquals(AppScreen.Home, vm.uiState.value.screen)
    }
}
