package com.cardgames.core.model

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.engine.TableEngine
import com.cardgames.core.engine.TableEngineRouting
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.*
import com.cardgames.core.games.GameRegistry

/**
 * Validated deck swap choice for adventurous house rules (Issue #31).
 */
data class DeckSwapOption(
    val deckSystemId: String,
    val label: String,
    val shortNote: String
)

/**
 * Provides safe, validated adventurous house-rule options (adding extra decks, swapping compatible
 * deck types, and reverse rank order) gated per game family so games remain playable and rule-consistent (Issue #31).
 */
object AdventurousHouseRules {

    private val NON_SWAPPABLE_DECKS = setOf(
        DeckSystemIds.HANAFUDA_48,
        DeckSystemIds.MAHJONG_CARD_136,
        DeckSystemIds.MICRO_COURT_15,
        DeckSystemIds.MICRO_COURIER_16,
        DeckSystemIds.KABUFUDA_40,
        DeckSystemIds.FIVE_SYMBOL_54
    )

    private val STANDARD_COMPATIBLE_SWAPS = listOf(
        DeckSwapOption(DeckSystemIds.FRENCH_52, "Standard 52", "Classic 4-suit A–K pack"),
        DeckSwapOption(DeckSystemIds.FRENCH_54_JOKERS, "54 w/ Jokers", "Adds 2 Jokers for wild/trump chaos"),
        DeckSwapOption(DeckSystemIds.STRIPPED_36, "36-Card (6–A)", "Faster deals with higher card density"),
        DeckSwapOption(DeckSystemIds.STRIPPED_32, "32-Card (7–A)", "Piquet / Skat high-card pack"),
        DeckSwapOption(DeckSystemIds.LATIN_40, "40-Card Latin", "Italian/Spanish Coins, Cups, Swords, Batons"),
        DeckSwapOption(DeckSystemIds.LATIN_48, "48-Card Latin", "Extended Spanish 1–12 pack"),
        DeckSwapOption(DeckSystemIds.FIVE_SUIT_65, "5-Suit 65 (+Stars)", "Adds a 5th suit (Stars) for wild table dynamics"),
        DeckSwapOption(DeckSystemIds.DOUBLE_PINOCHLE_80, "80-Card Pinochle", "4× 10–A heavy meld & trick deck")
    )

    /**
     * Returns allowed multi-deck copy overrides (`null` = Auto, `1`, `2`, `3`) for [preset].
     * Micro-role decks and fixed-structure compendiums stay on Auto/single deck to prevent invariant breaks.
     */
    fun allowedDeckCopies(preset: PresetMetadata): List<Int?> {
        // Games with their own rules size and build their own pack.
        if (GameRegistry.has(preset.id)) return listOf(null)
        if (preset.defaultRuleset.deckSystemId in setOf(DeckSystemIds.MICRO_COURT_15, DeckSystemIds.MICRO_COURIER_16)) {
            return listOf(null)
        }
        // Sevens rows hold one card per rank, so a second copy could never be played.
        if (TableEngineRouting.engineFor(preset) == TableEngine.SEVENS) return listOf(null, 1)
        return when (preset.familyId) {
            TrickTakingEngine.FAMILY_ID,
            SheddingClimbingEngine.FAMILY_ID,
            RummyMeldingEngine.FAMILY_ID,
            PokerVyingEngine.FAMILY_ID,
            FishingEngine.FAMILY_ID,
            RealTimeReflexEngine.FAMILY_ID,
            BluffingSocialEngine.FAMILY_ID,
            LayoutAddingEngine.FAMILY_ID -> listOf(null, 1, 2, 3)
            else -> listOf(null, 1, 2)
        }
    }

    /**
     * [allowedDeckCopies] narrowed to the counts that can actually supply a [seatCount]-seat table under
     * [ruleset] (its deck type and custom suits); Auto (`null`) is always kept.
     */
    fun allowedDeckCopies(preset: PresetMetadata, seatCount: Int, ruleset: Ruleset = preset.defaultRuleset): List<Int?> {
        val (perSeat, reserve, _) = TableMatchController.deckSizingFor(preset, ruleset, seatCount)
        val customSuits = parseCustomSuits(ruleset)
        return allowedDeckCopies(preset).filter { copies ->
            copies == null || runCatching {
                DeckScaler.buildScaledDeck(ruleset.deckSystemId, seatCount, perSeat, reserve, copies, customSuits)
            }.isSuccess
        }
    }

