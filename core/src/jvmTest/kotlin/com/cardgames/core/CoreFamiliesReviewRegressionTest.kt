package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import com.cardgames.core.catalog.CatalogFilter
import com.cardgames.core.catalog.GameNightRecommender
import com.cardgames.core.catalog.GameTimeEstimator
import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.protocol.PausedMatchProtobufCodec
import com.cardgames.core.tutorial.TutorialSessionController
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Regression tests for review fixes in War / Money, Cribbage count-out, Golf snaps and final rounds,
 * Ratscrew exhaustion, and the scoring-hand inspector.
 */
class CoreFamiliesReviewRegressionTest {

    private val registry = DefaultFamilyRegistry.create()
    private var nextId = 10_000

    private fun card(suit: String, rank: Int) = Card(
        id = nextId++,
        deckSystemId = DeckSystemIds.FRENCH_52,
        copyIndex = 0,
        suit = suit,
        rank = rank,
        code = "$rank${suit.first()}",
        displayName = "$rank of $suit"
    )

    private fun rules(presetId: String): Ruleset = familyEngineRules(registry.getPreset(presetId)!!)

    // ---- War / Money ----

    @Test
    fun warKeepsResolvingTiesInsteadOfAwardingSeatZero() {
        fun stack(suit: String, last: Int) = listOf(5, 2, 6, 2, 7, 2, 8, 2, 9, last).map { card(suit, it) }
        val state = WarDealState(
            ruleset = rules("war-battle"),
            seatCount = 2,
            stacks = mapOf(0 to stack("SPADES", 3), 1 to stack("HEARTS", 4))
        )
        val next = WarSubEngine.flipNext(state, 0)
        assertEquals("Seat 1 wins the fifth war with the 4", 20, next.stacks.getValue(1).size)
        assertTrue(next.stacks.getValue(0).isEmpty())
    }

    @Test
    fun warReturnsAnUnresolvedPotToItsOwners() {
        val a = card("SPADES", 5)
        val b = card("HEARTS", 5)
        val state = WarDealState(
            ruleset = rules("war-battle"),
            seatCount = 3,
            stacks = mapOf(0 to listOf(a), 1 to listOf(b), 2 to listOf(card("CLUBS", 2), card("CLUBS", 3)))
        )
        val next = WarSubEngine.flipNext(state, 0)
        assertEquals(listOf(a), next.stacks.getValue(0))
        assertEquals(listOf(b), next.stacks.getValue(1))
    }

    @Test
    fun moneyNeverBuysSpentCourtCardsIntoANumeralStack() {
        val spentKing = card("HEARTS", 13)
        val queen = card("CLUBS", 12)
        val state = WarDealState(
            ruleset = rules("money-floos"),
            seatCount = 2,
            stacks = mapOf(0 to emptyList(), 1 to listOf(card("SPADES", 9))),
            bankCards = mapOf(0 to listOf(queen), 1 to emptyList()),
            centerPile = listOf(spentKing, card("DIAMONDS", 4), card("CLUBS", 6))
        )
        val next = WarSubEngine.flipNext(state, 0)
        assertTrue(next.stacks.getValue(0).none { it.rank in 11..13 })
        assertEquals(2, next.stacks.getValue(0).size)
        assertTrue(spentKing in next.centerPile)
        assertTrue(queen in next.centerPile)
    }

    // ---- Cribbage ----

    @Test
    fun cribbageEndsTheDealWhenAPlayerPegsOut() {
        val five = card("DIAMONDS", 5)
        val state = CribbageDealState(
            ruleset = rules("cribbage"),
            seatCount = 2,
            dealerSeat = 0,
            stage = CribbageStage.PEGGING,
            hands = mapOf(0 to listOf(card("CLUBS", 9)), 1 to listOf(five, card("HEARTS", 2))),
            stock = emptyList(),
            starter = card("SPADES", 8),
            pegPile = listOf(card("CLUBS", 10)),
            pegTotal = 10,
            pegScores = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 1,
            matchScoresBefore = mapOf(0 to 50, 1 to 119),
            matchTarget = 121
        )
        val next = CribbageSubEngine.playOrDiscardCard(state, 1, five)
        assertTrue("Fifteen-two reaches 121 and ends the deal", next.isDealComplete)
        assertEquals(2, next.pegScores[1])
        assertTrue(next.showScores.isEmpty())
    }

