package com.cardgames.core.deck

import com.cardgames.core.model.RegionalSuitSkin

/**
 * Logical card identity independent of client-side Regional Suit Skin.
 */
data class Card(
    val id: Int,
    val deckSystemId: String,
    val copyIndex: Int,
    val suit: String,
    val rank: Int,
    val code: String,
    val displayName: String,
    val attributes: Map<String, String> = emptyMap()
) {
    fun attr(key: String): String? = attributes[key]
}

data class DeckSystem(
    val id: String,
    val displayName: String,
    val singlePackSize: Int,
    val supportedSkins: Set<RegionalSuitSkin>,
    val defaultSkin: RegionalSuitSkin,
    val buildSinglePack: (copyIndex: Int, startId: Int) -> List<Card>
)

object DeckSystemIds {
    const val FRENCH_52 = "french-52"
    const val FRENCH_54_JOKERS = "french-54-jokers"
    const val STRIPPED_24 = "stripped-24"
    const val STRIPPED_32 = "stripped-32"
    const val STRIPPED_36 = "stripped-36"
    const val LATIN_40 = "latin-40"
    const val LATIN_48 = "latin-48"
    const val DOUBLED_48 = "doubled-48"
    const val HANAFUDA_48 = "hanafuda-48"
    const val TAROT_78 = "tarot-78"
    const val FOUR_COLOR_ACTION_108 = "four-color-action-108"
    const val SPECIAL_CLIMBING_56 = "special-climbing-56"
    const val MAHJONG_CARD_136 = "mahjong-card-136"
    const val MICRO_COURT_15 = "micro-court-15"
    const val MICRO_COURIER_16 = "micro-courier-16"
    const val SWISS_36 = "swiss-36"
    const val KABUFUDA_40 = "kabufuda-40"
    const val FOUR_SUIT_ROOK_57 = "four-suit-crown-57"
    const val TAROCK_54 = "tarock-54"
    const val FIVE_SUIT_65 = "five-suit-65"
    const val FIVE_SYMBOL_54 = "five-symbol-54"
    const val DOUBLE_PINOCHLE_80 = "double-pinochle-80"
}

object DeckSystems {
    private val FOUR_SUITS = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")
    private val LATIN_SUITS = listOf("COINS", "CUPS", "SWORDS", "BATONS")

    private fun frenchRankLabel(rank: Int): String = when (rank) {
        11 -> "J"
        12 -> "Q"
        13 -> "K"
        14 -> "A"
        else -> rank.toString()
    }

    private fun latinRankLabel(rank: Int): String = when (rank) {
        1 -> "Ace"
        8 -> "Knave"
        9 -> "Knight"
        10 -> "King"
        else -> rank.toString()
    }

    /** Spanish 48-card pack: the 10, 11 and 12 are the Sota, Caballo and Rey court cards. */
    private fun spanishRankLabel(rank: Int): String = when (rank) {
        1 -> "Ace"
        10 -> "Sota"
        11 -> "Caballo"
        12 -> "Rey"
        else -> rank.toString()
    }

    private fun buildFourSuitPack(
        deckId: String,
        suits: List<String>,
        ranks: List<Int>,
        copyIndex: Int,
        startId: Int,
        rankLabelFn: (Int) -> String = ::frenchRankLabel,
        jokers: Int = 0
    ): List<Card> {
        val cards = mutableListOf<Card>()
        var nextId = startId
        for (suit in suits) {
            for (rank in ranks) {
                val rl = rankLabelFn(rank)
                cards += Card(
                    id = nextId++,
                    deckSystemId = deckId,
                    copyIndex = copyIndex,
                    suit = suit,
                    rank = rank,
                    code = "${suit.first()}$rl",
                    displayName = "$rl of ${suit.lowercase().replaceFirstChar { it.uppercase() }}"
                )
            }
        }
        repeat(jokers) { j ->
            val color = if (j % 2 == 0) "RED" else "BLACK"
            cards += Card(
                id = nextId++,
                deckSystemId = deckId,
                copyIndex = copyIndex,
                suit = "JOKER",
                rank = 15 + j,
                code = "JK${j + 1}",
                displayName = "$color Joker",
                attributes = mapOf("joker" to "true", "color" to color)
            )
        }
        return cards
    }

