package com.cardgames.core.table

import com.cardgames.core.catalog.CardNames
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.deck.Card
import com.cardgames.core.engine.RevealedSeatCards
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.games.GameText
import com.cardgames.core.games.TableGame
import com.cardgames.core.model.PlayMode
import com.cardgames.core.multiplayer.TurnWatch

/** What a table screen says about who did what: whose cards lie in the middle, and how a Deal came to its result. */
object TableStory {

    /**
     * Cards on the table that one Player put there together, or that belong to nobody, such as a turned-up trump.
     * The cards of a [pile] lie on one another, the last on top. [label] says what they are.
     */
    data class Played(val seatIndex: Int?, val displayName: String?, val cards: List<Card>, val pile: Boolean = false, val label: String? = null)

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

    /**
     * The cards in the middle of the table in the order they lie there: each pile, build or row as one group, and the
     * other cards one Player played side by side as another.
     */
    fun played(snapshot: TableUiSnapshot): List<Played> {
        val owner = HashMap<Int, RevealedSeatCards>()
        for (row in snapshot.visibleSeatCards) if (showsInTheMiddle(row, snapshot)) for (card in row.cards) owner[card.id] = row
        val groups = ArrayList<Played>()
        val piles = snapshot.tablePiles.associateBy { it.start }
        var at = 0
        while (at < snapshot.tableCards.size) {
            val card = snapshot.tableCards[at]
            val row = owner[card.id]
            val pile = piles[at]
            if (pile != null && pile.count in 1..snapshot.tableCards.size - at) {
                val cards = snapshot.tableCards.subList(at, at + pile.count)
                groups += Played(row?.seatIndex, row?.displayName, cards, pile = true, label = pile.label)
                at += pile.count
                continue
            }
            at++
            val last = groups.lastOrNull()
            if (last != null && !last.pile && row != null && last.seatIndex == row.seatIndex) {
                groups[groups.lastIndex] = last.copy(cards = last.cards + card)
            } else {
                groups += Played(row?.seatIndex, row?.displayName, listOf(card))
            }
        }
        return groups
    }

    /**
     * The middle of a table that the Players with [views] look at together: [snapshot] with the cards there as every one
     * of them may see them. A card that only its Player has drawn, as in Cabo or two-player Spades, is not among them.
     */
    fun sharedMiddle(snapshot: TableUiSnapshot, views: List<TableUiSnapshot>): TableUiSnapshot {
        val open = views.map { view -> openCards(view) }
        if (open.isEmpty()) return snapshot
        val shared = open.reduce { all, cards -> all intersect cards }
        val view = views.getOrNull(open.indexOfFirst { it == shared })
            ?: return snapshot.copy(tableCards = snapshot.tableCards.filter { it.id in shared }, tablePiles = emptyList())
        return snapshot.copy(tableCards = view.tableCards, tablePiles = view.tablePiles)
    }

    /** The cards that lie in the middle only for the Player with [view], not in the [shared] one. */
    fun ownMiddleCards(view: TableUiSnapshot, shared: TableUiSnapshot): List<Card> {
        val open = openCards(shared)
        return view.tableCards.filter { !TableGame.isFaceDown(it) && it.id !in open }
    }

    /** The ids of the cards in the hand of [view] that the other Players, who see the table as [others], see too. */
    fun openHandCards(view: TableUiSnapshot, others: List<TableUiSnapshot>): Set<Int> = others.map { other ->
        other.visibleSeatCards.filter { it.seatIndex == view.viewingSeatIndex }.flatMap { it.cards }.filterNot { TableGame.isFaceDown(it) }.mapTo(HashSet()) { it.id }
    }.reduceOrNull { all, cards -> HashSet(all intersect cards) }.orEmpty()

    private fun openCards(view: TableUiSnapshot): Set<Int> = view.tableCards.filterNot { TableGame.isFaceDown(it) }.mapTo(HashSet()) { it.id }

    /** The lines of the log, in the language [loc], that say how the points of a finished Deal came about: those after its last play. */
    fun closingLines(snapshot: TableUiSnapshot, loc: String = "en"): List<String> {
        val summary = snapshot.lastDealSummary?.takeIf { snapshot.dealComplete } ?: return emptyList()
        // A race of a few moves would otherwise tell how it started.
        val start = GameplayLocalization.format("logs", "dealStartedFormat", loc, snapshot.dealNumber, "\n").substringBefore('\n')
        val log = snapshot.recentLog.dropLastWhile { it == summary.headline || it == snapshot.matchWinnerHeadline }
            .let { lines -> lines.drop(lines.indexOfLast { it.startsWith(start) } + 1) }
        val lastPlay = summary.boardLabel?.let { log.lastIndexOf(it) } ?: -1
        return if (lastPlay >= 0) log.drop(lastPlay + 1).takeLast(MOST_CLOSING_LINES) else log.takeLast(USUAL_CLOSING_LINES)
    }

    /** True while the table waits for the Player whose hand this screen shows. Races have no turns. */
    fun isViewersTurn(snapshot: TableUiSnapshot): Boolean =
        !snapshot.dealComplete && !snapshot.isSpectatorView && snapshot.activeSeatIndex == snapshot.viewingSeatIndex &&
            TurnWatch.hasTurns(snapshot.preset)

    /**
     * The Seat the table waits for, or null when it waits for nobody: once the Deal is over, and in games where everybody
     * plays as fast as they can.
     */
    fun seatToPlay(snapshot: TableUiSnapshot): Int? =
        if (snapshot.dealComplete || snapshot.preset.id in allAtOnce) null else snapshot.activeSeatIndex

