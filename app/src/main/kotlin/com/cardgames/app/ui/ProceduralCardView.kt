package com.cardgames.app.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.ui.theme.LocalCardBackPattern
import com.cardgames.app.ui.theme.LocalHighContrast
import com.cardgames.app.ui.theme.LocalReduceMotion
import com.cardgames.core.catalog.CardNames
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.TrickTakingEngine
import com.cardgames.core.games.TableGame
import com.cardgames.core.model.LearnerOverlayConfig
import com.cardgames.core.model.RegionalSuitSkin

data class CardVisualSpec(
    val cornerRank: String,
    val suitGlyph: String,
    val accentColorHex: Long,
    val learnerBadge: String? = null,
    val vectorMotif: String = "DIAMOND",
    val suitIconKey: String = "stars",
    val centerArtKey: String? = null
)

/**
 * Maps any logical [Card] + per-player [RegionalSuitSkin] + [LearnerOverlayConfig]
 * into crisp colorblind-safe, WCAG AA/AAA-verified visual descriptors and custom SVG suit icons (Issue #52).
 *
 * All card inks are verified >= 6.4:1 contrast on Warm Ivory (#FFFDF8), and avoid platform-inconsistent emoji glyphs.
 */
object CardVisualMapper {
    private const val INK_CRIMSON = 0xFFB71C1CL   // 6.46:1 on ivory
    private const val INK_COBALT = 0xFF0D47A1L    // 8.49:1 on ivory
    private const val INK_EMERALD = 0xFF1B5E20L   // 7.74:1 on ivory
    private const val INK_AMBER = 0xFFA63A00L     // 6.40:1 on ivory (WCAG AA pass!)
    private const val INK_PURPLE = 0xFF5E1687L    // 10.65:1 on ivory
    private const val INK_BLACK = 0xFF111111L     // 18.58:1 on ivory
    private const val INK_BROWN = 0xFF4E342EL     // 11.45:1 on ivory

