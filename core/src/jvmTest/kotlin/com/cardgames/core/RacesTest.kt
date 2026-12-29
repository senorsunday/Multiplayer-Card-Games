package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.RemoteMoveGate
import com.cardgames.core.multiplayer.RemoteMoveGate.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Games where everybody plays at once: nobody else's move may undo or refuse what a Player is doing. */
class RacesTest {
    private val presets = DefaultFamilyRegistry.create().allPresets().associateBy { it.id }

    private fun table(id: String, seed: Long, people: Int = 1): TableMatchController {
        val preset = presets.getValue(id)
        val seats = (0 until 3.coerceIn(preset.minPlayers, preset.maxPlayers))
            .map { Seat(it, "seat-$it", "Player $it", isAi = it >= people, playChips = preset.defaultRuleset.startingPlayChips) }
        return TableMatchController("m$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
    }

    private fun TableMatchController.choices(seat: Int) =
        snapshot(seat, forceViewerSeat = true).actionButtons.map { it.id }.takeIf { TableMatchController.GAME_PICK_CANCEL in it }

    /** Plays single cards for Seat 0, with the AIs moving in between, until one leaves it a choice. */
    private fun openChoice(table: TableMatchController): List<String>? {
        repeat(60) {
            if (table.isDealComplete()) return null
            val view = table.snapshot(0)
            for (card in view.handCards.filter { it.id in view.legalCardIds }) {
                table.playSelectedCards(0, listOf(card))
                table.choices(0)?.let { return it }
                if (table.currentActionHistory().lastOrNull()?.startsWith("PLAY:0") == true) break
            }
            view.actionButtons.firstOrNull { it.id == "FLIP" }?.let { table.triggerAction(0, it.id) }
            table.stepAiTurnIfNeeded()
        }
        return null
    }

    @Test
    fun `a choice stays open while the AI players go on`() {
        for (id in listOf("nertz", "racing-demon")) {
            val (table, choices) = (1L..40L).firstNotNullOf { seed ->
                val table = table(id, seed)
                openChoice(table)?.takeIf { !table.isDealComplete() }?.let { table to it }
            }
            assertTrue(id, table.stepAiTurnIfNeeded())
            // One way can close (the foundation moved on), but a card's own column is still there.
            val left = table.choices(0)
            assertTrue("$id: $choices became $left", left != null && choices.containsAll(left))
            assertTrue(id, table.triggerAction(0, left!!.first { it != TableMatchController.GAME_PICK_CANCEL }))
            assertEquals(id, null, table.choices(0))
        }
    }

    @Test
    fun `swapping in a packet race takes longer than one AI move`() {
        val table = table("four-of-a-kind-dash", 5)
        assertTrue(table.triggerAction(0, "OPEN:0"))
        assertTrue(table.playSelectedCards(0, table.snapshot(0).handCards.take(1)))
        repeat(3) { assertTrue(table.stepAiTurnIfNeeded()) }
        val swap = table.choices(0)!!.first { it.startsWith("SWAP") }
        assertTrue(table.triggerAction(0, swap))
    }

    @Test
    fun `two people can each have a choice open`() {
        val table = table("four-of-a-kind-dash", 5, people = 2)
        for (seat in 0..1) {
            assertTrue(table.triggerAction(seat, "OPEN:0"))
            assertTrue(table.playSelectedCards(seat, table.snapshot(seat, forceViewerSeat = true).handCards.take(1)))
        }
        for (seat in 0..1) assertTrue("seat $seat", table.choices(seat) != null)
    }

    @Test
    fun `a guest's move counts though others moved while it travelled`() {
        for (id in listOf("poker-squares", "my-ship-sails", "nertz", "four-of-a-kind-dash", "commodity-pit")) {
            val hub = table(id, 7, people = 2)
            val sent = RemoteMoveGate.sequenceOf(hub.dealNumber, hub.currentActionCount())
            val view = hub.snapshot(1, forceViewerSeat = true)
            val move = view.actionButtons.firstOrNull()?.let { "ACT:1:${it.id}" }
                ?: "PLAY:1:${view.handCards.first { it.id in view.legalCardIds }.id}"
            val mine = hub.snapshot(0, forceViewerSeat = true)
            val first = mine.actionButtons.firstOrNull()
            assertTrue(id, if (first != null) hub.triggerAction(0, first.id) else hub.playSelectedCards(0, mine.handCards.filter { it.id in mine.legalCardIds }.take(1)))
            assertEquals(id, Verdict.APPLY, RemoteMoveGate.check(hub, 1, move, sent))
            assertTrue(id, hub.applySerializedAction(move))
            // The same message again is not a second move.
            assertEquals(id, Verdict.RESYNC, RemoteMoveGate.check(hub, 1, move, sent))
        }
    }

    @Test
    fun `a late move still needs a fresh table where turns or the last card matter`() {
        for (id in listOf("hearts", "egyptian-ratscrew", "irish-snap", "cheat")) {
            val hub = table(id, 7, people = 1)
            val sent = RemoteMoveGate.sequenceOf(hub.dealNumber, hub.currentActionCount())
            while (hub.currentActionCount() == 0) if (!hub.stepAiTurnIfNeeded()) hub.autoPlayForTimeout(0)
            assertFalse(id, RemoteMoveGate.check(hub, 2, "ACT:2:SLAP", sent) == Verdict.APPLY)
        }
    }
}
