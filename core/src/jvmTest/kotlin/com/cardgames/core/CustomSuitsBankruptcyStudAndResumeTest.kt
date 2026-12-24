package com.cardgames.core

import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.PokerAction
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Regression suite covering:
 *  1. Adventurous Custom Suits (any subset or all 17 suits across deck traditions).
 *  2. Betting bankroll settings: startingPlayChips (0 vs persistent), bankruptcy elimination,
 *     Bank loans, peer-to-peer loans, and free rebuys.
 *  3. 5-Card Stud Call/Raise loop prevention via per-street raise caps.
 *  4. Solo (1-human) mid-deal & persistent-chip pause/resume fidelity.
 */
class CustomSuitsBankruptcyStudAndResumeTest {

    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun adventurousCustomSuitsSupportsAnySubsetAndAllSeventeenSuits() {
        val allSuits = AdventurousHouseRules.ALL_SUIT_OPTIONS.map { it.id }
        assertEquals(17, allSuits.size)

        val scaledAll = DeckScaler.buildScaledDeck(
            deckSystemId = DeckSystemIds.FRENCH_52,
            seatCount = 4,
            cardsPerSeat = 13,
            customSuits = allSuits
        )
        assertEquals(17 * 13, scaledAll.cards.size)
        assertEquals(allSuits.toSet(), scaledAll.cards.map { it.suit }.toSet())

        // Play multiple games cleanly with custom subsets and ALL 17 suits
        val testPresetIds = listOf("spades", "texas-holdem", "five-card-stud", "crazy-eights", "gin-rummy", "egyptian-ratscrew")
        val subset = listOf("SPADES", "COINS", "ROSES", "STARS", "TRIANGLES")
        for (id in testPresetIds) {
            val preset = requireNotNull(registry.getPreset(id))
            assertTrue("$id should support custom suits", AdventurousHouseRules.supportsCustomSuits(preset))
            for (suits in listOf(subset, allSuits)) {
                val rules = AdventurousHouseRules.withCustomSuits(preset.defaultRuleset, suits)
                // Round-trip through RulesetCodec
                val decoded = RulesetCodec.fromShareCode(RulesetCodec.toShareCode(rules))
                assertEquals(suits, AdventurousHouseRules.parseCustomSuits(decoded))

                val seatCount = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
                assertTrue("$id seat count $seatCount must be supported", seatCount in preset.minPlayers..preset.maxPlayers)
                val seats = (0 until seatCount).map { idx -> Seat(idx, "bot-$idx", "Bot ${idx + 1}", isAi = true, aiDifficultyTier = 6) }
                val ctrl = TableMatchController("cs-$id-${suits.size}", preset, decoded, PlayMode.SOLO_AI, seats, Random(42))
                var guard = 0
                while (!ctrl.isDealComplete() && guard++ < 600) {
                    ctrl.stepAiTurnIfNeeded()
                }
                assertTrue("$id with ${suits.size} custom suits should complete cleanly", ctrl.isDealComplete())
            }
        }
    }

