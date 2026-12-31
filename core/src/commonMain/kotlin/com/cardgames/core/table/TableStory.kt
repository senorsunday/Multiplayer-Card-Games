package com.cardgames.core.table

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.RevealedSeatCards
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.model.PlayMode
import com.cardgames.core.multiplayer.TurnWatch

/** What a table screen says about who did what: whose cards lie in the middle, and how a Deal came to its result. */
object TableStory {

    /** Cards on the table that one Player put there together, or that belong to nobody, such as a turned-up trump. */
    data class Played(val seatIndex: Int?, val displayName: String?, val cards: List<Card>)

    /**
     * True for a row beside a Seat whose cards all lie in the middle of the table too, or in the last trick shown there.
     * They show there with that Player's name, so the row need not draw them a second time.
     */
    fun showsInTheMiddle(row: RevealedSeatCards, snapshot: TableUiSnapshot): Boolean {
        if (row.cards.isEmpty()) return false
        val middle = snapshot.tableCards.mapTo(HashSet()) { it.id }
        snapshot.lastCompletedTrickCards.mapTo(middle) { it.second.id }
        return row.cards.all { it.id in middle }
    }

    /** The cards in the middle of the table in the order they lie there, those one Player played side by side as one group. */
    fun played(snapshot: TableUiSnapshot): List<Played> {
        val owner = HashMap<Int, RevealedSeatCards>()
        for (row in snapshot.visibleSeatCards) if (showsInTheMiddle(row, snapshot)) for (card in row.cards) owner[card.id] = row
        val groups = ArrayList<Played>()
        for (card in snapshot.tableCards) {
            val row = owner[card.id]
            val last = groups.lastOrNull()
            if (last != null && row != null && last.seatIndex == row.seatIndex) {
                groups[groups.lastIndex] = last.copy(cards = last.cards + card)
            } else {
                groups += Played(row?.seatIndex, row?.displayName, listOf(card))
            }
        }
        return groups
    }

    /** The lines of the log that say how the points of a finished Deal came about: those after its last play. */
    fun closingLines(snapshot: TableUiSnapshot): List<String> {
        val summary = snapshot.lastDealSummary?.takeIf { snapshot.dealComplete } ?: return emptyList()
        val log = snapshot.recentLog.dropLastWhile { it == summary.headline || it == snapshot.matchWinnerHeadline }
        val lastPlay = summary.boardLabel?.let { log.lastIndexOf(it) } ?: -1
        return if (lastPlay >= 0) log.drop(lastPlay + 1).takeLast(MOST_CLOSING_LINES) else log.takeLast(USUAL_CLOSING_LINES)
    }

    /** True while the table waits for the Player whose hand this screen shows. Races have no turns. */
    fun isViewersTurn(snapshot: TableUiSnapshot): Boolean =
        !snapshot.dealComplete && !snapshot.isSpectatorView && snapshot.activeSeatIndex == snapshot.viewingSeatIndex &&
            TurnWatch.hasTurns(snapshot.preset)

    /** True where somebody else would hear a callout; computer Players have no ears for one. */
    fun hasListeners(snapshot: TableUiSnapshot): Boolean =
        snapshot.playMode != PlayMode.SOLO_AI || snapshot.seats.count { !it.isAi } > 1

    private const val USUAL_CLOSING_LINES = 4
    private const val MOST_CLOSING_LINES = 10
}