    fun resolve(
        card: Card,
        skin: RegionalSuitSkin,
        learnerOverlay: LearnerOverlayConfig = LearnerOverlayConfig(),
        /** The language of the learner's badge. */
        loc: String = "en"
    ): CardVisualSpec {
        if (card.deckSystemId == DeckSystemIds.HANAFUDA_48) {
            val month = card.attr("month") ?: card.rank.toString()
            val monthInt = month.toIntOrNull() ?: card.rank
            val flower = card.attr("flower") ?: "Flower"
            val tier = card.attr("tier") ?: "CHAFF"
            val tierSign = when (tier) {
                "BRIGHT" -> "★"
                "ANIMAL" -> "◆"
                "RIBBON" -> "▬"
                else -> "•"
            }
            val color = when (tier) {
                "BRIGHT" -> INK_CRIMSON
                "ANIMAL" -> INK_EMERALD
                "RIBBON" -> INK_COBALT
                else -> INK_BLACK
            }
            val motif = when (tier) {
                "BRIGHT" -> "HANA_SUN"
                "RIBBON" -> "HANA_RIBBON"
                "ANIMAL" -> "HANA_FLOWER"
                else -> "HANA_PETAL"
            }
            val iconKey = when (tier) {
                "BRIGHT" -> "hana_bright"
                "ANIMAL" -> "hana_animal"
                "RIBBON" -> "hana_ribbon"
                else -> "hana_chaff"
            }
            return CardVisualSpec(
                cornerRank = "M$month",
                suitGlyph = flower.take(3),
                accentColorHex = color,
                learnerBadge = if (learnerOverlay.showHanafudaMonthAndTier) "${CardNames.format("monthBadgeFormat", loc, monthInt)} $tierSign ${CardNames.flowerKind(tier, loc)}" else null,
                vectorMotif = motif,
                suitIconKey = iconKey,
                centerArtKey = SuitVectorIcons.hanafudaMonthKey(monthInt)
            )
        }

        if (card.deckSystemId == DeckSystemIds.FOUR_COLOR_ACTION_108) {
            val (glyph, color, motif) = when (card.suit) {
                "CRIMSON" -> Triple("●", INK_CRIMSON, "CIRCLE")
                "COBALT" -> Triple("▲", INK_COBALT, "TRIANGLE")
                "EMERALD" -> Triple("■", INK_EMERALD, "SQUARE")
                "AMBER" -> Triple("◆", INK_AMBER, "DIAMOND")
                else -> Triple("✦", INK_PURPLE, "STAR")
            }
            val rankText = card.attr("action") ?: card.rank.toString()
            return CardVisualSpec(
                cornerRank = rankText.take(4),
                suitGlyph = glyph,
                accentColorHex = color,
                learnerBadge = card.attr("action")?.let { CardNames.action(it, loc) ?: it },
                vectorMotif = motif,
                suitIconKey = SuitVectorIcons.iconKeyForSuit(card.suit, skin)
            )
        }

        if (card.deckSystemId == DeckSystemIds.KABUFUDA_40) {
            return CardVisualSpec(
                cornerRank = card.rank.toString(),
                suitGlyph = "札",
                accentColorHex = if (card.rank == 9) INK_CRIMSON else INK_COBALT,
                learnerBadge = if (learnerOverlay.showCardPointValues) CardNames.format("valueFormat", loc, card.rank) else null,
                vectorMotif = "HANA_RIBBON",
                suitIconKey = "kabu"
            )
        }

        if (card.deckSystemId == DeckSystemIds.FOUR_SUIT_ROOK_57) {
            val (glyph, color, motif) = when (card.suit) {
                "CRIMSON" -> Triple("●", INK_CRIMSON, "CIRCLE")
                "COBALT" -> Triple("▲", INK_COBALT, "TRIANGLE")
                "EMERALD" -> Triple("■", INK_EMERALD, "SQUARE")
                "AMBER" -> Triple("◆", INK_AMBER, "DIAMOND")
                else -> Triple("♛", INK_PURPLE, "STAR")
            }
            val pts = card.attr("points")?.takeIf { it != "0" }
            val badge = if (learnerOverlay.showCardPointValues && pts != null) CardNames.format("pointsFormat", loc, pts.toString()) else null
            return CardVisualSpec(
                cornerRank = if (card.suit == "CROWN") "♛" else card.rank.toString(),
                suitGlyph = glyph,
                accentColorHex = color,
                learnerBadge = badge,
                vectorMotif = motif,
                suitIconKey = SuitVectorIcons.iconKeyForSuit(card.suit, skin)
            )
        }

        if (card.deckSystemId == DeckSystemIds.FIVE_SYMBOL_54) {
            val (glyph, color, motif) = when (card.suit) {
                "CIRCLES" -> Triple("●", INK_CRIMSON, "CIRCLE")
                "TRIANGLES" -> Triple("▲", INK_EMERALD, "TRIANGLE")
                "CROSSES" -> Triple("✚", INK_COBALT, "DIAMOND")
                "SQUARES" -> Triple("■", INK_AMBER, "SQUARE")
                "STARS" -> Triple("★", INK_PURPLE, "STAR")
                else -> Triple("✦", INK_PURPLE, "STAR")
            }
            val actionBadge = card.attr("action")?.let { CardNames.action(it, loc) ?: it }
            return CardVisualSpec(
                cornerRank = if (card.suit == "WILD_SYMBOL") "W20" else card.rank.toString(),
                suitGlyph = glyph,
                accentColorHex = color,
                learnerBadge = actionBadge,
                vectorMotif = motif,
                suitIconKey = SuitVectorIcons.iconKeyForSuit(card.suit, skin)
            )
        }

        if (card.deckSystemId == DeckSystemIds.MAHJONG_CARD_136) {
            val (glyph, color, motif) = when (card.suit) {
                "BAMBOO" -> Triple("竹", INK_EMERALD, "TRIANGLE")
                "CHARACTERS" -> Triple("萬", INK_CRIMSON, "SQUARE")
                "CIRCLES" -> Triple("●", INK_COBALT, "CIRCLE")
                "WIND" -> Triple("風", INK_BLACK, "DIAMOND")
                else -> Triple("龍", INK_PURPLE, "STAR")
            }
            val rankText = card.attr("honor")?.take(2) ?: card.rank.toString()
            return CardVisualSpec(
                cornerRank = rankText,
                suitGlyph = glyph,
                accentColorHex = color,
                learnerBadge = card.attr("honor")?.let { CardNames.name(card, loc) },
                vectorMotif = motif,
                suitIconKey = SuitVectorIcons.iconKeyForSuit(card.suit, skin)
            )
        }

        val (glyph, color, motif) = resolveSuitGlyphAndColor(card.suit, skin)
        val rankText = when {
            card.deckSystemId == DeckSystemIds.TAROCK_54 && card.suit == "EXCUSE" -> "Sküs"
            card.deckSystemId == DeckSystemIds.TAROCK_54 && card.suit == "TRUMP" -> when (card.rank) {
                1 -> "I"; 21 -> "XXI"; else -> "T${card.rank}"
            }
            card.deckSystemId == DeckSystemIds.TAROCK_54 -> when (card.rank) {
                1 -> "A"; 11 -> "J"; 12 -> "Kn"; 13 -> "Q"; 14 -> "K"; else -> card.rank.toString()
            }
            card.suit == "TRUMP" -> "T${card.rank}"
            card.suit == "EXCUSE" -> "★0"
            card.suit == "JOKER" -> "JK"
            card.deckSystemId == DeckSystemIds.TAROT_78 -> when (card.rank) {
                1 -> "A"; 11 -> "J"; 12 -> "Cv"; 13 -> "Q"; 14 -> "K"; else -> card.rank.toString()
            }
            card.deckSystemId == DeckSystemIds.LATIN_40 -> when (card.rank) {
                1 -> "A"; 8 -> "Kn"; 9 -> "Cv"; 10 -> "K"; else -> card.rank.toString()
            }
            // Spanish 48-card pack: Sota (10), Caballo (11) and Rey (12), shown like the 40-card courts.
            card.deckSystemId == DeckSystemIds.LATIN_48 -> when (card.rank) {
                1 -> "A"; 10 -> "Kn"; 11 -> "Cv"; 12 -> "K"; else -> card.rank.toString()
            }
            card.deckSystemId == DeckSystemIds.SWISS_36 -> when (card.rank) {
                11 -> "U"; 12 -> "O"; 13 -> "K"; 14 -> "A"; else -> card.rank.toString()
            }
            else -> when (card.rank) {
                11 -> "J"; 12 -> "Q"; 13 -> "K"; 14 -> "A"; else -> card.rank.toString()
            }
        }

        val learnerBadge = if (learnerOverlay.showCardPointValues) {
            when (card.deckSystemId) {
                DeckSystemIds.LATIN_40 -> {
                    val pts = TrickTakingEngine.briscolaCardPoints(card)
                    if (pts > 0) CardNames.format("pointsFormat", loc, pts.toString()) else null
                }
                DeckSystemIds.TAROT_78 -> {
                    val hp = TrickTakingEngine.tarotHalfPoints(card)
                    CardNames.format("pointsFormat", loc, (hp / 2.0).toString())
                }
                DeckSystemIds.TAROCK_54 -> card.attr("tarockPoints")?.let { CardNames.format("pointsFormat", loc, it) }
                else -> null
            }
        } else null

        return CardVisualSpec(
            cornerRank = rankText,
            suitGlyph = glyph,
            accentColorHex = color,
            learnerBadge = learnerBadge,
            vectorMotif = motif,
            suitIconKey = SuitVectorIcons.iconKeyForSuit(card.suit, skin),
            centerArtKey = SuitVectorIcons.courtRegaliaKeyForRank(rankText)
        )
    }