    @Test
    fun fiveCardStudNeverLoopsOnCallAndRaiseAndAdvancesThroughEveryStreet() {
        val stud5 = requireNotNull(registry.getPreset("five-card-stud"))
        val seats = listOf(
            Seat(0, "human-0", "You", isAi = false, playChips = 1000L),
            Seat(1, "ai-1", "AI 2", isAi = true, aiDifficultyTier = 9, playChips = 1000L),
            Seat(2, "ai-2", "AI 3", isAi = true, aiDifficultyTier = 9, playChips = 1000L),
            Seat(3, "ai-3", "AI 4", isAi = true, aiDifficultyTier = 9, playChips = 1000L)
        )
        val ctrl = TableMatchController(
            matchId = "stud5-noloop",
            preset = stud5,
            ruleset = stud5.defaultRuleset.copy(startingPlayChips = 1000L),
            playMode = PlayMode.SOLO_AI,
            seats = seats,
            rng = Random(777)
        )

        var maxUpCardsSeen = 0
        var totalTurns = 0
        var humanRaisesAttempted = 0
        while (!ctrl.isDealComplete() && totalTurns < 120) {
            val snap = ctrl.snapshot(defaultViewerSeat = 0)
            val upCount = snap.visibleSeatCards.maxOfOrNull { it.cards.size } ?: 0
            if (upCount > maxUpCardsSeen) maxUpCardsSeen = upCount

            if (snap.activeSeatIndex == 0) {
                // Aggressively try to Raise when allowed, otherwise Call/Check — must NEVER deadlock!
                val buttonIds = snap.actionButtons.map { it.id }.toSet()
                val action = when {
                    "RAISE" in buttonIds && humanRaisesAttempted < 8 -> {
                        humanRaisesAttempted++
                        "RAISE"
                    }
                    "CALL" in buttonIds -> "CALL"
                    "CHECK" in buttonIds -> "CHECK"
                    else -> "FOLD"
                }
                assertTrue("Human action $action must succeed", ctrl.triggerAction(0, action))
            } else {
                assertTrue("AI turn must progress", ctrl.stepAiTurnIfNeeded())
            }
            totalTurns++
        }

        assertTrue("5-Card Stud must finish well within 120 actions (took $totalTurns)", ctrl.isDealComplete())
        assertTrue("5-Card Stud must deal multiple face-up streets (max up-cards seen=$maxUpCardsSeen)", maxUpCardsSeen >= 2)
        assertNotNull(ctrl.snapshot().lastDealSummary)

        // Direct engine check: Fixed-Limit raises cap at 3 per street and 4th BetOrRaise resolves as Call!
        val deck = DeckScaler.buildScaledDeck(DeckSystemIds.FRENCH_52, 2, 5).cards
        var deal = PokerVyingEngine.createPokerDeal(
            stud5.defaultRuleset,
            mapOf(0 to 1000L, 1 to 1000L),
            deck
        )
        val cap = PokerVyingEngine.maxRaisesPerStreet(stud5.defaultRuleset)
        assertEquals(3, cap)
        repeat(cap) {
            val actor = deal.activeSeatIndex
            val toCall = deal.currentBet - deal.seats.getValue(actor).committedThisStreet
            deal = PokerVyingEngine.applyAction(deal, actor, PokerAction.BetOrRaise(toCall + deal.minRaise))
        }
        assertEquals(cap, deal.raisesThisStreet)
        val streetBefore = deal.streetIndex
        // Next BetOrRaise at cap resolves as Call and immediately advances to next Stud street!
        deal = PokerVyingEngine.applyAction(deal, deal.activeSeatIndex, PokerAction.BetOrRaise(100L))
        assertEquals("Street must advance once raises are capped and matched", streetBefore + 1, deal.streetIndex)
        assertEquals("raisesThisStreet must reset on new street", 0, deal.raisesThisStreet)
        assertTrue(deal.seats.values.all { it.upCards.size == 2 })
        // Check/call through the remaining streets: both seats must receive all four up-cards before settlement.
        var streetGuard = 0
        while (!deal.dealComplete && streetGuard++ < 40) {
            val actor = deal.activeSeatIndex
            val owes = deal.currentBet > deal.seats.getValue(actor).committedThisStreet
            deal = PokerVyingEngine.applyAction(deal, actor, if (owes) PokerAction.Call else PokerAction.Check)
        }
        assertTrue("Checked-down 5-Card Stud must reach settlement", deal.dealComplete)
        assertTrue("Both seats must hold all four up-cards", deal.seats.values.all { it.upCards.size == 4 })
        assertTrue(deal.seats.values.none { it.folded })
    }

