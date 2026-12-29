package com.cardgames.core.games

import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo while a card waits for its follow-up choice, such as a wild card's suit or an Ace's value, takes back only that card. */
class UndoOpenChoiceTest {
    private val registry = DefaultFamilyRegistry.create()
    private val gameField = TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }

    private fun table(p: PresetMetadata, seed: Long, players: Int = maxOf(2, p.minPlayers)) = TableMatchController(
        "undo", p, p.defaultRuleset, PlayMode.SOLO_AI,
        (0 until players).map { Seat(it, "p$it", "P$it", isAi = it > 0, playChips = p.defaultRuleset.startingPlayChips) },
        explicitInitialSeed = seed
    )

    /** What the Player sees of the Deal, and the moves made in it. Copied, because a snapshot's hand can change with the next move. */
    private fun TableMatchController.position(): List<Any> = snapshot().let { s ->
        listOf(s.activeSeatIndex, s.handCards.map { it.id }, s.tableCards.map { it.id }, s.actionButtons.map { it.label }, currentActionHistory())
    }

    /** Selections the Player could make now, those that fit several moves first: the table then asks which one is meant. */
    private fun TableMatchController.selections(): List<List<Card>> {
        val g = gameField.get(this) as TableGame?
            ?: return snapshot().let { s -> s.handCards.filter { it.id in s.legalCardIds }.map { listOf(it) } }
        if (!g.mayAct(0)) return emptyList()
        return g.options(0).map { it.cards }.filter { it.isNotEmpty() }.sortedByDescending { g.match(0, it).size > 1 }
    }

    /** Runs [atTurn] at each of the Player's turns, playing on after it, until it returns false or the Deal ends. */
    private fun TableMatchController.eachTurn(limit: Int, atTurn: () -> Boolean) {
        var turns = 0
        repeat(600) {
            if (isDealComplete()) return
            if (snapshot().activeSeatIndex != 0) {
                if (!stepAiTurnIfNeeded()) return
            } else {
                if (!atTurn() || ++turns >= limit || !autoPlayForTimeout(0)) return
            }
        }
    }

    @Test
    fun undoBeforeGivingACardItsValueInNinetyNineKeepsTheMoveBefore() {
        val p = registry.getPreset("ninety-nine")!!
        var first = 0
        var later = 0
        for (seed in 1L..40L) {
            val t = table(p, seed)
            t.eachTurn(limit = 10) {
                val before = t.position()
                val s = t.snapshot()
                s.handCards.firstOrNull { it.id in s.legalCardIds && (it.rank == 10 || it.rank == 14) }?.let { card ->
                    assertTrue(t.playSelectedCards(0, listOf(card)))
                    assertEquals("The table asks for the value", 0, t.pendingChoiceSeatIndex())
                    assertTrue("The card can be taken back, also as the first move of a Deal", t.snapshot().canUndo)
                    assertTrue(t.undoLastHumanMove())
                    assertNull(t.pendingChoiceSeatIndex())
                    assertEquals("Only the card goes back", before, t.position())
                    assertEquals(s.canUndo, t.snapshot().canUndo)
                    if (s.canUndo) later++ else first++
                }
                true
            }
        }
        assertTrue("$first first moves and $later later ones", first > 0 && later > 0)
    }

    @Test
    fun undoBeforeNamingAWildCardsSuitKeepsTheMoveBefore() {
        var asked = 0
        for (seed in 1L..40L) {
            val t = table(registry.getPreset("crazy-eights")!!, seed)
            t.eachTurn(limit = 20) {
                val before = t.position()
                val s = t.snapshot()
                val eight = s.handCards.firstOrNull { it.rank == 8 && it.id in s.legalCardIds } ?: return@eachTurn true
                assertTrue(t.playSelectedCards(0, listOf(eight)))
                if (t.snapshot().actionButtons.none { it.id.startsWith("SUIT:") }) return@eachTurn false
                asked++
                assertTrue(t.undoLastHumanMove())
                assertEquals("Only the eight goes back", before, t.position())
                assertFalse(t.snapshot().actionButtons.any { it.id.startsWith("SUIT:") })
                true
            }
        }
        assertTrue("$asked eights waited for a suit", asked >= 20)
    }

    @Test
    fun undoTakesBackExactlyOneSelectionInEveryGame() {
        val asked = (registry.allPresets() + GameBuilder.kinds).parallelStream().map { p ->
            var choices = 0
            val t = table(p, seed = 7L)
            t.eachTurn(limit = 12) {
                val before = t.position()
                val cards = t.selections().firstOrNull() ?: return@eachTurn true
                if (!t.playSelectedCards(0, cards)) return@eachTurn true
                if (t.isDealComplete()) return@eachTurn false
                if (t.pendingChoiceSeatIndex() == 0) choices++
                assertTrue("${p.id} can take back ${cards.map { it.code }}", t.undoLastHumanMove())
                assertEquals("${p.id} after taking back ${cards.map { it.code }}", before, t.position())
                true
            }
            choices
        }.toList()
        assertTrue("${asked.count { it > 0 }} games left a choice open", asked.count { it > 0 } >= 25)
    }

    @Test
    fun undoAfterCancelTakesBackTheMoveBeforeTheChoice() {
        val games = listOf("royal-casino" to 2, "hanafuda-koi-koi" to 2, "go-fish" to 3).filter { (id, players) ->
            var undone = 0
            for (seed in 1L..40L) {
                val t = table(registry.getPreset(id)!!, seed, players)
                var lastTurn: List<Any>? = null
                t.eachTurn(limit = 12) {
                    val g = gameField.get(t) as TableGame?
                    val start = t.position()
                    val rank = t.snapshot().actionButtons.firstOrNull { it.id.startsWith("GF_RANK:") }
                    val cards = if (g == null) null else t.selections().firstOrNull { g.match(0, it).size > 1 }
                    if (t.canUndoLastHumanMove() && (rank != null || cards != null)) {
                        assertTrue(if (cards != null) t.playSelectedCards(0, cards) else t.triggerAction(0, rank!!.id))
                        // With one Player left to ask, Go Fish asks them without a choice.
                        val cancel = t.snapshot().actionButtons.firstOrNull { it.id == TableMatchController.GAME_PICK_CANCEL || it.id == "GF_CANCEL" }
                            ?: return@eachTurn false
                        assertTrue(t.triggerAction(0, cancel.id))
                        assertTrue(t.undoLastHumanMove())
                        assertEquals("$id: Undo takes back the move before", lastTurn, t.position())
                        undone++
                        return@eachTurn false
                    }
                    lastTurn = start
                    true
                }
            }
            undone > 0
        }
        assertEquals(listOf("royal-casino", "hanafuda-koi-koi", "go-fish"), games.map { it.first })
    }

    @Test
    fun cancellingTheFirstChoiceOfADealLeavesNothingToUndo() {
        val t = table(registry.getPreset("go-fish")!!, 1, players = 3)
        while (t.snapshot().activeSeatIndex != 0) assertTrue(t.stepAiTurnIfNeeded())
        assertFalse(t.canUndoLastHumanMove())
        assertTrue(t.triggerAction(0, t.snapshot().actionButtons.first { it.id.startsWith("GF_RANK:") }.id))
        assertTrue(t.snapshot().actionButtons.any { it.id == "GF_CANCEL" })
        assertTrue(t.triggerAction(0, "GF_CANCEL"))
        assertFalse(t.canUndoLastHumanMove())
    }
}
