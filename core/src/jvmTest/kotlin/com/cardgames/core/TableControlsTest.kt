package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.ScoringHandInspector
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.games.HandOrder
import com.cardgames.core.games.TableGame
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.table.CardPick
import com.cardgames.core.table.TableControls
import com.cardgames.core.table.arrangedHand
import com.cardgames.core.table.canSortHand
import com.cardgames.core.table.toggleSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Issue #25: the table only offers controls that mean something in the game being played. */
class TableControlsTest {
    private val registry = DefaultFamilyRegistry.create()
    private fun controls(id: String) = TableControls.forGame(requireNotNull(registry.getPreset(id)) { id })
    private fun card(id: Int, rank: Int, suit: String) = Card(id, "french-52", 0, suit, rank, "$rank$suit", "$rank $suit")

    private val sevenClubs = card(1, 7, "CLUBS")
    private val sevenHearts = card(2, 7, "HEARTS")
    private val nineSpades = card(3, 9, "SPADES")
    private val hand = listOf(sevenClubs, nineSpades, sevenHearts)

    @Test
    fun goFishHasNoScoringHandsAndPlaysByRank() {
        assertFalse(controls("go-fish").showsScoringHands)
        assertTrue(controls("go-fish").playsByRank)
    }

    @Test
    fun handsShowOnlyWhereHandsScore() {
        for (id in listOf("texas-holdem", "gin-rummy", "cribbage", "blackjack", "pinochle", "canasta", "big-two")) {
            assertTrue(id, controls(id).showsScoringHands)
        }
        for (id in listOf("cheat", "whist", "spades", "scopa", "crazy-eights", "durak", "war-battle", "six-card-golf", "speed", "hearts")) {
            assertFalse(id, controls(id).showsScoringHands)
        }
    }

    @Test
    fun everyGameNamedInTheControlsExists() {
        val source = java.io.File("src/commonMain/kotlin/com/cardgames/core/table/TableControls.kt").readText()
        val ids = Regex("\"([a-z0-9-]+)\"").findAll(source).map { it.groupValues[1] }.toList()
        assertTrue(ids.size > 50)
        assertEquals("unknown", emptyList<String>(), ids.filter { registry.getPreset(it) == null })
        assertEquals("not shown", emptyList<String>(), ids.filter { controls(it) == TableControls() })
    }

    @Test
    fun onlyWonCardsCountInFlowerCardGames() {
        val koiKoi = controls("hanafuda-koi-koi")
        assertTrue(koiKoi.showsScoringHands && koiKoi.scoresWonCardsOnly)
        assertFalse(koiKoi.inspectsTable)
    }

    @Test
    fun onlySharedCardsJoinAHand() {
        for (id in listOf("texas-holdem", "manila-holdem", "cribbage")) assertTrue(id, controls(id).inspectsTable)
        // A discard pile, a widow to swap with and the dealer's own card belong to nobody's hand.
        for (id in listOf("gin-rummy", "whisky-poker", "island-stud")) assertFalse(id, controls(id).inspectsTable)
    }

    @Test
    fun faceDownBoardCardsAreNotRead() {
        val p = registry.getPreset("manila-holdem")!!
        val hidden = (0..4).map { TableGame.faceDown(it, sevenClubs) }
        val hole = listOf(sevenClubs, nineSpades)
        val entries = ScoringHandInspector.inspect("", hole, hidden, p, p.defaultRuleset).entries
        assertTrue(entries.joinToString { it.title }, entries.all { "Pair" !in it.title && "Kind" !in it.title })
    }

    @Test
    fun aGameThatOnlyTakesButtonsSaysSoInEveryLanguage() {
        val deal = controller("gin-rummy")
        val turn = deal.snapshot().activeSeatIndex
        for (loc in listOf("en", "de", "ja")) {
            val hint = deal.snapshot(defaultViewerSeat = turn, localeTag = loc, forceViewerSeat = true).cardPlayDisabledHint
            assertTrue("$loc: $hint", hint != null && hint != "useButtons")
        }
    }

    @Test
    fun heartsTricksCanBeCountedWithoutAHandsButton() {
        assertTrue(controls("hearts").inspectsTable)
        assertFalse(controls("whist").inspectsTable)
    }

    @Test
    fun goFishSelectsOneWholeRankAtATime() {
        val table = tableOf("go-fish")
        val sevens = table.toggleSelection(emptySet(), sevenClubs)
        assertEquals(setOf(1, 2), sevens)
        assertEquals("another rank replaces the first", setOf(3), table.toggleSelection(sevens, nineSpades))
        assertEquals("tapping again clears it", emptySet<Int>(), table.toggleSelection(sevens, sevenHearts))
    }

