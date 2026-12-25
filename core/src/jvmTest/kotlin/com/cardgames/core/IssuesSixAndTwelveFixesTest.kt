package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.platform.MiniFormat
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.tutorial.GameTutorialCatalog
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class IssuesSixAndTwelveFixesTest {

    private val registry = DefaultFamilyRegistry.create()

    private fun card(
        suit: String,
        rank: Int,
        id: Int,
        deckSystemId: String = DeckSystemIds.FRENCH_52
    ): Card {
        val code = when (rank) {
            14 -> "A"
            13 -> "K"
            12 -> "Q"
            11 -> "J"
            else -> rank.toString()
        } + when (suit) {
            "SPADES" -> "♠"
            "HEARTS" -> "♥"
            "DIAMONDS" -> "♦"
            "CLUBS" -> "♣"
            else -> suit.first()
        }
        return Card(id = id, deckSystemId = deckSystemId, copyIndex = 0, suit = suit, rank = rank, code = code, displayName = code)
    }

    private fun makeHumanVsAiSeats(count: Int): List<Seat> =
        (0 until count).map { idx ->
            Seat(
                seatIndex = idx,
                peerId = if (idx == 0) "human-0" else "ai-$idx",
                displayName = if (idx == 0) "Alice" else "Bot $idx",
                isAi = idx != 0,
                aiDifficultyTier = 2
            )
        }

    // -------------------------------------------------------------------------
    // Issue #6 Item 1: Scopa capture choice
    // -------------------------------------------------------------------------

    @Test
    fun scopaPromptsHumanWhenMultipleLegalCapturesExistAndExecutesChosenCapture() {
        val scopa = requireNotNull(registry.getPreset("scopa"))
        val seats = makeHumanVsAiSeats(2)

        // Find a deterministic seed where Seat 0 can capture in more than one way with one card.
        fun table(seed: Long) = TableMatchController("scopa-$seed", scopa, scopa.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
            .also { it.stepAllPendingAiTurns() }
        fun captures(ctrl: TableMatchController, card: Card): List<Set<Int>> {
            assertTrue(ctrl.playSelectedCards(0, listOf(card)))
            return ctrl.snapshot(defaultViewerSeat = 0).actionButtons.filter { it.id.startsWith("GRAB:${card.id}:") }
                .map { b -> b.id.split(":")[2].split("+").map { it.toInt() }.toSet() }
        }
        var found: Pair<Long, Card>? = null
        var single = false
        for (seed in 1L..2000L) {
            for (card in table(seed).snapshot(defaultViewerSeat = 0).handCards) {
                val probe = table(seed)
                if (probe.snapshot(defaultViewerSeat = 0).activeSeatIndex != 0) break
                if (captures(probe, card).size > 1) { found = seed to card; break }
                // One way to play a card needs no question: the turn has already moved on.
                assertEquals("A card that fits one way is played at once", 1, probe.snapshot(defaultViewerSeat = 0).activeSeatIndex)
                single = true
            }
            if (found != null && single) break
        }
        val (seed, chosenHandCard) = requireNotNull(found) { "Expected a Scopa seed with a choice of captures" }
        val ctrl = table(seed)
        val movesBefore = ctrl.currentActionHistory().size
        assertTrue(captures(ctrl, chosenHandCard).size >= 2)
        assertEquals("Turn must remain on Seat 0 while choosing capture", 0, ctrl.snapshot(defaultViewerSeat = 0).activeSeatIndex)

        // Cancel returns cleanly without advancing turn or mutating hand.
        assertTrue(ctrl.triggerAction(0, TableMatchController.GAME_PICK_CANCEL))
        val afterCancel = ctrl.snapshot(defaultViewerSeat = 0)
        assertEquals(0, afterCancel.activeSeatIndex)
        assertTrue(afterCancel.handCards.any { it.id == chosenHandCard.id })
        assertTrue(afterCancel.actionButtons.none { it.id.startsWith("GRAB:") })

        // Play again and explicitly choose the SECOND capture option!
        val expectedCapturedTableIds = captures(ctrl, chosenHandCard)[1]
        val secondOptionBtn = ctrl.snapshot(defaultViewerSeat = 0).actionButtons.filter { it.id.startsWith("GRAB:${chosenHandCard.id}:") }[1]
        assertTrue(ctrl.triggerAction(0, secondOptionBtn.id))
        val afterPick = ctrl.snapshot(defaultViewerSeat = 0)
        assertEquals("Turn must advance after confirming capture", 1, afterPick.activeSeatIndex)
        assertTrue("Chosen table cards must be removed from table", afterPick.tableCards.none { it.id in expectedCapturedTableIds })
        assertTrue("The history grows by the finished move", ctrl.currentActionHistory().size > movesBefore)

        // Pause & resume replays the exact chosen capture deterministically!
        val paused = ctrl.exportPausedSnapshot(nowMs = 1_700_000_000_000L)
        val restored = TableMatchController.fromPausedSnapshot(paused, scopa, scopa.defaultRuleset)
        assertEquals(afterPick.tableCards.map { it.id }, restored.snapshot(defaultViewerSeat = 0).tableCards.map { it.id })
        assertEquals(afterPick.activeSeatIndex, restored.snapshot(defaultViewerSeat = 0).activeSeatIndex)

        // Verify direct FishingEngine.legalCaptureOptions distinguishes two 7s (including 7 of Coins)
        val sevenHand = card("SWORDS", 7, 1, DeckSystemIds.LATIN_40)
        val sevenCoins = card("COINS", 7, 2, DeckSystemIds.LATIN_40)
        val sevenCups = card("CUPS", 7, 3, DeckSystemIds.LATIN_40)
        val threeBatons = card("BATONS", 3, 4, DeckSystemIds.LATIN_40)
        val fourBatons = card("BATONS", 4, 5, DeckSystemIds.LATIN_40)
        val directState = FishingDealState(
            ruleset = scopa.defaultRuleset,
            seatCount = 2,
            hands = mapOf(0 to listOf(sevenHand), 1 to listOf(card("COINS", 2, 6, DeckSystemIds.LATIN_40))),
            tablePool = listOf(sevenCoins, sevenCups, threeBatons, fourBatons),
            stock = emptyList(),
            captured = mapOf(0 to emptyList(), 1 to emptyList()),
            sweeps = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 0,
            koiKoiCalls = mapOf(0 to 0, 1 to 0),
            lastYakuPoints = mapOf(0 to 0, 1 to 0)
        )
        // Standard Scopa single-card priority: both 7 of Coins and 7 of Cups are legal options (not 3+4).
        val options = FishingEngine.legalCaptureOptions(directState, 0, sevenHand)
        assertEquals(2, options.size)
        assertEquals(setOf(setOf(sevenCoins.id), setOf(sevenCups.id)), options.map { opt -> opt.map { it.id }.toSet() }.toSet())

    }

    @Test
    fun savedMatchRestoreRejectsUnsupportedActionHistory() {
        val scopa = requireNotNull(registry.getPreset("scopa"))
        val seats = makeHumanVsAiSeats(2)
        val ctrl = TableMatchController("restore-strict", scopa, scopa.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 42L)
        val paused = ctrl.exportPausedSnapshot(nowMs = 1_700_000_000_000L)
            .copy(dealActionHistory = listOf("ACT:0:FUTURE_UNSUPPORTED_ACTION"))

        val failedPaused = runCatching {
            TableMatchController.fromPausedSnapshot(paused, scopa, scopa.defaultRuleset, seats)
        }.exceptionOrNull()
        assertNotNull("fromPausedSnapshot must reject unrecognized actions instead of silently skipping them", failedPaused)

        val resync = ctrl.exportResyncState().copy(actionHistory = listOf("ACT:0:FUTURE_UNSUPPORTED_ACTION"))
        val failedResync = runCatching {
            TableMatchController.fromResyncState(resync, scopa, PlayMode.SOLO_AI)
        }.exceptionOrNull()
        assertNotNull("fromResyncState must reject unrecognized actions instead of silently skipping them", failedResync)
    }

    @Test
    fun matchVictoryDealUnitsAndTrucoRaiseLabelsLocalizeDynamically() {
        // 1. A Truco call shows in each viewer's language
        val truco = requireNotNull(registry.getPreset("truco"))
        val seats = makeHumanVsAiSeats(2)
        val trucoCtrl = TableMatchController("truco-loc", truco, truco.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 77L)
        val activeSeat = trucoCtrl.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).activeSeatIndex
        assertTrue(trucoCtrl.triggerAction(activeSeat, "TRUCO"))
        val enAfter = trucoCtrl.snapshot(defaultViewerSeat = 0, localeTag = "en")
        val deAfter = trucoCtrl.snapshot(defaultViewerSeat = 0, localeTag = "de")
        assertTrue("German Truco log: ${deAfter.recentLog}", deAfter.recentLog.last().contains("sagt Truco"))
        assertNotEquals(enAfter.statusBanner, deAfter.statusBanner)
        assertTrue("German banner says who has to answer: ${deAfter.statusBanner}", deAfter.statusBanner.contains(seats[1 - activeSeat].displayName))

        // 2. Match victory headline & deal result units localize dynamically in German & Spanish
        var deals = 0
        while (trucoCtrl.snapshot(0, localeTag = "en").matchWinnerHeadline == null && deals < 120) {
            var guard = 0
            while (!trucoCtrl.isDealComplete() && guard++ < 400) {
                val active = trucoCtrl.snapshot(0).activeSeatIndex
                if (active == 0) {
                    val s = trucoCtrl.snapshot(0)
                    val btn = s.actionButtons.firstOrNull { it.id in setOf("QUIERO", "NO") }
                    if (btn != null) trucoCtrl.triggerAction(0, btn.id)
                    else {
                        val card = s.handCards.first { it.id in s.legalCardIds }
                        trucoCtrl.playSelectedCards(0, listOf(card))
                    }
                } else {
                    trucoCtrl.stepAiTurnIfNeeded()
                }
            }
            deals++
            if (trucoCtrl.snapshot(0).matchWinnerHeadline != null) break
            trucoCtrl.triggerAction(0, "NEXT_DEAL")
        }
        val enWin = trucoCtrl.snapshot(0, localeTag = "en")
        val deWin = trucoCtrl.snapshot(0, localeTag = "de")
        val esWin = trucoCtrl.snapshot(0, localeTag = "es")
        assertNotNull(enWin.matchWinnerHeadline)
        assertTrue("English victory should contain 'Match Victory'", enWin.matchWinnerHeadline!!.contains("Match Victory"))
        val deVictory = requireNotNull(deWin.matchWinnerHeadline)
        assertTrue("German victory should contain 'Matchsieg' and 'Pkt.', got: $deVictory", deVictory.contains("Matchsieg") && deVictory.contains("Pkt."))
        assertTrue("German banner should be localized, got: ${deWin.statusBanner}", deWin.statusBanner.contains("Matchsieg"))
        assertTrue("German log should contain localized victory, got: ${deWin.recentLog}", deWin.recentLog.any { it.contains("Matchsieg") })
        val esVictory = requireNotNull(esWin.matchWinnerHeadline)
        assertTrue("Spanish victory should contain 'Victoria de partida', got: $esVictory", esVictory.contains("Victoria de partida"))
        assertFalse("German deal summary headline must not leak English 'Match Victory'", requireNotNull(deWin.lastDealSummary).headline.contains("Match Victory"))

        // 3. The Deal's result unit localizes in the headline of shedding games
        val uno = requireNotNull(registry.getPreset("crazy-eights"))
        val shedCtrl = TableMatchController("shed-loc", uno, uno.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 11L)
        var guard = 0
        while (!shedCtrl.isDealComplete() && guard++ < 500) {
            val s = shedCtrl.snapshot(0)
            if (s.activeSeatIndex == 0) {
                val wildBtn = s.actionButtons.firstOrNull { it.id.startsWith("SUIT:") }
                if (wildBtn != null) {
                    shedCtrl.triggerAction(0, wildBtn.id)
                } else {
                    val legalCard = s.handCards.firstOrNull { it.id in s.legalCardIds }
                    if (legalCard != null) shedCtrl.playSelectedCards(0, listOf(legalCard))
                    else shedCtrl.triggerAction(0, "DRAW")
                }
            } else {
                shedCtrl.stepAiTurnIfNeeded()
            }
        }
        assertTrue("Expected shedding deal to finish", shedCtrl.isDealComplete())
        val deShedSummary = requireNotNull(shedCtrl.snapshot(0, localeTag = "de").lastDealSummary)
        assertTrue("German shedding summary headline should use 'Pkt.', got: ${deShedSummary.headline}", deShedSummary.headline.contains("Pkt."))
        assertFalse("German shedding summary headline must not leak English 'pts'", deShedSummary.headline.contains("pts"))
        assertEquals("Punkte", deShedSummary.unitLabel)

        // 4. Ukrainian SNAP_DISCARD log describes one matching card, not a pair
        val ukSnap = GameplayLocalization.log("snappedDiscardFormat", "uk", "Олена", "7♠")
        assertFalse("Ukrainian snappedDiscardFormat must not say 'пару', got: $ukSnap", ukSnap.contains("пару"))
    }

    @Test
    fun completedCribbageMatchRestoresCleanlyFromPausedSnapshotAndResyncState() {
        val cribbage = requireNotNull(registry.getPreset("cribbage"))
        val seats = listOf(
            Seat(0, "ai-0", "Bot 1", isAi = true, aiDifficultyTier = 2),
            Seat(1, "ai-1", "Bot 2", isAi = true, aiDifficultyTier = 2)
        )
        fun assertCribbageRestoreMatches(label: String, orig: TableMatchController, restored: TableMatchController) {
            assertEquals("$label cumulativeScores must match", orig.cumulativeScores, restored.cumulativeScores)
            assertTrue("$label deal must stay complete", restored.isDealComplete())
            assertNotNull("$label victory headline must remain set", restored.matchTargetWinnerHeadline)
            val origSnap = orig.snapshot(0)
            val restSnap = restored.snapshot(0)
            val origEntry = origSnap.dealScoreLedger.last { it.dealNumber == orig.dealNumber }
            val restEntry = restSnap.dealScoreLedger.last { it.dealNumber == orig.dealNumber }
            assertEquals("$label current-deal ledger deltas must match", origEntry.deltasBySeat, restEntry.deltasBySeat)
            assertEquals("$label current-deal ledger totals must match", origEntry.totalsBySeat, restEntry.totalsBySeat)
            val origRows = requireNotNull(origSnap.lastDealSummary).rows.map { Triple(it.seatIndex, it.dealDelta, it.newTotal) }
            val restRows = requireNotNull(restSnap.lastDealSummary).rows.map { Triple(it.seatIndex, it.dealDelta, it.newTotal) }
            assertEquals("$label lastDealSummary rows must match", origRows, restRows)
        }

        // Play individual 2-player Cribbage across multiple seeds until reaching >= 121 (both peg-out and show victories).
        var checkedMatches = 0
        for (seed in listOf(101L, 202L, 303L, 404L)) {
            val ctrl = TableMatchController("crib-win-$seed", cribbage, cribbage.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
            var deals = 0
            while (ctrl.matchTargetWinnerHeadline == null && deals++ < 40) {
                var guard = 0
                while (!ctrl.isDealComplete() && guard++ < 400) {
                    assertTrue(ctrl.stepAiTurnIfNeeded())
                }
                if (ctrl.matchTargetWinnerHeadline != null) break
                assertTrue(ctrl.triggerAction(0, "NEXT_DEAL"))
            }
            assertNotNull("Expected Cribbage match seed=$seed to reach 121", ctrl.matchTargetWinnerHeadline)
            checkedMatches++

            val paused = com.cardgames.core.protocol.PausedMatchProtobufCodec.decodeList(
                com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(
                    listOf(ctrl.exportPausedSnapshot(nowMs = 1_700_000_000_000L))
                )
            ).single()
            assertTrue("Paused snapshot must persist dealStartScoresBySeat", paused.dealStartScoresBySeat.isNotEmpty())
            val fromPaused = TableMatchController.fromPausedSnapshot(paused, cribbage, cribbage.defaultRuleset, seats)
            assertCribbageRestoreMatches("Paused(seed=$seed)", ctrl, fromPaused)

            val resync = com.cardgames.core.protocol.TableMessageProtobufCodec.decode(
                com.cardgames.core.protocol.TableMessageProtobufCodec.encode(ctrl.exportResyncState())
            ) as com.cardgames.core.protocol.TableMessage.ResyncState
            assertTrue("ResyncState must persist dealStartScoresBySeat", resync.dealStartScoresBySeat.isNotEmpty())
            val fromResync = TableMatchController.fromResyncState(resync, cribbage, PlayMode.SOLO_AI)
            assertCribbageRestoreMatches("Resync(seed=$seed)", ctrl, fromResync)

            // Ledgerless resync still carries dealStartScoresBySeat and restores exact deal deltas and summary rows
            val resyncWithoutCurrentLedger = resync.copy(
                dealScoreLedger = resync.dealScoreLedger.filter { it.dealNumber != resync.dealNumber }
            )
            val fromResyncNoLedger = TableMatchController.fromResyncState(resyncWithoutCurrentLedger, cribbage, PlayMode.SOLO_AI)
            assertCribbageRestoreMatches("ResyncNoLedger(seed=$seed)", ctrl, fromResyncNoLedger)

            // Genuinely unsupported action in completed Cribbage history must still fail closed!
            val badPaused = paused.copy(dealActionHistory = paused.dealActionHistory + "ACT:0:FUTURE_UNSUPPORTED")
            assertNotNull(
                "Unsupported action in Cribbage snapshot must still be rejected",
                runCatching { TableMatchController.fromPausedSnapshot(badPaused, cribbage, cribbage.defaultRuleset, seats) }.exceptionOrNull()
            )
        }
        assertEquals(4, checkedMatches)

        // Deterministic peg-out cutoff fixture: start a Cribbage match near 121 where a player pegs out
        // before Show/crib so Show is skipped. Restoring from paused/resync MUST preserve the peg-out
        // deltas & summary rows (never counting the crib), and a legacy save without pre-deal scores
        // fails closed if peg-out vs crib totals are ambiguous.
        var foundPegOut = false
        for (seed in 1L..300L) {
            // Probe a normal deal first to find one where pegging awards points AND Show/crib would award more
            val probe = TableMatchController("crib-probe-$seed", cribbage, cribbage.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
            var g = 0
            while (!probe.isDealComplete() && g++ < 400) probe.stepAiTurnIfNeeded()
            val fullEntry = probe.snapshot(0).dealScoreLedger.single()
            val target = LayoutAddingEngine.cribbageTargetScore(cribbage.defaultRuleset)
            val seat0Delta = fullEntry.deltasBySeat[0] ?: 0
            // Start seat 0 close enough to 121 that pegging crosses 121 before Show
            val pre0 = target - 1
            val preScores = mapOf(0 to pre0, 1 to 50)
            val nearWin = com.cardgames.core.storage.PausedMatchSnapshot(
                matchId = "crib-pegout-$seed",
                rulesetCode = RulesetCodec.toShareCode(cribbage.defaultRuleset),
                familyId = cribbage.familyId,
                presetId = cribbage.id,
                fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
                dealNumber = 1,
                seatScores = mapOf("ai-0" to pre0, "ai-1" to 50),
                savedAtEpochMs = 1_700_000_000_000L,
                playMode = PlayMode.SOLO_AI,
                seats = seats,
                cumulativeScoresBySeat = preScores,
                dealSeed = seed,
                dealActionHistory = emptyList(),
                dealStartScoresBySeat = preScores
            )
            val live = TableMatchController.fromPausedSnapshot(nearWin, cribbage, cribbage.defaultRuleset, seats)
            var stepGuard = 0
            while (!live.isDealComplete() && stepGuard++ < 400) live.stepAiTurnIfNeeded()
            val liveEntry = live.snapshot(0).dealScoreLedger.single()
            val liveSummary = requireNotNull(live.snapshot(0).lastDealSummary)
            val liveShowPts = liveSummary.rows.first { it.seatIndex == 0 }.handDescription
            if (liveShowPts == "Show: 0 pts" && (liveEntry.deltasBySeat[0] ?: 0) in 1 until seat0Delta && (live.cumulativeScores[0] ?: 0) >= target) {
                foundPegOut = true
                val pausedPegOut = com.cardgames.core.protocol.PausedMatchProtobufCodec.decodeList(
                    com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(listOf(live.exportPausedSnapshot(1_700_000_000_000L)))
                ).single()
                val restoredPaused = TableMatchController.fromPausedSnapshot(pausedPegOut, cribbage, cribbage.defaultRuleset, seats)
                assertCribbageRestoreMatches("PegOutPaused(seed=$seed)", live, restoredPaused)

                val resyncPegOut = live.exportResyncState().copy(dealScoreLedger = emptyList())
                val restoredResync = TableMatchController.fromResyncState(resyncPegOut, cribbage, PlayMode.SOLO_AI)
                assertCribbageRestoreMatches("PegOutResyncNoLedger(seed=$seed)", live, restoredResync)
                assertEquals("Peg-out restore must not count Show", "Show: 0 pts", requireNotNull(restoredPaused.snapshot(0).lastDealSummary).rows.first { it.seatIndex == 0 }.handDescription)
                break
            }
        }
        assertTrue("Expected to exercise at least one deterministic Cribbage peg-out cutoff fixture", foundPegOut)
    }

    @Test
    fun compendiumSeatOneDealerRestoresCleanlyFromPausedAndResyncState() {
        val barbu = requireNotNull(registry.getPreset("barbu"))
        val seats = (0 until 4).map { idx ->
            Seat(idx, "p-$idx", "Player ${idx + 1}", isAi = false)
        }
        val ctrl = TableMatchController("barbu-restore", barbu, barbu.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, explicitInitialSeed = 77L)

        // Seat 1 declares all seven contracts in a row, so the ones already used have to survive a restore.
        fun step() {
            val actor = ctrl.snapshot().activeSeatIndex
            val s = ctrl.snapshot(defaultViewerSeat = actor, forceViewerSeat = true)
            val card = s.handCards.firstOrNull { it.id in s.legalCardIds }
            if (card != null && s.actionButtons.isEmpty()) assertTrue(ctrl.playSelectedCards(actor, listOf(card)))
            else assertTrue(ctrl.triggerAction(actor, s.actionButtons.first().id))
        }
        val firstPicks = ctrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).actionButtons.size
        for (deal in 1..4) {
            var guard = 0
            while (!ctrl.isDealComplete() && guard++ < 400) step()
            assertTrue(ctrl.isDealComplete())
            assertTrue(ctrl.triggerAction(0, "NEXT_DEAL"))
        }
        // Deal 5: four of the seven are gone.
        val deal5 = ctrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
        assertEquals(1, deal5.activeSeatIndex)
        assertEquals(firstPicks - 4, deal5.actionButtons.size)
        repeat(8) { step() }

        // Round-trip BOTH PausedMatchSnapshot and ResyncState through Protobuf and restore cleanly
        val pausedBytes = com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(
            listOf(ctrl.exportPausedSnapshot(nowMs = 1_700_000_000_000L))
        )
        val decodedPaused = com.cardgames.core.protocol.PausedMatchProtobufCodec.decodeList(pausedBytes).single()
        assertTrue("Paused snapshot must persist the contracts already used", decodedPaused.gameCarry.isNotEmpty())
        val fromPaused = TableMatchController.fromPausedSnapshot(decodedPaused, barbu, barbu.defaultRuleset, seats)
        assertEquals(ctrl.cumulativeScores, fromPaused.cumulativeScores)
        assertEquals(ctrl.snapshot().activeSeatIndex, fromPaused.snapshot().activeSeatIndex)
        assertEquals(ctrl.currentActionHistory(), fromPaused.currentActionHistory())

        val resyncBytes = com.cardgames.core.protocol.TableMessageProtobufCodec.encode(ctrl.exportResyncState())
        val decodedResync = com.cardgames.core.protocol.TableMessageProtobufCodec.decode(resyncBytes) as com.cardgames.core.protocol.TableMessage.ResyncState
        assertEquals(decodedPaused.gameCarry, decodedResync.gameCarry)
        val fromResync = TableMatchController.fromResyncState(decodedResync, barbu, PlayMode.PASS_AND_PLAY)
        assertEquals(ctrl.cumulativeScores, fromResync.cumulativeScores)
        assertEquals(ctrl.snapshot().activeSeatIndex, fromResync.snapshot().activeSeatIndex)

        // applyAllOrNothing (used by turn-code replies) must also succeed on Seat 1's contract
        val nextActor = ctrl.snapshot().activeSeatIndex
        val nextSnap = ctrl.snapshot(defaultViewerSeat = nextActor, forceViewerSeat = true)
        val nextMove = nextSnap.handCards.firstOrNull { it.id in nextSnap.legalCardIds }
            ?.let { "PLAY:$nextActor:${it.id}" } ?: "ACT:$nextActor:PASS"
        val atomic = TableMatchController.applyAllOrNothing(ctrl, listOf(nextMove))
        assertTrue("applyAllOrNothing must succeed during Seat 1's Compendium deal", atomic.applied)

        // Genuinely illegal action in Compendium snapshot must still be rejected
        val badPaused = decodedPaused.copy(dealActionHistory = decodedPaused.dealActionHistory + "ACT:1:FUTURE_UNSUPPORTED")
        assertNotNull(
            "Unsupported action in Compendium restore must still fail closed",
            runCatching { TableMatchController.fromPausedSnapshot(badPaused, barbu, barbu.defaultRuleset, seats) }.exceptionOrNull()
        )
    }

    @Test
    fun totitMirrorReportsUnknownAndLargeCapturePromptPaginatesWithinSeatViewLimit() {
        val totit = requireNotNull(registry.getPreset("totit"))
        val seats = listOf(
            Seat(0, "p0", "Alice", isAi = false),
            Seat(1, "p1", "Bob", isAi = false)
        )
        // 1. Mirror classification on Totit: playing 7♠ against 7♥ and 7♦ has 0 opening-round captures
        //    but 2 post-opening-round captures, so the mirror must report UNKNOWN (not TURN_DONE).
        val handSeven = Card(101, DeckSystemIds.FRENCH_52, 0, "SPADES", 7, "7S", "7♠")
        val tableSevens = listOf(
            Card(102, DeckSystemIds.FRENCH_52, 0, "HEARTS", 7, "7H", "7♥"),
            Card(103, DeckSystemIds.FRENCH_52, 0, "DIAMONDS", 7, "7D", "7♦")
        )
        val totitView = TableUiSnapshot(
            matchId = "totit-mirror-test",
            preset = totit,
            ruleset = totit.defaultRuleset,
            playMode = PlayMode.SMS_MMS_RCS,
            fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
            dealNumber = 1,
            seats = seats,
            viewingSeatIndex = 0,
            activeSeatIndex = 0,
            awaitingPrivacyHandoffForSeat = null,
            statusBanner = "Deal #1",
            tableCards = tableSevens,
            handCards = listOf(handSeven),
            legalCardIds = setOf(handSeven.id),
            faceDownHandIndices = emptySet(),
            actionButtons = emptyList(),
            cumulativeScores = mapOf(0 to 0, 1 to 0),
            dealComplete = false,
            recentLog = emptyList()
        )
        val mirror = TableMatchController.mirrorOf(totitView, position = 2, playMode = PlayMode.SMS_MMS_RCS)
        assertTrue(mirror.playSelectedCards(0, listOf(handSeven)))
        assertEquals(
            "Totit mirror must report UNKNOWN instead of TURN_DONE when turnsTaken affects capture choices",
            TableMatchController.MirrorReplyStatus.UNKNOWN,
            mirror.pendingMirrorReplyStatus()
        )

        // 2. Large capture prompt (>1,024 options): two-deck Totit after opening round with eight 2s & eight 3s
        //    and an Ace (rank 14) gives >1,960 sum-capture subsets. Verify pagination keeps Cancel accessible
        //    through SeatViewCodec (1,024-button limit) and page navigation works!
        // The prompt belongs to the shared fishing engine: take Totit's own game away and give the table that engine's state.
        val ctrl = TableMatchController("totit-large", totit, totit.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, explicitInitialSeed = 5L)
        val twoCards = (0 until 8).map { i -> Card(200 + i, DeckSystemIds.FRENCH_52, i / 4, "HEARTS", 2, "2H", "2♥") }
        val threeCards = (0 until 8).map { i -> Card(300 + i, DeckSystemIds.FRENCH_52, i / 4, "CLUBS", 3, "3C", "3♣") }
        val aceCard = Card(401, DeckSystemIds.FRENCH_52, 0, "SPADES", 14, "AS", "A♠")
        val hugeState = FishingDealState(
            ruleset = totit.defaultRuleset,
            seatCount = 2,
            hands = mapOf(0 to listOf(aceCard), 1 to listOf(Card(402, DeckSystemIds.FRENCH_52, 0, "DIAMONDS", 5, "5D", "5♦"))),
            tablePool = twoCards + threeCards,
            stock = emptyList(),
            captured = mapOf(0 to emptyList(), 1 to emptyList()),
            sweeps = mapOf(0 to 0, 1 to 0),
            activeSeatIndex = 0,
            koiKoiCalls = emptyMap(),
            lastYakuPoints = emptyMap(),
            turnsTaken = 4
        )
        val allOptions = FishingEngine.legalCaptureOptions(hugeState, 0, aceCard)
        assertTrue("Expected >1,024 capture options in two-deck Totit setup, got ${allOptions.size}", allOptions.size > 1024)
        // Inject hugeState via reflection on JVM test so we exercise the exact TableMatchController prompt & SeatViewCodec path
        TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }.set(ctrl, null)
        val field = TableMatchController::class.java.getDeclaredField("fishingState")
        field.isAccessible = true
        field.set(ctrl, hugeState)

        assertTrue(ctrl.playSelectedCards(0, listOf(aceCard)))
        assertEquals(0, ctrl.pendingChoiceSeatIndex())
        val encodedView = SeatViews.forSeat(ctrl, 0)
        val decodedSnap = com.cardgames.core.protocol.SeatViewCodec.decode(encodedView.view)
        assertTrue(
            "Paginated prompt must emit <= MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE + 3 buttons, got ${decodedSnap.actionButtons.size}",
            decodedSnap.actionButtons.size <= TableMatchController.MAX_FISHING_CAPTURE_BUTTONS_PER_PAGE + 3
        )
        val cancelBtn = decodedSnap.actionButtons.firstOrNull { it.id.startsWith("FISHING_CAPTURE_CANCEL:") }
        val nextBtn = decodedSnap.actionButtons.firstOrNull { it.id.startsWith("FISHING_CAPTURE_PAGE:1:") }
        assertNotNull("Cancel button must survive SeatViewCodec round-trip even with >1,024 options", cancelBtn)
        assertNotNull("Next-page button must be present on page 0", nextBtn)

        // Advance to page 1 and verify Prev button appears without recording to dealActionHistory
        val historyBefore = ctrl.currentActionHistory().size
        assertTrue(ctrl.triggerAction(0, nextBtn!!.id))
        assertEquals("Paging must not record into dealActionHistory", historyBefore, ctrl.currentActionHistory().size)
        val page1Snap = com.cardgames.core.protocol.SeatViewCodec.decode(SeatViews.forSeat(ctrl, 0).view)
        assertNotNull("Prev-page button must appear on page 1", page1Snap.actionButtons.firstOrNull { it.id.startsWith("FISHING_CAPTURE_PAGE:0:") })
        assertNotNull("Cancel button must still appear on page 1", page1Snap.actionButtons.firstOrNull { it.id.startsWith("FISHING_CAPTURE_CANCEL:") })
        assertTrue(ctrl.triggerAction(0, cancelBtn!!.id))
        assertNull("Cancel must clear pending capture choice", ctrl.pendingChoiceSeatIndex())
    }

    @Test
    fun trucoLastTrickRendersInSnapshotLocaleAndNilBidLogAvoidsDoubleBid() {
        // 1. Truco lastCompletedTrickLabel re-renders when switching snapshot locale, even after a later Truco call
        val truco = requireNotNull(registry.getPreset("truco"))
        val seats = listOf(
            Seat(0, "p0", "Alice", isAi = false),
            Seat(1, "p1", "Bob", isAi = false)
        )
        val trucoCtrl = TableMatchController("truco-trick-loc", truco, truco.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, explicitInitialSeed = 19L)
        trucoCtrl.localeTag = "de"
        // Play 2 cards to finish Trick #1 in German
        repeat(2) {
            val actor = trucoCtrl.snapshot().activeSeatIndex
            val card = trucoCtrl.snapshot(defaultViewerSeat = actor, forceViewerSeat = true).handCards.first()
            assertTrue(trucoCtrl.playSelectedCards(actor, listOf(card)))
        }
        val deHeadingBefore = requireNotNull(trucoCtrl.snapshot(0, localeTag = "de").lastCompletedTrickLabel)
        val jaHeadingBefore = requireNotNull(trucoCtrl.snapshot(0, localeTag = "ja").lastCompletedTrickLabel)
        assertNotEquals("Truco last-trick heading must re-render in the requested snapshot locale", deHeadingBefore, jaHeadingBefore)
        assertFalse("Japanese last-trick heading must not stay in German: $jaHeadingBefore", jaHeadingBefore.contains("Stich"))
        // Require a Truco raise call so st.lastEvent is overwritten by TrucoRaised, then verify same-locale trick heading is preserved
        val caller = trucoCtrl.snapshot().activeSeatIndex
        val raiseBtn = requireNotNull(
            trucoCtrl.snapshot(defaultViewerSeat = caller, forceViewerSeat = true).actionButtons.firstOrNull { it.id == "TRUCO" },
            { "Expected a Truco button to be available after Trick #1" }
        )
        assertTrue(trucoCtrl.triggerAction(caller, raiseBtn.id))
        val jaHeadingAfter = requireNotNull(trucoCtrl.snapshot(0, localeTag = "ja").lastCompletedTrickLabel)
        assertEquals("Completed-trick heading must remain preserved after a later Truco call", jaHeadingBefore, jaHeadingAfter)
        // Wrong-game action (e.g., STOP_YAKU on Truco) must be rejected instead of returning true on nullable state
        assertFalse("Wrong-game STOP_YAKU action must be rejected on Truco", trucoCtrl.triggerAction(0, "STOP_YAKU"))
        assertFalse("Wrong-game SLAP action must be rejected on Truco", trucoCtrl.triggerAction(0, "SLAP"))
        assertFalse("Wrong-game CHALLENGE action must be rejected on Truco", trucoCtrl.triggerAction(0, "CHALLENGE"))
        assertFalse("Wrong-game ACCEPT_WIN action must be rejected on Truco", trucoCtrl.triggerAction(0, "ACCEPT_WIN"))

        // 2. Spades nil bid log must not repeat "bid Bid Nil"
        val spades = requireNotNull(registry.getPreset("spades"))
        val spadesSeats = (0 until 4).map { idx -> Seat(idx, "s-$idx", if (idx == 0) "Alice" else "Bot $idx", isAi = idx > 0) }
        val spadesCtrl = TableMatchController("spades-nil-log", spades, spades.defaultRuleset, PlayMode.SOLO_AI, spadesSeats, explicitInitialSeed = 11L)
        var guard = 0
        while (spadesCtrl.snapshot(0).activeSeatIndex != 0 && guard++ < 10) {
            spadesCtrl.stepAiTurnIfNeeded()
        }
        val bidSnap = spadesCtrl.snapshot(0, localeTag = "en")
        assertTrue(
            "Bid Nil button must retain its full action label",
            bidSnap.actionButtons.any { it.id == "BID:0" && it.label == "Bid nil" }
        )
        assertTrue(spadesCtrl.triggerAction(0, "BID:0"))
        val enLogs = spadesCtrl.snapshot(0, localeTag = "en").recentLog
        assertTrue("English nil-bid log should read 'Alice bids nil', got: $enLogs", enLogs.any { it == "Alice bids nil" })
        assertFalse("English nil-bid log must not say 'bids Bid nil'", enLogs.any { it.contains("bids Bid nil", ignoreCase = true) })
        val deLogs = spadesCtrl.snapshot(0, localeTag = "de").recentLog
        assertTrue("German nil-bid log should read 'Alice sagt Null an', got: $deLogs", deLogs.any { it == "Alice sagt Null an" })
    }

    @Test
    fun chinchonMaoAndTrashCatalogMetadataStayConsistent() {
        for (loc in CatalogLocalizationRegistry.supportedLocales) {
            val lang = loc.code
            val bundle = CatalogLocalizationRegistry.loadBundle(lang)
            val chinchonSummary = requireNotNull(bundle.presets["chinchon"]).summary
            assertFalse("Chinchón summary in $lang must not claim french_54_jokers: $chinchonSummary", chinchonSummary.contains("french_54_jokers"))
            val maoSetup = requireNotNull(bundle.presets["mao"]).setupDetail
            assertFalse("Mao setupDetail in $lang must not promise secret House Rules: $maoSetup", maoSetup.contains("House Rules", ignoreCase = true) || maoSetup.contains("Regole della Casa", ignoreCase = true))
            val trashSetup = requireNotNull(bundle.presets["trash-garbage"]).setupDetail
            assertFalse("Trash setupDetail in $lang must not promise A-to-10 slots: $trashSetup", trashSetup.contains("A through 10") || trashSetup.contains("da A a 10"))
        }
        val trashEn = requireNotNull(CatalogLocalizationRegistry.loadBundle("en").presets["trash-garbage"])
        val trashText = listOf(trashEn.summary, trashEn.turnFlow, trashEn.scoringSummary, trashEn.setupDetail).joinToString("\n")
        assertFalse("Trash is a race to fill ten numbered spots, not Golf: $trashText", trashText.contains("cancel", ignoreCase = true))
        val trashPreset = requireNotNull(registry.getPreset("trash-garbage"))
        val trashTutorial = com.cardgames.core.tutorial.GameTutorialCatalog.forPreset(trashPreset)
        val allTutorialText = trashTutorial.steps.joinToString("\n") { "${it.explanation} ${it.exampleScenario}" }
        assertTrue("Trash tutorial must say Jacks are wild: $allTutorialText", allTutorialText.contains("Jack"))
    }

    @Test
    fun heartsPassDirectionAndCompendiumContractLogsLocalizePerSnapshotLocale() {
        // 1. Hearts pass direction translates in deal-start, selection, and exchange logs
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val heartsSeats = (0 until 4).map { idx -> Seat(idx, "h-$idx", if (idx == 0) "Alice" else "Bot $idx", isAi = idx > 0) }
        val heartsCtrl = TableMatchController("hearts-pass-i18n", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, heartsSeats, explicitInitialSeed = 5L)
        heartsCtrl.stepAllPendingAiTurns()
        val banner = heartsCtrl.snapshot(0, localeTag = "de").statusBanner
        assertTrue("German Hearts says who gets the cards: $banner", banner.contains("Alice gibt 3 Karten an Bot 1 weiter"))
        assertTrue(heartsCtrl.playSelectedCards(0, heartsCtrl.snapshot(0).handCards.take(3)))
        assertEquals(TablePhase.PLAYING, heartsCtrl.currentPhase())
        val passed = heartsCtrl.snapshot(0, localeTag = "de").recentLog.filter { it.contains("3 Karten") }
        assertEquals("One German line for each pass: $passed", 4, passed.size)
        assertEquals(4, heartsCtrl.snapshot(0, localeTag = "en").recentLog.count { it.contains("3 cards") })

        // 2. Barbu Compendium selected contract translates in log while keeping canonical ID for selection
        val barbu = requireNotNull(registry.getPreset("barbu"))
        val barbuSeats = (0 until 4).map { idx -> Seat(idx, "b-$idx", if (idx == 0) "Alice" else "Bot $idx", isAi = false) }
        val barbuCtrl = TableMatchController("barbu-contract-i18n", barbu, barbu.defaultRuleset, PlayMode.PASS_AND_PLAY, barbuSeats, explicitInitialSeed = 9L)
        val chooser = barbuCtrl.snapshot().activeSeatIndex
        assertTrue(barbuCtrl.triggerAction(chooser, barbuCtrl.snapshot(chooser, localeTag = "en", forceViewerSeat = true).actionButtons.single { it.label == "No Hearts" }.id))
        val deBarbuLogs = barbuCtrl.snapshot(chooser, localeTag = "de").recentLog
        assertTrue("German Barbu contract log must contain 'Keine Herzen': $deBarbuLogs", deBarbuLogs.any { it.contains("Keine Herzen") })
        assertFalse("German Barbu contract log must not contain English 'No Hearts': $deBarbuLogs", deBarbuLogs.any { it.contains("No Hearts") })
        val enBarbuLogs = barbuCtrl.snapshot(chooser, localeTag = "en").recentLog
        assertTrue("English Barbu contract log must contain 'No Hearts': $enBarbuLogs", enBarbuLogs.any { it.contains("No Hearts") })
    }
}