    @Test
    fun cribbageShowStopsAtTheFirstSeatToReachTheTarget() {
        val lastCard = card("CLUBS", 2)
        val state = CribbageDealState(
            ruleset = rules("cribbage"),
            seatCount = 2,
            dealerSeat = 0,
            stage = CribbageStage.PEGGING,
            hands = mapOf(0 to emptyList(), 1 to listOf(lastCard)),
            originalFourCardHands = mapOf(
                1 to listOf(card("HEARTS", 10), card("HEARTS", 5), card("CLUBS", 3), card("DIAMONDS", 9)),
                0 to listOf(card("CLUBS", 5), card("DIAMONDS", 5), card("CLUBS", 11), card("DIAMONDS", 12))
            ),
            crib = listOf(card("SPADES", 2), card("SPADES", 3), card("HEARTS", 4), card("DIAMONDS", 7)),
            stock = emptyList(),
            starter = card("SPADES", 5),
            pegScores = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 1,
            matchScoresBefore = mapOf(0 to 120, 1 to 118),
            matchTarget = 121
        )
        val next = CribbageSubEngine.playOrDiscardCard(state, 1, lastCard)
        assertTrue(next.isDealComplete)
        val totals = CribbageSubEngine.totalDealScores(next)
        assertTrue("Non-dealer counts first and reaches 121", 118 + totals.getValue(1) >= 121)
        assertTrue("Dealer's hand is never counted once the match is decided", 120 + totals.getValue(0) < 121)
    }

    // ---- Golf ----

    private fun golfState(grid0: List<Card>, discardTop: Card, revealed: Set<Int>, stock: List<Card>): GolfDealState =
        GolfDealState(
            ruleset = rules("golf-grid"),
            seatCount = 2,
            rows = 2,
            cols = 3,
            grids = mapOf(0 to grid0, 1 to listOf(2, 3, 4, 5, 6, 7).map { card("CLUBS", it) }),
            revealedSlots = mapOf(0 to revealed, 1 to setOf(0, 1)),
            stock = stock,
            discardPile = listOf(discardTop),
            activeSeatIndex = 0
        )

    @Test
    fun golfSnapKeepsIntactColumnsCancelling() {
        // Rows [8, 4, 3] / [8, 5, 6]: snapping the 6 leaves the 8s cancelling: 0 + (4 + 5) + 3 = 12.
        val grid = listOf(8, 4, 3, 8, 5, 6).map { card("HEARTS", it) }
        val state = golfState(grid, card("SPADES", 6), setOf(0, 1, 5), listOf(card("DIAMONDS", 9), card("DIAMONDS", 10)))
        val next = MemoryGridEngine.applySnapDiscard(state, 0, 5)
        assertEquals(12, MemoryGridEngine.scoreGolfDeal(next).getValue(0))
    }

    @Test
    fun golfSnapThatRevealsTheWholeGridStartsTheFinalRound() {
        val grid = listOf(8, 4, 3, 8, 5, 6).map { card("HEARTS", it) }
        val state = golfState(grid, card("SPADES", 6), setOf(0, 1, 2, 3, 4), listOf(card("DIAMONDS", 9), card("DIAMONDS", 10)))
        val next = MemoryGridEngine.applySnapDiscard(state, 0, 5)
        assertEquals(0, next.finalRoundTriggerSeat)
        assertFalse(next.isDealComplete)
    }

    @Test
    fun golfLastStockCardRevealingTheLastSlotKeepsTheFinalTurns() {
        val grid = listOf(8, 4, 3, 8, 5, 6).map { card("HEARTS", it) }
        val state = golfState(grid, card("SPADES", 2), setOf(0, 1, 2, 3, 4), listOf(card("DIAMONDS", 9)))
        val afterSeat0 = MemoryGridEngine.swapGridSlot(state, 0, 5, takeDiscard = false)
        assertFalse("Seat 1 still gets its final turn", afterSeat0.isDealComplete)
        assertEquals(1, afterSeat0.finalTurnsLeft)
        val afterSeat1 = MemoryGridEngine.swapGridSlot(afterSeat0, 1, 2, takeDiscard = false)
        assertTrue(afterSeat1.isDealComplete)
    }

