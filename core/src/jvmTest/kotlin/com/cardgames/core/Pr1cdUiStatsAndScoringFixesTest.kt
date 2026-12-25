package com.cardgames.core

import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import kotlin.random.Random
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class Pr1cdUiStatsAndScoringFixesTest {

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
        assertTrue("Hearts should mark lower cumulative score as winning", heartsCtrl.isLowerScoreBetter)

        val golf = registry.getPreset("six-card-golf")!!
        val golfCtrl = TableMatchController("m-golf", golf, golf.defaultRuleset, PlayMode.SOLO_AI, seats, Random(2))
        assertTrue("Six-Card Golf should mark lower cumulative score as winning", golfCtrl.isLowerScoreBetter)

        val spades = registry.getPreset("spades")!!
        val spadesCtrl = TableMatchController("m-spades", spades, spades.defaultRuleset, PlayMode.SOLO_AI, seats, Random(3))
        assertFalse("Spades should mark higher cumulative score as winning", spadesCtrl.isLowerScoreBetter)

        val thirtyOne = registry.getPreset("thirty-one")!!
        val thirtyOneCtrl = TableMatchController("m-31", thirtyOne, thirtyOne.defaultRuleset, PlayMode.SOLO_AI, seats, Random(4))
        assertFalse("Thirty-One should not be marked lower-score-wins", thirtyOneCtrl.isLowerScoreBetter)
    }
}