    private fun resolveSuitGlyphAndColor(suit: String, skin: RegionalSuitSkin): Triple<String, Long, String> {
        val fourColor = skin == RegionalSuitSkin.FOUR_COLOR_TOURNAMENT || skin == RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST
        // Bonus & Five-Symbol suits keep unmistakable distinct glyphs under every skin
        when (suit) {
            "STARS" -> return Triple("★", INK_PURPLE, "STAR")
            "CIRCLES" -> return Triple("●", INK_CRIMSON, "CIRCLE")
            "TRIANGLES" -> return Triple("△", INK_EMERALD, "TRIANGLE")
            "CROSSES" -> return Triple("✚", INK_COBALT, "DIAMOND")
            "SQUARES" -> return Triple("■", INK_AMBER, "SQUARE")
            "TRUMP" -> return Triple("▲", INK_PURPLE, "STAR")
        }
        return when (skin) {
            RegionalSuitSkin.SWISS_SUITS -> when (suit) {
                "ROSES", "HEARTS" -> Triple("✿", INK_CRIMSON, "CIRCLE")
                "SHIELDS", "SPADES" -> Triple("◆", INK_COBALT, "SQUARE")
                "ACORNS", "CLUBS" -> Triple("▲", INK_BROWN, "TRIANGLE")
                "BELLS", "DIAMONDS" -> Triple("◍", INK_AMBER, "DIAMOND")
                "COINS" -> Triple("◎", INK_AMBER, "CIRCLE")
                "CUPS" -> Triple("∪", INK_CRIMSON, "HEART")
                "SWORDS" -> Triple("⚔", INK_COBALT, "TRIANGLE")
                "BATONS" -> Triple("▮", INK_EMERALD, "SQUARE")
                else -> Triple("★", INK_PURPLE, "STAR")
            }
            RegionalSuitSkin.GERMAN_SUITS -> when (suit) {
                "CLUBS", "BATONS", "ACORNS" -> Triple("●", INK_BROWN, "CIRCLE")
                "SPADES", "SWORDS", "SHIELDS" -> Triple("▲", INK_EMERALD, "TRIANGLE")
                "HEARTS", "CUPS", "ROSES" -> Triple("♥", INK_CRIMSON, "HEART")
                "DIAMONDS", "COINS", "BELLS" -> Triple("◎", INK_AMBER, "DIAMOND")
                else -> Triple("★", INK_PURPLE, "STAR")
            }
            RegionalSuitSkin.LATIN_ITALIAN_SPANISH -> when (suit) {
                "COINS", "DIAMONDS" -> Triple("◎", INK_AMBER, "CIRCLE")
                "CUPS", "HEARTS" -> Triple("∪", INK_CRIMSON, "HEART")
                "SWORDS", "SPADES" -> Triple("⚔", INK_COBALT, "TRIANGLE")
                "BATONS", "CLUBS" -> Triple("▮", INK_EMERALD, "SQUARE")
                "ROSES" -> Triple("✿", INK_CRIMSON, "CIRCLE")
                "SHIELDS" -> Triple("◆", INK_COBALT, "SQUARE")
                "ACORNS" -> Triple("▲", INK_BROWN, "TRIANGLE")
                "BELLS" -> Triple("◍", INK_AMBER, "DIAMOND")
                else -> Triple("★", INK_PURPLE, "STAR")
            }
            else -> when (suit) {
                "SPADES" -> Triple("♠", INK_BLACK, "TRIANGLE")
                "HEARTS" -> Triple("♥", INK_CRIMSON, "HEART")
                "DIAMONDS" -> Triple("♦", if (fourColor) INK_COBALT else INK_CRIMSON, "DIAMOND")
                "CLUBS" -> Triple("♣", if (fourColor) INK_EMERALD else INK_BLACK, "CIRCLE")
                "COINS" -> Triple("◎", INK_AMBER, "CIRCLE")
                "CUPS" -> Triple("∪", INK_CRIMSON, "HEART")
                "SWORDS" -> Triple("⚔", INK_COBALT, "TRIANGLE")
                "BATONS" -> Triple("▮", INK_EMERALD, "SQUARE")
                "ROSES" -> Triple("✿", INK_CRIMSON, "CIRCLE")
                "SHIELDS" -> Triple("◆", INK_COBALT, "SQUARE")
                "ACORNS" -> Triple("▲", INK_BROWN, "TRIANGLE")
                "BELLS" -> Triple("◍", INK_AMBER, "DIAMOND")
                else -> Triple("★", INK_PURPLE, "STAR")
            }
        }
    }

