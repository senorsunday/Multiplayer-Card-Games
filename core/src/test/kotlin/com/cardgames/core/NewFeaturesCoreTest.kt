package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.StatBucket
import com.cardgames.core.storage.WorldExplorerCalculator
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NewFeaturesCoreTest {

    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun qrCodeDecoderRoundTripsRoomInvitesAndRulesetCodesWithReedSolomonRecovery() {
        val payloads = listOf(
            "mcg://join?room=A7K9P2&preset=spades",
            "MCG1:test-payload-house-rules-v1",
            InviteLinkCodec.encode(InviteLinkPayload(roomCode = "Q4W8E2", presetId = "texas-holdem"))
        )
        for (payload in payloads) {
            val matrix = QrCodeMatrix.encode(payload)
            assertEquals("Exact matrix decode failed for $payload", payload, QrCodeDecoder.decodeMatrix(matrix))

            // Test synthetic grayscale image decoding (quiet zone + scaled pixels)
            val scale = 6
            val quiet = 4
            val dim = (matrix.size + quiet * 2) * scale
            val gray = ByteArray(dim * dim) { 245.toByte() }
            for (r in 0 until matrix.size) {
                for (c in 0 until matrix.size) {
                    if (matrix.isDark(r, c)) {
                        for (dy in 0 until scale) {
                            for (dx in 0 until scale) {
                                val py = (r + quiet) * scale + dy
                                val px = (c + quiet) * scale + dx
                                gray[py * dim + px] = 15.toByte()
                            }
                        }
                    }
                }
            }
            assertEquals("Grayscale decode failed for $payload", payload, QrCodeDecoder.decodeGrayscale(gray, dim, dim))

            // Flip 2 interior data modules and verify Reed-Solomon error correction recovers exact text
            val mid = matrix.size / 2
            val flipA = (matrix.size - 2) to (matrix.size - 2)
            val flipB = mid to (matrix.size - 3)
            val decodedCorrupted = QrCodeDecoder.decodeModules(matrix.size) { r, c ->
                val base = matrix.isDark(r, c)
                if ((r to c) == flipA || (r to c) == flipB) !base else base
            }
            assertEquals("RS error correction failed for $payload", payload, decodedCorrupted)
        }
    }

    @Test
    fun turnTimeoutAutoPlayBlindEscalationAndBotHoldWorkDeterministically() {
        val holdem = registry.getPreset("texas-holdem")!!
        val ruleset = holdem.defaultRuleset
            .copy(startingPlayChips = 1000L, turnTimer = TurnTimerConfig(enabled = true, secondsPerTurn = 15, blindEscalationMinutes = 5))
            .withHouseRule("startingBet", "20")
        val seats = listOf(
            Seat(0, "p0", "Alice", isAi = false, playChips = 1000L),
            Seat(1, "p1", "Bob", isAi = true, playChips = 1000L),
            Seat(2, "p2", "Cara", isAi = true, playChips = 1000L)
        )
        val controller = TableMatchController("m-timer", holdem, ruleset, PlayMode.SOLO_AI, seats, Random(42))

        // Escalate blinds
        val nextBet = controller.escalateBlinds()
        assertEquals(40L, nextBet)
        assertEquals(2, controller.blindLevel)
        assertEquals(40L, controller.snapshot().currentStartingBet)

        // Advance AI until human seat 0 is active, then verify autoPlayForTimeout acts safely
        controller.stepAllPendingAiTurns()
        val snapBefore = controller.snapshot()
        if (!snapBefore.dealComplete && snapBefore.activeSeatIndex == 0) {
            assertTrue(controller.autoPlayForTimeout(0))
            assertFalse("Seat 0 must remain human after single timeout auto-play", controller.seats[0].isAi)
        }

        // Verify temporary bot-hold drives seat 0 in stepAiTurnIfNeeded()
        controller.startNewDeal(explicitSeed = 99L)
        controller.setSeatBotTakeover(0, true)
        assertTrue(0 in controller.snapshot().botHeldSeats)
        var guard = 0
        while (!controller.isDealComplete() && guard++ < 80) {
            assertTrue(controller.stepAiTurnIfNeeded())
        }
        assertTrue("Deal should finish automatically while human seat is bot-held", controller.isDealComplete())
        controller.setSeatBotTakeover(0, false)
        assertFalse(0 in controller.snapshot().botHeldSeats)
    }

    @Test
    fun spectatorSnapshotHidesPrivateHandAndDropInUpdatesRuleset() {
        val spades = registry.getPreset("spades")!!
        val seats = (0 until 4).map { idx ->
            Seat(idx, "p-$idx", "Player $idx", isAi = idx > 0)
        }
        val controller = TableMatchController(
            "m-spec",
            spades,
            spades.defaultRuleset.copy(matchMode = MatchMode.DROP_IN, ruleLockEnabled = false),
            PlayMode.WEBRTC_P2P,
            seats,
            Random(7)
        )
        val playerSnap = controller.snapshot(defaultViewerSeat = 0, isSpectator = false)
        val spectatorSnap = controller.snapshot(defaultViewerSeat = 0, isSpectator = true)

        assertTrue(playerSnap.handCards.isNotEmpty())
        assertFalse(playerSnap.isSpectatorView)

        assertTrue("Spectator must not receive private hand cards", spectatorSnap.handCards.isEmpty())
        assertTrue("Spectator must not receive legal card IDs", spectatorSnap.legalCardIds.isEmpty())
        assertTrue("Spectator must not receive action buttons", spectatorSnap.actionButtons.isEmpty())
        assertFalse(spectatorSnap.canPlayCardsNow)
        assertTrue(spectatorSnap.isSpectatorView)

        // Drop-In rule update applies cleanly
        val updated = controller.ruleset.withHouseRule("targetScore", "300")
        controller.applyUpdatedRulesetForNextDeal(updated)
        assertEquals("300", controller.ruleset.stringRule("targetScore", "500"))
    }

    @Test
    fun multiDealScoreLedgerAndResyncStateRestoreExactly() {
        val hearts = registry.getPreset("hearts")!!
        val seats = (0 until 4).map { idx ->
            Seat(idx, "p-$idx", "Player $idx", isAi = true)
        }
        val controller = TableMatchController("m-resync", hearts, hearts.defaultRuleset, PlayMode.WEBRTC_P2P, seats, Random(123))

        // Play Deal 1 to completion
        var steps = 0
        while (!controller.isDealComplete() && steps++ < 200) {
            controller.stepAiTurnIfNeeded()
        }
        assertTrue(controller.isDealComplete())
        assertEquals(1, controller.snapshot().dealScoreLedger.size)

        // Start Deal 2, take 4 actions, then export ResyncState & round-trip via TableMessageProtobufCodec
        controller.startNewDeal(explicitSeed = 456L)
        repeat(4) { controller.stepAiTurnIfNeeded() }

        val resyncMsg = controller.exportResyncState(spectators = listOf(Spectator("spec-1", "Watcher")))
        val wireBytes = TableMessageProtobufCodec.encode(resyncMsg)
        val decoded = TableMessageProtobufCodec.decode(wireBytes) as TableMessage.ResyncState
        assertEquals(resyncMsg.matchId, decoded.matchId)
        assertEquals(resyncMsg.dealNumber, decoded.dealNumber)
        assertEquals(resyncMsg.dealSeed, decoded.dealSeed)
        assertEquals(resyncMsg.actionHistory, decoded.actionHistory)
        assertEquals(1, decoded.spectators.size)

        val restored = TableMatchController.fromResyncState(decoded, hearts, PlayMode.WEBRTC_P2P)
        assertEquals(controller.dealNumber, restored.dealNumber)
        assertEquals(controller.cumulativeScores, restored.cumulativeScores)
        assertEquals(controller.snapshot().dealScoreLedger, restored.snapshot().dealScoreLedger)
        assertEquals(1, restored.snapshot().dealScoreLedger.size)
        assertEquals(controller.snapshot().tableCards.map { it.id }, restored.snapshot().tableCards.map { it.id })
        assertEquals(controller.snapshot().activeSeatIndex, restored.snapshot().activeSeatIndex)
    }

    @Test
    fun protobufCodecRoundTripsAllNewLobbyAndResyncMessages() {
        val messages = listOf<TableMessage>(
            TableMessage.PeerHello("ABC123", "peer-1", "Watcher", isSpectator = true),
            TableMessage.PeerReady("ABC123", "peer-2", ready = true, claimedSeatIndex = 2),
            TableMessage.LobbyRulesPreview("ABC123", "spades", "MCG1:abc", seatCount = 4),
            TableMessage.ResyncRequest("m-1", "peer-2", "Alice"),
            TableMessage.SeatBotTakeover("m-1", seatIndex = 1, botHolding = true),
            TableMessage.HostMigration("m-1", newHostPeerId = "peer-2", term = 2)
        )
        for (msg in messages) {
            val decoded = TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(msg))
            assertEquals("Protobuf round-trip failed for ${msg::class.simpleName}", msg, decoded)
        }
    }

    @Test
    fun worldExplorerCalculatorAggregatesMasteryAndFiltersReplays() {
        val stats = LocalStatsSnapshot(
            byFamily = mapOf(
                "trick_taking" to StatBucket(matchesWon = 3, matchesLost = 1, dealsPlayed = 12, bestWinStreak = 3),
                "poker_vying" to StatBucket(matchesWon = 2, matchesLost = 2, dealsPlayed = 8, bestWinStreak = 2)
            ),
            byPreset = mapOf(
                "spades" to StatBucket(matchesWon = 3, matchesLost = 1, dealsPlayed = 12, bestWinStreak = 3),
                "texas-holdem" to StatBucket(matchesWon = 2, matchesLost = 2, dealsPlayed = 8, bestWinStreak = 2),
                "hanafuda-koi-koi" to StatBucket(matchesWon = 1, matchesLost = 0, dealsPlayed = 3, bestWinStreak = 1)
            ),
            headToHeadByPeerKey = mapOf(
                "peer-rival" to StatBucket(matchesWon = 4, matchesLost = 2, dealsPlayed = 15, bestWinStreak = 3)
            )
        )
        val report = WorldExplorerCalculator.compute(stats, registry)
        assertEquals(23, report.totalDealsPlayed)
        assertEquals(6, report.totalMatchesWon)
        assertEquals(3, report.totalMatchesLost)
        assertEquals(66, report.winRatePercent)
        assertEquals(3, report.bestWinStreak)
        assertEquals(3, report.playedPresetCount)
        assertTrue(report.totalPresetCount >= 300)
        assertTrue(report.playedRegions.any { it.id == "East Asia" && it.playedCount >= 1 })
        assertTrue(report.playedDeckSystems.any { it.playedCount >= 1 })
        assertEquals(1, report.headToHeadRecords.size)

        val replays = listOf(
            DealReplayRecord(
                dealId = "d1",
                matchId = "m1",
                familyId = "trick_taking",
                presetId = "spades",
                isRealTimeSummaryOnly = false,
                events = emptyList(),
                shownHandsByPeer = emptyMap(),
                redactedFoldedPeers = emptySet(),
                scoreDeltasByPeer = emptyMap(),
                completedAtEpochMs = 1000L
            ),
            DealReplayRecord(
                dealId = "d2",
                matchId = "m2",
                familyId = "fishing_capturing",
                presetId = "hanafuda-koi-koi",
                isRealTimeSummaryOnly = false,
                events = emptyList(),
                shownHandsByPeer = emptyMap(),
                redactedFoldedPeers = emptySet(),
                scoreDeltasByPeer = emptyMap(),
                completedAtEpochMs = 2000L
            )
        )
        assertEquals(1, WorldExplorerCalculator.filterReplays(replays, "koi").size)
        assertEquals(2, WorldExplorerCalculator.filterReplays(replays, "").size)
    }

    @Test
    fun allFourteenLocalesCoverAllThreeHundredTenPresetsAndLocalizedLogsAndPopups() {
        val requiredSections = listOf("fairPlay", "vibes", "skins", "feltThemes", "cardBacks", "transformations", "logs")
        val allPresets = registry.allPresets()
        assertEquals(310, allPresets.size)

        for (locale in CatalogLocalizationRegistry.supportedLocales) {
            val sections = GameplayLocalization.loadedSections(locale.code)
            for (sec in requiredSections) {
                assertTrue("Missing section $sec in ${locale.code}", sections.containsKey(sec))
                assertTrue("Empty section $sec in ${locale.code}", sections.getValue(sec).isNotEmpty())
            }
            val bundle = CatalogLocalizationRegistry.loadBundle(locale.code)
            assertEquals("Locale ${locale.code} should cover all 310 presets", 310, bundle.presets.size)
            for (preset in allPresets) {
                val loc = bundle.presets[preset.id]
                assertNotNull("Missing preset ${preset.id} in ${locale.code}", loc)
                assertTrue("Blank summary for ${preset.id} in ${locale.code}", loc!!.summary.isNotBlank())
                assertTrue("Blank objective for ${preset.id} in ${locale.code}", loc.objective.isNotBlank())
            }
        }

        // Verify TableMatchController emits native localized logs & popups in non-English locales
        val holdem = registry.getPreset("texas-holdem")!!
        val ruleset = holdem.defaultRuleset.copy(startingPlayChips = 1000L).withHouseRule("startingBet", "20")
        val seats = listOf(
            Seat(0, "p0", "Alice", isAi = false, playChips = 1000L),
            Seat(1, "p1", "Bob", isAi = true, playChips = 1000L)
        )
        for (lang in listOf("es", "ja", "ar")) {
            val ctrl = TableMatchController("m-loc-$lang", holdem, ruleset, PlayMode.SOLO_AI, seats, Random(7))
            ctrl.localeTag = lang
            ctrl.escalateBlinds()
            val snap = ctrl.snapshot(localeTag = lang)
            val popup = requireNotNull(snap.latestPopup)
            assertFalse("Popup title leaked English in $lang: ${popup.title}", popup.title.contains("Blinds Up"))
            assertFalse("Log leaked English in $lang: ${snap.recentLog}", snap.recentLog.any { it.contains("Blinds escalated") })
            ctrl.setSeatBotTakeover(0, true)
            val logAfterBot = ctrl.snapshot(localeTag = lang).recentLog
            assertFalse("Bot hold log leaked English in $lang", logAfterBot.any { it.contains("is now held by a Bot") })
        }
    }

    @Test
    fun highTierAiAppliesPartnerDuckingRummyMeldPreservationAndPokerPotOdds() {
        fun testCard(id: Int, suit: String, rank: Int, code: String, name: String = code) =
            com.cardgames.core.deck.Card(id, "french_52", 0, suit, rank, code, name)

        // 1. Trick-Taking T9: 4-seat Spades partner (Seat 2) winning with A♣ -> Seat 0 ducks with 3♦ instead of trumping
        val spades = registry.getPreset("spades")!!
        val aceClubs = testCard(1, "CLUBS", 14, "A♣", "Ace of Clubs")
        val tenClubs = testCard(2, "CLUBS", 10, "10♣", "Ten of Clubs")
        val threeDiamonds = testCard(3, "DIAMONDS", 3, "3♦", "Three of Diamonds")
        val kingSpades = testCard(4, "SPADES", 13, "K♠", "King of Spades")
        val trickState = com.cardgames.core.families.TrickTakingDealState(
            ruleset = spades.defaultRuleset,
            seatCount = 4,
            trumpSuit = "SPADES",
            trumpBroken = true,
            hands = mapOf(
                0 to listOf(threeDiamonds, kingSpades),
                1 to emptyList(),
                2 to emptyList(),
                3 to emptyList()
            ),
            currentTrick = listOf(
                com.cardgames.core.families.TrickPlay(2, aceClubs),
                com.cardgames.core.families.TrickPlay(3, tenClubs)
            ),
            activeSeatIndex = 0,
            tricksWon = mapOf(0 to 0, 1 to 0, 2 to 0, 3 to 0),
            capturedCards = mapOf(0 to emptyList(), 1 to emptyList(), 2 to emptyList(), 3 to emptyList()),
            bids = emptyMap(),
            completedTricks = 0,
            totalTricks = 13
        )
        val chosen = com.cardgames.core.families.TrickTakingAiPlayer(tier = 9, rng = Random(1)).chooseCard(trickState, 0)
        assertEquals("T9 should save trump K♠ and duck with 3♦ when partner leads Ace", threeDiamonds.id, chosen.id)

        // 2. Rummy T9: preserves completed 3-King set and discards isolated 9♣ instead of breaking Kings
        val gin = registry.getPreset("gin-rummy")!!
        val rummyHand = listOf(
            testCard(10, "SPADES", 13, "K♠", "King of Spades"),
            testCard(11, "HEARTS", 13, "K♥", "King of Hearts"),
            testCard(12, "DIAMONDS", 13, "K♦", "King of Diamonds"),
            testCard(13, "CLUBS", 9, "9♣", "Nine of Clubs")
        )
        val rummyDiscard = com.cardgames.core.families.RummyAiPlayer(tier = 9).chooseDiscard(rummyHand, gin.defaultRuleset)
        assertEquals("T9 Rummy AI must keep 3-King set and discard isolated 9♣", 13, rummyDiscard.id)

        // 3. Poker T9: folds weak 7-2 offsuit facing massive pot-odds bet even when street raises are capped
        val holdem = registry.getPreset("texas-holdem")!!
        val pokerState = com.cardgames.core.families.PokerDealState(
            ruleset = holdem.defaultRuleset,
            seats = mapOf(
                0 to com.cardgames.core.families.PokerSeatState(
                    seatIndex = 0,
                    holeCards = listOf(testCard(20, "CLUBS", 7, "7♣"), testCard(21, "DIAMONDS", 2, "2♦")),
                    stack = 900L,
                    committedThisStreet = 0L,
                    totalCommitted = 25L
                ),
                1 to com.cardgames.core.families.PokerSeatState(
                    seatIndex = 1,
                    holeCards = listOf(testCard(22, "SPADES", 14, "A♠"), testCard(23, "HEARTS", 14, "A♥")),
                    stack = 500L,
                    committedThisStreet = 400L,
                    totalCommitted = 425L
                )
            ),
            communityCards = listOf(
                testCard(24, "SPADES", 13, "K♠"),
                testCard(25, "HEARTS", 12, "Q♥"),
                testCard(26, "SPADES", 10, "10♠"),
                testCard(27, "HEARTS", 9, "9♥"),
                testCard(28, "CLUBS", 4, "4♣")
            ),
            remainingDeck = emptyList(),
            streetIndex = 3,
            currentBet = 400L,
            minRaise = 20L,
            activeSeatIndex = 0,
            dealerSeatIndex = 1,
            raisesThisStreet = 4
        )
        val pokerAct = com.cardgames.core.families.PokerVyingAiPlayer(tier = 9, rng = Random(1)).chooseAction(pokerState, 0)
        assertTrue("T9 Poker AI should fold 7-high facing huge river bet, got $pokerAct", pokerAct is com.cardgames.core.families.PokerAction.Fold)
    }
}