    /** Tarot packs carry the oudlers and card points their presets score; they never swap. */
    private val SCORING_LOCKED_DECKS = setOf(DeckSystemIds.TAROT_78, DeckSystemIds.TAROCK_54)

    /** Suits a preset's scorer needs: Hearts-avoidance scoring counts Hearts and the Queen of Spades. */
    fun requiredScoringSuits(ruleset: Ruleset): List<String> =
        if (ruleset.stringRule("scoringMode", "") == ScoringMode.HEARTS_AVOIDANCE.name) listOf("HEARTS", "SPADES") else emptyList()

    /**
     * Returns safe, rule-compatible alternate deck types that [preset] can be played with.
     * Always includes the preset's native deck first.
     */
    fun compatibleDeckSwaps(preset: PresetMetadata): List<DeckSwapOption> {
        val nativeId = preset.defaultRuleset.deckSystemId
        if (nativeId in NON_SWAPPABLE_DECKS || GameRegistry.has(preset.id)) {
            return emptyList()
        }
        val nativeOption = STANDARD_COMPATIBLE_SWAPS.firstOrNull { it.deckSystemId == nativeId }
            ?: DeckSwapOption(nativeId, DeckSystems.get(nativeId).displayName, "Native deck")
        if (nativeId in SCORING_LOCKED_DECKS) {
            return listOf(nativeOption)
        }
        val requiredSuits = requiredScoringSuits(preset.defaultRuleset)
        val candidates = when (preset.familyId) {
            PokerVyingEngine.FAMILY_ID -> listOf(
                DeckSystemIds.FRENCH_52,
                DeckSystemIds.FRENCH_54_JOKERS,
                DeckSystemIds.STRIPPED_36,
                DeckSystemIds.STRIPPED_32,
                DeckSystemIds.FIVE_SUIT_65
            )
            TrickTakingEngine.FAMILY_ID -> listOf(
                DeckSystemIds.FRENCH_52,
                DeckSystemIds.FRENCH_54_JOKERS,
                DeckSystemIds.STRIPPED_36,
                DeckSystemIds.STRIPPED_32,
                DeckSystemIds.LATIN_40,
                DeckSystemIds.FIVE_SUIT_65,
                DeckSystemIds.DOUBLE_PINOCHLE_80
            )
            RummyMeldingEngine.FAMILY_ID,
            SheddingClimbingEngine.FAMILY_ID,
            BluffingSocialEngine.FAMILY_ID,
            RealTimeReflexEngine.FAMILY_ID,
            LayoutAddingEngine.FAMILY_ID -> listOf(
                DeckSystemIds.FRENCH_52,
                DeckSystemIds.FRENCH_54_JOKERS,
                DeckSystemIds.STRIPPED_36,
                DeckSystemIds.LATIN_40,
                DeckSystemIds.LATIN_48,
                DeckSystemIds.FIVE_SUIT_65
            )
            FishingEngine.FAMILY_ID -> listOf(
                DeckSystemIds.FRENCH_52,
                DeckSystemIds.LATIN_40,
                DeckSystemIds.LATIN_48,
                DeckSystemIds.STRIPPED_36
            )
            else -> listOf(DeckSystemIds.FRENCH_52, DeckSystemIds.FRENCH_54_JOKERS)
        }
        val engine = TableEngineRouting.engineFor(preset)
        val usable = when (engine) {
            // Go Fish books need every rank in four suits with no Jokers.
            TableEngine.GO_FISH ->
                candidates.filterNot { it == DeckSystemIds.FRENCH_54_JOKERS || it == DeckSystemIds.FIVE_SUIT_65 }
            // Truco's card hierarchy only covers the Spanish-suited pack it is native to.
            TableEngine.TRUCO -> emptyList()
            // Sevens-style rows open on the anchor rank, so the deck must contain it.
            TableEngine.SEVENS -> candidates.filter { id ->
                id == nativeId || DeckSystems.get(id).buildSinglePack(0, 0).any { card ->
                    LayoutAddingEngine.sevensLayoutRank(card, preset.defaultRuleset) == preset.defaultRuleset.intRule("anchorRank", 7)
                }
            }
            else -> candidates
        }
        val byId = STANDARD_COMPATIBLE_SWAPS.associateBy { it.deckSystemId }
        val result = linkedMapOf<String, DeckSwapOption>()
        result[nativeId] = nativeOption
        for (id in usable) {
            // Skip decks that lack the suits the preset scores (e.g. Hearts on a Latin pack).
            if (!defaultSuitsForDeck(id).containsAll(requiredSuits)) continue
            byId[id]?.let { if (id !in result) result[id] = it }
        }
        return result.values.toList()
    }