    @Test
    fun bettingStartingChipsEliminationBankLoanPeerLoanAndUnlimitedRebuy() {
        val holdem = requireNotNull(registry.getPreset("texas-holdem"))
        val seats = listOf(
            Seat(0, "p0", "You", isAi = false),
            Seat(1, "p1", "Bot 2", isAi = true, aiDifficultyTier = 6),
            Seat(2, "p2", "Bot 3", isAi = true, aiDifficultyTier = 6)
        )

        // 1. startingPlayChips = 0 keeps classic casual mode (no persistent chip map)
        val casualCtrl = TableMatchController(
            "casual-0", holdem, holdem.defaultRuleset.copy(startingPlayChips = 0L),
            PlayMode.SOLO_AI, seats, Random(5)
        )
        assertTrue(casualCtrl.snapshot().seatChipStacks.isEmpty())

        // 2. ELIMINATE mode: bankrupt seat is excluded and last survivor becomes matchChampionSeat
        val elimRules = holdem.defaultRuleset.copy(startingPlayChips = 200L)
            .withHouseRule("bankruptcyMode", "ELIMINATE")
        // Settle real deals where Seats 1 & 2 are all-in from the blinds until Seat 0 busts them both.
        var championFound = false
        for (seed in 1L..60L) {
            val c = TableMatchController("elim-champ-$seed", holdem, elimRules, PlayMode.SOLO_AI, seats, Random(seed))
            c.seatChipStacks[0] = 600L
            c.seatChipStacks[1] = 5L
            c.seatChipStacks[2] = 5L
            c.startNewDeal(explicitSeed = seed)
            var g = 0
            while (!c.isDealComplete() && g++ < 40) {
                if (c.snapshot().activeSeatIndex == 0) {
                    val ids = c.snapshot(defaultViewerSeat = 0).actionButtons.map { it.id }
                    assertTrue(c.triggerAction(0, if ("CALL" in ids) "CALL" else "CHECK"))
                } else {
                    assertTrue(c.stepAiTurnIfNeeded())
                }
            }
            assertTrue(c.isDealComplete())
            if ((c.seatChipStacks[1] ?: 0L) == 0L && (c.seatChipStacks[2] ?: 0L) == 0L) {
                assertEquals("The last funded seat must be crowned when the deal settles", 0, c.matchChampionSeat)
                assertEquals(0, c.snapshot().matchChampionSeat)
                championFound = true
                break
            } else {
                assertNull("No champion while another seat still has chips", c.matchChampionSeat)
            }
        }
        assertTrue("Fixture must reach a deal where Seat 0 busts both opponents", championFound)

        val elimCtrl = TableMatchController("elim-1", holdem, elimRules, PlayMode.SOLO_AI, seats, Random(11))
        assertEquals(200L, elimCtrl.seatChipStacks[0])
        // Simulate Seat 1 & Seat 2 busting while Seat 0 survives
        elimCtrl.seatChipStacks[0] = 600L
        elimCtrl.seatChipStacks[1] = 0L
        elimCtrl.seatChipStacks[2] = 0L
        elimCtrl.startNewDeal(explicitSeed = 12L)
        // With <2 funded seats on fresh startNewDeal, table resets cleanly for a new match
        assertEquals(200L, elimCtrl.seatChipStacks[1])

        // Simulate 1 seat eliminated out of 3: remaining 2 play Deal #2 without Seat 2!
        val elimCtrl2 = TableMatchController("elim-2", holdem, elimRules, PlayMode.SOLO_AI, seats, Random(15))
        elimCtrl2.seatChipStacks[0] = 300L
        elimCtrl2.seatChipStacks[1] = 300L
        elimCtrl2.seatChipStacks[2] = 0L
        elimCtrl2.startNewDeal(explicitSeed = 16L)
        assertTrue("Busted seat must be marked eliminated", 2 in elimCtrl2.eliminatedSeats)
        assertEquals(2, elimCtrl2.snapshot().eliminatedSeats.single())

        // 3. BANK_LOAN mode: busted seat can borrow from Bank & debt is tracked
        val bankRules = holdem.defaultRuleset.copy(startingPlayChips = 400L)
            .withHouseRule("bankruptcyMode", "BANK_LOAN")
        val bankCtrl = TableMatchController("bank-1", holdem, bankRules, PlayMode.SOLO_AI, seats, Random(21))
        bankCtrl.seatChipStacks[0] = 0L
        assertTrue(bankCtrl.borrowFromBank(0))
        assertEquals(200L, bankCtrl.seatChipStacks[0])
        assertEquals(200L, bankCtrl.totalDebtForSeat(0))
        assertEquals(200L, bankCtrl.snapshot().totalDebtBySeat[0])

        // 4. PEER_OR_BANK_LOAN mode: busted seat borrows directly from wealthy opponent!
        val peerRules = holdem.defaultRuleset.copy(startingPlayChips = 400L)
            .withHouseRule("bankruptcyMode", "PEER_OR_BANK_LOAN")
        val peerCtrl = TableMatchController("peer-1", holdem, peerRules, PlayMode.SOLO_AI, seats, Random(31))
        peerCtrl.seatChipStacks[0] = 0L
        peerCtrl.seatChipStacks[1] = 800L
        assertTrue(peerCtrl.borrowFromPeer(borrowerSeat = 0, lenderSeat = 1))
        assertEquals(200L, peerCtrl.seatChipStacks[0])
        assertEquals(600L, peerCtrl.seatChipStacks[1])
        assertEquals(200L, peerCtrl.totalDebtForSeat(0))
        assertEquals(200L, peerCtrl.peerDebtLedger[0 to 1])

        // 5. UNLIMITED_REBUY mode: busted seat auto-tops up to startingPlayChips with 0 debt
        val rebuyRules = holdem.defaultRuleset.copy(startingPlayChips = 500L)
            .withHouseRule("bankruptcyMode", "UNLIMITED_REBUY")
        val rebuyCtrl = TableMatchController("rebuy-1", holdem, rebuyRules, PlayMode.SOLO_AI, seats, Random(41))
        rebuyCtrl.seatChipStacks[0] = 0L
        rebuyCtrl.startNewDeal(explicitSeed = 42L)
        assertTrue((rebuyCtrl.seatChipStacks[0] ?: 0L) >= 480L) // 500 minus at most blinds
        assertEquals(0L, rebuyCtrl.totalDebtForSeat(0))
    }

