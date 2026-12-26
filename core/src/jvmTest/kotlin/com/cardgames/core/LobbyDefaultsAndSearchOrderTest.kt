package com.cardgames.core

import com.cardgames.core.catalog.CatalogBrowser
import com.cardgames.core.catalog.CatalogFilter
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.multiplayer.ConnectionKind
import com.cardgames.core.multiplayer.SeatConnectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LobbyDefaultsAndSearchOrderTest {
    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun `every game can start with one Player on the Hub's screen against AI`() {
        for (preset in registry.allPresets()) {
            val problems = SeatConnectionPolicy.validate(
                humanSeats = setOf(0),
                aiSeats = (1 until maxOf(preset.minPlayers, 2)).toSet(),
                connections = mapOf(0 to ConnectionKind.localDefaultFor(preset.playTempo)),
                tempo = preset.playTempo
            )
            assertTrue("${preset.displayName}: $problems", problems.isEmpty())
        }
    }

    private fun ranks(query: String, locale: String = "en", customNames: Map<String, String> = emptyMap()): Map<String, Int> =
        CatalogBrowser(registry).browse(CatalogFilter(query = query, localeTag = locale, customNamesByPreset = customNames))
            .associate { it.preset.displayName to it.nameRank }

    @Test
    fun `a search ranks games by how well their name fits`() {
        val speed = ranks("Speed")
        assertEquals("one of two names", 0, speed["Speed / Spit"])
        assertEquals("a later word", 2, speed["California Speed"])
        assertEquals("only the description", 4, speed["Egyptian Ratscrew"])
        assertEquals("the start of a name", 1, ranks("Hear")["Hearts"])
        assertEquals("inside a word", 3, ranks("earts")["Hearts"])
    }

    @Test
    fun `a name the Player gave a game counts, and no search ranks nothing`() {
        val hearts = registry.allPresets().first { it.displayName == "Hearts" }
        assertEquals(0, ranks("Friday game", customNames = mapOf(hearts.id to "Friday game"))["Hearts"])
        assertEquals(setOf(0), ranks("").values.toSet())
    }
}
