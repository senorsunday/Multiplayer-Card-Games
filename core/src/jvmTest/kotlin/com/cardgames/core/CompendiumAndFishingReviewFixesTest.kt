package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test

class CompendiumAndFishingReviewFixesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun card(
        suit: String,
        rank: Int,
        id: Int,
        deckId: String = DeckSystemIds.FRENCH_52,
        attrs: Map<String, String> = emptyMap()
    ) = Card(id = id, deckSystemId = deckId, copyIndex = 0, suit = suit, rank = rank, code = "${suit.first()}$rank", displayName = "$rank of $suit", attributes = attrs)

    private fun fishing(
        presetId: String,
        hands: Map<Int, List<Card>>,
        table: List<Card>,
        captured: Map<Int, List<Card>> = hands.keys.associateWith { emptyList() },
        stock: List<Card> = emptyList(),
        turnsTaken: Int = 0,
        lastTrailedCard: Card? = null
    ) = FishingDealState(
        ruleset = registry.getPreset(presetId)!!.defaultRuleset,
        seatCount = hands.size,
        hands = hands,
        tablePool = table,
        stock = stock,
        captured = captured,
        sweeps = hands.keys.associateWith { 0 },
        activeSeatIndex = 0,
        koiKoiCalls = hands.keys.associateWith { 0 },
        lastYakuPoints = hands.keys.associateWith { 0 },
        turnsTaken = turnsTaken,
        lastTrailedCard = lastTrailedCard
    )

    @Test
    fun compendiumSchedulesMatchTheirPresets() {
        val trix = CompendiumEngine.createMatch(registry.getPreset("trix")!!.defaultRuleset, 4)
        assertEquals(20, trix.availableContractsPerDealer.values.sumOf { it.size })
        assertTrue(trix.availableContractsPerDealer.getValue(0).any { it.id == "no-diamonds" })

        val rifki = CompendiumEngine.createMatch(registry.getPreset("king-rifki-turkish")!!.defaultRuleset, 4)
        assertEquals(20, rifki.availableContractsPerDealer.values.sumOf { it.size })
        val allPenalties = rifki.availableContractsPerDealer.values.flatten().filter { !it.isPositiveContract }
        assertTrue(allPenalties.groupingBy { it.id }.eachCount().values.all { it == 2 })
        assertEquals(-320, allPenalties.first { it.id == "no-king-hearts" }.baseMultiplier)

        val king = CompendiumEngine.createMatch(registry.getPreset("king")!!.defaultRuleset, 4)
        assertEquals(10, king.availableContractsPerDealer.getValue(0).size)
    }

    @Test
    fun compendiumRejectsDoublesNamingSeatsOutsideTheMatch() {
        val barbu = registry.getPreset("barbu")!!.defaultRuleset
        val active = CompendiumEngine.selectContract(CompendiumEngine.createMatch(barbu, 4), 0, "no-queens")
        assertThrows(IllegalArgumentException::class.java) { CompendiumEngine.applyDouble(active, 0, 4) }
        assertThrows(IllegalArgumentException::class.java) { CompendiumEngine.applyDouble(active, -1, 0) }
        assertEquals(2, CompendiumEngine.applyDouble(active, 1, 0).doubles[1 to 0])
    }

    @Test
    fun tablanetteAndRoyalCasinoUseTheirCardValues() {
        val ace = card("SPADES", 14, 1)
        val four = card("HEARTS", 4, 2)
        val seven = card("CLUBS", 7, 3)
        val tab = fishing("tablanette", mapOf(0 to listOf(ace), 1 to listOf(card("CLUBS", 9, 4))), listOf(four, seven))
        assertEquals(3, FishingEngine.playTurn(tab, 0, ace).captured.getValue(0).size)

        val six = card("SPADES", 6, 5)
        val tableAce = card("HEARTS", 14, 6)
        val five = card("CLUBS", 5, 7)
        val royal = fishing("royal-casino", mapOf(0 to listOf(six), 1 to listOf(card("CLUBS", 9, 8))), listOf(five, tableAce))
        assertEquals(3, FishingEngine.playTurn(royal, 0, six).captured.getValue(0).size)
    }

    @Test
    fun tablanetteSettlementCountsTensCourtCardsAndTwoOfClubs() {
        val state = fishing(
            "tablanette",
            mapOf(0 to emptyList(), 1 to emptyList()),
            emptyList(),
            captured = mapOf(
                0 to listOf(card("CLUBS", 2, 1), card("HEARTS", 12, 2), card("HEARTS", 10, 3)),
                1 to listOf(card("DIAMONDS", 10, 4), card("SPADES", 5, 5), card("SPADES", 6, 6), card("SPADES", 7, 7))
            )
        )
        val scores = FishingEngine.scoreDeal(state)
        assertEquals(3, scores[0])
        assertEquals(2 + 3, scores[1])
    }

    @Test
    fun totitOpeningRoundNeedsIdenticalCardsAndScoresIdenticalPairs() {
        val nineHearts = card("HEARTS", 9, 1)
        val nineClubs = card("CLUBS", 9, 2)
        val opening = fishing("totit", mapOf(0 to listOf(nineHearts), 1 to listOf(card("CLUBS", 3, 3))), listOf(nineClubs))
        assertTrue(FishingEngine.playTurn(opening, 0, nineHearts).captured.getValue(0).isEmpty())
        val later = opening.copy(turnsTaken = 2)
        assertEquals(2, FishingEngine.playTurn(later, 0, nineHearts).captured.getValue(0).size)

        val finished = fishing(
            "totit",
            mapOf(0 to emptyList(), 1 to emptyList()),
            emptyList(),
            captured = mapOf(0 to listOf(card("CLUBS", 9, 10), card("CLUBS", 9, 11)), 1 to listOf(card("HEARTS", 9, 12), card("CLUBS", 9, 13)))
        )
        assertEquals(mapOf(0 to 1, 1 to 0), FishingEngine.scoreDeal(finished))
    }

    @Test
    fun cuarentaAwardsCaidaForTheCardJustTrailed() {
        val trailed = card("COINS", 4, 1, DeckSystemIds.LATIN_40)
        val nine = card("CUPS", 6, 2, DeckSystemIds.LATIN_40)
        val myFour = card("SWORDS", 4, 3, DeckSystemIds.LATIN_40)
        val other = card("BATONS", 2, 4, DeckSystemIds.LATIN_40)
        val state = fishing("cuarenta-ecuador", mapOf(0 to listOf(myFour, other), 1 to listOf(card("CUPS", 3, 5, DeckSystemIds.LATIN_40))), listOf(nine, trailed), lastTrailedCard = trailed)
        assertEquals(2, FishingEngine.playTurn(state, 0, myFour).sweeps[0])
        assertEquals(0, FishingEngine.playTurn(state.copy(lastTrailedCard = null), 0, myFour).sweeps[0])
    }

    @Test
    fun stealingBundlesTakesARivalBundleAndScoresByBundleSize() {
        val rivalTop = card("HEARTS", 6, 1)
        val mySix = card("SPADES", 6, 2)
        val state = fishing(
            "casita-robada",
            mapOf(0 to listOf(mySix, card("CLUBS", 2, 3)), 1 to listOf(card("CLUBS", 3, 4))),
            listOf(card("DIAMONDS", 9, 5)),
            captured = mapOf(0 to emptyList(), 1 to listOf(card("CLUBS", 6, 6), rivalTop))
        )
        val after = FishingEngine.playTurn(state, 0, mySix)
        assertEquals(3, after.captured.getValue(0).size)
        assertTrue(after.captured.getValue(1).isEmpty())
        assertEquals(mySix, after.captured.getValue(0).last())

        val finished = fishing(
            "casita-robada",
            mapOf(0 to emptyList(), 1 to emptyList()),
            emptyList(),
            captured = mapOf(0 to (10..18).map { card("CLUBS", 5, it) }, 1 to (20..27).map { card("SPADES", 14, it) })
        )
        val scores = FishingEngine.scoreDeal(finished)
        assertTrue(scores.getValue(0) > scores.getValue(1))
    }

    @Test
    fun goStopNeedsTheTableMinimumBeforeOfferingGo() {
        val rules = registry.getPreset("go-stop-hwatu")!!.defaultRuleset
        fun hana(month: Int, id: Int, tier: String, subtype: String) =
            card("MONTH_$month", month, id, DeckSystemIds.HANAFUDA_48, mapOf("tier" to tier, "subtype" to subtype))
        val fourRibbons = listOf(hana(1, 1, "RIBBON", "POETRY"), hana(2, 2, "RIBBON", "POETRY"), hana(6, 3, "RIBBON", "BLUE"), hana(9, 4, "RIBBON", "BLUE"))
        val play = hana(10, 5, "RIBBON", "BLUE")
        val target = hana(10, 6, "CHAFF", "PLAIN")
        val state = FishingDealState(
            ruleset = rules, seatCount = 2,
            hands = mapOf(0 to listOf(play, hana(12, 7, "CHAFF", "PLAIN")), 1 to listOf(hana(11, 8, "CHAFF", "PLAIN"))),
            tablePool = listOf(target), stock = listOf(hana(5, 9, "CHAFF", "PLAIN")),
            captured = mapOf(0 to fourRibbons, 1 to emptyList()), sweeps = mapOf(0 to 0, 1 to 0), activeSeatIndex = 0,
            koiKoiCalls = mapOf(0 to 0, 1 to 0), lastYakuPoints = mapOf(0 to 0, 1 to 0)
        )
        // Fifth ribbon (1) plus Cheongdan (3) = 4 points: below the two-player minimum of 7.
        val after = FishingEngine.playTurn(state, 0, play)
        assertNull(after.awaitingKoiKoiDecisionForSeat)
        assertNull(after.dealEndedBySeat)

        val godori = listOf(hana(2, 10, "ANIMAL", "WARBLER"), hana(4, 11, "ANIMAL", "CUCKOO"), hana(8, 12, "ANIMAL", "GEESE"))
        assertTrue(FishingEngine.evaluateGoStopYaku(godori).any { it.points == 5 })

        // With Godori (5) already captured, completing the 5th ribbon (1) + Cheongdan (3) reaches 9 >= 7:
        // Seat 0 must now be offered the Go / Stop decision.
        val reachState = state.copy(captured = mapOf(0 to (fourRibbons + godori), 1 to emptyList()))
        val reached = FishingEngine.playTurn(reachState, 0, play)
        assertEquals(0, reached.awaitingKoiKoiDecisionForSeat)
        assertNull(reached.dealEndedBySeat)
    }

    @Test
    fun sakuraTwoPlayerDealUsesEveryCard() {
        val preset = registry.getPreset("sakura-hanafuda")!!
        val deck = (0 until 48).map { card("MONTH_${it / 4 + 1}", it / 4 + 1, it, DeckSystemIds.HANAFUDA_48, mapOf("tier" to "CHAFF")) }
        val deal = FishingEngine.createDeal(preset.defaultRuleset, 2, deck)
        assertEquals(10, deal.hands.getValue(0).size)
        assertEquals(8, deal.tablePool.size)
        assertEquals(20, deal.stock.size)
    }

    @Test
    fun rondaRecordsTringaFromTheDealtHand() {
        val preset = registry.getPreset("ronda")!!
        val deck = listOf(
            card("COINS", 5, 1, DeckSystemIds.LATIN_40), card("CUPS", 5, 2, DeckSystemIds.LATIN_40), card("SWORDS", 5, 3, DeckSystemIds.LATIN_40),
            card("COINS", 1, 4, DeckSystemIds.LATIN_40), card("CUPS", 1, 5, DeckSystemIds.LATIN_40), card("SWORDS", 2, 6, DeckSystemIds.LATIN_40)
        ) + (10 until 44).map { card("BATONS", it % 7 + 1, it, DeckSystemIds.LATIN_40) }
        val deal = FishingEngine.createDeal(preset.defaultRuleset, 2, deck)
        assertEquals(5, deal.sweeps[0])
        assertEquals(1, deal.sweeps[1])
    }

    @Test
    fun scoponePoolsPartnersForPrimiera() {
        val l = DeckSystemIds.LATIN_40
        val state = fishing(
            "scopone",
            (0 until 4).associateWith { emptyList<Card>() },
            emptyList(),
            captured = mapOf(
                0 to listOf(card("COINS", 7, 1, l), card("CUPS", 7, 2, l)),
                1 to listOf(card("COINS", 2, 3, l), card("CUPS", 2, 4, l), card("SWORDS", 2, 5, l), card("BATONS", 2, 6, l)),
                2 to listOf(card("SWORDS", 7, 7, l), card("BATONS", 7, 8, l)),
                3 to emptyList()
            )
        )
        val scores = FishingEngine.scoreDeal(state)
        // Team A (seats 0+2) holds Settebello and, pooled, the best Primiera (all four sevens).
        assertEquals(2, scores.getValue(0) + scores.getValue(2))
        // Pooled, both teams hold 4 cards and 1 Coin, so Team B's four twos win nothing.
        assertEquals(0, scores.getValue(1) + scores.getValue(3))
    }

    @Test
    fun eleweNjeweScoresByCardsAndJokerSweeps() {
        val joker = Card(id = 1, deckSystemId = DeckSystemIds.FRENCH_54_JOKERS, copyIndex = 0, suit = "JOKER", rank = 15, code = "JK1", displayName = "Red Joker", attributes = mapOf("joker" to "true"))
        val state = fishing("elewenjewe", mapOf(0 to listOf(joker, card("CLUBS", 3, 2)), 1 to listOf(card("CLUBS", 4, 3))), listOf(card("HEARTS", 7, 4), card("SPADES", 9, 5)))
        val after = FishingEngine.playTurn(state, 0, joker)
        assertEquals(3, after.captured.getValue(0).size)
        assertTrue(after.tablePool.isEmpty())

        val finished = fishing("elewenjewe", mapOf(0 to emptyList(), 1 to emptyList()), emptyList(),
            captured = mapOf(0 to listOf(card("CLUBS", 3, 6), card("CLUBS", 4, 7)), 1 to listOf(card("SPADES", 14, 8))))
        assertEquals(mapOf(0 to 2, 1 to 1), FishingEngine.scoreDeal(finished))
    }
}
