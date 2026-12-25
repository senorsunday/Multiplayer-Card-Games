package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.ScoringHandInspection
import com.cardgames.core.engine.ScoringHandInspector
import com.cardgames.core.families.DefaultFamilyRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** The scoring-hand helper reads in the Player's language, in every game that offers it. */
class ScoringHandInspectorLanguageTest {
    private val registry = DefaultFamilyRegistry.create()
    private val languages = CatalogLocalizationRegistry.supportedLocales.map { it.code } - "en"

    private fun texts(inspection: ScoringHandInspection) =
        inspection.entries.flatMap { listOfNotNull(it.title, it.detail, it.pointsLabel) } + inspection.subtitle

    private fun french(vararg cards: Pair<Int, String>): List<Card> {
        val deck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        return cards.map { (rank, suit) -> deck.first { it.rank == rank && it.suit == suit } }
    }

    private fun titles(preset: PresetMetadata, cards: List<Card>, table: List<Card> = emptyList(), loc: String) =
        ScoringHandInspector.inspect("", cards, table, preset, preset.defaultRuleset, loc).entries.map { it.title }

    @Test
    fun noEnglishSentenceIsLeftInAnyLanguage() {
        val random = Random(7)
        // English sentences and labels of the helper, without the words that many languages share.
        val english = GameplayLocalization.loadedSections("en").getValue("hands")
        for (preset in registry.allPresets()) {
            val deck = DeckSystems.get(preset.defaultRuleset.deckSystemId).buildSinglePack(0, 0)
            for (size in listOf(3, 5, 7)) {
                val cards = deck.shuffled(random)
                val hand = cards.take(size)
                val table = cards.drop(size).take(3)
                val reference = ScoringHandInspector.inspect("", hand, table, preset, preset.defaultRuleset)
                for (loc in languages) {
                    val shown = ScoringHandInspector.inspect("", hand, table, preset, preset.defaultRuleset, loc)
                    assertEquals(reference.entries.map { it.cards }, shown.entries.map { it.cards })
                    for (text in texts(shown)) {
                        assertFalse("$loc ${preset.id}: $text", '%' in text)
                        assertFalse("$loc ${preset.id}: $text", text.length > 18 && text in english.values)
                        assertFalse("$loc ${preset.id}: $text", Regex(" of (Spades|Hearts|Diamonds|Clubs)| cards | needed ").containsMatchIn(text))
                    }
                }
            }
        }
    }

    @Test
    fun handsAreNamedInTheLanguage() {
        val holdem = requireNotNull(registry.getPreset("texas-holdem"))
        val kings = french(13 to "SPADES", 13 to "HEARTS")
        assertEquals("Pair of Kings", titles(holdem, kings, loc = "en").first())
        assertEquals("Paar (König)", titles(holdem, kings, loc = "de").first())
        assertEquals("जोड़ी (बादशाह)", titles(holdem, kings, loc = "hi").first())
        val cribbage = requireNotNull(registry.getPreset("cribbage"))
        val fives = french(5 to "SPADES", 5 to "HEARTS", 5 to "DIAMONDS", 11 to "CLUBS")
        val starter = french(5 to "CLUBS")
        assertEquals("Total Cribbage Score: 29 pts", titles(cribbage, fives, starter, "en").first())
        assertEquals("Total de cribbage : 29 pts", titles(cribbage, fives, starter, "fr").first())
    }

    @Test
    fun everyYakuHasATranslation() {
        val family = File("src/commonMain/kotlin/com/cardgames/core/families").listFiles()!!.joinToString("\n") { it.readText() }
        val names = Regex("YakuMatch\\(\"([^\"]+)\"").findAll(family).map { it.groupValues[1] }.toSet()
        assertTrue(names.size > 20)
        val inspector = File("src/commonMain/kotlin/com/cardgames/core/engine/ScoringHandInspector.kt").readText()
        assertEquals(emptyList<String>(), names.filter { "\"$it\" to" !in inspector })
        // Every text of the section is one the helper asks for, and the other way round.
        val keys = GameplayLocalization.loadedSections("en").getValue("hands").keys.filterNot { it.startsWith("rank_") }
        assertEquals(emptyList<String>(), keys.filter { "\"$it\"" !in inspector })
        val asked = Regex("hand\\(\"([A-Za-z]+)\"").findAll(inspector).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), asked - keys.toSet())
    }
}
