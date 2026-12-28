package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TablePhase
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.LayoutAddingEngine
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Deep gameplay correctness & invariant tests verifying real card-game rules during
 * multi-turn and multi-deal live play through [TableMatchController]:
 *  - Zero duplicate cards & strict no-soft-lock guarantee across all 8 families
 *  - Trick-taking follow-suit enforcement, Hearts breaking, and 26-point conservation
 *  - Poker chip conservation, folded-hand redaction, and Stud up-card progression
 *  - Multi-deal continuity (3 consecutive deals: cumulative scores == sum of deal deltas)
 *  - Pass-and-Play privacy handoff & deterministic action-log replay fidelity
 */
class GameplayInvariantsAndCorrectnessTest {

    private val registry = DefaultFamilyRegistry.create()

    private fun makeSeats(count: Int, humanCount: Int = 1, chips: Long = 1000L): List<Seat> =
        (0 until count).map { i ->
            Seat(
                seatIndex = i,
                peerId = if (i < humanCount) "human-$i" else "ai-$i",
                displayName = if (i < humanCount) "Player ${i + 1}" else "Bot ${i + 1}",
                isAi = i >= humanCount,
                aiDifficultyTier = 6,
                playChips = chips
            )
        }

    private fun driveOneTurn(ctrl: TableMatchController): Boolean {
        val snap = ctrl.snapshot()
        if (snap.dealComplete) return false
        val active = snap.activeSeatIndex
        val seat = ctrl.seats.firstOrNull { it.seatIndex == active }
        if (seat != null && seat.isAi) {
            return ctrl.stepAiTurnIfNeeded()
        }
        val activeSnap = ctrl.snapshot(defaultViewerSeat = active)
        if (activeSnap.phase == TablePhase.PASSING && activeSnap.handCards.size >= 3) {
            if (ctrl.playSelectedCards(active, activeSnap.handCards.take(3))) {
                return true
            }
        }
        if (activeSnap.canPlayCardsNow && activeSnap.handCards.isNotEmpty()) {
            val legalCard = activeSnap.handCards.firstOrNull {
                activeSnap.legalCardIds.isEmpty() || it.id in activeSnap.legalCardIds
            }
            if (legalCard != null && ctrl.playSelectedCards(active, listOf(legalCard))) {
                return true
            }
        }
        val action = activeSnap.actionButtons.firstOrNull { it.id != "NEXT_DEAL" && it.id != "NEW_MATCH" }
        if (action != null && ctrl.triggerAction(active, action.id)) {
            return true
        }
        return false
    }

    @Test
    fun noDuplicateCardsAndNoSoftLocksAcrossAllEightFamilies() {
        val flagships = listOf(
            "hearts", "spades", "euchre", "briscola", "french-tarot",
            "texas-holdem", "omaha", "five-card-stud", "seven-card-stud", "five-card-draw", "badugi", "blackjack", "truco",
            "gin-rummy", "classic-rummy-500",
            "cribbage", "sevens",
            "scopa", "hanafuda-koi-koi",
            "crazy-eights", "president", "big-two",
            "cheat", "golf-grid", "thirty-one",
            "war-battle", "speed", "egyptian-ratscrew", "ninety-nine"
        )

        for (presetId in flagships) {
            val preset = requireNotNull(registry.getPreset(presetId)) { "Missing preset $presetId" }
            val count = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
            val seats = makeSeats(count, humanCount = 1, chips = preset.defaultRuleset.startingPlayChips)
            val ctrl = TableMatchController("inv-$presetId", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, Random(101))

            var turns = 0
            while (!ctrl.isDealComplete() && turns < 500) {
                val snap = ctrl.snapshot()
                // Active seat must always be valid
                assertTrue(
                    "$presetId: invalid activeSeatIndex ${snap.activeSeatIndex}",
                    snap.activeSeatIndex in 0 until seats.size
                )
                // Active human turn must never soft-lock: must have legal cards OR an action button
                val activeSeat = seats.first { it.seatIndex == snap.activeSeatIndex }
                if (!activeSeat.isAi) {
                    val viewerSnap = ctrl.snapshot(defaultViewerSeat = activeSeat.seatIndex)
                    val hasPlayable = viewerSnap.canPlayCardsNow &&
                        viewerSnap.handCards.any { viewerSnap.legalCardIds.isEmpty() || it.id in viewerSnap.legalCardIds }
                    val hasAction = viewerSnap.actionButtons.isNotEmpty()
                    assertTrue(
                        "$presetId turn $turns: human seat ${activeSeat.seatIndex} soft-locked (no legal card and no action button)",
                        hasPlayable || hasAction
                    )
                }

                // Across all seats, hand card IDs must never overlap
                val allHandIds = seats.flatMap { s -> ctrl.snapshot(defaultViewerSeat = s.seatIndex).handCards.map { it.id } }
                assertEquals(
                    "$presetId turn $turns: duplicate card IDs detected across seat hands",
                    allHandIds.size,
                    allHandIds.toSet().size
                )

                assertTrue("$presetId stalled at turn $turns", driveOneTurn(ctrl))
                turns++
            }
            assertTrue("$presetId did not complete deal within 500 turns", ctrl.isDealComplete())
            val doneSnap = ctrl.snapshot()
            assertNotNull("$presetId missing DealSummary at completion", doneSnap.lastDealSummary)
        }
    }

