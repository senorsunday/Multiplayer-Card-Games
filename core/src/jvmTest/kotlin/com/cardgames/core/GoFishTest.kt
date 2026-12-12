package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.GoFishSubEngine
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.MessageTurnCodec
import com.cardgames.core.crypto.Ed25519
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class GoFishTest {
    private val registry = DefaultFamilyRegistry.create()
    private val preset = registry.getPreset("go-fish")!!

    private fun card(id: Int, rank: Int, suit: String = "SPADES") =
        Card(id, "french-52", 0, suit, rank, "${suit.first()}$rank", "$rank of $suit")

    private fun deck(): List<Card> {
        val suits = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")
        var id = 0
        return (2..14).flatMap { r -> suits.map { s -> card(id++, r, s) } }
    }

    private fun name(seat: Int) = "P$seat"

    @Test
    fun goFishHasItsOwnHouseRules() {
        val keys = preset.houseRuleSpecs.map { it.key }
        assertEquals(listOf(GoFishSubEngine.NO_BLUFF_RULE, GoFishSubEngine.TWO_CARD_BOOKS_RULE), keys)
        assertEquals("true", preset.defaultRuleset.houseRules[GoFishSubEngine.NO_BLUFF_RULE])
        assertEquals("false", preset.defaultRuleset.houseRules[GoFishSubEngine.TWO_CARD_BOOKS_RULE])
    }

    @Test
    fun noBluffLimitsAsksToHeldRanks() {
        val shuffled = deck().shuffled(kotlin.random.Random(3))
        val strict = GoFishSubEngine.createDeal(preset.defaultRuleset, 3, shuffled)
        val held = strict.hands.getValue(strict.activeSeatIndex).map { it.rank }.toSet()
        assertEquals(held, GoFishSubEngine.askableRanks(strict, strict.activeSeatIndex).toSet())
        val missing = (2..14).first { it !in held }
        assertThrows(IllegalArgumentException::class.java) {
            GoFishSubEngine.chooseRank(strict, strict.activeSeatIndex, missing, ::name)
        }

        val bluffRules = preset.defaultRuleset.withHouseRule(GoFishSubEngine.NO_BLUFF_RULE, "false")
        val loose = GoFishSubEngine.createDeal(bluffRules, 3, shuffled)
        assertTrue(missing in GoFishSubEngine.askableRanks(loose, loose.activeSeatIndex))
        val picked = GoFishSubEngine.chooseRank(loose, loose.activeSeatIndex, missing, ::name)
        assertEquals(missing, picked.pendingRank)
    }

    @Test
    fun askingTransfersEveryCardAndBooksFour() {
        // Each seat holds two 7s: one ask must move both cards to make the book, and seat 0 goes again.
        val cards = deck()
        val sevens = cards.filter { it.rank == 7 }
        val rest = cards.filter { it.rank != 7 }
        val shuffled = listOf(sevens[0], sevens[2], sevens[1], sevens[3], rest[0], rest[1]) + rest.drop(2)
        val ruleset = preset.defaultRuleset.withHouseRule("initialHandSize", "3")
        val st = GoFishSubEngine.createDeal(ruleset, 2, shuffled)
        assertEquals(2, st.hands.getValue(0).count { it.rank == 7 })
        assertEquals(2, st.hands.getValue(1).count { it.rank == 7 })
        val after = GoFishSubEngine.chooseRank(st, 0, 7, ::name)
        assertEquals(listOf(7), after.books.getValue(0))
        assertEquals(0, after.activeSeatIndex)
        assertFalse(after.hands.getValue(1).any { it.rank == 7 })
    }

    @Test
    fun twoCardBooksLayDownPairs() {
        val rules = preset.defaultRuleset.withHouseRule(GoFishSubEngine.TWO_CARD_BOOKS_RULE, "true")
        val st = GoFishSubEngine.createDeal(rules, 2, deck().shuffled(kotlin.random.Random(9)))
        for (s in 0..1) {
            val hand = st.hands.getValue(s)
            assertEquals("no pairs left in hand", hand.size, hand.map { it.rank }.toSet().size)
        }
        assertTrue(st.books.values.sumOf { it.size } > 0)
    }

    @Test
    fun aiPlaysWholeMatchesWithEveryRuleCombination() {
        for (noBluff in listOf("true", "false")) for (pairs in listOf("true", "false")) for (n in listOf(2, 3, 5)) {
            val rules = preset.defaultRuleset
                .withHouseRule(GoFishSubEngine.NO_BLUFF_RULE, noBluff)
                .withHouseRule(GoFishSubEngine.TWO_CARD_BOOKS_RULE, pairs)
            val seats = (0 until n).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
            val c = TableMatchController("m-gf", preset, rules, PlayMode.SOLO_AI, seats, explicitInitialSeed = 42L + n)
            var steps = 0
            while (!c.snapshot().dealComplete && steps < 2000) {
                val snapBefore = c.snapshot()
                assertTrue("AI must always find a move ($noBluff/$pairs/$n) at ${snapBefore.activeSeatIndex}: ${snapBefore.statusBanner} log=${snapBefore.recentLog.takeLast(3)}", c.stepAiTurnIfNeeded())
                steps++
            }
            assertTrue("deal finishes ($noBluff/$pairs/$n)", c.snapshot().dealComplete)
            val bookSize = if (pairs == "true") 2 else 4
            assertEquals(52 / bookSize, c.snapshot().cumulativeScores.values.sum())
        }
    }

    @Test
    fun scoreShowsBooksAsTheyAreMadeAndEveryoneSeesCardCounts() {
        val seats = (0 until 4).map { Seat(it, "ai-$it", "Bot $it", isAi = true) }
        val c = TableMatchController("m-gf-score", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = 77L)
        var steps = 0
        var sawLiveBook = false
        while (!c.snapshot().dealComplete && steps < 2000) {
            val snap = c.snapshot()
            val st = c.snapshot(defaultViewerSeat = 0)
            // Each seat's hand size is public, and the shown score is exactly its books so far.
            for (seat in 0 until 4) {
                assertEquals(c.snapshot(defaultViewerSeat = seat, forceViewerSeat = true).handCards.size, snap.seatHandCounts[seat])
                val books = st.visibleSeatCards.first { it.seatIndex == seat }
                val live = snap.liveDealScores[seat] ?: 0
                assertTrue("seat $seat note '${books.statusNote}' shows $live books", books.statusNote!!.contains("Books: $live"))
                if (live > 0) sawLiveBook = true
            }
            assertTrue(c.stepAiTurnIfNeeded())
            steps++
        }
        assertTrue("books count before the deal ends", sawLiveBook)
        val end = c.snapshot()
        assertTrue("no double counting once the deal is scored", end.liveDealScores.isEmpty())
        assertEquals(13, end.cumulativeScores.values.sum())
    }

    @Test
    fun humanFlowUsesRankThenSeatButtonsAndReplaysFromTurnCode() {
        val host = Ed25519.createProfile("Host")
        val seats = listOf(Seat(0, host.publicKeyHex, "Host"), Seat(1, "b", "Bob"), Seat(2, "c", "Cy"))
        val c = TableMatchController("m-gf2", preset, preset.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, explicitInitialSeed = 7L)
        val snap = c.snapshot(defaultViewerSeat = 0, forceViewerSeat = true)
        val rankButton = snap.actionButtons.first { it.id.startsWith("GF_RANK:") }
        assertTrue(c.triggerAction(0, rankButton.id))
        val askSnap = c.snapshot(defaultViewerSeat = 0, forceViewerSeat = true)
        val askButtons = askSnap.actionButtons.filter { it.id.startsWith("GF_ASK:") }
        assertEquals(2, askButtons.size)
        assertTrue(c.triggerAction(0, askButtons.first().id))

        // Bob's turn code shows Bob's own hand and whose turn it is.
        val packet = MessageTurnCodec.createViewPacket(com.cardgames.core.multiplayer.SeatViews.forSeat(c, 1), preset.id, host, 1)
        val restored = com.cardgames.core.multiplayer.SeatViews.guestTable(
            null, MessageTurnCodec.decode(MessageTurnCodec.encode(packet)).seatView()!!, PlayMode.SMS_MMS_RCS
        )
        assertEquals(c.snapshot(defaultViewerSeat = 1, forceViewerSeat = true).handCards, restored.snapshot().handCards)
        assertEquals(c.snapshot().activeSeatIndex, restored.snapshot().activeSeatIndex)
    }

    @Test
    fun aOneSuitDeckStillEnds() {
        // Thirteen unique ranks: no book can ever form, so the deal must end once the stock is gone.
        val oneSuit = (2..14).mapIndexed { i, r -> card(i, r) }.shuffled(kotlin.random.Random(5))
        var st = GoFishSubEngine.createDeal(preset.defaultRuleset, 2, oneSuit)
        assertEquals(2, st.bookSize)
        var steps = 0
        while (!st.isDealComplete && steps++ < 200) {
            val seat = st.activeSeatIndex
            val choice = GoFishSubEngine.chooseAiAsk(st, seat, 1, kotlin.random.Random(steps))
            st = if (choice == null) {
                GoFishSubEngine.fishWithoutAsking(st, seat, ::name)
            } else {
                GoFishSubEngine.ask(st, seat, choice.second, choice.first, ::name)
            }
        }
        assertTrue("deal never ended", st.isDealComplete)
        assertTrue(st.stock.isEmpty())
    }

    @Test
    fun twoSuitDecksUsePairsAsBooks() {
        val twoSuits = (2..14).flatMap { r -> listOf(card(r * 2, r), card(r * 2 + 1, r, "HEARTS")) }
        assertEquals(2, GoFishSubEngine.createDeal(preset.defaultRuleset, 2, twoSuits).bookSize)
        assertEquals(4, GoFishSubEngine.createDeal(preset.defaultRuleset, 2, deck()).bookSize)
    }
}
