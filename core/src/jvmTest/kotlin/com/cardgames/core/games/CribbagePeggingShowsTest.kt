package com.cardgames.core.games

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Points pegged in Cribbage show when they are pegged, not only once the Deal is over. */
class CribbagePeggingShowsTest {

    private fun table(id: String, players: Int, seed: Long): TableMatchController {
        val preset = DefaultFamilyRegistry.create().allPresets().single { it.id == id }
        val seats = (0 until players).map { Seat(it, "p$it", "P$it", isAi = it > 0) }
        return TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
    }

    @Test
    fun everyPointIsSaidAndCounted() {
        val counts = mutableSetOf<Int>()
        for ((id, players) in listOf("cribbage" to 2, "cribbage" to 4, "cribbage-three-hand" to 3)) for (seed in 1L..12L) {
            val hub = table(id, players, seed)
            while (true) {
                val view = hub.snapshot(0)
                val said = view.recentLog.mapNotNull { Regex("^P(\\d): (\\d+) for ").find(it)?.destructured }
                    .groupBy({ it.component1().toInt() }, { it.component2().toInt() }).mapValues { it.value.sum() }
                view.recentLog.mapNotNullTo(counts) { Regex("count=(\\d+)").find(it)?.groupValues?.get(1)?.toInt() }
                if (view.dealComplete) {
                    assertTrue(view.liveDealScores.isEmpty())
                    break
                }
                assertEquals("$id $seed: ${view.recentLog}", said, view.liveDealScores.filterValues { it > 0 })
                if (players == 4) assertEquals(view.liveDealScores.values.sum(), view.partnershipScores.sumOf { it.second })
                assertTrue(hub.autoPlayForTimeout(view.activeSeatIndex))
            }
        }
        assertTrue("$counts", 31 in counts && 0 !in counts)
    }

    @Test
    fun aScoreIsNotReadOutAsASwap() {
        for (locale in CatalogLocalizationRegistry.supportedLocales) {
            val line = GameplayLocalization.format("games", "scoresFor", locale.code, "Ana", 2, "31")
            assertTrue("${locale.code}: $line", listOf("換", "换", "주고", "बदले", "مقابل", "2 на").none { it in line })
        }
    }
}