    // Authentic 48-card Japanese Hanafuda pack: 12 months × 4 cards with Bright/Animal/Ribbon/Chaff tiers.
    private fun buildHanafudaPack(copyIndex: Int, startId: Int): List<Card> {
        data class HanaSpec(val month: Int, val flower: String, val tier: String, val subtype: String, val name: String)
        val specs = listOf(
            // Month 1: Pine
            HanaSpec(1, "Pine", "BRIGHT", "CRANE", "Pine with Crane"),
            HanaSpec(1, "Pine", "RIBBON", "POETRY", "Pine Poetry Ribbon"),
            HanaSpec(1, "Pine", "CHAFF", "PLAIN", "Pine Chaff 1"),
            HanaSpec(1, "Pine", "CHAFF", "PLAIN", "Pine Chaff 2"),
            // Month 2: Plum Blossom
            HanaSpec(2, "Plum", "ANIMAL", "WARBLER", "Plum with Bush Warbler"),
            HanaSpec(2, "Plum", "RIBBON", "POETRY", "Plum Poetry Ribbon"),
            HanaSpec(2, "Plum", "CHAFF", "PLAIN", "Plum Chaff 1"),
            HanaSpec(2, "Plum", "CHAFF", "PLAIN", "Plum Chaff 2"),
            // Month 3: Cherry Blossom
            HanaSpec(3, "Cherry", "BRIGHT", "CURTAIN", "Cherry Blossom Curtain"),
            HanaSpec(3, "Cherry", "RIBBON", "POETRY", "Cherry Poetry Ribbon"),
            HanaSpec(3, "Cherry", "CHAFF", "PLAIN", "Cherry Chaff 1"),
            HanaSpec(3, "Cherry", "CHAFF", "PLAIN", "Cherry Chaff 2"),
            // Month 4: Wisteria
            HanaSpec(4, "Wisteria", "ANIMAL", "CUCKOO", "Wisteria with Cuckoo"),
            HanaSpec(4, "Wisteria", "RIBBON", "RED", "Wisteria Red Ribbon"),
            HanaSpec(4, "Wisteria", "CHAFF", "PLAIN", "Wisteria Chaff 1"),
            HanaSpec(4, "Wisteria", "CHAFF", "PLAIN", "Wisteria Chaff 2"),
            // Month 5: Iris
            HanaSpec(5, "Iris", "ANIMAL", "BRIDGE", "Iris with Eight-Plank Bridge"),
            HanaSpec(5, "Iris", "RIBBON", "RED", "Iris Red Ribbon"),
            HanaSpec(5, "Iris", "CHAFF", "PLAIN", "Iris Chaff 1"),
            HanaSpec(5, "Iris", "CHAFF", "PLAIN", "Iris Chaff 2"),
            // Month 6: Peony
            HanaSpec(6, "Peony", "ANIMAL", "BUTTERFLIES", "Peony with Butterflies"),
            HanaSpec(6, "Peony", "RIBBON", "BLUE", "Peony Blue Ribbon"),
            HanaSpec(6, "Peony", "CHAFF", "PLAIN", "Peony Chaff 1"),
            HanaSpec(6, "Peony", "CHAFF", "PLAIN", "Peony Chaff 2"),
            // Month 7: Bush Clover
            HanaSpec(7, "Clover", "ANIMAL", "BOAR", "Bush Clover with Boar"),
            HanaSpec(7, "Clover", "RIBBON", "RED", "Bush Clover Red Ribbon"),
            HanaSpec(7, "Clover", "CHAFF", "PLAIN", "Bush Clover Chaff 1"),
            HanaSpec(7, "Clover", "CHAFF", "PLAIN", "Bush Clover Chaff 2"),
            // Month 8: Susuki Grass
            HanaSpec(8, "Susuki", "BRIGHT", "MOON", "Susuki Full Moon"),
            HanaSpec(8, "Susuki", "ANIMAL", "GEESE", "Susuki with Geese"),
            HanaSpec(8, "Susuki", "CHAFF", "PLAIN", "Susuki Chaff 1"),
            HanaSpec(8, "Susuki", "CHAFF", "PLAIN", "Susuki Chaff 2"),
            // Month 9: Chrysanthemum
            HanaSpec(9, "Chrysanthemum", "ANIMAL", "SAKE_CUP", "Chrysanthemum Sake Cup"),
            HanaSpec(9, "Chrysanthemum", "RIBBON", "BLUE", "Chrysanthemum Blue Ribbon"),
            HanaSpec(9, "Chrysanthemum", "CHAFF", "PLAIN", "Chrysanthemum Chaff 1"),
            HanaSpec(9, "Chrysanthemum", "CHAFF", "PLAIN", "Chrysanthemum Chaff 2"),
            // Month 10: Maple
            HanaSpec(10, "Maple", "ANIMAL", "DEER", "Maple with Deer"),
            HanaSpec(10, "Maple", "RIBBON", "BLUE", "Maple Blue Ribbon"),
            HanaSpec(10, "Maple", "CHAFF", "PLAIN", "Maple Chaff 1"),
            HanaSpec(10, "Maple", "CHAFF", "PLAIN", "Maple Chaff 2"),
            // Month 11: Willow (Rain)
            HanaSpec(11, "Willow", "BRIGHT", "RAIN_MAN", "Willow Rain Man"),
            HanaSpec(11, "Willow", "ANIMAL", "SWALLOW", "Willow with Swallow"),
            HanaSpec(11, "Willow", "RIBBON", "RED", "Willow Red Ribbon"),
            HanaSpec(11, "Willow", "CHAFF", "LIGHTNING", "Willow Lightning Chaff"),
            // Month 12: Paulownia
            HanaSpec(12, "Paulownia", "BRIGHT", "PHOENIX", "Paulownia with Phoenix"),
            HanaSpec(12, "Paulownia", "CHAFF", "PLAIN", "Paulownia Chaff 1"),
            HanaSpec(12, "Paulownia", "CHAFF", "PLAIN", "Paulownia Chaff 2"),
            HanaSpec(12, "Paulownia", "CHAFF", "PLAIN", "Paulownia Chaff 3")
        )
        return specs.mapIndexed { idx, s ->
            Card(
                id = startId + idx,
                deckSystemId = DeckSystemIds.HANAFUDA_48,
                copyIndex = copyIndex,
                suit = "MONTH_${s.month}",
                rank = s.month,
                code = "M${s.month}-${s.tier.first()}",
                displayName = s.name,
                attributes = mapOf(
                    "month" to s.month.toString(),
                    "flower" to s.flower,
                    "tier" to s.tier,
                    "subtype" to s.subtype
                )
            )
        }
    }

