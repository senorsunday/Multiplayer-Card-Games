package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.LocalWebHostServer
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files
import kotlin.random.Random

class Pr1cdUiAndWebHostFixesTest {

    @Test
    fun browserRankLabelOmitsDuplicateSuitLetterAndDistinguishesSpecialCards() {
        val aceHearts = Card(1, DeckSystemIds.FRENCH_52, 0, "HEARTS", 14, "HA", "A of Hearts")
        val tenSpades = Card(2, DeckSystemIds.FRENCH_52, 0, "SPADES", 10, "S10", "10 of Spades")
        val wildDraw4 = Card(3, DeckSystemIds.FOUR_COLOR_ACTION_108, 0, "WILD", 14, "W+4", "Wild +4", mapOf("action" to "WILD_DRAW_4"))
        val actionFive = Card(4, DeckSystemIds.FOUR_COLOR_ACTION_108, 0, "CRIMSON", 5, "C5", "CRIMSON 5")
        val phoenix = Card(5, DeckSystemIds.SPECIAL_CLIMBING_56, 0, "SPECIAL", 15, "SP-P", "Wild Phoenix", mapOf("special" to "WILD_HALF"))
        val dragon = Card(6, DeckSystemIds.SPECIAL_CLIMBING_56, 0, "SPECIAL", 16, "SP-D", "High Dragon", mapOf("special" to "DRAGON"))
        val hanafuda = Card(7, DeckSystemIds.HANAFUDA_48, 0, "MONTH_1", 1, "M1-B", "Pine with Crane")
        val whotFourteen = Card(8, DeckSystemIds.FIVE_SYMBOL_54, 0, "CIRCLES", 14, "C14", "Circles 14")
        val redJoker = Card(9, DeckSystemIds.FRENCH_54_JOKERS, 0, "JOKER", 15, "JK1", "RED Joker", mapOf("joker" to "true", "color" to "RED"))
        val blackJoker = Card(10, DeckSystemIds.FRENCH_54_JOKERS, 0, "JOKER", 16, "JK2", "BLACK Joker", mapOf("joker" to "true", "color" to "BLACK"))

        assertEquals("A", LocalWebHostServer.browserRankLabel(aceHearts))
        assertEquals("10", LocalWebHostServer.browserRankLabel(tenSpades))
        assertEquals("W+4", LocalWebHostServer.browserRankLabel(wildDraw4))
        assertEquals("5", LocalWebHostServer.browserRankLabel(actionFive))
        assertEquals("Ph", LocalWebHostServer.browserRankLabel(phoenix))
        assertEquals("Dr", LocalWebHostServer.browserRankLabel(dragon))
        assertEquals("1-B", LocalWebHostServer.browserRankLabel(hanafuda))
        assertEquals("14", LocalWebHostServer.browserRankLabel(whotFourteen))
        assertEquals("JK1", LocalWebHostServer.browserRankLabel(redJoker))
        assertEquals("JK2", LocalWebHostServer.browserRankLabel(blackJoker))
    }

