package com.cardgames.core

import com.cardgames.core.catalog.CardNames
import com.cardgames.core.deck.DeckSystems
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

/** Notes, log lines and results that said something other than what happened. */
class PlainTableWordsTest {

    private val presets = DefaultFamilyRegistry.create().allPresets().associateBy { it.id }

    /** Every view of the first Player in Deals with these [seeds]. */
    private fun views(id: String, seeds: LongRange, most: Int = 1500): List<TableUiSnapshot> = seeds.flatMap { seed ->
        val preset = presets.getValue(id)
        val seats = (0 until 4.coerceIn(preset.minPlayers, preset.maxPlayers)).map {
            Seat(it, "p$it", "P$it", isAi = it > 0, playChips = preset.defaultRuleset.startingPlayChips)
        }
        val hub = TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
        val views = arrayListOf(hub.snapshot(0))
        var moves = 0
        while (!hub.isDealComplete() && moves++ < most && hub.autoPlayForTimeout(hub.snapshot(0).activeSeatIndex)) views += hub.snapshot(0)
        views
    }

    private fun lines(id: String, seeds: LongRange) = views(id, seeds).flatMap { it.recentLog }.distinct()

    @Test
    fun nobodyWinsWhenTheHouseTakesEveryStake() {
        var lost = 0
        for (id in listOf("andar-bahar", "baccarat-punto-banco", "blackjack", "island-stud", "red-dog-acey-deucey")) {
            for (end in views(id, 1L..25L).filter { it.dealComplete }) {
                val summary = end.lastDealSummary!!
                val best = summary.rows.maxOf { it.dealDelta }
                if (best > 0) assertTrue(id, summary.rows.any { it.isWinner } || summary.rows.all { it.dealDelta == best })
                else if (summary.rows.any { it.dealDelta < 0 }) {
                    lost++
                    assertFalse("$id: ${summary.headline}", summary.rows.any { it.isWinner })
                    assertEquals("Nobody won Deal #1", summary.headline)
                }
            }
        }
        assertTrue(lost > 0)
    }

    @Test
    fun coloursInCardNamesAreNotShouted() {
        assertEquals("Amber 7", CardNames.translate("AMBER 7", "en"))
        assertEquals("Black Joker", CardNames.translate("BLACK Joker", "en"))
        assertEquals("Amber Draw 2 Black Joker 7♠", CardNames.translate("AMBER DRAW_2 BLACK Joker 7♠", "en"))
        assertEquals("1 of Bamboo", CardNames.translate("1 of BAMBOO", "en"))
        assertEquals(null, CardNames.translate("7 of Hearts", "en"))
        assertEquals(null, CardNames.translate("PIRATE says AMBER", "en"))
        assertEquals(null, CardNames.translate("Nobody won", "en"))
        val shouting = Regex("""\b(CRIMSON|COBALT|EMERALD|AMBER|RED|BLACK|BAMBOO|CHARACTERS|CIRCLES|DOTS|DRAGON|WIND|SKIP|REVERSE|DRAW_2)\b""")
        for (id in listOf("color-shift", "matching-mayhem", "mahjong-card-rummy", "cabo-cambio", "golf-grid").filter { it in presets }) {
            for (view in views(id, 1L..2L, 300)) for (text in view.recentLog + view.statusBanner + view.actionButtons.map { it.label } + view.visibleSeatCards.mapNotNull { it.statusNote })
                assertFalse("$id: $text", shouting.containsMatchIn(text))
        }
    }

    @Test
    fun aContractIsNotToldAsACardPlayed() {
        val status = views("pinochle", 1L..2L).map { it.statusBanner }.filter { "to play" in it }
        assertTrue(status.isNotEmpty())
        for (text in status) assertTrue(text, text.contains(Regex("""Contract: .+ \(P\d\)$""")))
        assertEquals(null, TableStory.trumpToName(views("french-tarot", 1L..1L).first { it.activeTrumpSuit == "TRUMP" }))
    }