    private fun buildTarot78Pack(copyIndex: Int, startId: Int): List<Card> {
        val cards = mutableListOf<Card>()
        var nextId = startId
        // 4 suits × 14 (1..10, Jack=11, Knight=12, Queen=13, King=14)
        for (suit in FOUR_SUITS) {
            for (rank in 1..14) {
                val rl = when (rank) {
                    11 -> "J"
                    12 -> "C" // Cavalier / Knight
                    13 -> "Q"
                    14 -> "K"
                    else -> rank.toString()
                }
                cards += Card(
                    id = nextId++,
                    deckSystemId = DeckSystemIds.TAROT_78,
                    copyIndex = copyIndex,
                    suit = suit,
                    rank = rank,
                    code = "${suit.first()}$rl",
                    displayName = "$rl of ${suit.lowercase().replaceFirstChar { it.uppercase() }}"
                )
            }
        }
        // 21 numbered Trumps + Fool (Excuse = 0)
        cards += Card(
            id = nextId++,
            deckSystemId = DeckSystemIds.TAROT_78,
            copyIndex = copyIndex,
            suit = "EXCUSE",
            rank = 0,
            code = "EX",
            displayName = "The Fool (Excuse)",
            attributes = mapOf("oudler" to "true")
        )
        for (t in 1..21) {
            val attrs = if (t == 1 || t == 21) mapOf("oudler" to "true") else emptyMap()
            cards += Card(
                id = nextId++,
                deckSystemId = DeckSystemIds.TAROT_78,
                copyIndex = copyIndex,
                suit = "TRUMP",
                rank = t,
                code = "T$t",
                displayName = "Trump $t",
                attributes = attrs
            )
        }
        return cards
    }

    private fun buildFourColorAction108Pack(copyIndex: Int, startId: Int): List<Card> {
        val colors = listOf("CRIMSON", "COBALT", "EMERALD", "AMBER")
        val cards = mutableListOf<Card>()
        var nextId = startId
        for (color in colors) {
            // One 0, two each of 1..9, two each of SKIP/REVERSE/DRAW_2
            cards += Card(nextId++, DeckSystemIds.FOUR_COLOR_ACTION_108, copyIndex, color, 0, "${color.first()}0", "$color 0")
            for (num in 1..9) {
                repeat(2) {
                    cards += Card(nextId++, DeckSystemIds.FOUR_COLOR_ACTION_108, copyIndex, color, num, "${color.first()}$num", "$color $num")
                }
            }
            for ((action, rank) in listOf("SKIP" to 10, "REVERSE" to 11, "DRAW_2" to 12)) {
                repeat(2) {
                    cards += Card(
                        id = nextId++,
                        deckSystemId = DeckSystemIds.FOUR_COLOR_ACTION_108,
                        copyIndex = copyIndex,
                        suit = color,
                        rank = rank,
                        code = "${color.first()}-$action",
                        displayName = "$color $action",
                        attributes = mapOf("action" to action)
                    )
                }
            }
        }
        repeat(4) {
            cards += Card(nextId++, DeckSystemIds.FOUR_COLOR_ACTION_108, copyIndex, "WILD", 13, "W", "Color Shift Wild", mapOf("action" to "WILD"))
        }
        repeat(4) {
            cards += Card(nextId++, DeckSystemIds.FOUR_COLOR_ACTION_108, copyIndex, "WILD", 14, "W+4", "Color Shift Wild +4", mapOf("action" to "WILD_DRAW_4"))
        }
        return cards
    }