    @Test
    fun heartsStatsCreditLowestScoreAsWinAndHighestScoreAsLoss() {
        val dir = Files.createTempDirectory("mcg-pr1cd-stats").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            val vm = AppViewModel(repository = repo)
            val hearts = vm.registry.getPreset("hearts")!!
            val myPeerId = vm.uiState.value.profile.publicKeyHex
            val seats = listOf(
                Seat(0, myPeerId, "You"),
                Seat(1, "ai-1", "Bot 1", isAi = true),
                Seat(2, "ai-2", "Bot 2", isAi = true),
                Seat(3, "ai-3", "Bot 3", isAi = true)
            )

            // Match 1: local seat (0) finishes with the lowest penalty score -> should record a WIN.
            vm.startMatch(hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats)
            val tableWin = (vm.uiState.value.screen as AppScreen.ActiveTable).controller
            tableWin.startNewDeal(explicitDealNumber = 2)
            tableWin.cumulativeScores[0] = 12
            tableWin.cumulativeScores[1] = 45
            tableWin.cumulativeScores[2] = 60
            tableWin.cumulativeScores[3] = 104
            vm.pauseAndExitTable()

            val afterWin = repo.loadStats().byPreset[hearts.id]!!
            assertEquals("Lowest score in Hearts must count as a win", 1, afterWin.matchesWon)
            assertEquals(0, afterWin.matchesLost)

            // Match 2: local seat (0) finishes with the highest penalty score -> should record a LOSS.
            vm.startMatch(hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats)
            val tableLoss = (vm.uiState.value.screen as AppScreen.ActiveTable).controller
            tableLoss.startNewDeal(explicitDealNumber = 2)
            tableLoss.cumulativeScores[0] = 108
            tableLoss.cumulativeScores[1] = 30
            tableLoss.cumulativeScores[2] = 22
            tableLoss.cumulativeScores[3] = 18
            vm.pauseAndExitTable()

            val afterLoss = repo.loadStats().byPreset[hearts.id]!!
            assertEquals("Highest score in Hearts must count as a loss", 1, afterLoss.matchesWon)
            assertEquals(1, afterLoss.matchesLost)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aMatchPausedAndResumedCountsOnceWithItsLatestResult() {
        val dir = Files.createTempDirectory("mcg-resumed-stats").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            val vm = AppViewModel(repository = repo)
            val hearts = vm.registry.getPreset("hearts")!!
            val seats = listOf(Seat(0, vm.uiState.value.profile.publicKeyHex, "You")) +
                (1..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
            fun table() = (vm.uiState.value.screen as AppScreen.ActiveTable).controller

            vm.startMatch(hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats)
            table().startNewDeal(explicitDealNumber = 2)
            listOf(50, 10, 10, 10).forEachIndexed { seat, score -> table().cumulativeScores[seat] = score }
            vm.pauseAndExitTable()
            val paused = repo.loadStats().byPreset.getValue(hearts.id)
            assertEquals(listOf(0, 1, 2), listOf(paused.matchesWon, paused.matchesLost, paused.dealsPlayed))

            vm.resumePausedMatch(vm.uiState.value.pausedMatches.single())
            table().startNewDeal(explicitDealNumber = 3)
            listOf(50, 60, 70, 80).forEachIndexed { seat, score -> table().cumulativeScores[seat] = score }
            vm.pauseAndExitTable()
            val resumed = LocalPersistenceRepository(dir).loadStats().byPreset.getValue(hearts.id)
            assertEquals(listOf(1, 0, 3), listOf(resumed.matchesWon, resumed.matchesLost, resumed.dealsPlayed))
            assertEquals(1, resumed.currentWinStreak)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aFinishedMatchCountsWhenTheNextOneStartsAtTheSameTable() {
        val dir = Files.createTempDirectory("mcg-rematch-stats").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            val vm = AppViewModel(repository = repo)
            val hearts = vm.registry.getPreset("hearts")!!
            val seats = listOf(Seat(0, vm.uiState.value.profile.publicKeyHex, "You")) +
                (1..3).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
            fun table() = (vm.uiState.value.screen as AppScreen.ActiveTable).controller
            fun counted() = repo.loadStats().byPreset[hearts.id]?.let { it.matchesWon + it.matchesLost } ?: 0

            vm.startMatch(hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats)
            // One more Deal ends it, whoever takes the points.
            (0..3).forEach { table().cumulativeScores[it] = 99 }
            var moves = 0
            while (!table().snapshot().isMatchOver && moves++ < 500) {
                if (!vm.stepAiTurnIfNeeded()) vm.triggerTurnTimeoutAutoPlay()
            }
            assertEquals("counted as soon as it ends", 1, counted())

            vm.triggerSeatAction(0, "NEXT_DEAL")
            assertEquals(false, table().snapshot().isMatchOver)
            vm.pauseAndExitTable()
            assertEquals("the new Match has no finished Deal yet", 1, counted())

            // Leaving a finished Match doesn't count it twice.
            vm.startMatch(hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats)
            (0..3).forEach { table().cumulativeScores[it] = 99 }
            moves = 0
            while (!table().snapshot().isMatchOver && moves++ < 500) {
                if (!vm.stepAiTurnIfNeeded()) vm.triggerTurnTimeoutAutoPlay()
            }
            vm.pauseAndExitTable()
            assertEquals(2, counted())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun seatViewMirrorResolvesLocalSeatFromViewingSeatIndexForStats() {
        val dir = Files.createTempDirectory("mcg-pr1cd-mirror-stats").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            val vm = AppViewModel(repository = repo)
            val hearts = vm.registry.getPreset("hearts")!!
            val hubSeats = listOf(
                Seat(0, "0".repeat(64), "Host"),
                Seat(1, "1".repeat(64), "Seat 2"),
                Seat(2, "a".repeat(64), "Guest Seat 3"),
                Seat(3, "3".repeat(64), "Seat 4")
            )

            // Turn-code Seat View strips 64-char keys (shareKeys = false), leaving guest at seat 2.
            val hubLoss = TableMatchController("m-mirror-loss", hearts, hearts.defaultRuleset, PlayMode.SMS_MMS_RCS, hubSeats, Random(7))
            hubLoss.startNewDeal(explicitDealNumber = 2)
            hubLoss.cumulativeScores[0] = 0
            hubLoss.cumulativeScores[1] = 5
            hubLoss.cumulativeScores[2] = 20
            hubLoss.cumulativeScores[3] = 1
            val guestLossMsg = SeatViews.forSeat(hubLoss, seatIndex = 2, shareKeys = false)
            val guestLossMirror = SeatViews.guestTable(null, guestLossMsg, PlayMode.SMS_MMS_RCS)

            val screenField = AppViewModel::class.java.getDeclaredField("_uiState").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = screenField.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<AppUiState>
            stateFlow.value = stateFlow.value.copy(screen = AppScreen.ActiveTable(guestLossMirror, isNetworked = false))
            vm.pauseAndExitTable()

            val afterMirrorLoss = repo.loadStats().byPreset[hearts.id]!!
            assertEquals("Losing guest at seat 2 must NOT be credited with host seat 0's win", 0, afterMirrorLoss.matchesWon)
            assertEquals(1, afterMirrorLoss.matchesLost)

            // Winning guest at seat 2 should record a WIN.
            val hubWin = TableMatchController("m-mirror-win", hearts, hearts.defaultRuleset, PlayMode.SMS_MMS_RCS, hubSeats, Random(8))
            hubWin.startNewDeal(explicitDealNumber = 2)
            hubWin.cumulativeScores[0] = 20
            hubWin.cumulativeScores[1] = 5
            hubWin.cumulativeScores[2] = 0
            hubWin.cumulativeScores[3] = 1
            val guestWinMsg = SeatViews.forSeat(hubWin, seatIndex = 2, shareKeys = false)
            val guestWinMirror = SeatViews.guestTable(null, guestWinMsg, PlayMode.SMS_MMS_RCS)
            stateFlow.value = stateFlow.value.copy(screen = AppScreen.ActiveTable(guestWinMirror, isNetworked = false))
            vm.pauseAndExitTable()

            val afterMirrorWin = repo.loadStats().byPreset[hearts.id]!!
            assertEquals("Winning guest at seat 2 should record a win", 1, afterMirrorWin.matchesWon)
            assertEquals(1, afterMirrorWin.matchesLost)

            // Spectator mirror must not record any win or loss.
            val spectatorMsg = SeatViews.forSeat(hubWin, seatIndex = SeatViews.SPECTATOR, shareKeys = false)
            val spectatorMirror = SeatViews.guestTable(null, spectatorMsg, PlayMode.SMS_MMS_RCS)
            stateFlow.value = stateFlow.value.copy(screen = AppScreen.ActiveTable(spectatorMirror, isNetworked = false))
            vm.pauseAndExitTable()

            val afterSpectator = repo.loadStats().byPreset[hearts.id]!!
            assertEquals("Spectator mirror must not alter wins", 1, afterSpectator.matchesWon)
            assertEquals("Spectator mirror must not alter losses", 1, afterSpectator.matchesLost)
        } finally {
            dir.deleteRecursively()
        }
    }
}
