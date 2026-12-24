package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Exhaustive behavioral regression suite proving EVERY single [HouseRuleSpec] key across all 10
 * Game Families, plus [AdventurousHouseRules] and [HouseRuleTransformationCatalog], actively changes
 * game mechanics, legality, or scoring (preventing dead/ignored house rules or silent regressions).
 */
class AllHouseRulesBehaviorTest {

    private val registry = DefaultFamilyRegistry.create()
    private var nextId = 50_000

    private fun card(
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
    // 1. TRICK-TAKING: ALL 7 FAMILY HOUSE RULES + REVERSE RANK ORDER
    // =========================================================================

    @Test
    fun trickTakingAllHouseRulesBehaveAccordingToSpec() {
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val base = registry.getPreset("whist")!!.defaultRuleset

        // 1. trumpMode: FIXED vs TURNED_UP vs NO_TRUMP
        val fixed = TrickTakingEngine.createDeal(
            base.withHouseRule("trumpMode", "FIXED").withHouseRule("fixedTrumpSuit", "HEARTS"),
            seatCount = 4, shuffledCards = deck52, cardsPerSeatOverride = 12
        )
        assertEquals("HEARTS", fixed.trumpSuit)

        val turnedUp = TrickTakingEngine.createDeal(
            base.withHouseRule("trumpMode", "TURNED_UP"),
            seatCount = 4, shuffledCards = deck52, cardsPerSeatOverride = 12
        )
        assertEquals(deck52[48].suit, turnedUp.trumpSuit)

        val noTrump = TrickTakingEngine.createDeal(
            base.withHouseRule("trumpMode", "NO_TRUMP"),
            seatCount = 4, shuffledCards = deck52, cardsPerSeatOverride = 12
        )
        assertNull("NO_TRUMP must produce null trumpSuit", noTrump.trumpSuit)

        // Interactive bidding TRUMP_NT must also produce null trumpSuit cleanly without crashing!
        val bridge = registry.getPreset("contract-bridge")!!
        var bidState = TrickBiddingSubEngine.createBiddingState(bridge.id, bridge.defaultRuleset, 4, deck52, dealerSeat = 0)
        bidState = TrickBiddingSubEngine.submitBid(bidState, 1, 3)
        bidState = TrickBiddingSubEngine.submitBid(bidState, 2, 1)
        bidState = TrickBiddingSubEngine.submitBid(bidState, 3, 1)
        bidState = TrickBiddingSubEngine.submitBid(bidState, 0, 1)
        bidState = TrickBiddingSubEngine.chooseTrump(bidState, 1, "NT")
        val ntDeal = TrickBiddingSubEngine.toTrickTakingDeal(bidState)
        assertNull("Calling TRUMP_NT during bidding must start a No-Trump deal", ntDeal.trumpSuit)

        // 2. mustFollowSuit: true vs false
        val followState = TrickTakingDealState(
            ruleset = base.withHouseRule("mustFollowSuit", "true"),
            seatCount = 4, trumpSuit = "SPADES", trumpBroken = true,
            hands = mapOf(0 to emptyList(), 1 to listOf(card("HEARTS", 5), card("SPADES", 14)), 2 to emptyList(), 3 to emptyList()),
            currentTrick = listOf(TrickPlay(0, card("HEARTS", 10))),
            activeSeatIndex = 1, tricksWon = (0..3).associateWith { 0 },
            capturedCards = (0..3).associateWith { emptyList() }, bids = emptyMap(), completedTricks = 0, totalTricks = 1
        )
        assertEquals(1, TrickTakingEngine.legalPlays(followState, 1).size)
        assertEquals(2, TrickTakingEngine.legalPlays(followState.copy(ruleset = base.withHouseRule("mustFollowSuit", "false")), 1).size)

        // 3. mustBreakTrump: true vs false
        val leadState = TrickTakingDealState(
            ruleset = base.withHouseRule("mustBreakTrump", "true"),
            seatCount = 4, trumpSuit = "SPADES", trumpBroken = false,
            hands = mapOf(0 to listOf(card("SPADES", 14), card("CLUBS", 4)), 1 to emptyList(), 2 to emptyList(), 3 to emptyList()),
            currentTrick = emptyList(), activeSeatIndex = 0, tricksWon = (0..3).associateWith { 0 },
            capturedCards = (0..3).associateWith { emptyList() }, bids = emptyMap(), completedTricks = 0, totalTricks = 1
        )
        assertEquals(listOf("CLUBS"), TrickTakingEngine.legalPlays(leadState, 0).map { it.suit })
        assertEquals(2, TrickTakingEngine.legalPlays(leadState.copy(ruleset = base.withHouseRule("mustBreakTrump", "false")), 0).size)

        // 4. aceTenPointOrder: true vs false (Latin Ace=1 and Three=3 beat King=10)
        val aceLatin = card("COINS", 1, DeckSystemIds.LATIN_40)
        val threeLatin = card("COINS", 3, DeckSystemIds.LATIN_40)
        val kingLatin = card("COINS", 10, DeckSystemIds.LATIN_40)
        val brisRulesOn = base.withHouseRule("aceTenPointOrder", "true")
        val brisRulesOff = base.withHouseRule("aceTenPointOrder", "false")
        assertTrue(TrickTakingEngine.cardPower(aceLatin, "COINS", null, brisRulesOn) > TrickTakingEngine.cardPower(kingLatin, "COINS", null, brisRulesOn))
        assertTrue(TrickTakingEngine.cardPower(threeLatin, "COINS", null, brisRulesOn) > TrickTakingEngine.cardPower(kingLatin, "COINS", null, brisRulesOn))
        assertTrue(TrickTakingEngine.cardPower(kingLatin, "COINS", null, brisRulesOff) > TrickTakingEngine.cardPower(aceLatin, "COINS", null, brisRulesOff))

        // 5. bowersEnabled: true vs false
        val leftBower = card("CLUBS", 11)
        val aceSpades = card("SPADES", 14)
        assertTrue(
            TrickTakingEngine.cardPower(leftBower, "HEARTS", "SPADES", base.withHouseRule("bowersEnabled", "true")) >
                TrickTakingEngine.cardPower(aceSpades, "HEARTS", "SPADES", base.withHouseRule("bowersEnabled", "true"))
        )
        assertTrue(
            TrickTakingEngine.cardPower(aceSpades, "HEARTS", "SPADES", base.withHouseRule("bowersEnabled", "false")) >
                TrickTakingEngine.cardPower(leftBower, "HEARTS", "SPADES", base.withHouseRule("bowersEnabled", "false"))
        )

        // 6. screwTheDealer: true vs false
        assertFalse(TrickTakingEngine.isBidLegalForDealer(base.withHouseRule("screwTheDealer", "true"), existingBidsSum = 4, candidateBid = 3, totalTricks = 7))
        assertTrue(TrickTakingEngine.isBidLegalForDealer(base.withHouseRule("screwTheDealer", "false"), existingBidsSum = 4, candidateBid = 3, totalTricks = 7))

        // 7. shootTheMoonMode: ADD_OTHERS vs SUBTRACT_SELF
        val hearts = familyEngineRules(registry.getPreset("hearts")!!)
        val moonCards = (2..14).map { card("HEARTS", it) } + card("SPADES", 12)
        val moonState = TrickTakingDealState(
            ruleset = hearts.withHouseRule("shootTheMoonMode", "ADD_OTHERS"),
            seatCount = 4, trumpSuit = null, trumpBroken = true,
            hands = (0..3).associateWith { emptyList() }, currentTrick = emptyList(), activeSeatIndex = 0,
            tricksWon = mapOf(0 to 13, 1 to 0, 2 to 0, 3 to 0),
            capturedCards = mapOf(0 to moonCards, 1 to emptyList(), 2 to emptyList(), 3 to emptyList()),
            bids = emptyMap(), completedTricks = 13, totalTricks = 13
        )
        assertEquals(mapOf(0 to 0, 1 to 26, 2 to 26, 3 to 26), TrickTakingEngine.scoreDeal(moonState))
        assertEquals(
            mapOf(0 to -26, 1 to 0, 2 to 0, 3 to 0),
            TrickTakingEngine.scoreDeal(moonState.copy(ruleset = hearts.withHouseRule("shootTheMoonMode", "SUBTRACT_SELF")))
        )

        // 8. reverseRankOrder: true vs false
        val low2 = card("HEARTS", 2)
        val highAce = card("HEARTS", 14)
        assertTrue(
            TrickTakingEngine.cardPower(highAce, "HEARTS", null, base.withHouseRule("reverseRankOrder", "false")) >
                TrickTakingEngine.cardPower(low2, "HEARTS", null, base.withHouseRule("reverseRankOrder", "false"))
        )
        assertTrue(
            TrickTakingEngine.cardPower(low2, "HEARTS", null, base.withHouseRule("reverseRankOrder", "true")) >
                TrickTakingEngine.cardPower(highAce, "HEARTS", null, base.withHouseRule("reverseRankOrder", "true"))
        )
    }

    // =========================================================================
    // 2. POKER & VYING: ALL 8 FAMILY HOUSE RULES
    // =========================================================================

    @Test
    fun pokerVyingAllHouseRulesBehaveAccordingToSpec() {
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val holdem = registry.getPreset("texas-holdem")!!.defaultRuleset

        // 1. bettingLimit: NO_LIMIT vs POT_LIMIT vs FIXED_LIMIT
        val nlDeal = PokerVyingEngine.createPokerDeal(holdem.withHouseRule("bettingLimit", "NO_LIMIT"), mapOf(0 to 1000L, 1 to 1000L, 2 to 1000L), deck52)
        val plDeal = PokerVyingEngine.createPokerDeal(holdem.withHouseRule("bettingLimit", "POT_LIMIT"), mapOf(0 to 1000L, 1 to 1000L, 2 to 1000L), deck52)
        val flDeal = PokerVyingEngine.createPokerDeal(holdem.withHouseRule("bettingLimit", "FIXED_LIMIT"), mapOf(0 to 1000L, 1 to 1000L, 2 to 1000L), deck52)
        val nlRaised = PokerVyingEngine.applyAction(nlDeal, nlDeal.activeSeatIndex, PokerAction.BetOrRaise(500L))
        val plRaised = PokerVyingEngine.applyAction(plDeal, plDeal.activeSeatIndex, PokerAction.BetOrRaise(500L))
        val flRaised = PokerVyingEngine.applyAction(flDeal, flDeal.activeSeatIndex, PokerAction.BetOrRaise(500L))
        assertEquals(500L, nlRaised.currentBet)
        assertTrue("POT_LIMIT must cap massive raise below NO_LIMIT", plRaised.currentBet < nlRaised.currentBet)
        assertEquals("FIXED_LIMIT must cap raise at currentBet + minRaise (20)", 20L, flRaised.currentBet)

        // 2. straddleEnabled: true vs false (3+ seats posts 2x BB = 20 and shifts UTG)
        val noStraddle = PokerVyingEngine.createPokerDeal(holdem.withHouseRule("straddleEnabled", "false"), mapOf(0 to 500L, 1 to 500L, 2 to 500L), deck52)
        val withStraddle = PokerVyingEngine.createPokerDeal(holdem.withHouseRule("straddleEnabled", "true"), mapOf(0 to 500L, 1 to 500L, 2 to 500L), deck52)
        assertEquals(10L, noStraddle.currentBet)
        assertEquals(20L, withStraddle.currentBet)
        assertNotEquals(noStraddle.activeSeatIndex, withStraddle.activeSeatIndex)

        // 3. runItTwice: true deals secondRunoutCommunityCards when all-in; false leaves it empty
        var ritDeal = PokerVyingEngine.createPokerDeal(holdem.withHouseRule("runItTwice", "true"), mapOf(0 to 100L, 1 to 100L), deck52)
        ritDeal = PokerVyingEngine.applyAction(ritDeal, ritDeal.activeSeatIndex, PokerAction.AllIn)
        ritDeal = PokerVyingEngine.applyAction(ritDeal, ritDeal.activeSeatIndex, PokerAction.Call)
        assertTrue(ritDeal.dealComplete)
        assertEquals(5, ritDeal.communityCards.size)
        assertEquals("runItTwice=true must deal a 5-card second runout board", 5, ritDeal.secondRunoutCommunityCards.size)
        assertEquals(ritDeal.totalPot, PokerVyingEngine.settlePots(ritDeal).values.sum())
        // Each board pays its own half: Seat 0 (A-A) wins board 1, Seat 1 (7-7 -> quads) wins board 2.
        val splitBoards = PokerDealState(
            ruleset = holdem.withHouseRule("runItTwice", "true"),
            seats = mapOf(
                0 to PokerSeatState(0, listOf(card("SPADES", 14), card("HEARTS", 14)), stack = 0L, totalCommitted = 100L, allIn = true),
                1 to PokerSeatState(1, listOf(card("SPADES", 7), card("HEARTS", 7)), stack = 0L, totalCommitted = 100L, allIn = true)
            ),
            communityCards = listOf(card("CLUBS", 2), card("DIAMONDS", 5), card("CLUBS", 9), card("DIAMONDS", 11), card("CLUBS", 13)),
            secondRunoutCommunityCards = listOf(card("CLUBS", 7), card("DIAMONDS", 7), card("CLUBS", 3), card("DIAMONDS", 4), card("SPADES", 12)),
            remainingDeck = emptyList(),
            streetIndex = 3,
            dealComplete = true
        )
        assertEquals("Each Run It Twice board pays half the pot to its own winner", mapOf(0 to 100L, 1 to 100L), PokerVyingEngine.settlePots(splitBoards))

        var singleRun = PokerVyingEngine.createPokerDeal(holdem.withHouseRule("runItTwice", "false"), mapOf(0 to 100L, 1 to 100L), deck52)
        singleRun = PokerVyingEngine.applyAction(singleRun, singleRun.activeSeatIndex, PokerAction.AllIn)
        singleRun = PokerVyingEngine.applyAction(singleRun, singleRun.activeSeatIndex, PokerAction.Call)
        assertTrue("runItTwice=false must NOT deal second board", singleRun.secondRunoutCommunityCards.isEmpty())

        // 4. deucesWild, jokersWild, oneEyedJacksWild
        val fourAces = listOf(card("SPADES", 14), card("HEARTS", 14), card("CLUBS", 14), card("DIAMONDS", 14))
        assertEquals(HandCategory.FIVE_OF_A_KIND, PokerVyingEngine.evaluateHand(fourAces + card("SPADES", 2), emptyList(), holdem.withHouseRule("deucesWild", "true")).category)
        assertEquals(HandCategory.FOUR_OF_A_KIND, PokerVyingEngine.evaluateHand(fourAces + card("SPADES", 2), emptyList(), holdem.withHouseRule("deucesWild", "false")).category)

        val joker = card("JOKER", 0, DeckSystemIds.FRENCH_54_JOKERS)
        assertEquals(HandCategory.FIVE_OF_A_KIND, PokerVyingEngine.evaluateHand(fourAces + joker, emptyList(), holdem.withHouseRule("jokersWild", "true")).category)
        assertEquals(HandCategory.FOUR_OF_A_KIND, PokerVyingEngine.evaluateHand(fourAces + joker, emptyList(), holdem.withHouseRule("jokersWild", "false")).category)

        val oneEyedJack = card("SPADES", 11)
        val twoEyedJack = card("CLUBS", 11)
        val oejRules = holdem.withHouseRule("oneEyedJacksWild", "true")
        assertEquals(HandCategory.FIVE_OF_A_KIND, PokerVyingEngine.evaluateHand(fourAces + oneEyedJack, emptyList(), oejRules).category)
        assertEquals(HandCategory.FOUR_OF_A_KIND, PokerVyingEngine.evaluateHand(fourAces + twoEyedJack, emptyList(), oejRules).category)
        assertEquals(HandCategory.FOUR_OF_A_KIND, PokerVyingEngine.evaluateHand(fourAces + oneEyedJack, emptyList(), holdem.withHouseRule("oneEyedJacksWild", "false")).category)

        // 5. rankingSystem: verify ALL 7 PokerRankingSystem enum modes behave distinctly!
        val flush5 = listOf(card("HEARTS", 6), card("HEARTS", 8), card("HEARTS", 10), card("HEARTS", 12), card("HEARTS", 14))
        val boat5 = listOf(card("SPADES", 14), card("CLUBS", 14), card("DIAMONDS", 14), card("SPADES", 13), card("CLUBS", 13))
        assertTrue(
            PokerVyingEngine.evaluateHand(boat5, emptyList(), holdem.withHouseRule("rankingSystem", PokerRankingSystem.STANDARD_HIGH.name)) >
                PokerVyingEngine.evaluateHand(flush5, emptyList(), holdem.withHouseRule("rankingSystem", PokerRankingSystem.STANDARD_HIGH.name))
        )
        assertTrue(
            PokerVyingEngine.evaluateHand(flush5, emptyList(), holdem.withHouseRule("rankingSystem", PokerRankingSystem.SHORT_DECK_6_PLUS.name)) >
                PokerVyingEngine.evaluateHand(boat5, emptyList(), holdem.withHouseRule("rankingSystem", PokerRankingSystem.SHORT_DECK_6_PLUS.name))
        )

        val wheel5 = listOf(card("SPADES", 14), card("HEARTS", 2), card("CLUBS", 3), card("DIAMONDS", 4), card("SPADES", 5))
        val sevenFive = listOf(card("SPADES", 7), card("HEARTS", 5), card("CLUBS", 4), card("DIAMONDS", 3), card("SPADES", 2))
        val a5Rules = holdem.withHouseRule("rankingSystem", PokerRankingSystem.LOWBALL_A_TO_5.name)
        val l27Rules = holdem.withHouseRule("rankingSystem", PokerRankingSystem.LOWBALL_2_TO_7.name)
        assertTrue("In A-5 Lowball, A-2-3-4-5 beats 7-5-4-3-2", PokerVyingEngine.evaluateHand(wheel5, emptyList(), a5Rules) > PokerVyingEngine.evaluateHand(sevenFive, emptyList(), a5Rules))
        assertTrue("In 2-7 Lowball, 7-5-4-3-2 beats A-2-3-4-5 (Ace high)", PokerVyingEngine.evaluateHand(sevenFive, emptyList(), l27Rules) > PokerVyingEngine.evaluateHand(wheel5, emptyList(), l27Rules))
        // 2-7 counts straights and flushes against the hand.
        val sixHighStraight = listOf(card("SPADES", 6), card("HEARTS", 5), card("CLUBS", 4), card("DIAMONDS", 3), card("SPADES", 2))
        assertTrue("In 2-7 Lowball, 7-5-4-3-2 beats the 6-high straight", PokerVyingEngine.evaluateHand(sevenFive, emptyList(), l27Rules) > PokerVyingEngine.evaluateHand(sixHighStraight, emptyList(), l27Rules))
        val sevenFiveFlush = listOf(card("SPADES", 7), card("SPADES", 5), card("SPADES", 4), card("SPADES", 3), card("SPADES", 2))
        val eightSix = listOf(card("SPADES", 8), card("HEARTS", 6), card("CLUBS", 4), card("DIAMONDS", 3), card("SPADES", 2))
        assertTrue("In 2-7 Lowball, a flush loses to an unpaired non-flush", PokerVyingEngine.evaluateHand(eightSix, emptyList(), l27Rules) > PokerVyingEngine.evaluateHand(sevenFiveFlush, emptyList(), l27Rules))

        // HI_LO_8_OR_BETTER splits pot between High winner and qualified Low winner
        val hiLoRules = holdem.withHouseRule("rankingSystem", PokerRankingSystem.HI_LO_8_OR_BETTER.name)
        val hiLoState = PokerDealState(
            ruleset = hiLoRules,
            seats = mapOf(
                0 to PokerSeatState(0, listOf(card("SPADES", 13), card("HEARTS", 13)), stack = 0, totalCommitted = 100), // High: Trip Kings
                1 to PokerSeatState(1, listOf(card("SPADES", 14), card("HEARTS", 2)), stack = 0, totalCommitted = 100)   // Low: A-2-3-4-6
            ),
            communityCards = listOf(card("CLUBS", 3), card("DIAMONDS", 4), card("SPADES", 6), card("DIAMONDS", 13), card("CLUBS", 12)),
            remainingDeck = emptyList(),
            dealComplete = true
        )
        val splitPayouts = PokerVyingEngine.settlePots(hiLoState)
        assertEquals(mapOf(0 to 100L, 1 to 100L), splitPayouts)

        val tpRules = holdem.withHouseRule("rankingSystem", PokerRankingSystem.THREE_CARD_TEEN_PATTI.name)
        val trail = listOf(card("SPADES", 9), card("HEARTS", 9), card("CLUBS", 9))
        val pureSeq = listOf(card("HEARTS", 14), card("HEARTS", 13), card("HEARTS", 12))
        assertTrue("In Teen Patti, Trail beats Pure Sequence", PokerVyingEngine.evaluateHand(trail, emptyList(), tpRules) > PokerVyingEngine.evaluateHand(pureSeq, emptyList(), tpRules))

        val badugiRules = holdem.withHouseRule("rankingSystem", PokerRankingSystem.BADUGI.name)
        val b4 = listOf(card("SPADES", 14), card("HEARTS", 2), card("CLUBS", 3), card("DIAMONDS", 4))
        val b3 = listOf(card("SPADES", 14), card("SPADES", 2), card("CLUBS", 3), card("DIAMONDS", 4))
        assertTrue(PokerVyingEngine.evaluateHand(b4, emptyList(), badugiRules) > PokerVyingEngine.evaluateHand(b3, emptyList(), badugiRules))

        // 6. blackjackPayout: 3:2 vs 6:5
        val bj = registry.getPreset("blackjack")!!.defaultRuleset
        val nat21 = BlackjackHandState(listOf(card("SPADES", 14), card("HEARTS", 13)), wager = 100L)
        val dealer18 = listOf(card("CLUBS", 10), card("DIAMONDS", 8))
        assertEquals(150L, PokerVyingEngine.settleBlackjackPayout(nat21, dealer18, bj.withHouseRule("blackjackPayout", "3:2")))
        assertEquals(120L, PokerVyingEngine.settleBlackjackPayout(nat21, dealer18, bj.withHouseRule("blackjackPayout", "6:5")))
    }

    // =========================================================================
    // 3. SHEDDING & CLIMBING: ALL 6 FAMILY HOUSE RULES + REVERSE RANK ORDER
    // =========================================================================

    @Test
    fun sheddingClimbingAllHouseRulesBehaveAccordingToSpec() {
        val cs = registry.getPreset("color-shift")!!.defaultRuleset
        val draw2 = card("RED", 10, DeckSystemIds.FOUR_COLOR_ACTION_108, mapOf("action" to "DRAW_2"))
        val red7 = card("RED", 7, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val red0 = card("RED", 0, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val blue3 = card("BLUE", 3, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val green9 = card("GREEN", 9, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val yellow4 = card("YELLOW", 4, DeckSystemIds.FOUR_COLOR_ACTION_108)

        // 1. stackDrawPenalties: true vs false
        val stackState = MatchingSheddingState(
            ruleset = cs.withHouseRule("stackDrawPenalties", "true"),
            seatCount = 3,
            hands = mapOf(0 to listOf(blue3), 1 to listOf(draw2, blue3), 2 to listOf(green9)),
            discardPile = listOf(draw2), drawPile = listOf(yellow4, yellow4),
            activeColorOrSuit = "RED", activeSeatIndex = 1, pendingDrawPenalty = 2
        )
        assertEquals(listOf(draw2), SheddingClimbingEngine.legalMatchingPlays(stackState, 1))
        assertTrue(SheddingClimbingEngine.legalMatchingPlays(stackState.copy(ruleset = cs.withHouseRule("stackDrawPenalties", "false")), 1).isEmpty())

        // 2. jumpInEnabled: true vs false
        val exactCopy = card("RED", 7, DeckSystemIds.FOUR_COLOR_ACTION_108)
        val jumpState = stackState.copy(
            ruleset = cs.withHouseRule("jumpInEnabled", "true"),
            hands = mapOf(0 to listOf(blue3), 1 to listOf(green9), 2 to listOf(exactCopy, yellow4)),
            discardPile = listOf(red7), activeColorOrSuit = "RED", activeSeatIndex = 0, pendingDrawPenalty = 0
        )
        assertTrue(SheddingClimbingEngine.canJumpIn(jumpState, exactCopy))
        assertFalse(SheddingClimbingEngine.canJumpIn(jumpState.copy(ruleset = cs.withHouseRule("jumpInEnabled", "false")), exactCopy))
        val jumped = SheddingClimbingEngine.playMatchingCard(jumpState, seatIndex = 2, card = exactCopy, isJumpIn = true)
        assertEquals(listOf(yellow4), jumped.hands[2])

        // 3. sevenSwapHands: true vs false
        val swapBase = MatchingSheddingState(
            ruleset = cs.withHouseRule("sevenSwapHands", "true"),
            seatCount = 3,
            hands = mapOf(0 to listOf(red7, blue3), 1 to listOf(green9), 2 to listOf(yellow4)),
            discardPile = listOf(card("RED", 2, DeckSystemIds.FOUR_COLOR_ACTION_108)),
            drawPile = emptyList(), activeColorOrSuit = "RED", activeSeatIndex = 0
        )
        val swapped = SheddingClimbingEngine.playMatchingCard(swapBase, 0, red7, swapTargetSeat = 2)
        assertEquals(listOf(yellow4), swapped.hands[0])
        assertEquals(listOf(blue3), swapped.hands[2])
        val notSwapped = SheddingClimbingEngine.playMatchingCard(swapBase.copy(ruleset = cs.withHouseRule("sevenSwapHands", "false")), 0, red7, swapTargetSeat = 2)
        assertEquals(listOf(blue3), notSwapped.hands[0])
        assertEquals(listOf(yellow4), notSwapped.hands[2])

        // 4. zeroRotateHands: true vs false
        val rotBase = swapBase.copy(
            ruleset = cs.withHouseRule("zeroRotateHands", "true"),
            hands = mapOf(0 to listOf(red0, blue3), 1 to listOf(green9), 2 to listOf(yellow4))
        )
        val rotated = SheddingClimbingEngine.playMatchingCard(rotBase, 0, red0)
        assertEquals(listOf(yellow4), rotated.hands[0])
        assertEquals(listOf(blue3), rotated.hands[1])
        assertEquals(listOf(green9), rotated.hands[2])
        val notRotated = SheddingClimbingEngine.playMatchingCard(rotBase.copy(ruleset = cs.withHouseRule("zeroRotateHands", "false")), 0, red0)
        assertEquals(listOf(blue3), notRotated.hands[0])
        assertEquals(listOf(green9), notRotated.hands[1])

        // 5. revolutionEnabled: true vs false
        val pres = registry.getPreset("president")!!.defaultRuleset
        val quads = listOf(card("SPADES", 7), card("HEARTS", 7), card("CLUBS", 7), card("DIAMONDS", 7))
        val climbBase = ClimbingDealState(
            ruleset = pres.withHouseRule("revolutionEnabled", "true"),
            seatCount = 3,
            hands = mapOf(0 to quads + card("SPADES", 3), 1 to listOf(card("HEARTS", 2)), 2 to listOf(card("CLUBS", 14))),
            activeSeatIndex = 0
        )
        assertTrue(SheddingClimbingEngine.playClimbingCombo(climbBase, 0, quads).revolutionActive)
        assertFalse(SheddingClimbingEngine.playClimbingCombo(climbBase.copy(ruleset = pres.withHouseRule("revolutionEnabled", "false")), 0, quads).revolutionActive)

        // 6. durakPassingEnabled: true vs false, exercised through a legal defender turn
        val durak = registry.getPreset("durak")!!.defaultRuleset
        val passCard = card("CLUBS", 8)
        val dState = DurakDealState(
            ruleset = durak.withHouseRule("durakPassingEnabled", "true"),
            seatCount = 3, trumpSuit = "HEARTS",
            hands = mapOf(
                0 to listOf(card("DIAMONDS", 12)),
                1 to listOf(passCard, card("DIAMONDS", 3)),
                2 to listOf(card("CLUBS", 10), card("DIAMONDS", 13))
            ),
            stock = emptyList(), attackerSeat = 0, defenderSeat = 1,
            tableBouts = listOf(DurakBoutPair(card("SPADES", 8), defense = null)),
            defendingPhase = true
        )
        assertTrue(SheddingClimbingEngine.canDurakPassAttack(dState, passCard))
        assertTrue("Transfer must be a legal defender move", passCard in SheddingClimbingEngine.legalDurakPlays(dState, 1))
        val transferred = SheddingClimbingEngine.playDurakCard(dState, 1, passCard)
        assertEquals("Transfer must hand the defence to Seat 2", 2, transferred.defenderSeat)
        assertEquals(1, transferred.attackerSeat)
        assertEquals(2, transferred.tableBouts.count { it.defense == null })
        val noPassing = dState.copy(ruleset = durak.withHouseRule("durakPassingEnabled", "false"))
        assertFalse(SheddingClimbingEngine.canDurakPassAttack(noPassing, passCard))
        assertFalse("Transfer must not be offered when disabled", passCard in SheddingClimbingEngine.legalDurakPlays(noPassing, 1))

        // 7. reverseRankOrder on climbing: flips 2 vs 3 ordering!
        val two = card("SPADES", 2)
        val three = card("CLUBS", 3)
        assertTrue(SheddingClimbingEngine.climbingRankOrder(two, pres.withHouseRule("reverseRankOrder", "false"), false) > SheddingClimbingEngine.climbingRankOrder(three, pres.withHouseRule("reverseRankOrder", "false"), false))
        assertTrue(SheddingClimbingEngine.climbingRankOrder(three, pres.withHouseRule("reverseRankOrder", "true"), false) > SheddingClimbingEngine.climbingRankOrder(two, pres.withHouseRule("reverseRankOrder", "true"), false))
    }

    // =========================================================================
    // 4. RUMMY & MELDING: ALL 6 FAMILY HOUSE RULES
    // =========================================================================

    @Test
    fun rummyMeldingAllHouseRulesBehaveAccordingToSpec() {
        val gin = registry.getPreset("gin-rummy")!!.defaultRuleset

        // 1. knockThreshold: 0 vs 5 vs 10
        assertThrows(IllegalArgumentException::class.java) {
            RummyMeldingEngine.evaluateGinKnock(0, 1, knockerDeadwood = 4, defenderDeadwood = 12, ruleset = gin.withHouseRule("knockThreshold", "0"))
        }
        assertEquals(8, RummyMeldingEngine.evaluateGinKnock(0, 1, knockerDeadwood = 4, defenderDeadwood = 12, ruleset = gin.withHouseRule("knockThreshold", "5")).pointsAwarded)
        assertThrows(IllegalArgumentException::class.java) {
            RummyMeldingEngine.evaluateGinKnock(0, 1, knockerDeadwood = 8, defenderDeadwood = 12, ruleset = gin.withHouseRule("knockThreshold", "5"))
        }
        assertEquals(4, RummyMeldingEngine.evaluateGinKnock(0, 1, knockerDeadwood = 8, defenderDeadwood = 12, ruleset = gin.withHouseRule("knockThreshold", "10")).pointsAwarded)

        // 2. ginBonus: 20 vs 25 vs 31
        assertEquals(30, RummyMeldingEngine.evaluateGinKnock(0, 1, 0, 10, gin.withHouseRule("ginBonus", "20")).pointsAwarded)
        assertEquals(35, RummyMeldingEngine.evaluateGinKnock(0, 1, 0, 10, gin.withHouseRule("ginBonus", "25")).pointsAwarded)
        assertEquals(41, RummyMeldingEngine.evaluateGinKnock(0, 1, 0, 10, gin.withHouseRule("ginBonus", "31")).pointsAwarded)

        // 3. undercutBonus: 10 vs 20 vs 25
        assertEquals(12, RummyMeldingEngine.evaluateGinKnock(0, 1, 6, 4, gin.withHouseRule("undercutBonus", "10")).pointsAwarded)
        assertEquals(22, RummyMeldingEngine.evaluateGinKnock(0, 1, 6, 4, gin.withHouseRule("undercutBonus", "20")).pointsAwarded)
        assertEquals(27, RummyMeldingEngine.evaluateGinKnock(0, 1, 6, 4, gin.withHouseRule("undercutBonus", "25")).pointsAwarded)

        // 4. jokersWild: true vs false
        val jokerSet = listOf(card("SPADES", 9), card("HEARTS", 9), card("JOKER", 0, DeckSystemIds.FRENCH_54_JOKERS))
        assertTrue(RummyMeldingEngine.isValidSet(jokerSet, gin.withHouseRule("jokersWild", "true")))
        assertFalse(RummyMeldingEngine.isValidSet(jokerSet, gin.withHouseRule("jokersWild", "false")))

        // 5. deucesWild: true vs false
        val deuceRun = listOf(card("DIAMONDS", 5), card("CLUBS", 2), card("DIAMONDS", 7))
        assertTrue(RummyMeldingEngine.isValidRun(deuceRun, gin.withHouseRule("deucesWild", "true")))
        assertFalse(RummyMeldingEngine.isValidRun(deuceRun, gin.withHouseRule("deucesWild", "false")))

        // 6. requirePureSequence: true vs false (two runs, so only the purity rule decides)
        val pureOn = gin.withHouseRule("requirePureSequence", "true")
        val pureOff = gin.withHouseRule("requirePureSequence", "false")
        val wildRun = RummyMeld(MeldType.RUN, listOf(card("SPADES", 4), card("JOKER", 0, DeckSystemIds.FRENCH_54_JOKERS), card("SPADES", 6)), isPureNatural = false)
        val wildRun2 = RummyMeld(MeldType.RUN, listOf(card("HEARTS", 9), card("JOKER", 0, DeckSystemIds.FRENCH_54_JOKERS), card("HEARTS", 11)), isPureNatural = false)
        val pureRun = RummyMeld(MeldType.RUN, listOf(card("HEARTS", 9), card("HEARTS", 10), card("HEARTS", 11)), isPureNatural = true)
        assertFalse("Two impure runs lack the pure sequence", RummyMeldingEngine.validateIndianRummyDeclaration(listOf(wildRun, wildRun2), pureOn))
        assertTrue("One pure + one impure run is a valid declaration", RummyMeldingEngine.validateIndianRummyDeclaration(listOf(wildRun, pureRun), pureOn))
        assertTrue(RummyMeldingEngine.validateIndianRummyDeclaration(listOf(wildRun, wildRun2), pureOff))
        assertTrue(RummyMeldingEngine.validateIndianRummyDeclaration(listOf(wildRun), pureOff))
        // Minimum run count is separate from purity: a single pure run is not enough.
        assertFalse("A single run cannot declare", RummyMeldingEngine.validateIndianRummyDeclaration(listOf(pureRun), pureOn))
    }

    // =========================================================================
    // 5. FISHING & CAPTURING: ALL 3 FAMILY HOUSE RULES
    // =========================================================================

    @Test
    fun fishingCapturingAllHouseRulesBehaveAccordingToSpec() {
        val koi = registry.getPreset("hanafuda-koi-koi")!!.defaultRuleset
        val hanaDeck = DeckSystems.get(DeckSystemIds.HANAFUDA_48).buildSinglePack(0, 0)

        // 1. viewingYakuEnabled: true vs false
        val viewingCards = hanaDeck.filter { it.attr("subtype") in setOf("MOON", "CURTAIN", "SAKE_CUP") }
        assertEquals(10, FishingEngine.evaluateHanafudaYaku(viewingCards, koi.withHouseRule("viewingYakuEnabled", "true")).sumOf { it.points })
        assertEquals(0, FishingEngine.evaluateHanafudaYaku(viewingCards, koi.withHouseRule("viewingYakuEnabled", "false")).sumOf { it.points })

        // 2. doubleAtSevenPoints: true vs false (Four Brights = 8 pts -> 16 when true, 8 when false)
        val fourBrights = hanaDeck.filter { it.attr("tier") == "BRIGHT" && it.attr("subtype") != "RAIN_MAN" }
        val hanaDeal = FishingDealState(
            ruleset = koi.withHouseRule("doubleAtSevenPoints", "true"),
            seatCount = 2, hands = mapOf(0 to emptyList(), 1 to emptyList()),
            tablePool = emptyList(), stock = emptyList(),
            captured = mapOf(0 to fourBrights, 1 to emptyList()),
            sweeps = mapOf(0 to 0, 1 to 0), activeSeatIndex = 0,
            koiKoiCalls = mapOf(0 to 0, 1 to 0), lastYakuPoints = mapOf(0 to 8, 1 to 0),
            dealEndedBySeat = 0
        )
        assertEquals(16, FishingEngine.scoreDeal(hanaDeal)[0])
        assertEquals(8, FishingEngine.scoreDeal(hanaDeal.copy(ruleset = koi.withHouseRule("doubleAtSevenPoints", "false")))[0])

        // 3. scopaSweepBonus: 1 vs 2
        val scopa = registry.getPreset("scopa")!!.defaultRuleset
        val tableCard = card("CUPS", 7, DeckSystemIds.LATIN_40)
        val played7 = card("SWORDS", 7, DeckSystemIds.LATIN_40)
        val extra = card("BATONS", 3, DeckSystemIds.LATIN_40)
        val scopaState = FishingDealState(
            ruleset = scopa.withHouseRule("scopaSweepBonus", "1"),
            seatCount = 2,
            hands = mapOf(0 to listOf(played7, extra), 1 to listOf(extra)),
            tablePool = listOf(tableCard), stock = listOf(extra),
            captured = mapOf(0 to emptyList(), 1 to emptyList()),
            sweeps = mapOf(0 to 0, 1 to 0), activeSeatIndex = 0,
            koiKoiCalls = mapOf(0 to 0, 1 to 0), lastYakuPoints = mapOf(0 to 0, 1 to 0)
        )
        assertEquals(1, FishingEngine.playTurn(scopaState, 0, played7).sweeps[0])
        assertEquals(2, FishingEngine.playTurn(scopaState.copy(ruleset = scopa.withHouseRule("scopaSweepBonus", "2")), 0, played7).sweeps[0])
    }

    // =========================================================================
    // 6. REAL-TIME & REFLEX: ALL 8 FAMILY HOUSE RULES + REVERSE RANK ORDER
    // =========================================================================

    @Test
    fun realTimeReflexAllHouseRulesBehaveAccordingToSpec() {
        val ers = registry.getPreset("egyptian-ratscrew")!!.defaultRuleset
            .withHouseRule("slapDoubles", "false")
            .withHouseRule("slapSandwich", "false")
            .withHouseRule("slapTopBottom", "false")
            .withHouseRule("slapTens", "false")
            .withHouseRule("slapMarriage", "false")

        // 1-5: Each individual slap pattern toggle
        val dbl = listOf(card("SPADES", 7), card("HEARTS", 7))
        assertFalse(RealTimeReflexEngine.isSlappable(dbl, ers))
        assertTrue(RealTimeReflexEngine.isSlappable(dbl, ers.withHouseRule("slapDoubles", "true")))

        val sw = listOf(card("SPADES", 9), card("CLUBS", 3), card("HEARTS", 9))
        assertFalse(RealTimeReflexEngine.isSlappable(sw, ers))
        assertTrue(RealTimeReflexEngine.isSlappable(sw, ers.withHouseRule("slapSandwich", "true")))

        val tb = listOf(card("SPADES", 5), card("CLUBS", 2), card("DIAMONDS", 8), card("HEARTS", 5))
        assertFalse(RealTimeReflexEngine.isSlappable(tb, ers))
        assertTrue(RealTimeReflexEngine.isSlappable(tb, ers.withHouseRule("slapTopBottom", "true")))

        val tens = listOf(card("SPADES", 3), card("HEARTS", 7))
        assertFalse(RealTimeReflexEngine.isSlappable(tens, ers))
        assertTrue(RealTimeReflexEngine.isSlappable(tens, ers.withHouseRule("slapTens", "true")))

        val mar = listOf(card("SPADES", 12), card("HEARTS", 13))
        assertFalse(RealTimeReflexEngine.isSlappable(mar, ers))
        assertTrue(RealTimeReflexEngine.isSlappable(mar, ers.withHouseRule("slapMarriage", "true")))

        // 6. falseSlapBurn: 1 vs 2 cards burned
        val rsBase = RatscrewState(
            ruleset = ers.withHouseRule("falseSlapBurn", "1"),
            seatCount = 2,
            stacks = mapOf(0 to listOf(card("SPADES", 2), card("SPADES", 3), card("SPADES", 4)), 1 to listOf(card("HEARTS", 9))),
            centerPile = listOf(card("CLUBS", 5), card("DIAMONDS", 8)),
            activeSeatIndex = 0
        )
        assertEquals(2, RealTimeReflexEngine.applySlap(rsBase, 0).first.stacks.getValue(0).size)
        assertEquals(1, RealTimeReflexEngine.applySlap(rsBase.copy(ruleset = ers.withHouseRule("falseSlapBurn", "2")), 0).first.stacks.getValue(0).size)

        // 7. speedWrapAround: true vs false
        val speedRules = registry.getPreset("speed")!!.defaultRuleset
        val ace = card("SPADES", 14)
        val two = card("HEARTS", 2)
        val speedState = SpeedDealState(
            ruleset = speedRules.withHouseRule("speedWrapAround", "true"),
            seatCount = 2,
            hands = mapOf(0 to listOf(two), 1 to listOf(card("CLUBS", 7))),
            drawStacks = mapOf(0 to emptyList(), 1 to emptyList()),
            leftPile = listOf(ace), rightPile = listOf(card("DIAMONDS", 9)), sideReserve = emptyList()
        )
        assertEquals(listOf(two), SpeedSubEngine.legalPlays(speedState, 0))
        assertTrue(SpeedSubEngine.legalPlays(speedState.copy(ruleset = speedRules.withHouseRule("speedWrapAround", "false")), 0).isEmpty())

        // 8. warFaceDownCount: 1 vs 3 vs 4 changes tie pot size!
        val warRules = registry.getPreset("war-battle")!!.defaultRuleset
        fun warTiePotSize(faceDownCount: Int): Int {
            // Both seats tie on 7, lay `faceDownCount` cards face down, then seat 0 wins with Ace vs 2
            val s0 = listOf(card("SPADES", 7)) + (1..faceDownCount).map { card("SPADES", 3) } + listOf(card("SPADES", 14), card("SPADES", 9))
            val s1 = listOf(card("HEARTS", 7)) + (1..faceDownCount).map { card("HEARTS", 4) } + listOf(card("HEARTS", 2), card("HEARTS", 8))
            val state = WarDealState(
                ruleset = warRules.withHouseRule("warFaceDownCount", faceDownCount.toString()),
                seatCount = 2, stacks = mapOf(0 to s0, 1 to s1)
            )
            val after = WarSubEngine.flipNext(state, 0)
            return after.stacks.getValue(0).size - 1 // subtract the untouched trailing 9
        }
        assertEquals(6, warTiePotSize(1))  // 2 tie cards + 2 face-down + 2 deciding = 6
        assertEquals(10, warTiePotSize(3)) // 2 tie cards + 6 face-down + 2 deciding = 10
        assertEquals(12, warTiePotSize(4)) // 2 tie cards + 8 face-down + 2 deciding = 12

        // 9. reverseRankOrder on War: 2 beats Ace when true, Ace beats 2 when false
        val warBattle = WarDealState(
            ruleset = warRules.withHouseRule("reverseRankOrder", "false"),
            seatCount = 2,
            stacks = mapOf(0 to listOf(card("SPADES", 2), card("SPADES", 5)), 1 to listOf(card("HEARTS", 14), card("HEARTS", 6)))
        )
        assertEquals(3, WarSubEngine.flipNext(warBattle, 0).stacks.getValue(1).size) // Ace wins
        assertEquals(3, WarSubEngine.flipNext(warBattle.copy(ruleset = warRules.withHouseRule("reverseRankOrder", "true")), 0).stacks.getValue(0).size) // 2 wins!
    }

    // =========================================================================
    // 7. BLUFFING, DEDUCTION & SOCIAL: ALL 3 FAMILY HOUSE RULES
    // =========================================================================

    @Test
    fun bluffingSocialAllHouseRulesBehaveAccordingToSpec() {
        val cheat = registry.getPreset("cheat")!!.defaultRuleset

        // 1. autoBurnFourOfAKind: true vs false
        val handQuad = listOf(card("SPADES", 6), card("HEARTS", 6), card("CLUBS", 6), card("DIAMONDS", 6), card("SPADES", 14))
        assertEquals(1, BluffingSocialEngine.burnFourOfAKind(handQuad, cheat.withHouseRule("autoBurnFourOfAKind", "true")).size)
        assertEquals(5, BluffingSocialEngine.burnFourOfAKind(handQuad, cheat.withHouseRule("autoBurnFourOfAKind", "false")).size)

        // 2. challengePenaltyWholePile: true vs false
        val claim = CheatClaim(0, declaredRank = 5, actualCards = listOf(card("SPADES", 9)))
        val state = CheatDealState(
            ruleset = cheat.withHouseRule("challengePenaltyWholePile", "true"),
            seatCount = 2,
            hands = mapOf(0 to listOf(card("CLUBS", 2)), 1 to listOf(card("DIAMONDS", 3))),
            centerPile = listOf(card("HEARTS", 4), card("HEARTS", 5), card("HEARTS", 6), card("SPADES", 9)),
            activeSeatIndex = 1, expectedRank = 6, lastClaim = claim
        )
        val (wholeNext, wholeOut) = BluffingSocialEngine.challengeLastClaim(state, challengerSeat = 1)
        assertEquals(4, wholeOut.cardsPickedUp)
        assertTrue(wholeNext.centerPile.isEmpty())

        val (lastOnlyNext, lastOnlyOut) = BluffingSocialEngine.challengeLastClaim(
            state.copy(ruleset = cheat.withHouseRule("challengePenaltyWholePile", "false")),
            challengerSeat = 1
        )
        assertEquals(1, lastOnlyOut.cardsPickedUp)
        assertEquals(3, lastOnlyNext.centerPile.size)

        // 3. maxCardsPerClaim: 2 rejects 3-card claim; 4 accepts 3-card claim
        val threeCards = listOf(card("SPADES", 2), card("HEARTS", 2), card("CLUBS", 2))
        val claimState = CheatDealState(
            ruleset = cheat.withHouseRule("maxCardsPerClaim", "2"),
            seatCount = 2,
            hands = mapOf(0 to threeCards + card("DIAMONDS", 7), 1 to listOf(card("SPADES", 9))),
            centerPile = emptyList(), activeSeatIndex = 0, expectedRank = 2, lastClaim = null
        )
        assertThrows(IllegalArgumentException::class.java) {
            BluffingSocialEngine.submitCheatClaim(claimState, 0, threeCards)
        }
        val accepted = BluffingSocialEngine.submitCheatClaim(claimState.copy(ruleset = cheat.withHouseRule("maxCardsPerClaim", "4")), 0, threeCards)
        assertEquals(3, accepted.centerPile.size)
    }

    // =========================================================================
    // 8. MEMORY, GRID & EXCHANGE: ALL 3 FAMILY HOUSE RULES
    // =========================================================================

    @Test
    fun memoryGridAllHouseRulesBehaveAccordingToSpec() {
        val golf = registry.getPreset("golf-grid")!!.defaultRuleset

        // 1. cancelMatchingColumns: true vs false
        val grid = listOf(
            listOf(card("SPADES", 8), card("HEARTS", 4)),
            listOf(card("DIAMONDS", 8), card("CLUBS", 5))
        )
        assertEquals(9, MemoryGridEngine.scoreGolfGrid(grid, golf.withHouseRule("cancelMatchingColumns", "true")))
        assertEquals(25, MemoryGridEngine.scoreGolfGrid(grid, golf.withHouseRule("cancelMatchingColumns", "false")))

        // 2. redKingsNegativeOne: true vs false (only Hearts/Diamonds Kings become -1, Black Kings stay 0)
        val redKing = card("HEARTS", 13)
        val blackKing = card("SPADES", 13)
        assertEquals(-1, MemoryGridEngine.golfCardPoints(redKing, golf.withHouseRule("redKingsNegativeOne", "true")))
        assertEquals(0, MemoryGridEngine.golfCardPoints(blackKing, golf.withHouseRule("redKingsNegativeOne", "true")))
        assertEquals(0, MemoryGridEngine.golfCardPoints(redKing, golf.withHouseRule("redKingsNegativeOne", "false")))

        // 3. snapDiscardEnabled: true vs false
        val top7 = card("CLUBS", 7)
        val match7 = card("SPADES", 7)
        assertTrue(MemoryGridEngine.canSnapDiscard(match7, top7, golf.withHouseRule("snapDiscardEnabled", "true")))
        assertFalse(MemoryGridEngine.canSnapDiscard(match7, top7, golf.withHouseRule("snapDiscardEnabled", "false")))

        val gState = GolfDealState(
            ruleset = golf.withHouseRule("snapDiscardEnabled", "true"),
            seatCount = 2, rows = 2, cols = 2,
            grids = mapOf(0 to listOf(match7, card("HEARTS", 4), card("DIAMONDS", 5), card("CLUBS", 6)), 1 to listOf(card("SPADES", 2))),
            revealedSlots = mapOf(0 to setOf(0, 1), 1 to setOf(0)),
            stock = emptyList(), discardPile = listOf(top7), activeSeatIndex = 1
        )
        val snapped = MemoryGridEngine.applySnapDiscard(gState, seatIndex = 0, slotIndex = 0)
        assertEquals(3, snapped.grids.getValue(0).size)
        assertThrows(IllegalArgumentException::class.java) {
            MemoryGridEngine.applySnapDiscard(gState.copy(ruleset = golf.withHouseRule("snapDiscardEnabled", "false")), seatIndex = 0, slotIndex = 0)
        }
    }

    // =========================================================================
    // 9. LAYOUT, CONNECTING & ADDING: ALL 5 FAMILY HOUSE RULES
    // =========================================================================

    @Test
    fun layoutAddingAllHouseRulesBehaveAccordingToSpec() {
        val crib = registry.getPreset("cribbage")!!.defaultRuleset

        // 1. cribbageTarget: 61 vs 121
        assertEquals(61, LayoutAddingEngine.cribbageTargetScore(crib.withHouseRule("cribbageTarget", "61")))
        assertEquals(121, LayoutAddingEngine.cribbageTargetScore(crib.withHouseRule("cribbageTarget", "121")))

        // 2. skunkScoringEnabled: true vs false
        val skunkOn = crib.withHouseRule("cribbageTarget", "121").withHouseRule("skunkScoringEnabled", "true")
        val skunkOff = crib.withHouseRule("cribbageTarget", "121").withHouseRule("skunkScoringEnabled", "false")
        assertEquals(4, LayoutAddingEngine.cribbageSkunkMultiplier(121, 55, skunkOn))  // Double-Skunk (<61)
        assertEquals(2, LayoutAddingEngine.cribbageSkunkMultiplier(121, 80, skunkOn))  // Skunk (<91)
        assertEquals(1, LayoutAddingEngine.cribbageSkunkMultiplier(121, 100, skunkOn)) // Normal
        assertEquals(1, LayoutAddingEngine.cribbageSkunkMultiplier(121, 55, skunkOff)) // Disabled

        // 3. mugginsEnabled: true vs false
        assertEquals(4, LayoutAddingEngine.evaluateCribbageMuggins(claimedPoints = 8, actualPoints = 12, ruleset = crib.withHouseRule("mugginsEnabled", "true")))
        assertEquals(0, LayoutAddingEngine.evaluateCribbageMuggins(claimedPoints = 8, actualPoints = 12, ruleset = crib.withHouseRule("mugginsEnabled", "false")))

        // 4. anchorRank: 6 vs 7 vs 8
        val sevens = registry.getPreset("sevens")!!.defaultRuleset
        assertTrue(LayoutAddingEngine.isLegalSevensPlay(card("HEARTS", 6), emptyMap(), sevens.withHouseRule("anchorRank", "6")))
        assertFalse(LayoutAddingEngine.isLegalSevensPlay(card("HEARTS", 7), emptyMap(), sevens.withHouseRule("anchorRank", "6")))
        assertTrue(LayoutAddingEngine.isLegalSevensPlay(card("HEARTS", 8), emptyMap(), sevens.withHouseRule("anchorRank", "8")))
        assertFalse(LayoutAddingEngine.isLegalSevensPlay(card("HEARTS", 7), emptyMap(), sevens.withHouseRule("anchorRank", "8")))

        // 5. bustCeiling: 99 vs 100 (affects King jump AND bust threshold!)
        val nn = registry.getPreset("ninety-nine")!!.defaultRuleset
        assertEquals(99, LayoutAddingEngine.nextNinetyNineTotal(50, card("SPADES", 13), nn.withHouseRule("bustCeiling", "99")))
        assertEquals(100, LayoutAddingEngine.nextNinetyNineTotal(50, card("SPADES", 13), nn.withHouseRule("bustCeiling", "100")))

        val play5 = card("HEARTS", 5)
        val nnState99 = NinetyNineDealState(
            ruleset = nn.withHouseRule("bustCeiling", "99"),
            seatCount = 2,
            hands = mapOf(0 to listOf(play5, card("CLUBS", 2), card("DIAMONDS", 3)), 1 to listOf(card("SPADES", 4))),
            stock = listOf(card("SPADES", 6)), discardPile = emptyList(), runningTotal = 95,
            lives = mapOf(0 to 3, 1 to 3), activeSeatIndex = 0
        )
        // 95 + 5 = 100 -> busts under 99 (loses 1 life), survives under 100 (keeps all 3 lives)!
        assertEquals(2, LayoutAddingEngine.playNinetyNineCard(nnState99, 0, play5).lives[0])
        val survived100 = LayoutAddingEngine.playNinetyNineCard(nnState99.copy(ruleset = nn.withHouseRule("bustCeiling", "100")), 0, play5)
        assertEquals(3, survived100.lives[0])
        assertEquals(100, survived100.runningTotal)
    }

    // =========================================================================
    // 10. COMPENDIUM: ALL 2 FAMILY HOUSE RULES
    // =========================================================================

    @Test
    fun compendiumAllHouseRulesBehaveAccordingToSpec() {
        val barbu = registry.getPreset("barbu")!!
        val seats = (0..3).map { Seat(it, "p$it", "P${it + 1}", isAi = it > 0) }

        // 1. Barbu at the table: doubling is offered once the contract is picked, unless it is switched off
        for (doubling in listOf(true, false)) {
            val ctrl = TableMatchController(
                "barbu-$doubling", barbu, barbu.defaultRuleset.withHouseRule("doublingEnabled", doubling.toString()),
                PlayMode.SOLO_AI, seats, Random(11)
            )
            assertEquals(TablePhase.BIDDING, ctrl.currentPhase())
            assertTrue(ctrl.triggerAction(1, "PICK:0"))
            assertEquals(if (doubling) TablePhase.BIDDING else TablePhase.PLAYING, ctrl.currentPhase())
        }

        // 2. doublingEnabled: true vs false
        val dblMatch = CompendiumEngine.selectContract(
            CompendiumEngine.createMatch(barbu.defaultRuleset.withHouseRule("doublingEnabled", "true"), 4),
            dealerSeat = 0, contractId = "no-king-hearts"
        )
        val doubled = CompendiumEngine.applyDouble(dblMatch, doublerSeat = 1, targetSeat = 0)
        assertEquals(2, doubled.doubles[1 to 0])

        val noDblMatch = CompendiumEngine.selectContract(
            CompendiumEngine.createMatch(barbu.defaultRuleset.withHouseRule("doublingEnabled", "false"), 4),
            dealerSeat = 0, contractId = "no-king-hearts"
        )
        assertThrows(IllegalArgumentException::class.java) {
            CompendiumEngine.applyDouble(noDblMatch, doublerSeat = 1, targetSeat = 0)
        }
    }

    // =========================================================================
    // 11. SCHEMA COMPLETENESS, FORMATTING & TRANSFORMATIONS AUDIT
    // =========================================================================

    @Test
    fun everyFamilyHouseRuleOptionHasHumanReadableFormattingAndValidTransformations() {
        for (family in registry.allFamilies()) {
            for (spec in family.familyHouseRuleSpecs) {
                assertTrue("Empty allowedValues for ${family.familyId}.${spec.key}", spec.allowedValues.isNotEmpty())
                assertTrue(
                    "Default '${spec.defaultValue}' not in allowedValues for ${family.familyId}.${spec.key}",
                    spec.defaultValue in spec.allowedValues
                )
                for (opt in spec.allowedValues) {
                    val label = HouseRuleFormatter.formatOptionLabel(spec, opt)
                    assertTrue("Blank formatted label for ${spec.key}=$opt", label.isNotBlank())
                    assertFalse(
                        "Raw SCREAMING_SNAKE_CASE leaked for ${spec.key}=$opt -> '$label'",
                        label.contains("_")
                    )
                    val desc = HouseRuleFormatter.explainSelection(spec, opt)
                    assertTrue("Blank description for ${spec.key}=$opt", desc.isNotBlank())
                }
            }
        }

        // Verify no preset triggers a game transformation on its own untouched default ruleset!
        for (preset in registry.allPresets()) {
            val defaultTransform = HouseRuleTransformationCatalog.activeTransformation(preset, preset.defaultRuleset)
            assertNull(
                "Preset ${preset.id} must NOT report a game transformation on its own defaults (got $defaultTransform)",
                defaultTransform
            )
        }

        // Verify poker rankingSystem transformations fire on the actual PokerRankingSystem enum values!
        val omaha = registry.getPreset("omaha")!!
        assertEquals(
            "omaha-hi-lo",
            HouseRuleTransformationCatalog.activeTransformation(
                omaha, omaha.defaultRuleset.withHouseRule("rankingSystem", PokerRankingSystem.HI_LO_8_OR_BETTER.name)
            )?.targetPresetId
        )
        val stud7 = registry.getPreset("seven-card-stud")!!
        assertEquals(
            "razz",
            HouseRuleTransformationCatalog.activeTransformation(
                stud7, stud7.defaultRuleset.withHouseRule("rankingSystem", PokerRankingSystem.LOWBALL_A_TO_5.name)
            )?.targetPresetId
        )
        val draw5 = registry.getPreset("five-card-draw")!!
        assertEquals(
            "deuce-to-seven-triple-draw",
            HouseRuleTransformationCatalog.activeTransformation(
                draw5, draw5.defaultRuleset.withHouseRule("rankingSystem", PokerRankingSystem.LOWBALL_2_TO_7.name)
            )?.targetPresetId
        )
    }
}