    private fun buildSpecialClimbing56Pack(copyIndex: Int, startId: Int): List<Card> {
        val base = buildFourSuitPack(DeckSystemIds.SPECIAL_CLIMBING_56, FOUR_SUITS, (2..14).toList(), copyIndex, startId).toMutableList()
        var nextId = startId + base.size
        base += Card(nextId++, DeckSystemIds.SPECIAL_CLIMBING_56, copyIndex, "SPECIAL", 1, "SP-1", "First Spark (1)", mapOf("special" to "START_ONE"))
        base += Card(nextId++, DeckSystemIds.SPECIAL_CLIMBING_56, copyIndex, "SPECIAL", 0, "SP-H", "Partner Relay", mapOf("special" to "RELAY"))
        base += Card(nextId++, DeckSystemIds.SPECIAL_CLIMBING_56, copyIndex, "SPECIAL", 15, "SP-P", "Wild Phoenix", mapOf("special" to "WILD_HALF"))
        base += Card(nextId, DeckSystemIds.SPECIAL_CLIMBING_56, copyIndex, "SPECIAL", 16, "SP-D", "High Dragon", mapOf("special" to "DRAGON"))
        return base
    }

    private fun buildMahjongCard136Pack(copyIndex: Int, startId: Int): List<Card> {
        val cards = mutableListOf<Card>()
        var nextId = startId
        for (suit in listOf("BAMBOO", "CHARACTERS", "CIRCLES")) {
            for (rank in 1..9) {
                repeat(4) {
                    cards += Card(nextId++, DeckSystemIds.MAHJONG_CARD_136, copyIndex, suit, rank, "${suit.first()}$rank", "$rank of $suit")
                }
            }
        }
        for ((idx, wind) in listOf("EAST", "SOUTH", "WEST", "NORTH").withIndex()) {
            repeat(4) {
                cards += Card(nextId++, DeckSystemIds.MAHJONG_CARD_136, copyIndex, "WIND", 10 + idx, "W-${wind.first()}", "$wind Wind", attributes = mapOf("honor" to wind.lowercase().replaceFirstChar { it.uppercase() }))
            }
        }
        for ((idx, dragon) in listOf("RED", "GREEN", "WHITE").withIndex()) {
            repeat(4) {
                cards += Card(nextId++, DeckSystemIds.MAHJONG_CARD_136, copyIndex, "DRAGON", 20 + idx, "D-${dragon.first()}", "$dragon Dragon", attributes = mapOf("honor" to dragon.lowercase().replaceFirstChar { it.uppercase() }))
            }
        }
        return cards
    }