    @Test
    fun aMoveOfAnySizeSelectsCardByCard() {
        val two = CardPick().toggle(setOf(1), nineSpades, hand)
        assertEquals(setOf(1, 3), two)
        assertEquals(setOf(3), CardPick().toggle(two, sevenClubs, hand))
    }

    @Test
    fun aMoveOfOneCardMovesTheSelection() {
        val one = CardPick(setOf(1))
        assertEquals(setOf(3), one.toggle(setOf(1), nineSpades, hand))
        assertEquals(emptySet<Int>(), one.toggle(setOf(3), nineSpades, hand))
    }

    @Test
    fun aTapPastTheLimitLetsGoOfTheFirstPick() {
        val two = CardPick(setOf(2))
        assertEquals(setOf(3, 2), two.toggle(setOf(1, 3), sevenHearts, hand))
        assertFalse(two.allows(1))
        assertTrue(two.allows(2))
        assertEquals(2, two.fixedSize)
    }

    @Test
    fun movesOfOneRankDropTheOtherRanks() {
        val pick = CardPick(oneRank = true)
        assertEquals(setOf(1, 2), pick.toggle(setOf(1), sevenHearts, hand))
        assertEquals(setOf(3), pick.toggle(setOf(1, 2), nineSpades, hand))
    }

    @Test
    fun cardsThatLeftTheHandAreForgotten() {
        assertEquals(setOf(1), CardPick().toggle(setOf(99), sevenClubs, hand))
    }

    @Test
    fun sortingIsOfferedOnlyWhereItHelps() {
        val table = tableOf("whist")
        assertEquals("trumps stay together", hand, table.copy(handOrder = HandOrder.ARRANGED).arrangedHand(byRank = false))
        assertEquals(listOf(3, 1, 2), table.copy(handOrder = HandOrder.ARRANGED).arrangedHand(byRank = true).map { it.id })
        assertEquals(listOf(3, 1, 2), table.copy(handOrder = HandOrder.RANK).arrangedHand(byRank = false).map { it.id })
        assertEquals("places in a grid never move", hand, table.copy(handOrder = HandOrder.FIXED).arrangedHand(byRank = true))
        assertTrue(table.canSortHand)
        for (id in listOf("cheat", "six-card-golf", "go-fish", "speed")) assertFalse(id, tableOf(id).canSortHand)
    }

    @Test
    fun thePlayButtonIsNamedAfterTheMove() {
        fun play(id: String): TableUiSnapshot {
            val t = controller(id)
            repeat(40) {
                val turn = t.snapshot().activeSeatIndex
                val view = t.snapshot(defaultViewerSeat = turn, forceViewerSeat = true)
                if (view.canPlayCardsNow) return view
                t.stepAiTurnIfNeeded()
            }
            error("$id never lets a card be played")
        }
        assertEquals("Claim", play("cheat").playActionLabel)
        assertEquals(setOf(1, 2, 3, 4), play("cheat").cardPick.sizes)
        assertEquals("Ask", play("quartets").playActionLabel)
        assertEquals("Pass on", play("hearts").playActionLabel)
        assertEquals(3, play("hearts").cardPick.fixedSize)
        assertEquals("Attack", play("durak").playActionLabel)
        assertEquals("Meld / Discard", play("canasta").playActionLabel)
        assertEquals("Discard", play("yaniv").playActionLabel)
        assertEquals("Play", play("whist").playActionLabel)
    }

    @Test
    fun thirtyOneAndWhiskyPokerReadTheirOwnHands() {
        fun top(id: String, cards: List<Card>, table: List<Card> = emptyList()) = registry.getPreset(id)!!
            .let { ScoringHandInspector.inspect("", cards, table, it, it.defaultRuleset).entries.first().title }
        val spades = listOf(card(1, 14, "SPADES"), card(2, 13, "SPADES"), card(3, 12, "SPADES"))
        assertTrue(top("schwimmen-blitz", spades, listOf(card(4, 9, "CLUBS"))).startsWith("Thirty-One"))
        val pair = listOf(card(1, 14, "SPADES"), card(2, 14, "HEARTS"), card(3, 3, "CLUBS"), card(4, 7, "CLUBS"), card(5, 9, "DIAMONDS"))
        assertTrue(top("whisky-poker", pair, listOf(card(6, 14, "CLUBS"))).startsWith("Best Poker Hand: "))
    }

    private fun controller(id: String) = requireNotNull(registry.getPreset(id)) { id }.let { p ->
        TableMatchController("t", p, p.defaultRuleset, PlayMode.SOLO_AI,
            (0 until p.recommendedPlayers.first()).map { Seat(it, "p$it", "P$it", isAi = true, aiDifficultyTier = 5) },
            Random(1), explicitInitialSeed = 1L)
    }

    private fun tableOf(id: String) = controller(id).snapshot().copy(handCards = hand, faceDownHandIndices = emptySet())
}