    /**
     * Returns genuinely visually distinct skins for the in-game Palette toggle so every tap
     * noticeably updates card colors and/or regional suit emblems.
     */
    fun cycleableSkinsFor(deckSystemId: String): List<RegionalSuitSkin> = when (deckSystemId) {
        DeckSystemIds.FRENCH_52,
        DeckSystemIds.FRENCH_54_JOKERS,
        DeckSystemIds.STRIPPED_24,
        DeckSystemIds.STRIPPED_32,
        DeckSystemIds.STRIPPED_36,
        DeckSystemIds.DOUBLED_48,
        DeckSystemIds.DOUBLE_PINOCHLE_80,
        DeckSystemIds.FIVE_SUIT_65,
        DeckSystemIds.SPECIAL_CLIMBING_56 -> listOf(
            RegionalSuitSkin.FRENCH_CLASSIC,
            RegionalSuitSkin.FOUR_COLOR_TOURNAMENT,
            RegionalSuitSkin.GERMAN_SUITS,
            RegionalSuitSkin.SWISS_SUITS,
            RegionalSuitSkin.LATIN_ITALIAN_SPANISH
        )
        DeckSystemIds.LATIN_40,
        DeckSystemIds.LATIN_48 -> listOf(
            RegionalSuitSkin.LATIN_ITALIAN_SPANISH,
            RegionalSuitSkin.FRENCH_CLASSIC,
            RegionalSuitSkin.FOUR_COLOR_TOURNAMENT,
            RegionalSuitSkin.SWISS_SUITS
        )
        DeckSystemIds.SWISS_36 -> listOf(
            RegionalSuitSkin.SWISS_SUITS,
            RegionalSuitSkin.GERMAN_SUITS,
            RegionalSuitSkin.FRENCH_CLASSIC,
            RegionalSuitSkin.FOUR_COLOR_TOURNAMENT
        )
        else -> com.cardgames.core.deck.DeckSystems.get(deckSystemId).supportedSkins.toList()
    }

