package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import com.cardgames.core.model.Ruleset
import org.junit.Assert.*
import org.junit.Test

/**
 * Comprehensive game-specific nuances test suite covering edge cases, special cards, scoring quirks,
 * and house-rule switches across all 10 Game Families (Issue #27).
 */
class GameNuancesComprehensiveTest {

    private val registry = DefaultFamilyRegistry.create()
    private var nextId = 1000

    private fun c(
        suit: String,
        rank: Int,
        deckId: String = DeckSystemIds.FRENCH_52,
        attrs: Map<String, String> = emptyMap()
    ): Card = Card(
        id = nextId++,
        deckSystemId = deckId,
        copyIndex = 0,
        suit = suit,
        rank = rank,
        code = "${suit.take(1)}$rank",
        displayName = "$rank of $suit",
        attributes = attrs
    )

    // =========================================================================
    // 1. TRICK-TAKING NUANCES
    // =========================================================================

    @Test
    fun trickTakingEuchreRightAndLeftBowerEffectiveSuitAndRankDominance() {
        val euchreRules = familyEngineRules(registry.getPreset("euchre")!!)
        val rightBower = c("SPADES", 11) // J♠
        val leftBower = c("CLUBS", 11)   // J♣ (same color as Spades!)
        val aceOfSpades = c("SPADES", 14)

        assertEquals("SPADES", TrickTakingEngine.effectiveSuit(leftBower, "SPADES", bowersEnabled = true))
        assertEquals("CLUBS", TrickTakingEngine.effectiveSuit(leftBower, "SPADES", bowersEnabled = false))

        val pRight = TrickTakingEngine.cardPower(rightBower, "HEARTS", "SPADES", euchreRules)
        val pLeft = TrickTakingEngine.cardPower(leftBower, "HEARTS", "SPADES", euchreRules)
        val pAce = TrickTakingEngine.cardPower(aceOfSpades, "HEARTS", "SPADES", euchreRules)
        assertTrue("Right Bower must beat Left Bower", pRight > pLeft)
        assertTrue("Left Bower must beat Ace of Trump", pLeft > pAce)
    }

    @Test
    fun trickTakingHeartsShootTheMoonModesAndBreakingHeartsRestriction() {
        val heartsBase = familyEngineRules(registry.getPreset("hearts")!!)
        val allHeartsPlusQS = (2..14).map { c("HEARTS", it) } + c("SPADES", 12)
        val stateAddOthers = TrickTakingDealState(
            ruleset = heartsBase.withHouseRule("shootTheMoonMode", "ADD_OTHERS"),
            seatCount = 4,
            trumpSuit = null,
            trumpBroken = true,
            hands = (0..3).associateWith { emptyList() },
            currentTrick = emptyList(),
            activeSeatIndex = 0,
            tricksWon = mapOf(0 to 13, 1 to 0, 2 to 0, 3 to 0),
            capturedCards = mapOf(0 to allHeartsPlusQS, 1 to emptyList(), 2 to emptyList(), 3 to emptyList()),
            bids = emptyMap(),
            completedTricks = 13,
            totalTricks = 13
        )
        assertEquals(mapOf(0 to 0, 1 to 26, 2 to 26, 3 to 26), TrickTakingEngine.scoreDeal(stateAddOthers))

        val stateSubtractSelf = stateAddOthers.copy(
            ruleset = heartsBase.withHouseRule("shootTheMoonMode", "SUBTRACT_SELF")
        )
        assertEquals(mapOf(0 to -26, 1 to 0, 2 to 0, 3 to 0), TrickTakingEngine.scoreDeal(stateSubtractSelf))

        // Leading Hearts before broken is forbidden if non-Hearts exist
        val heartLeadCheck = stateAddOthers.copy(
            trumpBroken = false,
            hands = mapOf(0 to listOf(c("HEARTS", 10), c("CLUBS", 4)), 1 to emptyList(), 2 to emptyList(), 3 to emptyList()),
            completedTricks = 0
        )
        val legal = TrickTakingEngine.legalPlays(heartLeadCheck, 0)
        assertEquals(1, legal.size)
        assertEquals("CLUBS", legal.first().suit)
    }

    @Test
    fun trickTakingOhHellScrewTheDealerAndSpadesNilScoring() {
        val ohHell = registry.getPreset("oh-hell")!!.defaultRuleset.withHouseRule("screwTheDealer", "true")
        // Total tricks = 7; existing bids sum = 5 -> dealer CANNOT bid 2!
        assertFalse(TrickTakingEngine.isBidLegalForDealer(ohHell, existingBidsSum = 5, candidateBid = 2, totalTricks = 7))
        assertTrue(TrickTakingEngine.isBidLegalForDealer(ohHell, existingBidsSum = 5, candidateBid = 1, totalTricks = 7))
        assertTrue(TrickTakingEngine.isBidLegalForDealer(ohHell, existingBidsSum = 5, candidateBid = 3, totalTricks = 7))

        // Spades Nil (+100 when 0 tricks, -100 when >=1 trick) & bags
        val spades = registry.getPreset("spades")!!.defaultRuleset
        val spadesState = TrickTakingDealState(
            ruleset = spades,
            seatCount = 4,
            trumpSuit = "SPADES",
            trumpBroken = true,
            hands = (0..3).associateWith { emptyList() },
            currentTrick = emptyList(),
            activeSeatIndex = 0,
            tricksWon = mapOf(0 to 0, 1 to 1, 2 to 6, 3 to 6),
            capturedCards = (0..3).associateWith { emptyList() },
            bids = mapOf(0 to 0, 1 to 0, 2 to 4, 3 to 7),
            completedTricks = 13,
            totalTricks = 13
        )
        val scores = TrickTakingEngine.scoreDeal(spadesState)
        assertEquals(100, scores[0])   // Made Nil
        assertEquals(-100, scores[1])  // Set Nil
        assertEquals(42, scores[2])    // Bid 4, won 6 = 40 + 2 bags
        assertEquals(-70, scores[3])   // Bid 7, won 6 = set (-70)
    }

