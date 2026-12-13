package com.cardgames.core

import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.ScoringHandInspector
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Pr1cdUiStatsAndScoringFixesTest {

    @Test
    fun scoringHandInspectorHandlesBaccaratPuntoBancoPresetId() {
        val preset = DefaultFamilyRegistry.create().getPreset("baccarat-punto-banco")!!
        val hand = listOf(
            Card(1, DeckSystemIds.FRENCH_52, 0, "SPADES", 13, "SK", "King of Spades"),
            Card(2, DeckSystemIds.FRENCH_52, 0, "HEARTS", 9, "H9", "9 of Hearts")
        )
        val inspection = ScoringHandInspector.inspect(
            heading = "Player Hand",
            cards = hand,
            preset = preset,
            ruleset = preset.defaultRuleset
        )
        assertTrue(inspection.entries.isNotEmpty(), "Expected Baccarat hand inspection entry")
        assertEquals("Natural 9", inspection.entries.first().title)
        assertEquals("9", inspection.entries.first().pointsLabel)
    }

    @Test
    fun tableMatchControllerIdentifiesLowerScoreWinsGames() {
        val registry = DefaultFamilyRegistry.create()
        val seats = listOf(
            Seat(0, "p0", "Alice"),
            Seat(1, "p1", "Bob", isAi = true),
            Seat(2, "p2", "Cara", isAi = true),
            Seat(3, "p3", "Dan", isAi = true)
        )

        val hearts = registry.getPreset("hearts")!!
        val heartsCtrl = TableMatchController("m-hearts", hearts, hearts.defaultRuleset, PlayMode.SOLO_AI, seats, Random(1))
        assertTrue(heartsCtrl.isLowerScoreBetter, "Hearts should mark lower cumulative score as winning")

        val golf = registry.getPreset("six-card-golf")!!
        val golfCtrl = TableMatchController("m-golf", golf, golf.defaultRuleset, PlayMode.SOLO_AI, seats, Random(2))
        assertTrue(golfCtrl.isLowerScoreBetter, "Six-Card Golf should mark lower cumulative score as winning")

        val spades = registry.getPreset("spades")!!
        val spadesCtrl = TableMatchController("m-spades", spades, spades.defaultRuleset, PlayMode.SOLO_AI, seats, Random(3))
        assertFalse(spadesCtrl.isLowerScoreBetter, "Spades should mark higher cumulative score as winning")

        val thirtyOne = registry.getPreset("thirty-one")!!
        val thirtyOneCtrl = TableMatchController("m-31", thirtyOne, thirtyOne.defaultRuleset, PlayMode.SOLO_AI, seats, Random(4))
        assertFalse(thirtyOneCtrl.isLowerScoreBetter, "Thirty-One should not be marked lower-score-wins")
    }
}
