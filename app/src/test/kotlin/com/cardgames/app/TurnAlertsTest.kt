package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.data.UiPreferences
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.InMemoryTransportHub
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Which tables alert a Player, whose turn it is there, and who keeps the AI Players going in the background. */
class TurnAlertsTest {
    private fun withViewModel(check: (AppViewModel) -> Unit) {
        val dir = Files.createTempDirectory("mcg_turn_alerts_test").toFile()
        try {
            check(AppViewModel(repository = LocalPersistenceRepository(dir)))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun AppViewModel.table(): TableMatchController = (uiState.value.screen as AppScreen.ActiveTable).controller
    private fun AppViewModel.id(): String = uiState.value.profile.publicKeyHex

    private fun AppViewModel.move(): Boolean {
        val snap = table().snapshot(defaultViewerSeat = localSeatIndexFor(table()))
        val card = snap.handCards.firstOrNull { it.id in snap.legalCardIds }?.takeIf { snap.canPlayCardsNow }
            ?: return triggerTableAction(snap.actionButtons.first().id)
        toggleCardSelection(card)
        return playSelectedCards()
    }

    @Test
    fun aSharedTableWaitsForWhoeverIsOnTurn() = withViewModel { host ->
        withViewModel { guest ->
            val hub = InMemoryTransportHub()
            guest.sessionCoordinator.attachTransport(hub.createTransport(guest.id()), TransportChannelKind.INTERNET_WEBRTC)
            host.sessionCoordinator.attachTransport(hub.createTransport(host.id()), TransportChannelKind.INTERNET_WEBRTC)
            val spades = host.registry.getPreset("spades")!!
            val code = host.sessionCoordinator.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4)
            guest.sessionCoordinator.joinRoom(code, hostPeerId = host.id())
            val seats = listOf(Seat(0, host.id(), "Alice"), Seat(1, guest.id(), "Bob")) +
                (2..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
            host.startMatch(spades, spades.defaultRuleset, PlayMode.WEBRTC_P2P, seats)
            assertTrue(host.isAtSharedTable())
            assertTrue(guest.isAtSharedTable())

            // Two rounds, so that everyone has had their turn twice.
            repeat(8) {
                val seat = host.table().snapshot().activeSeatIndex
                assertEquals("The host's turn", seat == 0, host.tableWaitsForPlayer())
                assertEquals("The guest's turn", seat == 1, guest.tableWaitsForPlayer())
                assertEquals("An AI's turn", seat >= 2, host.isAiOnTurn())
                assertTrue("Seat $seat moves", if (seat == 0) host.move() else if (seat == 1) guest.move() else host.stepAiTurnIfNeeded())
            }

            // An AI that stands in for a Player away from the table takes their turns too.
            host.toggleAfkBotTakeover()
            repeat(4) {
                assertFalse(host.tableWaitsForPlayer())
                if (host.isAiOnTurn()) host.stepAiTurnIfNeeded() else guest.move()
            }
        }
    }

    @Test
    fun aTableOnOneDeviceNeedsNoAlerts() = withViewModel { vm ->
        val spades = vm.registry.getPreset("spades")!!
        val bots = (1..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
        vm.startMatch(spades, spades.defaultRuleset, PlayMode.SOLO_AI, listOf(Seat(0, vm.id(), "You")) + bots)
        assertFalse(vm.isAtSharedTable())
        assertFalse(vm.tableWaitsForPlayer())

        val people = (0..3).map { Seat(it, if (it == 0) vm.id() else "seat-$it", "Player $it") }
        vm.startMatch(spades, spades.defaultRuleset, PlayMode.PASS_AND_PLAY, people)
        assertFalse(vm.isAtSharedTable())
        assertFalse(vm.tableWaitsForPlayer())
        assertFalse(vm.isAiOnTurn())
    }

    @Test
    fun theChoiceIsOpenUntilItIsMadeAndThenKept() {
        val dir = Files.createTempDirectory("mcg_turn_alerts_prefs_test").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            assertNull(repo.loadUiPreferences().turnAlerts)
            repo.saveUiPreferences(UiPreferences())
            assertNull(repo.loadUiPreferences().turnAlerts)
            for (on in listOf(true, false)) {
                AppViewModel(repository = repo).setTurnAlerts(on)
                assertEquals(on, LocalPersistenceRepository(dir).loadUiPreferences().turnAlerts)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