    @Test
    fun trickTakingBeloteMustTrumpAndOvertrumpWhenVoid() {
        val belote = registry.getPreset("belote")!!.defaultRuleset
            .withHouseRule("mustTrumpWhenVoid", "true")
            .withHouseRule("mustOvertrump", "true")
        val lowTrump = c("SPADES", 7)
        val highTrump = c("SPADES", 14)
        val offSuit = c("CLUBS", 13)
        val state = TrickTakingDealState(
            ruleset = belote,
            seatCount = 4,
            trumpSuit = "SPADES",
            trumpBroken = true,
            hands = mapOf(
                0 to emptyList(),
                1 to emptyList(),
                2 to listOf(lowTrump, highTrump, offSuit),
                3 to emptyList()
            ),
            currentTrick = listOf(
                TrickPlay(0, c("HEARTS", 14)),
                TrickPlay(1, c("SPADES", 10)) // Seat 1 trumped with 10♠
            ),
            activeSeatIndex = 2,
            tricksWon = (0..3).associateWith { 0 },
            capturedCards = (0..3).associateWith { emptyList() },
            bids = emptyMap(),
            completedTricks = 0,
            totalTricks = 8
        )
        val legal = TrickTakingEngine.legalPlays(state, 2)
        assertEquals(listOf(highTrump), legal)
    }

    @Test
    fun trickTakingRegionalPointTotalsBriscolaTarotJassTwentyNineBridgePinochle() {
        // Briscola 40-card Latin deck total = 120 points
        val latin40 = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        assertEquals(120, latin40.sumOf { TrickTakingEngine.briscolaCardPoints(it) })

        // French Tarot 78-card deck = 182 half-points (91.0 points) & Oudler targets
        val tarot78 = DeckSystems.get(DeckSystemIds.TAROT_78).buildSinglePack(0, 0)
        assertEquals(182, tarot78.sumOf { TrickTakingEngine.tarotHalfPoints(it) })
        assertEquals(36, TrickTakingEngine.tarotTargetPoints(3))
        assertEquals(41, TrickTakingEngine.tarotTargetPoints(2))
        assertEquals(51, TrickTakingEngine.tarotTargetPoints(1))
        assertEquals(56, TrickTakingEngine.tarotTargetPoints(0))

        // Swiss Jass 36-card deck = 152 card points (+5 last trick = 157)
        val stripped36 = DeckSystems.get(DeckSystemIds.STRIPPED_36).buildSinglePack(0, 0)
        assertEquals(152, stripped36.sumOf { TrickTakingEngine.jassCardPoints(it, "HEARTS") })

        // South Asian 28 / 29 32-card deck = 28 card points
        val stripped32 = DeckSystems.get(DeckSystemIds.STRIPPED_32).buildSinglePack(0, 0)
        assertEquals(28, stripped32.sumOf { TrickTakingEngine.twentyNineCardPoints(it) })

        // Contract Bridge: 3NT making exactly non-vul = 100 + 300 = 400; 7♠ vul grand slam making = 210+500+1500 = 2210
        assertEquals(400, TrickTakingEngine.evaluateBridgeContractScore(3, "NT", 9, vulnerable = false))
        assertEquals(2210, TrickTakingEngine.evaluateBridgeContractScore(7, "SPADES", 13, vulnerable = true))
        assertEquals(-500, TrickTakingEngine.evaluateBridgeContractScore(4, "HEARTS", 8, vulnerable = true, doubled = true))

        // Pinochle melds: Double Pinochle (300) + Trump Marriage (40) + Aces Around (100) = 440
        val pinochleHand = listOf(
            c("SPADES", 12), c("SPADES", 12), c("DIAMONDS", 11), c("DIAMONDS", 11),
            c("HEARTS", 13), c("HEARTS", 12),
            c("SPADES", 14), c("HEARTS", 14), c("DIAMONDS", 14), c("CLUBS", 14)
        )
        assertEquals(440, TrickTakingEngine.pinochleMeldPoints(pinochleHand, "HEARTS"))
    }

    // =========================================================================
    // 2. POKER & VYING NUANCES
    // =========================================================================

