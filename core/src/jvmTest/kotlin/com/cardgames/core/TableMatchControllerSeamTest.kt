package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class TableMatchControllerSeamTest {

    @Test
    fun playableControllerRunsAllTenFamiliesEndToEndWithAi() {
        val registry = DefaultFamilyRegistry.create()
        val samplePresetIds = listOf(
            "spades",            // 1. Trick-Taking
            "texas-holdem",      // 2. Poker & Vying
            "color-shift",       // 3. Shedding & Climbing (Matching)
            "big-two",           // 3b. Shedding & Climbing (Climbing)
            "gin-rummy",         // 4. Rummy & Melding
            "hanafuda-koi-koi",  // 5. Fishing & Capturing (Hanafuda 48)
            "egyptian-ratscrew", // 6. Real-Time & Reflex
            "cheat",             // 7. Bluffing, Deduction & Social
            "golf-grid",         // 8. Memory, Grid & Exchange
            "ninety-nine",       // 9. Layout, Connecting & Adding
            "barbu"              // 10. Compendium / Multi-Contract
        )

        for (presetId in samplePresetIds) {
            val preset = requireNotNull(registry.getPreset(presetId)) { "Missing preset $presetId" }
            val seatCount = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
            val allAiSeats = (0 until seatCount).map { idx ->
                Seat(idx, "ai-$idx", "AI $idx", isAi = true, aiDifficultyTier = 6, aiRunnerPeerId = "local")
            }
            val controller = TableMatchController(
                matchId = "test-$presetId",
                preset = preset,
                ruleset = preset.defaultRuleset,
                playMode = PlayMode.SOLO_AI,
                seats = allAiSeats,
                rng = Random(presetId.hashCode())
            )
            // Drive up to 1500 AI turns to prove zero crashes, legal state transitions, valid snapshots and a finished deal
            var steps = 0
            while (!controller.isDealComplete() && steps++ < 1500) {
                assertTrue("AI failed to step for $presetId", controller.stepAiTurnIfNeeded())
                val snap = controller.snapshot()
                assertEquals(seatCount, snap.seats.size)
                assertTrue(snap.statusBanner.isNotBlank())
            }
            assertTrue("Expected at least 1 step executed for $presetId", steps >= 1)
            assertTrue(
                "$presetId deal did not finish within 1500 AI steps (phase=${controller.currentPhase()}, active=${controller.snapshot().activeSeatIndex})",
                controller.isDealComplete()
            )
            val paused = controller.exportPausedSnapshot()
            assertEquals(presetId, paused.presetId)
            val replay = controller.exportReplayRecord()
            assertEquals(presetId, replay.presetId)
        }
    }

    @Test
    fun passAndPlayTriggersPrivacyHandoffBetweenHumanSeats() {
        val registry = DefaultFamilyRegistry.create()
        val preset = registry.getPreset("briscola")!!
        val seats = listOf(
            Seat(0, "human-0", "Alice", isAi = false),
            Seat(1, "human-1", "Bob", isAi = false)
        )
        val controller = TableMatchController(
            matchId = "pnp-briscola",
            preset = preset,
            ruleset = preset.defaultRuleset,
            playMode = PlayMode.PASS_AND_PLAY,
            seats = seats,
            rng = Random(7)
        )
        val initialSnap = controller.snapshot()
        val opener = initialSnap.activeSeatIndex
        val other = 1 - opener
        assertEquals(opener, initialSnap.viewingSeatIndex)
        assertEquals("Alice, in the first Seat, started the table: Bob confirms before his hand shows", 1, opener)
        assertEquals(opener, initialSnap.awaitingPrivacyHandoffForSeat)
        assertTrue(initialSnap.handCards.isEmpty())
        controller.confirmPassAndPlayHandoff()
        val openingSnap = controller.snapshot()
        assertNull(openingSnap.awaitingPrivacyHandoffForSeat)

        // Opening Seat plays a legal card -> other human Seat is up -> privacy handoff triggers!
        val card0 = openingSnap.handCards.first { it.id in openingSnap.legalCardIds }
        assertTrue(controller.playSelectedCards(opener, listOf(card0)))
        val handoffSnap = controller.snapshot()
        assertEquals(other, handoffSnap.awaitingPrivacyHandoffForSeat)
        assertTrue("Incoming player's hand must be redacted before privacy handoff confirmation", handoffSnap.handCards.isEmpty())
        assertTrue("Legal card IDs must be redacted before privacy handoff confirmation", handoffSnap.legalCardIds.isEmpty())

        // Other Seat confirms handoff -> sees their own Hand
        controller.confirmPassAndPlayHandoff()
        val nextSnap = controller.snapshot()
        assertNull(nextSnap.awaitingPrivacyHandoffForSeat)
        assertEquals(other, nextSnap.viewingSeatIndex)
    }

    @Test
    fun aRematchHidesTheOpenersHandFromWhoeverStillHoldsTheDevice() {
        val preset = DefaultFamilyRegistry.create().getPreset("whisky-poker")!!
        val seats = listOf(Seat(0, "human-0", "Alice", isAi = false), Seat(1, "human-1", "Bob", isAi = false))
        val table = TableMatchController(
            "pnp-rematch", preset, preset.defaultRuleset.withHouseRule("targetScore", "1"), PlayMode.PASS_AND_PLAY, seats, Random(3)
        )
        var lastToPlay = -1
        var steps = 0
        while (!table.snapshot().isMatchOver && steps++ < 400) {
            if (table.isDealComplete()) assertTrue(table.triggerAction(0, "NEXT_DEAL"))
            table.confirmPassAndPlayHandoff()
            lastToPlay = table.snapshot().activeSeatIndex
            assertTrue(table.autoPlayForTimeout(lastToPlay))
        }
        assertTrue("Setup must finish the match", table.snapshot().isMatchOver)
        assertEquals("Setup must leave the device with Bob", 1, lastToPlay)
        assertTrue(table.triggerAction(1, "NEXT_DEAL"))
        val rematch = table.snapshot()
        assertEquals("Setup must have Alice open the rematch", 0, rematch.activeSeatIndex)
        assertEquals(0, rematch.awaitingPrivacyHandoffForSeat)
        assertTrue(rematch.handCards.isEmpty())
    }

    @Test
    fun interactiveBiddingScrewTheDealerTrumpCallingAndCompendiumContractsWorkEndToEnd() {
        val registry = DefaultFamilyRegistry.create()

        // 1. Oh Hell bidding enforces Screw-the-Dealer on the Dealer seat
        val ohHell = registry.getPreset("oh-hell")!!
        val humanSeats4 = (0..3).map { Seat(it, "h-$it", "P${it + 1}", isAi = false) }
        val ohCtrl = TableMatchController("oh-bid", ohHell, ohHell.defaultRuleset, PlayMode.PASS_AND_PLAY, humanSeats4, Random(11))
        ohCtrl.confirmPassAndPlayHandoff()
        val bidSnap = ohCtrl.snapshot(1)
        assertEquals(com.cardgames.core.engine.TablePhase.BIDDING, bidSnap.phase)
        assertTrue(bidSnap.actionButtons.any { it.id.startsWith("BID:") })
        // Seats 1, 2, 3 bid 1 each (sum=3); Seat 0 (Dealer) cannot bid totalTricks - 3!
        assertTrue(ohCtrl.triggerAction(1, "BID:1"))
        assertTrue(ohCtrl.triggerAction(2, "BID:1"))
        assertTrue(ohCtrl.triggerAction(3, "BID:1"))
        ohCtrl.confirmPassAndPlayHandoff()
        val totalTricks = ohCtrl.snapshot(0).handCards.size
        val forbiddenDealerBid = totalTricks - 3
        if (forbiddenDealerBid in 0..totalTricks) {
            assertFalse("Screw-the-Dealer must reject forbidden bid $forbiddenDealerBid", ohCtrl.triggerAction(0, "BID:$forbiddenDealerBid"))
        }
        val legalDealerBid = if (forbiddenDealerBid == 0) 1 else 0
        assertTrue(ohCtrl.triggerAction(0, "BID:$legalDealerBid"))
        assertEquals(com.cardgames.core.engine.TablePhase.PLAYING, ohCtrl.snapshot(1).phase)

        // 2. Tarneeb requires bidding AND Trump Suit calling by highest bidder
        val tarneeb = registry.getPreset("tarneeb")!!
        val tCtrl = TableMatchController("tarneeb-bid", tarneeb, tarneeb.defaultRuleset, PlayMode.PASS_AND_PLAY, humanSeats4, Random(12))
        assertFalse("Tarneeb bids start at seven", tCtrl.triggerAction(1, "BID:5"))
        assertTrue(tCtrl.triggerAction(1, "BID:7"))
        assertFalse("Every bid must be higher", tCtrl.triggerAction(2, "BID:7"))
        for (seat in listOf(2, 3, 0)) assertTrue(tCtrl.triggerAction(seat, "PASS"))
        tCtrl.confirmPassAndPlayHandoff()
        val trumpSnap = tCtrl.snapshot(1)
        assertEquals(com.cardgames.core.engine.TablePhase.BIDDING, trumpSnap.phase)
        assertTrue(trumpSnap.actionButtons.any { it.id == "TRUMP:HEARTS" })
        assertTrue(tCtrl.triggerAction(1, "TRUMP:HEARTS"))
        assertEquals(com.cardgames.core.engine.TablePhase.PLAYING, tCtrl.snapshot(1).phase)
        assertEquals("HEARTS", tCtrl.snapshot(1).activeTrumpSuit)

        // 3. In Barbu the declarer picks one of the seven contracts, then the others may double
        val barbu = registry.getPreset("barbu")!!
        val bCtrl = TableMatchController("barbu-sel", barbu, barbu.defaultRuleset, PlayMode.PASS_AND_PLAY, humanSeats4, Random(13))
        bCtrl.confirmPassAndPlayHandoff()
        val selSnap = bCtrl.snapshot(1)
        assertEquals(com.cardgames.core.engine.TablePhase.BIDDING, selSnap.phase)
        assertEquals(7, selSnap.actionButtons.count { it.id.startsWith("PICK:") })
        assertTrue(bCtrl.triggerAction(1, selSnap.actionButtons.single { it.label == "Dominoes" }.id))
        val domSnap = bCtrl.snapshot(1)
        assertTrue(domSnap.statusBanner, domSnap.statusBanner.contains("Dominoes"))
    }

    @Test
    fun dedicatedSubEnginesRunCompleteDealsForSevensCribbageThirtyOneCuckooSpeedAndWar() {
        val registry = DefaultFamilyRegistry.create()
        val subEnginePresetIds = listOf(
            "sevens", "cinquillo-spanish",
            "cribbage", "cribbage-three-hand",
            "thirty-one", "fifty-one-commerce",
            "cuckoo", "screw-your-neighbor",
            "speed", "war-battle", "rang-milanti", "money-floos"
        )
        for (id in subEnginePresetIds) {
            val preset = registry.getPreset(id)!!
            val n = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
            val aiSeats = (0 until n).map { Seat(it, "ai-$it", "Bot $it", isAi = true, aiDifficultyTier = 7, aiRunnerPeerId = "local") }
            val ctrl = TableMatchController("sub-$id", preset, preset.defaultRuleset, PlayMode.SOLO_AI, aiSeats, Random(id.hashCode()))
            var steps = 0
            while (!ctrl.isDealComplete() && steps++ < 4000) {
                assertTrue("AI step failed on sub-engine $id at step $steps", ctrl.stepAiTurnIfNeeded())
            }
            assertTrue("Sub-engine $id should complete within 4000 AI steps", ctrl.isDealComplete())
            val replay = ctrl.exportReplayRecord()
            assertNotNull("Replay should carry audit deck commitment hash for $id", replay.auditDeckCommitmentHash)
        }
    }

    @Test
    fun fullStatePauseAndResumeRestoresExactDealNumberScoresHandsAndPlayability() {
        val registry = DefaultFamilyRegistry.create()
        val preset = registry.getPreset("cribbage")!!
        val seats = listOf(
            Seat(0, "peer-alice", "Alice", isAi = false),
            Seat(1, "peer-bot", "Bot", isAi = true, aiDifficultyTier = 6, aiRunnerPeerId = "peer-alice")
        )
        val original = TableMatchController("resume-crib", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, Random(99))
        // Advance a few turns (crib discards + start pegging)
        original.stepAllPendingAiTurns()
        val firstSnap = original.snapshot(0)
        val pick = firstSnap.handCards.first { it.id in firstSnap.legalCardIds }
        assertTrue(original.playSelectedCards(0, listOf(pick)))
        original.stepAllPendingAiTurns()

        val snapBeforePause = original.snapshot(0)
        val paused = original.exportPausedSnapshot(nowMs = 123456789L)
        assertEquals(2, paused.seats.size)
        assertTrue(paused.dealActionHistory.isNotEmpty())
        assertTrue(paused.dealSeed != 0L)

        // Restore into a brand-new controller and assert 100% identical state!
        val restored = TableMatchController.fromPausedSnapshot(paused, preset, preset.defaultRuleset)
        val snapAfterResume = restored.snapshot(0)
        assertEquals(snapBeforePause.dealNumber, snapAfterResume.dealNumber)
        assertEquals(snapBeforePause.activeSeatIndex, snapAfterResume.activeSeatIndex)
        assertEquals(snapBeforePause.handCards.map { it.code }, snapAfterResume.handCards.map { it.code })
        assertEquals(snapBeforePause.tableCards.map { it.code }, snapAfterResume.tableCards.map { it.code })
        assertEquals(snapBeforePause.cumulativeScores, snapAfterResume.cumulativeScores)
        assertEquals(snapBeforePause.statusBanner, snapAfterResume.statusBanner)

        // The restored table must accept the same next move and land in the same state
        val mover = snapBeforePause.activeSeatIndex
        val moverSnap = original.snapshot(mover)
        val nextCard = moverSnap.handCards.firstOrNull { it.id in moverSnap.legalCardIds }
        if (nextCard != null) {
            assertTrue(original.playSelectedCards(mover, listOf(nextCard)))
            assertTrue("Restored controller must accept the same next move", restored.playSelectedCards(mover, listOf(nextCard)))
        } else {
            val action = moverSnap.actionButtons.first().id
            assertTrue(original.triggerAction(mover, action))
            assertTrue("Restored controller must accept the same next action", restored.triggerAction(mover, action))
        }
        for (s in 0..1) {
            val o = original.snapshot(s)
            val r = restored.snapshot(s)
            assertEquals(o.activeSeatIndex, r.activeSeatIndex)
            assertEquals(o.handCards.map { it.code }, r.handCards.map { it.code })
            assertEquals(o.tableCards.map { it.code }, r.tableCards.map { it.code })
            assertEquals(o.cumulativeScores, r.cumulativeScores)
            assertEquals(o.statusBanner, r.statusBanner)
        }
    }

    @Test
    fun phaseAwareCardPlayAndRejectionReasonsPreventSilentNoOps() {
        val registry = DefaultFamilyRegistry.create()
        // 1. 5-Card Draw Poker betting phase must disable direct card play and return clear reason (Issue #21)
        val drawPoker = registry.getPreset("five-card-draw")!!
        val seats = listOf(
            Seat(0, "h-0", "You", isAi = false, playChips = 1000L),
            Seat(1, "ai-1", "Practice Bot 1", isAi = true, aiDifficultyTier = 4, playChips = 1000L),
            Seat(2, "ai-2", "Practice Bot 2", isAi = true, aiDifficultyTier = 4, playChips = 1000L),
            Seat(3, "ai-3", "Practice Bot 3", isAi = true, aiDifficultyTier = 4, playChips = 1000L)
        )
        val pokerCtrl = TableMatchController("poker-21", drawPoker, drawPoker.defaultRuleset, PlayMode.SOLO_AI, seats, Random(42))
        pokerCtrl.stepAllPendingAiTurns()
        val pSnap = pokerCtrl.snapshot(0)
        assertFalse("Direct card play must be disabled during Poker betting round", pSnap.canPlayCardsNow)
        assertNotNull(pSnap.cardPlayDisabledHint)
        val rejection = pokerCtrl.playSelectedCardsWithResult(0, pSnap.handCards.take(2))
        assertFalse(rejection.accepted)
        assertTrue(
            "Expected betting round rejection reason, got: ${rejection.reason}",
            rejection.reason?.contains("Betting", ignoreCase = true) == true
        )

        // 2. Spades bidding phase must disable card play with bidding explanation
        val spades = registry.getPreset("spades")!!
        val sCtrl = TableMatchController("spades-21", spades, spades.defaultRuleset, PlayMode.SOLO_AI, seats, Random(43))
        sCtrl.stepAllPendingAiTurns()
        val sSnap = sCtrl.snapshot(0)
        assertFalse(sSnap.canPlayCardsNow)
        val bidReject = sCtrl.playSelectedCardsWithResult(0, sSnap.handCards.take(1))
        assertFalse(bidReject.accepted)
        assertTrue(bidReject.reason?.contains("Bidding", ignoreCase = true) == true)
    }

    @Test
    fun dealCompletionProducesHumanReadableSummaryAndRoundWinPopupWithZeroRawMaps() {
        val registry = DefaultFamilyRegistry.create()
        val drawPoker = registry.getPreset("five-card-draw")!!
        val aiSeats = (0..3).map {
            Seat(it, "ai-$it", "Practice Bot ${it + 1}", isAi = true, aiDifficultyTier = 5, playChips = 1000L)
        }
        val ctrl = TableMatchController("poker-22", drawPoker, drawPoker.defaultRuleset, PlayMode.SOLO_AI, aiSeats, Random(77))
        var steps = 0
        while (!ctrl.isDealComplete() && steps++ < 100) {
            ctrl.stepAiTurnIfNeeded()
        }
        assertTrue(ctrl.isDealComplete())
        val snap = ctrl.snapshot(0)
        val summary = snap.lastDealSummary
        assertNotNull("Expected structured DealSummary on deal completion", summary)
        assertEquals("Play-Chips", summary!!.unitLabel)
        assertEquals(4, summary.rows.size)
        assertTrue(summary.rows.any { it.isWinner })
        // Never surface raw Map.toString() like "{0=0, 1=0}" or developer "[COMPLETE]" prefix (Issue #22)
        for (entry in snap.recentLog) {
            assertFalse("Raw map leaked in log: $entry", entry.contains("{0="))
            assertFalse("Raw [COMPLETE] tag leaked in log: $entry", entry.contains("[COMPLETE]"))
        }
        assertFalse(snap.statusBanner.contains("{0="))
        assertFalse(snap.statusBanner.contains("[COMPLETE]"))
        // Persistent visual DealSummary replaces the fleeting post-round popup (Issue #43)
        assertTrue(summary.headline.contains("Deal #1"))
    }
}

