package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test

class RummyReviewFixesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun card(suit: String, rank: Int, id: Int, deckId: String = DeckSystemIds.FRENCH_52) =
        Card(id = id, deckSystemId = deckId, copyIndex = 0, suit = suit, rank = rank, code = "${suit.first()}$rank", displayName = "$rank of $suit")

    private fun rules(presetId: String) = familyEngineRules(registry.getPreset(presetId)!!)

    @Test
    fun tonkDealtFortyNineWinsImmediately() {
        val seat0 = listOf(card("SPADES", 13, 1), card("HEARTS", 12, 2), card("CLUBS", 11, 3), card("DIAMONDS", 10, 4), card("SPADES", 9, 5))
        val seat1 = listOf(card("HEARTS", 2, 6), card("CLUBS", 3, 7), card("DIAMONDS", 4, 8), card("SPADES", 5, 9), card("HEARTS", 6, 10))
        val rest = (11..20).map { card("CLUBS", (it % 8) + 2, it) }
        val deal = RummyMeldingEngine.createDeal(rules("tonk"), 2, seat0 + seat1 + rest)
        assertTrue(deal.isDealComplete)
        assertEquals(0, deal.winnerSeat)

        val ordinary = RummyMeldingEngine.createDeal(rules("tonk"), 2, seat1 + seat0.reversed().drop(1) + card("CLUBS", 2, 99) + rest)
        assertFalse(ordinary.isDealComplete)
    }

    @Test
    fun canastaDrawsTwoStockCardsAndRespectsTheFrozenPile() {
        val d = DeckSystemIds.FRENCH_54_JOKERS
        val canasta = rules("canasta")
        val joker = Card(id = 50, deckSystemId = d, copyIndex = 0, suit = "JOKER", rank = 15, code = "JK1", displayName = "Joker")
        val state = RummyDealState(
            ruleset = canasta, seatCount = 2,
            hands = mapOf(0 to listOf(card("HEARTS", 9, 1, d), card("CLUBS", 5, 2, d)), 1 to listOf(card("SPADES", 4, 3, d))),
            stock = listOf(card("HEARTS", 6, 4, d), card("CLUBS", 7, 5, d), card("SPADES", 8, 6, d)),
            discardPile = listOf(joker, card("DIAMONDS", 9, 7, d)),
            activeSeatIndex = 0, hasDrawnThisTurn = false
        )
        val drawn = RummyMeldingEngine.drawFromStock(state, 0)
        assertEquals(4, drawn.hands.getValue(0).size)
        assertEquals(1, drawn.stock.size)

        // The Joker under the 9 freezes the pile: a single natural 9 is not enough.
        assertThrows(IllegalArgumentException::class.java) { RummyMeldingEngine.drawFromDiscard(state, 0) }
        val withPair = state.copy(hands = state.hands + (0 to state.hands.getValue(0) + card("SPADES", 9, 8, d)))
        // Canasta takes the whole discard pile, Joker included.
        val tookPile = RummyMeldingEngine.drawFromDiscard(withPair, 0)
        assertEquals(5, tookPile.hands.getValue(0).size)
        assertTrue(tookPile.discardPile.isEmpty())

        // A wild on top can never be taken.
        val wildTop = state.copy(discardPile = listOf(card("DIAMONDS", 9, 7, d), joker))
        assertThrows(IllegalArgumentException::class.java) { RummyMeldingEngine.drawFromDiscard(wildTop, 0) }

        // Gin keeps a one-card draw.
        val gin = state.copy(ruleset = rules("gin-rummy"))
        assertEquals(3, RummyMeldingEngine.drawFromStock(gin, 0).hands.getValue(0).size)
    }

    @Test
    fun scalaFortyOpeningNeedsFortyPointsAcrossItsMelds() {
        val d = DeckSystemIds.FRENCH_54_JOKERS
        val fours = listOf(card("HEARTS", 4, 1, d), card("CLUBS", 4, 2, d), card("SPADES", 4, 3, d))
        val kings = listOf(card("HEARTS", 13, 4, d), card("CLUBS", 13, 5, d), card("SPADES", 13, 6, d))
        val extra = card("DIAMONDS", 9, 7, d)
        val state = RummyDealState(
            ruleset = rules("scala-40"), seatCount = 2,
            hands = mapOf(0 to fours + kings + extra, 1 to listOf(card("SPADES", 5, 8, d))),
            stock = listOf(card("HEARTS", 6, 9, d)), discardPile = listOf(card("CLUBS", 8, 10, d)),
            activeSeatIndex = 0, hasDrawnThisTurn = true
        )
        assertThrows(IllegalArgumentException::class.java) { RummyMeldingEngine.meldCards(state, 0, fours) }
        // 12 + 30 = 42 points across two melds opens.
        val opened = RummyMeldingEngine.meldCards(state, 0, fours + kings)
        assertEquals(2, opened.tableMelds.size)
        assertEquals(listOf(extra), opened.hands.getValue(0))
    }

    @Test
    fun rummy500ScoresEachSeatsMeldsAndCreditsLayOffs() {
        val r = rules("classic-rummy-500")
        val run = RummyMeld(MeldType.RUN, listOf(card("CLUBS", 5, 1), card("CLUBS", 6, 2), card("CLUBS", 7, 3)), true)
        val nines = RummyMeld(MeldType.SET, listOf(card("HEARTS", 9, 4), card("CLUBS", 9, 5), card("SPADES", 9, 6)), true)
        val eightClubs = card("CLUBS", 8, 7)
        val state = RummyDealState(
            ruleset = r, seatCount = 2,
            hands = mapOf(0 to listOf(card("DIAMONDS", 2, 8), card("HEARTS", 3, 9)), 1 to listOf(eightClubs, card("SPADES", 5, 10), card("HEARTS", 4, 11))),
            stock = listOf(card("DIAMONDS", 12, 12)), discardPile = listOf(card("SPADES", 12, 13)),
            activeSeatIndex = 1, hasDrawnThisTurn = true,
            tableMelds = listOf(0 to run, 1 to nines)
        )
        val laidOff = RummyMeldingEngine.layOffCard(state, 1, eightClubs, 0)
        assertEquals(1, laidOff.layOffContributors[eightClubs.id])
        // Seat 1 discards its 4 and is left holding the 5; seat 0 goes out later. Score here via stock exhaustion path.
        val finished = laidOff.copy(hands = mapOf(0 to emptyList(), 1 to listOf(card("SPADES", 5, 10))), dealComplete = false)
        val scores = RummyMeldingEngine.scoreDeal(finished.copy(winnerSeat = 0))
        assertEquals(5 + 6 + 7, scores[0])
        assertEquals(27 + 8 - 5, scores[1])
    }

    @Test
    fun oklahomaGinUpcardSetsKnockLimitAndSpadesDouble() {
        val r = rules("oklahoma-gin")
        fun state(upcard: Card) = RummyDealState(
            ruleset = r, seatCount = 2,
            hands = mapOf(
                0 to listOf(card("HEARTS", 2, 1), card("HEARTS", 3, 2), card("HEARTS", 4, 3), card("CLUBS", 4, 4)),
                1 to listOf(card("SPADES", 12, 5), card("DIAMONDS", 2, 6))
            ),
            stock = listOf(card("DIAMONDS", 5, 7)), discardPile = listOf(upcard),
            activeSeatIndex = 0, hasDrawnThisTurn = false, openingUpcard = upcard
        )
        assertThrows(IllegalArgumentException::class.java) { RummyMeldingEngine.knockDeal(state(card("CLUBS", 14, 8)), 0) }
        assertEquals(0, RummyMeldingEngine.knockLimit(state(card("CLUBS", 14, 8))))
        assertEquals(8, RummyMeldingEngine.scoreDeal(RummyMeldingEngine.knockDeal(state(card("HEARTS", 9, 8)), 0))[0])
        assertEquals(16, RummyMeldingEngine.scoreDeal(RummyMeldingEngine.knockDeal(state(card("SPADES", 9, 8)), 0))[0])
    }
}
