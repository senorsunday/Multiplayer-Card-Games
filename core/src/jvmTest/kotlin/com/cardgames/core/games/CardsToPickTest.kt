package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cards a table lets you pick are the ones a move can take, and it says when one of them has to be used. */
class CardsToPickTest {
    private val presets = DefaultFamilyRegistry.create().allPresets().associateBy { it.id }

    private fun table(id: String, seats: Int, seed: Long): TableMatchController {
        val preset = presets.getValue(id)
        return TableMatchController(
            "pick-$id-$seed", preset, preset.defaultRuleset, PlayMode.SOLO_AI,
            (0 until seats).map { Seat(it, "p$it", "Player $it", isAi = true, aiDifficultyTier = 5, playChips = preset.defaultRuleset.startingPlayChips) },
            explicitInitialSeed = seed
        )
    }

    /** Plays [id] until [found] has seen [times] positions it wanted to look at. Each gets the Seat to move. */
    private fun watch(id: String, seats: Int, times: Int, found: (TableMatchController, Int) -> Boolean) {
        var seen = 0
        for (seed in 1L..400L) {
            val c = table(id, seats, seed * 7919)
            var steps = 0
            while (steps++ < 400 && !c.isDealComplete()) {
                if (found(c, c.snapshot().activeSeatIndex) && ++seen >= times) return
                if (!c.stepAiTurnIfNeeded()) break
            }
        }
        throw AssertionError("$id came to only $seen of $times positions")
    }

    private fun short(c: Card) = when (c.rank) { 14 -> "A"; 13 -> "K"; 12 -> "Q"; 11 -> "J"; else -> "${c.rank}" } +
        mapOf("CLUBS" to "♣", "DIAMONDS" to "♦", "HEARTS" to "♥", "SPADES" to "♠")[c.suit]

    private fun took(c: TableMatchController) = c.currentActionHistory().lastOrNull()?.split(":", limit = 3)?.let { it[0] == "ACT" && (it[2] == "TAKE" || it[2] == "CLAIM" || it[2].startsWith("DIG")) } == true

    @Test
    fun aCardThatHasToBeMeldedIsNamedAndOnlyItsMeldsCanBePicked() {
        for ((id, seats) in listOf("tong-its" to 3, "hoola-korean" to 4, "seven-bridge" to 4, "khanhoo" to 3)) watch(id, seats, 3) { c, seat ->
            if (!took(c)) return@watch false
            val view = c.snapshot(seat, "en", forceViewerSeat = true)
            val said = view.statusBanner.substringAfter("Player $seat must use ", "")
            assertTrue("$id: ${view.statusBanner}", view.handCards.any { it.id in view.legalCardIds && said == short(it) })
            val loose = view.handCards.filter { it.id !in view.legalCardIds }
            loose.forEach { assertFalse("$id takes ${it.displayName}", c.playSelectedCards(seat, listOf(it))) }
            view.legalCardIds.size < view.handCards.size
        }
    }

    @Test
    fun theCardJustTakenCantBePickedWhereItMayNotGoStraightBack() {
        for (id in listOf("gin-rummy", "indian-rummy", "chinchon", "knock-rummy")) watch(id, 2, 3) { c, seat ->
            if (!took(c)) return@watch false
            val view = c.snapshot(seat, "en", forceViewerSeat = true)
            val stuck = view.handCards.filter { it.id !in view.legalCardIds }
            assertEquals("$id: $stuck", 1, stuck.size)
            assertFalse(c.playSelectedCards(seat, stuck))
            true
        }
    }

    @Test
    fun cardsTooLowForASingleCardCantBePickedInClimbingGames() {
        for (id in listOf("president", "scum-warlords", "big-two", "tien-len", "zheng-shangyou")) watch(id, 4, 5) { c, seat ->
            val view = c.snapshot(seat, "en", forceViewerSeat = true)
            val led = view.tableCards.singleOrNull() ?: return@watch false
            val low = view.handCards.filter { it.id !in view.legalCardIds }
            low.forEach { assertFalse("$id: ${it.displayName} on ${led.displayName}", c.playSelectedCards(seat, listOf(it))) }
            low.isNotEmpty() && view.canPlayCardsNow
        }
    }

    /** Every combination of up to five cards, so that no card is greyed out that somebody could play after all. */
    @Test
    fun noCardThatCanBePlayedIsGreyedOutInClimbingGames() {
        for (id in listOf("president", "daifugo-tycoon", "big-two", "pusoy-dos", "tien-len", "zheng-shangyou", "dou-dizhu")) {
            val seats = if (id == "dou-dizhu") 3 else 4
            val preset = presets.getValue(id)
            watch(id, seats, 60) { c, seat ->
                val view = c.snapshot(seat, "en", forceViewerSeat = true)
                val grey = view.handCards.filter { it.id !in view.legalCardIds }
                if (view.tableCards.isEmpty() || grey.isEmpty() || view.handCards.size > 9) return@watch false
                for (pick in subsets(view.handCards, 5)) if (pick.any { it in grey }) {
                    assertFalse("$id: ${pick.map { it.displayName }} on ${view.tableCards.map { it.displayName }}", c.playSelectedCards(seat, pick))
                }
                assertEquals(preset.id, c.preset.id)
                true
            }
        }
    }

    private fun subsets(cards: List<Card>, most: Int): List<List<Card>> =
        (1 until (1 shl cards.size)).filter { it.countOneBits() <= most }.map { mask -> cards.filterIndexed { i, _ -> mask shr i and 1 == 1 } }

    @Test
    fun theFirstPlayNamesTheCardItHasToHold() {
        for (id in listOf("big-two", "pusoy-dos", "capsa-banting", "tien-len")) {
            val c = (1L..40L).map { table(id, 4, it * 7919) }.first { !it.isDealComplete() }
            val view = c.snapshot(c.snapshot().activeSeatIndex, "en", forceViewerSeat = true)
            assertTrue("$id: ${view.statusBanner}", "must use 3" in view.statusBanner)
        }
    }

    @Test
    fun shengJiOffersTheSuitThatWasLed() {
        watch("sheng-ji", 4, 5) { c, seat ->
            val view = c.snapshot(seat, "en", forceViewerSeat = true)
            val grey = view.handCards.filter { it.id !in view.legalCardIds }
            if (view.tableCards.size != 1 || grey.isEmpty()) return@watch false
            grey.forEach { assertFalse("${it.displayName} on ${view.tableCards[0].displayName}", c.playSelectedCards(seat, listOf(it))) }
            true
        }
    }
}
