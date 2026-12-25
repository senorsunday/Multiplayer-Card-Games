package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.InMemoryTransportHub
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Leaving a table other people are at asks first, and a game that something else replaces is saved. */
class LeaveAndKeepTableTest {
    private fun withViewModel(check: (AppViewModel, LocalPersistenceRepository) -> Unit) {
        val dir = Files.createTempDirectory("mcg_leave_table_test").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            check(AppViewModel(repository = repo), repo)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun AppViewModel.table(): TableMatchController = (uiState.value.screen as AppScreen.ActiveTable).controller
    private fun AppViewModel.id(): String = uiState.value.profile.publicKeyHex

    private fun soloSeats(vm: AppViewModel) =
        listOf(Seat(0, vm.id(), "You")) + (1..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }

    /** A Host and a guest at one Spades table. */
    private fun atOneTable(check: (host: AppViewModel, guest: AppViewModel) -> Unit) = withViewModel { host, _ ->
        withViewModel { guest, _ ->
            val hub = InMemoryTransportHub()
            guest.sessionCoordinator.attachTransport(hub.createTransport(guest.id()), TransportChannelKind.INTERNET_WEBRTC)
            host.sessionCoordinator.attachTransport(hub.createTransport(host.id()), TransportChannelKind.INTERNET_WEBRTC)
            val spades = host.registry.getPreset("spades")!!
            val code = host.sessionCoordinator.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4)
            guest.sessionCoordinator.joinRoom(code, hostPeerId = host.id())
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, guest.id(), "Bob")) +
                (2..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
            host.startMatch(spades, spades.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            check(host, guest)
        }
    }

    @Test
    fun leavingASoloTableNeedsNoQuestion() = withViewModel { vm, _ ->
        val spades = vm.registry.getPreset("spades")!!
        vm.startMatch(spades, spades.defaultRuleset, PlayMode.SOLO_AI, soloSeats(vm))
        val matchId = vm.table().matchId
        vm.requestLeaveTable()
        assertNull(vm.uiState.value.leavePrompt)
        assertEquals(AppScreen.Home, vm.uiState.value.screen)
        assertTrue(vm.uiState.value.pausedMatches.any { it.matchId == matchId })
    }

    @Test
    fun aHostIsToldHowManyPeopleLeavingDrops() = atOneTable { host, _ ->
        val matchId = host.table().matchId
        host.requestLeaveTable()
        assertEquals(LeavePrompt(matchId, LeavingMeans.CLOSES_AND_SAVES, otherPlayers = 1), host.uiState.value.leavePrompt)
        assertTrue("Still at the table", host.uiState.value.screen is AppScreen.ActiveTable)

        host.dismissLeavePrompt()
        assertNull(host.uiState.value.leavePrompt)
        assertTrue(host.sessionCoordinator.roomState.value.isActive)

        host.requestLeaveTable()
        host.confirmLeaveTable()
        assertEquals(AppScreen.Home, host.uiState.value.screen)
        assertTrue(host.uiState.value.pausedMatches.any { it.matchId == matchId })
    }

    @Test
    fun aGuestIsAskedAndTheGameGoesOnWithoutThem() = atOneTable { host, guest ->
        guest.requestLeaveTable()
        assertEquals(LeavingMeans.OTHERS_PLAY_ON, guest.uiState.value.leavePrompt?.means)
        guest.confirmLeaveTable()
        assertEquals(AppScreen.Home, guest.uiState.value.screen)
        assertTrue(host.uiState.value.screen is AppScreen.ActiveTable)
    }

    @Test
    fun playingAnotherGameKeepsTheCurrentOne() = withViewModel { vm, _ ->
        val spades = vm.registry.getPreset("spades")!!
        val hearts = vm.registry.getPreset("hearts")!!
        vm.startMatch(spades, spades.defaultRuleset, PlayMode.SOLO_AI, soloSeats(vm))
        val matchId = vm.table().matchId
        vm.switchGameKeepingRoom(hearts)
        assertEquals(hearts.id, (vm.uiState.value.screen as AppScreen.Lobby).preset.id)
        assertTrue(vm.uiState.value.pausedMatches.any { it.matchId == matchId })
    }