    /** The part of the status line that is the same for everybody: which Deal it is, or how it ended. */
    fun sharedStatus(snapshot: TableUiSnapshot): String =
        if (snapshot.dealComplete) snapshot.statusBanner else snapshot.statusBanner.substringBefore(STATUS_BREAK)

    /**
     * The rest of it, for the Player who looks: how it stands for them, such as the size of their pile, and what their
     * own row says unless that only repeats the same numbers. Players who share a screen each read their own.
     */
    fun ownStatus(snapshot: TableUiSnapshot): String? = ownStatus(snapshot, snapshot.statusBanner.substringAfter(STATUS_BREAK, ""))

    /**
     * What [ownStatus] says, in the language [loc], that everybody at the table may read too, where [others] is how the
     * other Players see it: without what only the Player is told, such as how many points are left in a hand of Gin
     * Rummy. That stays out also when both hands hold the same number of points and so both lines read the same.
     */
    fun openStatus(snapshot: TableUiSnapshot, others: List<TableUiSnapshot>, loc: String): String? {
        val told = others.map { it.statusBanner.substringAfter(STATUS_BREAK, "").split(STATUS_PART) }
        val ownPoints = ownPoints.map { (key, value) ->
            GameplayLocalization.text("games", key, loc).split(STATUS_PART).first { value in it }.substringBefore(value)
        }
        val open = snapshot.statusBanner.substringAfter(STATUS_BREAK, "").split(STATUS_PART)
            .filter { part -> told.all { part in it } && ownPoints.none { part.startsWith(it) } }
        val note = others.map { noteBeside(snapshot.viewingSeatIndex, it) }.distinct().singleOrNull().orEmpty()
        return ownStatus(snapshot, open.joinToString(STATUS_PART), note)
    }

    private fun ownStatus(snapshot: TableUiSnapshot, status: String, note: String = noteBeside(snapshot.viewingSeatIndex, snapshot)): String? {
        if (snapshot.dealComplete) return null
        val told = NUMBER.findAll(status).mapTo(HashSet()) { it.value } + "0"
        val numbers = NUMBER.findAll(note).map { it.value }.toList()
        val repeats = numbers.isNotEmpty() && status.isNotEmpty() && told.containsAll(numbers)
        return listOf(status, note.takeUnless { repeats }.orEmpty()).filter { it.isNotBlank() }.joinToString(STATUS_BREAK).ifEmpty { null }
    }

    private fun noteBeside(seat: Int, view: TableUiSnapshot): String = view.visibleSeatCards.firstOrNull { it.seatIndex == seat }?.statusNote.orEmpty()

    /**
     * Whether both Players who share one screen keep their cards face up, as they do in a race such as Speed: nobody
     * has time to peek there, and there is little to hide. In a game with turns each hand lies face down until its
     * Player looks.
     */
    fun playsOpenFaceToFace(snapshot: TableUiSnapshot): Boolean = snapshot.seats.size == 2 && !TurnWatch.hasTurns(snapshot.preset)

    /**
     * Whether [label], a button of the Player who looks, names a card of their own hand, as "Pass K♠ 9♥ 2♣" does.
     * Where others see the screen too, such a button gives away a hand that lies face down. So does one that names a
     * card only that Player has [drawn].
     */
    fun namesOwnCard(label: String, snapshot: TableUiSnapshot, loc: String, drawn: List<Card> = emptyList()): Boolean = (snapshot.handCards + drawn).any { card ->
        val index = GameText.cardLabel(card)
        (CardNames.translate(index, loc) ?: index) in label || CardNames.shortName(card, loc) in label
    }

    /**
     * Whether the button [id] with [label] tells others something about a hand that lies face down: it names one of its
     * cards, or the game offers it only to a Player who holds certain cards, as "Ask for 7" in Go Fish.
     */
    fun givesAwayHand(id: String, label: String, snapshot: TableUiSnapshot, loc: String, drawn: List<Card> = emptyList()): Boolean =
        id.substringBefore(':') in heldCardsOnly || (id.startsWith("HALF:") && snapshot.preset.id == "marjapussi") || namesOwnCard(label, snapshot, loc, drawn)

    /** Asking within a rank or set one must hold, singing or declaring a marriage, showing a wedding or four Nines. */
    private val heldCardsOnly = setOf("GF_RANK", "SET", "SING", "MARRY", "OWN", "SEVEN", "WEDDING", "NINES")

    /** Status lines that say what the Player's own cards count, and which of their values that is. */
    private val ownPoints = mapOf("handTotalStatus" to "%2", "knockStatus" to "%2", "ochkoStatus" to "%2", "countStatus" to "%3")

    private const val STATUS_BREAK = " • "
    private const val STATUS_PART = " · "
    private val NUMBER = Regex("\\d+")

    private val allAtOnce = setOf(
        "california-speed", "commodity-pit", "four-of-a-kind-dash", "lightning-deck-race", "nertz", "racing-demon", "speed", "spit",
        "spy-swap-quartets"
    )

    /** The suit that is trumps, or null where there is none or a suit of its own is always trumps, as in Tarot. */
    fun trumpToName(snapshot: TableUiSnapshot): String? = snapshot.activeTrumpSuit.takeIf { it != "TRUMP" }

    /** True where somebody else would hear a callout; computer Players have no ears for one. */
    fun hasListeners(snapshot: TableUiSnapshot): Boolean =
        snapshot.playMode != PlayMode.SOLO_AI || snapshot.seats.count { !it.isAi } > 1

    private const val USUAL_CLOSING_LINES = 4
    private const val MOST_CLOSING_LINES = 10
}
