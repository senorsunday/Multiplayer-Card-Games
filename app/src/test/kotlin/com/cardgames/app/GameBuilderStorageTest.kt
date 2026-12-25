package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Games from the Game Builder on Android: kept between visits, played under their own name, and deleted. */
class GameBuilderStorageTest {
    @Test
    fun builtGamesAreKeptPlayedAndDeleted() {
        val dir = Files.createTempDirectory("mcg_builder_test").toFile()
        try {
            val vm = AppViewModel(repository = LocalPersistenceRepository(dir))
            val kind = GameBuilder.kind("custom-matching")!!
            val game = GameBuilder.create(kind, "built-1", "Crazy Swap", mapOf("swapRank" to "7"))
            assertTrue(vm.saveCustomRuleset(game))
            assertTrue(vm.saveCustomRuleset(game.withHouseRule("skipRank", "4")))
            val hearts = vm.registry.getPreset("hearts")!!.defaultRuleset.copy(id = "my-hearts")
            assertTrue(vm.saveCustomRuleset(hearts))

            val again = AppViewModel(repository = LocalPersistenceRepository(dir))
            val kept = again.uiState.value.savedRulesets.single { GameBuilder.isBuilt(it.presetId) }
            assertEquals("Crazy Swap", kept.displayName)
            assertEquals("7", kept.houseRules["swapRank"])
            assertEquals("4", kept.houseRules["skipRank"])

            again.openGameBuilder()
            again.openGameEditor(kept)
            assertEquals(AppScreen.GameEditor(kept), again.uiState.value.screen)
            again.openLobby(kind, kept, initialSeatCount = 3)
            assertEquals(3, (again.uiState.value.screen as AppScreen.Lobby).initialSeatCount)
            val me = again.uiState.value.profile.publicKeyHex
            again.startMatch(kind, kept, PlayMode.PASS_AND_PLAY, listOf(Seat(0, me, "Ann"), Seat(1, me, "Ben")))
            val table = (again.uiState.value.screen as AppScreen.ActiveTable).controller
            assertEquals("Crazy Swap", GameBuilder.gameName(table.preset, table.ruleset))

            assertTrue(again.deleteCustomRuleset("built-1"))
            assertEquals(listOf("my-hearts"), LocalPersistenceRepository(dir).loadSavedRulesets().map { it.id })
        } finally {
            dir.deleteRecursively()
        }
    }
}
