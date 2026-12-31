package com.cardgames.core.catalog

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.model.AdventurousHouseRules

/**
 * Card names in each language, from the catalog's `cards` section: "Ace of Spades", "As de pique".
 *
 * [Card.displayName] is always English and travels in codes and logs, so [translate] also reads it back.
 */
object CardNames {
    /** The full name of [card], as a screen reader says it. */
    fun name(card: Card, loc: String): String = name(card, loc, short = false)

    /** The rank of [card] on its own, such as "King" or "7", as a hand like a pair of kings is named after. */
    fun rank(card: Card, loc: String): String =
        courtRank(card)?.let { GameplayLocalization.text("hands", "rank_$it", loc) } ?: card.rank.toString()

    /** [card] as logs and tables name it, in the language [loc]. */
    fun shortName(card: Card, loc: String): String = translate(card.displayName, loc) ?: card.displayName

    /** What a flower card counts as: a bright, an animal, a ribbon or chaff. */
    fun flowerKind(tier: String, loc: String): String = text("kind_$tier", loc, fallback = "kind_CHAFF")

    /** What an action card does, such as "Skip", or null for one without a name. */
    fun action(action: String, loc: String): String? =
        if (GameplayLocalization.has(SECTION, "action_$action")) text("action_$action", loc) else null

    fun format(key: String, loc: String, vararg args: Any?): String = GameplayLocalization.format(SECTION, key, loc, *args)

    /**
     * [text] in the language [loc] when it is nothing but English card names (one, several, or several with
     * "+" between them, short indexes included); null otherwise. In English only those change that are written in
     * the capitals of a suit's id, such as "AMBER 7" or "RED Joker".
     */
    fun translate(text: String, loc: String): String? {
        if (text.isEmpty() || loc == CodedText.LOCALE) return null
        if (CatalogLocalizationRegistry.resolveEffectiveLocale(loc).code == "en") return inPlainEnglish(text)
        byEnglishName[text]?.let { return name(it, loc, short = true) }
        if (' ' !in text) return null
        if (" + " in text) {
            val names = text.split(" + ").map { part -> byEnglishName[part]?.let { name(it, loc, short = true) } ?: return null }
            return names.joinToString(" + ")
        }
        val words = text.split(' ')
        val names = ArrayList<String>()
        var at = 0
        while (at < words.size) {
            val length = (minOf(LONGEST_NAME, words.size - at) downTo 1)
                .firstOrNull { words.subList(at, at + it).joinToString(" ") in byEnglishName }
                ?: if (isIndex(words[at])) 0 else return null
            names += if (length == 0) words[at++] else name(byEnglishName.getValue(words.subList(at, at + length).joinToString(" ")), loc, short = true)
            at += length
        }
        return if (names == words) null else names.joinToString(", ")
    }

    /** A short index such as `10♠`, which reads the same in every language. */
    private fun isIndex(word: String): Boolean = word.length > 1 && suitSigns.any { word.endsWith(it) }

    private val suitSigns = AdventurousHouseRules.ALL_SUIT_OPTIONS.map { it.glyph }

    /** [text] without its capitals when every part of it is the name of a card, or null when it has none. */
    private fun inPlainEnglish(text: String): String? {
        if (!capitals.containsMatchIn(text)) return null
        val plain = capitals.replace(text) { it.value.lowercase().replace('_', ' ').replaceFirstChar { c -> c.uppercase() } }
        val names = plainNames
        var rest = plain
        while (rest.isNotEmpty()) {
            val next = names.firstOrNull { rest.startsWith(it) } ?: rest.substringBefore(' ').takeIf { isIndex(it) } ?: return null
            rest = rest.removePrefix(next).removePrefix(" +").trimStart()
        }
        return plain
    }

    private val capitals = Regex("""\b[A-Z][A-Z_0-9]{2,}\b""")

    /** Every card's English name as [inPlainEnglish] writes it, the longest first. */
    private val plainNames: List<String> by lazy {
        byEnglishName.keys.map { name -> capitals.replace(name) { it.value.lowercase().replace('_', ' ').replaceFirstChar { c -> c.uppercase() } } }
            .distinct().sortedByDescending { it.length }
    }

    private const val SECTION = "cards"

    /** Words in the longest [Card.displayName], "Bush Clover Red Ribbon" or "Iris with Eight-Plank Bridge". */
    private const val LONGEST_NAME = 5

    /** One card for each English name, over every pack and every suit a House Rule can add. */
    private val byEnglishName: Map<String, Card> by lazy {
        val packs = DeckSystems.all().flatMap { it.buildSinglePack(0, 0) }
        val ranks = packs.filter { it.deckSystemId == DeckSystemIds.FRENCH_52 && it.suit == "SPADES" }
        val added = AdventurousHouseRules.ALL_SUIT_OPTIONS.flatMap { suit ->
            ranks.map { it.copy(suit = suit.id, displayName = it.displayName.replace("Spades", suit.label)) }
        }
        HashMap<String, Card>().apply { (packs + added).forEach { card -> getOrPut(card.displayName) { card } } }
    }