    fun skinDisplayName(skin: RegionalSuitSkin): String = when (skin) {
        RegionalSuitSkin.FRENCH_CLASSIC -> "Classic French (♠ ♥ ♦ ♣)"
        RegionalSuitSkin.FOUR_COLOR_TOURNAMENT -> "Four-Color Tournament"
        RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST -> "High-Contrast Colorblind"
        RegionalSuitSkin.GERMAN_SUITS -> "German Suits (● ▲ ♥ ◎)"
        RegionalSuitSkin.SWISS_SUITS -> "Swiss Suits (✿ ◆ ▲ ◍)"
        RegionalSuitSkin.LATIN_ITALIAN_SPANISH -> "Latin Suits (◎ ∪ ⚔ ▮)"
        RegionalSuitSkin.HANAFUDA_JAPANESE -> "Japanese Hanafuda"
        RegionalSuitSkin.HANAFUDA_HWATU -> "Korean Hwatu"
        RegionalSuitSkin.TAROT_NOUVEAU -> "Tarot Nouveau"
        RegionalSuitSkin.KABUFUDA_JAPANESE -> "Japanese Kabufuda"
    }
}

private fun DrawScope.drawCardMotif(motif: String, color: Color) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.24f
    when (motif) {
        "HANA_SUN" -> {
            drawCircle(color = color.copy(alpha = 0.20f), radius = r * 1.4f, center = Offset(cx, cy - r * 0.2f))
            drawCircle(color = color.copy(alpha = 0.65f), radius = r * 0.85f, center = Offset(cx, cy - r * 0.2f))
        }
        "HANA_RIBBON" -> {
            drawRect(color = color.copy(alpha = 0.22f), topLeft = Offset(cx - r * 0.55f, cy - r), size = Size(r * 1.1f, r * 2.0f))
            drawRect(color = color, topLeft = Offset(cx - r * 0.55f, cy - r), size = Size(r * 1.1f, r * 2.0f), style = Stroke(width = 2.5f))
        }
        "CIRCLE" -> {
            drawCircle(color = color.copy(alpha = 0.14f), radius = r * 1.15f, center = Offset(cx, cy))
            drawCircle(color = color.copy(alpha = 0.50f), radius = r * 0.85f, center = Offset(cx, cy), style = Stroke(width = 2.5f))
        }
        "SQUARE" -> {
            drawRect(color = color.copy(alpha = 0.15f), topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f))
            drawRect(color = color.copy(alpha = 0.55f), topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f), style = Stroke(width = 2.5f))
        }
        "TRIANGLE" -> {
            val p = Path().apply {
                moveTo(cx, cy - r * 1.1f)
                lineTo(cx + r * 1.05f, cy + r * 0.85f)
                lineTo(cx - r * 1.05f, cy + r * 0.85f)
                close()
            }
            drawPath(p, color = color.copy(alpha = 0.15f))
            drawPath(p, color = color.copy(alpha = 0.55f), style = Stroke(width = 2.5f))
        }
        else -> {
            val p = Path().apply {
                moveTo(cx, cy - r * 1.15f)
                lineTo(cx + r * 0.95f, cy)
                lineTo(cx, cy + r * 1.15f)
                lineTo(cx - r * 0.95f, cy)
                close()
            }
            drawPath(p, color = color.copy(alpha = 0.15f))
            drawPath(p, color = color.copy(alpha = 0.50f), style = Stroke(width = 2.5f))
        }
    }
}

