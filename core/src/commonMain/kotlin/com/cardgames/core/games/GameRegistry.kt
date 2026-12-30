package com.cardgames.core.games

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystems
import com.cardgames.core.model.HouseRuleSpec
import com.cardgames.core.model.Ruleset
import kotlin.random.Random

/** How a preset with its own rules is dealt: [packs] copies of its deck, and the factory for a Deal. */
class GameSpec(
    val packs: (Ruleset, Int) -> Int = { _, _ -> 1 },
    /** Deck the rules need when it differs from the catalog's; null uses the ruleset's deck. */
    val deck: ((Ruleset, Int) -> String)? = null,
    /** House rules the game reads, shown in the lobby in this order. */
    val houseRules: List<HouseRuleSpec> = emptyList(),
    /** Family house rules that still apply (bankroll rules at chip games). */
    val keeps: Set<String> = emptySet(),
    /** Catalog rule keys left over from the stand-in rules. */
    val drops: Set<String> = emptySet(),
    /** Settled in the Play-Chips each Seat carries from Deal to Deal. */
    val chips: Boolean = false,
    /** Width of the grid the hand lies in, for games whose cards keep their places; null shows a fan. */
    val handColumns: Int? = null,
    val create: (GameSetup) -> TableGame
) {
    internal fun withMatchRules(rules: List<HouseRuleSpec>): GameSpec =
        if (rules.isEmpty()) this else GameSpec(packs, deck, houseRules + rules, keeps, drops, chips, handColumns, create)
}

/** Presets that play their own [TableGame], keyed by preset id. */
object GameRegistry {
    private val specs: Map<String, GameSpec> by lazy {
        buildMap {
            putAll(bluffingGames)
            putAll(raceGames)
            putAll(memoryGames)
            putAll(layoutGames)
            putAll(potGames)
            putAll(bankingGames)
            putAll(vyingGames)
            putAll(vyingPokerGames)
            putAll(sheddingGames)
            putAll(matchingGames)
            putAll(climbingGames)
            putAll(durakGames)
            putAll(fishingGames)
            putAll(sweepGames)
            putAll(flowerGames)
            putAll(rummyGames)
            putAll(closedRummyGames)
            putAll(canastaGames)
            putAll(tableRummyGames)
            putAll(smallTrickGames)
            putAll(marriageGames)
            putAll(bidGames)
            putAll(nightGames)
            putAll(cycleGames)
            putAll(flipGames)
            putAll(gridGames)
            putAll(plainTrickGames)
            putAll(exactBidGames)
            putAll(auctionGames)
            putAll(pointTrickGames)
            putAll(jassGames)
            putAll(highTrumpGames)
            putAll(penaltyNightGames)
            putAll(squareGames)
            putAll(threeCardGames)
            putAll(boardStopGames)
            putAll(noddyGames)
            putAll(partyRoleGames)
            putAll(crossTableGames)
            putAll(builtGames)
        }.mapValues { (id, spec) -> spec.withMatchRules(MatchRules.specsFor(id)) }
    }

    fun spec(presetId: String): GameSpec? = specs[presetId]
    fun has(presetId: String): Boolean = presetId in specs

    /** A table of its own per Ruleset, only there to read hands by its rules. The last one is kept, since hands are read again and again. */
    private var reader: Pair<Ruleset, TableGame>? = null

    /** [cards] laid out by the rules of [preset] as [rules] sets them, for explaining a hand; null when the game has no melds. */
    fun layOut(preset: PresetMetadata, rules: Ruleset, cards: List<Card>): HandLayout? {
        val spec = specs[preset.id] ?: return null
        val game = reader?.takeIf { it.first == rules }?.second ?: run {
            val n = preset.minPlayers.coerceAtLeast(2)
            val deck = DeckSystems.get(spec.deck?.invoke(rules, n) ?: preset.defaultRuleset.deckSystemId)
            val packs = (0 until spec.packs(rules, n)).flatMap { deck.buildSinglePack(it, it * 200) }
            spec.create(GameSetup(preset.id, rules, n, packs, 0, 1, List(n) { 0 }, "", List(n) { 0L }, emptySet(), emptySet(), Random(1))).also { reader = rules to it }
        }
        return game.layOut(cards)
    }

    fun handColumns(presetId: String): Int? = specs[presetId]?.handColumns
    /** The catalog games among them. */
    val presetIds: Set<String> get() = specs.keys - builtGames.keys
}
