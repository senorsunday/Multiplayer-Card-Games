package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.LocalWebHostServer
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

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
}