    @Test
    fun heartsEnforcesFollowSuitRejectsIllegalPlaysAndConserves26PenaltyPoints() {
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val seats = makeSeats(4, humanCount = 1, chips = 0L)
        val ctrl = TableMatchController("hearts-rules", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats, Random(77))

        var illegalChecked = false
        var turns = 0
        while (!ctrl.isDealComplete() && turns < 200) {
            val snap = ctrl.snapshot()
            if (snap.activeSeatIndex == 0 && snap.canPlayCardsNow && snap.phase == TablePhase.PLAYING) {
                val illegalCard = snap.handCards.firstOrNull {
                    snap.legalCardIds.isNotEmpty() && it.id !in snap.legalCardIds
                }
                if (illegalCard != null) {
                    val beforeIds = snap.handCards.map { it.id }
                    val accepted = ctrl.playSelectedCards(0, listOf(illegalCard))
                    assertFalse("Hearts must reject illegal off-suit/unbroken-heart card ${illegalCard.displayName}", accepted)
                    assertEquals("Rejected play must not alter hand", beforeIds, ctrl.snapshot().handCards.map { it.id })
                    illegalChecked = true
                }
            }
            assertTrue(driveOneTurn(ctrl))
            turns++
        }

        assertTrue("Hearts deal must complete", ctrl.isDealComplete())
        assertTrue("Expected at least one illegal-card rejection check during Hearts deal", illegalChecked)

        val summary = requireNotNull(ctrl.snapshot().lastDealSummary)
        val deltas = summary.rows.map { it.dealDelta }
        val totalPts = deltas.sum()
        // Either normal deal (sum == 26) or Shoot-the-Moon (one seat 0, three seats 26 => sum == 78)
        assertTrue(
            "Hearts total deal penalty points must be 26 (normal) or 78 (shoot the moon), got $totalPts ($deltas)",
            totalPts == 26 || totalPts == 78
        )
    }