    @Test
    fun soloOneHumanPersistentChipPokerPauseAndResumePreservesStacks() {
        val stud5 = requireNotNull(registry.getPreset("five-card-stud"))
        val rules = stud5.defaultRuleset.copy(startingPlayChips = 500L, matchMode = MatchMode.DROP_IN)
            .withHouseRule("bankruptcyMode", "BANK_LOAN")
        val seats = listOf(
            Seat(0, "solo-human", "You", isAi = false, playChips = 500L),
            Seat(1, "ai-1", "AI 2", isAi = true, aiDifficultyTier = 6, playChips = 500L),
            Seat(2, "ai-2", "AI 3", isAi = true, aiDifficultyTier = 6, playChips = 500L)
        )
        val original = TableMatchController("solo-stud-1", stud5, rules, PlayMode.SOLO_AI, seats, Random(99))
        // Step AI turns until the human's turn, then let the human act once
        var guard = 0
        while (!original.isDealComplete() && original.snapshot().activeSeatIndex != 0 && guard++ < 20) {
            original.stepAiTurnIfNeeded()
        }
        assertFalse(original.isDealComplete())
        assertEquals(0, original.snapshot().activeSeatIndex)
        val humanButtons = original.snapshot(defaultViewerSeat = 0).actionButtons.map { it.id }
        val humanAction = if ("CALL" in humanButtons) "CALL" else "CHECK"
        assertTrue(original.triggerAction(0, humanAction))
        val beforeSnap = original.snapshot(defaultViewerSeat = 0)
        val paused = original.exportPausedSnapshot(nowMs = 1_700_000_000_000L)
        assertTrue("The human action must be in the exported history", paused.dealActionHistory.contains("ACT:0:$humanAction"))

        val restored = TableMatchController.fromPausedSnapshot(paused, stud5, rules)
        val afterSnap = restored.snapshot(defaultViewerSeat = 0)

        assertEquals(beforeSnap.dealNumber, afterSnap.dealNumber)
        assertEquals(beforeSnap.activeSeatIndex, afterSnap.activeSeatIndex)
        assertEquals(beforeSnap.handCards.map { it.id }, afterSnap.handCards.map { it.id })
        assertEquals(beforeSnap.seatChipStacks, afterSnap.seatChipStacks)
        assertEquals(beforeSnap.seatStreetBets, afterSnap.seatStreetBets)
        assertEquals(beforeSnap.currentPotChips, afterSnap.currentPotChips)
        assertEquals(beforeSnap.visibleSeatCards.map { v -> v.cards.map { it.id } }, afterSnap.visibleSeatCards.map { v -> v.cards.map { it.id } })
        assertEquals(1, restored.seats.count { !it.isAi })
    }