private fun DrawScope.drawCardBack(pattern: CardBackPattern) {
    val w = size.width
    val h = size.height
    when (pattern) {
        CardBackPattern.CLASSIC_LATTICE -> {
            val step = (size.minDimension / 5f).coerceAtLeast(8f)
            var x = -h
            while (x < w + h) {
                drawLine(Color(0xFF2E7D54), Offset(x, 0f), Offset(x + h, h), strokeWidth = 1.6f)
                drawLine(Color(0xFF2E7D54), Offset(x + h, 0f), Offset(x, h), strokeWidth = 1.6f)
                x += step
            }
            drawRect(Color(0xFFF5C249), style = Stroke(width = 2.2f))
            drawCircle(Color(0xFFF5C249), radius = size.minDimension * 0.14f, center = Offset(w / 2f, h / 2f))
        }
        CardBackPattern.ROYAL_TARTAN -> {
            drawRect(Color(0xFF1A3A66))
            val stripe = (size.minDimension / 4f).coerceAtLeast(10f)
            var x = stripe * 0.5f
            while (x < w) {
                drawLine(Color(0xFF8C1D3B), Offset(x, 0f), Offset(x, h), strokeWidth = 4f, alpha = 0.65f)
                x += stripe
            }
            var y = stripe * 0.5f
            while (y < h) {
                drawLine(Color(0xFFF5C249), Offset(0f, y), Offset(w, y), strokeWidth = 2f, alpha = 0.7f)
                y += stripe
            }
            drawRect(Color(0xFFF5C249), style = Stroke(width = 2.2f))
        }
        CardBackPattern.GEOMETRIC_DIAMOND -> {
            val path = Path().apply {
                moveTo(w / 2f, 4f)
                lineTo(w - 4f, h / 2f)
                lineTo(w / 2f, h - 4f)
                lineTo(4f, h / 2f)
                close()
            }
            drawPath(path, color = Color(0xFF2E7D54), alpha = 0.55f)
            drawPath(path, color = Color(0xFFF5C249), style = Stroke(width = 2f))
            drawCircle(Color(0xFFF5C249), radius = size.minDimension * 0.14f, center = Offset(w / 2f, h / 2f))
        }
        CardBackPattern.HANAFUDA_CREST -> {
            drawRect(Color(0xFF3A1219))
            drawRect(Color(0xFFF5C249), style = Stroke(width = 2.4f))
            drawCircle(Color(0xFFD32F2F), radius = size.minDimension * 0.28f, center = Offset(w / 2f, h / 2f))
            drawCircle(Color(0xFFF5C249), radius = size.minDimension * 0.28f, center = Offset(w / 2f, h / 2f), style = Stroke(width = 2f))
            drawCircle(Color(0xFFFFFDF8), radius = size.minDimension * 0.10f, center = Offset(w / 2f, h / 2f))
        }
    }
}

/** What a screen reader says for a face-up card: its name, then the learner's badge if it adds something. */
internal fun spokenCardLabel(card: Card, visual: CardVisualSpec, loc: String): String {
    val name = CardNames.name(card, loc)
    val points = visual.learnerBadge?.takeIf { card.deckSystemId in POINT_BADGE_DECKS }
    return if (points == null) name else "$name, $points"
}

/** What screen readers say for a card, or stack of cards, that can't be played yet. Browsers leave out a stateDescription. */
internal fun spokenUnplayable(name: String, loc: String): String =
    "$name, ${GameplayLocalization.app("notPlayableThisTurn", loc)}"

/** Packs whose badge is what the card is worth; the other badges repeat the card's name. */
private val POINT_BADGE_DECKS = setOf(DeckSystemIds.LATIN_40, DeckSystemIds.TAROT_78, DeckSystemIds.TAROCK_54, DeckSystemIds.FOUR_SUIT_ROOK_57)