    private val allSystems: Map<String, DeckSystem> = listOf(
        DeckSystem(
            id = DeckSystemIds.FRENCH_52,
            displayName = "French 52-Card Pack",
            singlePackSize = 52,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.FRENCH_CLASSIC
        ) { copyIdx, startId -> buildFourSuitPack(DeckSystemIds.FRENCH_52, FOUR_SUITS, (2..14).toList(), copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.FRENCH_54_JOKERS,
            displayName = "French 54-Card Pack (with Jokers)",
            singlePackSize = 54,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.FRENCH_CLASSIC
        ) { copyIdx, startId -> buildFourSuitPack(DeckSystemIds.FRENCH_54_JOKERS, FOUR_SUITS, (2..14).toList(), copyIdx, startId, jokers = 2) },

        DeckSystem(
            id = DeckSystemIds.STRIPPED_24,
            displayName = "Stripped 24-Card Pack (9–A)",
            singlePackSize = 24,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.GERMAN_SUITS, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT),
            defaultSkin = RegionalSuitSkin.FRENCH_CLASSIC
        ) { copyIdx, startId -> buildFourSuitPack(DeckSystemIds.STRIPPED_24, FOUR_SUITS, (9..14).toList(), copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.STRIPPED_32,
            displayName = "Stripped 32-Card Pack (7–A)",
            singlePackSize = 32,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.GERMAN_SUITS, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT),
            defaultSkin = RegionalSuitSkin.GERMAN_SUITS
        ) { copyIdx, startId -> buildFourSuitPack(DeckSystemIds.STRIPPED_32, FOUR_SUITS, (7..14).toList(), copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.STRIPPED_36,
            displayName = "Stripped 36-Card Pack (6–A)",
            singlePackSize = 36,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.GERMAN_SUITS, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT),
            defaultSkin = RegionalSuitSkin.FRENCH_CLASSIC
        ) { copyIdx, startId -> buildFourSuitPack(DeckSystemIds.STRIPPED_36, FOUR_SUITS, (6..14).toList(), copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.LATIN_40,
            displayName = "Latin 40-Card Pack (Italian / Spanish)",
            singlePackSize = 40,
            supportedSkins = setOf(RegionalSuitSkin.LATIN_ITALIAN_SPANISH, RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.LATIN_ITALIAN_SPANISH
        ) { copyIdx, startId -> buildFourSuitPack(DeckSystemIds.LATIN_40, LATIN_SUITS, (1..10).toList(), copyIdx, startId, ::latinRankLabel) },

        DeckSystem(
            id = DeckSystemIds.LATIN_48,
            displayName = "Latin 48-Card Pack (Spanish 1–12)",
            singlePackSize = 48,
            supportedSkins = setOf(RegionalSuitSkin.LATIN_ITALIAN_SPANISH, RegionalSuitSkin.FRENCH_CLASSIC),
            defaultSkin = RegionalSuitSkin.LATIN_ITALIAN_SPANISH
        ) { copyIdx, startId -> buildFourSuitPack(DeckSystemIds.LATIN_48, LATIN_SUITS, (1..12).toList(), copyIdx, startId, ::spanishRankLabel) },

        DeckSystem(
            id = DeckSystemIds.DOUBLED_48,
            displayName = "Doubled 48-Card Pack (2× 9–A)",
            singlePackSize = 48,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.GERMAN_SUITS, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT),
            defaultSkin = RegionalSuitSkin.FRENCH_CLASSIC
        ) { copyIdx, startId ->
            val first = buildFourSuitPack(DeckSystemIds.DOUBLED_48, FOUR_SUITS, (9..14).toList(), copyIdx * 2, startId)
            val second = buildFourSuitPack(DeckSystemIds.DOUBLED_48, FOUR_SUITS, (9..14).toList(), copyIdx * 2 + 1, startId + first.size)
            first + second
        },

        DeckSystem(
            id = DeckSystemIds.HANAFUDA_48,
            displayName = "Hanafuda 48-Card Flower Pack",
            singlePackSize = 48,
            supportedSkins = setOf(RegionalSuitSkin.HANAFUDA_JAPANESE, RegionalSuitSkin.HANAFUDA_HWATU),
            defaultSkin = RegionalSuitSkin.HANAFUDA_JAPANESE
        ) { copyIdx, startId -> buildHanafudaPack(copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.TAROT_78,
            displayName = "French Tarot 78-Card Pack",
            singlePackSize = 78,
            supportedSkins = setOf(RegionalSuitSkin.TAROT_NOUVEAU, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.TAROT_NOUVEAU
        ) { copyIdx, startId -> buildTarot78Pack(copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.FOUR_COLOR_ACTION_108,
            displayName = "4-Color Action 108-Card Pack",
            singlePackSize = 108,
            supportedSkins = setOf(RegionalSuitSkin.FOUR_COLOR_TOURNAMENT, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.FOUR_COLOR_TOURNAMENT
        ) { copyIdx, startId -> buildFourColorAction108Pack(copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.SPECIAL_CLIMBING_56,
            displayName = "Special Climbing 56-Card Pack",
            singlePackSize = 56,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT),
            defaultSkin = RegionalSuitSkin.FRENCH_CLASSIC
        ) { copyIdx, startId -> buildSpecialClimbing56Pack(copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.MAHJONG_CARD_136,
            displayName = "Mahjong-Card 136-Card Pack",
            singlePackSize = 136,
            supportedSkins = setOf(RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST
        ) { copyIdx, startId -> buildMahjongCard136Pack(copyIdx, startId) },

        DeckSystem(
            id = DeckSystemIds.MICRO_COURT_15,
            displayName = "Court Intrigue 15-Card Micro-Deck",
            singlePackSize = 15,
            supportedSkins = setOf(RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST
        ) { copyIdx, startId ->
            val roles = listOf("TREASURER", "ASSASSIN", "ENVOY", "CAPTAIN", "WARDEN")
            val out = mutableListOf<Card>()
            var id = startId
            for ((idx, role) in roles.withIndex()) {
                repeat(3) {
                    out += Card(id++, DeckSystemIds.MICRO_COURT_15, copyIdx, "ROLE", idx + 1, role.take(3), role, mapOf("role" to role))
                }
            }
            out
        },

        DeckSystem(
            id = DeckSystemIds.MICRO_COURIER_16,
            displayName = "Royal Courier 16-Card Micro-Deck",
            singlePackSize = 16,
            supportedSkins = setOf(RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST
        ) { copyIdx, startId ->
            val roster = listOf(
                Triple("SCOUT", 1, 5), Triple("SEER", 2, 2), Triple("DUELIST", 3, 2),
                Triple("SHIELD", 4, 2), Triple("ENVOY", 5, 2), Triple("REGENT", 6, 1),
                Triple("CHANCELLOR", 7, 1), Triple("CROWN", 8, 1)
            )
            val out = mutableListOf<Card>()
            var id = startId
            for ((role, rank, count) in roster) {
                repeat(count) {
                    out += Card(id++, DeckSystemIds.MICRO_COURIER_16, copyIdx, "COURIER", rank, "R$rank", "$role ($rank)", mapOf("role" to role))
                }
            }
            out
        },

        DeckSystem(
            id = DeckSystemIds.SWISS_36,
            displayName = "Swiss 36-Card Jass Pack (6–A)",
            singlePackSize = 36,
            supportedSkins = setOf(RegionalSuitSkin.SWISS_SUITS, RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.GERMAN_SUITS),
            defaultSkin = RegionalSuitSkin.SWISS_SUITS
        ) { copyIdx, startId ->
            val swissSuits = listOf("ROSES", "SHIELDS", "ACORNS", "BELLS")
            fun swissRankLabel(r: Int) = when (r) {
                11 -> "Under"
                12 -> "Ober"
                13 -> "King"
                14 -> "Ace"
                else -> r.toString()
            }
            buildFourSuitPack(DeckSystemIds.SWISS_36, swissSuits, (6..14).toList(), copyIdx, startId, ::swissRankLabel)
        },

        DeckSystem(
            id = DeckSystemIds.KABUFUDA_40,
            displayName = "Japanese 40-Card Kabufuda Pack (1–10 × 4)",
            singlePackSize = 40,
            supportedSkins = setOf(RegionalSuitSkin.KABUFUDA_JAPANESE, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.KABUFUDA_JAPANESE
        ) { copyIdx, startId ->
            val out = mutableListOf<Card>()
            var id = startId
            for (rank in 1..10) {
                repeat(4) { copy ->
                    out += Card(
                        id = id++,
                        deckSystemId = DeckSystemIds.KABUFUDA_40,
                        copyIndex = copyIdx,
                        suit = "KABU",
                        rank = rank,
                        code = "K$rank",
                        displayName = "Kabufuda $rank",
                        attributes = mapOf("kabuRank" to rank.toString(), "copy" to (copy + 1).toString())
                    )
                }
            }
            out
        },

        DeckSystem(
            id = DeckSystemIds.FOUR_SUIT_ROOK_57,
            displayName = "4-Color 57-Card Crown Pack (1–14 + Wild Crown)",
            singlePackSize = 57,
            supportedSkins = setOf(RegionalSuitSkin.FOUR_COLOR_TOURNAMENT, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.FOUR_COLOR_TOURNAMENT
        ) { copyIdx, startId ->
            val colors = listOf("CRIMSON", "COBALT", "EMERALD", "AMBER")
            val out = mutableListOf<Card>()
            var id = startId
            for (color in colors) {
                for (rank in 1..14) {
                    val pts = when (rank) { 5 -> "5"; 10, 14 -> "10"; 1 -> "15"; else -> "0" }
                    out += Card(
                        id = id++,
                        deckSystemId = DeckSystemIds.FOUR_SUIT_ROOK_57,
                        copyIndex = copyIdx,
                        suit = color,
                        rank = rank,
                        code = "${color.first()}$rank",
                        displayName = "$color $rank",
                        attributes = mapOf("points" to pts)
                    )
                }
            }
            out += Card(
                id = id,
                deckSystemId = DeckSystemIds.FOUR_SUIT_ROOK_57,
                copyIndex = copyIdx,
                suit = "CROWN",
                rank = 20,
                code = "CRW",
                displayName = "High Crown (Wild Trump)",
                attributes = mapOf("points" to "20", "wildTrump" to "true")
            )
            out
        },

        DeckSystem(
            id = DeckSystemIds.TAROCK_54,
            displayName = "Central European 54-Card Tarock Pack (22 Trumps + 32 Suit Cards)",
            singlePackSize = 54,
            supportedSkins = setOf(RegionalSuitSkin.TAROT_NOUVEAU, RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT),
            defaultSkin = RegionalSuitSkin.TAROT_NOUVEAU
        ) { copyIdx, startId ->
            val out = mutableListOf<Card>()
            var id = startId
            val courtRanks = listOf(11 to "Jack", 12 to "Knight", 13 to "Queen", 14 to "King")
            for (suit in FOUR_SUITS) {
                val pips = if (suit == "SPADES" || suit == "CLUBS") listOf(7, 8, 9, 10) else listOf(1, 2, 3, 4)
                for (r in pips) {
                    val rl = if (r == 1) "A" else r.toString()
                    out += Card(id++, DeckSystemIds.TAROCK_54, copyIdx, suit, r, "${suit.first()}$rl", "$rl of ${suit.lowercase().replaceFirstChar { it.uppercase() }}", mapOf("tarockPoints" to "1"))
                }
                for ((r, label) in courtRanks) {
                    val pts = when (r) { 14 -> "5"; 13 -> "4"; 12 -> "3"; else -> "2" }
                    out += Card(id++, DeckSystemIds.TAROCK_54, copyIdx, suit, r, "${suit.first()}${label.take(2).uppercase()}", "$label of ${suit.lowercase().replaceFirstChar { it.uppercase() }}", mapOf("tarockPoints" to pts))
                }
            }
            for (t in 1..21) {
                val title = when (t) { 1 -> "Pagat (I)"; 21 -> "Mond (XXI)"; else -> "Tarock $t" }
                val honor = if (t == 1 || t == 21) "true" else "false"
                val pts = if (t == 1 || t == 21) "5" else "1"
                out += Card(id++, DeckSystemIds.TAROCK_54, copyIdx, "TRUMP", t, "T$t", title, mapOf("tarockHonor" to honor, "tarockPoints" to pts))
            }
            out += Card(id, DeckSystemIds.TAROCK_54, copyIdx, "EXCUSE", 22, "SKS", "Sküs (Highest Tarock)", mapOf("tarockHonor" to "true", "tarockPoints" to "5"))
            out
        },

        DeckSystem(
            id = DeckSystemIds.FIVE_SUIT_65,
            displayName = "Five-Suit 65-Card Pack (Spades, Hearts, Diamonds, Clubs, Stars)",
            singlePackSize = 65,
            supportedSkins = setOf(RegionalSuitSkin.FOUR_COLOR_TOURNAMENT, RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST),
            defaultSkin = RegionalSuitSkin.FOUR_COLOR_TOURNAMENT
        ) { copyIdx, startId ->
            val fiveSuits = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS", "STARS")
            buildFourSuitPack(DeckSystemIds.FIVE_SUIT_65, fiveSuits, (2..14).toList(), copyIdx, startId)
        },

        DeckSystem(
            id = DeckSystemIds.FIVE_SYMBOL_54,
            displayName = "West African 54-Card Five-Symbol Pack (Circles, Triangles, Crosses, Squares, Stars + Wild 20s)",
            singlePackSize = 54,
            supportedSkins = setOf(RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT),
            defaultSkin = RegionalSuitSkin.COLORBLIND_HIGH_CONTRAST
        ) { copyIdx, startId ->
            val spec = listOf(
                "CIRCLES" to listOf(1, 2, 3, 4, 5, 7, 8, 10, 11, 12, 13, 14),
                "TRIANGLES" to listOf(1, 2, 3, 4, 5, 7, 8, 10, 11, 12, 13, 14),
                "CROSSES" to listOf(1, 2, 3, 5, 7, 10, 11, 13, 14),
                "SQUARES" to listOf(1, 2, 3, 5, 7, 10, 11, 13, 14),
                "STARS" to listOf(1, 2, 3, 4, 5, 7, 8)
            )
            val out = mutableListOf<Card>()
            var id = startId
            for ((symbol, ranks) in spec) {
                for (r in ranks) {
                    val action = when (r) {
                        1 -> "HOLD_ON"
                        2 -> "PICK_TWO"
                        5 -> "PICK_THREE"
                        8 -> "SUSPENSION"
                        14 -> "GENERAL_MARKET"
                        else -> null
                    }
                    val attrs = buildMap<String, String> {
                        if (action != null) put("action", action)
                        if (symbol == "STARS") put("doublePenalty", "true")
                    }
                    out += Card(
                        id = id++,
                        deckSystemId = DeckSystemIds.FIVE_SYMBOL_54,
                        copyIndex = copyIdx,
                        suit = symbol,
                        rank = r,
                        code = "${symbol.first()}$r",
                        displayName = "${symbol.lowercase().replaceFirstChar { it.uppercase() }} $r",
                        attributes = attrs
                    )
                }
            }
            repeat(5) { w ->
                out += Card(
                    id = id++,
                    deckSystemId = DeckSystemIds.FIVE_SYMBOL_54,
                    copyIndex = copyIdx,
                    suit = "WILD_SYMBOL",
                    rank = 20,
                    code = "W20",
                    displayName = "Wild Symbol 20 #${w + 1}",
                    attributes = mapOf("wild" to "true", "action" to "WILD_SYMBOL")
                )
            }
            out
        },

        DeckSystem(
            id = DeckSystemIds.DOUBLE_PINOCHLE_80,
            displayName = "Double-Deck Pinochle 80-Card Pack (4× 10–A, No 9s)",
            singlePackSize = 80,
            supportedSkins = setOf(RegionalSuitSkin.FRENCH_CLASSIC, RegionalSuitSkin.FOUR_COLOR_TOURNAMENT, RegionalSuitSkin.GERMAN_SUITS),
            defaultSkin = RegionalSuitSkin.FRENCH_CLASSIC
        ) { copyIdx, startId ->
            val out = mutableListOf<Card>()
            var id = startId
            repeat(4) { subCopy ->
                val sub = buildFourSuitPack(DeckSystemIds.DOUBLE_PINOCHLE_80, FOUR_SUITS, listOf(10, 11, 12, 13, 14), copyIdx * 4 + subCopy, id)
                out += sub
                id += sub.size
            }
            out
        }
    ).associateBy { it.id }

    fun get(id: String): DeckSystem =
        requireNotNull(allSystems[id]) { "Unknown Deck System: $id" }

    fun all(): List<DeckSystem> = allSystems.values.toList()
}

/**
 * Builds single-pack or auto-scaled multi-pack decks when large tables exceed one pack's capacity.
 */
object DeckScaler {
    /**
     * The most packs one deck is built from. A ruleset can come from another device (a Host's
     * house rules), so a copy count or hand size past this is refused before any card is made.
     */
    const val MAX_DECK_COPIES = 16

    data class ScaledDeck(
        val deckSystem: DeckSystem,
        val copies: Int,
        val cards: List<Card>
    )

    fun buildScaledDeck(
        deckSystemId: String,
        seatCount: Int,
        cardsPerSeat: Int,
        reserveCards: Int = 0,
        explicitCopies: Int? = null,
        customSuits: List<String> = emptyList()
    ): ScaledDeck {
        val system = DeckSystems.get(deckSystemId)
        val requiredCards = seatCount.toLong() * cardsPerSeat + reserveCards

        if (customSuits.isNotEmpty()) {
            val templatePack = system.buildSinglePack(0, 0)
            val specialSuits = setOf("JOKER", "TRUMP", "EXCUSE", "SPECIAL", "WILD", "CROWN", "WILD_SYMBOL")
            val standardCards = templatePack.filter { it.suit !in specialSuits }
            val specialCards = templatePack.filter { it.suit in specialSuits }
            val templateSuit = standardCards.firstOrNull()?.suit
            val rankTemplate = if (templateSuit != null) {
                standardCards.filter { it.suit == templateSuit }
            } else {
                emptyList()
            }
            // A retained native suit keeps its own inventory (e.g. Tarock red suits 1–4 vs black 7–10);
            // only suits the pack does not have borrow the first suit's ranks.
            fun templateFor(suit: String): List<Card> =
                standardCards.filter { it.suit == suit }.ifEmpty { rankTemplate }
            if (rankTemplate.isNotEmpty()) {
                val perCopySize = (customSuits.sumOf { templateFor(it).size } + specialCards.size).coerceAtLeast(1)
                val copies = if (explicitCopies != null) {
                    require(explicitCopies in 1..MAX_DECK_COPIES) { "deckCopies=$explicitCopies is outside 1..$MAX_DECK_COPIES" }
                    require(explicitCopies.toLong() * perCopySize >= requiredCards) {
                        "Explicit deckCopies=$explicitCopies supplies ${explicitCopies * perCopySize} cards, fewer than required $requiredCards"
                    }
                    explicitCopies
                } else {
                    ((requiredCards.toLong() + perCopySize - 1) / perCopySize).coerceIn(1L, MAX_DECK_COPIES + 1L).toInt()
                }
                require(copies <= MAX_DECK_COPIES) { "A deck of $copies packs is more than the $MAX_DECK_COPIES allowed" }
                val cards = mutableListOf<Card>()
                var nextId = 0
                for (copyIdx in 0 until copies) {
                    for (suit in customSuits) {
                        val suitTitle = suit.lowercase().replaceFirstChar { it.uppercase() }
                        for (tmpl in templateFor(suit)) {
                            val rankSuffix = tmpl.code.drop(1).ifBlank { tmpl.rank.toString() }
                            cards += Card(
                                id = nextId++,
                                deckSystemId = deckSystemId,
                                copyIndex = copyIdx,
                                suit = suit,
                                rank = tmpl.rank,
                                code = "${suit.take(2)}$rankSuffix",
                                displayName = "${tmpl.displayName.substringBefore(" of ")} of $suitTitle",
                                attributes = tmpl.attributes
                            )
                        }
                    }
                    for (sp in specialCards) {
                        cards += sp.copy(id = nextId++, copyIndex = copyIdx)
                    }
                }
                return ScaledDeck(system, copies, cards)
            }
        }

        val copies = if (explicitCopies != null) {
            require(explicitCopies in 1..MAX_DECK_COPIES) { "deckCopies=$explicitCopies is outside 1..$MAX_DECK_COPIES" }
            require(explicitCopies.toLong() * system.singlePackSize >= requiredCards) {
                "Explicit deckCopies=$explicitCopies supplies ${explicitCopies * system.singlePackSize} cards, fewer than required $requiredCards"
            }
            explicitCopies
        } else {
            ((requiredCards.toLong() + system.singlePackSize - 1) / system.singlePackSize).coerceIn(1L, MAX_DECK_COPIES + 1L).toInt()
        }
        require(copies <= MAX_DECK_COPIES) { "A deck of $copies packs is more than the $MAX_DECK_COPIES allowed" }
        val cards = mutableListOf<Card>()
        var nextId = 0
        for (copyIdx in 0 until copies) {
            val pack = system.buildSinglePack(copyIdx, nextId)
            cards.addAll(pack)
            nextId += pack.size
        }
        return ScaledDeck(system, copies, cards)
    }
}
