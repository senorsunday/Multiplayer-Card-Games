package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.BlackjackSeatHand
import com.cardgames.core.engine.BlackjackTableDealState
import com.cardgames.core.engine.BlackjackTableSubEngine
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.BotIdentityCatalog
import com.cardgames.core.model.HouseRuleAdvisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regressions for the game-rule fixes made while working through CodeRabbit's PR 5 review. */
class PrFiveReviewFixesTest {
    private val registry = DefaultFamilyRegistry.create()
    private var nextId = 70_000
    private fun preset(id: String) = requireNotNull(registry.getPreset(id)) { id }

    private fun card(suit: String, rank: Int): Card = Card(
        id = nextId++,
        deckSystemId = DeckSystemIds.FRENCH_52,
        copyIndex = 0,
        suit = suit,
        rank = rank,
        code = "${suit.take(1)}$rank",
        displayName = "$rank of $suit"
    )

    @Test
    fun teenPattiRanksAceTwoThreeBetweenAceKingQueenAndKingQueenJack() {
        val rules = preset("teen-patti").defaultRuleset
        fun eval(vararg c: Card) = PokerVyingEngine.evaluateHand(c.toList(), emptyList(), rules)
        val akq = eval(card("SPADES", 14), card("HEARTS", 13), card("CLUBS", 12))
        val a23 = eval(card("SPADES", 14), card("HEARTS", 2), card("CLUBS", 3))
        val kqj = eval(card("SPADES", 13), card("HEARTS", 12), card("CLUBS", 11))
        assertTrue("A-K-Q beats A-2-3", akq > a23)
        assertTrue("A-2-3 beats K-Q-J", a23 > kqj)
    }

    @Test
    fun razzPlaysTheBestFiveOfSevenCards() {
        val rules = preset("razz").defaultRuleset
        val wheelHidden = listOf(card("SPADES", 13), card("HEARTS", 12), card("CLUBS", 14), card("DIAMONDS", 2), card("SPADES", 3), card("HEARTS", 4), card("CLUBS", 5))
        val sevenLow = listOf(card("SPADES", 7), card("HEARTS", 6), card("CLUBS", 4), card("DIAMONDS", 3), card("SPADES", 2), card("HEARTS", 13), card("CLUBS", 13))
        assertTrue(PokerVyingEngine.evaluateHand(wheelHidden, emptyList(), rules) > PokerVyingEngine.evaluateHand(sevenLow, emptyList(), rules))
    }

    @Test
    fun sevensBlocksASecondDeck() {
        val sevens = preset("sevens")
        // Sevens always deals its own single pack, so a leftover override can't add cards that never fit a row.
        val twoPacks = sevens.defaultRuleset.copy(deckCopiesOverride = 2)
        assertEquals(listOf(null), AdventurousHouseRules.allowedDeckCopies(sevens))
        assertEquals(52, TableMatchController.dealDeckSize(DefaultFamilyRegistry.create(), twoPacks, 4))
        assertEquals(null, HouseRuleAdvisor.blockingIssue(sevens, twoPacks, 4))
        assertEquals(null, HouseRuleAdvisor.blockingIssue(sevens, sevens.defaultRuleset, 4))
    }

    @Test
    fun cinquilloIsNotOfferedADeckWithoutFives() {
        val cinquillo = preset("cinquillo-spanish")
        val swaps = AdventurousHouseRules.compatibleDeckSwaps(cinquillo).map { it.deckSystemId }
        assertFalse(swaps.toString(), DeckSystemIds.STRIPPED_36 in swaps)
    }

    @Test
    fun guanDanDoesNotOfferReversedRanks() {
        assertFalse(AdventurousHouseRules.supportsReverseRankOrder(preset("guan-dan")))
    }