    private fun text(key: String, loc: String, fallback: String = key): String =
        GameplayLocalization.text(SECTION, if (GameplayLocalization.has(SECTION, key)) key else fallback, loc)

    private fun name(card: Card, loc: String, short: Boolean): String = when (card.deckSystemId) {
        DeckSystemIds.HANAFUDA_48 -> {
            val month = card.attr("month")?.toIntOrNull() ?: card.rank
            val kind = flowerKind(card.attr("tier").orEmpty(), loc)
            val flower = text("flower_$month", loc)
            if (short) format("flowerFormat", loc, flower, kind) else format("monthFlowerFormat", loc, month, flower, kind)
        }
        DeckSystemIds.FOUR_COLOR_ACTION_108 -> {
            val action = card.attr("action")?.let { action(it, loc) }
            if (card.suit == "WILD" && action != null) action else symbolCard(card.suit, action ?: card.rank.toString(), loc)
        }
        DeckSystemIds.KABUFUDA_40 -> format("kabufudaFormat", loc, card.rank)
        DeckSystemIds.FOUR_SUIT_ROOK_57 ->
            if (card.suit == "CROWN") text("crown", loc) else symbolCard(card.suit, card.rank.toString(), loc)
        DeckSystemIds.FIVE_SYMBOL_54 ->
            if (card.suit == "WILD_SYMBOL") text("wild20", loc) else symbolCard(card.suit, card.rank.toString(), loc)
        DeckSystemIds.MAHJONG_CARD_136 -> when (card.suit) {
            "WIND", "DRAGON" -> text("${card.suit.lowercase()}_${card.attr("honor").orEmpty().uppercase()}", loc)
            else -> format("${card.suit.lowercase()}Format", loc, card.rank)
        }
        DeckSystemIds.MICRO_COURT_15 -> GameplayLocalization.text("games", "role_${card.attr("role")}", loc)
        DeckSystemIds.MICRO_COURIER_16 -> GameplayLocalization.text("games", "courier_${card.rank}", loc)
        else -> suitCard(card, loc)
    }

    private fun suitCard(card: Card, loc: String): String {
        val tarock = card.deckSystemId == DeckSystemIds.TAROCK_54
        when (card.suit) {
            "JOKER" -> return text(if (card.attr("color") == "BLACK") "blackJoker" else if (card.attr("color") == "RED") "redJoker" else "joker", loc)
            "SPECIAL" -> return text("special_${card.attr("special")}", loc)
            "EXCUSE" -> return text(if (tarock) "skus" else "fool", loc)
            "TRUMP" -> return when {
                tarock && card.rank == 1 -> text("pagat", loc)
                tarock && card.rank == 21 -> text("mond", loc)
                tarock -> format("tarockFormat", loc, card.rank)
                else -> format("trumpFormat", loc, card.rank)
            }
        }
        val court = courtRank(card)
        val rank = court?.let { text(it, loc) } ?: card.rank.toString()
        val suit = "of_${card.suit}"
        return when {
            !GameplayLocalization.has(SECTION, suit) -> symbolCard(card.suit, rank, loc)
            court != null -> format("faceFormat", loc, rank, text(suit, loc))
            else -> format("numberFormat", loc, rank, text(suit, loc))
        }
    }

    /** A card of a suit that is only a sign or a colour, such as "7 of Circles". */
    private fun symbolCard(suit: String, rank: String, loc: String): String =
        format("symbolFormat", loc, GameplayLocalization.suitName(suit, loc), rank)

    /** The message that names an ace or a court card, or null for a card known by its number. */
    private fun courtRank(card: Card): String? = when (card.deckSystemId) {
        DeckSystemIds.TAROCK_54, DeckSystemIds.TAROT_78 -> when (card.rank) {
            1 -> "ace"; 11 -> "jack"; 12 -> "knight"; 13 -> "queen"; 14 -> "king"; else -> null
        }
        DeckSystemIds.LATIN_40 -> when (card.rank) {
            1 -> "ace"; 8 -> "knave"; 9 -> "knight"; 10 -> "king"; else -> null
        }
        DeckSystemIds.LATIN_48 -> when (card.rank) {
            1 -> "ace"; 10 -> "knave"; 11 -> "knight"; 12 -> "king"; else -> null
        }
        DeckSystemIds.SWISS_36 -> when (card.rank) {
            11 -> "under"; 12 -> "ober"; 13 -> "king"; 14 -> "ace"; else -> null
        }
        else -> when (card.rank) {
            1, 14 -> "ace"; 11 -> "jack"; 12 -> "queen"; 13 -> "king"; else -> null
        }
    }
}