    @Test
    fun pokerConservesChipsAcrossMultipleDealsAndRedactsFoldedHoleCards() {
        val presets = listOf("texas-holdem", "omaha", "five-card-stud", "seven-card-stud")
        for (presetId in presets) {
            val preset = requireNotNull(registry.getPreset(presetId))
            val rules = preset.defaultRuleset.copy(startingPlayChips = 500L)
                .withHouseRule("bankruptcyMode", "ELIMINATE")
            val seats = makeSeats(4, humanCount = 1, chips = 500L)
            val initialTotal = 4 * 500L
            val ctrl = TableMatchController("poker-inv-$presetId", preset, rules, PlayMode.SOLO_AI, seats, Random(202))
            val isStud = PokerVyingEngine.isStudRuleset(rules)
            var forcedFoldsChecked = 0

            repeat(3) { dealIdx ->
                if (dealIdx > 0) {
                    if (ctrl.matchChampionSeat != null) return@repeat
                    assertTrue(ctrl.triggerAction(0, "NEXT_DEAL"))
                }
                var maxUpCardsSeen = 0
                val publicUpCardIds = mutableMapOf<Int, Set<Int>>()
                var forcedSeat0Fold = false
                var guard = 0
                while (!ctrl.isDealComplete() && guard < 250) {
                    val snap = ctrl.snapshot()
                    if (isStud) {
                        val upCount = snap.visibleSeatCards.maxOfOrNull { it.cards.size } ?: 0
                        if (upCount > maxUpCardsSeen) maxUpCardsSeen = upCount
                        for (seatCards in snap.visibleSeatCards) {
                            publicUpCardIds[seatCards.seatIndex] = seatCards.cards.map { it.id }.toSet()
                        }
                    }
                    // Force a fold for human Seat 0 (in Stud once 2 public up-cards show; otherwise on Deal 1)
                    // so every poker variant checks folded hole-card redaction deterministically.
                    val activeSnap = ctrl.snapshot(defaultViewerSeat = 0)
                    val shouldForceFold = !forcedSeat0Fold &&
                        snap.activeSeatIndex == 0 &&
                        activeSnap.actionButtons.any { it.id == "FOLD" } &&
                        (if (isStud) publicUpCardIds[0].orEmpty().size >= 2 else dealIdx == 0)
                    if (shouldForceFold) {
                        assertTrue(ctrl.triggerAction(0, "FOLD"))
                        forcedSeat0Fold = true
                        guard++
                        continue
                    }
                    assertTrue("$presetId deal ${dealIdx + 1} stalled", driveOneTurn(ctrl))
                    guard++
                }
                assertTrue("$presetId deal ${dealIdx + 1} must complete", ctrl.isDealComplete())
                val endSnap = ctrl.snapshot()
                val stackSum = endSnap.seatChipStacks.values.sum()
                assertEquals(
                    "$presetId deal ${dealIdx + 1}: total chips across table must be strictly conserved",
                    initialTotal,
                    stackSum
                )
                val summary = requireNotNull(endSnap.lastDealSummary)
                if (forcedSeat0Fold) {
                    val foldedRow = summary.rows.first { it.seatIndex == 0 }
                    assertTrue(
                        "$presetId: forced folded seat 0 must be marked Folded, got: ${foldedRow.handDescription}",
                        foldedRow.handDescription?.contains("Folded", ignoreCase = true) == true
                    )
                    val expectedIds = if (isStud) publicUpCardIds[0].orEmpty() else emptySet()
                    assertEquals(
                        "$presetId: forced folded seat 0 must reveal exactly its public up-cards",
                        expectedIds,
                        foldedRow.revealedCards.map { it.id }.toSet()
                    )
                    assertEquals(expectedIds.size, foldedRow.revealedCards.size)
                    forcedFoldsChecked++
                }
                for (row in summary.rows) {
                    if (row.handDescription?.contains("Folded", ignoreCase = true) == true) {
                        // Folded player's hole cards are never exposed: exactly the public up-cards in Stud, none otherwise
                        val expectedIds = if (isStud) publicUpCardIds[row.seatIndex].orEmpty() else emptySet()
                        assertEquals(
                            "$presetId: folded seat ${row.seatIndex} must reveal exactly its public up-cards",
                            expectedIds,
                            row.revealedCards.map { it.id }.toSet()
                        )
                        assertEquals(expectedIds.size, row.revealedCards.size)
                    }
                }
                if (isStud) {
                    assertTrue("$presetId should display face-up Stud cards during play", maxUpCardsSeen >= 1)
                }
            }
            assertTrue("$presetId must check a forced folded seat's revealed cards by seatIndex", forcedFoldsChecked > 0)
        }
    }