    /**
     * True when the family engine safely supports inverting card rank order (low beats high).
     */
    fun supportsReverseRankOrder(preset: PresetMetadata): Boolean =
        preset.familyId in setOf(
            TrickTakingEngine.FAMILY_ID,
            SheddingClimbingEngine.FAMILY_ID,
            RealTimeReflexEngine.FAMILY_ID
        ) && preset.id !in REVERSE_RANK_UNSUPPORTED_PRESETS && !GameRegistry.has(preset.id)

    /** Presets whose special hierarchy does not invert cleanly (Doppelkopf's ordinary trumps, Guan Dan's tubes). */
    private val REVERSE_RANK_UNSUPPORTED_PRESETS = setOf("doppelkopf", "guan-dan")

    /**
     * Descriptor for an individual suit available in the Adventurous "Custom Suits" picker.
     */
    data class SuitOption(
        val id: String,
        val label: String,
        val glyph: String,
        val group: String
    )

    const val CUSTOM_SUITS_RULE_KEY = "customSuits"

    /**
     * Master catalog of all 17 distinct suits across French, Latin, Swiss/German, 5th-Suit,
     * and Five-Symbol deck traditions so players can play with any subset or all suits at once.
     */
    val ALL_SUIT_OPTIONS: List<SuitOption> = listOf(
        // French
        SuitOption("SPADES", "Spades", "♠", "French"),
        SuitOption("HEARTS", "Hearts", "♥", "French"),
        SuitOption("DIAMONDS", "Diamonds", "♦", "French"),
        SuitOption("CLUBS", "Clubs", "♣", "French"),
        // Latin (Italian / Spanish)
        SuitOption("COINS", "Coins", "◎", "Latin"),
        SuitOption("CUPS", "Cups", "∪", "Latin"),
        SuitOption("SWORDS", "Swords", "⚔", "Latin"),
        SuitOption("BATONS", "Batons", "▮", "Latin"),
        // Swiss / German
        SuitOption("ROSES", "Roses", "✿", "Swiss / German"),
        SuitOption("SHIELDS", "Shields", "◆", "Swiss / German"),
        SuitOption("ACORNS", "Acorns", "▲", "Swiss / German"),
        SuitOption("BELLS", "Bells", "◍", "Swiss / German"),
        // 5th-Suit & Five-Symbol
        SuitOption("STARS", "Stars", "★", "Bonus & Symbols"),
        SuitOption("CIRCLES", "Circles", "●", "Bonus & Symbols"),
        SuitOption("TRIANGLES", "Triangles", "△", "Bonus & Symbols"),
        SuitOption("CROSSES", "Crosses", "✚", "Bonus & Symbols"),
        SuitOption("SQUARES", "Squares", "■", "Bonus & Symbols")
    )

    val FRENCH_SUIT_IDS: List<String> = listOf("SPADES", "HEARTS", "DIAMONDS", "CLUBS")
    val LATIN_SUIT_IDS: List<String> = listOf("COINS", "CUPS", "SWORDS", "BATONS")
    val SWISS_SUIT_IDS: List<String> = listOf("ROSES", "SHIELDS", "ACORNS", "BELLS")
    val SYMBOL_SUIT_IDS: List<String> = listOf("STARS", "CIRCLES", "TRIANGLES", "CROSSES", "SQUARES")

    private val NON_CUSTOM_SUIT_DECKS = setOf(
        DeckSystemIds.HANAFUDA_48,
        DeckSystemIds.MAHJONG_CARD_136,
        DeckSystemIds.MICRO_COURT_15,
        DeckSystemIds.MICRO_COURIER_16,
        DeckSystemIds.KABUFUDA_40
    )

    fun supportsCustomSuits(preset: PresetMetadata): Boolean =
        preset.defaultRuleset.deckSystemId !in NON_CUSTOM_SUIT_DECKS && !GameRegistry.has(preset.id)