    @Test
    fun pointsOfTheOtherSideAreNotAGoal() {
        val log = lines("belote", 1L..6L)
        assertTrue(log.any { it.contains(Regex("""makes it: \d+ against \d+""")) })
        assertFalse(log.any { it.contains(Regex("""makes it: \d+ of \d+""")) })
    }

    @Test
    fun aPlayerTakesOneCardInSkitgubbe() {
        val log = lines("skitgubbe", 1L..2L)
        assertFalse(log.any { it.contains(Regex("""draws .* cards""")) })
        assertTrue(log.any { it.contains(Regex("""P\d takes \S+$""")) })
    }

    @Test
    fun aSweepInSeepIsToldInPoints() {
        val notes = views("sweep-seep", 1L..6L).flatMap { it.visibleSeatCards }.mapNotNull { it.statusNote }.filter { "sweep" in it }
        assertTrue(notes.isNotEmpty())
        for (note in notes) assertTrue(note, note.matches(Regex("""\d+ cards? · sweeps \d+ pts""")))
    }

    @Test
    fun threeAcesInSchwimmenAreNot31() {
        var seen = 0
        for (view in views("schwimmen-blitz", 1L..60L).filter { it.dealComplete }) {
            val shown = view.recentLog.firstNotNullOfOrNull { Regex("""(P\d) has (\d+)""").find(it) } ?: continue
            val row = view.lastDealSummary!!.rows.first { it.displayName == shown.groupValues[1] }
            assertEquals("Total ${shown.groupValues[2]}", row.handDescription)
            seen++
        }
        assertTrue(seen > 0)
    }

    @Test
    fun whatCoiffeurCountsAddsUp() {
        val sums = lines("coiffeur-jass", 1L..6L).mapNotNull { Regex("""(\d+) points count (\d+) × (\d+) = (\d+)""").find(it) }
        assertTrue(sums.isNotEmpty())
        for (m in sums) m.groupValues.drop(1).map { it.toInt() }.let { (raw, tens, times, k) ->
            assertEquals(raw / 10, tens)
            assertEquals(tens * times, k)
        }
    }

    @Test
    fun whoKnowsTheLawHasNoCardThatDidNotFit() {
        for (view in views("pattern-prophet", 1L..3L)) for (row in view.visibleSeatCards)
            if (row.statusNote == "Did not fit") assertTrue(row.cards.isNotEmpty())
        assertTrue(views("pattern-prophet", 1L..3L).any { v -> v.visibleSeatCards.any { it.statusNote == "Knows the law" } })
    }

    @Test
    fun theClockShowsHowManyCardsEachHourHasLeft() {
        for (view in views("clockwork-race", 1L..2L)) {
            assertEquals(13, view.tablePiles.size)
            assertFalse(view.statusBanner, ":" in view.statusBanner)
        }
        val first = views("clockwork-race", 1L..1L).first()
        assertEquals("1 · 4 left", first.tablePiles.first().label)
        assertEquals("Center · 4 left", first.tablePiles.last().label)
        val turned = 52 - views("clockwork-race", 1L..1L).last().tablePiles.sumOf { it.label!!.filter { c -> c.isDigit() }.takeLast(1).toInt() }
        assertTrue("$turned", turned >= 4)
    }

    /** The catalog's pack says how the cards are drawn: hearts drawn as cups don't go with words that say hearts. */
    @Test
    fun theCatalogNamesThePackAGameIsPlayedWith() {
        fun suits(deck: String) = DeckSystems.get(deck).buildSinglePack(0, 0).mapTo(HashSet()) { it.suit } - "JOKER"
        for ((id, preset) in presets) {
            val rules = preset.defaultRuleset
            val own = GameRegistry.spec(id)?.deck?.invoke(rules, preset.minPlayers) ?: continue
            // Only the wild card of a pack may go by another name.
            assertTrue("$id: $own", (suits(own) - suits(rules.deckSystemId)).size <= 1)
        }
    }
}