    // ---- Ratscrew ----

    private fun ratscrew(stacks: Map<Int, List<Card>>) =
        RealTimeReflexEngine.createRatscrewDeal(rules("egyptian-ratscrew"), stacks.size, preShuffledCards = listOf(card("CLUBS", 2)))
            .copy(stacks = stacks, centerPile = emptyList(), activeSeatIndex = 0)

    @Test
    fun ratscrewGivesThePileToTheLastFlipperWhenEveryStackEmpties() {
        var st = ratscrew(mapOf(0 to listOf(card("CLUBS", 7), card("HEARTS", 7)), 1 to listOf(card("SPADES", 5), card("DIAMONDS", 9))))
        st = RealTimeReflexEngine.flipCard(st, 0)
        st = RealTimeReflexEngine.flipCard(st, 1)
        st = RealTimeReflexEngine.flipCard(st, 0)
        assertNull("Sandwich slap window stays open", st.winnerSeat)
        st = RealTimeReflexEngine.flipCard(st, 1)
        assertEquals(1, st.winnerSeat)
        assertEquals(4, st.stacks.getValue(1).size)
    }

    @Test
    fun ratscrewTributeEndsWhenTheDefenderRunsOut() {
        var st = ratscrew(
            mapOf(
                0 to listOf(card("CLUBS", 12), card("CLUBS", 3)),
                1 to listOf(card("HEARTS", 5)),
                2 to listOf(card("SPADES", 13), card("SPADES", 4))
            )
        )
        st = RealTimeReflexEngine.flipCard(st, 0)
        assertEquals(1, st.activeSeatIndex)
        st = RealTimeReflexEngine.flipCard(st, 1)
        assertNull(st.challengeOwnerSeat)
        assertEquals(0, st.activeSeatIndex)
        assertEquals(3, st.stacks.getValue(0).size)
        assertTrue(st.centerPile.isEmpty())
    }

    @Test
    fun ratscrewFalseSlapThatExhaustsTheResponderResolvesTheChallenge() {
        var st = ratscrew(mapOf(0 to listOf(card("CLUBS", 12), card("CLUBS", 3)), 1 to listOf(card("HEARTS", 4))))
        st = RealTimeReflexEngine.flipCard(st, 0)
        val (after, valid) = RealTimeReflexEngine.applySlap(st, 1)
        assertFalse(valid)
        assertNull(after.challengeOwnerSeat)
        assertEquals(0, after.winnerSeat)
        assertEquals(3, after.stacks.getValue(0).size)
    }

    // ---- Scoring-hand inspector ----

    @Test
    fun inspectorScoresACompleteGolfGridByColumns() {
        val preset = registry.getPreset("golf-grid")!!
        val grid = listOf(card("HEARTS", 9), card("HEARTS", 13), card("HEARTS", 2), card("CLUBS", 9), card("CLUBS", 13), card("CLUBS", 3))
        val inspection = ScoringHandInspector.inspect("Grid", grid, preset = preset, ruleset = preset.defaultRuleset)
        assertTrue(inspection.entries.any { it.title == "Grid Score: 5 pts" })
    }

    @Test
    fun inspectorReadsWhiskyPokerHandsAsPokerHands() {
        val preset = registry.getPreset("whisky-poker")!!
        val hand = listOf(card("HEARTS", 14), card("HEARTS", 13), card("HEARTS", 10), card("CLUBS", 2), card("CLUBS", 3))
        val inspection = ScoringHandInspector.inspect("Hand", hand, preset = preset, ruleset = preset.defaultRuleset)
        assertTrue(inspection.entries.any { it.title.startsWith("Best Poker Hand") })
        assertTrue(inspection.entries.none { it.title.startsWith("Thirty-One") })
    }

    @Test
    fun inspectorOnlyShowsMarriagesInMarriageGames() {
        val hand = listOf(card("HEARTS", 13), card("HEARTS", 12))
        val spades = registry.getPreset("spades")!!
        assertTrue(ScoringHandInspector.inspect("Hand", hand, preset = spades, ruleset = spades.defaultRuleset)
            .entries.none { it.title.startsWith("Marriage") })
        val pinochle = registry.getPreset("pinochle")!!
        assertTrue(ScoringHandInspector.inspect("Hand", hand, preset = pinochle, ruleset = pinochle.defaultRuleset)
            .entries.any { it.title.startsWith("Marriage") })
    }