    @Test
    fun multiDealContinuityMatchesCumulativeScoresToSumOfDealDeltas() {
        val multiDealPresets = listOf("hearts", "spades", "cribbage", "gin-rummy", "scopa", "crazy-eights", "thirty-one")
        for (presetId in multiDealPresets) {
            val preset = requireNotNull(registry.getPreset(presetId))
            val count = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
            val seats = makeSeats(count, humanCount = 1, chips = 0L)
            val highTargetRules = preset.defaultRuleset.withHouseRule("matchTarget", "0").withHouseRule("lives", "7")
            val ctrl = TableMatchController("multi-$presetId", preset, highTargetRules, PlayMode.SOLO_AI, seats, Random(303))
            val expectedTotals = seats.associate { it.seatIndex to 0 }.toMutableMap()

            for (dealNum in 1..3) {
                if (dealNum > 1) {
                    assertTrue("$presetId NEXT_DEAL failed before deal $dealNum", ctrl.triggerAction(0, "NEXT_DEAL"))
                    assertEquals("$presetId dealNumber mismatch", dealNum, ctrl.dealNumber)
                }
                var guard = 0
                while (!ctrl.isDealComplete() && guard < 400) {
                    assertTrue("$presetId deal $dealNum stalled", driveOneTurn(ctrl))
                    guard++
                }
                assertTrue("$presetId deal $dealNum must complete", ctrl.isDealComplete())
                val doneSnap = ctrl.snapshot()
                val summary = requireNotNull(doneSnap.lastDealSummary)
                assertEquals(dealNum, summary.dealNumber)
                assertEquals("$presetId deal $dealNum: one summary row per seat", seats.map { it.seatIndex }.toSet(), summary.rows.map { it.seatIndex }.toSet())
                assertEquals(seats.size, summary.rows.size)
                for (row in summary.rows) {
                    expectedTotals[row.seatIndex] = expectedTotals.getValue(row.seatIndex) + row.dealDelta
                    assertEquals(
                        "$presetId deal $dealNum seat ${row.seatIndex}: summary total must equal cumulative sum of deltas",
                        expectedTotals.getValue(row.seatIndex),
                        row.newTotal
                    )
                }
                assertEquals("$presetId deal $dealNum: snapshot totals", expectedTotals.toMap(), doneSnap.cumulativeScores)
            }
        }
    }

    @Test
    fun passAndPlayTriggersPrivacyHandoffAndDeterministicReplayMatchesByteForByte() {
        val spades = requireNotNull(registry.getPreset("spades"))
        val seats = makeSeats(4, humanCount = 2, chips = 0L)
        val original = TableMatchController("pnp-spades", spades, spades.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(404))

        var sawHandoff = false
        var checkedPausedHandoff = false
        var steps = 0
        while (!original.isDealComplete() && steps < 40) {
            val snap = original.snapshot()
            if (snap.awaitingPrivacyHandoffForSeat == 1 && !checkedPausedHandoff) {
                // Pausing while seat 1 has not yet confirmed the handoff must keep it pending after restore.
                checkedPausedHandoff = true
                val pausedAtHandoff = original.exportPausedSnapshot(nowMs = 1_700_000_000_000L)
                val restoredAtHandoff = TableMatchController.fromPausedSnapshot(pausedAtHandoff, spades, spades.defaultRuleset)
                val seat1View = restoredAtHandoff.snapshot(defaultViewerSeat = 1)
                assertEquals(1, seat1View.awaitingPrivacyHandoffForSeat)
                assertTrue("Restored handoff must hide seat 1's hand", seat1View.handCards.isEmpty())
                assertTrue("Restored handoff must hide seat 1's legal cards", seat1View.legalCardIds.isEmpty())
                assertTrue("Restored handoff must hide seat 1's controls", seat1View.actionButtons.isEmpty())
            }
            if (snap.awaitingPrivacyHandoffForSeat != null) {
                sawHandoff = true
                assertTrue(
                    "Pass-and-play snapshot must redact private hand while handoff is pending",
                    snap.handCards.isEmpty() && snap.legalCardIds.isEmpty() && !snap.canPlayCardsNow
                )
                original.confirmPassAndPlayHandoff()
            }
            assertTrue(driveOneTurn(original))
            steps++
        }
        assertTrue("Pass-and-Play with 2 humans must trigger privacy handoff between human turns", sawHandoff)
        assertTrue("Must pause and restore while seat 1's handoff is pending", checkedPausedHandoff)

        // Export paused snapshot mid-deal and verify deterministic reconstruction matches exactly
        val beforeSnap = original.snapshot(defaultViewerSeat = 0, forceViewerSeat = true)
        val paused = original.exportPausedSnapshot(nowMs = 1_700_000_000_000L)
        val restored = TableMatchController.fromPausedSnapshot(paused, spades, spades.defaultRuleset)
        val afterSnap = restored.snapshot(defaultViewerSeat = 0, forceViewerSeat = true)

        assertEquals(beforeSnap.phase, afterSnap.phase)
        assertEquals(beforeSnap.activeSeatIndex, afterSnap.activeSeatIndex)
        assertEquals(beforeSnap.handCards.map { it.id }, afterSnap.handCards.map { it.id })
        assertEquals(beforeSnap.tableCards.map { it.id }, afterSnap.tableCards.map { it.id })
        assertEquals(beforeSnap.cumulativeScores, afterSnap.cumulativeScores)
    }

