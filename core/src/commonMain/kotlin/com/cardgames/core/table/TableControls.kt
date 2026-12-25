package com.cardgames.core.table

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableEngine
import com.cardgames.core.engine.TableEngineRouting
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.games.HandOrder
import com.cardgames.core.model.Ruleset

/** Which table controls make sense for a game, so the table never offers one the rules give no meaning to. */
data class TableControls(
    /** Cards form scoring hands or melds, so the Hands button and tap-to-inspect breakdowns apply. */
    val showsScoringHands: Boolean = false,
    /** The cards on the table count towards every hand, as a poker board or a cribbage starter does. */
    val sharesTableCards: Boolean = false,
    /** Only cards already won score, so the cards still in hand are left out of the breakdown. */
    val scoresWonCardsOnly: Boolean = false,
    /** Tapping a trick counts the points in it, even in a game without scoring hands. */
    val countsTrickPoints: Boolean = false,
    /**
     * The player acts on a rank and suits don't matter: cards of one rank stack together and are
     * selected as one, only one rank can be selected, and there is no by-suit sorting.
     */
    val playsByRank: Boolean = false
) {
    /** Whether tapping the cards on the table or in the last trick explains them. */
    val inspectsTable: Boolean get() = sharesTableCards || countsTrickPoints

    companion object {
        fun forGame(preset: PresetMetadata, ruleset: Ruleset = preset.defaultRuleset): TableControls {
            val engine = TableEngineRouting.engineFor(preset, ruleset)
            return TableControls(
                showsScoringHands = when (engine) {
                    TableEngine.POKER, TableEngine.CRIBBAGE -> true
                    TableEngine.GAME -> preset.id in SCORING_HAND_GAMES || preset.id in WON_CARD_GAMES
                    else -> false
                },
                sharesTableCards = engine == TableEngine.POKER || engine == TableEngine.CRIBBAGE || preset.id in BOARD_GAMES,
                scoresWonCardsOnly = preset.id in WON_CARD_GAMES,
                countsTrickPoints = preset.id in TRICK_POINT_GAMES,
                playsByRank = engine == TableEngine.GO_FISH
            )
        }

        /**
         * Games whose hands score as poker hands, melds or a total that
         * [com.cardgames.core.engine.ScoringHandInspector] reads the way the game does. A game it would get
         * wrong, such as a rummy with a wild rank drawn each Deal, stays off the list.
         */
        private val SCORING_HAND_GAMES = setOf(
            // Poker hands and card totals.
            "anaconda-poker", "bull-poker", "crazy-pineapple", "plo5-courchevel", "manila-holdem", "sviten-special",
            "island-stud", "chinese-poker", "whisky-poker", "blackjack", "truco",
            "thirty-one", "knock-thirty-one", "schwimmen-blitz",
            // Sets and runs.
            "arlington-rummy", "biriba-greek", "bolivia-canasta", "buraco", "canasta", "chinchon", "classic-rummy-500",
            "conquian", "continental-rummy", "contract-rummy", "gin-rummy", "hand-and-foot", "hand-rummy-levant",
            "hollywood-gin", "hoola-korean", "kalooki", "knock-rummy", "kowah", "machiavelli-rummy", "oklahoma-gin",
            "queen-city-rum", "remigio-spanish", "samba-canasta", "scala-40", "seven-bridge", "tong-its", "tonk",
            "tranca-brazil",
            // King and Queen marriages.
            "bezique", "polish-bezique", "rubicon-bezique", "pinochle", "double-deck-pinochle", "sixty-six", "schnapsen",
            // Five-card combinations to play.
            "big-two", "capsa-banting", "pusoy-dos"
        )
        private val BOARD_GAMES = setOf("crazy-pineapple", "plo5-courchevel", "manila-holdem", "sviten-special")
        private val WON_CARD_GAMES = setOf("hanafuda-koi-koi", "go-stop-hwatu")
        private val TRICK_POINT_GAMES = setOf("hearts", "french-tarot")
    }
}

/** What one move may take from the hand, so the table never lets a Player pick cards no move can use. */
data class CardPick(
    /** How many cards a move takes; empty when any number may work. */
    val sizes: Set<Int> = emptySet(),
    /** All the cards of a move share one rank. */
    val oneRank: Boolean = false
) {
    /** Whether [count] selected cards could be a move. */
    fun allows(count: Int): Boolean = count > 0 && (sizes.isEmpty() || count in sizes)

    /** The number of cards to pick when it is fixed at more than one, such as three cards to pass. */
    val fixedSize: Int? get() = sizes.singleOrNull()?.takeIf { it > 1 }

    /**
     * The selection after tapping [card] in [hand]. A tap past the limit lets go of the card picked first,
     * so in a game played one card at a time tapping another card simply moves the selection.
     */
    fun toggle(selected: Set<Int>, card: Card, hand: List<Card>): Set<Int> {
        if (card.id in selected) return selected - card.id
        // Cards that have left the hand since they were picked no longer count.
        val together = hand.filter { !oneRank || it.rank == card.rank }.map { it.id }.toSet()
        val kept = selected.filter { it in together }
        val most = sizes.maxOrNull() ?: Int.MAX_VALUE
        return (kept + card.id).takeLast(most).toSet()
    }
}

/** The selection after tapping [card] in the hand this snapshot shows. */
fun TableUiSnapshot.toggleSelection(selected: Set<Int>, card: Card): Set<Int> = when {
    !TableControls.forGame(preset, ruleset).playsByRank -> cardPick.toggle(selected, card, handCards)
    card.id in selected -> emptySet()
    else -> handCards.filter { it.rank == card.rank }.map { it.id }.toSet()
}

/** Whether sorting the hand by suit or by rank is worth offering. */
val TableUiSnapshot.canSortHand: Boolean
    get() = faceDownHandIndices.isEmpty() && handOrder != HandOrder.RANK && handOrder != HandOrder.FIXED

/** The hand in the order the table shows it, by rank when the Player asked for that and the game allows it. */
fun TableUiSnapshot.arrangedHand(byRank: Boolean): List<Card> = when {
    faceDownHandIndices.isNotEmpty() || handOrder == HandOrder.FIXED -> handCards
    byRank || handOrder == HandOrder.RANK -> handCards.sortedWith(compareByDescending<Card> { it.rank }.thenBy { it.suit })
    handOrder == HandOrder.ARRANGED -> handCards
    else -> handCards.sortedWith(compareBy<Card> { it.suit }.thenBy { it.rank })
}