    @Test
    fun inspectorIgnoresPeggedCardsInTheCribbageShowPreview() {
        val preset = registry.getPreset("cribbage")!!
        val hand = listOf(card("CLUBS", 9), card("HEARTS", 2), card("SPADES", 13), card("DIAMONDS", 4))
        val starter = card("CLUBS", 3)
        val pegged = card("DIAMONDS", 6)
        val withPegged = ScoringHandInspector.inspect("Hand", hand, listOf(starter, pegged), preset, preset.defaultRuleset)
        val starterOnly = ScoringHandInspector.inspect("Hand", hand, listOf(starter), preset, preset.defaultRuleset)
        assertEquals(starterOnly.entries.first().title, withPegged.entries.first().title)
    }

    @Test
    fun inspectorShowsStraightCardsForAStraight() {
        val preset = registry.getPreset("texas-holdem")!!
        val hole = listOf(card("SPADES", 14), card("DIAMONDS", 13))
        val board = listOf(card("CLUBS", 2), card("HEARTS", 3), card("SPADES", 4), card("DIAMONDS", 5), card("CLUBS", 6))
        val inspection = ScoringHandInspector.inspect("Hand", hole, board, preset, preset.defaultRuleset)
        val straight = inspection.entries.first { it.title.contains("Straight") && it.title.startsWith("Best") }
        assertEquals(setOf(2, 3, 4, 5, 6), straight.cards.map { it.rank }.toSet())
    }

    // ---- Storage ----

    @Test
    fun spadesBagCountsSurvivePauseAndResume() {
        val preset = registry.getPreset("spades")!!
        val seats = (0 until 4).map { Seat(it, "peer-$it", "P$it", isAi = it > 0) }
        val original = TableMatchController("bags", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, Random(7))
        val paused = original.exportPausedSnapshot(nowMs = 1L).copy(spadesBagsByTeam = mapOf(0 to 9, 1 to 2))
        val decoded = PausedMatchProtobufCodec.decodeList(PausedMatchProtobufCodec.encodeList(listOf(paused))).single()
        assertEquals(mapOf(0 to 9, 1 to 2), decoded.spadesBagsByTeam)
        val restored = TableMatchController.fromPausedSnapshot(decoded, preset, preset.defaultRuleset)
        assertEquals(mapOf(0 to 9, 1 to 2), restored.exportPausedSnapshot(nowMs = 2L).spadesBagsByTeam)
    }

    // ---- Tutorial coach ----

    @Test
    fun tutorialCountsStepsReachedByGoingBack() {
        val session = TutorialSessionController(registry.getPreset("hearts")!!)
        session.jumpToStep(2)
        assertTrue(session.previousStep())
        assertEquals(3, session.completedStepsCount)
    }

    private fun coachHintFor(presetId: String, seatCount: Int, onMyTurn: Boolean = false): String {
        val preset = registry.getPreset(presetId)!!
        val seats = (0 until seatCount).map { Seat(it, "peer-$it", "P$it", isAi = it > 0) }
        val ctrl = TableMatchController("coach-$presetId", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, Random(3))
        if (onMyTurn) ctrl.stepAllPendingAiTurns()
        return TutorialSessionController.generateLiveCoachHint(ctrl.snapshot(0))
    }

    @Test
    fun tutorialCoachGivesPassingAdviceDuringHeartsPassing() {
        val hint = coachHintFor("hearts", 4, onMyTurn = true)
        assertTrue(hint, hint.contains("pass", ignoreCase = true))
        assertFalse(hint, hint.contains("lead", ignoreCase = true))
    }

    @Test
    fun tutorialCoachDoesNotDescribeNinetyNineForCribbage() {
        val hint = coachHintFor("cribbage", 2)
        assertFalse(hint, hint.contains("running total"))
    }

    // ---- Shedding / Bluffing / Deck / Catalog ----