    @Test
    fun botPrefixStrippingIsSinglePassAndMatchesTheOldLoop() {
        assertEquals("Alice", BotIdentityCatalog.sanitizeHumanName("[BOT] bot: [ bot ]-Alice"))
        assertEquals("botany", BotIdentityCatalog.sanitizeHumanName("botany"))
        assertEquals("bot\u0301Name", BotIdentityCatalog.sanitizeHumanName("bot\u0301Name"))
        val hostile = "BOT:".repeat(100_000) + "Eve"
        val start = System.nanoTime()
        assertEquals("Eve", BotIdentityCatalog.sanitizeHumanName(hostile))
        assertTrue("sanitizing must stay linear", System.nanoTime() - start < 2_000_000_000L)
    }

    @Test
    fun studReservesCardsForEveryStreetWithTwoSuits() {
        val stud = preset("five-card-stud")
        val twoSuits = stud.defaultRuleset.withHouseRule("customSuits", "SPADES,HEARTS")
        val (perSeat, reserve, _) = TableMatchController.deckSizingFor(stud, twoSuits, 5)
        assertTrue("five seats need $perSeat cards each plus burns", reserve >= perSeat)
    }

    @Test
    fun aPlayerBankerNeverPaysOutMoreThanItCanCover() {
        val state = BlackjackTableDealState(
            ruleset = preset("blackjack").defaultRuleset,
            dealerCards = listOf(card("CLUBS", 10), card("HEARTS", 8)),
            dealerHoleRevealed = true,
            seatHands = mapOf(0 to listOf(BlackjackSeatHand(listOf(card("SPADES", 14), card("SPADES", 13)), wager = 1000L))),
            activeSeatIndex = 0,
            remainingDeck = emptyList(),
            isDealComplete = true,
            bankerSeatIndex = 1,
            seatStacks = mapOf(0 to 1000L, 1 to 1000L)
        )
        val deltas = BlackjackTableSubEngine.settleNetDeltas(state)
        assertEquals(1000L, deltas.getValue(0))
        assertEquals(-1000L, deltas.getValue(1))
    }

    @Test
    fun everyWildJoinsAMeldWhenTheHandIsFullyMeldable() {
        val rules = preset("classic-rummy-500").defaultRuleset.withHouseRule("deucesWild", "true")
        val hand = listOf(card("HEARTS", 5)) + (0 until 5).map { card(listOf("SPADES", "CLUBS", "DIAMONDS", "HEARTS", "SPADES")[it], 2) }
        val (melds, deadwood) = com.cardgames.core.families.RummyMeldingEngine.extractOptimalMelds(hand, rules)
        assertEquals(melds.toString(), 0, deadwood)
    }

    @Test
    fun aLeftoverWildPrefersAnImpureMeldSoThePureRunSurvives() {
        // 3-4-5 of hearts is the only pure run; the spare Joker belongs with 8 and 10 of spades.
        val rules = preset("classic-rummy-500").defaultRuleset.withHouseRule("jokersWild", "true")
        val hand = listOf(card("HEARTS", 3), card("HEARTS", 4), card("HEARTS", 5), card("SPADES", 8), card("SPADES", 10),
            card("JOKER", 0), card("JOKER", 0))
        val (melds, deadwood) = com.cardgames.core.families.RummyMeldingEngine.extractOptimalMelds(hand, rules)
        assertEquals(melds.toString(), 0, deadwood)
        // Jokers carry no deadwood, so check that every card, both Jokers included, landed in a meld.
        assertEquals(melds.toString(), hand.map { it.id }.sorted(), melds.flatMap { m -> m.cards.map { it.id } }.sorted())
        assertTrue(melds.toString(), melds.any { it.type == com.cardgames.core.families.MeldType.RUN && it.isPureNatural })
    }

    @Test
    fun sevensOffersOnlyOneDeck() {
        val copies = AdventurousHouseRules.allowedDeckCopies(preset("sevens"))
        assertTrue(copies.toString(), copies.filterNotNull().all { it == 1 })
    }
}