    /** Spades hands each Seat's running bag count to the next Deal. */
    private fun carriesBags(carry: String) = carry.split(",").any { (it.toIntOrNull() ?: 0) > 0 }

    @Test
    fun pausedSpadesMatchKeepsTheSandbagsCarriedIntoTheDeal() {
        val spades = requireNotNull(registry.getPreset("spades"))
        val seats = makeSeats(4, humanCount = 0, chips = 0L)
        val rules = spades.defaultRuleset.withHouseRule("matchTarget", "0")
        val original = TableMatchController("bags-spades", spades, rules, PlayMode.SOLO_AI, seats, Random(909))
        var sawCarriedBags = false
        var sawPenalty = false

        for (dealNum in 1..60) {
            if (dealNum > 1) assertTrue(original.triggerAction(0, "NEXT_DEAL"))
            repeat(2) { assertTrue(original.stepAiTurnIfNeeded()) }
            val paused = original.exportPausedSnapshot(nowMs = 1_700_000_000_000L + dealNum)
            if (carriesBags(paused.gameCarry)) sawCarriedBags = true
            val restored = TableMatchController.fromPausedSnapshot(paused, spades, rules)
            assertEquals("deal $dealNum carried bags", paused.gameCarry, restored.exportPausedSnapshot().gameCarry)

            // Finish both tables with the same actions and compare the scored deal.
            var applied = paused.dealActionHistory.size
            var guard = 0
            while (!original.isDealComplete() && guard++ < 400) {
                assertTrue(original.stepAiTurnIfNeeded())
                val history = original.exportPausedSnapshot().dealActionHistory
                for (entry in history.drop(applied)) assertTrue(restored.applySerializedAction(entry))
                applied = history.size
            }
            assertTrue(original.isDealComplete())
            assertTrue(restored.isDealComplete())
            assertEquals("deal $dealNum totals after resume", original.cumulativeScores, restored.cumulativeScores)
            assertEquals("deal $dealNum summary after resume", original.snapshot().lastDealSummary, restored.snapshot().lastDealSummary)
            if (original.snapshot().recentLog.any { it.contains("ten bags", ignoreCase = true) }) sawPenalty = true
            if (sawCarriedBags && sawPenalty) break
        }
        assertTrue("The match must carry bags into a later deal", sawCarriedBags)
        assertTrue("The match must reach a sandbag penalty", sawPenalty)
    }

    @Test
    fun cribbagePeggingAndShowScoresMatchEngineScorer() {
        val cribbage = requireNotNull(registry.getPreset("cribbage"))
        val seats = makeSeats(2, humanCount = 1, chips = 0L)
        val ctrl = TableMatchController("crib-rules", cribbage, cribbage.defaultRuleset, PlayMode.SOLO_AI, seats, Random(505))

        var guard = 0
        while (!ctrl.isDealComplete() && guard < 200) {
            val snap = ctrl.snapshot()
            assertEquals(TablePhase.PLAYING, snap.phase)
            assertTrue(driveOneTurn(ctrl))
            guard++
        }
        assertTrue("Cribbage deal must finish cleanly", ctrl.isDealComplete())
        val summary = requireNotNull(ctrl.snapshot().lastDealSummary)
        val starter = summary.boardCards.firstOrNull()
        assertNotNull("Cribbage summary should display the cut starter card", starter)
        assertEquals("Cribbage summary must list both seats", setOf(0, 1), summary.rows.map { it.seatIndex }.toSet())
        for (row in summary.rows) {
            assertEquals("Seat ${row.seatIndex} must reveal its four-card show hand", 4, row.revealedCards.size)
            // The dealer counts the crib as well.
            val crib = if (row.seatIndex == ctrl.snapshot().dealerSeatIndex) LayoutAddingEngine.scoreCribbageHand(summary.extraCards, starter!!, isCrib = true) else 0
            val expectedShow = LayoutAddingEngine.scoreCribbageHand(row.revealedCards, starter!!, isCrib = false) + crib
            assertEquals(
                "Cribbage summary show score for seat ${row.seatIndex}",
                "Show: $expectedShow pts",
                row.handDescription
            )
        }
    }

