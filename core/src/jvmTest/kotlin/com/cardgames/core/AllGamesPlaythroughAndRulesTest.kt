package com.cardgames.core

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Exhaustive per-game regression test suite covering ALL 329 games in [DefaultFamilyRegistry].
 *
 * Verifies for every single game:
 *  1. Initial deal setup obeys its declared rules & sub-engine phase (bidding, contract selection,
 *     Stud face-up cards, Cribbage discard stage, Golf hidden slots, Cuckoo 1-card deal, etc.).
 *  2. A complete deal plays cleanly to completion without exceptions or deadlocks, produces a valid
 *     [DealSummary] and round-win popup, exports a valid replay record, and cleanly starts Deal #2.
 *  3. Mid-deal pause/resume ([TableMatchController.exportPausedSnapshot] / [TableMatchController.fromPausedSnapshot])
 *     deterministically reproduces state and finishes cleanly.
 *  4. Every applicable family [HouseRuleSpec] non-default option plays cleanly to completion.
 *  5. Every applicable [AdventurousHouseRules] override (multi-deck copies, compatible alternate deck
 *     type, reverse rank order) plays cleanly to completion.
 */
class AllGamesPlaythroughAndRulesTest {

    private companion object {
        val TWO_PILE_SPEED_PRESET_IDS = setOf("speed", "spit")
        val SLAP_PRESET_IDS = setOf("egyptian-ratscrew", "snap", "slapjack")
        /** Races count every AI tick as a step, so the longest (Commodity Pit) needs thousands. */
        const val MAX_STEPS = 6000
    }

    private val registry = DefaultFamilyRegistry.create()

    private fun seedFor(tag: String): Long =
        (tag.hashCode().toLong() * 2654435761L) and 0x7FFFFFFFL

    private fun allAiSeats(count: Int): List<Seat> =
        (0 until count).map { idx ->
            Seat(
                seatIndex = idx,
                peerId = "bot-$idx",
                displayName = "Bot ${idx + 1}",
                isAi = true,
                aiDifficultyTier = 6
            )
        }

    private fun playDealToCompletion(
        controller: TableMatchController,
        label: String,
        maxSteps: Int = 1500
    ): Int {
        var steps = 0
        while (!controller.isDealComplete() && steps < maxSteps) {
            val progressed = controller.stepAiTurnIfNeeded()
            if (!progressed) {
                fail("$label stalled before deal completion at step $steps (phase=${controller.currentPhase()}, banner=${controller.snapshot().statusBanner})")
            }
            steps++
        }
        assertTrue(
            "$label did not complete within $maxSteps steps (phase=${controller.currentPhase()}, banner=${controller.snapshot().statusBanner})",
            controller.isDealComplete()
        )
        return steps
    }

