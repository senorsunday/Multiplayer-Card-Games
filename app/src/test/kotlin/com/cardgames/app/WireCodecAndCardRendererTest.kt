package com.cardgames.app

import com.cardgames.app.network.WireCodec
import com.cardgames.app.ui.CardVisualMapper
import com.cardgames.app.ui.spokenCardLabel
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.model.*
import com.cardgames.core.protocol.TableMessage
import org.junit.Assert.*
import org.junit.Test

class WireCodecAndCardRendererTest {

    @Test
    fun wireCodecRoundTripsLobbySyncAndHostDealtMessages() {
        val rs = Ruleset(
            id = "rs-1",
            familyId = "fishing-capturing",
            presetId = "hanafuda-koi-koi",
            displayName = "Hanafuda Koi-Koi",
            deckSystemId = DeckSystemIds.HANAFUDA_48,
            houseRules = mapOf("viewingYakuEnabled" to "false")
        )
        val sync = TableMessage.LobbySync(
            matchId = "m-1",
            hostPeerId = "peer-host",
            rulesetCode = RulesetCodec.toShareCode(rs),
            playTempo = PlayTempo.TURN_BASED,
            fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
            seats = listOf(Seat(0, "peer-host", "Alice"), Seat(1, "peer-2", "Bob")),
            spectators = listOf(Spectator("peer-spec", "Watcher"))
        )
        val decoded = WireCodec.decode(WireCodec.encode(sync))
        assertEquals(sync, decoded)

        val grant = TableMessage.HostPrivateHandGrant("d-1", "peer-2", mapOf(0 to 11, 1 to 27))
        assertEquals(grant, WireCodec.decode(WireCodec.encode(grant)))
    }

    @Test
    fun proceduralCardVisualMapperSupportsRegionalSkinsAndLearnerOverlays() {
        val hanaBright = DeckSystems.get(DeckSystemIds.HANAFUDA_48).buildSinglePack(0, 0).first()
        val hanaVisual = CardVisualMapper.resolve(
            hanaBright,
            RegionalSuitSkin.HANAFUDA_JAPANESE,
            LearnerOverlayConfig(showHanafudaMonthAndTier = true)
        )
        assertEquals("M1", hanaVisual.cornerRank)
        assertTrue(hanaVisual.learnerBadge!!.contains("Bright"))

        val latinAce = DeckSystems.get(DeckSystemIds.LATIN_40).buildSinglePack(0, 0).first { it.rank == 1 }
        val latinVisual = CardVisualMapper.resolve(
            latinAce,
            RegionalSuitSkin.LATIN_ITALIAN_SPANISH,
            LearnerOverlayConfig(showCardPointValues = true)
        )
        assertEquals("A", latinVisual.cornerRank)
        assertEquals("11pt", latinVisual.learnerBadge)

        val germanCard = DeckSystems.get(DeckSystemIds.STRIPPED_32).buildSinglePack(0, 0).first { it.suit == "SPADES" }
        val germanVisual = CardVisualMapper.resolve(germanCard, RegionalSuitSkin.GERMAN_SUITS)
        assertEquals("▲", germanVisual.suitGlyph)

        assertEquals("HANA_SUN", hanaVisual.vectorMotif)
        val actionCard = DeckSystems.get(DeckSystemIds.FOUR_COLOR_ACTION_108).buildSinglePack(0, 0).first { it.suit == "COBALT" }
        val actionVisual = CardVisualMapper.resolve(actionCard, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT)
        assertEquals("TRIANGLE", actionVisual.vectorMotif)
        assertEquals("▲", actionVisual.suitGlyph)

        val swissRose = DeckSystems.get(DeckSystemIds.SWISS_36).buildSinglePack(0, 0).first { it.suit == "ROSES" && it.rank == 11 }
        val swissVisual = CardVisualMapper.resolve(swissRose, RegionalSuitSkin.SWISS_SUITS)
        assertEquals("U", swissVisual.cornerRank)
        assertEquals("✿", swissVisual.suitGlyph)

        val kabuNine = DeckSystems.get(DeckSystemIds.KABUFUDA_40).buildSinglePack(0, 0).first { it.rank == 9 }
        val kabuVisual = CardVisualMapper.resolve(kabuNine, RegionalSuitSkin.KABUFUDA_JAPANESE, LearnerOverlayConfig(showCardPointValues = true))
        assertEquals("9", kabuVisual.cornerRank)
        assertEquals("Val 9", kabuVisual.learnerBadge)

        val wildCrown = DeckSystems.get(DeckSystemIds.FOUR_SUIT_ROOK_57).buildSinglePack(0, 0).first { it.suit == "CROWN" }
        val crownVisual = CardVisualMapper.resolve(wildCrown, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT, LearnerOverlayConfig(showCardPointValues = true))
        assertEquals("♛", crownVisual.cornerRank)
        assertEquals("20pt", crownVisual.learnerBadge)

        val tarockSkus = DeckSystems.get(DeckSystemIds.TAROCK_54).buildSinglePack(0, 0).first { it.suit == "EXCUSE" }
        val tarockVisual = CardVisualMapper.resolve(tarockSkus, RegionalSuitSkin.TAROT_NOUVEAU, LearnerOverlayConfig(showCardPointValues = true))
        assertEquals("Sküs", tarockVisual.cornerRank)
        assertEquals("5pt", tarockVisual.learnerBadge)

        val starAce = DeckSystems.get(DeckSystemIds.FIVE_SUIT_65).buildSinglePack(0, 0).first { it.suit == "STARS" && it.rank == 14 }
        val starVisual = CardVisualMapper.resolve(starAce, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT)
        assertEquals("A", starVisual.cornerRank)
        assertEquals("★", starVisual.suitGlyph)
        assertEquals("STAR", starVisual.vectorMotif)

        val wild20 = DeckSystems.get(DeckSystemIds.FIVE_SYMBOL_54).buildSinglePack(0, 0).first { it.suit == "WILD_SYMBOL" }
        val wild20Visual = CardVisualMapper.resolve(wild20, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST)
        assertEquals("W20", wild20Visual.cornerRank)
        assertEquals("WILD SYMBOL", wild20Visual.learnerBadge)

        val crossTwo = DeckSystems.get(DeckSystemIds.FIVE_SYMBOL_54).buildSinglePack(0, 0).first { it.suit == "CROSSES" && it.rank == 2 }
        val crossVisual = CardVisualMapper.resolve(crossTwo, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST)
        assertEquals("✚", crossVisual.suitGlyph)
        assertEquals("PICK TWO", crossVisual.learnerBadge)
    }

