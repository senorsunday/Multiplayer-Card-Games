package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.Seat
import com.cardgames.core.table.TableStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Players around one screen read: one line for all of them in the middle, and one of their own. */
class SharedScreenStatusTest {
    private val live = DefaultFamilyRegistry.create().allPresets().filter { it.playTempo != PlayTempo.TURN_BASED }

    private fun table(id: String): TableMatchController {
        val preset = live.first { it.id == id }
        val players = 2.coerceIn(preset.minPlayers, preset.maxPlayers)
        return TableMatchController(
            "shared", preset, preset.defaultRuleset, PlayMode.SPLIT_TABLE, (0 until players).map { Seat(it, "p$it", "P$it") }, explicitInitialSeed = 5L
        )
    }

    @Test
    fun `everybody reads the same in the middle and how they stand at their own side`() {
        for (preset in live) for (language in listOf("en", "de", "ar", "ja")) {
            val table = table(preset.id).also { it.localeTag = language }
            val views = table.seats.map { table.snapshot(it.seatIndex, language) }
            assertEquals("${preset.id} in $language", 1, views.map(TableStory::sharedStatus).distinct().size)
            for (view in views) {
                val own = TableStory.ownStatus(view)
                assertTrue("${preset.id} in $language: ${view.statusBanner}", !own.isNullOrBlank())
            }
        }
    }

    @Test
    fun `a row that only repeats the numbers of the status line is left out`() {
        val nertz = table("nertz")
        assertEquals(nertz.snapshot(1).statusBanner.substringAfter(" • "), TableStory.ownStatus(nertz.snapshot(1)))
        // The status line of War counts the battles, and the row the cards that are left.
        assertEquals("Battle 1 • 26 cards", TableStory.ownStatus(table("war-battle").snapshot(0)))
    }

    /** With no card that fits, the cards must not look as if any of them could be played. */
    @Test
    fun `a race says when none of a hand fits`() {
        var without = 0
        for (id in listOf("speed", "spit", "nertz")) for (seat in 0..1) {
            val view = table(id).snapshot(seat)
            assertEquals("$id, Seat $seat", view.legalCardIds.isNotEmpty(), view.canPlayCardsNow)
            if (!view.canPlayCardsNow) without++
        }
        assertTrue("one of them has to wait", without > 0)
    }
}