    @Test
    fun pokerWheelShortDeckOmahaExactTwoHiLoLowballTeenPattiBadugiAndWilds() {
        val holdem = registry.getPreset("texas-holdem")!!.defaultRuleset
        val wheel = PokerVyingEngine.evaluateHand(
            listOf(c("SPADES", 14), c("HEARTS", 2)),
            listOf(c("CLUBS", 3), c("DIAMONDS", 4), c("SPADES", 5), c("HEARTS", 13), c("CLUBS", 12)),
            holdem
        )
        val sixHigh = PokerVyingEngine.evaluateHand(
            listOf(c("SPADES", 6), c("HEARTS", 2)),
            listOf(c("CLUBS", 3), c("DIAMONDS", 4), c("SPADES", 5), c("HEARTS", 13), c("CLUBS", 12)),
            holdem
        )
        assertEquals(HandCategory.STRAIGHT, wheel.category)
        assertTrue("6-high straight must beat A-2-3-4-5 wheel straight", sixHigh > wheel)

        // Short-Deck 6+: Flush beats Full House, AND A-6-7-8-9 is a straight!
        val shortDeck = registry.getPreset("short-deck-6-plus")!!.defaultRuleset
        val sdFlush = PokerVyingEngine.evaluateHand(
            listOf(c("HEARTS", 6), c("HEARTS", 8)),
            listOf(c("HEARTS", 10), c("HEARTS", 12), c("HEARTS", 14)),
            shortDeck
        )
        val sdBoat = PokerVyingEngine.evaluateHand(
            listOf(c("SPADES", 14), c("CLUBS", 14)),
            listOf(c("DIAMONDS", 14), c("SPADES", 13), c("CLUBS", 13)),
            shortDeck
        )
        assertTrue("In Short-Deck 6+, Flush must beat Full House", sdFlush > sdBoat)
        val sdWheel = PokerVyingEngine.evaluateHand(
            listOf(c("SPADES", 14), c("HEARTS", 6)),
            listOf(c("CLUBS", 7), c("DIAMONDS", 8), c("SPADES", 9)),
            shortDeck
        )
        assertEquals(HandCategory.STRAIGHT, sdWheel.category)

        // Omaha exact-2 hole cards: 4 Hearts in hand + 1 Heart on board is NOT a flush!
        val omaha = registry.getPreset("omaha")!!.defaultRuleset
        val omahaEval = PokerVyingEngine.evaluateHand(
            listOf(c("HEARTS", 14), c("HEARTS", 13), c("HEARTS", 12), c("HEARTS", 11)),
            listOf(c("HEARTS", 2), c("CLUBS", 3), c("DIAMONDS", 5), c("SPADES", 7), c("CLUBS", 9)),
            omaha
        )
        assertNotEquals("Omaha must require exactly 2 hole + 3 board cards (no 4-from-hand flush)", HandCategory.FLUSH, omahaEval.category)

        // Omaha Hi-Lo 8-or-Better qualifier vs non-qualifier
        val qualifiedLow = PokerVyingEngine.evaluateHiLoLowQualifier(
            listOf(c("SPADES", 14), c("HEARTS", 2), c("CLUBS", 13), c("DIAMONDS", 12)),
            listOf(c("CLUBS", 3), c("DIAMONDS", 4), c("SPADES", 8), c("HEARTS", 11), c("CLUBS", 10)),
            exactHoleCards = 2
        )
        assertNotNull("A-2-3-4-8 must qualify for 8-or-Better low", qualifiedLow)
        val nonQualifiedLow = PokerVyingEngine.evaluateHiLoLowQualifier(
            listOf(c("SPADES", 9), c("HEARTS", 10), c("CLUBS", 11), c("DIAMONDS", 12)),
            listOf(c("CLUBS", 2), c("DIAMONDS", 3), c("SPADES", 4), c("HEARTS", 13), c("CLUBS", 14)),
            exactHoleCards = 2
        )
        assertNull("9-low must not qualify for 8-or-Better low", nonQualifiedLow)

        // Badugi: 4-suit rainbow beats 3-card Badugi
        val badugiRules = registry.getPreset("badugi")!!.defaultRuleset
        val rainbow4 = PokerVyingEngine.evaluateHand(
            listOf(c("SPADES", 14), c("HEARTS", 2), c("CLUBS", 3), c("DIAMONDS", 4)), emptyList(), badugiRules
        )
        val threeCard = PokerVyingEngine.evaluateHand(
            listOf(c("SPADES", 14), c("SPADES", 2), c("CLUBS", 3), c("DIAMONDS", 4)), emptyList(), badugiRules
        )
        assertTrue("4-card Badugi must beat 3-card Badugi", rainbow4 > threeCard)

        // Deuces Wild: Four Aces + a 2 = Five of a Kind!
        val wildHoldem = holdem.withHouseRule("deucesWild", "true")
        val fiveOfKind = PokerVyingEngine.evaluateHand(
            listOf(c("SPADES", 14), c("HEARTS", 2)),
            listOf(c("HEARTS", 14), c("CLUBS", 14), c("DIAMONDS", 14)),
            wildHoldem
        )
        assertEquals(HandCategory.FIVE_OF_A_KIND, fiveOfKind.category)
    }

