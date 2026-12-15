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

        // Find a deterministic seed where Seat 0 holds a card with >1 legal capture options on Turn 1.
        var foundSeed: Long? = null
        var multiCard: Card? = null
        var singleCaptureCard: Card? = null
        for (seed in 1L..2000L) {
            val ctrl = TableMatchController("scopa-probe-$seed", scopa, scopa.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
            val snap = ctrl.snapshot(defaultViewerSeat = 0)
            if (snap.activeSeatIndex != 0) continue
            val tempState = FishingDealState(
                ruleset = scopa.defaultRuleset,
                seatCount = 2,
                hands = mapOf(0 to snap.handCards, 1 to emptyList()),
                tablePool = snap.tableCards,
                stock = emptyList(),
                captured = mapOf(0 to emptyList(), 1 to emptyList()),
                sweeps = mapOf(0 to 0, 1 to 0),
                activeSeatIndex = 0,
                koiKoiCalls = mapOf(0 to 0, 1 to 0),
                lastYakuPoints = mapOf(0 to 0, 1 to 0)
            )
            val multi = snap.handCards.firstOrNull { FishingEngine.legalCaptureOptions(tempState, 0, it).size > 1 }
            if (multi != null) {
                foundSeed = seed
                multiCard = multi
                break
            }
        }
        assertNotNull("Expected a Scopa seed with a multi-capture choice on Turn 1", foundSeed)
        val seed = foundSeed!!
        val chosenHandCard = multiCard!!

        val ctrl = TableMatchController("scopa-choice", scopa, scopa.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
        // Playing the ambiguous card enters pending capture choice instead of auto-capturing.
        assertTrue(ctrl.playSelectedCards(0, listOf(chosenHandCard)))
        val pendingSnap = ctrl.snapshot(defaultViewerSeat = 0)
        assertEquals("Turn must remain on Seat 0 while choosing capture", 0, pendingSnap.activeSeatIndex)
        assertTrue("Pending capture must not record history until confirmed", ctrl.currentActionHistory().isEmpty())
        val captureButtons = pendingSnap.actionButtons.filter { it.id.startsWith("FISHING_CAPTURE:${chosenHandCard.id}:") }
        assertTrue("Expected >= 2 capture option buttons, got ${pendingSnap.actionButtons}", captureButtons.size >= 2)
        val cancelBtn = pendingSnap.actionButtons.firstOrNull { it.id.startsWith("FISHING_CAPTURE_CANCEL:") }
        assertNotNull("Expected token-bound FISHING_CAPTURE_CANCEL button", cancelBtn)

        // Cancel returns cleanly without advancing turn or mutating hand.
        assertTrue(ctrl.triggerAction(0, cancelBtn!!.id))
        val afterCancel = ctrl.snapshot(defaultViewerSeat = 0)
        assertEquals(0, afterCancel.activeSeatIndex)
        assertTrue(afterCancel.handCards.any { it.id == chosenHandCard.id })
        assertTrue(afterCancel.actionButtons.none { it.id.startsWith("FISHING_CAPTURE:") })

        // Play again and explicitly choose the SECOND capture option!
        assertTrue(ctrl.playSelectedCards(0, listOf(chosenHandCard)))
        val secondOptionBtn = ctrl.snapshot(defaultViewerSeat = 0).actionButtons
            .filter { it.id.startsWith("FISHING_CAPTURE:${chosenHandCard.id}:") }[1]
        val expectedCapturedTableIds = secondOptionBtn.id.split(":")[2].split(",").map { it.toInt() }.toSet()

        assertTrue(ctrl.triggerAction(0, secondOptionBtn.id))
        val afterPick = ctrl.snapshot(defaultViewerSeat = 0)
        assertEquals("Turn must advance after confirming capture", 1, afterPick.activeSeatIndex)
        assertTrue("Chosen table cards must be removed from table", afterPick.tableCards.none { it.id in expectedCapturedTableIds })
        assertTrue("Action history must record canonical token-free FISHING_CAPTURE action", ctrl.currentActionHistory().any { it.contains("FISHING_CAPTURE:") && it.split(":").size == 5 })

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

        // Single-option capture executes automatically without prompting
        for (seedSingle in 1L..500L) {
            val c2 = TableMatchController("scopa-single-$seedSingle", scopa, scopa.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seedSingle)
            val s2 = c2.snapshot(defaultViewerSeat = 0)
            val t2 = FishingDealState(
                ruleset = scopa.defaultRuleset, seatCount = 2,
                hands = mapOf(0 to s2.handCards, 1 to emptyList()), tablePool = s2.tableCards,
                stock = emptyList(), captured = mapOf(0 to emptyList(), 1 to emptyList()),
                sweeps = mapOf(0 to 0, 1 to 0), activeSeatIndex = 0,
                koiKoiCalls = mapOf(0 to 0, 1 to 0), lastYakuPoints = mapOf(0 to 0, 1 to 0)
            )
            singleCaptureCard = s2.handCards.firstOrNull { FishingEngine.legalCaptureOptions(t2, 0, it).size == 1 }
            if (singleCaptureCard != null) {
                assertTrue(c2.playSelectedCards(0, listOf(singleCaptureCard)))
                assertEquals("Single legal capture must execute automatically", 1, c2.snapshot(defaultViewerSeat = 0).activeSeatIndex)
                break
            }
        }
        assertNotNull("Expected a Scopa seed with a single-capture card", singleCaptureCard)
    }

    // -------------------------------------------------------------------------
    // Issue #6 Item 2: 99 value choice for 10 (±10) and Ace (+11/+1)
    // -------------------------------------------------------------------------

    @Test
    fun ninetyNinePromptsHumanForTenAndAceValueChoiceWhileAiAutoPlays() {
        val nn = requireNotNull(registry.getPreset("ninety-nine"))
        val seats = makeHumanVsAiSeats(3)

        fun findSeedWithRank(targetRank: Int): Long {
            for (seed in 1L..2000L) {
                val ctrl = TableMatchController("nn-$targetRank-$seed", nn, nn.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
                val snap = ctrl.snapshot(defaultViewerSeat = 0)
                if (snap.activeSeatIndex == 0 && snap.handCards.any { it.rank == targetRank }) return seed
            }
            error("No 99 seed found giving Seat 0 rank $targetRank")
        }

        // Test 10 (+10 / -10)
        val tenSeed = findSeedWithRank(10)
        val ctrlHigh = TableMatchController("nn-10-high", nn, nn.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = tenSeed)
        val tenCard = ctrlHigh.snapshot(defaultViewerSeat = 0).handCards.first { it.rank == 10 }
        assertTrue(LayoutAddingEngine.hasNinetyNineValueChoice(tenCard))

        assertTrue(ctrlHigh.playSelectedCards(0, listOf(tenCard)))
        val pending10 = ctrlHigh.snapshot(defaultViewerSeat = 0)
        assertEquals(0, pending10.activeSeatIndex)
        assertTrue(pending10.actionButtons.any { it.id.startsWith("NN_VALUE:${tenCard.id}:HIGH:") })
        assertTrue(pending10.actionButtons.any { it.id.startsWith("NN_VALUE:${tenCard.id}:LOW:") })
        val nnCancelBtn = pending10.actionButtons.firstOrNull { it.id.startsWith("NN_VALUE_CANCEL:") }
        assertNotNull("Expected token-bound NN_VALUE_CANCEL button", nnCancelBtn)
        assertTrue("Pending 99 choice must not record history until confirmed", ctrlHigh.currentActionHistory().isEmpty())

        // Cancel restores cleanly
        assertTrue(ctrlHigh.triggerAction(0, nnCancelBtn!!.id))
        assertEquals(0, ctrlHigh.snapshot(defaultViewerSeat = 0).activeSeatIndex)
        assertTrue(ctrlHigh.snapshot(defaultViewerSeat = 0).actionButtons.none { it.id.startsWith("NN_VALUE:") })

        // Confirm HIGH (+10 -> total 10)
        assertTrue(ctrlHigh.playSelectedCards(0, listOf(tenCard)))
        val highBtn = ctrlHigh.snapshot(defaultViewerSeat = 0).actionButtons.first { it.id.startsWith("NN_VALUE:${tenCard.id}:HIGH:") }
        assertTrue(ctrlHigh.triggerAction(0, highBtn.id))
        assertEquals(1, ctrlHigh.snapshot(defaultViewerSeat = 0).activeSeatIndex)
        assertTrue("Expected total=10 in log for +10", ctrlHigh.snapshot(defaultViewerSeat = 0).recentLog.last().contains("10"))

        // Confirm LOW (-10 clamped at floor 0 -> total 0) on identical seed
        val ctrlLow = TableMatchController("nn-10-low", nn, nn.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = tenSeed)
        assertTrue(ctrlLow.playSelectedCards(0, listOf(tenCard)))
        val lowBtn = ctrlLow.snapshot(defaultViewerSeat = 0).actionButtons.first { it.id.startsWith("NN_VALUE:${tenCard.id}:LOW:") }
        assertTrue(ctrlLow.triggerAction(0, lowBtn.id))
        assertEquals(1, ctrlLow.snapshot(defaultViewerSeat = 0).activeSeatIndex)
        assertTrue("Expected total=0 in log for -10 from 0", ctrlLow.snapshot(defaultViewerSeat = 0).recentLog.last().contains("total=0"))

        // Verify mid-game running total math directly for both 10 (±10) and Ace (+11/+1)
        assertEquals(60, LayoutAddingEngine.nextNinetyNineTotal(50, card("SPADES", 10, 100), nn.defaultRuleset, chooseHighOption = true))
        assertEquals(40, LayoutAddingEngine.nextNinetyNineTotal(50, card("SPADES", 10, 100), nn.defaultRuleset, chooseHighOption = false))
        assertEquals(61, LayoutAddingEngine.nextNinetyNineTotal(50, card("SPADES", 14, 101), nn.defaultRuleset, chooseHighOption = true))
        assertEquals(51, LayoutAddingEngine.nextNinetyNineTotal(50, card("SPADES", 14, 101), nn.defaultRuleset, chooseHighOption = false))

        // Test Ace (+11 / +1)
        val aceSeed = findSeedWithRank(14)
        val ctrlAce = TableMatchController("nn-ace", nn, nn.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = aceSeed)
        val aceCard = ctrlAce.snapshot(defaultViewerSeat = 0).handCards.first { it.rank == 14 }
        assertTrue(LayoutAddingEngine.hasNinetyNineValueChoice(aceCard))
        assertTrue(ctrlAce.playSelectedCards(0, listOf(aceCard)))
        val pendingAce = ctrlAce.snapshot(defaultViewerSeat = 0)
        assertTrue(pendingAce.actionButtons.any { it.id.startsWith("NN_VALUE:${aceCard.id}:HIGH:") })
        val aceLowBtn = pendingAce.actionButtons.first { it.id.startsWith("NN_VALUE:${aceCard.id}:LOW:") }
        assertTrue(ctrlAce.triggerAction(0, aceLowBtn.id))
        assertTrue("Expected total=1 in log for Ace LOW", ctrlAce.snapshot(defaultViewerSeat = 0).recentLog.last().contains("=1)"))

        // AI-only 99 plays to completion without ever stalling on a pending choice
        val allAi = (0 until 3).map { Seat(it, "ai-$it", "Bot $it", isAi = true, aiDifficultyTier = 2) }
        val aiCtrl = TableMatchController("nn-ai", nn, nn.defaultRuleset, PlayMode.SOLO_AI, allAi, explicitInitialSeed = tenSeed)
        var guard = 0
        while (!aiCtrl.isDealComplete() && guard++ < 400) {
            assertTrue("AI 99 turn stalled at $guard", aiCtrl.stepAiTurnIfNeeded())
        }
        assertTrue("AI 99 deal must finish cleanly", aiCtrl.isDealComplete())
    }

    // -------------------------------------------------------------------------
    // Issue #6 Item 3: Poker evaluators return exact selectedCards for Inspector
    // -------------------------------------------------------------------------

    @Test
    fun pokerEvaluatorsAndScoringInspectorHighlightExactWinningCardsIncludingOmahaTwoHoleRule() {
        val omaha = requireNotNull(registry.getPreset("omaha"))
        val board = listOf(
            card("HEARTS", 14, 1), // A♥
            card("HEARTS", 13, 2), // K♥
            card("HEARTS", 9, 3),  // 9♥
            card("HEARTS", 6, 4),  // 6♥
            card("CLUBS", 2, 5)    // 2♣
        )
        val hole = listOf(
            card("HEARTS", 12, 6),   // Q♥
            card("HEARTS", 3, 7),    // 3♥
            card("CLUBS", 11, 8),    // J♣
            card("DIAMONDS", 8, 9)   // 8♦
        )
        val eval = PokerVyingEngine.evaluateHand(hole, board, omaha.defaultRuleset)
        assertEquals(HandCategory.FLUSH, eval.category)
        val expectedOmahaIds = setOf(1, 2, 3, 6, 7) // A♥ K♥ Q♥ 9♥ 3♥ (exact 2 hole cards: Q♥ & 3♥, NOT 6♥!)
        assertEquals("Omaha evaluator must return exact 2 hole + 3 board winning cards", expectedOmahaIds, eval.selectedCards.map { it.id }.toSet())
        assertEquals(5, eval.selectedCards.size)

        val inspection = ScoringHandInspector.inspect(
            heading = "Omaha Hand",
            cards = hole,
            extraContextCards = board,
            preset = omaha,
            ruleset = omaha.defaultRuleset
        )
        val bestEntry = inspection.entries.first { it.highlighted }
        assertEquals(
            "ScoringHandInspector must highlight exact Omaha winning cards (with 3♥, without 6♥)",
            expectedOmahaIds,
            bestEntry.cards.map { it.id }.toSet()
        )
        assertFalse("Board 6♥ must NOT be highlighted in Omaha 2-hole flush", bestEntry.cards.any { it.id == 4 })

        // Standard Hold'em with 6 hearts across hole+board must highlight ONLY the best 5 hearts
        val holdem = requireNotNull(registry.getPreset("texas-holdem"))
        val holdemHole = listOf(card("HEARTS", 12, 10), card("HEARTS", 3, 11))
        val holdemInspection = ScoringHandInspector.inspect(
            heading = "Hold'em Hand",
            cards = holdemHole,
            extraContextCards = board,
            preset = holdem,
            ruleset = holdem.defaultRuleset
        )
        val holdemBest = holdemInspection.entries.first { it.highlighted }
        assertEquals("Hold'em flush must highlight exact 5 highest hearts", setOf(1, 2, 3, 4, 10), holdemBest.cards.map { it.id }.toSet())

        // Omaha Hi-Lo 8-or-Better low qualifier must populate exact 5 low cards (2 hole + 3 board)
        val omahaHiLo = requireNotNull(registry.getPreset("omaha-hi-lo"))
        val lowBoard = listOf(
            card("SPADES", 14, 21),  // A♠
            card("HEARTS", 2, 22),   // 2♥
            card("DIAMONDS", 5, 23), // 5♦
            card("CLUBS", 13, 24),   // K♣
            card("SPADES", 12, 25)   // Q♠
        )
        val lowHole = listOf(
            card("CLUBS", 3, 26),    // 3♣
            card("DIAMONDS", 4, 27), // 4♦
            card("HEARTS", 13, 28),  // K♥
            card("SPADES", 11, 29)   // J♠
        )
        val hiLoInspection = ScoringHandInspector.inspect(
            heading = "Omaha Hi-Lo",
            cards = lowHole,
            extraContextCards = lowBoard,
            preset = omahaHiLo,
            ruleset = omahaHiLo.defaultRuleset
        )
        val lowEntry = hiLoInspection.entries.firstOrNull { it.title.contains("8-or-Better", ignoreCase = true) }
        assertNotNull("Expected 8-or-Better Low Qualifier entry", lowEntry)
        assertEquals("Low qualifier must highlight exact 5 low cards (A-2-3-4-5)", setOf(21, 22, 23, 26, 27), lowEntry!!.cards.map { it.id }.toSet())
    }

    // -------------------------------------------------------------------------
    // Issue #6 Item 4: Translate game log lines across engines
    // -------------------------------------------------------------------------

    @Test
    fun gameLogsAndBannersLocalizeAcrossEnginesWithZeroEnglishLeaks() {
        val presetsToCheck = listOf("go-fish", "truco", "war-battle", "spades", "texas-holdem", "scopa", "ninety-nine")
        val targetLocales = listOf("de", "es", "ja", "ar")
        val bannedEnglishSnippets = listOf(
            "says Go Fish!",
            " won trick #",
            " played ",
            " checks",
            " folds",
            " calls "
        )

        for (presetId in presetsToCheck) {
            val preset = requireNotNull(registry.getPreset(presetId))
            val seatCount = preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers
            val seats = (0 until seatCount).map { idx ->
                Seat(idx, "ai-$idx", "P${idx + 1}", isAi = true, aiDifficultyTier = 2)
            }
            val ctrl = TableMatchController("loc-log-$presetId", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 42L)
            repeat(12) {
                if (!ctrl.isDealComplete()) ctrl.stepAiTurnIfNeeded()
            }
            val enSnap = ctrl.snapshot(defaultViewerSeat = 0, localeTag = "en")
            assertTrue("Expected log entries for $presetId", enSnap.recentLog.size >= 2)

            for (lang in targetLocales) {
                val locSnap = ctrl.snapshot(defaultViewerSeat = 0, localeTag = lang)
                assertEquals("Log count mismatch for $presetId in $lang", enSnap.recentLog.size, locSnap.recentLog.size)
                assertNotEquals("Recent logs stayed in English for $presetId in $lang", enSnap.recentLog, locSnap.recentLog)
                assertNotEquals("Status banner stayed in English for $presetId in $lang", enSnap.statusBanner, locSnap.statusBanner)
                for (line in locSnap.recentLog) {
                    for (snippet in bannedEnglishSnippets) {
                        assertFalse(
                            "English log snippet '$snippet' leaked in $presetId ($lang): '$line'",
                            line.contains(snippet)
                        )
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Issue #6 Item 5: Dam (Cameroon) reconciles 10-card deal with 12-card quartets
    // -------------------------------------------------------------------------

    @Test
    fun damCameroonRulesAndTutorialReconcileTenCardDealWithTwelveCardThreeQuartetGoal() {
        val dam = requireNotNull(registry.getPreset("dam-cameroon"))
        val walkthrough = GameTutorialCatalog.forPreset(dam, "en")
        val setup = walkthrough.steps.first().explanation
        assertTrue("Dam setup must explain 10-card deal, got: $setup", setup.contains("10"))
        assertTrue("Dam setup must explain growing hand to 12 cards for three 4-of-a-kind quartets, got: $setup", setup.contains("12"))
        assertTrue("Dam quickRules.turnFlow must explain growing to 12 cards, got: ${dam.quickRules.turnFlow}", dam.quickRules.turnFlow.contains("12"))
        assertTrue("Dam history must explain growing to 12 cards, got: ${dam.historyAndLore.history}", dam.historyAndLore.history.contains("12"))
    }

    // -------------------------------------------------------------------------
    // Issue #6 Item 6: Translate tutorial setup text across all 14 locales
    // -------------------------------------------------------------------------

    @Test
    fun tutorialSetupDetailsStayPresentAndLocalizedAcrossAllFourteenLocales() {
        val cribbage = requireNotNull(registry.getPreset("cribbage"))
        val deWalkthrough = GameTutorialCatalog.forPreset(cribbage, "de")
        val deStep1 = deWalkthrough.steps.first().explanation
        // German Cribbage must keep the 6-card deal and 2-card discard setup details (in German, not dropped!)
        assertTrue("German Cribbage Step 1 must include 6-card deal setup, got:\n$deStep1", deStep1.contains("6"))
        assertTrue("German Cribbage Step 1 must include 2-card discard setup, got:\n$deStep1", deStep1.contains("2"))
        assertTrue("German Cribbage Step 1 must include 4-card Crib setup, got:\n$deStep1", deStep1.contains("4"))
        assertFalse(
            "German Cribbage Step 1 must not fall back to English setupDetail",
            deStep1.contains("Deal 6 cards each")
        )

        val enBundle = CatalogLocalizationRegistry.loadBundle("en")
        val allPresets = registry.allPresets()
        for (loc in CatalogLocalizationRegistry.supportedLocales) {
            val bundle = CatalogLocalizationRegistry.loadBundle(loc.code)
            for (preset in allPresets) {
                val entry = requireNotNull(bundle.presets[preset.id]) {
                    "Missing preset ${preset.id} in catalog/i18n/${loc.code}.json"
                }
                assertTrue(
                    "Blank setupDetail for ${preset.id} in catalog/i18n/${loc.code}.json",
                    entry.setupDetail.isNotBlank()
                )
                if (loc.code != "en") {
                    val enSetup = requireNotNull(enBundle.presets[preset.id]).setupDetail
                    assertNotEquals(
                        "Untranslated English setupDetail for ${preset.id} in ${loc.code}",
                        enSetup,
                        entry.setupDetail
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Issue #6 Comment Item 15: Unified QR encoder behind both matrix interfaces
    // -------------------------------------------------------------------------

    @Test
    fun qrCodeMatrixAndQrCodeEncoderProduceIdenticalSymbols() {
        val samples = listOf(
            "mcg://join?room=A7K9P2&preset=spades",
            "MCG1:house-rules-test",
            "ABCDEF1234567890",
            "x".repeat(QrCodeMatrix.MAX_BYTE_CAPACITY)
        )
        for (payload in samples) {
            val compact = QrCodeMatrix.encode(payload)
            val full = QrCodeEncoder.encode(payload)
            assertEquals("Version mismatch for $payload", full.version, compact.version)
            assertEquals("Size mismatch for $payload", full.size, compact.size)
            for (r in 0 until full.size) {
                for (c in 0 until full.size) {
                    assertEquals(
                        "Module mismatch at ($r,$c) for $payload",
                        full.isDark(c, r),
                        compact.isDark(r, c)
                    )
                }
            }
            assertEquals(payload, QrCodeDecoder.decodeMatrix(compact))
            assertEquals(payload, QrCodeDecoder.decodeMatrix(full))
        }
    }

    // -------------------------------------------------------------------------
    // Issue #12: Balance range slider handle content descriptions across locales
    // -------------------------------------------------------------------------

    @Test
    fun balanceRangeHandleLabelsFormatCleanlyAcrossAllFourteenLocales() {
        for (loc in CatalogLocalizationRegistry.supportedLocales) {
            val lang = loc.code
            val axis = GameplayLocalization.balance("axisSkill", lang)
            val minPattern = GameplayLocalization.text("balance", "rangeMinHandleFormat", lang)
            val maxPattern = GameplayLocalization.text("balance", "rangeMaxHandleFormat", lang)
            val minLabel = GameplayLocalization.balance("rangeMinHandleFormat", lang, axis, 2, 5)
            val maxLabel = GameplayLocalization.balance("rangeMaxHandleFormat", lang, axis, 4, 5)
            assertTrue("Blank min handle label in $lang", minLabel.isNotBlank())
            assertTrue("Blank max handle label in $lang", maxLabel.isNotBlank())
            assertNotEquals("Min and max handle labels must differ in $lang", minLabel, maxLabel)
            assertTrue("Min handle label must contain axis name in $lang", minLabel.contains(axis))
            assertTrue("Max handle label must contain axis name in $lang", maxLabel.contains(axis))
            assertFalse("Unresolved % in MiniFormat min handle for $lang", MiniFormat.format(minPattern, arrayOf<Any>(axis, 2, 5)).contains("%"))
            assertFalse("Unresolved % in MiniFormat max handle for $lang", MiniFormat.format(maxPattern, arrayOf<Any>(axis, 4, 5)).contains("%"))
        }
    }

    // -------------------------------------------------------------------------
    // PR #24 review regressions: pending choice ownership, turn-code replies,
    // strict snapshot restore, and full localization of victory/units/Truco
    // -------------------------------------------------------------------------

    @Test
    fun outOfTurnActionPreservesPendingChoiceAndTurnCodeCancelAndFollowUpWork() {
        val ninetyNine = requireNotNull(registry.getPreset("ninety-nine"))
        val seats = listOf(
            Seat(0, "human-0", "Alice", isAi = false),
            Seat(1, "human-1", "Bob", isAi = false)
        )
        // Find a seed where Seat 0 holds a 10 or Ace on turn 1
        var foundSeed: Long? = null
        var choiceCard: Card? = null
        for (seed in 1L..500L) {
            val probe = TableMatchController("nn-probe-$seed", ninetyNine, ninetyNine.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, explicitInitialSeed = seed)
            val snap = probe.snapshot(defaultViewerSeat = 0, forceViewerSeat = true)
            val c = snap.handCards.firstOrNull { LayoutAddingEngine.hasNinetyNineValueChoice(it) }
            if (c != null) {
                foundSeed = seed
                choiceCard = c
                break
            }
        }
        assertNotNull(foundSeed)
        val hub = TableMatchController("nn-hub", ninetyNine, ninetyNine.defaultRuleset, PlayMode.SMS_MMS_RCS, seats, explicitInitialSeed = foundSeed!!)
        val guestProfile = com.cardgames.core.crypto.Ed25519.createProfile("Alice")

        // Guest plays the ambiguous card on a SeatView mirror: mirror flags follow-up needed
        val initialView = SeatViews.forSeat(hub, 0)
        val mirror = SeatViews.guestTable(null, initialView, PlayMode.SMS_MMS_RCS)
        assertTrue(mirror.playSelectedCards(0, listOf(choiceCard!!)))
        assertTrue("Mirror must flag follow-up choice for 99 10/Ace play", mirror.pendingMirrorMoveAwaitsFollowUp())

        // Hub imports the initial PLAY reply: accepted, awaitingChoice=true, turnCompleted=false
        val playReply = MessageTurnCodec.createReplyPacket(
            matchId = hub.matchId,
            presetId = ninetyNine.id,
            dealNumber = hub.dealNumber,
            position = hub.currentActionCount(),
            seatIndex = 0,
            actions = SeatViews.pendingMoves(mirror),
            profile = guestProfile,
            turnSequence = 1
        )
        val playOutcome = SeatViews.applyReply(hub, playReply, 0)
        assertNull("Initial PLAY reply should succeed", playOutcome.error)
        assertTrue("Hub reply result must report awaitingChoice", playOutcome.awaitingChoice)
        assertFalse("Hub reply result must not report turnCompleted while choice is pending", playOutcome.turnCompleted)
        assertEquals(0, hub.pendingChoiceSeatIndex())

        // Seat 1 (out of turn) attempting NN_VALUE or PLAY must be rejected AND must NOT clear Seat 0's pending choice
        val seat1Card = hub.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).handCards.first()
        assertFalse("Out-of-turn NN_VALUE must be rejected", hub.triggerAction(1, "NN_VALUE:${seat1Card.id}:HIGH"))
        assertFalse("Out-of-turn PLAY must be rejected", hub.playSelectedCards(1, listOf(seat1Card)))
        assertEquals("Seat 0's pending choice must remain intact after out-of-turn refusal", 0, hub.pendingChoiceSeatIndex())

        // Guest receives refreshed SeatView with token-bound choice & cancel buttons
        val choiceView = SeatViews.forSeat(hub, 0)
        SeatViews.guestTable(mirror, choiceView, PlayMode.SMS_MMS_RCS)
        val firstPromptSnap = mirror.snapshot(defaultViewerSeat = 0)
        val firstHighBtn = firstPromptSnap.actionButtons.first { it.id.startsWith("NN_VALUE:${choiceCard.id}:HIGH:") }
        val firstCancelBtn = firstPromptSnap.actionButtons.first { it.id.startsWith("NN_VALUE_CANCEL:") }

        // Save a delayed resolution reply from prompt #1 before cancelling it
        val staleResolveReply = MessageTurnCodec.createReplyPacket(
            matchId = hub.matchId,
            presetId = ninetyNine.id,
            dealNumber = hub.dealNumber,
            position = hub.currentActionCount(),
            seatIndex = 0,
            actions = listOf("ACT:0:${firstHighBtn.id}"),
            profile = guestProfile,
            turnSequence = 2
        )

        assertTrue(mirror.triggerAction(0, firstCancelBtn.id))
        assertTrue("Cancel reply must also flag follow-up needed", mirror.pendingMirrorMoveAwaitsFollowUp())
        val cancelReply = MessageTurnCodec.createReplyPacket(
            matchId = hub.matchId,
            presetId = ninetyNine.id,
            dealNumber = hub.dealNumber,
            position = hub.currentActionCount(),
            seatIndex = 0,
            actions = SeatViews.pendingMoves(mirror),
            profile = guestProfile,
            turnSequence = 2
        )
        val cancelOutcome = SeatViews.applyReply(hub, cancelReply, 0)
        assertNull("Turn-code cancel reply must succeed via applyAllOrNothing", cancelOutcome.error)
        assertFalse("Pending choice should be cleared after cancel", cancelOutcome.awaitingChoice)
        assertFalse("Turn is not completed after cancelling choice", cancelOutcome.turnCompleted)
        assertNull(hub.pendingChoiceSeatIndex())

        // Delayed opening reply (turnSequence = 1) must NOT reopen the canceled choice after cancel (turnSequence = 2)
        assertNotNull("Delayed opening reply must not reopen canceled choice", SeatViews.applyReply(hub, playReply, 0).error)
        assertNull("Pending choice must stay closed after stale opening reply", hub.pendingChoiceSeatIndex())

        // Delayed resolution reply from canceled prompt #1 must be rejected when no prompt is open
        assertNotNull("Stale resolution after cancel must be rejected", SeatViews.applyReply(hub, staleResolveReply, 0).error)
        assertNotNull("Stray cancel with no pending choice must be rejected", SeatViews.applyReply(hub, cancelReply, 0).error)

        // Pre-pause prompt #1 token must also be rejected if the Hub pauses, resumes, and the guest opens the same Ace again,
        // while the Hub's turn-sequence high-water mark is preserved across the pause/resume boundary.
        hub.noteTurnSequence(100_003)
        val prePausePaused = com.cardgames.core.protocol.PausedMatchProtobufCodec.decodeList(
            com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(
                listOf(hub.exportPausedSnapshot(nowMs = 1_700_000_000_000L))
            )
        ).single()
        assertEquals("Paused snapshot must persist turnSequenceHighWaterMark", 100_003, prePausePaused.turnSequenceHighWaterMark)
        assertNotNull("Paused snapshot must persist acceptedTurnReplyGuard", prePausePaused.acceptedTurnReplyGuard)
        val resumedHub = TableMatchController.fromPausedSnapshot(prePausePaused, ninetyNine, ninetyNine.defaultRuleset, seats)
        assertEquals("Resumed controller must preserve turnSequenceHighWaterMark", 100_003, resumedHub.turnSequenceHighWaterMark)
        // Reimporting the original opening reply (seq 1) or cancel reply (seq 2) after resume must still be rejected
        assertNotNull(
            "Delayed pre-pause opening reply must not reopen canceled choice after resume",
            SeatViews.applyReply(resumedHub, playReply, 0).error
        )
        assertNull("Canceled choice must stay closed after reimporting stale opening reply on resumed hub", resumedHub.pendingChoiceSeatIndex())
        assertNotNull(
            "Delayed pre-pause cancel reply must still be rejected after resume",
            SeatViews.applyReply(resumedHub, cancelReply, 0).error
        )
        val resumedOpenReply = MessageTurnCodec.createReplyPacket(
            matchId = resumedHub.matchId,
            presetId = ninetyNine.id,
            dealNumber = resumedHub.dealNumber,
            position = resumedHub.currentActionCount(),
            seatIndex = 0,
            actions = listOf("PLAY:0:${choiceCard.id}"),
            profile = guestProfile,
            turnSequence = 3
        )
        assertNull(SeatViews.applyReply(resumedHub, resumedOpenReply, 0).error)
        assertEquals(0, resumedHub.pendingChoiceSeatIndex())
        val prePauseResolveWithFreshSeq = MessageTurnCodec.createReplyPacket(
            matchId = resumedHub.matchId,
            presetId = ninetyNine.id,
            dealNumber = resumedHub.dealNumber,
            position = resumedHub.currentActionCount(),
            seatIndex = 0,
            actions = listOf("ACT:0:${firstHighBtn.id}"),
            profile = guestProfile,
            turnSequence = 4
        )
        assertNotNull(
            "Pre-pause signed resolution token must be rejected after pause/resume",
            SeatViews.applyReply(resumedHub, prePauseResolveWithFreshSeq, 0).error
        )
        assertEquals("Resumed prompt must remain open after stale pre-pause token", 0, resumedHub.pendingChoiceSeatIndex())

        // Re-opening a new choice (#2) with a fresh turnSequence gets a fresh token; delayed Cancel and resolution from #1 must NOT affect #2
        val freshReopenReply = MessageTurnCodec.createReplyPacket(
            matchId = hub.matchId,
            presetId = ninetyNine.id,
            dealNumber = hub.dealNumber,
            position = hub.currentActionCount(),
            seatIndex = 0,
            actions = listOf("PLAY:0:${choiceCard.id}"),
            profile = guestProfile,
            turnSequence = 3
        )
        val reopenOutcome = SeatViews.applyReply(hub, freshReopenReply, 0)
        assertNull(reopenOutcome.error)
        assertEquals(0, hub.pendingChoiceSeatIndex())
        val staleCancelFreshSeq = MessageTurnCodec.createReplyPacket(
            matchId = hub.matchId,
            presetId = ninetyNine.id,
            dealNumber = hub.dealNumber,
            position = hub.currentActionCount(),
            seatIndex = 0,
            actions = listOf("ACT:0:${firstCancelBtn.id}"),
            profile = guestProfile,
            turnSequence = 4
        )
        val staleResolveFreshSeq = MessageTurnCodec.createReplyPacket(
            matchId = hub.matchId,
            presetId = ninetyNine.id,
            dealNumber = hub.dealNumber,
            position = hub.currentActionCount(),
            seatIndex = 0,
            actions = listOf("ACT:0:${firstHighBtn.id}"),
            profile = guestProfile,
            turnSequence = 4
        )
        assertNotNull("Delayed duplicate cancel from prompt #1 must not clear prompt #2", SeatViews.applyReply(hub, staleCancelFreshSeq, 0).error)
        assertEquals("Prompt #2 must stay open after stale cancel", 0, hub.pendingChoiceSeatIndex())
        assertNotNull("Delayed resolution from prompt #1 must not resolve prompt #2", SeatViews.applyReply(hub, staleResolveFreshSeq, 0).error)
        assertEquals("Prompt #2 must stay open after stale resolution", 0, hub.pendingChoiceSeatIndex())

        // Resolving prompt #2 with its own token commits cleanly and records canonical token-free history
        val secondView = SeatViews.forSeat(hub, 0)
        SeatViews.guestTable(mirror, secondView, PlayMode.SMS_MMS_RCS)
        val secondHighBtn = mirror.snapshot(defaultViewerSeat = 0).actionButtons.first { it.id.startsWith("NN_VALUE:${choiceCard.id}:HIGH:") }
        assertNotEquals("Reopened prompt must carry a new token", firstHighBtn.id, secondHighBtn.id)
        assertTrue(mirror.triggerAction(0, secondHighBtn.id))
        val secondResolveReply = MessageTurnCodec.createReplyPacket(
            matchId = hub.matchId,
            presetId = ninetyNine.id,
            dealNumber = hub.dealNumber,
            position = hub.currentActionCount(),
            seatIndex = 0,
            actions = SeatViews.pendingMoves(mirror),
            profile = guestProfile,
            turnSequence = 4
        )
        val resolvedOutcome = SeatViews.applyReply(hub, secondResolveReply, 0)
        assertNull("Prompt #2 resolution must succeed", resolvedOutcome.error)
        assertTrue("Turn must complete after confirming choice #2", resolvedOutcome.turnCompleted)
        assertTrue(
            "Committed history must store canonical token-free NN_VALUE action",
            hub.currentActionHistory().last() == "ACT:0:NN_VALUE:${choiceCard.id}:HIGH"
        )
        val paused = hub.exportPausedSnapshot(nowMs = 1_700_000_000_000L)
        val restored = TableMatchController.fromPausedSnapshot(paused, ninetyNine, ninetyNine.defaultRuleset, seats)
        assertEquals(hub.snapshot(0, forceViewerSeat = true).activeSeatIndex, restored.snapshot(0, forceViewerSeat = true).activeSeatIndex)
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
        // 1. Truco raise label and button localize in Spanish & German (no English "(2 pts)" leaked in German/Japanese)
        val truco = requireNotNull(registry.getPreset("truco"))
        val seats = makeHumanVsAiSeats(2)
        val trucoCtrl = TableMatchController("truco-loc", truco, truco.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 77L)
        val activeSeat = trucoCtrl.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).activeSeatIndex
        val deBefore = trucoCtrl.snapshot(defaultViewerSeat = activeSeat, localeTag = "de", forceViewerSeat = true)
        val raiseBtnDe = deBefore.actionButtons.firstOrNull { it.id == "TRUCO_RAISE" }
        assertNotNull("Expected TRUCO_RAISE button on active seat $activeSeat", raiseBtnDe)
        assertTrue("German TRUCO_RAISE button should use Pkt., got: ${raiseBtnDe!!.label}", raiseBtnDe.label.contains("Pkt."))
        assertFalse("German TRUCO_RAISE button must not leak English 'pts'", raiseBtnDe.label.contains("pts"))

        assertTrue(trucoCtrl.triggerAction(activeSeat, "TRUCO_RAISE"))
        val deAfter = trucoCtrl.snapshot(defaultViewerSeat = 0, localeTag = "de")
        val jaAfter = trucoCtrl.snapshot(defaultViewerSeat = 0, localeTag = "ja")
        assertTrue("German Truco log should contain Pkt.: ${deAfter.recentLog}", deAfter.recentLog.any { it.contains("Pkt.") })
        assertTrue("Japanese Truco log should contain トルコ: ${jaAfter.recentLog}", jaAfter.recentLog.any { it.contains("トルコ") && it.contains("点") })
        assertFalse("German Truco log must not contain English '(2 pts)': ${deAfter.recentLog}", deAfter.recentLog.any { it.contains("(2 pts)") })

        // 2. Match victory headline & deal result units localize dynamically in German & Spanish
        var deals = 0
        while (trucoCtrl.snapshot(0, localeTag = "en").matchWinnerHeadline == null && deals < 40) {
            var guard = 0
            while (!trucoCtrl.isDealComplete() && guard++ < 400) {
                val active = trucoCtrl.snapshot(0).activeSeatIndex
                if (active == 0) {
                    val s = trucoCtrl.snapshot(0)
                    val btn = s.actionButtons.firstOrNull { it.id in setOf("TRUCO_ACCEPT", "TRUCO_DECLINE") }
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

        // 3. Deal result unit ("wins") localizes in deal headline for shedding games
        val uno = requireNotNull(registry.getPreset("crazy-eights"))
        val shedCtrl = TableMatchController("shed-loc", uno, uno.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 11L)
        var guard = 0
        while (!shedCtrl.isDealComplete() && guard++ < 500) {
            val s = shedCtrl.snapshot(0)
            if (s.activeSeatIndex == 0) {
                val wildBtn = s.actionButtons.firstOrNull { it.id.startsWith("WILD_SUIT:") || it.id.startsWith("SWAP_SEAT:") }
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
        assertTrue("German shedding summary headline should use 'Siege', got: ${deShedSummary.headline}", deShedSummary.headline.contains("Siege"))
        assertFalse("German shedding summary headline must not leak English 'wins'", deShedSummary.headline.contains("wins"))
        assertEquals("Siege", deShedSummary.unitLabel)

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

        // Complete all 7 contracts for Seat 0 so Seat 1 becomes the active Compendium dealer on Deal 8
        for (dealIdx in 1..7) {
            val snap = ctrl.snapshot(0, forceViewerSeat = true)
            assertEquals(TablePhase.CONTRACT_SELECTION, snap.phase)
            assertEquals("Expected Seat 0 as dealer on deal $dealIdx", 0, snap.activeSeatIndex)
            val contractBtn = snap.actionButtons.first { it.id.startsWith("CONTRACT_") }
            assertTrue(ctrl.triggerAction(0, contractBtn.id))
            var guard = 0
            while (!ctrl.isDealComplete() && guard++ < 400) {
                val cur = ctrl.snapshot(defaultViewerSeat = ctrl.snapshot().activeSeatIndex, forceViewerSeat = true)
                val actor = cur.activeSeatIndex
                val card = cur.handCards.firstOrNull { it.id in cur.legalCardIds }
                if (card != null) {
                    assertTrue(ctrl.playSelectedCards(actor, listOf(card)))
                } else {
                    val passBtn = cur.actionButtons.firstOrNull { it.id == "PASS" }
                    assertNotNull("Expected legal card or PASS for seat $actor", passBtn)
                    assertTrue(ctrl.triggerAction(actor, passBtn!!.id))
                }
            }
            assertTrue(ctrl.isDealComplete())
            assertTrue(ctrl.triggerAction(0, "NEXT_DEAL"))
        }

        // Now Deal 8: Seat 1 must be the active dealer and pick a contract
        val deal8Snap = ctrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true)
        assertEquals(TablePhase.CONTRACT_SELECTION, deal8Snap.phase)
        assertEquals("Seat 1 must become dealer after Seat 0 finishes all 7 contracts", 1, deal8Snap.activeSeatIndex)
        val seat1Contract = deal8Snap.actionButtons.first { it.id.startsWith("CONTRACT_") }
        assertTrue(ctrl.triggerAction(1, seat1Contract.id))
        // Play 2 legal cards into Seat 1's contract
        repeat(2) {
            val actor = ctrl.snapshot().activeSeatIndex
            val s = ctrl.snapshot(defaultViewerSeat = actor, forceViewerSeat = true)
            val card = s.handCards.firstOrNull { it.id in s.legalCardIds }
            if (card != null) assertTrue(ctrl.playSelectedCards(actor, listOf(card)))
            else assertTrue(ctrl.triggerAction(actor, "PASS"))
        }

        // Round-trip BOTH PausedMatchSnapshot and ResyncState through Protobuf and restore cleanly
        val pausedBytes = com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(
            listOf(ctrl.exportPausedSnapshot(nowMs = 1_700_000_000_000L))
        )
        val decodedPaused = com.cardgames.core.protocol.PausedMatchProtobufCodec.decodeList(pausedBytes).single()
        assertNotNull("Paused snapshot must persist CompendiumRestoreState", decodedPaused.compendiumState)
        assertEquals(1, decodedPaused.compendiumState!!.activeDealerSeat)
        val fromPaused = TableMatchController.fromPausedSnapshot(decodedPaused, barbu, barbu.defaultRuleset, seats)
        assertEquals(ctrl.cumulativeScores, fromPaused.cumulativeScores)
        assertEquals(ctrl.snapshot().activeSeatIndex, fromPaused.snapshot().activeSeatIndex)
        assertEquals(ctrl.currentActionHistory(), fromPaused.currentActionHistory())

        val resyncBytes = com.cardgames.core.protocol.TableMessageProtobufCodec.encode(ctrl.exportResyncState())
        val decodedResync = com.cardgames.core.protocol.TableMessageProtobufCodec.decode(resyncBytes) as com.cardgames.core.protocol.TableMessage.ResyncState
        assertNotNull("ResyncState must persist CompendiumRestoreState", decodedResync.compendiumState)
        assertEquals(1, decodedResync.compendiumState!!.activeDealerSeat)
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
            trucoCtrl.snapshot(defaultViewerSeat = caller, forceViewerSeat = true).actionButtons.firstOrNull { it.id == "TRUCO_RAISE" },
            { "Expected TRUCO_RAISE button to be available after Trick #1" }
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
            bidSnap.actionButtons.any { it.id == "BID_0" && it.label == "Bid Nil" }
        )
        assertTrue(spadesCtrl.triggerAction(0, "BID_0"))
        val enLogs = spadesCtrl.snapshot(0, localeTag = "en").recentLog
        assertTrue("English nil-bid log should read 'Alice bid Nil', got: $enLogs", enLogs.any { it == "Alice bid Nil" })
        assertFalse("English nil-bid log must not say 'bid Bid Nil'", enLogs.any { it.contains("bid Bid Nil") })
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
        assertTrue("English Trash scoringSummary must mention column cancellation", trashEn.scoringSummary.contains("cancel", ignoreCase = true))
        assertTrue("English Trash turnFlow must mention final turn", trashEn.turnFlow.contains("final turn", ignoreCase = true))
        val trashPreset = requireNotNull(registry.getPreset("trash-garbage"))
        val trashTutorial = com.cardgames.core.tutorial.GameTutorialCatalog.forPreset(trashPreset)
        val allTutorialText = trashTutorial.steps.joinToString("\n") { "${it.explanation} ${it.exampleScenario}" }
        assertTrue("Trash tutorial must explain automatic discard replacement", allTutorialText.contains("automatically replaces", ignoreCase = true))
        assertTrue("Trash tutorial must specify an unpaired Queen", allTutorialText.contains("unpaired", ignoreCase = true))
        assertTrue("Trash tutorial must mention final turn before reveal", allTutorialText.contains("one final turn", ignoreCase = true))
        assertTrue("Trash tutorial must mention matching column cancellation", allTutorialText.contains("cancels to 0", ignoreCase = true))
    }

    @Test
    fun heartsPassDirectionAndCompendiumContractLogsLocalizePerSnapshotLocale() {
        // 1. Hearts pass direction translates in deal-start, selection, and exchange logs
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val heartsSeats = (0 until 4).map { idx -> Seat(idx, "h-$idx", if (idx == 0) "Alice" else "Bot $idx", isAi = idx > 0) }
        val heartsCtrl = TableMatchController("hearts-pass-i18n", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, heartsSeats, explicitInitialSeed = 5L)
        val frDealStartLogs = heartsCtrl.snapshot(0, localeTag = "fr").recentLog
        assertTrue("French Hearts deal-start log must translate Left -> À gauche: $frDealStartLogs", frDealStartLogs.any { it.contains("À gauche") })
        assertFalse("French Hearts deal-start log must not contain English 'Left': $frDealStartLogs", frDealStartLogs.any { it.contains("Left") })
        val hand0 = heartsCtrl.snapshot(0, localeTag = "fr").handCards.take(3)
        assertTrue(heartsCtrl.playSelectedCards(0, hand0))
        val frSelectedLogs = heartsCtrl.snapshot(0, localeTag = "fr").recentLog
        assertTrue("French Hearts pass-selected log must translate Left -> À gauche: $frSelectedLogs", frSelectedLogs.count { it.contains("À gauche") } >= 2)
        assertFalse("French Hearts pass-selected log must not contain English 'Left': $frSelectedLogs", frSelectedLogs.any { it.contains("Left") })
        var guard = 0
        while (heartsCtrl.currentPhase() == TablePhase.PASSING && guard++ < 10) {
            heartsCtrl.stepAiTurnIfNeeded()
        }
        assertEquals(TablePhase.PLAYING, heartsCtrl.currentPhase())
        val frExchangedLogs = heartsCtrl.snapshot(0, localeTag = "fr").recentLog
        assertTrue("French Hearts exchange logs must translate Left -> À gauche: $frExchangedLogs", frExchangedLogs.count { it.contains("À gauche") } >= 5)
        assertFalse("French Hearts logs must not contain English 'Left': $frExchangedLogs", frExchangedLogs.any { it.contains("Left") })
        val enExchangedLogs = heartsCtrl.snapshot(0, localeTag = "en").recentLog
        assertTrue("English Hearts logs must render 'Left': $enExchangedLogs", enExchangedLogs.any { it.contains("Left") })

        // 2. Barbu Compendium selected contract translates in log while keeping canonical ID for selection
        val barbu = requireNotNull(registry.getPreset("barbu"))
        val barbuSeats = (0 until 4).map { idx -> Seat(idx, "b-$idx", if (idx == 0) "Alice" else "Bot $idx", isAi = false) }
        val barbuCtrl = TableMatchController("barbu-contract-i18n", barbu, barbu.defaultRuleset, PlayMode.PASS_AND_PLAY, barbuSeats, explicitInitialSeed = 9L)
        val chooser = barbuCtrl.snapshot().activeSeatIndex
        assertTrue(barbuCtrl.triggerAction(chooser, "CONTRACT_no-hearts"))
        val frBarbuLogs = barbuCtrl.snapshot(chooser, localeTag = "fr").recentLog
        assertTrue("French Barbu contract log must contain 'Sans cœurs': $frBarbuLogs", frBarbuLogs.any { it.contains("Sans cœurs") })
        assertFalse("French Barbu contract log must not contain English 'No Hearts': $frBarbuLogs", frBarbuLogs.any { it.contains("No Hearts") })
        val enBarbuLogs = barbuCtrl.snapshot(chooser, localeTag = "en").recentLog
        assertTrue("English Barbu contract log must contain 'No Hearts': $enBarbuLogs", enBarbuLogs.any { it.contains("No Hearts") })
    }
}