    /**
     * Resolves the canonical default suit IDs from [ALL_SUIT_OPTIONS] used by a given deck system.
     * Color-only packs (e.g. 4-Color Action / Crown) return an empty list so Default keeps their native colors.
     */
    fun defaultSuitsForDeck(deckSystemId: String): List<String> = when (deckSystemId) {
        DeckSystemIds.LATIN_40,
        DeckSystemIds.LATIN_48 -> LATIN_SUIT_IDS
        DeckSystemIds.SWISS_36 -> SWISS_SUIT_IDS
        DeckSystemIds.FIVE_SUIT_65 -> FRENCH_SUIT_IDS + "STARS"
        DeckSystemIds.FIVE_SYMBOL_54 -> SYMBOL_SUIT_IDS
        DeckSystemIds.FOUR_COLOR_ACTION_108,
        DeckSystemIds.FOUR_SUIT_ROOK_57 -> emptyList()
        in NON_CUSTOM_SUIT_DECKS -> emptyList()
        else -> FRENCH_SUIT_IDS
    }

    /**
     * Returns the suits currently active for [ruleset] in the UI: explicit custom suits if set,
     * otherwise the default suits of [ruleset.deckSystemId].
     */
    fun effectiveSuits(ruleset: Ruleset): List<String> =
        parseCustomSuits(ruleset).ifEmpty { defaultSuitsForDeck(ruleset.deckSystemId) }

    fun parseCustomSuits(ruleset: Ruleset): List<String> {
        val raw = ruleset.houseRules[CUSTOM_SUITS_RULE_KEY].orEmpty().trim()
        if (raw.isEmpty()) return emptyList()
        if (raw.equals("ALL", ignoreCase = true)) return ALL_SUIT_OPTIONS.map { it.id }
        val validIds = ALL_SUIT_OPTIONS.map { it.id }.toSet()
        return raw.split(",")
            .map { it.trim().uppercase() }
            .filter { it in validIds }
            .distinct()
    }

    fun withCustomSuits(ruleset: Ruleset, suitIds: List<String>): Ruleset {
        val clean = suitIds.map { it.trim().uppercase() }.distinct()
        return if (clean.isEmpty()) {
            ruleset.copy(houseRules = ruleset.houseRules - CUSTOM_SUITS_RULE_KEY)
        } else {
            ruleset.withHouseRule(CUSTOM_SUITS_RULE_KEY, clean.joinToString(","))
        }
    }

    /**
     * Toggles a single suit relative to [effectiveSuits], normalizing back to Default (clearing the override)
     * when the resulting set is empty or matches the deck's native default suits.
     */
    fun toggleSuit(ruleset: Ruleset, suitId: String): Ruleset {
        val current = effectiveSuits(ruleset)
        val normalizedId = suitId.trim().uppercase()
        val next = if (normalizedId in current) {
            current.filterNot { it == normalizedId }
        } else {
            current + normalizedId
        }
        return normalizeCustomSuits(ruleset, next)
    }

    /**
     * Non-mutually-exclusive group toggle (French, Latin, Swiss, Symbols):
     * if every suit in [groupSuitIds] is already active, removes that group; otherwise adds the group
     * while preserving all other currently selected suits.
     * Like [toggleSuit], a result that is empty or equals the deck's default suits falls back to Default,
     * so removing the only active group (when it is the deck's own suits) leaves the deck unchanged.
     */
    fun toggleSuitGroup(ruleset: Ruleset, groupSuitIds: List<String>): Ruleset {
        val current = effectiveSuits(ruleset)
        val groupSet = groupSuitIds.map { it.trim().uppercase() }.toSet()
        val allActive = groupSet.isNotEmpty() && groupSet.all { it in current }
        val next = if (allActive) {
            current.filterNot { it in groupSet }
        } else {
            (current + groupSuitIds.map { it.trim().uppercase() }).distinct()
        }
        return normalizeCustomSuits(ruleset, next)
    }

    /** Replaces the suits in play with [suitIds], plus any suit the preset scores. Empty means the deck's own suits. */
    fun withSuitSet(ruleset: Ruleset, suitIds: List<String>): Ruleset =
        normalizeCustomSuits(ruleset, suitIds.map { it.trim().uppercase() }.distinct())

    private fun normalizeCustomSuits(ruleset: Ruleset, requested: List<String>): Ruleset {
        val defaults = defaultSuitsForDeck(ruleset.deckSystemId)
        // Never drop the suits the preset scores (Hearts and Spades for Hearts-avoidance games).
        val next = if (requested.isEmpty()) requested else (requested + requiredScoringSuits(ruleset)).distinct()
        return if (next.isEmpty() || (defaults.isNotEmpty() && next.toSet() == defaults.toSet())) {
            withCustomSuits(ruleset, emptyList())
        } else {
            withCustomSuits(ruleset, next)
        }
    }
}