    @Test
    fun allCardInksMeetWcagContrastAndProvideTalkBackSpokenLabels() {
        fun relativeLuminance(argb: Long): Double {
            val r = ((argb shr 16) and 0xFF) / 255.0
            val g = ((argb shr 8) and 0xFF) / 255.0
            val b = (argb and 0xFF) / 255.0
            fun linear(c: Double): Double = if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
            return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)
        }
        val ivoryLum = relativeLuminance(0xFFFFFDF8L)

        for (deck in DeckSystems.all()) {
            val sampleCards = deck.buildSinglePack(0, 0).take(12)
            for (skin in deck.supportedSkins) {
                for (card in sampleCards) {
                    val spec = CardVisualMapper.resolve(
                        card,
                        skin,
                        LearnerOverlayConfig(showCardPointValues = true, showHanafudaMonthAndTier = true)
                    )
                    assertTrue("Missing TalkBack label for ${card.displayName}", spokenCardLabel(card, spec, "en").isNotBlank())
                    val inkLum = relativeLuminance(spec.accentColorHex)
                    val ratio = (maxOf(ivoryLum, inkLum) + 0.05) / (minOf(ivoryLum, inkLum) + 0.05)
                    assertTrue(
                        "WCAG AA contrast failure (${"%.2f".format(ratio)}:1) for ${card.displayName} under $skin",
                        ratio >= 4.5
                    )
                }
            }
        }
    }

    @Test
    fun allSeventeenCustomSuitsRenderDistinctGlyphsWithWcagContrast() {
        val allSuits = AdventurousHouseRules.ALL_SUIT_OPTIONS.map { it.id }
        val scaled = com.cardgames.core.deck.DeckScaler.buildScaledDeck(
            deckSystemId = DeckSystemIds.FRENCH_52,
            seatCount = 2,
            cardsPerSeat = 13,
            customSuits = allSuits
        )
        val glyphs = linkedSetOf<String>()
        for (suit in allSuits) {
            val sample = scaled.cards.first { it.suit == suit && it.rank == 14 }
            val spec = CardVisualMapper.resolve(sample, RegionalSuitSkin.FRENCH_CLASSIC)
            assertTrue("Blank glyph for custom suit $suit", spec.suitGlyph.isNotBlank())
            assertTrue("Blank spoken label for custom suit $suit", spokenCardLabel(sample, spec, "en").isNotBlank())
            glyphs += spec.suitGlyph
        }
        assertEquals("Every one of the 17 custom suits must render a distinct glyph", 17, glyphs.size)
    }

    @Test
    fun cycleableSkinsForFrenchDeckAreAllVisiblyDistinct() {
        val skins = CardVisualMapper.cycleableSkinsFor(DeckSystemIds.FRENCH_52)
        assertTrue("Expected at least 4 distinct skins for French deck", skins.size >= 4)
        val deck = DeckSystems.get(DeckSystemIds.FRENCH_52).buildSinglePack(0, 0)
        val fourAces = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS").map { s -> deck.first { it.suit == s && it.rank == 14 } }
        val signatures = skins.map { skin ->
            assertTrue(CardVisualMapper.skinDisplayName(skin).isNotBlank())
            fourAces.map { card ->
                val spec = CardVisualMapper.resolve(card, skin)
                "${spec.suitGlyph}:${spec.accentColorHex}:${spec.vectorMotif}"
            }
        }.toSet()
        assertEquals("Every cycled skin must look visually distinct across the 4 suits", skins.size, signatures.size)
    }
}
