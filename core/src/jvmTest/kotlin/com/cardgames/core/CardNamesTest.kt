package com.cardgames.core

import com.cardgames.core.catalog.CardNames
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.CodedText
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardNamesTest {
    private val languages = CatalogLocalizationRegistry.supportedLocales.map { it.code }

    private fun card(deck: String, suit: String, rank: Int): Card =
        DeckSystems.get(deck).buildSinglePack(0, 0).first { it.suit == suit && it.rank == rank }

    @Test
    fun cardsAreNamedTheWayEachLanguageSaysThem() {
        val queen = card(DeckSystemIds.FRENCH_52, "HEARTS", 12)
        val names = mapOf(
            "en" to "Queen of Hearts", "de" to "Herz-Dame", "es" to "Dama de corazones", "fr" to "Dame de cœur",
            "it" to "Donna di cuori", "pt" to "Dama de copas", "uk" to "Дама чирв", "ar" to "بنت الكوبا",
            "hi" to "पान की बेगम", "tl" to "Reyna ng Puso", "ja" to "ハートのクイーン", "ko" to "하트 퀸",
            "zh" to "红桃Q", "yue" to "紅心Q"
        )
        assertEquals(languages.toSet(), names.keys)
        for ((loc, name) in names) assertEquals(name, CardNames.name(queen, loc))
        // The second court card of an Italian pack is a horseman, the lowest a knave.
        assertEquals("Fante di coppe", CardNames.name(card(DeckSystemIds.LATIN_40, "CUPS", 8), "it"))
        assertEquals("Caballo de oros", CardNames.name(card(DeckSystemIds.LATIN_48, "COINS", 11), "es"))
    }

    @Test
    fun everyCardOfEveryPackHasANameInEveryLanguage() {
        for (loc in languages) for (deck in DeckSystems.all()) {
            for (card in deck.buildSinglePack(0, 0)) {
                val name = CardNames.name(card, loc)
                assertTrue("$loc ${card.displayName}: $name", name.isNotBlank() && '%' !in name && '_' !in name)
                if (loc == "en") continue
                assertFalse("$loc ${card.displayName}: $name", name.contains("null"))
                assertNotEquals("$loc doesn't read back ${card.displayName}", null, CardNames.translate(card.displayName, loc))
            }
        }
    }

    @Test
    fun englishCardNamesInALineAreTranslatedAndOtherTextIsLeftAlone() {
        val a = card(DeckSystemIds.FRENCH_52, "HEARTS", 12).displayName
        val b = card(DeckSystemIds.FRENCH_52, "SPADES", 10).displayName
        assertEquals("Dame de cœur", CardNames.translate(a, "fr"))
        assertEquals("Dame de cœur + 10 de pique", CardNames.translate("$a + $b", "fr"))
        assertEquals("Dame de cœur, 10 de pique", CardNames.translate("$a $b", "fr"))
        assertEquals("Sterne Dame", CardNames.translate("Q of Stars", "de"))
        assertNull(CardNames.translate(a, "en"))
        assertNull(CardNames.translate("$a and more", "fr"))
        assertNull(CardNames.translate("Bob", "fr"))
        assertEquals(a, CodedText.render(a, CodedText.LOCALE) { "" })
        // A Guest gets the line with its card in English and reads it in their own language.
        val line = GameplayLocalization.log("playedCardFormat", CodedText.LOCALE, CodedText.seat(1), a)
        assertEquals("Bob a joué Dame de cœur", CodedText.render(line, "fr") { "Bob" })
        assertEquals("Bob spielte Herz-Dame", GameplayLocalization.status("Bob played $a", "de"))
    }
}
