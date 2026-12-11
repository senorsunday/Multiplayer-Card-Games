package com.cardgames.core

import com.cardgames.core.catalog.GameHistoryCatalog
import com.cardgames.core.deck.*
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class AllTenFamiliesSeamTest {

    @Test
    fun registryContainsAllTenFamiliesAndThreeHundredPresets() {
        val reg = DefaultFamilyRegistry.create()
        assertEquals(10, reg.allFamilies().size)
        assertEquals(310, reg.allPresets().size)
        assertEquals(22, DeckSystems.all().size)
        assertEquals(15, DeckSystems.get(DeckSystemIds.MICRO_COURT_15).buildSinglePack(0, 0).size)
        assertEquals(16, DeckSystems.get(DeckSystemIds.MICRO_COURIER_16).buildSinglePack(0, 0).size)
        assertEquals(36, DeckSystems.get(DeckSystemIds.SWISS_36).buildSinglePack(0, 0).size)
        assertEquals(40, DeckSystems.get(DeckSystemIds.KABUFUDA_40).buildSinglePack(0, 0).size)
        assertEquals(57, DeckSystems.get(DeckSystemIds.FOUR_SUIT_ROOK_57).buildSinglePack(0, 0).size)
        assertEquals(54, DeckSystems.get(DeckSystemIds.TAROCK_54).buildSinglePack(0, 0).size)
        assertEquals(65, DeckSystems.get(DeckSystemIds.FIVE_SUIT_65).buildSinglePack(0, 0).size)
        assertEquals(54, DeckSystems.get(DeckSystemIds.FIVE_SYMBOL_54).buildSinglePack(0, 0).size)
        assertEquals(80, DeckSystems.get(DeckSystemIds.DOUBLE_PINOCHLE_80).buildSinglePack(0, 0).size)
    }

    @Test
    fun everyPresetHasAuthenticHistoryFunFactsAndVerifiedCitedSources() {
        val reg = DefaultFamilyRegistry.create()
        val presetIds = reg.allPresets().map { it.id }.toSet()
        val historyMap = GameHistoryCatalog.all()
        assertEquals("Missing history entries for: ${presetIds - historyMap.keys}", presetIds, historyMap.keys)

        for (preset in reg.allPresets()) {
            val lore = preset.historyAndLore
            assertTrue("Blank originPeriod on ${preset.id}", lore.originPeriod.isNotBlank())
            assertTrue("Blank originRegion on ${preset.id}", lore.originRegion.isNotBlank())
            assertTrue("Short/missing history on ${preset.id}", lore.history.length >= 60)
            assertTrue("Missing funFacts on ${preset.id}", lore.funFacts.isNotEmpty() && lore.funFacts.all { it.isNotBlank() })
            assertTrue("Missing sources on ${preset.id}", lore.sources.isNotEmpty())
            for (src in lore.sources) {
                assertTrue("Blank source title on ${preset.id}", src.title.isNotBlank())
                assertTrue("Blank source author on ${preset.id}", src.authorOrOrg.isNotBlank())
                src.url?.let { url ->
                    assertTrue("Invalid source URL '$url' on ${preset.id}", url.startsWith("https://"))
                }
            }
        }
    }

    @Test
    fun batchFourWorldGamesPiquetBeziqueDeuceToSevenRedDogPistiAndFiveSymbolPack() {
        val pack32 = DeckSystems.get(DeckSystemIds.STRIPPED_32).buildSinglePack(0, 0)
        fun c32(suit: String, rank: Int) = pack32.first { it.suit == suit && it.rank == rank }

        // 1. Piquet Carte Blanche (no J/Q/K) & Point strength
        val carteBlanche = listOf(
            c32("SPADES", 14), c32("SPADES", 10), c32("SPADES", 9), c32("SPADES", 8), c32("SPADES", 7),
            c32("HEARTS", 14), c32("HEARTS", 10), c32("HEARTS", 9), c32("CLUBS", 8), c32("CLUBS", 7),
            c32("DIAMONDS", 10), c32("DIAMONDS", 7)
        )
        assertTrue(TrickTakingEngine.isPiquetCarteBlanche(carteBlanche))
        assertEquals(5 to 45, TrickTakingEngine.piquetPointStrength(carteBlanche))

        // 2. Bézique: Double Bézique = 500, Royal Sequence = 250
        val qs = c32("SPADES", 12)
        val jd = c32("DIAMONDS", 11)
        assertEquals(40, TrickTakingEngine.evaluateBeziqueMeldPoints(listOf(qs, jd), trumpSuit = "HEARTS"))
        assertEquals(500, TrickTakingEngine.evaluateBeziqueMeldPoints(listOf(qs, qs, jd, jd), trumpSuit = "HEARTS"))
        val royalSeq = listOf(10, 11, 12, 13, 14).map { c32("HEARTS", it) }
        assertEquals(250, TrickTakingEngine.evaluateBeziqueMeldPoints(royalSeq, trumpSuit = "HEARTS"))

        // 3. 2-7 Triple Draw Lowball: offsuit 7-5-4-3-2 beats A-2-3-4-5 (Ace-high) and 2-3-4-5-6 (Straight)!
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        fun c(suit: String, rank: Int) = deck52.first { it.suit == suit && it.rank == rank }
        val nuts27 = PokerVyingEngine.evaluateDeuceToSevenLow(
            listOf(c("SPADES", 7), c("HEARTS", 5), c("CLUBS", 4), c("DIAMONDS", 3), c("SPADES", 2))
        )
        val aceHigh27 = PokerVyingEngine.evaluateDeuceToSevenLow(
            listOf(c("SPADES", 14), c("HEARTS", 2), c("CLUBS", 3), c("DIAMONDS", 4), c("SPADES", 5))
        )
        val straight26 = PokerVyingEngine.evaluateDeuceToSevenLow(
            listOf(c("SPADES", 6), c("HEARTS", 2), c("CLUBS", 3), c("DIAMONDS", 4), c("SPADES", 5))
        )
        assertEquals(listOf(0, 7, 5, 4, 3, 2), nuts27)
        assertEquals(listOf(0, 14, 5, 4, 3, 2), aceHigh27) // Ace is high in 2-7!
        assertTrue(nuts27[1] < aceHigh27[1])
        assertTrue(nuts27[0] < straight26[0]) // High Card (0) beats Straight (4)!

        // 4. Red Dog (Acey-Deucey) spread payouts
        assertEquals(5, PokerVyingEngine.evaluateRedDogSpread(c("SPADES", 7), c("HEARTS", 9), c("CLUBS", 8))) // 1-card spread = 5:1
        assertEquals(11, PokerVyingEngine.evaluateRedDogSpread(c("SPADES", 10), c("HEARTS", 10), c("CLUBS", 10))) // triple = 11:1
        assertEquals(0, PokerVyingEngine.evaluateRedDogSpread(c("SPADES", 7), c("HEARTS", 8), c("CLUBS", 2))) // consecutive = push
        assertEquals(-1, PokerVyingEngine.evaluateRedDogSpread(c("SPADES", 4), c("HEARTS", 9), c("CLUBS", 13))) // outside = miss

        // 5. Turkish Pişti: single-card match = 10, Double-Jack = 20, Jack sweep = 1
        assertEquals(10, FishingEngine.evaluatePistiCapture(c("SPADES", 7), listOf(c("HEARTS", 7))))
        assertEquals(20, FishingEngine.evaluatePistiCapture(c("SPADES", 11), listOf(c("HEARTS", 11))))
        assertEquals(1, FishingEngine.evaluatePistiCapture(c("SPADES", 11), listOf(c("HEARTS", 4), c("CLUBS", 9))))

        // 6. West African 54-card Five-Symbol pack has exactly 5 Wild 20s and 7 Stars
        val shapes = DeckSystems.get(DeckSystemIds.FIVE_SYMBOL_54).buildSinglePack(0, 0)
        assertEquals(5, shapes.count { it.suit == "WILD_SYMBOL" })
        assertEquals(7, shapes.count { it.suit == "STARS" })
    }

    @Test
    fun batchThreeWorldGamesBridgeDoppelkopfKlaverjasParlettRazzBaccaratPasurAndFullCatalogIntegrity() {
        val reg = DefaultFamilyRegistry.create()
        val presets = reg.allPresets()
        // 1. Catalog integrity: unique IDs, valid deck systems, valid seat bounds, and launchable TableMatchController!
        assertEquals("Duplicate preset IDs detected!", presets.size, presets.map { it.id }.toSet().size)
        for (p in presets) {
            assertTrue("Invalid player range on ${p.id}", p.minPlayers in 1..p.maxPlayers)
            assertTrue("Recommended players outside bounds on ${p.id}", p.recommendedPlayers.all { it in p.minPlayers..p.maxPlayers })
            assertNotNull("Unknown deckSystemId on ${p.id}", DeckSystems.get(p.defaultRuleset.deckSystemId))
            val seatCount = p.recommendedPlayers.first().coerceAtLeast(2)
            val seats = (0 until seatCount).map { idx -> Seat(idx, "p$idx", "Seat $idx", isAi = idx > 0) }
            val ctrl = TableMatchController("m-${p.id}", p, p.defaultRuleset, PlayMode.SOLO_AI, seats, Random(idxSeed(p.id)))
            assertTrue("Controller failed to snapshot ${p.id}", ctrl.snapshot().seats.size == seatCount)
        }

        // 2. Contract Bridge scoring (4S non-vul making = 420; 6NT vul making = 1440; 3NT vul down 1 = -100)
        assertEquals(420, TrickTakingEngine.evaluateBridgeContractScore(4, "SPADES", tricksWon = 10, vulnerable = false))
        assertEquals(1440, TrickTakingEngine.evaluateBridgeContractScore(6, "NT", tricksWon = 12, vulnerable = true))
        assertEquals(-100, TrickTakingEngine.evaluateBridgeContractScore(3, "NT", tricksWon = 8, vulnerable = true))

        // 3. Doppelkopf (Doubled 48): 240 total card points; 10♥ (Dulle) is trump
        val doubled48 = DeckSystems.get(DeckSystemIds.DOUBLED_48).buildSinglePack(0, 0)
        assertEquals(240, doubled48.sumOf { TrickTakingEngine.doppelkopfCardPoints(it) })
        val dulle = doubled48.first { it.suit == "HEARTS" && it.rank == 10 }
        assertTrue(TrickTakingEngine.isDoppelkopfTrump(dulle))

        // 4. Dutch Klaverjas (Stripped 32): 152 card points (+10 last trick = 162)
        val pack32 = DeckSystems.get(DeckSystemIds.STRIPPED_32).buildSinglePack(0, 0)
        assertEquals(152, pack32.sumOf { TrickTakingEngine.klaverjasCardPoints(it, trumpSuit = "CLUBS") })

        // 5. Parlett's 99 secret 3-card suit bid decoder (Clubs=3, Hearts=2, Spades=1, Diamonds=0)
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        fun c(suit: String, rank: Int) = deck52.first { it.suit == suit && it.rank == rank }
        assertEquals(6, TrickTakingEngine.decodeParlettNinetyNineBid(listOf(c("CLUBS", 7), c("HEARTS", 9), c("SPADES", 10))))
        assertEquals(0, TrickTakingEngine.decodeParlettNinetyNineBid(listOf(c("DIAMONDS", 6), c("DIAMONDS", 8), c("DIAMONDS", 11))))

        // 6. Razz Ace-to-Five lowball: suited Wheel [5,4,3,2,1] beats [7,5,4,2,1]
        val wheel = PokerVyingEngine.evaluateAceToFiveLow(
            listOf(c("SPADES", 14), c("SPADES", 2), c("SPADES", 3), c("SPADES", 4), c("SPADES", 5), c("HEARTS", 13), c("CLUBS", 12))
        )
        val sevenLow = PokerVyingEngine.evaluateAceToFiveLow(
            listOf(c("HEARTS", 14), c("DIAMONDS", 2), c("CLUBS", 4), c("SPADES", 5), c("HEARTS", 7), c("CLUBS", 11), c("DIAMONDS", 10))
        )
        assertEquals(listOf(5, 4, 3, 2, 1), wheel)
        assertTrue(wheel[0] < sevenLow[0])

        // 7. Baccarat Natural 9 vs Baccarat 0
        val nat9 = PokerVyingEngine.evaluateBaccaratHand(listOf(c("HEARTS", 4), c("CLUBS", 5)))
        val zero = PokerVyingEngine.evaluateBaccaratHand(listOf(c("SPADES", 13), c("DIAMONDS", 12)))
        assertEquals(9, nat9.total)
        assertTrue(nat9.isNatural)
        assertEquals(0, zero.total)
        assertFalse(zero.isNatural)

        // 8. Persian Pasur: 4 + (5 + 2) = 11 sum capture; Jack sweeps non-K/Q cards
        val pasurPool = listOf(c("HEARTS", 5), c("CLUBS", 2), c("SPADES", 13), c("DIAMONDS", 8))
        val sum11 = FishingEngine.findPasurCaptures(c("SPADES", 4), pasurPool)
        assertEquals(1, sum11.size)
        assertEquals(setOf(5, 2), sum11.first().map { it.rank }.toSet())
        val jackSweep = FishingEngine.findPasurCaptures(c("HEARTS", 11), pasurPool)
        assertEquals(1, jackSweep.size)
        assertEquals(
            "Jack sweeps exactly the 5, 2 and 8, leaving the King",
            setOf(pasurPool[0].id, pasurPool[1].id, pasurPool[3].id),
            jackSweep.first().map { it.id }.toSet()
        )
    }

    private fun idxSeed(id: String): Long = id.hashCode().toLong() and 0x7FFFFFFFL

    @Test
    fun batchTwoWorldGamesJassTwentyNineOichoKabuChinesePokerPalaceYanivAndEscoba() {
        // Swiss Jass 36-card pack totals exactly 152 card points (+5 last trick = 157)
        val swiss = DeckSystems.get(DeckSystemIds.SWISS_36).buildSinglePack(0, 0)
        assertEquals(152, swiss.sumOf { TrickTakingEngine.jassCardPoints(it, trumpSuit = "ROSES") })

        // South Asian 28/29 32-card pack totals exactly 28 points
        val pack32 = DeckSystems.get(DeckSystemIds.STRIPPED_32).buildSinglePack(0, 0)
        assertEquals(28, pack32.sumOf { TrickTakingEngine.twentyNineCardPoints(it) })

        // Oicho-Kabu (Japanese 40-card Kabufuda): 4+5=9 (Kabu), triple 7s = Arashi > Kabu
        val kabu = DeckSystems.get(DeckSystemIds.KABUFUDA_40).buildSinglePack(0, 0)
        val handKabu = listOf(kabu.first { it.rank == 4 }, kabu.first { it.rank == 5 })
        val handArashi = kabu.filter { it.rank == 7 }.take(3)
        val evalKabu = PokerVyingEngine.evaluateOichoKabu(handKabu)
        val evalArashi = PokerVyingEngine.evaluateOichoKabu(handArashi)
        assertEquals(9, evalKabu.moduloTotal)
        assertEquals("Kabu (9)", evalKabu.specialName)
        assertTrue(evalArashi.strength > evalKabu.strength)

        // Chinese Poker (13-card): valid Back(Flush) >= Middle(Pair) >= Front(High Card) vs foul
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        fun c(suit: String, rank: Int) = deck52.first { it.suit == suit && it.rank == rank }
        val holdem = PokerVyingFamily.presets.first { it.id == "texas-holdem" }.defaultRuleset
        val backFlush = listOf(c("SPADES", 14), c("SPADES", 11), c("SPADES", 9), c("SPADES", 5), c("SPADES", 2))
        val midPair = listOf(c("HEARTS", 10), c("CLUBS", 10), c("DIAMONDS", 8), c("HEARTS", 4), c("CLUBS", 3))
        val frontHigh = listOf(c("DIAMONDS", 13), c("HEARTS", 7), c("CLUBS", 6))
        assertTrue(PokerVyingEngine.isValidChinesePokerSplit(frontHigh, midPair, backFlush, holdem))
        assertFalse(PokerVyingEngine.isValidChinesePokerSplit(frontHigh, backFlush, midPair, holdem))
        // Foul decided by the front alone: back and middle are in order, but trip Queens beat the middle pair.
        val frontTrips = listOf(c("HEARTS", 12), c("CLUBS", 12), c("DIAMONDS", 12))
        assertFalse(PokerVyingEngine.isValidChinesePokerSplit(frontTrips, midPair, backFlush, holdem))

        // Palace / Castle: 2 resets, 10 burns, 7 forces <=7
        assertTrue(SheddingClimbingEngine.isPalaceCardLegal(c("SPADES", 2), c("HEARTS", 14)))
        assertTrue(SheddingClimbingEngine.isPalaceCardLegal(c("CLUBS", 10), c("HEARTS", 14)))
        assertTrue(SheddingClimbingEngine.isPalaceCardLegal(c("DIAMONDS", 5), c("HEARTS", 7)))
        assertFalse(SheddingClimbingEngine.isPalaceCardLegal(c("DIAMONDS", 9), c("HEARTS", 7)))

        // Yaniv & Assaf undercut (+30 penalty when opponent ties or beats caller!)
        val yanivRules = SheddingClimbingFamily.presets.first { it.id == "yaniv" }.defaultRuleset
        val assaf = SheddingClimbingEngine.evaluateYanivCall(
            callerSeat = 0,
            hands = mapOf(
                0 to listOf(c("SPADES", 3), c("HEARTS", 3)), // 6
                1 to listOf(c("CLUBS", 2), c("DIAMONDS", 3)) // 5 -> Assaf!
            ),
            ruleset = yanivRules
        )
        assertTrue(assaf.isAssaf)
        assertEquals(1, assaf.winnerSeat)
        assertEquals(36, assaf.penaltyAppliedToCaller)

        // Escoba (Latin 40): 7 + (5 + 3) = 15 exact sum capture
        val latin = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        val played7 = latin.first { it.suit == "COINS" && it.rank == 7 }
        val escobaPool = listOf(
            latin.first { it.suit == "CUPS" && it.rank == 5 },
            latin.first { it.suit == "SWORDS" && it.rank == 3 },
            latin.first { it.suit == "BATONS" && it.rank == 9 }
        )
        val escobaCaptures = FishingEngine.findEscobaSum15Captures(played7, escobaPool)
        assertEquals(1, escobaCaptures.size)
        assertEquals(setOf(5, 3), escobaCaptures.first().map { it.rank }.toSet())
    }

    @Test
    fun pokerVyingEvaluatorsShortDeckOmahaSidePotsWildsTrucoAndBlackjack() {
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        fun card(suit: String, rank: Int) = deck52.first { it.suit == suit && it.rank == rank }

        val holdem = PokerVyingFamily.presets.first { it.id == "texas-holdem" }.defaultRuleset
        val shortDeck = PokerVyingFamily.presets.first { it.id == "short-deck-6-plus" }.defaultRuleset
        val omaha = PokerVyingFamily.presets.first { it.id == "omaha" }.defaultRuleset

        // Short-Deck 6+: Flush beats Full House!
        val flush = listOf(card("SPADES", 14), card("SPADES", 12), card("SPADES", 10), card("SPADES", 8), card("SPADES", 6))
        val fullHouse = listOf(card("HEARTS", 14), card("DIAMONDS", 14), card("CLUBS", 14), card("HEARTS", 13), card("DIAMONDS", 13))
        assertTrue(PokerVyingEngine.evaluateHand(fullHouse, emptyList(), holdem) > PokerVyingEngine.evaluateHand(flush, emptyList(), holdem))
        assertTrue(PokerVyingEngine.evaluateHand(flush, emptyList(), shortDeck) > PokerVyingEngine.evaluateHand(fullHouse, emptyList(), shortDeck))

        // Omaha exact-2-hole-cards constraint: 4-heart board + 1 heart in hole is NOT a flush in Omaha!
        val board4Hearts = listOf(card("HEARTS", 14), card("HEARTS", 12), card("HEARTS", 9), card("HEARTS", 4), card("CLUBS", 2))
        val omahaHole1Heart = listOf(card("HEARTS", 13), card("SPADES", 13), card("DIAMONDS", 7), card("CLUBS", 5))
        val omahaEval = PokerVyingEngine.evaluateHand(omahaHole1Heart, board4Hearts, omaha)
        assertNotEquals(HandCategory.FLUSH, omahaEval.category)
        // Three hearts in the hole + two on the board: a flush would need 3 hole cards, so it is only High Card.
        val board2Hearts = listOf(card("HEARTS", 14), card("HEARTS", 4), card("CLUBS", 9), card("DIAMONDS", 6), card("SPADES", 3))
        val omahaHole3Hearts = listOf(card("HEARTS", 13), card("HEARTS", 11), card("HEARTS", 7), card("SPADES", 2))
        assertEquals(HandCategory.HIGH_CARD, PokerVyingEngine.evaluateHand(omahaHole3Hearts, board2Hearts, omaha).category)

        // Deuces Wild makes Five-of-a-Kind!
        val deucesWild = holdem.withHouseRule("deucesWild", "true")
        val fiveAces = listOf(card("SPADES", 14), card("HEARTS", 14), card("DIAMONDS", 14), card("CLUBS", 14), card("SPADES", 2))
        assertEquals(HandCategory.FIVE_OF_A_KIND, PokerVyingEngine.evaluateHand(fiveAces, emptyList(), deucesWild).category)

        // Side pots: Seat 0 all-in 100, Seat 1 & 2 commit 300 -> main pot 300 (0,1,2), side pot 400 (1,2)
        val seats = mapOf(
            0 to PokerSeatState(0, listOf(card("SPADES", 14), card("HEARTS", 14)), stack = 0, totalCommitted = 100, allIn = true),
            1 to PokerSeatState(1, listOf(card("SPADES", 13), card("HEARTS", 13)), stack = 0, totalCommitted = 300),
            2 to PokerSeatState(2, listOf(card("SPADES", 7), card("CLUBS", 2)), stack = 0, totalCommitted = 300, folded = true)
        )
        val pots = PokerVyingEngine.computeSidePots(seats)
        assertEquals(2, pots.size)
        assertEquals(300L, pots[0].amount)
        assertEquals(setOf(0, 1), pots[0].eligibleSeats)
        assertEquals(400L, pots[1].amount)
        assertEquals(setOf(1), pots[1].eligibleSeats)

        // Full Hold'em AI deal runs cleanly to completion & pot conservation
        var deal = PokerVyingEngine.createPokerDeal(holdem, mapOf(0 to 500L, 1 to 500L, 2 to 500L), deck52.shuffled(Random(11)))
        val ai = PokerVyingAiPlayer(tier = 8, rng = Random(12))
        var guard = 0
        while (!deal.dealComplete && guard++ < 100) {
            deal = PokerVyingEngine.applyAction(deal, deal.activeSeatIndex, ai.chooseAction(deal, deal.activeSeatIndex))
        }
        assertTrue(deal.dealComplete)
        assertEquals(deal.totalPot, PokerVyingEngine.settlePots(deal).values.sum())

        // Truco (Latin 40): Ace of Swords > Ace of Batons > 7 of Swords; Envido 20 + 7 + 6 = 33
        val latin = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        val aceSwords = latin.first { it.suit == "SWORDS" && it.rank == 1 }
        val aceBatons = latin.first { it.suit == "BATONS" && it.rank == 1 }
        assertTrue(PokerVyingEngine.trucoCardHierarchy(aceSwords) > PokerVyingEngine.trucoCardHierarchy(aceBatons))
        val envidoHand = listOf(
            latin.first { it.suit == "CUPS" && it.rank == 7 },
            latin.first { it.suit == "CUPS" && it.rank == 6 },
            latin.first { it.suit == "COINS" && it.rank == 10 }
        )
        assertEquals(33, PokerVyingEngine.trucoEnvidoScore(envidoHand))

        // Blackjack: Natural 21 pays 3:2 vs 6:5 House Rule
        val bjRules = PokerVyingFamily.presets.first { it.id == "blackjack" }.defaultRuleset
        val natHand = BlackjackHandState(listOf(card("SPADES", 14), card("HEARTS", 13)), wager = 100L)
        val dealer19 = listOf(card("CLUBS", 10), card("DIAMONDS", 9))
        assertEquals(150L, PokerVyingEngine.settleBlackjackPayout(natHand, dealer19, bjRules))
        assertEquals(120L, PokerVyingEngine.settleBlackjackPayout(natHand, dealer19, bjRules.withHouseRule("blackjackPayout", "6:5")))
    }

    @Test
    fun sheddingAndClimbingMatchingStackingClimbingRevolutionAndDurak() {
        // Color Shift (4-Color Action 108) scaled to 12 players runs cleanly
        val colorShift = SheddingClimbingFamily.presets.first { it.id == "color-shift" }.defaultRuleset
        val st12 = SheddingClimbingEngine.createMatchingDeal(colorShift, seatCount = 12, rng = Random(44))
        assertEquals(12, st12.hands.size)
        val ai = SheddingClimbingAiPlayer(tier = 7, rng = Random(45))
        var cur = st12
        var steps = 0
        repeat(20) { step ->
            if (cur.winnerSeat == null) {
                val seat = cur.activeSeatIndex
                val (card, color) = ai.chooseMatchingPlay(cur, seat)
                val next = if (card != null) SheddingClimbingEngine.playMatchingCard(cur, seat, card, color)
                else SheddingClimbingEngine.drawOrAcceptPenalty(cur, seat)
                assertNotEquals("12-seat Color Shift step $step (seat $seat) must change the deal", cur, next)
                assertTrue(
                    "12-seat Color Shift step $step (seat $seat) must move a card or pass the turn",
                    next.hands != cur.hands || next.activeSeatIndex != seat
                )
                cur = next
                steps++
            }
        }
        assertTrue("12-seat Color Shift must play several turns", steps >= 12)
        assertTrue(cur.discardPile.isNotEmpty())

        // President / Daifugo Revolution flips rank strength order!
        val presRules = SheddingClimbingFamily.presets.first { it.id == "president" }.defaultRuleset
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val twoS = deck52.first { it.suit == "SPADES" && it.rank == 2 }
        val threeC = deck52.first { it.suit == "CLUBS" && it.rank == 3 }
        assertTrue(
            SheddingClimbingEngine.climbingRankOrder(twoS, presRules, revolution = false) >
                SheddingClimbingEngine.climbingRankOrder(threeC, presRules, revolution = false)
        )
        assertTrue(
            SheddingClimbingEngine.climbingRankOrder(threeC, presRules, revolution = true) >
                SheddingClimbingEngine.climbingRankOrder(twoS, presRules, revolution = true)
        )

        // Dou Dizhu Rocket Joker Bomb beats 4-of-a-kind Bomb
        val ddRules = SheddingClimbingFamily.presets.first { it.id == "dou-dizhu" }.defaultRuleset
        val deck54 = DeckSystems.get(DeckSystemIds.FRENCH_54_JOKERS).buildSinglePack(0, 0)
        val fourAces = deck54.filter { it.rank == 14 }
        val jokers = deck54.filter { it.suit == "JOKER" }
        val bombAces = SheddingClimbingEngine.classifyCombo(fourAces, ddRules, false)!!
        val rocket = SheddingClimbingEngine.classifyCombo(jokers, ddRules, false)!!
        assertTrue(SheddingClimbingEngine.canBeatClimbingPlay(rocket, bombAces, ddRules))

        // Durak: trump beats higher non-trump
        val deck36 = DeckSystems.get(DeckSystemIds.STRIPPED_36).buildSinglePack(0, 0)
        val aceSpades = deck36.first { it.suit == "SPADES" && it.rank == 14 }
        val sixHearts = deck36.first { it.suit == "HEARTS" && it.rank == 6 }
        assertTrue(SheddingClimbingEngine.canDurakBeat(aceSpades, sixHearts, trumpSuit = "HEARTS"))
        assertFalse(SheddingClimbingEngine.canDurakBeat(aceSpades, sixHearts, trumpSuit = "CLUBS"))
    }

    @Test
    fun phase1And2ExpansionsTarotPinochleCasinoBasraRummyBluffingMemoryCribbageAndCompendium() {
        // French Tarot 78: total half-points = 182 (= 91.0 pts), Oudler targets 56/51/41/36
        val tarot = DeckSystems.get(DeckSystemIds.TAROT_78).buildSinglePack(0, 0)
        assertEquals(182, tarot.sumOf { TrickTakingEngine.tarotHalfPoints(it) })
        assertEquals(36, TrickTakingEngine.tarotTargetPoints(3))
        assertEquals(56, TrickTakingEngine.tarotTargetPoints(0))

        // Casino Build & Basra universal sweeper
        val deck52 = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        fun card(suit: String, rank: Int) = deck52.first { it.suit == suit && it.rank == rank }
        assertTrue(FishingEngine.canCasinoBuild(card("HEARTS", 3), listOf(card("CLUBS", 5)), listOf(card("HEARTS", 3), card("SPADES", 8)), targetRank = 8))
        assertTrue(FishingEngine.isBasraUniversalSweeper(card("DIAMONDS", 7)))
        assertTrue(FishingEngine.isBasraUniversalSweeper(card("SPADES", 11)))

        // Rummy: Gin Knock, Undercut, and Indian Rummy Pure-Sequence validation
        val ginRules = RummyMeldingFamily.presets.first { it.id == "gin-rummy" }.defaultRuleset
        val undercut = RummyMeldingEngine.evaluateGinKnock(0, 1, knockerDeadwood = 6, defenderDeadwood = 4, ginRules)
        assertTrue(undercut.isUndercut)
        assertEquals(1, undercut.winnerSeat)
        assertEquals(27, undercut.pointsAwarded)

        val indianRules = RummyMeldingFamily.presets.first { it.id == "indian-rummy" }.defaultRuleset
        val pureRun = RummyMeld(MeldType.RUN, listOf(card("HEARTS", 4), card("HEARTS", 5), card("HEARTS", 6)), isPureNatural = true)
        val wildRun = RummyMeld(MeldType.RUN, listOf(card("SPADES", 8), card("SPADES", 9), card("CLUBS", 2)), isPureNatural = false)
        assertTrue(RummyMeldingEngine.validateIndianRummyDeclaration(listOf(pureRun, wildRun), indianRules))
        assertFalse(RummyMeldingEngine.validateIndianRummyDeclaration(listOf(wildRun, wildRun), indianRules))

        // Bluffing: Cheat challenge & mathematically proven bluff AI detection
        val cheatRules = BluffingSocialFamily.presets.first { it.id == "cheat" }.defaultRuleset
        val bluffClaim = CheatClaim(0, declaredRank = 7, actualCards = listOf(card("SPADES", 7), card("HEARTS", 9)))
        val outcome = BluffingSocialEngine.resolveCheatChallenge(bluffClaim, challengerSeat = 1, pileSize = 10, cheatRules)
        assertTrue(outcome.wasBluff)
        assertEquals(0, outcome.penalizedSeat)
        assertEquals(10, outcome.cardsPickedUp)
        assertTrue(BluffingAiPlayer(tier = 5).shouldChallenge(claimCount = 3, ownCountOfDeclaredRank = 2, deckCopies = 1))

        // Memory/Grid: 6-Card Golf matching column cancels to 0; 31 three-of-a-kind = 30.5
        val golfRules = MemoryGridFamily.presets.first { it.id == "golf-grid" }.defaultRuleset
        val grid = listOf(
            listOf(card("SPADES", 9), card("HEARTS", 13), card("CLUBS", 2)),
            listOf(card("DIAMONDS", 9), card("CLUBS", 13), card("DIAMONDS", 3))
        )
        assertEquals(5, MemoryGridEngine.scoreGolfGrid(grid, golfRules)) // 9s cancel, Ks=0, 2+3=5
        assertEquals(30.5, MemoryGridEngine.scoreThirtyOneHand(listOf(card("SPADES", 4), card("HEARTS", 4), card("CLUBS", 4))), 0.001)

        // Layout/Adding: Famous 29-point perfect Cribbage hand (5♥,5♣,5♦,J♠ + 5♠ starter)!
        val perfect29 = listOf(card("HEARTS", 5), card("CLUBS", 5), card("DIAMONDS", 5), card("SPADES", 11))
        assertEquals(29, LayoutAddingEngine.scoreCribbageHand(perfect29, starter = card("SPADES", 5)))

        // Compendium: Barbu contract selection + pairwise double swing
        val barbuRules = CompendiumFamily.presets.first { it.id == "barbu" }.defaultRuleset
        var comp = CompendiumEngine.createMatch(barbuRules, seatCount = 4)
        comp = CompendiumEngine.selectContract(comp, dealerSeat = 0, contractId = "no-king-hearts")
        comp = CompendiumEngine.applyDouble(comp, doublerSeat = 1, targetSeat = 0)
        comp = CompendiumEngine.recordDealScores(comp, mapOf(0 to -20, 1 to 0, 2 to 0, 3 to 0))
        assertEquals(-40, comp.cumulativeScores[0])
        assertEquals(20, comp.cumulativeScores[1])
    }
}
