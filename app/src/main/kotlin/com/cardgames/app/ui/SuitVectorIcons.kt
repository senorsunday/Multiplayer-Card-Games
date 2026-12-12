package com.cardgames.app.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cardgames.core.model.RegionalSuitSkin

/**
 * Bespoke MIT-licensed custom SVG vector icons for every card suit and deck emblem
 * across all 22 Deck Systems and all 17 Custom Suits (Issue #52).
 *
 * Canonical standalone SVG sources live in `docs/assets/suits/<id>.svg`.
 */
object SuitVectorIcons {

    private val cache = HashMap<String, ImageVector>()

    private val pathSpecs: Map<String, List<Pair<String, Float>>> = linkedMapOf(
        "spades" to listOf("M12 2.2C12 2.2 4.2 9.4 4.2 14.1C4.2 16.9 6.3 18.7 8.6 18.7C10.0 18.7 11.1 18.0 11.6 17.2C11.4 18.9 10.6 20.5 9.0 21.8H15.0C13.4 20.5 12.6 18.9 12.4 17.2C12.9 18.0 14.0 18.7 15.4 18.7C17.7 18.7 19.8 16.9 19.8 14.1C19.8 9.4 12 2.2 12 2.2Z" to 1.0f),
        "hearts" to listOf("M12 21.3L10.6 20.0C5.5 15.4 2.4 12.6 2.4 8.9C2.4 5.9 4.7 3.6 7.7 3.6C9.4 3.6 11.0 4.4 12.0 5.7C13.0 4.4 14.6 3.6 16.3 3.6C19.3 3.6 21.6 5.9 21.6 8.9C21.6 12.6 18.5 15.4 13.4 20.0L12 21.3Z" to 1.0f),
        "diamonds" to listOf("M12 2.0C14.1 6.2 16.8 9.4 20.6 12.0C16.8 14.6 14.1 17.8 12.0 22.0C9.9 17.8 7.2 14.6 3.4 12.0C7.2 9.4 9.9 6.2 12.0 2.0Z" to 1.0f),
        "clubs" to listOf("M12 2.6A4.1 4.1 0 1 0 12 10.8A4.1 4.1 0 1 0 12 2.6Z" to 1.0f, "M6.9 9.7A4.1 4.1 0 1 0 6.9 17.9A4.1 4.1 0 1 0 6.9 9.7Z" to 1.0f, "M17.1 9.7A4.1 4.1 0 1 0 17.1 17.9A4.1 4.1 0 1 0 17.1 9.7Z" to 1.0f, "M10.8 13.2H13.2L14.9 21.6H9.1L10.8 13.2Z" to 1.0f),
        "coins" to listOf("M12 2.2A9.8 9.8 0 1 0 12 21.8A9.8 9.8 0 1 0 12 2.2ZM12 5.0A7.0 7.0 0 1 1 12 19.0A7.0 7.0 0 1 1 12 5.0Z" to 1.0f, "M12 6.8L13.5 10.5L17.2 12.0L13.5 13.5L12.0 17.2L10.5 13.5L6.8 12.0L10.5 10.5Z" to 1.0f),
        "cups" to listOf("M5.2 3.2H18.8V5.6C18.8 9.8 16.4 13.0 13.4 13.8V18.0H16.6C17.4 18.0 18.0 18.6 18.0 19.4V20.8H6.0V19.4C6.0 18.6 6.6 18.0 7.4 18.0H10.6V13.8C7.6 13.0 5.2 9.8 5.2 5.6V3.2Z" to 1.0f, "M7.6 5.2H16.4V6.2C16.4 8.6 14.5 10.6 12.0 10.6C9.5 10.6 7.6 8.6 7.6 6.2V5.2Z" to 0.25f),
        "swords" to listOf("M12 1.8L14.3 5.2L13.6 14.8H17.8V17.0H13.4V19.6L14.6 21.8H9.4L10.6 19.6V17.0H6.2V14.8H10.4L9.7 5.2L12 1.8Z" to 1.0f),
        "batons" to listOf("M9.4 2.4H14.6L15.4 6.2L14.2 7.2L15.1 11.4L13.9 12.4L14.7 17.6L13.6 21.6H10.4L9.3 17.6L10.1 12.4L8.9 11.4L9.8 7.2L8.6 6.2L9.4 2.4Z" to 1.0f),
        "roses" to listOf("M12 2.4C13.8 2.4 15.2 3.8 15.2 5.6C15.2 6.0 15.1 6.4 15.0 6.8C15.4 6.6 15.9 6.5 16.4 6.5C18.2 6.5 19.6 7.9 19.6 9.7C19.6 11.0 18.8 12.1 17.7 12.6C18.6 13.3 19.1 14.4 19.1 15.6C19.1 17.4 17.7 18.8 15.9 18.8C14.8 18.8 13.8 18.3 13.2 17.4C12.9 19.0 12.5 20.6 12.0 21.6C11.5 20.6 11.1 19.0 10.8 17.4C10.2 18.3 9.2 18.8 8.1 18.8C6.3 18.8 4.9 17.4 4.9 15.6C4.9 14.4 5.4 13.3 6.3 12.6C5.2 12.1 4.4 11.0 4.4 9.7C4.4 7.9 5.8 6.5 7.6 6.5C8.1 6.5 8.6 6.6 9.0 6.8C8.9 6.4 8.8 6.0 8.8 5.6C8.8 3.8 10.2 2.4 12.0 2.4ZM12.0 9.1A2.7 2.7 0 1 0 12.0 14.5A2.7 2.7 0 1 0 12.0 9.1Z" to 1.0f),
        "shields" to listOf("M12 2.2L20.0 5.4V11.8C20.0 16.8 16.6 20.4 12.0 21.8C7.4 20.4 4.0 16.8 4.0 11.8V5.4L12 2.2ZM12 5.2L6.8 7.3V11.7C6.8 15.1 9.0 17.7 12.0 18.8C15.0 17.7 17.2 15.1 17.2 11.7V7.3L12 5.2Z" to 1.0f, "M12 7.2L15.4 8.6V11.6C15.4 13.9 13.9 15.7 12.0 16.5C10.1 15.7 8.6 13.9 8.6 11.6V8.6L12 7.2Z" to 0.55f),
        "acorns" to listOf("M11.2 2.0H12.8V4.4C16.2 4.7 18.8 6.8 19.0 9.6H5.0C5.2 6.8 7.8 4.7 11.2 4.4V2.0Z" to 1.0f, "M6.4 11.0H17.6V13.4C17.6 17.0 15.1 19.8 12.0 21.6C8.9 19.8 6.4 17.0 6.4 13.4V11.0Z" to 0.85f),
        "bells" to listOf("M12 2.2A2.0 2.0 0 1 0 12 6.2A2.0 2.0 0 1 0 12 2.2Z" to 1.0f, "M12 5.4C7.5 5.4 3.8 9.0 3.8 13.5C3.8 18.0 7.5 21.6 12.0 21.6C16.5 21.6 20.2 18.0 20.2 13.5C20.2 9.0 16.5 5.4 12.0 5.4ZM5.8 12.4H18.2V14.4H13.0V18.2A1.6 1.6 0 1 1 11.0 18.2V14.4H5.8V12.4Z" to 1.0f),
        "leaves" to listOf("M12 2.2C12 2.2 19.4 6.6 19.4 13.0C19.4 16.6 16.6 19.0 13.0 19.2V21.8H11.0V19.2C7.4 19.0 4.6 16.6 4.6 13.0C4.6 6.6 12 2.2 12 2.2ZM11.1 7.2V16.8H12.9V7.2H11.1Z" to 1.0f),
        "stars" to listOf("M12 2.0L14.9 8.4L21.8 9.1L16.6 13.7L18.1 20.6L12.0 17.0L5.9 20.6L7.4 13.7L2.2 9.1L9.1 8.4L12 2.0Z" to 1.0f),
        "circles" to listOf("M12 2.8A9.2 9.2 0 1 0 12 21.2A9.2 9.2 0 1 0 12 2.8Z" to 1.0f, "M12 7.2A4.8 4.8 0 1 1 12 16.8A4.8 4.8 0 1 1 12 7.2Z" to 0.25f),
        "triangles" to listOf("M12 2.6L21.6 19.8H2.4L12 2.6Z" to 1.0f),
        "crosses" to listOf("M9.0 2.6H15.0V9.0H21.4V15.0H15.0V21.4H9.0V15.0H2.6V9.0H9.0V2.6Z" to 1.0f),
        "squares" to listOf("M3.6 3.6H20.4V20.4H3.6V3.6Z" to 1.0f),
        "trump" to listOf("M12 1.8L14.2 8.2L20.6 6.2L16.2 11.4L21.8 14.6L15.2 15.2L16.4 21.6L12.0 17.2L7.6 21.6L8.8 15.2L2.2 14.6L7.8 11.4L3.4 6.2L9.8 8.2L12 1.8Z" to 1.0f),
        "excuse" to listOf("M14.8 3.0C10.0 3.4 6.2 7.4 6.2 12.2C6.2 17.2 10.3 21.2 15.3 21.2C17.0 21.2 18.5 20.7 19.8 19.9C15.5 19.5 12.2 16.0 12.2 11.6C12.2 7.9 14.5 4.7 17.8 3.4C16.8 3.1 15.8 3.0 14.8 3.0Z" to 1.0f, "M17.2 6.8L18.1 9.0L20.4 9.2L18.6 10.7L19.1 13.0L17.2 11.8L15.2 13.0L15.7 10.7L14.0 9.2L16.3 9.0Z" to 1.0f),
        "crown" to listOf("M3.0 18.6L4.6 7.4L9.2 11.8L12.0 5.0L14.8 11.8L19.4 7.4L21.0 18.6H3.0ZM4.0 20.0H20.0V21.6H4.0V20.0Z" to 1.0f),
        "joker" to listOf("M4.2 18.4L3.2 8.8L8.4 12.6L12.0 4.6L15.6 12.6L20.8 8.8L19.8 18.4H4.2Z" to 1.0f, "M3.2 6.8A1.6 1.6 0 1 0 3.2 10.0A1.6 1.6 0 1 0 3.2 6.8Z" to 1.0f, "M12.0 2.4A1.7 1.7 0 1 0 12.0 5.8A1.7 1.7 0 1 0 12.0 2.4Z" to 1.0f, "M20.8 6.8A1.6 1.6 0 1 0 20.8 10.0A1.6 1.6 0 1 0 20.8 6.8Z" to 1.0f, "M5.2 19.6H18.8V21.4H5.2V19.6Z" to 1.0f),
        "wild" to listOf("M12 1.8L14.8 9.2L22.2 12.0L14.8 14.8L12.0 22.2L9.2 14.8L1.8 12.0L9.2 9.2L12 1.8Z" to 1.0f),
        "bamboo" to listOf("M10.2 2.6H13.8V7.8H10.2V2.6ZM10.2 9.2H13.8V14.8H10.2V9.2ZM10.2 16.2H13.8V21.4H10.2V16.2Z" to 1.0f, "M14.2 6.2C17.0 5.0 19.4 5.6 20.2 7.2C18.0 8.2 15.8 8.0 14.2 6.2Z" to 0.85f, "M9.8 13.2C7.0 12.0 4.6 12.6 3.8 14.2C6.0 15.2 8.2 15.0 9.8 13.2Z" to 0.85f),
        "characters" to listOf("M4.2 4.2H19.8V7.0H13.4V10.0H18.4V12.6H13.4V18.8C13.4 20.2 12.2 21.2 10.6 21.2H7.2V18.6H10.2V12.6H5.6V10.0H10.6V7.0H4.2V4.2Z" to 1.0f),
        "wind" to listOf("M12 2.4L15.2 9.0L21.6 12.0L15.2 15.0L12.0 21.6L8.8 15.0L2.4 12.0L8.8 9.0L12 2.4ZM12 7.6L10.4 10.4L7.6 12.0L10.4 13.6L12.0 16.4L13.6 13.6L16.4 12.0L13.6 10.4L12 7.6Z" to 1.0f),
        "dragon" to listOf("M5.2 4.0H18.8V16.8H13.4V21.4H10.6V16.8H5.2V4.0ZM8.0 6.8V14.0H16.0V6.8H8.0Z" to 1.0f, "M10.6 8.4H13.4V12.4H10.6V8.4Z" to 1.0f),
        "hana_bright" to listOf("M12 5.4A6.6 6.6 0 1 0 12 18.6A6.6 6.6 0 1 0 12 5.4Z" to 1.0f, "M11.2 1.8H12.8V4.2H11.2V1.8ZM11.2 19.8H12.8V22.2H11.2V19.8ZM1.8 11.2H4.2V12.8H1.8V11.2ZM19.8 11.2H22.2V12.8H19.8V11.2Z" to 0.9f),
        "hana_animal" to listOf("M12 9.4C9.4 5.0 4.0 4.6 3.2 8.2C2.6 11.0 5.6 12.8 8.4 13.0C6.0 14.4 5.4 17.6 7.8 19.0C10.0 20.2 11.4 17.8 12.0 15.6C12.6 17.8 14.0 20.2 16.2 19.0C18.6 17.6 18.0 14.4 15.6 13.0C18.4 12.8 21.4 11.0 20.8 8.2C20.0 4.6 14.6 5.0 12.0 9.4Z" to 1.0f),
        "hana_ribbon" to listOf("M7.0 2.4H17.0V21.6L12.0 18.2L7.0 21.6V2.4ZM9.4 5.4V15.4L12.0 13.8L14.6 15.4V5.4H9.4Z" to 1.0f),
        "hana_chaff" to listOf("M12 2.8C13.6 2.8 14.8 4.4 14.4 6.8L12.0 11.2L9.6 6.8C9.2 4.4 10.4 2.8 12.0 2.8ZM21.2 12.0C21.2 13.6 19.6 14.8 17.2 14.4L12.8 12.0L17.2 9.6C19.6 9.2 21.2 10.4 21.2 12.0ZM12.0 21.2C10.4 21.2 9.2 19.6 9.6 17.2L12.0 12.8L14.4 17.2C14.8 19.6 13.6 21.2 12.0 21.2ZM2.8 12.0C2.8 10.4 4.4 9.2 6.8 9.6L11.2 12.0L6.8 14.4C4.4 14.8 2.8 13.6 2.8 12.0Z" to 1.0f),
        "kabu" to listOf("M12 2.4A9.6 9.6 0 1 0 12 21.6A9.6 9.6 0 1 0 12 2.4ZM12 5.4L18.6 12.0L12.0 18.6L5.4 12.0L12 5.4Z" to 1.0f, "M12 8.4L15.6 12.0L12.0 15.6L8.4 12.0L12 8.4Z" to 0.85f),
        "role" to listOf("M12 2.2L19.2 6.4V15.6L12.0 21.8L4.8 15.6V6.4L12 2.2ZM12 6.2L8.2 8.4V13.8L12.0 17.0L15.8 13.8V8.4L12 6.2Z" to 1.0f),
    )