    @Test
    fun guanDanRecognizesConsecutivePairs() {
        val ruleset = rules("guan-dan")
        val tube = listOf(5, 5, 6, 6, 7, 7).mapIndexed { i, r -> card(if (i % 2 == 0) "HEARTS" else "CLUBS", r) }
        val combo = SheddingClimbingEngine.classifyCombo(tube, ruleset, revolution = false)
        assertEquals(ComboKind.CONSECUTIVE_PAIRS, combo?.kind)
        val higher = listOf(6, 6, 7, 7, 8, 8).mapIndexed { i, r -> card(if (i % 2 == 0) "SPADES" else "DIAMONDS", r) }
        val higherCombo = SheddingClimbingEngine.classifyCombo(higher, ruleset, revolution = false)!!
        assertTrue(SheddingClimbingEngine.canBeatClimbingPlay(higherCombo, combo, ruleset))
        assertFalse(SheddingClimbingEngine.canBeatClimbingPlay(combo!!, higherCombo, ruleset))
    }

    @Test
    fun cheatDealBurnsADealtQuartetAndThatSeatWinsOutright() {
        val quartet = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS").map { card(it, 9) }
        val others = listOf(card("SPADES", 2), card("HEARTS", 3), card("DIAMONDS", 4), card("CLUBS", 5))
        // Two seats, interleaved deal: seat 0 gets the four 9s.
        val shuffled = quartet.zip(others).flatMap { (a, b) -> listOf(a, b) }
        val deal = BluffingSocialEngine.createCheatDeal(rules("cheat"), 2, shuffled)
        assertTrue(deal.hands.getValue(0).isEmpty())
        assertEquals(0, deal.winnerSeat)
    }

    @Test
    fun customSuitSubsetKeepsEachNativeSuitInventory() {
        val deck = DeckScaler.buildScaledDeck(
            deckSystemId = DeckSystemIds.TAROCK_54,
            seatCount = 4,
            cardsPerSeat = 1,
            customSuits = listOf("SPADES", "HEARTS", "DIAMONDS")
        ).cards
        val native = DeckSystems.get(DeckSystemIds.TAROCK_54).buildSinglePack(0, 0)
        for (suit in listOf("SPADES", "HEARTS", "DIAMONDS")) {
            assertEquals(
                native.filter { it.suit == suit }.map { it.rank }.sorted(),
                deck.filter { it.suit == suit && it.copyIndex == 0 }.map { it.rank }.sorted()
            )
        }
    }

    @Test
    fun timeEstimateKeepsAJumpInAdjustmentWithoutAnExplanation() {
        val base = registry.getPreset("color-shift")!!
        val preset = base.copy(defaultRuleset = base.defaultRuleset.withHouseRule("jumpInEnabled", "true"))
        val est = GameTimeEstimator.estimate(preset, preset.defaultRuleset.withHouseRule("jumpInEnabled", "false"))
        assertTrue(est.isAdjusted)
    }

    @Test
    fun timeEstimateReadsDeckCopiesFromHouseRules() {
        // Blackjack's shoe size is a house rule; its lobby override isn't used.
        val preset = registry.getPreset("blackjack")!!
        assertEquals("6", preset.defaultRuleset.houseRules["deckCopies"])
        val est = GameTimeEstimator.estimate(preset, preset.defaultRuleset.withHouseRule("deckCopies", "2"))
        val baseline = GameTimeEstimator.estimate(preset, preset.defaultRuleset)
        assertTrue("Two decks instead of six must shorten the estimate", est.adjustedMaxMinutes < baseline.adjustedMaxMinutes)
    }

    @Test
    fun timeEstimateDoesNotCallAShallowerStackDeep() {
        val preset = registry.getPreset("seven-card-stud")!!
        val shallower = preset.defaultRuleset.copy(startingPlayChips = preset.defaultRuleset.startingPlayChips - 100)
        val est = GameTimeEstimator.estimate(preset, shallower)
        assertTrue(est.adjustedMaxMinutes <= preset.estimatedDuration.maxMinutes)
    }

    @Test
    fun surpriseMeHonorsFavoritesOnly() {
        val pick = GameNightRecommender(registry).surpriseMe(
            filter = CatalogFilter(favoritesOnly = true),
            favoritePresetIds = setOf("hearts")
        )
        assertEquals("hearts", pick?.id)
    }
}
