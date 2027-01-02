package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.protocol.SeatViewCodec
import com.cardgames.core.storage.LocalMatchOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** On a phone the screen draws a table while another thread plays a move that just arrived. */
class TableThreadsTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun table(game: String, seed: Long, human: Int? = null): TableMatchController {
        val preset = registry.getPreset(game)!!
        val count = preset.recommendedPlayers.first()
        return TableMatchController(
            "threads", preset, preset.defaultRuleset, PlayMode.SOLO_AI,
            (0 until count).map { Seat(it, "p$it", "P$it", isAi = it != human) }, explicitInitialSeed = seed
        )
    }

    @Test
    fun aTableCanBeDrawnWhileAnotherThreadPlays() {
        for (game in listOf("hearts", "euchre", "gin-rummy", "texas-holdem", "crazy-eights", "cribbage", "canasta", "go-fish")) {
            val current = AtomicReference(table(game, 1L))
            val done = AtomicBoolean(false)
            val failure = AtomicReference<Throwable?>()
            val screens = listOf<(TableMatchController) -> Unit>(
                { it.snapshot(defaultViewerSeat = 0, forceViewerSeat = true).toString() },
                { SeatViews.forSeat(it, 1) },
                { it.snapshot(isSpectator = true).toString() }
            ).map { draw ->
                thread { while (!done.get() && failure.get() == null) runCatching { draw(current.get()) }.onFailure { failure.compareAndSet(null, it) } }
            }
            val end = System.nanoTime() + 400_000_000L
            var seed = 1L
            while (System.nanoTime() < end && failure.get() == null) {
                val table = current.get()
                if (table.isDealComplete() || !table.stepAiTurnIfNeeded()) current.set(table(game, ++seed))
            }
            done.set(true)
            screens.forEach { it.join() }
            assertNull("$game: ${failure.get()}", failure.get())
        }
    }

    /** Leaving an online table records the Match while another Player's move can still come in. */
    @Test
    fun aMatchCanBeRecordedWhileAMoveArrives() {
        val hub = table("hearts", 1L, human = 1)
        while (hub.dealNumber < 2) if (hub.isDealComplete()) hub.startNewDeal() else check(hub.stepAiTurnIfNeeded() || hub.autoPlayForTimeout(1))
        val view = SeatViewCodec.decodeCoded(SeatViews.forSeat(hub, 1).view)
        val guest = TableMatchController.mirrorOf(view, 0, PlayMode.LAN_TCP_P2P)
        val done = AtomicBoolean(false)
        val arrivalFailure = AtomicReference<Throwable?>()
        val arrivals = thread {
            runCatching { var move = 0; while (!done.get()) guest.applySeatView(view, ++move) }.onFailure { arrivalFailure.set(it) }
        }
        val outcomes = HashSet<Pair<Long, Boolean>>()
        val failure = runCatching {
            val end = System.nanoTime() + 400_000_000L
            while (System.nanoTime() < end) LocalMatchOutcome.of(guest, "p1")!!.let { outcomes += it.scoreOrPot to it.won }
        }.exceptionOrNull()
        done.set(true)
        arrivals.join()
        assertNull("$failure", failure)
        assertNull("${arrivalFailure.get()}", arrivalFailure.get())
        assertEquals("One table has one outcome", 1, outcomes.size)
    }
}