    private fun assertInitialRulesMatchPreset(preset: PresetMetadata, ruleset: Ruleset, controller: TableMatchController) {
        val snap = controller.snapshot(defaultViewerSeat = 0)
        val id = preset.id

        if (GameRegistry.has(id)) {
            // Plays its own rules: whatever opens the Deal, somebody has to be able to act on it.
            assertTrue("$id opens in ${snap.phase}", snap.phase in setOf(TablePhase.BIDDING, TablePhase.PASSING, TablePhase.PLAYING))
            val seat = snap.activeSeatIndex
            val active = controller.snapshot(defaultViewerSeat = seat, forceViewerSeat = true)
            assertTrue("$id: Seat $seat has nothing to do in '${active.statusBanner}'",
                active.actionButtons.isNotEmpty() || active.legalCardIds.isNotEmpty())
            return
        }

        when (ruleset.familyId) {
            TrickTakingEngine.FAMILY_ID -> {
                if (TrickBiddingSubEngine.requiresInteractiveBidding(id, ruleset)) {
                    assertEquals("$id should open in BIDDING phase", TablePhase.BIDDING, snap.phase)
                    assertFalse("$id should disable card play during BIDDING", snap.canPlayCardsNow)
                    val activeSnap = controller.snapshot(defaultViewerSeat = snap.activeSeatIndex)
                    assertTrue(
                        "$id active bidder should have BID_* buttons",
                        activeSnap.actionButtons.any { it.id.startsWith("BID_") }
                    )
                } else if (HeartsPassSubEngine.requiresPassing(id, ruleset, controller.seats.size, controller.dealNumber)) {
                    assertEquals("$id should open in PASSING phase on Deal #${controller.dealNumber}", TablePhase.PASSING, snap.phase)
                    assertTrue("$id should deal cards to every seat", snap.handCards.isNotEmpty())
                } else {
                    assertEquals("$id should open in PLAYING phase", TablePhase.PLAYING, snap.phase)
                    assertTrue("$id should deal cards to every seat", snap.handCards.isNotEmpty())
                }
            }
            PokerVyingEngine.FAMILY_ID -> {
                when {
                    BlackjackTableSubEngine.isBlackjackPreset(id) -> {
                        assertEquals("$id (Blackjack) deals 2 initial cards", 2, snap.handCards.size)
                        if (!snap.dealComplete) {
                            val activeSnap = controller.snapshot(defaultViewerSeat = snap.activeSeatIndex)
                            assertTrue(
                                "$id active seat must have BJ_HIT/BJ_STAND buttons",
                                activeSnap.actionButtons.any { it.id == "BJ_HIT" || it.id == "BJ_STAND" }
                            )
                        }
                    }
                    TrucoTableSubEngine.isTrucoPreset(id) -> {
                        assertEquals("$id (Truco) deals 3 initial cards", 3, snap.handCards.size)
                        assertEquals("$id (Truco) starts in PLAYING phase", TablePhase.PLAYING, snap.phase)
                    }
                    else -> {
                        val scheduleEmpty = ruleset.stringRule("communitySchedule", "3,1,1")
                            .split(",").mapNotNull { it.trim().toIntOrNull() }.none { it > 0 }
                        val isStud = ruleset.intRule("upCardsPerSeat", 0) > 0 && scheduleEmpty
                        if (isStud) {
                            assertTrue(
                                "$id (Stud) must expose face-up cards on table immediately",
                                snap.visibleSeatCards.isNotEmpty() && snap.visibleSeatCards.all { it.cards.size == 1 }
                            )
                            val expectedInitHole = minOf(ruleset.intRule("holeCardsPerSeat", 2), 2)
                            assertEquals("$id (Stud) initial hole card count", expectedInitHole, snap.handCards.size)
                        } else {
                            val expectedHole = ruleset.intRule("holeCardsPerSeat", 2)
                            assertEquals("$id initial hole card count", expectedHole, snap.handCards.size)
                        }
                        if (!snap.dealComplete) {
                            val activeSnap = controller.snapshot(defaultViewerSeat = snap.activeSeatIndex)
                            assertTrue(
                                "$id active poker seat must have betting buttons",
                                activeSnap.actionButtons.any { it.id in setOf("CHECK", "CALL", "RAISE", "FOLD") }
                            )
                        }
                    }
                }
            }
            SheddingClimbingEngine.FAMILY_ID -> {
                assertEquals("$id should start in PLAYING phase", TablePhase.PLAYING, snap.phase)
                assertTrue("$id should deal non-empty hands", snap.handCards.isNotEmpty())
                when (ruleset.stringRule("mode", "MATCHING_SHEDDING")) {
                    "ATTACK_DEFEND_DURAK", "DURAK_BEATING" -> assertTrue("$id (Durak) should announce Trump suit", snap.statusBanner.contains("Durak"))
                    "COMBO_CLIMBING" -> Unit
                    else -> assertTrue("$id matching game should flip a starter discard", snap.tableCards.isNotEmpty())
                }
            }
            FishingEngine.FAMILY_ID -> {
                assertEquals("$id should start in PLAYING phase", TablePhase.PLAYING, snap.phase)
                assertTrue("$id should deal hand cards", snap.handCards.isNotEmpty())
                if (ruleset.intRule("initialTableSize", 4) > 0) {
                    assertTrue("$id should deal initial table pool", snap.tableCards.isNotEmpty())
                }
            }
            RealTimeReflexEngine.FAMILY_ID -> {
                assertEquals("$id should start in PLAYING phase", TablePhase.PLAYING, snap.phase)
                when {
                    id in TWO_PILE_SPEED_PRESET_IDS -> {
                        assertEquals("$id (Speed) should open with 2 center piles", 2, snap.tableCards.size)
                        assertTrue("$id (Speed) should deal hand cards", snap.handCards.isNotEmpty())
                    }
                    id in WarSubEngine.PRESET_IDS -> {
                        assertTrue("$id (War) should expose FLIP button", snap.actionButtons.any { it.id == "FLIP" })
                    }
                    id in SLAP_PRESET_IDS -> {
                        assertTrue("$id (Ratscrew) should expose SLAP button", snap.actionButtons.any { it.id == "SLAP" })
                    }
                    // Other reflex presets (California Speed's eight piles, Nertz's Blitz pile and
                    // foundations, ...) have no dedicated opening layout yet, so only the shared
                    // PLAYING-phase invariant above is asserted for them.
                }
            }
            RummyMeldingEngine.FAMILY_ID -> {
                assertEquals("$id should start in PLAYING phase", TablePhase.PLAYING, snap.phase)
                assertTrue("$id should deal non-empty hand", snap.handCards.isNotEmpty())
                val activeSnap = controller.snapshot(defaultViewerSeat = snap.activeSeatIndex)
                assertTrue("$id active seat should have DRAW button before discarding", activeSnap.actionButtons.any { it.id == "DRAW" })
            }
            BluffingSocialEngine.FAMILY_ID -> {
                assertEquals("$id should start in PLAYING phase", TablePhase.PLAYING, snap.phase)
                assertTrue("$id should deal cards", snap.handCards.isNotEmpty())
            }
            MemoryGridEngine.FAMILY_ID -> {
                assertEquals("$id should start in PLAYING phase", TablePhase.PLAYING, snap.phase)
                when {
                    id in CuckooSubEngine.PRESET_IDS -> {
                        assertEquals("$id (Cuckoo) must deal exactly 1 card per seat", 1, snap.handCards.size)
                        val activeSnap = controller.snapshot(defaultViewerSeat = snap.activeSeatIndex)
                        assertTrue("$id (Cuckoo) must expose KEEP & SWAP", activeSnap.actionButtons.map { it.id }.containsAll(listOf("KEEP", "SWAP")))
                    }
                    id in ThirtyOneSubEngine.PRESET_IDS -> {
                        val expectedHand = ruleset.intRule("handSize", 3)
                        assertEquals("$id (31) initial hand size", expectedHand, snap.handCards.size)
                    }
                    else -> {
                        assertTrue("$id (Golf) should deal grid cards with hidden face-down slots", snap.handCards.size >= 4 && snap.faceDownHandIndices.isNotEmpty())
                    }
                }
            }
            LayoutAddingEngine.FAMILY_ID -> {
                assertEquals("$id should start in PLAYING phase", TablePhase.PLAYING, snap.phase)
                when {
                    id in CribbageSubEngine.PRESET_IDS -> {
                        val expectedDeal = if (controller.seats.size == 2) 6 else 5
                        assertEquals("$id (Cribbage) initial hand size before crib discard", expectedDeal, snap.handCards.size)
                        val activeSnap = controller.snapshot(defaultViewerSeat = snap.activeSeatIndex)
                        assertEquals("$id (Cribbage) should begin in crib discard stage", "To Crib", activeSnap.playActionLabel)
                    }
                    id in SevensSubEngine.PRESET_IDS -> {
                        assertTrue("$id (Sevens) should deal cards to seats", snap.handCards.isNotEmpty())
                    }
                    id == "ninety-nine" -> {
                        assertEquals("$id (99) should deal 3 cards per seat", 3, snap.handCards.size)
                    }
                    // Other layout presets (Kings in the Corner, Spite & Malice, ...) have no
                    // dedicated opening layout yet, so only the shared PLAYING-phase invariant
                    // above is asserted for them.
                }
            }
            CompendiumEngine.FAMILY_ID -> {
                if (ruleset.boolRule("dealerChoosesContract", true)) {
                    assertEquals("$id should open in CONTRACT_SELECTION", TablePhase.CONTRACT_SELECTION, snap.phase)
                    val activeSnap = controller.snapshot(defaultViewerSeat = snap.activeSeatIndex)
                    assertTrue(
                        "$id dealer must have CONTRACT_* buttons",
                        activeSnap.actionButtons.any { it.id.startsWith("CONTRACT_") }
                    )
                } else {
                    assertEquals("$id with auto-rotation should jump straight to PLAYING", TablePhase.PLAYING, snap.phase)
                }
            }
        }
    }

