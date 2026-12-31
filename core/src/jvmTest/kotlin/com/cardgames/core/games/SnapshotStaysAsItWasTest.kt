package com.cardgames.core.games

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The table draws a part again when it differs from the last time. A list that the game goes on changing never differs
 * from itself, so cards that were played stayed in the hand on the screen, and cards that were drawn didn't show.
 */
class SnapshotStaysAsItWasTest {

    private fun shown(view: TableUiSnapshot): List<Any?> = listOf(
        view.handCards.toList(),
        view.tableCards.toList(),
        view.visibleSeatCards.map { it.cards.toList() to it.statusNote },
        view.lastCompletedTrickCards.toList(),
        view.legalCardIds.toSet(),
        view.actionButtons.toList(),
        view.dealScoreLedger.toList()
    )

    @Test
    fun whatATableShowedDoesNotChangeWithTheNextMove() {
        val changed = sortedSetOf<String>()
        for (preset in DefaultFamilyRegistry.create().allPresets()) for (seed in 1L..2L) {
            val rules = preset.defaultRuleset
            val seats = (0 until 4.coerceIn(preset.minPlayers, preset.maxPlayers)).map {
                Seat(it, "p$it", "P$it", isAi = it > 0, playChips = rules.startingPlayChips)
            }
            val hub = TableMatchController("m$seed", preset, rules, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
            var moves = 0
            while (!hub.isDealComplete() && moves++ < 80) {
                val view = hub.snapshot(0)
                val before = shown(view)
                check(hub.autoPlayForTimeout(view.activeSeatIndex)) { "${preset.id} is stuck" }
                if (shown(view) != before) changed += preset.id
            }
        }
        assertEquals(sortedSetOf<String>(), changed)
    }
}