    /** All canonical vector icon keys registered in this catalog. */
    val allIconKeys: Set<String> = pathSpecs.keys

    /** Builds and caches the Compose [ImageVector] for [iconKey]. */
    @Synchronized
    fun vectorForKey(iconKey: String): ImageVector {
        val key = iconKey.lowercase().takeIf { it in pathSpecs } ?: "stars"
        cache[key]?.let { return it }
        val layers = pathSpecs.getValue(key)
        val built = ImageVector.Builder(
            name = "Suit_$key",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            for ((pathData, alpha) in layers) {
                val nodes = PathParser().parsePathString(pathData).toNodes()
                addPath(
                    pathData = nodes,
                    pathFillType = PathFillType.EvenOdd,
                    fill = SolidColor(Color.Black),
                    fillAlpha = alpha
                )
            }
        }.build()
        cache[key] = built
        return built
    }

    /**
     * Maps any logical card suit ID (from all 22 DeckSystems & 17 Adventurous Custom Suits)
     * plus the active [RegionalSuitSkin] to the corresponding custom SVG vector key.
     */
    fun iconKeyForSuit(suit: String, skin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC): String {
        val upper = suit.trim().uppercase()
        // Deck-specific & bonus symbols always keep their unmistakable silhouette
        when (upper) {
            "STARS" -> return "stars"
            "CIRCLES" -> return "circles"
            "TRIANGLES" -> return "triangles"
            "CROSSES" -> return "crosses"
            "SQUARES" -> return "squares"
            "CRIMSON" -> return "circles"
            "COBALT" -> return "triangles"
            "EMERALD" -> return "squares"
            "AMBER" -> return "diamonds"
            "TRUMP" -> return "trump"
            "EXCUSE" -> return "excuse"
            "CROWN" -> return "crown"
            "JOKER" -> return "joker"
            "WILD", "WILD_SYMBOL" -> return "wild"
            "BAMBOO" -> return "bamboo"
            "CHARACTERS" -> return "characters"
            "WIND" -> return "wind"
            "DRAGON" -> return "dragon"
            "KABU" -> return "kabu"
            "ROLE", "SPECIAL" -> return "role"
            "LEAVES" -> return "leaves"
        }
        return when (skin) {
            RegionalSuitSkin.SWISS_SUITS -> when (upper) {
                "ROSES", "HEARTS" -> "roses"
                "SHIELDS", "SPADES" -> "shields"
                "ACORNS", "CLUBS" -> "acorns"
                "BELLS", "DIAMONDS" -> "bells"
                "COINS" -> "coins"
                "CUPS" -> "cups"
                "SWORDS" -> "swords"
                "BATONS" -> "batons"
                else -> "stars"
            }
            RegionalSuitSkin.GERMAN_SUITS -> when (upper) {
                "CLUBS", "BATONS", "ACORNS" -> "acorns"
                "SPADES", "SWORDS", "SHIELDS" -> "leaves"
                "HEARTS", "CUPS", "ROSES" -> "hearts"
                "DIAMONDS", "COINS", "BELLS" -> "bells"
                else -> "stars"
            }
            RegionalSuitSkin.LATIN_ITALIAN_SPANISH -> when (upper) {
                "COINS", "DIAMONDS" -> "coins"
                "CUPS", "HEARTS" -> "cups"
                "SWORDS", "SPADES" -> "swords"
                "BATONS", "CLUBS" -> "batons"
                "ROSES" -> "roses"
                "SHIELDS" -> "shields"
                "ACORNS" -> "acorns"
                "BELLS" -> "bells"
                else -> "stars"
            }
            else -> when (upper) {
                "SPADES" -> "spades"
                "HEARTS" -> "hearts"
                "DIAMONDS" -> "diamonds"
                "CLUBS" -> "clubs"
                "COINS" -> "coins"
                "CUPS" -> "cups"
                "SWORDS" -> "swords"
                "BATONS" -> "batons"
                "ROSES" -> "roses"
                "SHIELDS" -> "shields"
                "ACORNS" -> "acorns"
                "BELLS" -> "bells"
                else -> "stars"
            }
        }
    }

