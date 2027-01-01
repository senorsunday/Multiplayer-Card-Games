package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.table.TableStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a rummy Deal is closed, the others lay cards off on the closer's melds. The result counts what is left after that. */
class LaidOffCardsTest {
    private val registry = DefaultFamilyRegistry.create()

    /** The result of a Deal that AI Players played. */
    private fun result(presetId: String, seats: Int, seed: Long): TableUiSnapshot {
        val preset = registry.getPreset(presetId)!!
        val table = TableMatchController(
            "laid-off-$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI,
            (0 until seats).map { Seat(it, "p$it", "P$it", isAi = true) }, explicitInitialSeed = seed * 7919
        )
        while (!table.isDealComplete()) check(table.stepAiTurnIfNeeded())
        return table.snapshot(0)
    }

    private fun number(text: String?) = Regex("\\d+").find(text.orEmpty())?.value?.toInt()

    @Test
    fun whatIsLeftOverIsWhatCountsAtChinchon() {
        var laidOff = 0
        for (seed in 1L..40L) {
            val after = result("chinchon", 3, seed)
            val lines = TableStory.closingLines(after)
            laidOff += lines.count { " adds " in it }
            for (row in after.lastDealSummary!!.rows) {
                if (row.dealDelta >= 0) assertEquals("seed $seed, ${row.displayName}", row.dealDelta, number(row.handDescription))
            }
        }
        assertTrue("no cards were laid off in 40 Deals", laidOff > 0)
    }

    @Test
    fun theResultSaysWhatWasLaidOffAtGin() {
        val told = (1L..60L).count { seed ->
            TableStory.closingLines(result("gin-rummy", 2, seed)).any { Regex("^P\\d adds ").containsMatchIn(it) }
        }
        assertTrue("no result told of cards laid off", told > 0)
    }
}
