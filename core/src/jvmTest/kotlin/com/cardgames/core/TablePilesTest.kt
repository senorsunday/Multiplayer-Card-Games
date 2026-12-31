package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.table.TableStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The table shows which cards belong together: melds, builds, rows and piles, and what a single card is there for. */
class TablePilesTest {

    private val presets = DefaultFamilyRegistry.create().allPresets().associateBy { it.id }

    private fun table(id: String, seed: Long): TableMatchController {
        val preset = presets.getValue(id)
        val seats = (0 until 4.coerceIn(preset.minPlayers, preset.maxPlayers)).map { Seat(it, "p$it", "P$it", isAi = it > 0) }
        return TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
    }

    /** Every view of the first Player in a few Deals. */
    private fun views(id: String, seeds: LongRange = 1L..3L): List<TableUiSnapshot> = seeds.flatMap { seed ->
        val hub = table(id, seed)
        val views = arrayListOf(hub.snapshot(0))
        var moves = 0
        while (!hub.isDealComplete() && moves++ < 400 && hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex)) views += hub.snapshot(0)
        views
    }

    private fun piles(view: TableUiSnapshot) = TableStory.played(view).filter { it.pile }

    @Test
    fun theMeldsOfMachiavelliLieApart() {
        val seen = views("machiavelli-rummy").flatMap { view ->
            assertEquals("every card lies in a meld", view.tableCards, piles(view).flatMap { it.cards })
            piles(view)
        }
        assertTrue(seen.isNotEmpty())
        for (meld in seen) {
            val suits = meld.cards.map { it.suit }.distinct().size
            val ranks = meld.cards.map { it.rank }.distinct().size
            assertTrue("${meld.cards.map { it.displayName }} is a set or a run", meld.cards.size >= 3 && (suits == 1 || ranks == 1 || meld.cards.any { it.suit == "JOKER" }))
        }
    }

    @Test
    fun aBuildSaysItsValueAndWhoseItIs() {
        val labels = views("casino", 1L..8L).flatMap { view -> piles(view).map { it to view } }
        assertTrue(labels.isNotEmpty())
        for ((build, _) in labels) {
            assertTrue(build.cards.size > 1)
            assertTrue("${build.label}", build.label!!.matches(Regex("""\d+ · P\d""")))
        }
    }

    @Test
    fun aRowOfSevensShowsItsTwoEnds() {
        for (view in views("sevens")) for (row in piles(view)) {
            assertEquals(1, row.cards.map { it.suit }.distinct().size)
            assertTrue(row.cards.size <= 2)
        }
        assertEquals(4, piles(views("sevens").last { it.tableCards.isNotEmpty() }).size)
    }

    @Test
    fun aBeatenAttackLiesUnderTheCardThatBeatIt() {
        val pairs = views("durak").flatMap { piles(it) }.filter { it.label == null && it.cards.size == 2 }
        assertTrue(pairs.isNotEmpty())
        val trumps = views("durak").flatMap { view -> piles(view).filter { it.label == "Trump" }.map { it.cards.single() to view } }
        assertTrue(trumps.isNotEmpty())
        for ((card, view) in trumps) assertEquals(view.activeTrumpSuit, card.suit)
    }

    @Test
    fun theHandsOfAGridLieInTheirGrid() {
        for ((id, columns, size) in listOf(Triple("six-card-golf", 3, 6), Triple("nine-card-golf", 3, 9), Triple("trash-garbage", 5, 10))) {
            val preset = presets.getValue(id)
            assertEquals(id, columns, GameRegistry.handColumns(id, preset.defaultRuleset))
            val view = views(id, 1L..1L)[5]
            assertEquals(id, size, view.handCards.size)
            for (row in view.visibleSeatCards) assertEquals("$id shows the other grids whole", size, row.cards.size)
            assertEquals(size / columns, GameRegistry.rows(id, preset.defaultRuleset, view.handCards)!!.size)
        }
        val four = presets.getValue("golf-grid").defaultRuleset.let { it.copy(houseRules = it.houseRules + ("gridCards" to "4")) }
        assertEquals(2, GameRegistry.handColumns("golf-grid", four))
        val end = views("chinese-poker", 1L..1L).last().lastDealSummary!!
        for (row in end.rows) assertEquals(listOf(3, 5, 5), GameRegistry.rows("chinese-poker", four, row.revealedCards)!!.map { it.size })
        assertEquals(null, GameRegistry.rows("whist", four, end.rows[0].revealedCards))
    }

    @Test
    fun everyPileLiesOnTheTableAndHasItsWordInEveryLanguage() {
        val locales = CatalogLocalizationRegistry.supportedLocales.map { it.code }
        var labelled = 0
        for (id in presets.keys.filter { GameRegistry.has(it) }) {
            val hub = table(id, 5L)
            var moves = 0
            while (true) {
                val view = hub.snapshot(0)
                var end = 0
                for (pile in view.tablePiles) {
                    assertTrue("$id: $pile", pile.start >= end && pile.count > 0 && (pile.count > 1 || pile.label != null))
                    end = pile.start + pile.count
                }
                assertTrue("$id keeps its piles on the table", end <= view.tableCards.size)
                assertEquals("$id shows each card once", view.tableCards, TableStory.played(view).flatMap { it.cards })
                val hidden = hub.snapshot(0, isSpectator = true)
                assertTrue(id, hidden.tablePiles.sumOf { it.count } <= hidden.tableCards.size)
                if (view.tablePiles.any { it.label != null }) for (loc in locales) {
                    val labels = hub.snapshot(0, loc).tablePiles.mapNotNull { it.label }
                    assertEquals(view.tablePiles.count { it.label != null }, labels.size)
                    for (label in labels) assertFalse("$id in $loc: $label", label.isBlank() || Regex("""pile[A-Z]|row[A-Z]|%""") in label)
                    labelled++
                }
                if (hub.isDealComplete() || moves++ > 60 || !hub.autoPlayForTimeout(view.activeSeatIndex)) break
            }
        }
        assertTrue(labelled > 0)
    }

    @Test
    fun theClosingLinesDoNotTellHowTheDealStarted() {
        for (id in listOf("nertz", "speed", "andar-bahar", "red-dog-acey-deucey", "chinese-poker")) {
            val end = views(id, 1L..1L).last()
            if (end.dealComplete) for (line in TableStory.closingLines(end)) assertFalse("$id: $line", line.startsWith("Deal #1 started"))
        }
    }
}