    fun vectorForSuit(suit: String, skin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC): ImageVector =
        vectorForKey(iconKeyForSuit(suit, skin))

    private val artCache = HashMap<String, ImageVector>()

    /**
     * Bespoke procedural vector artwork for Court Card regalia (Jack/Knight/Under, Queen/Ober, King)
     * and all 12 seasonal Hanafuda/Hwatu months (January Pine through December Paulownia).
     */
    private val artPathSpecs: Map<String, List<Pair<String, Float>>> = linkedMapOf(
        // Court regalia
        "court_jack" to listOf(
            "M12 2.2L15.4 6.6L13.2 8.0V18.4H16.2V20.6H7.8V18.4H10.8V8.0L8.6 6.6L12 2.2Z" to 1.0f,
            "M6.0 9.6C8.2 8.4 9.6 9.8 10.6 11.4H13.4C14.4 9.8 15.8 8.4 18.0 9.6C16.8 12.2 14.8 13.8 12.0 13.8C9.2 13.8 7.2 12.2 6.0 9.6Z" to 0.7f
        ),
        "court_queen" to listOf(
            "M4.0 17.6L5.6 9.0L9.2 12.6L12.0 6.0L14.8 12.6L18.4 9.0L20.0 17.6H4.0Z" to 1.0f,
            "M12.0 3.0A1.5 1.5 0 1 0 12.0 6.0A1.5 1.5 0 1 0 12.0 3.0ZM5.4 6.6A1.2 1.2 0 1 0 5.4 9.0A1.2 1.2 0 1 0 5.4 6.6ZM18.6 6.6A1.2 1.2 0 1 0 18.6 9.0A1.2 1.2 0 1 0 18.6 6.6Z" to 0.9f,
            "M4.8 19.0H19.2V21.0H4.8V19.0Z" to 1.0f
        ),
        "court_king" to listOf(
            "M11.1 2.0H12.9V4.2H14.8V5.8H12.9V7.6H11.1V5.8H9.2V4.2H11.1V2.0Z" to 1.0f,
            "M3.2 17.8L4.8 8.2L8.8 12.2L12.0 7.2L15.2 12.2L19.2 8.2L20.8 17.8H3.2Z" to 1.0f,
            "M4.2 19.2H19.8V21.4H4.2V19.2Z" to 1.0f
        ),
        // 12 Hanafuda / Hwatu monthly floral crests
        "hana_m1" to listOf("M12 2.2L18.2 9.4H14.6L19.4 15.2H13.2V21.6H10.8V15.2H4.6L9.4 9.4H5.8L12 2.2Z" to 1.0f), // Jan: Pine
        "hana_m2" to listOf("M12 3.2A2.6 2.6 0 1 0 12 8.4A2.6 2.6 0 1 0 12 3.2ZM18.6 8.0A2.6 2.6 0 1 0 18.6 13.2A2.6 2.6 0 1 0 18.6 8.0ZM16.0 15.6A2.6 2.6 0 1 0 16.0 20.8A2.6 2.6 0 1 0 16.0 15.6ZM8.0 15.6A2.6 2.6 0 1 0 8.0 20.8A2.6 2.6 0 1 0 8.0 15.6ZM5.4 8.0A2.6 2.6 0 1 0 5.4 13.2A2.6 2.6 0 1 0 5.4 8.0Z" to 0.95f), // Feb: Plum Blossom
        "hana_m3" to listOf("M12 2.4L13.6 7.4L18.8 7.4L14.6 10.6L16.2 15.8L12.0 12.6L7.8 15.8L9.4 10.6L5.2 7.4L10.4 7.4L12 2.4Z" to 1.0f, "M12 9.2A2.2 2.2 0 1 0 12 13.6A2.2 2.2 0 1 0 12 9.2Z" to 0.5f), // Mar: Cherry Blossom
        "hana_m4" to listOf("M5.2 3.0H18.8V5.2H16.6V14.4L15.0 16.4L13.4 14.4V5.2H10.6V18.4L9.0 20.8L7.4 18.4V5.2H5.2V3.0Z" to 1.0f), // Apr: Wisteria
        "hana_m5" to listOf("M12 2.2C14.8 5.2 15.6 9.4 13.4 12.6L18.8 10.2C18.0 13.8 15.6 16.2 13.0 16.8V21.6H11.0V16.8C8.4 16.2 6.0 13.8 5.2 10.2L10.6 12.6C8.4 9.4 9.2 5.2 12 2.2Z" to 1.0f), // May: Iris
        "hana_m6" to listOf("M12 3.0C15.6 3.0 18.6 5.6 19.2 9.0C20.4 10.4 20.6 12.8 19.2 14.4C18.6 18.0 15.6 20.6 12.0 20.6C8.4 20.6 5.4 18.0 4.8 14.4C3.4 12.8 3.6 10.4 4.8 9.0C5.4 5.6 8.4 3.0 12 3.0ZM12 7.4A4.4 4.4 0 1 0 12 16.2A4.4 4.4 0 1 0 12 7.4Z" to 1.0f), // Jun: Peony
        "hana_m7" to listOf("M12 3.2A3.2 3.2 0 1 0 12 9.6A3.2 3.2 0 1 0 12 3.2ZM6.4 10.4A3.2 3.2 0 1 0 6.4 16.8A3.2 3.2 0 1 0 6.4 10.4ZM17.6 10.4A3.2 3.2 0 1 0 17.6 16.8A3.2 3.2 0 1 0 17.6 10.4ZM11.1 13.4H12.9V21.4H11.1V13.4Z" to 1.0f), // Jul: Bush Clover
        "hana_m8" to listOf("M12 3.0A5.8 5.8 0 1 0 12 14.6A5.8 5.8 0 1 0 12 3.0Z" to 1.0f, "M3.2 21.0C5.8 16.4 9.0 14.8 12.0 14.8C15.0 14.8 18.2 16.4 20.8 21.0H3.2Z" to 0.75f), // Aug: Full Moon & Hill
        "hana_m9" to listOf("M12 2.0L13.5 7.2L17.8 3.8L15.8 8.8L21.2 8.2L16.8 11.4L21.6 13.8L16.2 14.2L18.6 19.0L13.8 16.2L12.0 21.6L10.2 16.2L5.4 19.0L7.8 14.2L2.4 13.8L7.2 11.4L2.8 8.2L8.2 8.8L6.2 3.8L10.5 7.2L12 2.0Z" to 1.0f), // Sep: Chrysanthemum
        "hana_m10" to listOf("M12 2.0L14.2 8.2L19.4 6.0L16.8 11.0L21.2 13.4L15.6 15.2L16.2 18.4L13.0 17.2V21.6H11.0V17.2L7.8 18.4L8.4 15.2L2.8 13.4L7.2 11.0L4.6 6.0L9.8 8.2L12 2.0Z" to 1.0f), // Oct: Maple Leaf
        "hana_m11" to listOf("M6.2 3.0C9.4 6.2 9.6 12.4 6.6 19.2L4.8 18.4C7.4 12.6 7.4 7.4 4.8 4.4L6.2 3.0ZM12.0 2.6C15.2 6.2 15.4 13.0 12.4 20.4L10.6 19.6C13.2 13.2 13.2 7.4 10.6 4.0L12.0 2.6ZM17.8 3.0C20.4 6.4 20.6 12.4 17.8 19.0L16.0 18.2C18.4 12.6 18.4 7.6 16.4 4.4L17.8 3.0Z" to 1.0f), // Nov: Willow
        "hana_m12" to listOf("M12 2.4L14.6 7.0H19.4L16.6 11.6L19.4 16.2H14.0L12.0 21.4L10.0 16.2H4.6L7.4 11.6L4.6 7.0H9.4L12 2.4Z" to 1.0f) // Dec: Paulownia
    )

