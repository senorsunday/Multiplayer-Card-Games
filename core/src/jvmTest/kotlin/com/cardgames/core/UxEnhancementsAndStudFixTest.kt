package com.cardgames.core

import com.cardgames.core.catalog.CardGameGlossary
import com.cardgames.core.catalog.CatalogBrowser
import com.cardgames.core.catalog.CatalogFilter
import com.cardgames.core.catalog.GlossaryLinksAndVisuals
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.TableCalloutCatalog
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.PokerAction
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.HouseRuleGrouper
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.table.QuickCallout
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Verifies Issues #33–#41: fast cached search, custom name search, glossary game links & visuals,
 * grouped house rules with named toggle buttons, context-aware callouts, visual round history,
 * and 5-Card / 7-Card Stud face-up card dealing & showdown reveals.
 */
class UxEnhancementsAndStudFixTest {

    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun cachedCatalogSearchIsFastAndMatchesCustomGameNames() {
        val browser = CatalogBrowser(registry)
        // Warm index once
        browser.browseWithCounts(CatalogFilter(query = ""))

        val queries = listOf("5", "5-", "5-c", "5-ca", "5-card", "poker", "stud", "rummy", "hearts", "uno")
        val startNs = System.nanoTime()
        repeat(5) {
            for (q in queries) {
                val res = browser.browseWithCounts(CatalogFilter(query = q))
                assertTrue("Expected matches for '$q'", res.cards.isNotEmpty())
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Expected 50 cached browseWithCounts passes to finish quickly (<500ms), took ${elapsedMs}ms", elapsedMs < 500L)

        // Custom game name search (Issue #34)
        val customRes = browser.browse(
            CatalogFilter(
                query = "Grandma's Card Night",
                customNamesByPreset = mapOf("color-shift" to "Grandma's Card Night")
            )
        )
        assertTrue(customRes.any { it.preset.id == "color-shift" })
    }

    @Test
    fun glossaryEntriesHaveValidLinkedGamesAndVisualExamples() {
        for (entry in CardGameGlossary.entries) {
            val linked = GlossaryLinksAndVisuals.linkedPresetsFor(entry.id, registry)
            assertTrue("Glossary entry '${entry.id}' should link to at least 1 valid catalog preset", linked.isNotEmpty())
        }
        val mustHaveVisuals = listOf("trick", "trump", "shoot-the-moon", "bower", "meld", "pure-sequence", "deadwood", "sweep-scopa", "revolution")
        for (termId in mustHaveVisuals) {
            val vis = GlossaryLinksAndVisuals.visualFor(termId)
            assertNotNull("Expected visual card diagram for glossary term '$termId'", vis)
            assertTrue("Expected >= 2 example cards for '$termId'", vis!!.cards.size >= 2)
        }
    }

    @Test
    fun houseRuleGrouperBuildsNamedToggleButtonGroupsForWildsSlapsAndActions() {
        val poker = registry.getPreset("texas-holdem")!!
        val pokerGroups = HouseRuleGrouper.group(poker.houseRuleSpecs)
        val wildGroup = pokerGroups.firstOrNull { it.id == "wild-cards" }
        assertNotNull("Expected Wild Cards group in Poker", wildGroup)
        assertTrue(wildGroup!!.useNamedToggleButtons)
        assertEquals(
            listOf("Deuces (2s)", "Jokers", "One-Eyed Jacks (J♠ J♥)"),
            wildGroup.specs.map { HouseRuleGrouper.shortButtonLabel(it) }
        )

        val ers = registry.getPreset("egyptian-ratscrew")!!
        val slapGroup = HouseRuleGrouper.group(ers.houseRuleSpecs).firstOrNull { it.id == "slap-patterns" }
        assertNotNull("Expected Slap Patterns group in ERS", slapGroup)
        assertTrue(slapGroup!!.useNamedToggleButtons)
        assertTrue(slapGroup.specs.size >= 5)

        val colorShift = registry.getPreset("color-shift")!!
        val actionGroup = HouseRuleGrouper.group(colorShift.houseRuleSpecs).firstOrNull { it.id == "action-rules" }
        assertNotNull("Expected Special Action Rules group in Shedding", actionGroup)
        assertTrue(actionGroup!!.useNamedToggleButtons)
    }

    @Test
    fun quickChatCalloutsExcludeIrrelevantGameSpecificOptions() {
        val spadesCallouts = TableCalloutCatalog.calloutsFor(registry.getPreset("spades")!!, PlayMode.WEBRTC_P2P)
        assertFalse(QuickCallout.KOI_KOI in spadesCallouts)
        assertFalse(QuickCallout.GIN in spadesCallouts)
        assertFalse(QuickCallout.TRUCO in spadesCallouts)
        assertFalse(QuickCallout.LAST_CARD in spadesCallouts)

        val studCallouts = TableCalloutCatalog.calloutsFor(registry.getPreset("five-card-stud")!!, PlayMode.SOLO_AI)
        assertFalse(QuickCallout.KOI_KOI in studCallouts)
        assertFalse(QuickCallout.GIN in studCallouts)
        assertFalse(QuickCallout.TRUCO in studCallouts)

        assertTrue(QuickCallout.KOI_KOI in TableCalloutCatalog.calloutsFor(registry.getPreset("hanafuda-koi-koi")!!, PlayMode.SOLO_AI))
        assertTrue(QuickCallout.GIN in TableCalloutCatalog.calloutsFor(registry.getPreset("gin-rummy")!!, PlayMode.SOLO_AI))
        assertTrue(QuickCallout.TRUCO in TableCalloutCatalog.calloutsFor(registry.getPreset("truco")!!, PlayMode.SOLO_AI))
        assertTrue(QuickCallout.LAST_CARD in TableCalloutCatalog.calloutsFor(registry.getPreset("color-shift")!!, PlayMode.SOLO_AI))
    }

    @Test
    fun fiveCardStudAndSevenCardStudDealUpCardsAcrossStreetsAndRevealShowdownHands() {
        // 1. Direct engine check: 5-Card Stud (1 down + 4 up across 4 betting streets = 5 total cards)
        val stud5 = registry.getPreset("five-card-stud")!!
        val deck52 = DeckSystems.get(stud5.defaultRuleset.deckSystemId).buildSinglePack(0, 0).shuffled(Random(7))
        var st5 = PokerVyingEngine.createPokerDeal(
            ruleset = stud5.defaultRuleset,
            seatStacks = mapOf(0 to 1000L, 1 to 1000L, 2 to 1000L),
            shuffledCards = deck52,
            dealerSeatIndex = 0
        )
        // Initial deal: 1 hole card + 1 face-up door card per seat!
        for (s in 0..2) {
            assertEquals("5-Card Stud starts with 1 hole card", 1, st5.seats.getValue(s).holeCards.size)
            assertEquals("5-Card Stud starts with 1 face-up door card", 1, st5.seats.getValue(s).upCards.size)
        }
        // Check/call through every street to showdown
        var guard = 0
        while (!st5.dealComplete && guard++ < 40) {
            val actSeat = st5.activeSeatIndex
            val toCall = st5.currentBet - st5.seats.getValue(actSeat).committedThisStreet
            st5 = PokerVyingEngine.applyAction(st5, actSeat, if (toCall > 0L) PokerAction.Call else PokerAction.Check)
        }
        assertTrue("5-Card Stud should reach showdown", st5.dealComplete)
        for (s in 0..2) {
            assertEquals("5-Card Stud ends with 1 hole card", 1, st5.seats.getValue(s).holeCards.size)
            assertEquals("5-Card Stud ends with 4 face-up cards", 4, st5.seats.getValue(s).upCards.size)
        }

        // 2. Direct engine check: 7-Card Stud (2 down + 1 up initially -> 3 down + 4 up at showdown = 7 total)
        val stud7 = registry.getPreset("seven-card-stud")!!
        var st7 = PokerVyingEngine.createPokerDeal(
            ruleset = stud7.defaultRuleset,
            seatStacks = mapOf(0 to 1000L, 1 to 1000L),
            shuffledCards = deck52,
            dealerSeatIndex = 0
        )
        for (s in 0..1) {
            assertEquals("7-Card Stud starts with 2 hole cards", 2, st7.seats.getValue(s).holeCards.size)
            assertEquals("7-Card Stud starts with 1 door up-card", 1, st7.seats.getValue(s).upCards.size)
        }
        guard = 0
        while (!st7.dealComplete && guard++ < 40) {
            val actSeat = st7.activeSeatIndex
            val toCall = st7.currentBet - st7.seats.getValue(actSeat).committedThisStreet
            st7 = PokerVyingEngine.applyAction(st7, actSeat, if (toCall > 0L) PokerAction.Call else PokerAction.Check)
        }
        assertTrue(st7.dealComplete)
        for (s in 0..1) {
            assertEquals("7-Card Stud ends with 3 hole cards", 3, st7.seats.getValue(s).holeCards.size)
            assertEquals("7-Card Stud ends with 4 face-up cards", 4, st7.seats.getValue(s).upCards.size)
        }

        // 3. Controller integration check: TableUiSnapshot exposes visibleSeatCards & DealSummary reveals showdown hands!
        val seats = (0..2).map { Seat(it, "ai-$it", "Player ${it + 1}", isAi = true, aiDifficultyTier = 6, aiRunnerPeerId = "local") }
        val controller = TableMatchController(
            matchId = "stud5-ui-test",
            preset = stud5,
            ruleset = stud5.defaultRuleset,
            playMode = PlayMode.SOLO_AI,
            seats = seats,
            rng = Random(123)
        )
        val initialSnap = controller.snapshot(0)
        assertEquals(3, initialSnap.visibleSeatCards.size)
        assertTrue("Every seat should display its door up-card on the table", initialSnap.visibleSeatCards.all { it.cards.size == 1 })
        assertTrue("Status banner should identify 2nd Street", initialSnap.statusBanner.contains("2nd Street"))

        var steps = 0
        while (!controller.snapshot(0).dealComplete && steps++ < 100) {
            controller.stepAiTurnIfNeeded()
        }
        val finalSnap = controller.snapshot(0)
        assertTrue(finalSnap.dealComplete)
        assertNotNull(finalSnap.lastDealSummary)

        // 4. Guaranteed showdown: three humans always call or check, except seat 2 which folds at its first turn.
        // Non-folded seats must show all 5 cards (1 hole + 4 up); the folded seat shows only its up-card.
        val humanSeats = (0..2).map { Seat(it, "human-$it", "Player ${it + 1}", isAi = false) }
        val showdownCtrl = TableMatchController(
            matchId = "stud5-showdown",
            preset = stud5,
            ruleset = stud5.defaultRuleset,
            playMode = PlayMode.PASS_AND_PLAY,
            seats = humanSeats,
            rng = Random(321)
        )
        val foldingSeat = 2
        var showdownSteps = 0
        while (!showdownCtrl.isDealComplete() && showdownSteps++ < 100) {
            val active = showdownCtrl.snapshot(0).activeSeatIndex
            val ids = showdownCtrl.snapshot(active, forceViewerSeat = true).actionButtons.map { it.id }
            val action = when {
                active == foldingSeat -> "FOLD"
                "CALL" in ids -> "CALL"
                else -> "CHECK"
            }
            assertTrue("Seat $active action $action must succeed (buttons=$ids)", showdownCtrl.triggerAction(active, action))
        }
        assertTrue(showdownCtrl.isDealComplete())
        val showdownRows = requireNotNull(showdownCtrl.snapshot(0).lastDealSummary).rows.associateBy { it.seatIndex }
        assertEquals(setOf(0, 1, 2), showdownRows.keys)
        for (seat in listOf(0, 1)) {
            val row = showdownRows.getValue(seat)
            assertEquals("Showdown seat $seat must reveal its whole 5-card hand", 5, row.revealedCards.size)
            assertEquals(5, row.revealedCards.distinct().size)
            assertFalse(row.handDescription.orEmpty().startsWith("Folded"))
        }
        val foldedRow = showdownRows.getValue(foldingSeat)
        assertEquals("Folded seat shows only its door up-card, never its hole card", 1, foldedRow.revealedCards.size)
        assertTrue(foldedRow.handDescription.orEmpty().startsWith("Folded"))
    }

    @Test
    fun trickTakingSnapshotRetainsLastCompletedTrickVisually() {
        val hearts = registry.getPreset("hearts")!!
        val seats = (0..3).map { Seat(it, "ai-$it", "Seat ${it + 1}", isAi = true, aiDifficultyTier = 6, aiRunnerPeerId = "local") }
        val controller = TableMatchController(
            matchId = "hearts-last-trick",
            preset = hearts,
            ruleset = hearts.defaultRuleset,
            playMode = PlayMode.SOLO_AI,
            seats = seats,
            rng = Random(99)
        )
        // Complete Deal #1 Hearts 3-card passing phase first, then drive 4 plays = 1 complete trick
        var passSteps = 0
        while (controller.currentPhase() == com.cardgames.core.engine.TablePhase.PASSING) {
            assertTrue("Four seats must finish passing within four steps", passSteps++ < 4)
            assertTrue("Passing step must succeed", controller.stepAiTurnIfNeeded())
        }
        assertEquals(com.cardgames.core.engine.TablePhase.PLAYING, controller.currentPhase())
        repeat(4) { assertTrue("Trick play must succeed", controller.stepAiTurnIfNeeded()) }
        val snap = controller.snapshot(0)
        assertEquals("Expected 4 cards in lastCompletedTrickCards after Trick #1", 4, snap.lastCompletedTrickCards.size)
        assertNotNull(snap.lastCompletedTrickLabel)
        assertTrue(snap.lastCompletedTrickLabel!!.contains("wins the trick"))
    }
}