    @Test
    fun aFinishedMatchIsNotKeptToGoOnWith() = withViewModel { vm, repo ->
        val truco = vm.registry.getPreset("truco")!!
        val seats = listOf(Seat(0, vm.id(), "You"), Seat(1, "ai-1", "Bot 1", isAi = true))
        fun finished(leave: () -> Unit) {
            vm.startMatch(truco, truco.defaultRuleset, PlayMode.SOLO_AI, seats)
            val table = vm.table()
            vm.autoSaveActiveMatchIfNeeded()
            assertTrue("Saved while it is played", repo.loadPausedMatches().any { it.matchId == table.matchId })
            // The bot holds this Player's Seat too, so the Match plays itself to the end.
            table.setSeatBotTakeover(0, true)
            var moves = 0
            while (!table.snapshot().isMatchOver && moves++ < 20_000) {
                if (table.isDealComplete()) table.triggerAction(0, "NEXT_DEAL") else assertTrue(table.stepAiTurnIfNeeded())
            }
            assertTrue(table.snapshot().isMatchOver)
            leave()
            assertTrue(repo.loadPausedMatches().none { it.matchId == table.matchId })
            assertTrue(vm.uiState.value.pausedMatches.none { it.matchId == table.matchId })
        }
        finished { vm.requestLeaveTable() }
        assertEquals(AppScreen.Home, vm.uiState.value.screen)
        finished { vm.switchGameKeepingRoom(vm.registry.getPreset("hearts")!!) }
        finished { vm.autoSaveActiveMatchIfNeeded() }
    }

    @Test
    fun aSoloGameIsKeptWhenAHostsTableTakesItsPlace() = withViewModel { host, _ ->
        withViewModel { guest, _ ->
            val spades = host.registry.getPreset("spades")!!
            guest.startMatch(spades, spades.defaultRuleset, PlayMode.SOLO_AI, soloSeats(guest))
            val solo = guest.table().matchId

            val hub = InMemoryTransportHub()
            guest.sessionCoordinator.attachTransport(hub.createTransport(guest.id()), TransportChannelKind.INTERNET_WEBRTC)
            host.sessionCoordinator.attachTransport(hub.createTransport(host.id()), TransportChannelKind.INTERNET_WEBRTC)
            val code = host.sessionCoordinator.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4)
            guest.sessionCoordinator.joinRoom(code, hostPeerId = host.id())
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, guest.id(), "Bob")) +
                (2..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
            host.startMatch(spades, spades.defaultRuleset, PlayMode.WEBRTC_P2P, seats)

            assertTrue("The Host's table is on screen", guest.table().isSeatViewMirror)
            assertTrue("The solo game can be resumed", guest.uiState.value.pausedMatches.any { it.matchId == solo })
        }
    }

    @Test
    fun aFullArchiveKeepsEverySavedGameAndSaysTheNewOneWasNotSaved() = withViewModel { vm, repo ->
        val spades = vm.registry.getPreset("spades")!!
        repeat(LocalPersistenceRepository.MAX_PAUSED_MATCHES_STORED) { i ->
            val saved = TableMatchController("saved-$i", spades, spades.defaultRuleset, PlayMode.SOLO_AI, soloSeats(vm))
            repo.savePausedMatch(saved.exportPausedSnapshot(nowMs = 1000L + i))
        }
        vm.startMatch(spades, spades.defaultRuleset, PlayMode.SOLO_AI, soloSeats(vm))
        vm.switchGameKeepingRoom(vm.registry.getPreset("hearts")!!)
        assertNotNull(vm.uiState.value.storageNotice)
        assertEquals(
            (0 until LocalPersistenceRepository.MAX_PAUSED_MATCHES_STORED).map { "saved-$it" }.toSet(),
            repo.loadPausedMatches().map { it.matchId }.toSet()
        )
    }
}
