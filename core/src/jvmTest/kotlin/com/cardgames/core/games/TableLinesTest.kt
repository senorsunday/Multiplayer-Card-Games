package com.cardgames.core.games

import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines at the table read as words a Player knows: no card codes, no unfinished lines. */
class TableLinesTest {

    private val presets = DefaultFamilyRegistry.create().allPresets()

    private fun table(id: String, seed: Long): TableMatchController {
        val preset = presets.single { it.id == id }
        val seats = (0 until 4.coerceIn(preset.minPlayers, preset.maxPlayers)).map { Seat(it, "p$it", "P$it", isAi = it > 0, playChips = preset.defaultRuleset.startingPlayChips) }
        return TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
    }

    /** Shows [look] every view of the first moves of a Deal. */
    private fun watch(id: String, seed: Long, most: Int = 250, look: (TableUiSnapshot) -> Unit) {
        val hub = table(id, seed)
        var moves = 0
        while (true) {
            val view = hub.snapshot(0)
            look(view)
            if (view.dealComplete || moves++ >= most || !hub.autoPlayForTimeout(view.activeSeatIndex)) return
        }
    }

    private fun TableUiSnapshot.lines(): List<String> = listOf(statusBanner) + actionButtons.map { it.label } + recentLog.takeLast(5) +
        visibleSeatCards.mapNotNull { it.statusNote } + listOfNotNull(lastCompletedTrickLabel) +
        lastDealSummary?.rows?.mapNotNull { it.handDescription }.orEmpty()

    @Test
    fun noLineHoldsACodeOrStopsShort() {
        val code = Regex("(?<![\\w♠♥♦♣'])[SHDC](10|[2-9JQKA])(?![\\w'])")
        val rawSuit = Regex("\\b(HEARTS|SPADES|CLUBS|DIAMONDS|COINS|BATONS|SWORDS|CUPS|TRUMP|ROSES)\\b")
        val unfinished = Regex("(: |· |• )(·|•|$)|[a-z] $|null|%\\d")
        val many = Regex("(?<![\\w.,/])(?<!and )1 (cards|tricks|points|pts|wins|tokens|levels|pairs|players|rounds|sweeps)\\b")
        presets.parallelStream().forEach { preset ->
            watch(preset.id, 1L) { view ->
                for (line in view.lines()) for (bad in listOf(code, rawSuit, unfinished, many)) {
                    assertTrue("${preset.id}: \"$line\"", !bad.containsMatchIn(line))
                }
            }
        }
    }

    @Test
    fun aBidIsNotReadOutTwice() {
        for (id in listOf("coinche", "napoleon-nap", "peep-nap", "tarneeb", "kaiser", "shelem-persian")) for (seed in 1L..4L) watch(id, seed) { view ->
            for (line in view.recentLog + view.statusBanner) assertTrue("$id: $line", !Regex("(bids|plays|auction:|Highest:) Bid ").containsMatchIn(line))
        }
    }

    @Test
    fun musSaysWhoPassed() {
        for (seed in 1L..6L) watch("mus", seed) { view -> assertTrue("${view.recentLog}", "Paso" !in view.recentLog) }
    }

    @Test
    fun aPileWonAtRatscrewSaysWhoTookIt() {
        var taken = 0
        for (seed in 1L..4L) {
            val hub = table("egyptian-ratscrew", seed)
            fun pile() = Regex("Pile: (\\d+)").find(hub.snapshot(0).statusBanner)?.groupValues?.get(1)?.toInt() ?: 0
            var moves = 0
            while (!hub.isDealComplete() && moves++ < 150) {
                val before = pile()
                if (!hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex) || hub.isDealComplete()) break
                if (pile() > before) continue
                taken++
                val lines = hub.snapshot(0).recentLog.takeLast(4)
                assertTrue("$before, ${pile()}: $lines", lines.any { " takes the pile: " in it || " WON the pile" in it })
            }
        }
        assertTrue("$taken", taken > 3)
    }

    @Test
    fun aDecisionBeforePlayIsNotCalledPlaying() {
        for (id in listOf("booray-bourre", "guts-poker")) {
            val hub = table(id, 1L)
            assertTrue("$id: ${hub.snapshot(0).statusBanner}", " to decide" in hub.snapshot(0).statusBanner)
        }
        assertTrue(" to bid" in table("ombre", 1L).snapshot(0).statusBanner)
    }

    @Test
    fun oneIsNotMany() {
        assertEquals("1 card", GameplayLocalization.format("games", "cardCount", "en", 1))
        assertEquals("11 cards", GameplayLocalization.format("games", "cardCount", "en", 11))
        assertEquals("0 cards", GameplayLocalization.format("games", "cardCount", "en", 0))
        // A Player whose name ends in a 1 still "wins".
        assertTrue(GameplayLocalization.format("games", "takesPile", "en", "Seat 1", 1).startsWith("Seat 1 takes the pile: 1 card"))
    }
}
