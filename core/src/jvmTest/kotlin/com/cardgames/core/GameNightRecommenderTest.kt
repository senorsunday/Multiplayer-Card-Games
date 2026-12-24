package com.cardgames.core

import com.cardgames.core.catalog.CatalogFilter
import com.cardgames.core.catalog.GameNightQuery
import com.cardgames.core.catalog.GameNightRecommender
import com.cardgames.core.catalog.GameNightVibe
import com.cardgames.core.families.DefaultFamilyRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GameNightRecommenderTest {
    private val registry = DefaultFamilyRegistry.create()
    private val recommender = GameNightRecommender(registry)

    @Test
    fun everyRecommendationSeatsTheGroupAndFitsTheEvening() {
        for (vibe in GameNightVibe.entries) for (players in 2..8) for (minutes in listOf(20, 35, 65, 600)) {
            val query = GameNightQuery(players, minutes, vibe)
            val games = recommender.recommend(query)
            for (game in games) {
                assertTrue("$query: ${game.preset.id}", game.preset.supportsSeatCount(players))
                assertTrue("$query: ${game.preset.id}", game.preset.estimatedDuration.maxMinutes <= minutes)
                assertEquals("$query: two reasons in '${game.reason}'", 2, game.reason.split(" • ").size.coerceAtMost(2))
            }
            assertEquals("$query: best first", games.map { it.score }.sortedDescending(), games.map { it.score })
            assertEquals("$query: no repeats", games.size, games.map { it.preset.id }.toSet().size)
        }
    }

    @Test
    fun theVibeDecidesWhatComesFirst() {
        fun top(vibe: GameNightVibe, players: Int) = recommender.recommend(GameNightQuery(players, 600, vibe), limit = 1).single()
        assertTrue(top(GameNightVibe.FAMILY, 4).preset.suggestedMinAge.years <= 8)
        assertTrue(top(GameNightVibe.PARTY, 6).preset.maxPlayers >= 6)
        val duel = top(GameNightVibe.QUICK_DUEL, 2)
        assertTrue(duel.preset.id, 2 in duel.preset.recommendedPlayers && duel.preset.estimatedDuration.maxMinutes <= 20)
        assertTrue(top(GameNightVibe.STRATEGIC, 4).reason, "strategy" in top(GameNightVibe.STRATEGIC, 4).reason)
    }

    @Test
    fun anImpossibleEveningGetsNothingAndTheLimitHolds() {
        assertTrue(recommender.recommend(GameNightQuery(500, 600, GameNightVibe.PARTY)).isEmpty())
        assertTrue(recommender.recommend(GameNightQuery(4, 1, GameNightVibe.PARTY)).isEmpty())
        assertEquals(3, recommender.recommend(GameNightQuery(4, 600, GameNightVibe.FAMILY), limit = 3).size)
    }

    @Test
    fun surpriseMePrefersGamesNotPlayedLately() {
        val family = registry.allPresets().first().familyId
        val filter = CatalogFilter(familyId = family)
        val ids = registry.allPresets().filter { it.familyId == family }.map { it.id }.toSet()
        val onlyFresh = ids.first()
        repeat(20) { seed ->
            assertEquals(onlyFresh, recommender.surpriseMe(filter, ids - onlyFresh, Random(seed))?.id)
            // With everything played lately any match will do, rather than none.
            assertTrue(recommender.surpriseMe(filter, ids, Random(seed))!!.id in ids)
        }
        assertNull(recommender.surpriseMe(CatalogFilter(query = "no game has this name")))
    }

    @Test
    fun similarGamesNeverIncludeTheGameItselfOrRepeat() {
        for (preset in registry.allPresets()) {
            val similar = recommender.similarGames(preset.id).map { it.id }
            assertFalse(preset.id, preset.id in similar)
            assertEquals("${preset.id}: $similar", similar.distinct(), similar)
            assertEquals("${preset.id}: $similar", 4, similar.size)
        }
        assertTrue(recommender.similarGames("not-a-game").isEmpty())
    }
}
