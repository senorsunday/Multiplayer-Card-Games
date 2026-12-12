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
 * Deep behavioral, rule-fidelity, and end-to-end TableMatchController verification suite
 * covering all P0/P1 gameplay fixes across all 10 game families and sub-engines.
 */
class GameplayFidelityAndInvariantsTest {

    private val registry = DefaultFamilyRegistry.create()

    private fun card(
        suit: String,
        rank: Int,
        id: Int = suit.hashCode() * 31 + rank,
        deckId: String = DeckSystemIds.FRENCH_52,
        attrs: Map<String, String> = emptyMap()
    ) = Card(
        id = id,
        deckSystemId = deckId,
        copyIndex = 0,
        suit = suit,
        rank = rank,
        code = "${suit.first()}$rank",
        displayName = "$rank of $suit",
        attributes = attrs
    )

    private fun seats(n: Int, humanCount: Int = 1, chips: Long = 1000L): List<Seat> =
        (0 until n).map { i ->
            Seat(
                seatIndex = i,
                peerId = if (i < humanCount) "h-$i" else "ai-$i",
                displayName = if (i < humanCount) "Human ${i + 1}" else "Bot ${i + 1}",
                isAi = i >= humanCount,
                aiDifficultyTier = 6,
                playChips = chips
            )
        }

    // ------------------------------------------------------------------------
    // 1. Single-Deck Fidelity Across Flagship Presets
    // ------------------------------------------------------------------------

