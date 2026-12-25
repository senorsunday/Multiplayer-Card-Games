package com.cardgames.core.table

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableEngine
import com.cardgames.core.engine.TableEngineRouting
import com.cardgames.core.model.Ruleset

/** Which table controls make sense for a game, so the table never offers one the rules give no meaning to. */
data class TableControls(
    /** Cards form scoring hands or melds, so the Hands button and tap-to-inspect breakdowns apply. */
    val showsScoringHands: Boolean = true,
    /**
     * The player acts on a rank and suits don't matter: cards of one rank stack together and are
     * selected as one, only one rank can be selected, and there is no by-suit sorting.
     */
    val playsByRank: Boolean = false
) {
    /** The selection after tapping [card] in [hand]. */
    fun toggleSelection(selected: Set<Int>, card: Card, hand: List<Card>): Set<Int> = when {
        !playsByRank -> if (card.id in selected) selected - card.id else selected + card.id
        card.id in selected -> emptySet()
        else -> hand.filter { it.rank == card.rank }.map { it.id }.toSet()
    }

    companion object {
        fun forGame(preset: PresetMetadata, ruleset: Ruleset = preset.defaultRuleset): TableControls =
            when (TableEngineRouting.engineFor(preset, ruleset)) {
                TableEngine.GO_FISH -> TableControls(showsScoringHands = false, playsByRank = true)
                else -> TableControls()
            }
    }
}