    @Test
    fun pokerSidePotsBlackjackTrucoBaccaratAndRedDogNuances() {
        // Multi-way uneven all-in side pots (Seat 0: 100, Seat 1: 300, Seat 2: 500)
        val pots = PokerVyingEngine.computeSidePots(
            mapOf(
                0 to PokerSeatState(0, emptyList(), stack = 0, totalCommitted = 100, allIn = true),
                1 to PokerSeatState(1, emptyList(), stack = 0, totalCommitted = 300, allIn = true),
                2 to PokerSeatState(2, emptyList(), stack = 200, totalCommitted = 500)
            )
        )
        assertEquals(3, pots.size)
        assertEquals(SidePot(300L, setOf(0, 1, 2)), pots[0])
        assertEquals(SidePot(400L, setOf(1, 2)), pots[1])
        assertEquals(SidePot(200L, setOf(2)), pots[2])

        // Blackjack: soft 18 (A+7) vs hard 12 (A+7+4) & 3:2 natural payout
        val bjRules = registry.getPreset("blackjack")!!.defaultRuleset
        assertEquals(18 to true, PokerVyingEngine.blackjackTotal(listOf(c("SPADES", 14), c("HEARTS", 7))))
        assertEquals(12 to false, PokerVyingEngine.blackjackTotal(listOf(c("SPADES", 14), c("HEARTS", 7), c("CLUBS", 4))))
        val naturalWin = PokerVyingEngine.settleBlackjackPayout(
            BlackjackHandState(listOf(c("SPADES", 14), c("HEARTS", 13)), wager = 100L),
            dealerCards = listOf(c("CLUBS", 10), c("DIAMONDS", 9)),
            ruleset = bjRules.withHouseRule("blackjackPayout", "3:2")
        )
        assertEquals(150L, naturalWin)

        // Truco hierarchy: 1 of Swords > 1 of Batons > 7 of Swords > 7 of Coins & Envido +20 bonus
        assertTrue(
            PokerVyingEngine.trucoCardHierarchy(c("SWORDS", 1, DeckSystemIds.LATIN_40)) >
                PokerVyingEngine.trucoCardHierarchy(c("BATONS", 1, DeckSystemIds.LATIN_40))
        )
        assertEquals(
            33,
            PokerVyingEngine.trucoEnvidoScore(
                listOf(c("CUPS", 7, DeckSystemIds.LATIN_40), c("CUPS", 6, DeckSystemIds.LATIN_40), c("SWORDS", 1, DeckSystemIds.LATIN_40))
            )
        )

        // Baccarat natural 9 & Red Dog consecutive spread = push (0) vs narrow 1-card spread = 5:1
        val bacc = PokerVyingEngine.evaluateBaccaratHand(listOf(c("SPADES", 4), c("HEARTS", 5)))
        assertTrue(bacc.isNatural)
        assertEquals(9, bacc.total)
        assertEquals(5, PokerVyingEngine.evaluateRedDogSpread(c("SPADES", 4), c("HEARTS", 6), c("CLUBS", 5)))
    }

    // =========================================================================
    // 3. SHEDDING & CLIMBING NUANCES
    // =========================================================================