    /** All registered court-card regalia and Hanafuda monthly crest keys (15 emblems). */
    val allArtKeys: Set<String> = artPathSpecs.keys

    @Synchronized
    fun artVectorForKey(artKey: String): ImageVector {
        val key = artKey.lowercase().takeIf { it in artPathSpecs } ?: return vectorForKey(artKey)
        artCache[key]?.let { return it }
        val layers = artPathSpecs.getValue(key)
        val built = ImageVector.Builder(
            name = "CardArt_$key",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            for ((pathData, alpha) in layers) {
                val nodes = PathParser().parsePathString(pathData).toNodes()
                addPath(
                    pathData = nodes,
                    pathFillType = PathFillType.EvenOdd,
                    fill = SolidColor(Color.Black),
                    fillAlpha = alpha
                )
            }
        }.build()
        artCache[key] = built
        return built
    }

    /** Resolves a bespoke court-card regalia crest for J/Q/K/Kn/Cv/U/O court ranks, or null for pip cards. */
    fun courtRegaliaKeyForRank(cornerRank: String): String? = when (cornerRank.trim().uppercase()) {
        "J", "KN", "CV", "U" -> "court_jack"
        "Q", "O" -> "court_queen"
        "K" -> "court_king"
        else -> null
    }

    /** Resolves the seasonal floral crest key (`hana_m1`..`hana_m12`) for a Hanafuda/Hwatu month (1..12). */
    fun hanafudaMonthKey(month: Int): String? =
        if (month in 1..12) "hana_m$month" else null
}

@Composable
fun SuitEmblemIcon(
    iconKey: String,
    tint: Color,
    size: Dp = 18.dp,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    Icon(
        imageVector = SuitVectorIcons.vectorForKey(iconKey),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size)
    )
}

@Composable
fun CardArtEmblemIcon(
    artKey: String,
    tint: Color,
    size: Dp = 28.dp,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    Icon(
        imageVector = SuitVectorIcons.artVectorForKey(artKey),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size)
    )
}