/** How far a selected card, or stack of cards, rises out of the hand. */
@Composable
internal fun selectedCardLift(selected: Boolean): State<Dp> {
    val reduceMotion = LocalReduceMotion.current
    return animateDpAsState(
        targetValue = if (selected && !reduceMotion) (-10).dp else 0.dp,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 150),
        label = "cardLift"
    )
}

/**
 * Procedural MIT-licensed Jetpack Compose Card Surface (Issues #52 & #57) with WCAG 2.2 accessibility:
 * - Bespoke SVG vector suit icons for every suit across all 22 Deck Systems
 * - Full TalkBack contentDescription + selection/playability stateDescription
 * - Non-color selection indicator (check badge + lift + bold border)
 * - Honors Reduced Motion (instant state transition when active)
 * - Optional swipe-up-to-play gesture for ergonomic tabletop play
 */
@Composable
fun ProceduralCardView(
    card: Card,
    skin: RegionalSuitSkin,
    learnerOverlay: LearnerOverlayConfig = LearnerOverlayConfig(),
    selected: Boolean = false,
    highlightedLegal: Boolean = true,
    /** Fades a card that can't be played. */
    dimUnplayable: Boolean = true,
    faceDown: Boolean = TableGame.isFaceDown(card),
    width: Dp = LocalCardSize.current.width,
    height: Dp = LocalCardSize.current.height,
    onClick: (() -> Unit)? = null,
    /** On when [onClick] selects the card or puts it back, so that screen readers say whether it is [selected]. */
    togglesSelection: Boolean = false,
    onSwipeUpToPlay: (() -> Unit)? = null,
    /** Runs when the player taps a face-up card that can't be played, e.g. to explain why. */
    onExplainNotPlayable: (() -> Unit)? = null,
    /** Off when the caller lifts the card itself, as part of a stack. */
    liftWhenSelected: Boolean = true
) {
    val uiLoc = LocalAppLocale.current.code
    // Corner indices grow with the card, and partly with the user's text size, but always fit the card.
    val density = LocalDensity.current
    val cornerScale = (width / 80.dp) * density.fontScale.coerceIn(1f, 1.3f)
    val cornerTextSize = with(density) { (13.dp * cornerScale).coerceIn(11.dp, 24.dp).toSp() }
    val cornerIconSize = (13.dp * cornerScale).coerceIn(11.dp, 24.dp)
    val visual = CardVisualMapper.resolve(card, skin, learnerOverlay, uiLoc)
    val accent = Color(visual.accentColorHex)
    val highContrast = LocalHighContrast.current
    val cardBackPattern = LocalCardBackPattern.current

    val liftDp by selectedCardLift(selected && liftWhenSelected)

    val unplayable = !faceDown && !selected && !highlightedLegal
    val cardDescription = when {
        faceDown -> GameplayLocalization.app("faceDownCard", uiLoc)
        unplayable -> spokenUnplayable(spokenCardLabel(card, visual, uiLoc), uiLoc)
        else -> spokenCardLabel(card, visual, uiLoc)
    }
    val playabilityState = when {
        faceDown -> GameplayLocalization.app("hidden", uiLoc)
        selected -> GameplayLocalization.app("selected", uiLoc)
        // A card on the table or in a result isn't there to be played, even where a tap shows more about it.
        !togglesSelection && onSwipeUpToPlay == null -> null
        else -> GameplayLocalization.app("playable", uiLoc)
    }

    val interactiveModifier = if (onClick != null) {
        Modifier.clickable(
            enabled = highlightedLegal || faceDown || onExplainNotPlayable != null,
            role = Role.Button,
            onClickLabel = if (selected) GameplayLocalization.app("deselectCard", uiLoc) else GameplayLocalization.app("selectCard", uiLoc),
            // A card that can't be played stays unplayable: its tap only explains why.
            onClick = if (highlightedLegal || faceDown) onClick else ({ onExplainNotPlayable?.invoke(); Unit })
        )
    } else {
        Modifier
    }

    val swipeModifier = if (onSwipeUpToPlay != null && highlightedLegal && !faceDown) {
        Modifier.pointerInput(card.id, onSwipeUpToPlay) {
            var totalDragY = 0f
            detectVerticalDragGestures(
                onDragStart = { totalDragY = 0f },
                onVerticalDrag = { _, dragAmount -> totalDragY += dragAmount },
                onDragEnd = {
                    if (totalDragY < -48f) {
                        onSwipeUpToPlay()
                    }
                    totalDragY = 0f
                }
            )
        }
    } else {
        Modifier
    }

    val cardBackBase = when (cardBackPattern) {
        CardBackPattern.CLASSIC_LATTICE -> Color(0xFF143525)
        CardBackPattern.ROYAL_TARTAN -> Color(0xFF142947)
        CardBackPattern.GEOMETRIC_DIAMOND -> Color(0xFF143525)
        CardBackPattern.HANAFUDA_CREST -> Color(0xFF3A1219)
    }

    Surface(
        modifier = Modifier
            .width(width)
            .height(height)
            .offset(y = liftDp)
            .alpha(if (highlightedLegal || faceDown || !dimUnplayable) 1f else 0.58f)
            .then(swipeModifier)
            .then(if (togglesSelection) Modifier.spokenAsToggle(selected) else Modifier)
            .then(interactiveModifier)
            .semantics(mergeDescendants = true) {
                contentDescription = cardDescription
                // The description of an unplayable card already says so.
                if (!unplayable) {
                    playabilityState?.let { stateDescription = it }
                    if (onClick != null) this.selected = selected
                }
            },
        shape = RoundedCornerShape(12.dp),
        color = if (faceDown) cardBackBase else Color(0xFFFFFDF8),
        shadowElevation = if (selected) 8.dp else 3.dp,
        border = BorderStroke(
            width = when {
                selected -> 3.dp
                highContrast -> 2.dp
                highlightedLegal && !faceDown -> 1.5.dp
                else -> 1.dp
            },
            color = when {
                selected -> MaterialTheme.colorScheme.tertiary
                highContrast && !faceDown -> Color(0xFF000000)
                highlightedLegal && !faceDown -> accent.copy(alpha = 0.65f)
                else -> Color(0xFF9E9E9E)
            }
        )
    ) {
        if (faceDown) {
            Canvas(modifier = Modifier.fillMaxSize().padding(7.dp)) {
                drawCardBack(cardBackPattern)
            }
        } else {
            Box(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCardMotif(visual.vectorMotif, accent)
                }
                Column(
                    modifier = Modifier.align(Alignment.TopStart),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = visual.cornerRank,
                        color = accent,
                        fontSize = cornerTextSize,
                        lineHeight = cornerTextSize * 1.08f,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    SuitEmblemIcon(
                        iconKey = visual.suitIconKey,
                        tint = accent,
                        size = cornerIconSize
                    )
                }
                // Large cards get the second, upside-down index real cards have, readable from across the table.
                if (width >= 96.dp) {
                    Column(
                        modifier = Modifier.align(Alignment.BottomEnd).rotate(180f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = visual.cornerRank,
                            color = accent,
                            fontSize = cornerTextSize,
                            lineHeight = cornerTextSize * 1.08f,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        SuitEmblemIcon(iconKey = visual.suitIconKey, tint = accent, size = cornerIconSize)
                    }
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(20.dp)
                            .background(MaterialTheme.colorScheme.tertiary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                val centerArt = visual.centerArtKey
                if (centerArt != null && centerArt.startsWith("hana_m")) {
                    CardArtEmblemIcon(
                        artKey = centerArt,
                        tint = accent,
                        size = (width * 0.44f).coerceIn(26.dp, 60.dp),
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else if (centerArt != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        CardArtEmblemIcon(
                            artKey = centerArt,
                            tint = accent.copy(alpha = 0.88f),
                            size = (width * 0.26f).coerceIn(16.dp, 36.dp)
                        )
                        SuitEmblemIcon(
                            iconKey = visual.suitIconKey,
                            tint = accent,
                            size = (width * 0.30f).coerceIn(18.dp, 42.dp)
                        )
                    }
                } else {
                    SuitEmblemIcon(
                        iconKey = visual.suitIconKey,
                        tint = accent,
                        size = (width * 0.36f).coerceIn(22.dp, 52.dp),
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                if (visual.learnerBadge != null) {
                    Surface(
                        color = Color(0xFFF2F5F2),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        Text(
                            text = visual.learnerBadge,
                            color = accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}
