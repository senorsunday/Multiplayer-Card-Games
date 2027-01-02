package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.*
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import com.cardgames.core.multiplayer.RemoteMoveGate
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Targeted unit & integration tests verifying the 9 advanced gameplay and bot-identity features:
 *  1. Anti-bot-impersonation & random emoji BotIdentityCatalog
 *  2. Interactive Draw-Poker discard/replacement & Stand Pat (5-Card Draw, Badugi)
 *  3. Dedicated live Blackjack sub-engine (Hit, Stand, Double, Split, 3:2 natural)
 *  4. Dedicated live Truco sub-engine (Envido, Truco/Retruco/Vale Cuatro, Quiero/No Quiero, 3 tricks)
 *  5. Hearts 3-card passing rotation (Left → Right → Across → Keep)
 *  6. Crazy Eights / Color Shift interactive wild suit/color choice + deterministic replay
 *  7. Rummy visible table melds & layoffs (500 Rummy)
 *  8. Partnership scores (Spades), Target-Score Match Victory, and Cribbage Crib reveal + 121 track
 *  9. Mixed Human + AI Pass-and-Play tables
 */
class EnhancedGameplayAndBotIdentityTest {

    private val registry = DefaultFamilyRegistry.create()

    private fun card(id: Int, suit: String, rank: Int, code: String, display: String): Card =
        Card(id = id, deckSystemId = com.cardgames.core.deck.DeckSystemIds.FRENCH_52, copyIndex = 0, suit = suit, rank = rank, code = code, displayName = display)

    @Test
    fun botIdentityCatalogGeneratesUniqueEmojiNamesAndBlocksHumanImpersonation() {
        val names = BotIdentityCatalog.generateBotNames(count = 6, rng = Random(42))
        assertEquals(6, names.size)
        assertEquals("Bot names must be unique", 6, names.toSet().size)
        for (name in names) {
            assertTrue("Bot name '$name' must start with robot emoji", BotIdentityCatalog.isBotDisplayName(name))
        }

        val rerolled = BotIdentityCatalog.nextRandomBotName(rng = Random(99), excludeNames = names.toSet())
        assertTrue(BotIdentityCatalog.isBotDisplayName(rerolled))
        assertFalse("Re-rolled name should not collide with excluded names", rerolled in names)

        // Human sanitization must strip bot emojis & [BOT] prefixes so humans cannot pretend to be bots
        assertEquals("Sneaky", BotIdentityCatalog.sanitizeHumanName("🤖 Sneaky"))
        assertEquals("Imposter", BotIdentityCatalog.sanitizeHumanName("[BOT] Imposter"))
        assertEquals("Alice", BotIdentityCatalog.sanitizeHumanName("BOT: 👾 Alice"))
        assertEquals("Player", BotIdentityCatalog.sanitizeHumanName("🤖🤖 [BOT]", fallback = "Player"))
        assertFalse(BotIdentityCatalog.isBotDisplayName(BotIdentityCatalog.sanitizeHumanName("🤖 Hacker")))
        // A name that is cut short never ends in half an emoji, which would show as a broken character.
        assertEquals("a".repeat(27), BotIdentityCatalog.sanitizeHumanName("a".repeat(27) + "😀"))
        assertEquals("a".repeat(26) + "😀", BotIdentityCatalog.sanitizeHumanName("a".repeat(26) + "😀"))
    }