    @Test
    fun customRaiseAmountLoanRepaymentDealerPotAndSoloUndoWorkEndToEnd() {
        // 1. Custom RAISE_TO + pokerRaiseBounds + Dealer/Pot/StreetBets (#44, #49)
        val holdem = requireNotNull(registry.getPreset("texas-holdem"))
        val rules = holdem.defaultRuleset.copy(startingPlayChips = 1000L)
            .withHouseRule("bankruptcyMode", "PEER_OR_BANK_LOAN")
        val seats = makeSeats(3, humanCount = 1, chips = 1000L)
        val ctrl = TableMatchController("raise-loan-test", holdem, rules, PlayMode.SOLO_AI, seats, Random(707))
        // Seat 0 is UTG in 3-handed deal #1 (dealer=0 -> SB=1 -> BB=2 -> firstToAct=0)
        val initialSnap = ctrl.snapshot()
        assertEquals(0, initialSnap.dealerSeatIndex)
        assertNotNull(initialSnap.currentPotChips)
        assertTrue(initialSnap.seatStreetBets.isNotEmpty())
        val bounds = requireNotNull(initialSnap.pokerRaiseBounds) { "Expected pokerRaiseBounds on active Hold'em turn" }
        assertFalse(bounds.isFixedLimit)
        assertTrue(bounds.maxRaiseTo >= 120L)
        assertTrue(ctrl.triggerAction(0, "RAISE_TO:120"))
        val afterRaise = ctrl.snapshot()
        assertEquals(120L, afterRaise.seatStreetBets[0])

        // 2. Solo Undo rewinds Seat 0's custom raise cleanly (#48)
        assertTrue(afterRaise.canUndo)
        assertTrue(ctrl.undoLastHumanMove())
        val rewound = ctrl.snapshot()
        assertEquals(0, rewound.activeSeatIndex)
        assertEquals(null, rewound.seatStreetBets[0])

        // 3. Loan Repayment repays peer debt first, then Bank debt, preserving reserve (#46)
        ctrl.seatChipStacks[0] = 0L
        assertTrue(ctrl.borrowFromPeer(borrowerSeat = 0, lenderSeat = 1))
        assertTrue(ctrl.borrowFromBank(seatIndex = 0))
        val loanAmt = ctrl.loanAmount()
        assertEquals(loanAmt * 2L, ctrl.totalDebtForSeat(0))
        // Simulate player winning just enough to repay ONE loan while keeping the starting-bet reserve:
        // the peer lender must be repaid first and the bank debt left untouched.
        val reserve = PokerVyingEngine.effectiveStartingBet(rules)
        ctrl.seatChipStacks[0] = loanAmt + reserve
        val lenderBefore = ctrl.seatChipStacks[1] ?: 0L
        assertTrue(ctrl.repayLoans(0))
        assertEquals("Only the bank loan may remain", loanAmt, ctrl.totalDebtForSeat(0))
        assertEquals("Peer lender must be repaid first", lenderBefore + loanAmt, ctrl.seatChipStacks[1])
        assertEquals("Borrower must keep exactly the starting-bet reserve", reserve, ctrl.seatChipStacks[0])

        // 4. Quick summary badge for live Hands chip (#47)
        val deck = com.cardgames.core.deck.DeckSystems.get(com.cardgames.core.deck.DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val flush5 = listOf(14, 13, 10, 7, 2).map { r -> deck.first { it.suit == "HEARTS" && it.rank == r } }
        val badge = com.cardgames.core.engine.ScoringHandInspector.quickSummaryBadge(flush5, emptyList(), holdem, holdem.defaultRuleset)
        assertEquals("Flush", badge)

        // 5. Expanded recentLog (> 8 events) & multi-family shownHands in replay (#50, #51)
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val heartsCtrl = TableMatchController("log-test", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, makeSeats(4, 1, 0L), Random(808))
        var guard = 0
        while (!heartsCtrl.isDealComplete() && guard++ < 200) {
            driveOneTurn(heartsCtrl)
        }
        assertTrue("recentLog should retain more than 8 moves for full action log", heartsCtrl.snapshot().recentLog.size > 8)
        assertNotNull(heartsCtrl.snapshot().lastDealSummary)
    }
}
