package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cards that fall after the last bet are seen nowhere but in the Deal's result, so it has to show them. */
class DecidingCardsTest {

    private val registry = DefaultFamilyRegistry.create()

    private fun table(id: String, seed: Long, rules: Map<String, String> = emptyMap(), seatCount: Int = 3): TableMatchController {
        val preset = requireNotNull(registry.getPreset(id))
        val ruleset = preset.defaultRuleset.copy(houseRules = preset.defaultRuleset.houseRules + rules)
        val seats = (0 until seatCount).map { Seat(it, "p$it", "P$it", isAi = it > 0, playChips = ruleset.startingPlayChips) }
        return TableMatchController("m$seed", preset, ruleset, PlayMode.SOLO_AI, seats, explicitInitialSeed = seed)
    }

    private fun TableMatchController.finishDeal() {
        var moves = 0
        while (!isDealComplete()) {
            check(moves++ < 2000) { "The Deal never ends" }
            check(autoPlayForTimeout(snapshot().activeSeatIndex))
        }
    }

    private fun total(cards: List<Card>) = cards.sumOf { if (it.rank == 14) 1 else if (it.rank >= 10) 0 else it.rank } % 10

    @Test
    fun baccaratShowsBothHandsAndTheirTotals() {
        var thirds = 0
        for (banks in listOf("false", "true")) for (seed in 1L..40L) {
            val hub = table("baccarat-punto-banco", seed, mapOf("rotatingPlayerBanker" to banks))
            hub.finishDeal()
            val view = hub.snapshot(0)
            val result = requireNotNull(view.lastDealSummary)
            assertTrue("two or three cards each", result.boardCards.size in 2..3 && result.extraCards.size in 2..3)
            assertEquals("Player: ${total(result.boardCards)}", result.boardLabel)
            assertEquals("Banker: ${total(result.extraCards)}", result.extraCardsLabel)
            assertEquals((result.boardCards + result.extraCards).map { it.id }, view.tableCards.map { it.id })
            thirds += result.boardCards.size + result.extraCards.size - 4
        }
        assertTrue("$thirds third cards", thirds > 20)
    }

    @Test
    fun theHouseShowsItsWholeHand() {
        for (id in listOf("blackjack", "island-stud")) for (seed in 1L..20L) {
            val hub = table(id, seed)
            hub.finishDeal()
            val result = requireNotNull(hub.snapshot(0).lastDealSummary)
            assertTrue("$id, seed $seed", result.boardCards.size >= if (id == "blackjack") 2 else 5)
            assertTrue("$id: ${result.boardLabel}", result.boardLabel.orEmpty().startsWith("Dealer's hand: "))
        }
    }

    /** Three of a kind that lost to nothing looked like a wrong score, where it had folded. */
    @Test
    fun aHandThatFoldedToTheHouseSaysSo() {
        for (seed in 1L..10L) {
            val hub = table("island-stud", seed)
            var folded: Int? = null
            while (!hub.isDealComplete()) {
                val seat = hub.snapshot().activeSeatIndex
                if (folded == null && hub.snapshot(seat).actionButtons.any { it.id == "FOLD" }) {
                    assertTrue(hub.triggerAction(seat, "FOLD"))
                    folded = seat
                } else check(hub.autoPlayForTimeout(seat))
            }
            val row = hub.snapshot(0).lastDealSummary!!.rows.single { it.seatIndex == folded }
            assertEquals("Folded", row.handDescription)
            assertEquals(5, row.revealedCards.size)
        }
    }

    @Test
    fun noCardOnTheTableIsMissingFromTheResultOfABettingGame() {
        val games = registry.allPresets().filter { it.familyId == PokerVyingEngine.FAMILY_ID && it.defaultRuleset.startingPlayChips > 0 && GameRegistry.has(it.id) }
            .filter { it.id !in setOf("truco", "le-truc", "mus") }
        assertTrue(games.size > 15)
        for (game in games) for (seed in 1L..8L) {
            val hub = table(game.id, seed, seatCount = game.minPlayers.coerceAtLeast(3).coerceAtMost(game.maxPlayers))
            hub.finishDeal()
            val view = hub.snapshot(0)
            val result = requireNotNull(view.lastDealSummary)
            val shown = (result.boardCards + result.extraCards + result.rows.flatMap { it.revealedCards }).map { it.id }
            val open = view.tableCards.filterNot { TableGame.isFaceDown(it) }
            assertEquals("${game.id}, seed $seed", emptyList<String>(), open.filter { it.id !in shown }.map { it.displayName })
            assertTrue("${game.id} shows a back", (result.boardCards + result.extraCards).none { TableGame.isFaceDown(it) })
        }
    }

    @Test
    fun theBettingSaysThatTheCardsComeLater() {
        val hub = table("baccarat-punto-banco", 1)
        while (hub.snapshot().activeSeatIndex != 0) check(hub.autoPlayForTimeout(hub.snapshot().activeSeatIndex))
        val before = hub.snapshot(0)
        assertTrue(before.statusBanner, before.statusBanner.endsWith("P0 to bet · The cards come after the bets"))
        // The seat may well be called Player too.
        assertEquals(listOf("Bet on Player", "Bet on Banker", "Bet on Tie"), before.actionButtons.map { it.label })
        assertTrue(hub.triggerAction(0, "SIDE:BANKER"))
        assertTrue(hub.triggerAction(0, "STAKE:25"))
        hub.finishDeal()
        val mine = requireNotNull(hub.snapshot(0).lastDealSummary).rows.single { it.seatIndex == 0 }
        assertEquals("Bet 25 on Banker", mine.handDescription)
    }
}
