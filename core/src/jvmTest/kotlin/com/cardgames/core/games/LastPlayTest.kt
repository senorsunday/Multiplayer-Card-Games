package com.cardgames.core.games

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card that ends a Deal is on the table for a moment at most, so the Deal's result shows it and who played it. */
class LastPlayTest {

    private val presets = DefaultFamilyRegistry.create().allPresets()
    private fun preset(id: String) = presets.single { it.id == id }

    private fun finished(preset: PresetMetadata, seed: Long): TableMatchController? {
        val rules = preset.defaultRuleset
        val seats = (0 until preset.minPlayers.coerceAtLeast(3).coerceAtMost(preset.maxPlayers)).map { Seat(it, "p$it", "P$it", isAi = it > 0, playChips = rules.startingPlayChips) }
        val hub = TableMatchController("m$seed", preset, rules, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
        var moves = 0
        while (!hub.isDealComplete()) if (moves++ > 1500 || !hub.autoPlayForTimeout(hub.snapshot().activeSeatIndex)) return null
        return hub
    }

    private fun result(id: String, seed: Long) = requireNotNull(requireNotNull(finished(preset(id), seed)).snapshot(0).lastDealSummary)

    @Test
    fun aTrickGameShowsItsWholeLastTrick() {
        for (id in listOf("hearts", "spades", "euchre", "briscola", "whist", "aluette-signals", "barbu")) for (seed in 1L..4L) {
            val view = requireNotNull(finished(preset(id), seed)).snapshot(0)
            val result = requireNotNull(view.lastDealSummary)
            assertEquals("$id, seed $seed", view.lastCompletedTrickCards.map { it.second.id }, result.boardCards.map { it.id })
            assertTrue("$id: ${result.boardCards.size}", result.boardCards.size >= 2)
            assertEquals(id, view.lastCompletedTrickLabel, result.boardLabel)
        }
    }

    @Test
    fun aSheddingGameShowsTheCardsThatWentOut() {
        for (id in listOf("crazy-eights", "mau-mau", "president", "big-two", "sevens", "page-one")) for (seed in 1L..6L) {
            val result = result(id, seed)
            val out = result.rows.filter { it.revealedCards.isEmpty() }.map { it.displayName }
            assertTrue("$id, seed $seed: ${result.boardLabel}, out: $out", out.any { result.boardLabel.orEmpty().startsWith("$it plays ") })
            assertTrue("$id, seed $seed", result.boardCards.isNotEmpty())
        }
    }

    @Test
    fun theLabelNamesTheCardsShown() {
        val text = GameText("en") { "P$it" }
        for (id in listOf("casino", "scopa", "gin-rummy", "canasta", "durak", "war-battle", "golf-grid", "bhabhi-thulla")) for (seed in 1L..6L) {
            val result = result(id, seed)
            assertTrue("$id, seed $seed", result.boardCards.isNotEmpty())
            if (id != "bhabhi-thulla") for (card in result.boardCards) {
                val name = text.render(Msg("playsCard", SeatRef(0), card)).removePrefix("P0 plays ")
                assertTrue("$id, seed $seed: ${result.boardLabel} without $name", name in result.boardLabel.orEmpty())
            }
        }
    }

    @Test
    fun theOlderGamesShowTheirLastCardToo() {
        for ((id, verb) in listOf("ninety-nine" to "played", "speed" to "raced", "snap" to "flips", "slapjack" to "flips")) for (seed in 1L..4L) {
            val result = result(id, seed)
            assertEquals("$id, seed $seed", 1, result.boardCards.size)
            assertTrue("$id: ${result.boardLabel}", result.boardLabel.orEmpty().contains(Regex("^P\\d $verb ${result.boardCards[0].displayName}")))
        }
    }

    /** Every game is played once: a card nobody was shown must not turn up in the result, nor one the text can't name. */
    @Test
    fun noGameShowsABackOrACodeInItsResult() {
        var shown = 0
        for (preset in presets) {
            val result = finished(preset, 3L)?.snapshot(0)?.lastDealSummary ?: continue
            assertTrue(preset.id, result.boardCards.none { TableGame.isFaceDown(it) })
            assertTrue("${preset.id}: ${result.boardLabel}", result.boardLabel.orEmpty().none { it < ' ' || it == '%' })
            if (result.boardCards.isNotEmpty()) shown++
        }
        assertTrue("only $shown games show their last cards", shown > 270)
    }
}