    @Test
    fun everyOneOfThe310GamesPlaysToCompletionObeysRulesAndStartsDealTwo() {
        val presets = registry.allPresets()
        assertEquals("Expected all 329 catalog presets", 329, presets.size)

        val failures = mutableListOf<String>()
        for (preset in presets) {
            runCatching {
                val seatCount = preset.recommendedPlayers.first().coerceAtLeast(2)
                val seats = allAiSeats(seatCount)
                val ctrl = TableMatchController(
                    matchId = "reg-${preset.id}",
                    preset = preset,
                    ruleset = preset.defaultRuleset,
                    playMode = PlayMode.SOLO_AI,
                    seats = seats,
                    rng = Random(seedFor(preset.id))
                )

                // A dealt winner (Tien Len's instant wins) ends the Deal before anybody moves.
                if (!ctrl.isDealComplete()) assertInitialRulesMatchPreset(preset, preset.defaultRuleset, ctrl)

                playDealToCompletion(ctrl, "Preset[${preset.id}]", maxSteps = MAX_STEPS)

                val doneSnap = ctrl.snapshot(defaultViewerSeat = 0)
                assertEquals("${preset.id} final phase must be DEAL_COMPLETE", TablePhase.DEAL_COMPLETE, doneSnap.phase)
                val summary = requireNotNull(doneSnap.lastDealSummary) { "${preset.id} must produce DealSummary on completion" }
                assertEquals("${preset.id} DealSummary row count", seatCount, summary.rows.size)
                // The house, or a pot nobody won, may have taken every stake.
                val nobodyWon = preset.defaultRuleset.startingPlayChips > 0 && summary.rows.none { it.dealDelta > 0 }
                assertTrue("${preset.id} DealSummary must mark >=1 winner", summary.rows.any { it.isWinner } || nobodyWon || GameRegistry.has(preset.id) && summary.rows.all { it.dealDelta == summary.rows[0].dealDelta })
                assertTrue("${preset.id} DealSummary headline must be non-blank", summary.headline.isNotBlank())
                assertTrue("${preset.id} must offer NEXT_DEAL button", doneSnap.actionButtons.any { it.id == "NEXT_DEAL" })

                val replay = ctrl.exportReplayRecord(nowMs = 1_700_000_000_000L)
                assertTrue("${preset.id} replay must export the deal's events", replay.events.isNotEmpty())
                if (replay.isRealTimeSummaryOnly) {
                    if (doneSnap.recentLog.size < 60) {
                        assertEquals("${preset.id} real-time replay keeps the closing events in order", doneSnap.recentLog.takeLast(25), replay.events)
                    }
                } else {
                    assertEquals(
                        "${preset.id} replay must end with the deal's recorded events in order",
                        doneSnap.recentLog,
                        replay.events.takeLast(doneSnap.recentLog.size)
                    )
                }
                assertFalse("${preset.id} replay audit hash must be non-blank", replay.auditDeckCommitmentHash.isNullOrBlank())

                assertTrue("${preset.id} NEXT_DEAL must succeed", ctrl.triggerAction(0, "NEXT_DEAL"))
                // A Match decided in one Deal (a race, a single War) starts over instead.
                val next = if (doneSnap.matchWinnerHeadline != null) 1 else 2
                assertEquals("${preset.id} dealNumber after the first Deal", next, ctrl.dealNumber)
                assertFalse("${preset.id} Deal #2 should start active", ctrl.isDealComplete())
            }.onFailure { err ->
                failures += "${preset.id} (${preset.familyId}): ${err.javaClass.simpleName}: ${err.message}"
            }
        }

        assertTrue(
            "Failures across ${failures.size}/${presets.size} presets:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }

    private fun assertSameTableState(id: String, step: Int, expected: TableMatchController, actual: TableMatchController) {
        for (seat in expected.seats.indices) {
            val e = expected.snapshot(defaultViewerSeat = seat)
            val a = actual.snapshot(defaultViewerSeat = seat)
            val where = "$id step $step seat $seat"
            assertEquals("$where phase", e.phase, a.phase)
            assertEquals("$where activeSeat", e.activeSeatIndex, a.activeSeatIndex)
            assertEquals("$where hand", e.handCards.map { it.id }, a.handCards.map { it.id })
            assertEquals("$where table", e.tableCards.map { it.id }, a.tableCards.map { it.id })
            assertEquals("$where cumulativeScores", e.cumulativeScores, a.cumulativeScores)
        }
    }

    @Test
    fun everyOneOfThe310GamesSupportsDeterministicMidDealPauseAndResume() {
        val presets = registry.allPresets()
        val failures = mutableListOf<String>()

        for (preset in presets) {
            runCatching {
                val seatCount = preset.recommendedPlayers.first().coerceAtLeast(2)
                val seats = allAiSeats(seatCount)
                val original = TableMatchController(
                    matchId = "pause-${preset.id}",
                    preset = preset,
                    ruleset = preset.defaultRuleset,
                    playMode = PlayMode.SOLO_AI,
                    seats = seats,
                    rng = Random(seedFor("pause-${preset.id}"))
                )

                // Step up to 4 mid-deal actions
                repeat(4) {
                    if (!original.isDealComplete()) original.stepAiTurnIfNeeded()
                }
                val snapBefore = original.snapshot(defaultViewerSeat = 0)
                val paused = original.exportPausedSnapshot(nowMs = 1_700_000_001_000L)

                val restored = TableMatchController.fromPausedSnapshot(
                    snapshot = paused,
                    preset = preset,
                    ruleset = preset.defaultRuleset
                )
                val snapAfter = restored.snapshot(defaultViewerSeat = 0)

                assertEquals("${preset.id} dealNumber mismatch after resume", snapBefore.dealNumber, snapAfter.dealNumber)
                assertEquals("${preset.id} phase mismatch after resume", snapBefore.phase, snapAfter.phase)
                assertEquals("${preset.id} activeSeat mismatch after resume", snapBefore.activeSeatIndex, snapAfter.activeSeatIndex)
                assertEquals("${preset.id} dealComplete mismatch after resume", snapBefore.dealComplete, snapAfter.dealComplete)
                assertEquals("${preset.id} cumulativeScores mismatch after resume", snapBefore.cumulativeScores, snapAfter.cumulativeScores)
                assertEquals(
                    "${preset.id} Seat 0 hand mismatch after resume",
                    snapBefore.handCards.map { it.id },
                    snapAfter.handCards.map { it.id }
                )

                // Drive the original and the restored deal through the same continuation (the original's
                // bot actions replayed onto the restored table): a restore that changed any seat's cards,
                // the stock order or the scores would diverge here.
                assertSameTableState(preset.id, 0, original, restored)
                var applied = paused.dealActionHistory.size
                var steps = 0
                while (!original.isDealComplete() && steps < MAX_STEPS) {
                    assertTrue("${preset.id} original stalled at step $steps", original.stepAiTurnIfNeeded())
                    val history = original.currentActionHistory()
                    for (idx in applied until history.size) {
                        val entry = history[idx]
                        assertTrue("${preset.id} restored rejected $entry at step $steps", restored.applySerializedAction(entry))
                    }
                    applied = history.size
                    steps++
                    assertSameTableState(preset.id, steps, original, restored)
                }
                assertTrue("${preset.id} original did not complete within $MAX_STEPS steps", original.isDealComplete())
                assertTrue("${preset.id} restored did not complete alongside the original", restored.isDealComplete())
                assertEquals(
                    "${preset.id} deal summary mismatch after resume",
                    original.snapshot(defaultViewerSeat = 0).lastDealSummary,
                    restored.snapshot(defaultViewerSeat = 0).lastDealSummary
                )
            }.onFailure { err ->
                failures += "${preset.id}: ${err.javaClass.simpleName}: ${err.message}"
            }
        }

        assertTrue(
            "Pause/Resume failures across ${failures.size}/${presets.size} presets:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun everyOneOfThe310GamesPlaysCleanlyWithEveryFamilyHouseRuleOverride() {
        val presets = registry.allPresets()
        val failures = mutableListOf<String>()
        var testedCombinations = 0

        for (preset in presets) {
            val specs = preset.houseRuleSpecs
            assertTrue("Preset ${preset.id} must expose family houseRuleSpecs", specs.isNotEmpty() || GameRegistry.has(preset.id))

            for (spec in specs) {
                val currentVal = preset.defaultRuleset.houseRules[spec.key] ?: spec.defaultValue
                for (altValue in spec.allowedValues.filter { it != currentVal }) {
                    testedCombinations++
                    runCatching {
                        val modified = preset.defaultRuleset.withHouseRule(spec.key, altValue)
                        val seatCount = preset.recommendedPlayers.first().coerceAtLeast(2)
                        val ctrl = TableMatchController(
                            matchId = "hr-${preset.id}-${spec.key}-$altValue",
                            preset = preset,
                            ruleset = modified,
                            playMode = PlayMode.SOLO_AI,
                            seats = allAiSeats(seatCount),
                            rng = Random(seedFor("${preset.id}:${spec.key}=$altValue"))
                        )
                        playDealToCompletion(ctrl, "HouseRule[${preset.id} ${spec.key}=$altValue]", maxSteps = MAX_STEPS)
                        assertNotNull(ctrl.snapshot().lastDealSummary)
                    }.onFailure { err ->
                        failures += "${preset.id} [${spec.key}=$altValue]: ${err.javaClass.simpleName}: ${err.message}"
                    }
                }
            }
        }

        assertTrue("Expected >1000 preset x house-rule combinations tested, got $testedCombinations", testedCombinations > 1000)
        assertTrue(
            "House-rule playthrough failures (${failures.size}/$testedCombinations):\n${failures.take(30).joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun everyOneOfThe310GamesPlaysCleanlyWithAdventurousHouseRules() {
        val presets = registry.allPresets()
        val failures = mutableListOf<String>()
        var multiDeckCount = 0
        var deckSwapCount = 0
        var reverseRankCount = 0

        for (preset in presets) {
            val seatCount = preset.recommendedPlayers.first().coerceAtLeast(2)

            // 1. Multi-deck copy override (2 decks)
            if (2 in AdventurousHouseRules.allowedDeckCopies(preset)) {
                multiDeckCount++
                runCatching {
                    val rules = preset.defaultRuleset.copy(deckCopiesOverride = 2)
                    val ctrl = TableMatchController(
                        matchId = "adv-2x-${preset.id}",
                        preset = preset,
                        ruleset = rules,
                        playMode = PlayMode.SOLO_AI,
                        seats = allAiSeats(seatCount),
                        rng = Random(seedFor("2x-${preset.id}"))
                    )
                    playDealToCompletion(ctrl, "Adventurous2x[${preset.id}]", maxSteps = 2500)
                }.onFailure { err ->
                    failures += "${preset.id} [2x decks]: ${err.javaClass.simpleName}: ${err.message}"
                }
            }

            // 2. Compatible alternate deck swap
            val altDeck = AdventurousHouseRules.compatibleDeckSwaps(preset)
                .firstOrNull { it.deckSystemId != preset.defaultRuleset.deckSystemId }
            if (altDeck != null) {
                deckSwapCount++
                runCatching {
                    val rules = preset.defaultRuleset.copy(deckSystemId = altDeck.deckSystemId)
                    assertNotNull(DeckSystems.get(altDeck.deckSystemId))
                    val ctrl = TableMatchController(
                        matchId = "adv-deck-${preset.id}",
                        preset = preset,
                        ruleset = rules,
                        playMode = PlayMode.SOLO_AI,
                        seats = allAiSeats(seatCount),
                        rng = Random(seedFor("deck-${preset.id}-${altDeck.deckSystemId}"))
                    )
                    playDealToCompletion(ctrl, "AdventurousDeck[${preset.id} -> ${altDeck.deckSystemId}]", maxSteps = 2000)
                }.onFailure { err ->
                    failures += "${preset.id} [deck=${altDeck.deckSystemId}]: ${err.javaClass.simpleName}: ${err.message}"
                }
            }

            // 3. Reverse rank order
            if (AdventurousHouseRules.supportsReverseRankOrder(preset)) {
                reverseRankCount++
                runCatching {
                    val rules = preset.defaultRuleset.withHouseRule("reverseRankOrder", "true")
                    val ctrl = TableMatchController(
                        matchId = "adv-rev-${preset.id}",
                        preset = preset,
                        ruleset = rules,
                        playMode = PlayMode.SOLO_AI,
                        seats = allAiSeats(seatCount),
                        rng = Random(seedFor("rev-${preset.id}"))
                    )
                    playDealToCompletion(ctrl, "AdventurousReverse[${preset.id}]")
                }.onFailure { err ->
                    failures += "${preset.id} [reverseRankOrder]: ${err.javaClass.simpleName}: ${err.message}"
                }
            }
        }

        // Only presets on the shared family engines offer these; games with their own rules keep their own pack.
        val shared = presets.filterNot { GameRegistry.has(it.id) }
        assertTrue("Expected deck options on most shared-engine presets: $multiDeckCount, $deckSwapCount of ${shared.size}",
            multiDeckCount >= shared.size * 3 / 4 && deckSwapCount >= shared.size * 3 / 4)
        assertTrue("Expected reverseRankOrder coverage across presets", reverseRankCount > 0)
        assertTrue(
            "Adventurous house-rule failures (${failures.size}):\n${failures.take(30).joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun allSubEnginesPlayCleanlyAtMinAndMaxPlayerCountBoundaries() {
        val representativePresetIds = listOf(
            // Trick-Taking (non-bidding, bidding, trump-call)
            "hearts", "spades", "oh-hell", "euchre", "briscola", "contract-bridge", "french-tarot",
            // Poker (community, stud, draw, hi-lo, badugi, teen patti, blackjack)
            "texas-holdem", "omaha", "omaha-hi-lo", "five-card-stud", "seven-card-stud", "razz",
            "five-card-draw", "short-deck-6-plus", "teen-patti", "badugi", "blackjack",
            // Shedding & Climbing (matching, climbing, durak)
            "color-shift", "crazy-eights", "big-two", "president", "daifugo-tycoon", "dou-dizhu", "durak",
            // Rummy & Melding
            "gin-rummy", "classic-rummy-500", "indian-rummy", "canasta",
            // Fishing & Capturing
            "hanafuda-koi-koi", "scopa", "escoba", "casino", "pisti",
            // Real-Time & Reflex (ratscrew, speed, war, rang-milanti, money-floos)
            "egyptian-ratscrew", "speed", "spit", "war-battle", "rang-milanti", "money-floos",
            // Bluffing & Social
            "cheat", "liars-deck", "court-intrigue",
            // Memory & Grid (golf, cabo, 31, cuckoo)
            "golf-grid", "cabo-cambio", "thirty-one", "cuckoo",
            // Layout & Adding (cribbage, sevens, 99)
            "cribbage", "cribbage-three-hand", "sevens", "cinquillo-spanish", "ninety-nine",
            // Compendium
            "barbu", "king"
        )

        val failures = mutableListOf<String>()
        for (id in representativePresetIds) {
            val preset = requireNotNull(registry.getPreset(id)) { "Missing representative preset $id" }
            val counts = setOf(
                // Blackjack plays one funded seat against the house; the rest need at least two seats.
                preset.minPlayers.coerceAtLeast(if (id == "blackjack") 1 else 2),
                preset.maxPlayers.coerceAtLeast(2)
            )
            for (count in counts) {
                runCatching {
                    val ctrl = TableMatchController(
                        matchId = "bound-$id-$count",
                        preset = preset,
                        ruleset = preset.defaultRuleset,
                        playMode = PlayMode.SOLO_AI,
                        seats = allAiSeats(count),
                        rng = Random(seedFor("bound-$id-$count"))
                    )
                    playDealToCompletion(ctrl, "Boundary[$id @ ${count}p]", maxSteps = maxOf(MAX_STEPS, 250 * count))
                    assertEquals(count, ctrl.snapshot().lastDealSummary?.rows?.size)
                }.onFailure { err ->
                    failures += "$id @ ${count}p: ${err.javaClass.simpleName}: ${err.message}"
                }
            }
        }

        assertTrue(
            "Boundary player-count failures:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }
}