    @Test
    fun customStartingBetAppliesToHoldemBlindsAndStudBringIn() {
        val holdem = requireNotNull(registry.getPreset("texas-holdem"))
        val holdemRules = holdem.defaultRuleset.withHouseRule("startingBet", "40")
        assertEquals(40L, PokerVyingEngine.effectiveStartingBet(holdemRules))
        val deck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val holdemState = PokerVyingEngine.createPokerDeal(
            ruleset = holdemRules,
            seatStacks = mapOf(0 to 1000L, 1 to 1000L, 2 to 1000L),
            shuffledCards = deck
        )
        assertEquals(40L, holdemState.minRaise)
        assertEquals(40L, holdemState.currentBet)
        assertEquals(60L, holdemState.totalPot) // 20 small blind + 40 big blind

        val stud5 = requireNotNull(registry.getPreset("five-card-stud"))
        val studRules = stud5.defaultRuleset.withHouseRule("startingBet", "20")
        assertEquals(20L, PokerVyingEngine.effectiveStartingBet(studRules))
        val studState = PokerVyingEngine.createPokerDeal(
            ruleset = studRules,
            seatStacks = mapOf(0 to 500L, 1 to 500L, 2 to 500L),
            shuffledCards = deck
        )
        // The first raise completes the bring-in of 10 to a full bet of 20.
        assertEquals(10L, studState.minRaise)
        assertEquals(10L, studState.currentBet) // bring-in = startingBet / 2
    }

    @Test
    fun scoringHandInspectorDetectsScoringHandsAcrossFamilies() {
        val deck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        fun card(suit: String, rank: Int) = deck.first { it.suit == suit && it.rank == rank }

        // 1. Poker: 5-Card Stud Flush + 3-card flush draw on partial visible cards
        val stud5 = requireNotNull(registry.getPreset("five-card-stud"))
        val flushInspection = com.cardgames.core.engine.ScoringHandInspector.inspect(
            heading = "Your Hand",
            cards = listOf(card("HEARTS", 14), card("HEARTS", 13), card("HEARTS", 10), card("HEARTS", 7), card("HEARTS", 2)),
            preset = stud5,
            ruleset = stud5.defaultRuleset
        )
        assertTrue(flushInspection.entries.any { it.title.contains("Flush", ignoreCase = true) })

        val partialStud = com.cardgames.core.engine.ScoringHandInspector.inspect(
            heading = "Bob's Face-Up Cards",
            cards = listOf(card("SPADES", 14), card("SPADES", 12), card("SPADES", 9)),
            preset = stud5,
            ruleset = stud5.defaultRuleset
        )
        assertTrue(partialStud.entries.any { it.title.contains("3-Card Flush Draw", ignoreCase = true) })

        // 2. Cribbage: Fifteens + Pair + Run + His Nobs
        val cribbage = requireNotNull(registry.getPreset("cribbage"))
        val cribInspection = com.cardgames.core.engine.ScoringHandInspector.inspect(
            heading = "Cribbage Hand",
            cards = listOf(card("HEARTS", 5), card("CLUBS", 5), card("DIAMONDS", 5), card("SPADES", 11)),
            extraContextCards = listOf(card("SPADES", 5)),
            preset = cribbage,
            ruleset = cribbage.defaultRuleset
        )
        assertTrue(cribInspection.entries.any { it.title.contains("29 pts") })
        assertTrue(cribInspection.entries.any { it.title.contains("His Nobs") })
        assertTrue(cribInspection.entries.any { it.title.contains("Fifteen for 2") })

        // 3. Rummy: Set + Run + zero deadwood
        val gin = requireNotNull(registry.getPreset("gin-rummy"))
        val rummyInspection = com.cardgames.core.engine.ScoringHandInspector.inspect(
            heading = "Gin Hand",
            cards = listOf(
                card("HEARTS", 7), card("SPADES", 7), card("CLUBS", 7),
                card("DIAMONDS", 9), card("DIAMONDS", 10), card("DIAMONDS", 11)
            ),
            preset = gin,
            ruleset = gin.defaultRuleset
        )
        assertTrue(rummyInspection.entries.any { it.pointsLabel == "SET" })
        assertTrue(rummyInspection.entries.any { it.pointsLabel == "RUN" })
        assertTrue(rummyInspection.entries.any { it.title.contains("Zero Deadwood") })

        // 4. Hearts: Queen of Spades + Hearts penalty
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val heartsInspection = com.cardgames.core.engine.ScoringHandInspector.inspect(
            heading = "Last Trick",
            cards = listOf(card("SPADES", 12), card("HEARTS", 14), card("HEARTS", 10), card("CLUBS", 4)),
            preset = hearts,
            ruleset = hearts.defaultRuleset
        )
        assertTrue(heartsInspection.entries.any { it.title.contains("15 pts") })
    }

