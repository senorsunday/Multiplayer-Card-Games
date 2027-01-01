package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.table.TableStory
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Where points count double, the result says so: "21 left over" beside +42 is a riddle otherwise. */
class CountedTwiceTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun result(presetId: String, seed: Long): TableUiSnapshot {
        val preset = registry.getPreset(presetId)!!
        val seats = maxOf(preset.minPlayers, minOf(3, preset.maxPlayers))
        val table = TableMatchController(
            "twice-$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI,
            (0 until seats).map { Seat(it, "p$it", "P$it", isAi = true) }, explicitInitialSeed = seed * 7919
        )
        while (!table.isDealComplete()) check(table.stepAiTurnIfNeeded())
        return table.snapshot(0)
    }

    private fun saysWhyPointsCountMore(presetId: String) {
        var seen = 0
        for (seed in 1L..60L) {
            val after = result(presetId, seed)
            val lines = TableStory.closingLines(after)
            for (row in after.lastDealSummary!!.rows) {
                val noted = Regex("\\d+").find(row.handDescription.orEmpty())?.value?.toInt() ?: continue
                val points = abs(row.dealDelta)
                if (noted == 0 || points <= noted || points % noted != 0) continue
                seen++
                assertTrue("$presetId, seed $seed: $noted and $points, but only $lines", lines.any { it.endsWith("= $points") || "counts double" in it })
            }
        }
        assertTrue("nothing counted more at $presetId in 60 Deals", seen > 0)
    }

    @Test fun mauMauWithAJack() = saysWhyPointsCountMore("mau-mau")
    @Test fun kalookiInOneTurn() = saysWhyPointsCountMore("kalooki")
    @Test fun koiKoiFromSevenPoints() = saysWhyPointsCountMore("hanafuda-koi-koi")

    @Test
    fun aQueenThatEndsTheDealAtOneHundredAndOne() {
        val told = (1L..60L).map { result("sto-odyn-bridge", it) }.filter { after -> after.lastDealSummary!!.rows.any { it.dealDelta < 0 } }
        assertTrue("no Deal ended with a Queen", told.isNotEmpty())
        for (after in told) {
            val points = after.lastDealSummary!!.rows.minOf { it.dealDelta }
            assertTrue("$points", TableStory.closingLines(after).any { it.startsWith("Q") && it.endsWith(": $points") })
        }
    }
}
