package com.cardgames.core.games

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The buttons and cards a table shows: each one stands for itself, and a button does what it says. */
class TableButtonsTest {
    private val registry = DefaultFamilyRegistry.create()
    private val gameField = TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }
    private fun TableMatchController.game() = gameField.get(this) as TableGame?

    private fun usualPlayers(p: PresetMetadata) = p.recommendedPlayers.first().coerceAtLeast(p.minPlayers)

    private fun table(p: PresetMetadata, seed: Long, players: Int = usualPlayers(p)) = TableMatchController(
        "buttons", p, p.defaultRuleset, PlayMode.SOLO_AI,
        (0 until players).map { Seat(it, "p$it", "P$it", isAi = it > 0, playChips = p.defaultRuleset.startingPlayChips) },
        explicitInitialSeed = seed
    )

    private fun TableMatchController.copy() = TableMatchController.fromPausedSnapshot(exportPausedSnapshot(), preset, ruleset)

    /** Runs [atTurn] at each of the Player's first [limit] turns of a Deal, and plays on after it. */
    private fun TableMatchController.eachTurn(limit: Int, atTurn: () -> Unit) {
        var turns = 0
        repeat(400) {
            if (isDealComplete()) return
            if (snapshot().activeSeatIndex != 0) {
                if (!stepAiTurnIfNeeded()) return
            } else {
                atTurn()
                if (++turns >= limit || !autoPlayForTimeout(0)) return
            }
        }
    }

    /** The screen gives each of these a key of its own, and stops working when two are the same. */
    private fun assertAllDifferent(where: String, s: TableUiSnapshot) {
        fun check(what: String, keys: List<Any>) = assertEquals("$where: $what", keys.distinct(), keys)
        check("buttons", s.actionButtons.map { it.id })
        check("hand", s.handCards.map { it.id })
        check("table", s.tableCards.map { it.id })
        check("last trick", s.lastCompletedTrickCards.map { it.second.id })
        s.visibleSeatCards.forEach { v -> check("cards of Seat ${v.seatIndex}", v.cards.map { it.id }) }
        s.lastDealSummary?.let { d ->
            check("board", d.boardCards.map { it.id })
            check("extra cards", d.extraCards.map { it.id })
            d.rows.forEach { r -> check("revealed cards of Seat ${r.seatIndex}", r.revealedCards.map { it.id }) }
        }
    }

    @Test
    fun noTableShowsOneThingTwice() {
        // Some games play differently with another number of Players, such as Manille, where two also have cards on the table.
        for (p in registry.allPresets()) for (players in p.minPlayers..p.maxPlayers) for (seed in 1L..(if (players == usualPlayers(p)) 2L else 1L)) {
            val t = table(p, seed, players)
            t.eachTurn(limit = 12) {
                assertAllDifferent("${p.id} with $players", t.snapshot())
                // Cards that could be several moves open a choice, which has buttons of its own.
                val g = t.game() ?: return@eachTurn
                if (!g.mayAct(0)) return@eachTurn
                val choice = g.options(0).map { it.cards }.firstOrNull { it.isNotEmpty() && g.match(0, it).size > 1 } ?: return@eachTurn
                val copy = t.copy()
                copy.playSelectedCards(0, choice)
                assertAllDifferent("${p.id} with $players choosing", copy.snapshot())
            }
            assertAllDifferent("${p.id} with $players", t.snapshot())
        }
    }

    @Test
    fun aCardPlayedFromTheTableLeavesItAtOnceAtManille() {
        val p = registry.getPreset("manille")!!
        var played = 0
        for (seed in 1L..30L) {
            val t = table(p, seed, players = 2)
            repeat(200) {
                if (t.isDealComplete()) return@repeat
                if (!t.stepAiTurnIfNeeded()) t.autoPlayForTimeout(0)
                val s = t.snapshot()
                assertAllDifferent("seed $seed", s)
                if (!s.dealComplete && s.tableCards.size == 1 && s.activeSeatIndex == 0) played++
            }
        }
        assertTrue("$played leads by the other Player", played > 50)
    }

    @Test
    fun theOtherSeatsCardsShowOnceAtKowah() {
        val p = registry.getPreset("kowah")!!
        var shown = 0
        for (seed in 1L..30L) {
            val t = table(p, seed)
            repeat(200) {
                if (t.isDealComplete()) return@repeat
                if (!t.stepAiTurnIfNeeded()) t.autoPlayForTimeout(0)
                for (seat in t.snapshot().visibleSeatCards) {
                    assertEquals(2, seat.cards.map { it.id }.distinct().size)
                    assertEquals(1, seat.cards.map { it.suit to it.rank }.distinct().size)
                    shown++
                }
            }
        }
        assertTrue(shown > 0)
    }

    @Test
    fun everyButtonTakesTheCardsItNames() {
        for ((id, seeds) in mapOf("booray-bourre" to 10L, "ombre" to 25L, "sheng-ji" to 10L, "khanhoo" to 40L, "telefunken" to 40L)) {
            var pressed = 0
            for (seed in 1L..seeds) {
                val t = table(registry.getPreset(id)!!, seed)
                t.eachTurn(limit = 25) {
                    val options = t.game()!!.options(0).filter { it.button }
                    val buttons = t.snapshot().actionButtons
                    // A Guest's buttons are the Hub's, so they work there too.
                    assertEquals(buttons.map { it.id }, SeatViews.guestTable(null, SeatViews.forSeat(t, 0), PlayMode.WEBRTC_P2P).snapshot().actionButtons.map { it.id })
                    options.forEachIndexed { i, option ->
                        if (options.count { it.id == option.id } < 2) return@forEachIndexed
                        val copy = t.copy()
                        val before = copy.snapshot().handCards.map { it.id }.toSet()
                        assertTrue("$id: ${buttons[i].label}", copy.triggerAction(0, buttons[i].id))
                        val left = before - copy.snapshot().handCards.map { it.id }.toSet()
                        assertEquals("$id: ${buttons[i].label}", option.cards.map { it.id }.toSet(), left)
                        pressed++
                    }
                }
            }
            assertTrue("$id never had two such buttons", pressed > 1)
        }
    }
}