    @Test
    fun drawPokerSupportsDiscardReplacementAndStandPat() {
        val drawPreset = requireNotNull(registry.getPreset("five-card-draw"))
        // Use 2 human seats so neither seat randomly folds pre-draw; both check/call into the draw phase
        val seats = listOf(
            Seat(0, "h0", "Alice", isAi = false, playChips = 1000L),
            Seat(1, "h1", "Bob", isAi = false, playChips = 1000L)
        )
        val ctrl = TableMatchController("draw-test", drawPreset, drawPreset.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(15))

        var discardDone = false
        var standPatDone = false
        var steps = 0
        while (!ctrl.isDealComplete() && steps < 120) {
            steps++
            val snap = ctrl.snapshot()
            if (snap.awaitingPrivacyHandoffForSeat != null) {
                ctrl.confirmPassAndPlayHandoff()
                assertNull("Confirming must clear the pending handoff", ctrl.snapshot().awaitingPrivacyHandoffForSeat)
                continue
            }
            val active = snap.activeSeatIndex
            val activeSnap = ctrl.snapshot(defaultViewerSeat = active)
            if (activeSnap.canPlayCardsNow && activeSnap.actionButtons.any { it.id == "STAND_PAT" }) {
                if (active == 0) {
                    val beforeHand = activeSnap.handCards
                    assertEquals(5, beforeHand.size)
                    val toDiscard = beforeHand.take(2)
                    assertTrue("Seat 0 should discard & replace 2 cards", ctrl.playSelectedCards(0, toDiscard))
                    val afterHand = ctrl.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).handCards
                    assertEquals("Hand size must remain 5 after discarding 2 & drawing 2", 5, afterHand.size)
                    assertTrue(
                        "Discarded cards must be replaced with fresh cards",
                        toDiscard.none { old -> afterHand.any { it.id == old.id } }
                    )
                    discardDone = true
                } else {
                    val handBefore = activeSnap.handCards.map { it.id }
                    assertTrue("Seat 1 should be able to Stand Pat", ctrl.triggerAction(1, "STAND_PAT"))
                    assertEquals(
                        "Standing pat keeps the same 5 cards",
                        handBefore,
                        ctrl.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).handCards.map { it.id }
                    )
                    standPatDone = true
                }
            } else {
                val act = activeSnap.actionButtons.firstOrNull { it.id == "CHECK" || it.id == "CALL" }
                    ?: activeSnap.actionButtons.first()
                assertTrue(ctrl.triggerAction(active, act.id))
            }
        }
        assertTrue("Seat 0 must discard and draw replacements in the draw phase", discardDone)
        assertTrue("Seat 1 must stand pat in the draw phase", standPatDone)
        assertTrue("Draw Poker deal should complete cleanly", ctrl.isDealComplete())
    }

    @Test
    fun blackjackSubEngineSupportsHitStandDoubleSplitAndNaturalPayout() {
        val rs = requireNotNull(registry.getPreset("blackjack")).defaultRuleset
        // createDeal deals 2 cards per seat sequentially, then 2 cards to dealer:
        // Seat 0 gets pair of 8s (8♠, 8♥), Dealer gets 9♣ + 7♦, next shoe draws: 3♠, 2♦, 10♣, 10♥, 6♠
        val shoe = listOf(
            card(1, "SPADES", 8, "8S", "8♠"),
            card(2, "HEARTS", 8, "8H", "8♥"),
            card(3, "CLUBS", 9, "9C", "9♣"),
            card(4, "DIAMONDS", 7, "7D", "7♦"),
            card(5, "SPADES", 3, "3S", "3♠"),
            card(6, "DIAMONDS", 2, "2D", "2♦"),
            card(7, "CLUBS", 10, "10C", "10♣"),
            card(8, "HEARTS", 10, "10H", "10♥"),
            card(9, "SPADES", 6, "6S", "6♠")
        )
        var st = BlackjackTableSubEngine.createDeal(rs, seatIndices = listOf(0), shuffledCards = shoe, wagerAmount = 20L)
        assertTrue("Pair of 8s must be splittable", BlackjackTableSubEngine.canSplit(st, 0))
        assertTrue("Initial 2-card hand must allow double down", BlackjackTableSubEngine.canDoubleDown(st, 0))

        // Split the 8s into 2 hands
        st = BlackjackTableSubEngine.split(st, 0)
        assertEquals(2, st.seatHands.getValue(0).size)

        // Double down on first split hand (8+3=11, draws 10♣ => 21!)
        st = BlackjackTableSubEngine.doubleDown(st, 0)
        val doubledHand = st.seatHands.getValue(0)[0]
        assertEquals("Doubling the first split hand doubles its wager", 40L, doubledHand.wager)
        assertTrue(doubledHand.doubled)
        assertEquals("Doubled hand draws exactly 10♣", listOf(1, 5, 7), doubledHand.cards.map { it.id })
        assertEquals(21, BlackjackTableSubEngine.evaluateTotal(doubledHand.cards).first)
        assertFalse(st.isDealComplete)
        // Second split hand (8+2=10 -> hit 10♥ -> stand)
        st = BlackjackTableSubEngine.hit(st, 0)
        assertEquals("Second split hand must receive 10♥", listOf(2, 6, 8), st.seatHands.getValue(0)[1].cards.map { it.id })
        assertEquals(20L, st.seatHands.getValue(0)[1].wager)
        if (!st.isDealComplete) st = BlackjackTableSubEngine.stand(st, 0)

        assertTrue("Blackjack deal should resolve dealer turn after all player hands finish", st.isDealComplete)
        val dealerTotal = BlackjackTableSubEngine.evaluateTotal(st.dealerCards).first
        assertTrue("Dealer must draw until >= 17 (got $dealerTotal)", dealerTotal >= 17)

        // Natural Blackjack 3:2 payout check: Seat 0 gets A♠ + K♥, Dealer gets 9♣ + 9♦
        val natShoe = listOf(
            card(10, "SPADES", 1, "AS", "A♠"),
            card(11, "HEARTS", 13, "KH", "K♥"),
            card(12, "CLUBS", 9, "9C", "9♣"),
            card(13, "DIAMONDS", 9, "9D", "9♦")
        )
        val natDeal = BlackjackTableSubEngine.createDeal(rs, seatIndices = listOf(0), shuffledCards = natShoe, wagerAmount = 20L)
        assertTrue("Natural Blackjack should auto-complete when only 1 player has 21", natDeal.isDealComplete)
        val deltas = BlackjackTableSubEngine.settleNetDeltas(natDeal)
        assertEquals("Natural Blackjack pays 3:2 (+30 on 20 bet)", 30L, deltas[0])
    }

    @Test
    fun trucoSubEngineSupportsEnvidoAndTrucoEscalation() {
        val preset = requireNotNull(registry.getPreset("truco"))
        val deck = DeckSystems.get(preset.defaultRuleset.deckSystemId).buildSinglePack(0, 0)
        var st = TrucoTableSubEngine.createDeal(preset.defaultRuleset, seatIndices = listOf(0, 1), shuffledCards = deck)
        assertEquals(3, st.hands.getValue(0).size)
        assertEquals(3, st.hands.getValue(1).size)

        val firstActor = st.activeSeatIndex
        val otherSeat = 1 - firstActor

        // Call Envido on trick 1 (opens Quiero / No Quiero response)
        st = TrucoTableSubEngine.callEnvido(st, firstActor)
        assertEquals(firstActor, st.pendingEnvidoCaller)
        st = TrucoTableSubEngine.respondToTruco(st, otherSeat, accept = true)
        assertTrue(st.envidoPlayed)
        assertEquals("Envido Quiero awards 2 bonus points to the higher hand", 2, st.bonusPointsBySeat.values.sum())

        // Escalate Truco -> Quiero -> Retruco -> No Quiero
        st = TrucoTableSubEngine.callTrucoRaise(st, firstActor)
        assertEquals(firstActor, st.pendingTrucoCaller)
        st = TrucoTableSubEngine.respondToTruco(st, otherSeat, accept = true)
        assertEquals(2, st.trucoLevel)
        assertNull(st.pendingTrucoCaller)

        st = TrucoTableSubEngine.callTrucoRaise(st, otherSeat)
        assertEquals(otherSeat, st.pendingTrucoCaller)
        val envidoBySeat = st.bonusPointsBySeat.toMap()
        st = TrucoTableSubEngine.respondToTruco(st, firstActor, accept = false)
        assertTrue("Declining Retruco ends deal immediately", st.isDealComplete)
        assertEquals(otherSeat, st.winnerSeat)
        val scores = TrucoTableSubEngine.totalDealScores(st)
        assertEquals(
            "Caller of declined Retruco earns exactly the accepted Truco points (2) on top of Envido",
            (envidoBySeat[otherSeat] ?: 0) + 2,
            scores[otherSeat] ?: 0
        )
        assertEquals("The decliner earns only its Envido points", envidoBySeat[firstActor] ?: 0, scores[firstActor] ?: 0)
    }

    @Test
    fun heartsPassingPhaseRotatesLeftRightAcrossKeepAndConserves52Cards() {
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val seats = listOf(
            Seat(0, "h0", "Alice", isAi = false),
            Seat(1, "b1", "🤖 Nova", isAi = true),
            Seat(2, "b2", "🤖 Orion", isAi = true),
            Seat(3, "b3", "🤖 Byte", isAi = true)
        )
        val ctrl = TableMatchController("hearts-pass", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats, Random(21))

        // Deal 1: Pass Left
        assertTrue("Seat 0 is told who gets its cards", ctrl.snapshot(1).statusBanner.contains("Nova to pass 3 cards to 🤖 Orion"))
        repeat(3) { assertTrue(ctrl.stepAiTurnIfNeeded()) }
        val initSnap = ctrl.snapshot(0)
        assertEquals(TablePhase.PASSING, initSnap.phase)
        assertTrue(initSnap.statusBanner, initSnap.statusBanner.contains("Alice to pass 3 cards to 🤖 Nova"))
        assertFalse("Passing 2 cards must be rejected", ctrl.playSelectedCards(0, initSnap.handCards.take(2)))

        val passedBySeat0 = initSnap.handCards.take(3)
        assertTrue("Passing 3 cards must succeed", ctrl.playSelectedCards(0, passedBySeat0))
        assertEquals("After all 4 seats pass, Hearts enters PLAYING phase", TablePhase.PLAYING, ctrl.currentPhase())

        // Seat 1 (Left of seat 0) must now hold all 3 cards passed by seat 0
        val seat1HandIds = ctrl.snapshot(defaultViewerSeat = 1).handCards.map { it.id }.toSet()
        for (c in passedBySeat0) {
            assertTrue("Seat 1 must receive ${c.displayName} passed Left by Seat 0", c.id in seat1HandIds)
        }
        // Total cards conserved == 52 unique IDs
        val allIds = (0 until 4).flatMap { ctrl.snapshot(defaultViewerSeat = it).handCards.map { c -> c.id } }
        assertEquals(52, allIds.size)
        assertEquals(52, allIds.toSet().size)

        // Verify rotation offsets across deals 1..4
        assertEquals("Left" to 1, HeartsPassSubEngine.passDirectionForDeal(1))
        assertEquals("Right" to 3, HeartsPassSubEngine.passDirectionForDeal(2))
        assertEquals("Across" to 2, HeartsPassSubEngine.passDirectionForDeal(3))
        assertNull(HeartsPassSubEngine.passDirectionForDeal(4))
        assertFalse(HeartsPassSubEngine.requiresPassing("hearts", hearts.defaultRuleset, 4, dealNumber = 4))
    }

    @Test
    fun crazyEightsInteractiveWildSuitChoiceWorksAndReplaysDeterministically() {
        val preset = requireNotNull(registry.getPreset("crazy-eights"))
        val seats = listOf(
            Seat(0, "h0", "Alice", isAi = false),
            Seat(1, "b1", "🤖 Echo", isAi = true)
        )
        // Find a seed where seat 0 is on turn with an 8 (wild card) that isn't its last card
        var chosenSeed = 1L
        for (s in 1L..200L) {
            val probe = TableMatchController("probe", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, Random(s))
            probe.stepAllPendingAiTurns()
            if (!probe.isDealComplete() && probe.snapshot(0).let { v -> v.handCards.any { it.rank == 8 && it.id in v.legalCardIds } }) {
                chosenSeed = s
                break
            }
        }
        val ctrl = TableMatchController("c8-wild", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, Random(chosenSeed))
        ctrl.stepAllPendingAiTurns()
        val eight = ctrl.snapshot(0).handCards.first { it.rank == 8 }
        assertTrue("Playing an 8 should open wild suit picker", ctrl.playSelectedCards(0, listOf(eight)))

        val pickerSnap = ctrl.snapshot(0)
        val heartsBtn = pickerSnap.actionButtons.firstOrNull { it.id == "SUIT:HEARTS" }
        assertNotNull("Expected a button that names Hearts", heartsBtn)
        assertTrue(ctrl.triggerAction(0, heartsBtn!!.id))
        assertTrue(
            "Active suit should update to HEARTS",
            ctrl.snapshot(0).statusBanner.contains("Hearts")
        )

        // Pause & Resume must replay the named suit deterministically with identical hand & banner
        val paused = ctrl.exportPausedSnapshot()
        val restored = TableMatchController.fromPausedSnapshot(paused, preset, preset.defaultRuleset)
        assertEquals(ctrl.snapshot(0).handCards.map { it.id }, restored.snapshot(0).handCards.map { it.id })
        assertEquals(ctrl.snapshot(0).statusBanner, restored.snapshot(0).statusBanner)
    }

    @Test
    fun rummy500SupportsTableMeldsAndLayoffs() {
        val preset = requireNotNull(registry.getPreset("classic-rummy-500"))
        val rs = preset.defaultRuleset
        assertTrue("500 Rummy must enable table melds", RummyMeldingEngine.supportsTableMelds(rs))
        assertFalse("Gin Rummy must keep melds private until knock", RummyMeldingEngine.supportsTableMelds(registry.getPreset("gin-rummy")!!.defaultRuleset))

        val set7s = listOf(
            card(101, "SPADES", 7, "7S", "7♠"),
            card(102, "HEARTS", 7, "7H", "7♥"),
            card(103, "DIAMONDS", 7, "7D", "7♦")
        )
        val extra7 = card(104, "CLUBS", 7, "7C", "7♣")
        val filler = card(105, "SPADES", 13, "KS", "K♠")
        val otherHand = listOf(
            card(201, "HEARTS", 2, "2H", "2♥"),
            card(202, "CLUBS", 4, "4C", "4♣")
        )
        var state = RummyDealState(
            ruleset = rs,
            seatCount = 2,
            hands = mapOf(0 to (set7s + extra7 + filler), 1 to otherHand),
            stock = listOf(card(301, "DIAMONDS", 9, "9D", "9♦")),
            discardPile = listOf(card(302, "CLUBS", 3, "3C", "3♣")),
            activeSeatIndex = 0,
            hasDrawnThisTurn = true
        )

        // Lay down valid 3-card Set onto table
        state = RummyMeldingEngine.meldCards(state, 0, set7s)
        assertEquals(1, state.tableMelds.size)
        assertEquals(3, state.tableMelds.first().second.cards.size)
        assertEquals(2, state.hands.getValue(0).size)

        // Detect and execute lay-off of 7♣ onto the 7s table meld
        val targets = RummyMeldingEngine.findLayOffTargets(state, 0)
        assertTrue("7♣ must be detected as a valid lay-off", targets.any { it.first.id == extra7.id && it.second == 0 })
        state = RummyMeldingEngine.layOffCard(state, 0, extra7, meldIndex = 0)
        assertEquals("Table meld should grow from 3 to 4 cards", 4, state.tableMelds.first().second.cards.size)
        assertEquals(1, state.hands.getValue(0).size)
    }

    @Test
    fun partnershipScoresCribbageCribRevealAndTargetMatchVictory() {
        // 1. Spades 4p partnership header & target score
        val spades = requireNotNull(registry.getPreset("spades"))
        val pSeats = (0 until 4).map { Seat(it, "s$it", if (it == 0) "You" else "🤖 Bot$it", isAi = it > 0) }
        val spadesCtrl = TableMatchController("spades-team", spades, spades.defaultRuleset, PlayMode.SOLO_AI, pSeats, Random(5))
        val spadesSnap = spadesCtrl.snapshot(0)
        assertEquals(2, spadesSnap.partnershipScores.size)
        assertTrue(spadesSnap.partnershipScores[0].first.startsWith("Team A"))
        assertTrue(spadesSnap.partnershipScores[1].first.startsWith("Team B"))
        assertEquals(500, spadesSnap.matchTargetScore)

        // 2. Cribbage 121-point peg track & visual Crib reveal in DealSummary.extraCards
        val cribbage = requireNotNull(registry.getPreset("cribbage"))
        val cribSeats = listOf(
            Seat(0, "b0", "🤖 Pegger", isAi = true),
            Seat(1, "b1", "🤖 Muggins", isAi = true)
        )
        val cribCtrl = TableMatchController("crib-test", cribbage, cribbage.defaultRuleset, PlayMode.SOLO_AI, cribSeats, Random(11))
        assertEquals(121, cribCtrl.snapshot(0).cribbageTargetScore)
        var steps = 0
        while (!cribCtrl.isDealComplete() && steps++ < 400) {
            assertTrue(cribCtrl.stepAiTurnIfNeeded())
        }
        assertTrue(cribCtrl.isDealComplete())
        val cribSummary = requireNotNull(cribCtrl.snapshot(0).lastDealSummary)
        assertEquals("Cribbage DealSummary must reveal all 4 Crib cards", 4, cribSummary.extraCards.size)
        assertTrue("extraCardsLabel must identify the Crib", cribSummary.extraCardsLabel?.contains("Crib") == true)

        // 3. Target-score Match Victory & reset on NEXT_DEAL (Truco target = 30)
        val truco = requireNotNull(registry.getPreset("truco"))
        val trucoSeats = (0 until 2).map { Seat(it, "t$it", "🤖 T$it", isAi = true) }
        val trucoCtrl = TableMatchController("truco-match", truco, truco.defaultRuleset, PlayMode.SOLO_AI, trucoSeats, Random(33))
        var deals = 0
        while (trucoCtrl.snapshot(0).matchWinnerHeadline == null && deals < 120) {
            var guard = 0
            while (!trucoCtrl.isDealComplete() && guard++ < 100) {
                assertTrue(trucoCtrl.stepAiTurnIfNeeded())
            }
            if (trucoCtrl.snapshot(0).matchWinnerHeadline != null) break
            assertTrue(trucoCtrl.triggerAction(0, "NEXT_DEAL"))
            deals++
        }
        val winSnap = trucoCtrl.snapshot(0)
        assertNotNull("Truco must declare Match Victory when reaching 30 points", winSnap.matchWinnerHeadline)
        assertTrue(winSnap.matchWinnerHeadline!!.contains("Match Victory"))
        assertTrue("NEXT_DEAL after Match Victory resets scores for fresh match", trucoCtrl.triggerAction(0, "NEXT_DEAL"))
        assertNull(trucoCtrl.snapshot(0).matchWinnerHeadline)
        assertTrue("Scores should reset to 0 on new match", trucoCtrl.cumulativeScores.values.all { it == 0 })
    }

    @Test
    fun mixedHumanAndAiPassAndPlayTableCompletesWithPrivacyHandoffOnlyForHumans() {
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val mixedSeats = listOf(
            Seat(0, "h0", "Alice", isAi = false),
            Seat(1, "h1", "Bob", isAi = false),
            Seat(2, "b2", "🤖 Nova", isAi = true, aiDifficultyTier = 6),
            Seat(3, "b3", "🤖 Atlas", isAi = true, aiDifficultyTier = 6)
        )
        val ctrl = TableMatchController("mixed-pnp", hearts, hearts.defaultRuleset, PlayMode.PASS_AND_PLAY, mixedSeats, Random(88))

        var handoffsSeen = 0
        var steps = 0
        while (!ctrl.isDealComplete() && steps < 400) {
            steps++
            val snap = ctrl.snapshot()
            val handoffSeat = snap.awaitingPrivacyHandoffForSeat
            if (handoffSeat != null) {
                assertFalse("Privacy handoff must NEVER prompt for a Bot seat", mixedSeats[handoffSeat].isAi)
                ctrl.confirmPassAndPlayHandoff()
                assertNull("Confirming must clear the pending handoff", ctrl.snapshot().awaitingPrivacyHandoffForSeat)
                handoffsSeen++
                continue
            }
            val active = snap.activeSeatIndex
            if (mixedSeats[active].isAi) {
                assertTrue(ctrl.stepAiTurnIfNeeded())
            } else {
                val activeSnap = ctrl.snapshot(defaultViewerSeat = active)
                if (activeSnap.phase == TablePhase.PASSING) {
                    assertTrue(ctrl.playSelectedCards(active, activeSnap.handCards.take(3)))
                } else {
                    val legal = activeSnap.handCards.first { activeSnap.legalCardIds.isEmpty() || it.id in activeSnap.legalCardIds }
                    assertTrue(ctrl.playSelectedCards(active, listOf(legal)))
                }
            }
        }
        assertTrue("Mixed Human + AI Pass-and-Play deal must complete cleanly", ctrl.isDealComplete())
        assertTrue("Expected privacy handoffs between the 2 human players", handoffsSeen > 0)
    }

    @Test
    fun mixedConnectionTableNeverShowsARemotePlayersHandOnTheHubScreen() {
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val seats = listOf(
            Seat(0, "h0", "Ana", isAi = false),
            Seat(1, "h1", "Ben", isAi = false),
            Seat(2, "r2", "Dee (remote)", isAi = false),
            Seat(3, "b3", "🤖 Atlas", isAi = true, aiDifficultyTier = 6)
        )
        val hub = TableMatchController("mixed-conn", hearts, hearts.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(91))
        hub.screenSharingSeats = setOf(0, 1)

        var handoffs = 0
        var steps = 0
        while (!hub.isDealComplete() && steps < 400) {
            steps++
            val snap = hub.snapshot()
            assertTrue("Hub screen must only ever show a Local Seat's hand", snap.viewingSeatIndex in setOf(0, 1))
            val remoteHandIds = hub.snapshot(defaultViewerSeat = 2, forceViewerSeat = true).handCards.map { it.id }.toSet()
            val handoffSeat = snap.awaitingPrivacyHandoffForSeat
            if (handoffSeat != null) {
                assertTrue("Handoffs only between Local Seats", handoffSeat in setOf(0, 1))
                assertTrue("Hub must redact handCards while awaiting privacy handoff", snap.handCards.isEmpty())
                hub.confirmPassAndPlayHandoff()
                handoffs++
                continue
            }
            val expectedLocalHand = hub.snapshot(defaultViewerSeat = snap.viewingSeatIndex, forceViewerSeat = true).handCards
            assertEquals(
                "Hub snapshot handCards must match the reported Local Seat ${snap.viewingSeatIndex}",
                expectedLocalHand.map { it.id },
                snap.handCards.map { it.id }
            )
            assertTrue(
                "Hub snapshot must never expose remote Seat 2's cards",
                snap.handCards.none { it.id in remoteHandIds }
            )
            val active = snap.activeSeatIndex
            if (seats[active].isAi) {
                assertTrue(hub.stepAiTurnIfNeeded())
            } else {
                // Remote Seat 2's moves arrive over the network; the Hub applies them like any other.
                val seatSnap = hub.snapshot(defaultViewerSeat = active, forceViewerSeat = true)
                val cards = if (seatSnap.phase == TablePhase.PASSING) seatSnap.handCards.take(3)
                else listOf(seatSnap.handCards.first { seatSnap.legalCardIds.isEmpty() || it.id in seatSnap.legalCardIds })
                assertTrue(hub.applySerializedAction("PLAY:$active:${cards.joinToString(",") { it.id.toString() }}"))
            }
        }
        assertTrue(hub.isDealComplete())
        assertTrue("Ana and Ben still hand the screen to each other", handoffs > 0)
    }

    @Test
    fun aSeatThatMovesOntoATableOnlyScreenWaitsForItsHandoff() {
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val seats = listOf(
            Seat(0, "r0", "Ana (remote)", isAi = false),
            Seat(1, "r1", "Ben (remote)", isAi = false),
            Seat(2, "r2", "Cy (remote)", isAi = false),
            Seat(3, "b3", "🤖 Atlas", isAi = true, aiDifficultyTier = 3)
        )
        val hub = TableMatchController("onto-screen", hearts, hearts.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(11))
        hub.screenSharingSeats = emptySet()
        assertTrue(hub.snapshot().handCards.isEmpty())
        // Ben switches to Pass-and-Play on this screen, which had no Local Seat.
        hub.screenSharingSeats = setOf(1)
        val waiting = hub.snapshot()
        assertEquals("Ben confirms the handoff first", 1, waiting.awaitingPrivacyHandoffForSeat)
        assertTrue("Ben's hand stays hidden until then", waiting.handCards.isEmpty())
        hub.confirmPassAndPlayHandoff()
        assertEquals(13, hub.snapshot().handCards.size)
    }

    @Test
    fun aTableOnlyScreenDoesNotNameAnyHandInItsBanner() {
        val cuckoo = requireNotNull(registry.getPreset("cuckoo"))
        val seats = listOf(
            Seat(0, "r0", "Ana (remote)", isAi = false),
            Seat(1, "r1", "Ben (remote)", isAi = false),
            Seat(2, "b2", "🤖 Atlas", isAi = true, aiDifficultyTier = 3)
        )
        val hub = TableMatchController("table-only", cuckoo, cuckoo.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(7))
        hub.screenSharingSeats = emptySet()
        val tableView = hub.snapshot()
        assertTrue(tableView.isSpectatorView)
        assertTrue(tableView.handCards.isEmpty())
        for (seat in seats.indices) {
            val card = hub.snapshot(defaultViewerSeat = seat, forceViewerSeat = true).handCards.single()
            assertFalse(
                "Seat $seat's card must not show on a screen with no Local Seat",
                tableView.statusBanner.contains(card.displayName)
            )
        }
        // The Player on turn still sees which card they keep or swap.
        val onTurn = hub.snapshot().activeSeatIndex
        val own = hub.snapshot(defaultViewerSeat = onTurn, forceViewerSeat = true)
        val label = com.cardgames.core.games.GameText.cardLabel(own.handCards.single())
        assertTrue(own.actionButtons.any { it.label.contains(label) })
        assertTrue(tableView.actionButtons.none { it.label.contains(label) })
    }

    @Test
    fun rebuildingTheTableKeepsTheHandOnShowAndAsksForAHandoff() {
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val seats = listOf(
            Seat(0, "h0", "Ana", isAi = false),
            Seat(1, "h1", "Ben", isAi = false),
            Seat(2, "r2", "Cy (remote)", isAi = false),
            Seat(3, "r3", "Dee (remote)", isAi = false)
        )
        val hub = TableMatchController("rebuild-view", hearts, hearts.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(5))
        hub.screenSharingSeats = setOf(0, 1)

        fun playFor(seat: Int) {
            val snap = hub.snapshot(defaultViewerSeat = seat, forceViewerSeat = true)
            val cards = if (snap.phase == TablePhase.PASSING) snap.handCards.take(3)
            else listOf(snap.handCards.first { snap.legalCardIds.isEmpty() || it.id in snap.legalCardIds })
            assertTrue(hub.applySerializedAction("PLAY:$seat:${cards.joinToString(",") { it.id.toString() }}"))
        }

        // Play until Ben (Seat 1) was the last hand shown and remote Seat 3 is on turn.
        var steps = 0
        while (steps++ < 300 && !hub.isDealComplete()) {
            val snap = hub.snapshot()
            if (snap.awaitingPrivacyHandoffForSeat != null) { hub.confirmPassAndPlayHandoff(); continue }
            if (snap.activeSeatIndex == 3 && snap.viewingSeatIndex == 1 && snap.phase != TablePhase.PASSING) break
            playFor(snap.activeSeatIndex)
        }
        val before = hub.snapshot()
        assertEquals(3, before.activeSeatIndex)
        assertEquals(1, before.viewingSeatIndex)

        // Ben moves to his own device: the table is rebuilt with only Ana on this screen.
        val rebuilt = TableMatchController.fromResyncState(hub.exportResyncState(), hearts, PlayMode.PASS_AND_PLAY)
        rebuilt.continueScreenViewFrom(hub, setOf(0))
        val after = rebuilt.snapshot()
        assertEquals("Ana confirms before her hand appears", 0, after.awaitingPrivacyHandoffForSeat)
        assertTrue(after.handCards.isEmpty())
    }

    @Test
    fun aTurnCodeReplyGoesInWholeOrNotAtAll() {
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val seats = (0 until 4).map { Seat(it, "p$it", "P$it", isAi = false) }
        val hub = TableMatchController("atomic", hearts, hearts.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(11))
        fun moveFor(c: TableMatchController): String {
            val seat = c.snapshot().activeSeatIndex
            val snap = c.snapshot(defaultViewerSeat = seat, forceViewerSeat = true)
            val cards = if (snap.phase == TablePhase.PASSING) snap.handCards.take(3)
            else listOf(snap.handCards.first { snap.legalCardIds.isEmpty() || it.id in snap.legalCardIds })
            return "PLAY:$seat:${cards.joinToString(",") { it.id.toString() }}"
        }
        val before = hub.exportResyncState()
        val good = moveFor(hub)
        val seat = good.split(":")[1]

        // A good move followed by a bad one: nothing goes in.
        val rejected = TableMatchController.applyAllOrNothing(hub, listOf(good, "PLAY:$seat:99999"))
        assertFalse(rejected.applied)
        assertSame(hub, rejected.controller)
        assertEquals(before, hub.exportResyncState())

        // The good move alone goes in.
        val accepted = TableMatchController.applyAllOrNothing(hub, listOf(good))
        assertTrue(accepted.applied)
        assertSame(hub, accepted.controller)
        assertEquals(before.actionHistory + good, hub.exportResyncState().actionHistory)
    }

    @Test
    fun aGuestCanStartTheNextDealOnlyFromWhereTheLastOneEnded() {
        val gate = RemoteMoveGate
        val hearts = requireNotNull(registry.getPreset("hearts"))
        val seats = (0 until 4).map { Seat(it, "p$it", "P$it", isAi = it != 1) }
        val hub = TableMatchController("next-deal", hearts, hearts.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, Random(3))
        fun position() = gate.sequenceOf(hub.dealNumber, hub.currentActionHistory().size)

        // While the Deal is in progress, a guest's NEXT_DEAL is ignored, at any position.
        assertEquals(RemoteMoveGate.Verdict.IGNORE, gate.check(hub, 1, "ACT:1:NEXT_DEAL:42", position()))

        var steps = 0
        while (!hub.isDealComplete() && steps++ < 600) {
            if (!hub.stepAiTurnIfNeeded()) hub.autoPlayForTimeout(hub.snapshot().activeSeatIndex)
        }
        assertTrue(hub.isDealComplete())
        val endedAt = position()

        // A request from an older position is stale: the guest gets the table again instead.
        assertEquals(RemoteMoveGate.Verdict.RESYNC, gate.check(hub, 1, "ACT:1:NEXT_DEAL:42", endedAt - 1))
        // Another Seat's request, or one dressed up as another Seat's, is ignored.
        assertEquals(RemoteMoveGate.Verdict.IGNORE, gate.check(hub, 1, "ACT:2:NEXT_DEAL:42", endedAt))
        // From where the Deal ended, it goes through.
        assertEquals(RemoteMoveGate.Verdict.APPLY, gate.check(hub, 1, "ACT:1:NEXT_DEAL:42", endedAt))
        assertTrue(hub.applySerializedAction("ACT:1:NEXT_DEAL:42"))
        assertEquals(2, hub.dealNumber)
        // Replaying that same request now targets an old position.
        assertEquals(RemoteMoveGate.Verdict.IGNORE, gate.check(hub, 1, "ACT:1:NEXT_DEAL:42", endedAt))
    }
}