    @Test
    fun defaultSuitsHighlightingAndNonExclusiveGroupToggles() {
        val spades = requireNotNull(registry.getPreset("spades")).defaultRuleset
        val scopa = requireNotNull(registry.getPreset("scopa")).defaultRuleset
        val swissJass = requireNotNull(registry.getPreset("swiss-jass")).defaultRuleset
        val fiveSuit = spades.copy(deckSystemId = DeckSystemIds.FIVE_SUIT_65)
        val fiveSymbol = spades.copy(deckSystemId = DeckSystemIds.FIVE_SYMBOL_54)

        // Default highlights each game's native suits
        assertEquals(AdventurousHouseRules.FRENCH_SUIT_IDS, AdventurousHouseRules.effectiveSuits(spades))
        assertEquals(AdventurousHouseRules.LATIN_SUIT_IDS, AdventurousHouseRules.effectiveSuits(scopa))
        assertEquals(AdventurousHouseRules.SWISS_SUIT_IDS, AdventurousHouseRules.effectiveSuits(swissJass))
        assertEquals(AdventurousHouseRules.FRENCH_SUIT_IDS + "STARS", AdventurousHouseRules.effectiveSuits(fiveSuit))
        assertEquals(AdventurousHouseRules.SYMBOL_SUIT_IDS, AdventurousHouseRules.effectiveSuits(fiveSymbol))

        // French, Latin, Swiss, and Symbols toggle independently (not mutually exclusive)
        val frenchAndLatin = AdventurousHouseRules.toggleSuitGroup(spades, AdventurousHouseRules.LATIN_SUIT_IDS)
        assertEquals(
            (AdventurousHouseRules.FRENCH_SUIT_IDS + AdventurousHouseRules.LATIN_SUIT_IDS).toSet(),
            AdventurousHouseRules.effectiveSuits(frenchAndLatin).toSet()
        )
        val plusSwiss = AdventurousHouseRules.toggleSuitGroup(frenchAndLatin, AdventurousHouseRules.SWISS_SUIT_IDS)
        assertEquals(12, AdventurousHouseRules.effectiveSuits(plusSwiss).size)
        val plusSymbols = AdventurousHouseRules.toggleSuitGroup(plusSwiss, AdventurousHouseRules.SYMBOL_SUIT_IDS)
        assertEquals(17, AdventurousHouseRules.effectiveSuits(plusSymbols).size)

        // Toggling French off leaves Latin + Swiss + Symbols (13 suits)
        val withoutFrench = AdventurousHouseRules.toggleSuitGroup(plusSymbols, AdventurousHouseRules.FRENCH_SUIT_IDS)
        assertEquals(13, AdventurousHouseRules.effectiveSuits(withoutFrench).size)
        assertTrue(AdventurousHouseRules.FRENCH_SUIT_IDS.none { it in AdventurousHouseRules.effectiveSuits(withoutFrench) })

        // Toggling Latin off from French + Latin normalizes cleanly back to Default (no custom override)
        val backToDefault = AdventurousHouseRules.toggleSuitGroup(frenchAndLatin, AdventurousHouseRules.LATIN_SUIT_IDS)
        assertTrue(AdventurousHouseRules.parseCustomSuits(backToDefault).isEmpty())
        assertEquals(AdventurousHouseRules.FRENCH_SUIT_IDS, AdventurousHouseRules.effectiveSuits(backToDefault))

        // Individual suit toggle starts from the game's default suits and normalizes back when restored
        val minusHearts = AdventurousHouseRules.toggleSuit(spades, "HEARTS")
        assertEquals(setOf("SPADES", "DIAMONDS", "CLUBS"), AdventurousHouseRules.effectiveSuits(minusHearts).toSet())
        val restored = AdventurousHouseRules.toggleSuit(minusHearts, "HEARTS")
        assertTrue(AdventurousHouseRules.parseCustomSuits(restored).isEmpty())
    }
}