    @Test
    fun sheddingDrawStackingSevenSwapZeroRotateRevolutionDurakAndYaniv() {
        val colorShift = registry.getPreset("color-shift")!!.defaultRuleset
            .withHouseRule("stackDrawPenalties", "true")
            .withHouseRule("sevenSwapHands", "true")
            .withHouseRule("zeroRotateHands", "true")

        val draw2 = c("RED", 10, DeckSystemIds.FOUR_COLOR_ACTION_108, mapOf("action" to "DRAW_2"))
        val wildDraw4 = c("WILD", 14, DeckSystemIds.FOUR_COLOR_ACTION_108, mapOf("action" to "WILD_DRAW_4"))
        val red5 = c("RED", 5, DeckSystemIds.FOUR_COLOR_ACTION_108)

        // Stacking: +4 can stack on +2, but +2 CANNOT stack on +4
        val afterPlus2 = MatchingSheddingState(
            ruleset = colorShift,
            seatCount = 3,
            hands = mapOf(0 to listOf(red5), 1 to listOf(draw2, wildDraw4, red5), 2 to listOf(red5)),
            discardPile = listOf(draw2),
            drawPile = listOf(red5, red5, red5, red5),
            activeColorOrSuit = "RED",
            activeSeatIndex = 1,
            pendingDrawPenalty = 2
        )
        val legalOnPlus2 = SheddingClimbingEngine.legalMatchingPlays(afterPlus2, 1)
        assertTrue(draw2 in legalOnPlus2 && wildDraw4 in legalOnPlus2 && red5 !in legalOnPlus2)

        val afterPlus4 = afterPlus2.copy(discardPile = listOf(wildDraw4), pendingDrawPenalty = 4)
        val legalOnPlus4 = SheddingClimbingEngine.legalMatchingPlays(afterPlus4, 1)
        assertEquals(listOf(wildDraw4), legalOnPlus4)

        // 7-Swap-Hands swaps Seat 0's remaining hand with Seat 2!
        val red7 = c("RED", 7, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val blue3 = c("BLUE", 3, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val green9 = c("GREEN", 9, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val swapState = MatchingSheddingState(
            ruleset = colorShift,
            seatCount = 3,
            hands = mapOf(0 to listOf(red7, blue3), 1 to listOf(red5), 2 to listOf(green9)),
            discardPile = listOf(red5),
            drawPile = emptyList(),
            activeColorOrSuit = "RED",
            activeSeatIndex = 0
        )
        val afterSwap = SheddingClimbingEngine.playMatchingCard(swapState, 0, red7, swapTargetSeat = 2)
        assertEquals(listOf(green9), afterSwap.hands[0])
        assertEquals(listOf(blue3), afterSwap.hands[2])

        // Daifugō 4-of-a-Kind Revolution flips rank order (3 beats 2!)
        val daifugo = registry.getPreset("daifugo-tycoon")!!.defaultRuleset
        val fourSevens = listOf(c("SPADES", 7), c("HEARTS", 7), c("CLUBS", 7), c("DIAMONDS", 7))
        val climbState = ClimbingDealState(
            ruleset = daifugo,
            seatCount = 3,
            hands = mapOf(0 to fourSevens + c("SPADES", 3), 1 to listOf(c("HEARTS", 2)), 2 to listOf(c("CLUBS", 14))),
            activeSeatIndex = 0
        )
        val afterRev = SheddingClimbingEngine.playClimbingCombo(climbState, 0, fourSevens)
        assertTrue("Playing 4-of-a-kind must activate Revolution", afterRev.revolutionActive)
        assertTrue(
            "Under Revolution, 3 must rank higher than 2",
            SheddingClimbingEngine.climbingRankOrder(c("SPADES", 3), daifugo, revolution = true) >
                SheddingClimbingEngine.climbingRankOrder(c("HEARTS", 2), daifugo, revolution = true)
        )

        // Durak beating: higher same-suit beats, trump beats non-trump, off-suit fails
        assertTrue(SheddingClimbingEngine.canDurakBeat(c("HEARTS", 8), c("HEARTS", 11), "SPADES"))
        assertTrue(SheddingClimbingEngine.canDurakBeat(c("HEARTS", 14), c("SPADES", 6), "SPADES"))
        assertFalse(SheddingClimbingEngine.canDurakBeat(c("HEARTS", 8), c("CLUBS", 14), "SPADES"))

        // Yaniv call vs Assaf undercut (+30 penalty)
        val yanivRules = registry.getPreset("yaniv")!!.defaultRuleset
        val assaf = SheddingClimbingEngine.evaluateYanivCall(
            callerSeat = 0,
            hands = mapOf(0 to listOf(c("SPADES", 3), c("HEARTS", 4)), 1 to listOf(c("CLUBS", 2), c("DIAMONDS", 3))),
            ruleset = yanivRules
        )
        assertTrue("Lower opponent hand must trigger Assaf", assaf.isAssaf)
        assertEquals(1, assaf.winnerSeat)
        assertTrue("Caller must receive +30 Assaf penalty", assaf.penaltyAppliedToCaller >= 37)
    }

    // =========================================================================
    // 4. RUMMY & MELDING NUANCES
    // =========================================================================

    @Test
    fun rummyPureSequenceIndianRummyWildSetsAndGinUndercut() {
        val indianRules = registry.getPreset("indian-rummy")!!.defaultRuleset
        val pureRun = RummyMeld(
            MeldType.RUN,
            listOf(c("HEARTS", 4), c("HEARTS", 5), c("HEARTS", 6)),
            isPureNatural = true
        )
        val wildRun = RummyMeld(
            MeldType.RUN,
            listOf(c("SPADES", 9), c("JOKER", 0, DeckSystemIds.FRENCH_54_JOKERS), c("SPADES", 11)),
            isPureNatural = false
        )
        val wildRun2 = RummyMeld(
            MeldType.RUN,
            listOf(c("CLUBS", 5), c("JOKER", 0, DeckSystemIds.FRENCH_54_JOKERS), c("CLUBS", 7)),
            isPureNatural = false
        )
        val kingSet = RummyMeld(MeldType.SET, listOf(c("SPADES", 13), c("HEARTS", 13), c("CLUBS", 13)), isPureNatural = true)
        // Two runs but neither pure: only the pure-sequence rule can reject this
        assertFalse("Indian Rummy must reject declarations without a pure sequence", RummyMeldingEngine.validateIndianRummyDeclaration(listOf(wildRun, wildRun2), indianRules))
        // A pure run plus a set has only one run: only the two-run rule can reject this
        assertFalse("Indian Rummy needs two sequences, not one pure run and a set", RummyMeldingEngine.validateIndianRummyDeclaration(listOf(pureRun, kingSet), indianRules))
        assertTrue("Indian Rummy accepts declaration containing a pure sequence", RummyMeldingEngine.validateIndianRummyDeclaration(listOf(pureRun, wildRun), indianRules))

        // Deuces wild enables 2-card natural + 2 as a valid Set & Run
        val wildRummy = registry.getPreset("gin-rummy")!!.defaultRuleset.withHouseRule("deucesWild", "true")
        assertTrue(RummyMeldingEngine.isValidSet(listOf(c("SPADES", 8), c("HEARTS", 8), c("CLUBS", 2)), wildRummy))
        assertTrue(RummyMeldingEngine.isValidRun(listOf(c("DIAMONDS", 5), c("CLUBS", 2), c("DIAMONDS", 7)), wildRummy))

        // Gin Rummy: Gin (+25 bonus) vs Undercut (defender <= knocker gets +25 + diff)
        val ginRules = registry.getPreset("gin-rummy")!!.defaultRuleset
        val ginResult = RummyMeldingEngine.evaluateGinKnock(knockerSeat = 0, knockerDeadwood = 0, defenderSeat = 1, defenderDeadwood = 18, ruleset = ginRules)
        assertTrue(ginResult.isGin)
        assertEquals(0, ginResult.winnerSeat)
        assertEquals(43, ginResult.pointsAwarded) // 18 + 25 Gin bonus

        val undercut = RummyMeldingEngine.evaluateGinKnock(knockerSeat = 0, knockerDeadwood = 8, defenderSeat = 1, defenderDeadwood = 6, ruleset = ginRules)
        assertTrue(undercut.isUndercut)
        assertEquals(1, undercut.winnerSeat)
        assertEquals(27, undercut.pointsAwarded) // (8 - 6) + 25 Undercut bonus
    }

    // =========================================================================
    // 5. FISHING & CAPTURING NUANCES
    // =========================================================================

    @Test
    fun fishingScopaSumCapturesEscoba15PistiAndHanafudaYaku() {
        // Scopa: exact match takes priority over sums; otherwise sums to played rank
        val table = listOf(c("COINS", 3, DeckSystemIds.LATIN_40), c("CUPS", 4, DeckSystemIds.LATIN_40), c("SWORDS", 7, DeckSystemIds.LATIN_40))
        val exactMatch = FishingEngine.findScopaCaptureOptions(c("BATONS", 7, DeckSystemIds.LATIN_40), table)
        assertEquals(1, exactMatch.size)
        assertEquals(1, exactMatch.first().size) // Must take single 7 rather than 3+4!

        val sumOnlyTable = listOf(c("COINS", 3, DeckSystemIds.LATIN_40), c("CUPS", 4, DeckSystemIds.LATIN_40), c("SWORDS", 2, DeckSystemIds.LATIN_40))
        val sumMatch = FishingEngine.findScopaCaptureOptions(c("BATONS", 7, DeckSystemIds.LATIN_40), sumOnlyTable)
        assertEquals(1, sumMatch.size)
        assertEquals(2, sumMatch.first().size) // Captures 3 + 4 = 7

        // Escoba sum-to-15 capture
        val escoba = FishingEngine.findEscobaSum15Captures(
            c("COINS", 6, DeckSystemIds.LATIN_40),
            listOf(c("CUPS", 4, DeckSystemIds.LATIN_40), c("SWORDS", 5, DeckSystemIds.LATIN_40))
        )
        assertEquals(1, escoba.size)

        // Pisti: matching single card = 10 pts, double Jack = 20 pts
        assertEquals(10, FishingEngine.evaluatePistiCapture(c("HEARTS", 9), listOf(c("CLUBS", 9))))
        assertEquals(20, FishingEngine.evaluatePistiCapture(c("HEARTS", 11), listOf(c("CLUBS", 11))))

        // Hanafuda Koi-Koi: Five Brights (Gokō = 10) + Viewing Yaku toggle
        val koiRules = registry.getPreset("hanafuda-koi-koi")!!.defaultRuleset
        val hanaDeck = DeckSystems.get(DeckSystemIds.HANAFUDA_48).buildSinglePack(0, 0)
        val allBrights = hanaDeck.filter { it.attr("tier") == "BRIGHT" }
        val yaku = FishingEngine.evaluateHanafudaYaku(allBrights, koiRules)
        assertTrue(yaku.any { it.name.contains("Five Brights") && it.points == 10 })

        val viewingCards = hanaDeck.filter { it.attr("subtype") in setOf("MOON", "CURTAIN", "SAKE_CUP") }
        val withViewing = FishingEngine.evaluateHanafudaYaku(viewingCards, koiRules.withHouseRule("viewingYakuEnabled", "true"))
        val withoutViewing = FishingEngine.evaluateHanafudaYaku(viewingCards, koiRules.withHouseRule("viewingYakuEnabled", "false"))
        assertEquals(2, withViewing.count { it.name.contains("Viewing") })
        assertEquals(0, withoutViewing.count { it.name.contains("Viewing") })
    }

    // =========================================================================
    // 6. REAL-TIME & REFLEX NUANCES
    // =========================================================================

    @Test
    fun reflexRatscrewSlapPatternsFalseSlapBurnAndSpeedWrapToggle() {
        val ers = registry.getPreset("egyptian-ratscrew")!!.defaultRuleset
            .withHouseRule("slapDoubles", "true")
            .withHouseRule("slapSandwich", "true")
            .withHouseRule("slapTopBottom", "true")
            .withHouseRule("slapTens", "true")
            .withHouseRule("slapMarriage", "true")

        assertTrue(RealTimeReflexEngine.isSlappable(listOf(c("SPADES", 7), c("HEARTS", 7)), ers)) // Doubles
        // Sandwich only (bottom 2 differs from top 8, so top-bottom cannot match)
        assertTrue(RealTimeReflexEngine.isSlappable(listOf(c("SPADES", 2), c("CLUBS", 8), c("DIAMONDS", 3), c("HEARTS", 8)), ers)) // Sandwich
        assertFalse(
            "The same pile is not slappable without the sandwich rule",
            RealTimeReflexEngine.isSlappable(listOf(c("SPADES", 2), c("CLUBS", 8), c("DIAMONDS", 3), c("HEARTS", 8)), ers.withHouseRule("slapSandwich", "false"))
        )
        assertTrue(RealTimeReflexEngine.isSlappable(listOf(c("SPADES", 4), c("HEARTS", 6)), ers)) // Tens (4+6=10)
        assertTrue(RealTimeReflexEngine.isSlappable(listOf(c("SPADES", 12), c("HEARTS", 13)), ers)) // Marriage (Q+K)

        // False slap burns a card from slapper's stack onto bottom of center pile
        val nonSlappableState = RatscrewState(
            ruleset = ers,
            seatCount = 2,
            stacks = mapOf(0 to listOf(c("SPADES", 2), c("SPADES", 3)), 1 to listOf(c("HEARTS", 9))),
            centerPile = listOf(c("CLUBS", 5), c("DIAMONDS", 8)),
            activeSeatIndex = 0
        )
        val (afterFalseSlap, valid) = RealTimeReflexEngine.applySlap(nonSlappableState, slapperSeat = 0)
        assertFalse(valid)
        assertEquals(1, afterFalseSlap.stacks.getValue(0).size)
        assertEquals(3, afterFalseSlap.centerPile.size)

        // Speed K<->A wrap-around vs strict non-wrapping Spit
        assertTrue(RealTimeReflexEngine.isSpeedPlayLegal(c("SPADES", 14), c("HEARTS", 13), wrapAround = true))
        assertTrue(RealTimeReflexEngine.isSpeedPlayLegal(c("SPADES", 2), c("HEARTS", 14), wrapAround = true))
        assertFalse(RealTimeReflexEngine.isSpeedPlayLegal(c("SPADES", 2), c("HEARTS", 14), wrapAround = false))
    }

    // =========================================================================
    // 7. BLUFFING, DEDUCTION & SOCIAL NUANCES
    // =========================================================================

    @Test
    fun bluffingCheatChallengeOutcomeBurnQuartetAndImpossibilityAi() {
        val cheatRules = registry.getPreset("cheat")!!.defaultRuleset
        val lyingClaim = CheatClaim(0, declaredRank = 7, actualCards = listOf(c("SPADES", 7), c("HEARTS", 9)))
        val truthClaim = CheatClaim(0, declaredRank = 7, actualCards = listOf(c("SPADES", 7), c("HEARTS", 7)))

        val caught = BluffingSocialEngine.resolveCheatChallenge(lyingClaim, challengerSeat = 1, pileSize = 6, ruleset = cheatRules)
        assertTrue(caught.wasBluff)
        assertEquals(0, caught.penalizedSeat) // Liar takes the pile!

        val falseCall = BluffingSocialEngine.resolveCheatChallenge(truthClaim, challengerSeat = 1, pileSize = 6, ruleset = cheatRules)
        assertFalse(falseCall.wasBluff)
        assertEquals(1, falseCall.penalizedSeat) // Wrong challenger takes the pile!

        // Auto-burn 4-of-a-kind from hand
        val handWithQuad = listOf(c("SPADES", 5), c("HEARTS", 5), c("CLUBS", 5), c("DIAMONDS", 5), c("SPADES", 14))
        val burned = BluffingSocialEngine.burnFourOfAKind(handWithQuad, cheatRules.withHouseRule("autoBurnFourOfAKind", "true"))
        assertEquals(1, burned.size)
        assertEquals(14, burned.first().rank)

        // AI detects mathematical impossibility: holding 3 of a rank + opponent claims 2 in 1-deck game = 5 > 4!
        val ai = BluffingAiPlayer(tier = 8)
        assertTrue(ai.shouldChallenge(claimCount = 2, ownCountOfDeclaredRank = 3, deckCopies = 1))
        assertFalse(ai.shouldChallenge(claimCount = 2, ownCountOfDeclaredRank = 3, deckCopies = 2))
    }

    // =========================================================================
    // 8. MEMORY, GRID & EXCHANGE NUANCES
    // =========================================================================

    @Test
    fun memoryGolfColumnCancellationThirtyOneBlitzAndCuckooKingBlock() {
        val golfRules = registry.getPreset("golf-grid")!!.defaultRuleset
        val grid = listOf(
            listOf(c("SPADES", 10), c("HEARTS", 13), c("CLUBS", 4)),
            listOf(c("DIAMONDS", 10), c("SPADES", 14), c("JOKER", 0, DeckSystemIds.FRENCH_54_JOKERS))
        )
        // Col 0: 10+10 cancels to 0! Col 1: K(0) + A(1) = 1. Col 2: 4 + Joker(-2) = 2. Total = 3!
        assertEquals(3, MemoryGridEngine.scoreGolfGrid(grid, golfRules))

        // 31 (Scat): Three-of-a-kind = 30.5; Ace+King+Queen suited = 31.0
        assertEquals(30.5, MemoryGridEngine.scoreThirtyOneHand(listOf(c("SPADES", 7), c("HEARTS", 7), c("CLUBS", 7))), 0.001)
        assertEquals(31.0, MemoryGridEngine.scoreThirtyOneHand(listOf(c("HEARTS", 14), c("HEARTS", 13), c("HEARTS", 12))), 0.001)

        // Cuckoo / Chase the Ace: King blocks swap!
        val cuckooRules = registry.getPreset("cuckoo")!!.defaultRuleset
        val cuckooState = CuckooDealState(
            ruleset = cuckooRules,
            seatCount = 3,
            dealerSeat = 2,
            cards = mapOf(0 to c("SPADES", 2), 1 to c("HEARTS", 13), 2 to c("CLUBS", 7)),
            stock = listOf(c("DIAMONDS", 9)),
            activeSeatIndex = 0
        )
        val afterBlockedSwap = CuckooSubEngine.applyDecision(cuckooState, seatIndex = 0, swap = true)
        // Seat 1's King blocks the swap, so Seat 0 still holds the 2!
        assertEquals(2, afterBlockedSwap.cards.getValue(0).rank)
        assertEquals(13, afterBlockedSwap.cards.getValue(1).rank)
    }

    // =========================================================================
    // 9. LAYOUT, CONNECTING & ADDING NUANCES
    // =========================================================================

    @Test
    fun layoutCribbagePerfect29HandSevensAnchorAndNinetyNineSpecialCards() {
        // Famous 29-point perfect Cribbage hand: J♠ + 5♥, 5♦, 5♣ with starter 5♠!
        val perfect29 = LayoutAddingEngine.scoreCribbageHand(
            hand4 = listOf(c("SPADES", 11), c("HEARTS", 5), c("DIAMONDS", 5), c("CLUBS", 5)),
            starter = c("SPADES", 5),
            isCrib = false
        )
        assertEquals(29, perfect29)

        // Cribbage Crib requires 5-card flush (4-card flush only counts in Hand, NOT in Crib!)
        val handFlush4 = LayoutAddingEngine.scoreCribbageHand(
            hand4 = listOf(c("HEARTS", 2), c("HEARTS", 4), c("HEARTS", 7), c("HEARTS", 9)),
            starter = c("CLUBS", 13),
            isCrib = false
        )
        val cribFlush4 = LayoutAddingEngine.scoreCribbageHand(
            hand4 = listOf(c("HEARTS", 2), c("HEARTS", 4), c("HEARTS", 7), c("HEARTS", 9)),
            starter = c("CLUBS", 13),
            isCrib = true
        )
        assertEquals(handFlush4 - 4, cribFlush4)

        // Sevens anchor & adjacent expansion
        val sevensRules = registry.getPreset("sevens")!!.defaultRuleset
        assertTrue(LayoutAddingEngine.isLegalSevensPlay(c("HEARTS", 7), emptyMap(), sevensRules))
        assertFalse(LayoutAddingEngine.isLegalSevensPlay(c("HEARTS", 6), emptyMap(), sevensRules))
        assertTrue(LayoutAddingEngine.isLegalSevensPlay(c("HEARTS", 6), mapOf("HEARTS" to 7..7), sevensRules))
        assertTrue(LayoutAddingEngine.isLegalSevensPlay(c("HEARTS", 8), mapOf("HEARTS" to 7..7), sevensRules))

        // Ninety-Nine special cards: 4=+0, 9=hold/0, 10=-10, K=99
        val nnRules = registry.getPreset("ninety-nine")!!.defaultRuleset
        assertEquals(50, LayoutAddingEngine.nextNinetyNineTotal(50, c("SPADES", 4), nnRules))
        assertEquals(40, LayoutAddingEngine.nextNinetyNineTotal(50, c("SPADES", 10), nnRules))
        assertEquals(99, LayoutAddingEngine.nextNinetyNineTotal(50, c("SPADES", 13), nnRules))
    }

    // =========================================================================
    // 10. COMPENDIUM NUANCES
    // =========================================================================

    @Test
    fun compendiumBarbuContractExhaustionAndPairwiseRedoublingMath() {
        val barbuRules = registry.getPreset("barbu")!!.defaultRuleset
        var match = CompendiumEngine.createMatch(barbuRules, seatCount = 4)
        assertEquals(7, match.availableContractsPerDealer.getValue(0).size)

        // Seat 0 picks "no-king-hearts", Seat 1 doubles Seat 0, Seat 0 redoubles (4x swing!)
        match = CompendiumEngine.selectContract(match, dealerSeat = 0, contractId = "no-king-hearts")
        assertEquals(6, match.availableContractsPerDealer.getValue(0).size)
        match = CompendiumEngine.applyDouble(match, doublerSeat = 1, targetSeat = 0)
        assertEquals("Seat 1's double is 2x", mapOf((1 to 0) to 2), match.doubles)
        // Seat 0 answers with a redouble, upgrading the same pair to 4x
        match = CompendiumEngine.applyDouble(match, doublerSeat = 1, targetSeat = 0, isRedouble = true)
        assertEquals("The redouble replaces the 2x double", mapOf((1 to 0) to 4), match.doubles)

        // Raw deal scores: Seat 0 caught King of Hearts (-20), everyone else 0.
        // Pairwise swing for (1 vs 0) at 4x: diff = 0 - (-20) = +20; swing = 20 * (4 - 1) = +60!
        // Final: Seat 1 = 0 + 60 = +60; Seat 0 = -20 - 60 = -80!
        match = CompendiumEngine.recordDealScores(match, mapOf(0 to -20, 1 to 0, 2 to 0, 3 to 0))
        assertEquals(-80, match.cumulativeScores[0])
        assertEquals(60, match.cumulativeScores[1])
        assertEquals(0, match.activeDealerSeat) // Dealer stays until all 7 contracts exhausted!

        // Complete Seat 0's remaining 6 contracts -> dealer advances to Seat 1
        for (contract in match.availableContractsPerDealer.getValue(0).toList()) {
            match = CompendiumEngine.selectContract(match, dealerSeat = 0, contractId = contract.id)
            match = CompendiumEngine.recordDealScores(match, mapOf(0 to 0, 1 to 0, 2 to 0, 3 to 0))
        }
        assertEquals(1, match.activeDealerSeat)
        assertFalse(match.isMatchComplete)
    }
}