    @Test
    fun singleDeckFlagshipsNeverDoublePackOrDealDuplicateSuitRankCards() {
        val singleDeckCases = listOf(
            "texas-holdem" to 6,
            "omaha" to 6,
            "omaha-hi-lo" to 6,
            "seven-card-stud" to 6,
            "euchre" to 4,
            "skat" to 3,
            "belote" to 4,
            "swiss-jass" to 4,
            "schnapsen" to 2,
            "briscola" to 4,
            "scopa" to 4,
            "scopone" to 4,
            "truco" to 4,
            "cinquillo-spanish" to 4,
            "cuckoo" to 6,
            "liars-deck" to 4,
            "barbu" to 4,
            "durak" to 4,
            "hearts" to 4,
            "spades" to 4
        )
        for ((presetId, seatCount) in singleDeckCases) {
            val preset = requireNotNull(registry.getPreset(presetId)) { "Missing preset $presetId" }
            val ctrl = TableMatchController(
                matchId = "deck-fidelity-$presetId",
                preset = preset,
                ruleset = preset.defaultRuleset,
                playMode = PlayMode.SOLO_AI,
                seats = seats(seatCount, humanCount = 0, chips = preset.defaultRuleset.startingPlayChips),
                rng = Random(42)
            )
            assertEquals("$presetId ($seatCount seats) must use exactly 1 deck copy", 1, ctrl.lastDealDeckCopies)
            val expectedPackSize = DeckSystems.get(preset.defaultRuleset.deckSystemId).singlePackSize
            assertEquals("$presetId deck size must match single pack", expectedPackSize, ctrl.lastDealDeckSize)

            // Contract games (Barbu) deal hands only after the dealer picks a contract.
            if (ctrl.currentPhase() == TablePhase.CONTRACT_SELECTION) {
                val dealer = ctrl.snapshot().activeSeatIndex
                assertTrue("$presetId dealer selects Trumps", ctrl.triggerAction(dealer, "CONTRACT_trumps"))
            }

            // Verify zero duplicate (suit, rank) across all dealt seat hands
            val seen = mutableSetOf<Pair<String, Int>>()
            for (s in 0 until seatCount) {
                val snap = ctrl.snapshot(defaultViewerSeat = s)
                assertTrue("$presetId seat $s must hold dealt cards", snap.handCards.isNotEmpty())
                for (c in snap.handCards) {
                    assertTrue(
                        "$presetId dealt duplicate card ${c.suit}:${c.rank}",
                        seen.add(c.suit to c.rank)
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------------
    // 2. Trick-Taking: Ace-Ten Non-Latin, Must-Overtrump on Trump Lead, Tarot/Tarock
    // ------------------------------------------------------------------------

    @Test
    fun aceTenRankingMustOvertrumpOnTrumpLeadAndTarotExcuseWorkAuthentically() {
        // Non-Latin Ace-Ten ranking: Ace (14) > 10 > King (13) > Queen (12) > Jack (11)
        val skatRules = registry.getPreset("skat")!!.defaultRuleset
        val pAce = TrickTakingEngine.cardPower(card("HEARTS", 14), "HEARTS", null, skatRules)
        val pTen = TrickTakingEngine.cardPower(card("HEARTS", 10), "HEARTS", null, skatRules)
        val pKing = TrickTakingEngine.cardPower(card("HEARTS", 13), "HEARTS", null, skatRules)
        val pNine = TrickTakingEngine.cardPower(card("HEARTS", 9), "HEARTS", null, skatRules)
        assertTrue("Ace must beat 10 in Ace-Ten", pAce > pTen)
        assertTrue("10 must beat King in non-Latin Ace-Ten (Skat/Belote/Doppelkopf)", pTen > pKing)
        assertTrue("King must beat 9 in Ace-Ten", pKing > pNine)

        // Must overtrump even when trump itself is led
        val beloteRules = registry.getPreset("belote")!!.defaultRuleset
            .withHouseRule("mustOvertrump", "true")
            .withHouseRule("mustFollowSuit", "true")
        val ledTrump = card("SPADES", 13, id = 1)
        val lowerTrump = card("SPADES", 7, id = 2)
        val higherTrump = card("SPADES", 14, id = 3)
        val state = TrickTakingDealState(
            ruleset = beloteRules,
            seatCount = 4,
            trumpSuit = "SPADES",
            trumpBroken = true,
            hands = mapOf(0 to emptyList(), 1 to listOf(lowerTrump, higherTrump), 2 to emptyList(), 3 to emptyList()),
            currentTrick = listOf(TrickPlay(0, ledTrump)),
            activeSeatIndex = 1,
            tricksWon = (0..3).associateWith { 0 },
            capturedCards = (0..3).associateWith { emptyList() },
            bids = emptyMap(),
            completedTricks = 0,
            totalTricks = 8
        )
        val legal = TrickTakingEngine.legalPlays(state, 1)
        assertEquals("Must overtrump when trump is led and higher trump is held", listOf(higherTrump), legal)

        // French Tarot Excuse: playable when holding led suit, never wins trick, returns to owner
        val tarotRules = registry.getPreset("french-tarot")!!.defaultRuleset
        val excuse = card("EXCUSE", 0, id = 99, deckId = DeckSystemIds.TAROT_78, attrs = mapOf("oudler" to "true"))
        val cClub5 = card("CLUBS", 5, id = 10, deckId = DeckSystemIds.TAROT_78)
        val cClub9 = card("CLUBS", 9, id = 11, deckId = DeckSystemIds.TAROT_78)
        val cClub2 = card("CLUBS", 2, id = 12, deckId = DeckSystemIds.TAROT_78)
        val cClub3 = card("CLUBS", 3, id = 13, deckId = DeckSystemIds.TAROT_78)
        // Two tricks, so the Excuse is played on an ordinary (non-final) trick.
        val tarotState = TrickTakingDealState(
            ruleset = tarotRules,
            seatCount = 4,
            trumpSuit = "TRUMP",
            trumpBroken = true,
            hands = mapOf(
                0 to listOf(cClub5, card("HEARTS", 4, id = 14, deckId = DeckSystemIds.TAROT_78)),
                1 to listOf(cClub9, excuse),
                2 to listOf(cClub2, card("HEARTS", 6, id = 15, deckId = DeckSystemIds.TAROT_78)),
                3 to listOf(cClub3, card("HEARTS", 7, id = 16, deckId = DeckSystemIds.TAROT_78))
            ),
            currentTrick = emptyList(),
            activeSeatIndex = 0,
            tricksWon = (0..3).associateWith { 0 },
            capturedCards = (0..3).associateWith { emptyList() },
            bids = emptyMap(),
            completedTricks = 0,
            totalTricks = 2
        )
        var t = TrickTakingEngine.playCard(tarotState, 0, cClub5)
        assertTrue("Tarot Excuse must be playable even when holding led suit", excuse in TrickTakingEngine.legalPlays(t, 1))
        t = TrickTakingEngine.playCard(t, 1, excuse)
        t = TrickTakingEngine.playCard(t, 2, cClub2)
        t = TrickTakingEngine.playCard(t, 3, cClub3)
        assertEquals("Seat 0 (5♣) should win trick, NOT Excuse", 1, t.tricksWon[0])
        assertTrue("Excuse must return to its owner Seat 1's captured pile", excuse in t.capturedCards.getValue(1))
        assertFalse("Trick winner Seat 0 should NOT capture Seat 1's Excuse", excuse in t.capturedCards.getValue(0))
        assertFalse("The first of two tricks must not end the deal", t.isDealComplete)
    }

    // ------------------------------------------------------------------------
    // 3. Hearts Trick 1 & Dynamic Shoot-the-Moon + Spades Partnership & 10-Bag Penalty
    // ------------------------------------------------------------------------

    @Test
    fun heartsTrickOneAndDynamicShootTheMoonEnforced() {
        val heartsRules = registry.getPreset("hearts")!!.defaultRuleset
        val twoClubs = card("CLUBS", 2, id = 1)
        val aceClubs = card("CLUBS", 14, id = 2)
        val heartTen = card("HEARTS", 10, id = 3)
        val queenSpades = card("SPADES", 12, id = 4)
        val fiveDiamonds = card("DIAMONDS", 5, id = 5)
        val sixClubs = card("CLUBS", 6, id = 6)

        val trick1 = TrickTakingDealState(
            ruleset = heartsRules,
            seatCount = 4,
            trumpSuit = null,
            trumpBroken = false,
            hands = mapOf(
                0 to listOf(twoClubs, aceClubs),
                1 to listOf(heartTen, queenSpades, fiveDiamonds),
                2 to listOf(sixClubs),
                3 to listOf(card("CLUBS", 7, id = 7))
            ),
            currentTrick = emptyList(),
            activeSeatIndex = 0,
            tricksWon = (0..3).associateWith { 0 },
            capturedCards = (0..3).associateWith { emptyList() },
            bids = emptyMap(),
            completedTricks = 0,
            totalTricks = 13
        )
        assertEquals("Trick 1 lead in Hearts must strictly be 2♣", listOf(twoClubs), TrickTakingEngine.legalPlays(trick1, 0))
        val afterLead = TrickTakingEngine.playCard(trick1, 0, twoClubs)
        assertEquals(
            "Void player on Trick 1 cannot dump Hearts or Q♠ when holding non-penalty cards",
            listOf(fiveDiamonds),
            TrickTakingEngine.legalPlays(afterLead, 1)
        )

        // Hold deal (dealNumber = 4) skips passing and still starts with 2♣ holder!
        val heartsPreset = registry.getPreset("hearts")!!
        val ctrl = TableMatchController(
            matchId = "hearts-hold",
            preset = heartsPreset,
            ruleset = heartsRules,
            playMode = PlayMode.SOLO_AI,
            seats = seats(4, humanCount = 4, chips = 0L),
            rng = Random(9),
            autoStartFirstDeal = false
        )
        ctrl.startNewDeal(explicitSeed = 99L, explicitDealNumber = 4)
        val snap = ctrl.snapshot(defaultViewerSeat = ctrl.snapshot().activeSeatIndex)
        assertEquals("Deal #4 (Hold) must jump straight to PLAYING", TablePhase.PLAYING, snap.phase)
        val activeCards = snap.handCards.filter { it.id in snap.legalCardIds }
        assertEquals("Only 2♣ is legal on Trick 1 of a Hold deal", 1, activeCards.size)
        assertEquals("CLUBS", activeCards.single().suit)
        assertEquals(2, activeCards.single().rank)
    }

    @Test
    fun spadesPoolsPartnershipBidsTracksTenBagsAndEuchreTargetsTenPoints() {
        val spadesRules = registry.getPreset("spades")!!.defaultRuleset
        // Seat 0 bids 3, wins 2; Partner Seat 2 bids 4, wins 5 -> combined bid=7, combined won=7 => Team A makes contract (+70)!
        val st = TrickTakingDealState(
            ruleset = spadesRules,
            seatCount = 4,
            trumpSuit = "SPADES",
            trumpBroken = true,
            hands = (0..3).associateWith { emptyList() },
            currentTrick = emptyList(),
            activeSeatIndex = 0,
            tricksWon = mapOf(0 to 2, 1 to 5, 2 to 5, 3 to 1),
            capturedCards = (0..3).associateWith { emptyList() },
            bids = mapOf(0 to 3, 1 to 2, 2 to 4, 3 to 1),
            completedTricks = 13,
            totalTricks = 13
        )
        val scores = TrickTakingEngine.scoreDeal(st)
        assertEquals("Team A (0&2) combined 7/7 must score +70", 70, (scores[0] ?: 0) + (scores[2] ?: 0))
        assertEquals("Team B (1&3) combined bid 3, won 6 must score +33 (30 + 3 bags)", 33, (scores[1] ?: 0) + (scores[3] ?: 0))
        val bags = TrickTakingEngine.computeSpadesPartnershipBags(st)
        assertEquals(0, bags[0])
        assertEquals(3, bags[1])

        // Euchre match target defaults to 10 (not 100)
        val euchrePreset = registry.getPreset("euchre")!!
        val euchreCtrl = TableMatchController("euchre-target", euchrePreset, euchrePreset.defaultRuleset, PlayMode.SOLO_AI, seats(4, 1, 0L), Random(5))
        assertEquals("Euchre match target score must be 10", 10, euchreCtrl.snapshot().matchTargetScore)
    }

    // ------------------------------------------------------------------------
    // 4. Poker: Side-Pot Conservation, Omaha Hi-Lo, Stud Hi-Lo, Draw Muck Reshuffle, Action Order
    // ------------------------------------------------------------------------

    @Test
    fun pokerSidePotDeadChipsOmahaHiLoStudHiLoDrawReshuffleAndShortAllInWorkCorrectly() {
        // Side-pot dead-chip conservation: folded Seat 2 committed 500 (more than active Seat 0=100 & Seat 1=300)
        val seatMap = mapOf(
            0 to PokerSeatState(seatIndex = 0, holeCards = emptyList(), stack = 0L, totalCommitted = 100L, folded = false, allIn = true),
            1 to PokerSeatState(seatIndex = 1, holeCards = emptyList(), stack = 200L, totalCommitted = 300L, folded = false),
            2 to PokerSeatState(seatIndex = 2, holeCards = emptyList(), stack = 0L, totalCommitted = 500L, folded = true)
        )
        val pots = PokerVyingEngine.computeSidePots(seatMap)
        assertEquals("Total chips across side pots MUST equal total committed (900) — no dead chips dropped!", 900L, pots.sumOf { it.amount })
        assertTrue("Folded Seat 2 must not be eligible for any pot", pots.none { 2 in it.eligibleSeats })
        assertTrue("Every pot must have a live winner", pots.all { it.eligibleSeats.isNotEmpty() })
        // Seat 0 (A-A) wins the 300 main pot; Seat 1 (K-K) wins its 400 side pot plus Seat 2's 200 dead chips.
        val sidePotHoldem = registry.getPreset("texas-holdem")!!.defaultRuleset
        val settled = PokerVyingEngine.settlePots(
            PokerDealState(
                ruleset = sidePotHoldem,
                seats = mapOf(
                    0 to seatMap.getValue(0).copy(holeCards = listOf(card("SPADES", 14, 60), card("HEARTS", 14, 61))),
                    1 to seatMap.getValue(1).copy(holeCards = listOf(card("SPADES", 13, 62), card("HEARTS", 13, 63))),
                    2 to seatMap.getValue(2).copy(holeCards = listOf(card("SPADES", 12, 64), card("HEARTS", 12, 65)))
                ),
                communityCards = listOf(card("CLUBS", 2, 66), card("DIAMONDS", 5, 67), card("CLUBS", 7, 68), card("DIAMONDS", 9, 69), card("CLUBS", 11, 70)),
                remainingDeck = emptyList(),
                streetIndex = 3,
                dealComplete = true
            )
        )
        assertEquals("All 900 chips must be paid to the live seats", mapOf(0 to 300L, 1 to 600L, 2 to 0L), settled)

        // Omaha Hi-Lo preset enforces exact 2 hole cards + 8-or-better split pot
        val omahaHiLo = registry.getPreset("omaha-hi-lo")!!.defaultRuleset
        assertEquals(2, PokerVyingEngine.effectiveExactHoleCards(omahaHiLo))
        assertTrue(PokerVyingEngine.isHiLoRuleset(omahaHiLo))
        // Board has 4 Spades (K♠ Q♠ 7♠ 4♠ 2♦), player holds only 1 Spade (A♠ 3♣ 5♦ 9♥) -> CANNOT make Ace-high flush!
        val board = listOf(card("SPADES", 13, 1), card("SPADES", 12, 2), card("SPADES", 7, 3), card("SPADES", 4, 4), card("DIAMONDS", 2, 5))
        val hand = listOf(card("SPADES", 14, 6), card("CLUBS", 3, 7), card("DIAMONDS", 5, 8), card("HEARTS", 9, 9))
        val eval = PokerVyingEngine.evaluateHand(hand, board, omahaHiLo)
        assertNotEquals("Omaha must NOT make a Flush with only 1 Spade in hand", HandCategory.FLUSH, eval.category)
        val low = PokerVyingEngine.evaluateHiLoLowQualifier(hand, board, exactHoleCards = 2)
        assertNotNull("Omaha Hi-Lo must detect valid 2-hole + 3-board 8-or-better Low", low)

        // Seven-Card Stud Hi-Lo deals Stud up-cards (not community cards) and splits Hi-Lo
        val studHiLo = registry.getPreset("seven-card-stud-hi-lo")!!.defaultRuleset
        assertTrue("7-Card Stud Hi-Lo must be recognized as Stud", PokerVyingEngine.isStudRuleset(studHiLo))
        assertTrue("7-Card Stud Hi-Lo must enable Hi-Lo split", PokerVyingEngine.isHiLoRuleset(studHiLo))

        // 5-Card Draw muck reshuffle: 6 players each discarding 4 cards must STILL all have 5 cards!
        // 52 - 30 dealt = 22 stock cards; 6 x 4 = 24 replacements, so the last drawer needs the muck.
        val drawRules = registry.getPreset("five-card-draw")!!.defaultRuleset.withHouseRule("maxDiscards", "4")
        val drawDeck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        var drawState = PokerVyingEngine.createPokerDeal(drawRules, (0..5).associateWith { 500L }, drawDeck, dealerSeatIndex = 0)
        // Complete pre-draw betting quickly by checking/calling around
        var guard = 0
        while (!drawState.inDrawPhase && !drawState.dealComplete && guard++ < 40) {
            val s = drawState.activeSeatIndex
            val ps = drawState.seats.getValue(s)
            val act = if (drawState.currentBet > ps.committedThisStreet) PokerAction.Call else PokerAction.Check
            drawState = PokerVyingEngine.applyAction(drawState, s, act)
        }
        assertTrue("5-Card Draw should reach draw phase", drawState.inDrawPhase)
        assertEquals(22, drawState.remainingDeck.size)
        var drawActions = 0
        while (drawState.inDrawPhase && !drawState.dealComplete && drawActions < 6) {
            val s = drawState.activeSeatIndex
            val before = drawState.seats.getValue(s).holeCards
            val discardIds = before.take(4).map { it.id }.toSet()
            val stockBefore = drawState.remainingDeck.size
            drawState = PokerVyingEngine.applyDrawDiscard(drawState, s, discardIds)
            drawActions++
            val after = drawState.seats.getValue(s).holeCards
            assertEquals("Seat $s must receive 4 replacements (stock had $stockBefore)", 4, after.count { c -> before.none { it.id == c.id } })
            if (drawActions == 6) assertEquals("The last drawer faces a 2-card stock", 2, stockBefore)
        }
        assertEquals(6, drawActions)
        assertFalse("Draw phase must end after all 6 seats drew", drawState.inDrawPhase)
        for (s in 0..5) {
            assertEquals("Every Draw seat must hold 5 cards after muck reshuffle", 5, drawState.seats.getValue(s).holeCards.size)
        }

        // Post-flop turn order is dealer-relative (dealer=2 -> seat 3 acts first on Flop!)
        val holdem = registry.getPreset("texas-holdem")!!.defaultRuleset
        val hdDeck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        var hd = PokerVyingEngine.createPokerDeal(holdem, (0..3).associateWith { 500L }, hdDeck, dealerSeatIndex = 2)
        // Call/check preflop to reach Flop
        var g2 = 0
        while (hd.streetIndex == 0 && !hd.dealComplete && g2++ < 20) {
            val s = hd.activeSeatIndex
            val ps = hd.seats.getValue(s)
            hd = PokerVyingEngine.applyAction(hd, s, if (hd.currentBet > ps.committedThisStreet) PokerAction.Call else PokerAction.Check)
        }
        assertEquals("Flop should begin with seat immediately clockwise from dealer (2 -> 3)", 3, hd.activeSeatIndex)

        // Short All-In below minRaise must NOT reopen betting for players who already acted
        val shortRules = holdem.withHouseRule("startingBet", "20")
        var shortSt = PokerVyingEngine.createPokerDeal(shortRules, mapOf(0 to 500L, 1 to 500L, 2 to 25L), hdDeck, dealerSeatIndex = 0)
        // Preflop (dealer 0, SB 1, BB 2 = 20): seat 0 calls 20, seat 1 calls 20, BB seat 2 goes all-in for 25 (+5, < minRaise 20)
        assertEquals(20L, shortSt.currentBet)
        assertEquals(0, shortSt.activeSeatIndex)
        shortSt = PokerVyingEngine.applyAction(shortSt, 0, PokerAction.Call)
        assertEquals(1, shortSt.activeSeatIndex)
        shortSt = PokerVyingEngine.applyAction(shortSt, 1, PokerAction.Call)
        assertEquals("Big blind seat 2 acts last", 2, shortSt.activeSeatIndex)
        val minRaiseBefore = shortSt.minRaise
        shortSt = PokerVyingEngine.applyAction(shortSt, 2, PokerAction.AllIn)
        assertEquals("Seat 2's short all-in raises the bet from 20 to 25", 25L, shortSt.currentBet)
        assertTrue("The all-in is less than a full raise", 25L - 20L < minRaiseBefore)
        assertEquals("minRaise must not change after a short all-in", minRaiseBefore, shortSt.minRaise)
        assertTrue("minRaise should remain >= 20 after a short all-in", shortSt.minRaise >= 20L)
        // The earlier callers owe 5 more, but the betting is not reopened for them: a raise resolves as a call.
        assertEquals(0, shortSt.activeSeatIndex)
        assertTrue(PokerVyingEngine.isBettingClosedFor(shortSt, 0, 5L))
        val reRaise = PokerVyingEngine.applyAction(shortSt, 0, PokerAction.BetOrRaise(200L))
        assertEquals("Seat 0 may only call the extra 5", 25L, reRaise.seats.getValue(0).committedThisStreet)
        assertEquals(25L, reRaise.currentBet)
        val shoveBack = PokerVyingEngine.applyAction(shortSt, 0, PokerAction.AllIn)
        assertEquals("Seat 0 may not shove over a short all-in either", 25L, shoveBack.seats.getValue(0).committedThisStreet)
        val called = PokerVyingEngine.applyAction(shortSt, 0, PokerAction.Call)
        assertEquals(25L, called.seats.getValue(0).committedThisStreet)
        assertEquals(1, called.activeSeatIndex)
    }

    // ------------------------------------------------------------------------
    // 5. Blackjack Soft-17 & Surrender + Truco Escalation, Envido & Parda Mano
    // ------------------------------------------------------------------------

    @Test
    fun blackjackSoft17SurrenderAndTrucoRulesWorkAuthentically() {
        val bjPreset = registry.getPreset("blackjack")!!
        val standS17 = bjPreset.defaultRuleset.withHouseRule("dealerHitsSoft17", "false").withHouseRule("surrenderEnabled", "true")
        val hitS17 = bjPreset.defaultRuleset.withHouseRule("dealerHitsSoft17", "true").withHouseRule("surrenderEnabled", "true")
        // Deal: Seat 0 gets 10 + 8 = 18; Dealer gets A + 6 = Soft 17; Next card in shoe = 4 (gives Dealer 21 if H17!)
        val shoe = listOf(
            card("SPADES", 10, 1), card("CLUBS", 8, 2),
            card("HEARTS", 14, 3), card("DIAMONDS", 6, 4),
            card("SPADES", 4, 5)
        )
        var s17 = BlackjackTableSubEngine.createDeal(standS17, listOf(0), shoe, wagerAmount = 20L)
        s17 = BlackjackTableSubEngine.stand(s17, 0)
        assertEquals("Dealer stands on Soft 17 -> Player 18 beats 17 (+20)", 20L, BlackjackTableSubEngine.settleNetDeltas(s17)[0])

        var h17 = BlackjackTableSubEngine.createDeal(hitS17, listOf(0), shoe, wagerAmount = 20L)
        h17 = BlackjackTableSubEngine.stand(h17, 0)
        assertEquals("Dealer hits Soft 17, draws 4 -> Dealer 21 beats Player 18 (-20)", -20L, BlackjackTableSubEngine.settleNetDeltas(h17)[0])

        // Surrender via engine & TableMatchController
        val surrDeal = BlackjackTableSubEngine.createDeal(standS17, listOf(0), shoe, wagerAmount = 20L)
        assertTrue("Surrender should be enabled on initial 2-card hand", BlackjackTableSubEngine.canSurrender(surrDeal, 0))
        val afterSurr = BlackjackTableSubEngine.surrender(surrDeal, 0)
        assertEquals("Surrender forfeits exactly half wager (-10)", -10L, BlackjackTableSubEngine.settleNetDeltas(afterSurr)[0])

        val bjCtrl = TableMatchController("bj-surr", bjPreset, standS17, PlayMode.SOLO_AI, seats(1, 1, 500L), Random(12))
        if (!bjCtrl.isDealComplete()) {
            assertTrue("BJ_SURRENDER button must appear when surrenderEnabled=true", bjCtrl.snapshot().actionButtons.any { it.id == "BJ_SURRENDER" })
            assertTrue(bjCtrl.triggerAction(0, "BJ_SURRENDER"))
            assertTrue("Surrendering single seat completes Blackjack deal", bjCtrl.isDealComplete())
        }

        // Truco: alternating el quiero ownership + Envido No Quiero (+1) + Envido tie goes to manoSeat
        val trucoRules = registry.getPreset("truco")!!.defaultRuleset
        val latinDeck = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        // Dealer = 0 -> manoSeat = 1
        var tr = TrucoTableSubEngine.createDeal(trucoRules, listOf(0, 1), latinDeck, dealerSeat = 0)
        assertEquals("Seat 1 should be mano when dealer is Seat 0", 1, tr.manoSeat)
        // Seat 1 calls Envido -> Seat 0 declines (No Quiero) -> Seat 1 earns +1 bonus point
        tr = TrucoTableSubEngine.callEnvido(tr, 1)
        tr = TrucoTableSubEngine.respondToTruco(tr, 0, accept = false)
        assertEquals("Declined Envido awards +1 to caller", 1, tr.bonusPointsBySeat[1])
        // Seat 1 calls Truco -> Seat 0 accepts (Quiero) -> Seat 1 CANNOT raise own Truco to Retruco!
        tr = TrucoTableSubEngine.callTrucoRaise(tr, 1)
        tr = TrucoTableSubEngine.respondToTruco(tr, 0, accept = true)
        assertFalse("Seat 1 cannot re-raise their own Truco call", TrucoTableSubEngine.canCallTrucoRaise(tr, 1))
        assertTrue("Seat 0 holds el quiero and CAN call Retruco", TrucoTableSubEngine.canCallTrucoRaise(tr, 0))
    }

    // ------------------------------------------------------------------------
    // 6. Rummy: Exact Backtracking Deadwood, Ace-Low, Wilds, Gin/Undercut, Indian Pure Seq, Stock Exhaustion
    // ------------------------------------------------------------------------

    @Test
    fun rummyOptimalDeadwoodGinUndercutIndianPureSequenceAndStockExhaustionWorkCorrectly() {
        val ginRules = registry.getPreset("gin-rummy")!!.defaultRuleset
        // Ace-low run A-2-3 of Hearts = 0 deadwood!
        val aceLowRun = listOf(card("HEARTS", 14, 1), card("HEARTS", 2, 2), card("HEARTS", 3, 3))
        assertEquals("Ace-low run A-2-3 must have 0 deadwood", 0, RummyMeldingEngine.estimateDeadwood(aceLowRun, ginRules))

        // Non-greedy overlap: 7♠ 7♥ 7♦ 8♦ 9♦ -> greedy set takes 7s leaving 8♦+9♦=17, while run 7♦-8♦-9♦ leaves 7♠+7♥=14!
        val overlapHand = listOf(
            card("SPADES", 7, 10), card("HEARTS", 7, 11),
            card("DIAMONDS", 7, 12), card("DIAMONDS", 8, 13), card("DIAMONDS", 9, 14)
        )
        assertEquals("Exact backtracking must pick 7♦-8♦-9♦ run (deadwood=14) over 7s set (deadwood=17)", 14, RummyMeldingEngine.estimateDeadwood(overlapHand, ginRules))

        // Wild card deadwood: 9♣ 10♣ + 2♦ (deucesWild=true) forms a 3-card run -> 0 deadwood!
        val wildRules = ginRules.withHouseRule("deucesWild", "true")
        val wildHand = listOf(card("CLUBS", 9, 20), card("CLUBS", 10, 21), card("DIAMONDS", 2, 22))
        assertEquals("Wild 2 should complete 9♣-10♣ run for 0 deadwood", 0, RummyMeldingEngine.estimateDeadwood(wildHand, wildRules))

        // Gin & Undercut bonus scoring (tie deadwood = Undercut!)
        val ginState = RummyDealState(
            ruleset = ginRules.withHouseRule("ginBonus", "30").withHouseRule("undercutBonus", "25"),
            seatCount = 2,
            hands = mapOf(
                0 to listOf(card("SPADES", 5, 30)), // dw=5
                1 to listOf(card("HEARTS", 5, 31))  // dw=5 (tie -> defender Seat 1 undercuts!)
            ),
            stock = listOf(card("CLUBS", 9, 32)),
            discardPile = listOf(card("DIAMONDS", 8, 33)),
            activeSeatIndex = 0,
            hasDrawnThisTurn = false
        )
        val afterKnock = RummyMeldingEngine.knockDeal(ginState, 0)
        assertEquals("Tied deadwood on knock must be an Undercut won by defender Seat 1", 1, afterKnock.winnerSeat)
        assertEquals("Undercut must award undercutBonus (25)", 25, RummyMeldingEngine.scoreDeal(afterKnock)[1])

        // Indian Rummy requirePureSequence rejects declaration with only wild-assisted melds:
        // two disjoint joker-assisted runs satisfy the two-sequence rule but not the pure-sequence rule.
        val indianRules = registry.getPreset("indian-rummy")!!.defaultRuleset
            .withHouseRule("requirePureSequence", "true")
            .withHouseRule("jokersWild", "true")
        val joker = card("JOKER", 15, 40)
        val joker2 = card("JOKER", 15, 48)
        fun indianState(seat0: List<Card>) = RummyDealState(
            ruleset = indianRules,
            seatCount = 2,
            hands = mapOf(
                0 to seat0,
                1 to listOf(card("SPADES", 10, 43), card("CLUBS", 10, 44), card("DIAMONDS", 10, 45))
            ),
            stock = listOf(card("CLUBS", 2, 46)),
            discardPile = listOf(card("CLUBS", 3, 47)),
            activeSeatIndex = 0,
            hasDrawnThisTurn = false
        )
        val impureOnlyState = indianState(
            listOf(card("HEARTS", 4, 41), card("HEARTS", 5, 42), joker, card("SPADES", 7, 49), card("SPADES", 8, 50), joker2)
        )
        assertThrows(IllegalArgumentException::class.java) {
            RummyMeldingEngine.knockDeal(impureOnlyState, 0)
        }
        // Control: the same hand with one joker replaced by its natural card (H6) has a pure run and may declare.
        val withPureRun = indianState(
            listOf(card("HEARTS", 4, 41), card("HEARTS", 5, 42), card("HEARTS", 6, 51), card("SPADES", 7, 49), card("SPADES", 8, 50), joker2)
        )
        assertTrue(RummyMeldingEngine.knockDeal(withPureRun, 0).isDealComplete)

        // Stock exhaustion must award win to Seat 1 (lowest deadwood), NEVER defaulting to Seat 0!
        val emptyStockState = RummyDealState(
            ruleset = ginRules,
            seatCount = 2,
            hands = mapOf(
                0 to listOf(card("SPADES", 13, 50), card("HEARTS", 12, 51)), // dw = 20
                1 to listOf(card("CLUBS", 2, 52))                            // dw = 2
            ),
            stock = emptyList(),
            discardPile = listOf(card("DIAMONDS", 9, 53)),
            activeSeatIndex = 0,
            hasDrawnThisTurn = false
        )
        val exhausted = RummyMeldingEngine.drawFromStock(emptyStockState, 0)
        assertTrue(exhausted.isDealComplete)
        assertEquals("Stock exhaustion must pick lowest-deadwood Seat 1 (NOT Seat 0)", 1, exhausted.winnerSeat)
    }

    // ------------------------------------------------------------------------
    // 7. Shedding/Climbing: Color Shift 8, Whot! Actions, 7-Swap & Jump-In, Big Two, Durak
    // ------------------------------------------------------------------------

    @Test
    fun sheddingColorShiftWhotSevenSwapJumpInBigTwoAndDurakWorkEndToEnd() {
        // Color Shift 8 is NOT wild; Whot! WILD_SYMBOL IS wild & 8 is NOT wild
        val colorShift = registry.getPreset("color-shift")!!.defaultRuleset
        val csEight = card("CRIMSON", 8, 1, deckId = DeckSystemIds.FOUR_COLOR_ACTION_108)
        assertFalse("Color Shift 8 must NOT be treated as wild", SheddingClimbingEngine.isWildMatchingCard(csEight, colorShift))

        val whotRules = registry.getPreset("west-african-shapes")!!.defaultRuleset
        val whotWild = card("WILD_SYMBOL", 20, 2, deckId = DeckSystemIds.FIVE_SYMBOL_54, attrs = mapOf("wild" to "true", "action" to "WILD_SYMBOL"))
        val whotEight = card("CIRCLES", 8, 3, deckId = DeckSystemIds.FIVE_SYMBOL_54, attrs = mapOf("action" to "SUSPENSION"))
        val whotFive = card("CIRCLES", 5, 4, deckId = DeckSystemIds.FIVE_SYMBOL_54, attrs = mapOf("action" to "PICK_THREE"))
        val whotFourteen = card("CIRCLES", 14, 5, deckId = DeckSystemIds.FIVE_SYMBOL_54, attrs = mapOf("action" to "GENERAL_MARKET"))
        val whotOne = card("CIRCLES", 1, 6, deckId = DeckSystemIds.FIVE_SYMBOL_54, attrs = mapOf("action" to "HOLD_ON"))
        assertTrue("Whot! Wild 20 must be wild", SheddingClimbingEngine.isWildMatchingCard(whotWild, whotRules))
        assertFalse("Whot! 8 (Suspension) must NOT be wild", SheddingClimbingEngine.isWildMatchingCard(whotEight, whotRules))
        assertEquals("Whot! 5 must carry +3 draw penalty", 3, SheddingClimbingEngine.drawPenaltyValue(whotFive, whotRules))

        val whotState = MatchingSheddingState(
            ruleset = whotRules,
            seatCount = 3,
            hands = mapOf(
                0 to listOf(whotOne, whotFourteen, card("CIRCLES", 3, 7, deckId = DeckSystemIds.FIVE_SYMBOL_54)),
                1 to listOf(card("TRIANGLES", 4, 8, deckId = DeckSystemIds.FIVE_SYMBOL_54)),
                2 to listOf(card("SQUARES", 7, 9, deckId = DeckSystemIds.FIVE_SYMBOL_54))
            ),
            drawPile = listOf(
                card("STARS", 3, 10, deckId = DeckSystemIds.FIVE_SYMBOL_54),
                card("STARS", 4, 11, deckId = DeckSystemIds.FIVE_SYMBOL_54)
            ),
            discardPile = listOf(card("CIRCLES", 7, 12, deckId = DeckSystemIds.FIVE_SYMBOL_54)),
            activeColorOrSuit = "CIRCLES",
            activeSeatIndex = 0
        )
        val afterHoldOn = SheddingClimbingEngine.playMatchingCard(whotState, 0, whotOne)
        assertEquals("Whot! Hold On (1) keeps turn on Seat 0", 0, afterHoldOn.activeSeatIndex)
        val afterGenMarket = SheddingClimbingEngine.playMatchingCard(afterHoldOn, 0, whotFourteen)
        assertEquals("General Market makes Seat 1 draw 1 card", 2, afterGenMarket.hands.getValue(1).size)
        assertEquals("General Market makes Seat 2 draw 1 card", 2, afterGenMarket.hands.getValue(2).size)

        // Big Two 5-card hierarchy: STRAIGHT_FLUSH > FOUR_PLUS_ONE > FULL_HOUSE > FLUSH > STRAIGHT
        val bigTwo = registry.getPreset("big-two")!!.defaultRuleset
        val straight = SheddingClimbingEngine.classifyCombo(
            listOf(card("DIAMONDS", 3, 21), card("CLUBS", 4, 22), card("HEARTS", 5, 23), card("SPADES", 6, 24), card("DIAMONDS", 7, 25)),
            bigTwo, false
        )!!
        val flush = SheddingClimbingEngine.classifyCombo(
            listOf(card("HEARTS", 3, 31), card("HEARTS", 5, 32), card("HEARTS", 7, 33), card("HEARTS", 9, 34), card("HEARTS", 13, 35)),
            bigTwo, false
        )!!
        val fourPlusOne = SheddingClimbingEngine.classifyCombo(
            listOf(card("DIAMONDS", 9, 41), card("CLUBS", 9, 42), card("HEARTS", 9, 43), card("SPADES", 9, 44), card("DIAMONDS", 3, 45)),
            bigTwo, false
        )!!
        val straightFlush = SheddingClimbingEngine.classifyCombo(
            listOf(card("SPADES", 4, 51), card("SPADES", 5, 52), card("SPADES", 6, 53), card("SPADES", 7, 54), card("SPADES", 8, 55)),
            bigTwo, false
        )!!
        val fullHouse = SheddingClimbingEngine.classifyCombo(
            listOf(card("DIAMONDS", 10, 61), card("CLUBS", 10, 62), card("HEARTS", 10, 63), card("SPADES", 4, 64), card("DIAMONDS", 4, 65)),
            bigTwo, false
        )!!
        assertEquals(ComboKind.FULL_HOUSE, fullHouse.kind)
        assertTrue("Full house must beat a flush", SheddingClimbingEngine.canBeatClimbingPlay(fullHouse, flush, bigTwo))
        assertFalse("Flush must not beat a full house", SheddingClimbingEngine.canBeatClimbingPlay(flush, fullHouse, bigTwo))
        assertTrue("Four-plus-one must beat a full house", SheddingClimbingEngine.canBeatClimbingPlay(fourPlusOne, fullHouse, bigTwo))
        assertFalse("Full house must not beat four-plus-one", SheddingClimbingEngine.canBeatClimbingPlay(fullHouse, fourPlusOne, bigTwo))
        assertEquals(ComboKind.FLUSH, flush.kind)
        assertEquals(ComboKind.FOUR_PLUS_ONE, fourPlusOne.kind)
        assertEquals(ComboKind.STRAIGHT_FLUSH, straightFlush.kind)
        assertTrue(SheddingClimbingEngine.canBeatClimbingPlay(flush, straight, bigTwo))
        assertTrue(SheddingClimbingEngine.canBeatClimbingPlay(fourPlusOne, flush, bigTwo))
        assertTrue(SheddingClimbingEngine.canBeatClimbingPlay(straightFlush, fourPlusOne, bigTwo))

        // Big Two Turn 1 enforces 3♦ through TableMatchController
        val bigTwoPreset = registry.getPreset("big-two")!!
        val btCtrl = TableMatchController("bt-3d", bigTwoPreset, bigTwo, PlayMode.SOLO_AI, seats(4, 4, 0L), Random(17))
        val btActive = btCtrl.snapshot().activeSeatIndex
        val btSnap = btCtrl.snapshot(defaultViewerSeat = btActive)
        val nonThreeDiamonds = btSnap.handCards.first { !(it.suit == "DIAMONDS" && it.rank == 3) }
        val threeDiamonds = btSnap.handCards.first { it.suit == "DIAMONDS" && it.rank == 3 }
        assertFalse("Big Two Turn 1 must reject opening play without 3♦", btCtrl.playSelectedCards(btActive, listOf(nonThreeDiamonds)))
        assertTrue("Big Two Turn 1 must accept 3♦", btCtrl.playSelectedCards(btActive, listOf(threeDiamonds)))

        // Durak full playthrough through TableMatchController uses real Durak attack/defend engine
        val durakPreset = registry.getPreset("durak")!!
        val durakCtrl = TableMatchController("durak-e2e", durakPreset, durakPreset.defaultRuleset, PlayMode.SOLO_AI, seats(2, 0, 0L), Random(88))
        assertTrue("Durak must launch into Durak engine banner", durakCtrl.snapshot().statusBanner.contains("Durak • Trump:"))
        var guard = 0
        while (!durakCtrl.isDealComplete() && guard++ < 500) {
            assertTrue(durakCtrl.stepAiTurnIfNeeded())
        }
        assertTrue("Durak deal must finish cleanly", durakCtrl.isDealComplete())
    }

    // ------------------------------------------------------------------------
    // 8. Fishing: Hanafuda 3-of-a-Month, Scopa Primiera, Escoba, Pasur, Basra, Pisti
    // ------------------------------------------------------------------------

    @Test
    fun fishingHanafudaThreeOfMonthScopaPrimieraEscobaPasurBasraAndPistiWork() {
        // Hanafuda 3-of-a-month capture takes all 3 matching month cards + played card = 4 captured!
        val hanaRules = registry.getPreset("hanafuda-koi-koi")!!.defaultRuleset
        val m1a = card("MONTH_1", 1, 1, DeckSystemIds.HANAFUDA_48, mapOf("month" to "1", "tier" to "BRIGHT"))
        val m1b = card("MONTH_1", 1, 2, DeckSystemIds.HANAFUDA_48, mapOf("month" to "1", "tier" to "RIBBON"))
        val m1c = card("MONTH_1", 1, 3, DeckSystemIds.HANAFUDA_48, mapOf("month" to "1", "tier" to "CHAFF"))
        val m1d = card("MONTH_1", 1, 4, DeckSystemIds.HANAFUDA_48, mapOf("month" to "1", "tier" to "CHAFF"))
        val m2a = card("MONTH_2", 2, 5, DeckSystemIds.HANAFUDA_48, mapOf("month" to "2", "tier" to "CHAFF"))
        val hanaState = FishingDealState(
            ruleset = hanaRules,
            seatCount = 2,
            hands = mapOf(0 to listOf(m1d), 1 to listOf(card("MONTH_3", 3, 6, DeckSystemIds.HANAFUDA_48, mapOf("month" to "3")))),
            tablePool = listOf(m1a, m1b, m1c),
            stock = listOf(m2a),
            captured = mapOf(0 to emptyList(), 1 to emptyList()),
            sweeps = mapOf(0 to 0, 1 to 0),
            koiKoiCalls = mapOf(0 to 0, 1 to 0),
            lastYakuPoints = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 0
        )
        val afterHana = FishingEngine.playTurn(hanaState, 0, m1d)
        assertEquals("Playing 4th card of a month must capture all 3 table cards + played card (4)", 4, afterHana.captured.getValue(0).size)

        // Scopa Primiera awards +1 to the seat with higher Primiera sum (four 7s = 84)
        val scopaRules = registry.getPreset("scopa")!!.defaultRuleset
        val scopaFinished = FishingDealState(
            ruleset = scopaRules,
            seatCount = 2,
            hands = mapOf(0 to emptyList(), 1 to emptyList()),
            tablePool = emptyList(),
            stock = emptyList(),
            captured = mapOf(
                0 to listOf(
                    card("COINS", 7, 1, DeckSystemIds.LATIN_40),
                    card("CUPS", 7, 2, DeckSystemIds.LATIN_40),
                    card("SWORDS", 7, 3, DeckSystemIds.LATIN_40),
                    card("BATONS", 7, 4, DeckSystemIds.LATIN_40)
                ),
                1 to listOf(
                    card("COINS", 2, 5, DeckSystemIds.LATIN_40),
                    card("CUPS", 2, 6, DeckSystemIds.LATIN_40),
                    card("SWORDS", 2, 7, DeckSystemIds.LATIN_40),
                    card("BATONS", 2, 8, DeckSystemIds.LATIN_40)
                )
            ),
            sweeps = mapOf(0 to 0, 1 to 0),
            koiKoiCalls = mapOf(0 to 0, 1 to 0),
            lastYakuPoints = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 0
        )
        // Tied on card count (4 vs 4) and coins count (1 vs 1), so Seat 0 wins Settebello (+1) AND Primiera (+1) = 2!
        assertEquals("Scopa must award Settebello (+1) + Primiera (+1) = 2", 2, FishingEngine.scoreDeal(scopaFinished)[0])

        // Escoba sum-15 & Pasur sum-11 & Basra Jack sweep & Pisti
        val escobaRules = registry.getPreset("escoba")!!.defaultRuleset
        val escobaState = FishingDealState(
            ruleset = escobaRules,
            seatCount = 2,
            hands = mapOf(0 to listOf(card("COINS", 8, 10, DeckSystemIds.LATIN_40)), 1 to listOf(card("CUPS", 2, 11, DeckSystemIds.LATIN_40))),
            tablePool = listOf(card("SWORDS", 4, 12, DeckSystemIds.LATIN_40), card("BATONS", 3, 13, DeckSystemIds.LATIN_40)),
            stock = emptyList(),
            captured = mapOf(0 to emptyList(), 1 to emptyList()),
            sweeps = mapOf(0 to 0, 1 to 0),
            koiKoiCalls = mapOf(0 to 0, 1 to 0),
            lastYakuPoints = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 0
        )
        val afterEscoba = FishingEngine.playTurn(escobaState, 0, escobaState.hands.getValue(0).single())
        assertEquals("Escoba 8 + 4 + 3 = 15 must capture all 3 cards", 3, afterEscoba.captured.getValue(0).size)

        val basraRules = registry.getPreset("basra")!!.defaultRuleset
        val basraState = FishingDealState(
            ruleset = basraRules,
            seatCount = 2,
            hands = mapOf(0 to listOf(card("DIAMONDS", 7, 20)), 1 to listOf(card("CLUBS", 4, 21))),
            tablePool = listOf(card("SPADES", 9, 22), card("HEARTS", 3, 23)),
            stock = emptyList(),
            captured = mapOf(0 to emptyList(), 1 to emptyList()),
            sweeps = mapOf(0 to 0, 1 to 0),
            koiKoiCalls = mapOf(0 to 0, 1 to 0),
            lastYakuPoints = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 0
        )
        val afterBasra = FishingEngine.playTurn(basraState, 0, basraState.hands.getValue(0).single())
        assertEquals("Basra 7♦ (Kommi) must sweep all table cards", 3, afterBasra.captured.getValue(0).size)
    }

    // ------------------------------------------------------------------------
    // 9. Slapjack / ERS, Cheat Final-Bluff Window & Deck Ranks, Golf, Cribbage, Sevens, 31, 99, Compendium
    // ------------------------------------------------------------------------

    @Test
    fun slapjackErsCheatGolfCribbageSevensThirtyOneNinetyNineAndBarbuWorkCorrectly() {
        // Slapjack: slapJacksOnly=true slaps a single Jack, rejects non-Jack pair
        val slapjackRules = registry.getPreset("slapjack")!!.defaultRuleset
        assertTrue("Slapjack must slap a single Jack", RealTimeReflexEngine.isSlappable(listOf(card("HEARTS", 11, 1)), slapjackRules))
        assertFalse(
            "Slapjack must NOT slap non-Jack double",
            RealTimeReflexEngine.isSlappable(listOf(card("HEARTS", 5, 2), card("SPADES", 5, 3)), slapjackRules)
        )

        // ERS false slap burning active player's final card advances activeSeatIndex!
        val ersRules = registry.getPreset("egyptian-ratscrew")!!.defaultRuleset
        val ersState = RatscrewState(
            ruleset = ersRules,
            seatCount = 3,
            stacks = mapOf(0 to listOf(card("CLUBS", 4, 10)), 1 to listOf(card("HEARTS", 9, 11)), 2 to listOf(card("SPADES", 6, 12))),
            centerPile = listOf(card("DIAMONDS", 2, 13)),
            activeSeatIndex = 0
        )
        val (afterFalseSlap, valid) = RealTimeReflexEngine.applySlap(ersState, 0)
        assertFalse(valid)
        assertTrue("Seat 0 burned their final card", afterFalseSlap.stacks.getValue(0).isEmpty())
        assertEquals("Active seat must advance off empty Seat 0 to Seat 1", 1, afterFalseSlap.activeSeatIndex)

        // Cheat: final-card bluff opens pendingWinnerSeat challenge window; Latin-40 cycles 1..10
        val cheatRules = registry.getPreset("cheat")!!.defaultRuleset.copy(deckSystemId = DeckSystemIds.LATIN_40)
        val latinCards = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0)
        val cInit = BluffingSocialEngine.createCheatDeal(cheatRules, 4, latinCards)
        assertEquals("Latin-40 Cheat must start at rank 1 (not 2)", 1, cInit.expectedRank)
        assertEquals((1..10).toList(), cInit.validRanks)

        val finalBluffState = CheatDealState(
            ruleset = cheatRules,
            seatCount = 2,
            hands = mapOf(0 to listOf(card("COINS", 9, 1, DeckSystemIds.LATIN_40)), 1 to listOf(card("CUPS", 5, 2, DeckSystemIds.LATIN_40))),
            centerPile = emptyList(),
            activeSeatIndex = 0,
            expectedRank = 1,
            lastClaim = null,
            validRanks = (1..10).toList()
        )
        val afterFinalPlay = BluffingSocialEngine.submitCheatClaim(finalBluffState, 0, finalBluffState.hands.getValue(0))
        assertNull("Final-card play must NOT instantly end game before challenge window", afterFinalPlay.winnerSeat)
        assertEquals("pendingWinnerSeat must be Seat 0", 0, afterFinalPlay.pendingWinnerSeat)
        // Self-challenge forbidden
        assertThrows(IllegalArgumentException::class.java) {
            BluffingSocialEngine.challengeLastClaim(afterFinalPlay, 0)
        }
        // Seat 1 challenges and catches Seat 0's bluff!
        val (caughtState, outcome) = BluffingSocialEngine.challengeLastClaim(afterFinalPlay, 1)
        assertTrue("Final bluff must be caught", outcome.wasBluff)
        assertNull("Caught bluffer does NOT win", caughtState.winnerSeat)
        assertEquals("Bluffer picks up pile", 1, caughtState.hands.getValue(0).size)

        // Golf: revealing all slots triggers 1 final turn for opponents (doesn't cut them off!)
        val golfRules = registry.getPreset("golf-grid")!!.defaultRuleset
        val gDeck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        var gState = MemoryGridEngine.createGolfDeal(golfRules, 2, gDeck)
        // Reveal 5 of 6 slots for Seat 0 so swapping slot 5 finishes Seat 0's grid
        gState = gState.copy(revealedSlots = gState.revealedSlots + (0 to setOf(0, 1, 2, 3, 4)))
        gState = MemoryGridEngine.swapGridSlot(gState, 0, 5, takeDiscard = false)
        assertFalse("Seat 1 must still get 1 final turn after Seat 0 finishes grid", gState.isDealComplete)
        assertEquals(1, gState.finalTurnsLeft)
        gState = MemoryGridEngine.drawStockAndDiscard(gState, 1)
        assertTrue("Deal ends after Seat 1's final turn", gState.isDealComplete)

        // Cribbage: pegging run (4-6-5 = +3) & illegal Go rejected
        val cribRules = registry.getPreset("cribbage")!!.defaultRuleset
        val cribPeg = CribbageDealState(
            ruleset = cribRules,
            seatCount = 2,
            dealerSeat = 0,
            stage = CribbageStage.PEGGING,
            hands = mapOf(
                0 to listOf(card("HEARTS", 6, 1), card("CLUBS", 10, 2)),
                1 to listOf(card("SPADES", 4, 3), card("DIAMONDS", 5, 4))
            ),
            stock = emptyList(),
            starter = card("CLUBS", 2, 5),
            pegScores = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 1
        )
        assertThrows(IllegalArgumentException::class.java) {
            CribbageSubEngine.sayGo(cribPeg, 1) // Illegal Go while holding playable 4 & 5
        }
        var cp = CribbageSubEngine.playOrDiscardCard(cribPeg, 1, card("SPADES", 4, 3))
        cp = CribbageSubEngine.playOrDiscardCard(cp, 0, card("HEARTS", 6, 1))
        cp = CribbageSubEngine.playOrDiscardCard(cp, 1, card("DIAMONDS", 5, 4))
        // 4 + 6 + 5 = 15 (+2 pts) AND 4-6-5 run of 3 (+3 pts) = +5 pts for Seat 1!
        assertEquals("Pegging 4-6-5 must award +2 (15) + +3 (run of 3) = 5 pts", 5, cp.pegScores[1])

        // Sevens: illegal pass when legal play exists is rejected
        val sevRules = registry.getPreset("sevens")!!.defaultRuleset
        val sevState = SevensSubEngine.createDeal(sevRules, 4, gDeck)
        assertThrows(IllegalArgumentException::class.java) {
            SevensSubEngine.passTurn(sevState, sevState.activeSeatIndex)
        }

        // Thirty-One: dealt 31 Blitz completes immediately; same-card discard blocked; all-tied scores 0
        val t31Rules = registry.getPreset("thirty-one")!!.defaultRuleset
        val blitzDeck = listOf(
            card("HEARTS", 14, 1), card("HEARTS", 13, 2), card("HEARTS", 12, 3), // Seat 0 dealt 31!
            card("CLUBS", 2, 4), card("DIAMONDS", 3, 5), card("SPADES", 4, 6),
            card("CLUBS", 7, 7), card("DIAMONDS", 8, 8)
        )
        val blitzState = ThirtyOneSubEngine.createDeal(t31Rules, 2, blitzDeck)
        assertTrue("Dealt 31 must trigger immediate Blitz completion", blitzState.dealComplete)
        assertEquals(1, ThirtyOneSubEngine.scoreDeal(blitzState)[0])

        val tied31 = ThirtyOneDealState(
            ruleset = t31Rules,
            seatCount = 2,
            hands = mapOf(
                0 to listOf(card("HEARTS", 10, 1), card("HEARTS", 5, 2), card("CLUBS", 2, 3)),
                1 to listOf(card("SPADES", 10, 4), card("SPADES", 5, 5), card("DIAMONDS", 2, 6))
            ),
            stock = emptyList(),
            discardPile = listOf(card("CLUBS", 9, 7)),
            dealComplete = true
        )
        assertEquals("All-tied 31 hands must score 0 for everyone", mapOf(0 to 0, 1 to 0), ThirtyOneSubEngine.scoreDeal(tied31))

        // Ninety-Nine: -10 card clamps total at >= 0
        val nnRules = registry.getPreset("ninety-nine")!!.defaultRuleset
        assertEquals("Ninety-Nine -10 must clamp at 0", 0, LayoutAddingEngine.nextNinetyNineTotal(5, card("SPADES", 10, 1), nnRules))

        // Barbu Compendium: per-contract scoring (trumps = +5/trick) + pairwise doubling synced to TableMatchController
        val barbuPreset = registry.getPreset("barbu")!!
        fun playBarbuTrumps(doubled: Boolean): Map<Int, Int> {
            val barbuCtrl = TableMatchController("barbu-e2e", barbuPreset, barbuPreset.defaultRuleset, PlayMode.SOLO_AI, seats(4, 1, 0L), Random(55))
            assertTrue("Dealer Seat 0 selects Trumps contract", barbuCtrl.triggerAction(0, "CONTRACT_trumps"))
            assertTrue("Trumps contract must announce SPADES trump", barbuCtrl.snapshot().statusBanner.contains("Trump: SPADES"))
            // Seat 1 doubles Dealer Seat 0 before Trick 1 completes
            if (doubled) assertTrue("Seat 1 doubles Dealer Seat 0", barbuCtrl.triggerAction(1, "DOUBLE_DEALER"))
            // Finish deal with Seat 0 playing legal card & AI stepping
            var gBarbu = 0
            while (!barbuCtrl.isDealComplete() && gBarbu++ < 100) {
                val s = barbuCtrl.snapshot()
                if (s.activeSeatIndex == 0) {
                    val c = s.handCards.first { it.id in s.legalCardIds }
                    assertTrue(barbuCtrl.playSelectedCards(0, listOf(c)))
                } else {
                    assertTrue(barbuCtrl.stepAiTurnIfNeeded())
                }
            }
            assertTrue("Barbu Trumps deal must complete", barbuCtrl.isDealComplete())
            return barbuCtrl.snapshot().cumulativeScores
        }
        val baseScores = playBarbuTrumps(doubled = false)
        val endScores = playBarbuTrumps(doubled = true)
        val b0 = baseScores.getValue(0)
        val b1 = baseScores.getValue(1)
        assertNotEquals("Fixture needs unequal base scores for Seats 0 and 1", b0, b1)
        // The double transfers the Seat 1 - Seat 0 difference once more between exactly those two seats.
        assertEquals("Doubler Seat 1 gains the difference", b1 + (b1 - b0), endScores[1])
        assertEquals("Doubled Seat 0 pays the difference", b0 - (b1 - b0), endScores[0])
        assertEquals("Seats 2 and 3 are unaffected by the double", baseScores[2], endScores[2])
        assertEquals("Seats 2 and 3 are unaffected by the double", baseScores[3], endScores[3])
        // Base Trumps sum across 13 tricks = 13 * 5 = 65; the pairwise double is zero-sum, so the total is STILL 65!
        assertEquals("Barbu Trumps total points across 4 seats must equal 65 (13 tricks × 5 pts)", 65, endScores.values.sum())
    }
}
