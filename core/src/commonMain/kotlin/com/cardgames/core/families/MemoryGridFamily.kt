package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*

/**
 * Parameterized Memory, Grid & Exchange Family Engine.
 * Covers 4/6/9-Card Golf, Cabo / Cambio, 31 (Scat), and Cuckoo / Chase the Ace (3-16+).
 */
object MemoryGridEngine {
    const val FAMILY_ID = "memory-grid"

    /**
     * Grid games where the opening two cards are peeked at privately and every card stays face down
     * until the end: their revealed slots are known only to the owner, so no other seat may see them.
     */
    val PRIVATE_PEEK_PRESET_IDS = setOf("cabo-cambio", "four-card-peek-swap")

    /** Golf presets whose match is nine Deals ("holes"), won by the lowest cumulative score. */
    val NINE_HOLE_PRESET_IDS = setOf("golf-grid", "six-card-golf", "nine-card-golf")

    fun golfCardPoints(card: Card, ruleset: Ruleset): Int = when {
        card.suit == "JOKER" -> ruleset.intRule("jokerPoints", -2)
        card.rank == 13 && card.suit in setOf("HEARTS", "DIAMONDS") && ruleset.boolRule("redKingsNegativeOne", false) -> -1
        card.rank == 13 -> ruleset.intRule("kingPoints", 0)
        card.rank == 2 && ruleset.boolRule("twosNegativeTwo", false) -> -2
        card.rank == 14 -> 1
        card.rank >= 10 -> 10
        else -> card.rank
    }

    /**
     * Scores a 2-row or 3-row Golf/Cabo grid; matching columns cancel to 0 when enabled.
     */
    fun scoreGolfGrid(gridRows: List<List<Card>>, ruleset: Ruleset): Int {
        if (gridRows.isEmpty()) return 0
        val cancelCols = ruleset.boolRule("cancelMatchingColumns", true)
        val colCount = gridRows.first().size
        var total = 0
        for (c in 0 until colCount) {
            val colCards = gridRows.map { it[c] }
            if (cancelCols && colCards.size >= 2 && colCards.map { it.rank }.toSet().size == 1) {
                continue // Matching column cancels to 0!
            }
            total += colCards.sumOf { golfCardPoints(it, ruleset) }
        }
        return total
    }

    /**
     * Cabo / Cambio action card power lookup.
     */
    fun caboCardPower(card: Card): String? = when (card.rank) {
        7, 8 -> "PEEK_OWN"
        9, 10 -> "PEEK_OPPONENT"
        11, 12 -> "BLIND_SWAP"
        13 -> "LOOK_AND_SWAP"
        else -> null
    }

    /**
     * 31 (Scat) hand value: highest single-suit total, or 30.5 for three-of-a-kind.
     */
    fun scoreThirtyOneHand(hand: List<Card>): Double {
        if (hand.size == 3 && hand.map { it.rank }.toSet().size == 1) return 30.5
        fun cardVal(c: Card) = when {
            c.rank == 14 -> 11
            c.rank >= 10 -> 10
            else -> c.rank
        }
        return hand.groupBy { it.suit }.values.maxOf { suited -> suited.sumOf(::cardVal) }.toDouble()
    }

    fun createGolfDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): GolfDealState {
        require(seatCount >= 1) { "seatCount must be >= 1" }
        val rows = ruleset.intRule("gridRows", 2).coerceAtLeast(1)
        val cols = ruleset.intRule("gridCols", if (ruleset.presetId == "cabo-cambio") 2 else 3).coerceAtLeast(1)
        val perSeat = rows * cols
        val required = perSeat * seatCount + 1
        require(shuffledCards.size >= required) {
            "Insufficient cards (${shuffledCards.size}) for $seatCount seats × ${rows}x$cols Golf grid (need $required)"
        }
        var cursor = 0
        val grids = linkedMapOf<Int, List<Card>>()
        val revealed = linkedMapOf<Int, Set<Int>>()
        for (s in 0 until seatCount) {
            grids[s] = shuffledCards.subList(cursor, cursor + perSeat).toList()
            cursor += perSeat
            revealed[s] = setOf(0, 1).filter { it < perSeat }.toSet() // Initial 2-card peek
        }
        val firstDiscard = shuffledCards[cursor++]
        return GolfDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            rows = rows,
            cols = cols,
            grids = grids,
            revealedSlots = revealed,
            stock = shuffledCards.drop(cursor),
            discardPile = listOf(firstDiscard),
            activeSeatIndex = 0
        )
    }

    fun swapGridSlot(state: GolfDealState, seatIndex: Int, slotIndex: Int, takeDiscard: Boolean): GolfDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex)
        val grid = state.grids.getValue(seatIndex).toMutableList()
        require(slotIndex in grid.indices)
        val incoming: Card
        val nextStock: List<Card>
        val baseDiscard: List<Card>
        // Once the stock runs out during the final round, the remaining seats draw from the discard pile.
        val useDiscard = state.discardPile.isNotEmpty() &&
            (takeDiscard || (state.stock.isEmpty() && state.finalRoundTriggerSeat != null))
        if (useDiscard) {
            incoming = state.discardPile.last()
            nextStock = state.stock
            baseDiscard = state.discardPile.dropLast(1)
        } else {
            if (state.stock.isEmpty()) return state.copy(dealComplete = true)
            incoming = state.stock.first()
            nextStock = state.stock.drop(1)
            baseDiscard = state.discardPile
        }
        val replaced = grid[slotIndex]
        grid[slotIndex] = incoming
        val newRevealed = state.revealedSlots.getValue(seatIndex) + slotIndex
        val allRevealedNow = newRevealed.size >= grid.size
        val nextRevealedMap = state.revealedSlots + (seatIndex to newRevealed)

        val (triggerSeat, turnsLeft, done) = computeFinalRoundProgress(state, seatIndex, allRevealedNow, nextStock.isEmpty())
        return state.copy(
            grids = state.grids + (seatIndex to grid),
            revealedSlots = nextRevealedMap,
            stock = nextStock,
            discardPile = baseDiscard + replaced,
            activeSeatIndex = (seatIndex + 1) % state.seatCount,
            finalRoundTriggerSeat = triggerSeat,
            finalTurnsLeft = turnsLeft,
            dealComplete = done
        )
    }

    /**
     * Draws top stock card and discards it directly without swapping into the player's grid.
     */
    fun drawStockAndDiscard(state: GolfDealState, seatIndex: Int): GolfDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex)
        // An empty stock leaves nothing to draw; the seat must take the discard instead.
        require(state.stock.isNotEmpty()) { "Stock is empty" }
        val drawn = state.stock.first()
        val nextStock = state.stock.drop(1)
        val (triggerSeat, turnsLeft, done) = computeFinalRoundProgress(state, seatIndex, allRevealedNow = false, stockEmpty = nextStock.isEmpty())
        return state.copy(
            stock = nextStock,
            discardPile = state.discardPile + drawn,
            activeSeatIndex = (seatIndex + 1) % state.seatCount,
            finalRoundTriggerSeat = triggerSeat,
            finalTurnsLeft = turnsLeft,
            dealComplete = done
        )
    }

    private fun computeFinalRoundProgress(
        state: GolfDealState,
        seatIndex: Int,
        allRevealedNow: Boolean,
        stockEmpty: Boolean
    ): Triple<Int?, Int, Boolean> {
        if (state.finalRoundTriggerSeat != null) {
            val rem = (state.finalTurnsLeft - 1).coerceAtLeast(0)
            return Triple(state.finalRoundTriggerSeat, rem, rem == 0)
        }
        // Revealing the last slot starts the final round even when it used the last stock card:
        // the other seats still get their final turns from the discard pile.
        if (allRevealedNow) {
            val others = (state.seatCount - 1).coerceAtLeast(0)
            return Triple(seatIndex, others, others == 0)
        }
        if (stockEmpty) return Triple(null, 0, true)
        return Triple(null, 0, false)
    }

    fun canSnapDiscard(card: Card, topDiscard: Card?, ruleset: Ruleset): Boolean =
        ruleset.boolRule("snapDiscardEnabled", true) && topDiscard != null && card.rank == topDiscard.rank

    fun applySnapDiscard(state: GolfDealState, seatIndex: Int, slotIndex: Int): GolfDealState {
        require(!state.isDealComplete) { "Deal is already complete" }
        require(state.ruleset.boolRule("snapDiscardEnabled", true)) { "Out-of-turn snap discard is disabled by House Rules" }
        val grid = state.grids.getValue(seatIndex)
        require(slotIndex in grid.indices)
        val topDiscard = requireNotNull(state.discardPile.lastOrNull()) { "Discard pile is empty" }
        val target = grid[slotIndex]
        require(target.rank == topDiscard.rank) { "Snap card ${target.code} does not match discard rank ${topDiscard.rank}" }
        val nextGrid = grid.filterIndexed { idx, _ -> idx != slotIndex }
        val nextPositions = state.gridPositions(seatIndex).filterIndexed { idx, _ -> idx != slotIndex }
        val nextRevealed = state.revealedSlots.getValue(seatIndex)
            .filter { it != slotIndex }
            .map { if (it > slotIndex) it - 1 else it }
            .toSet()
        // A snap that leaves every remaining card face up starts the final round, just like revealing the last slot.
        // The snap is not a turn: play continues from the current seat until every other seat has had a final turn.
        val startsFinalRound = nextGrid.isNotEmpty() && nextRevealed.size >= nextGrid.size && state.finalRoundTriggerSeat == null
        val finalTurns = if ((seatIndex + 1) % state.seatCount == state.activeSeatIndex) state.seatCount - 1 else state.seatCount
        return state.copy(
            grids = state.grids + (seatIndex to nextGrid),
            slotPositions = state.slotPositions + (seatIndex to nextPositions),
            revealedSlots = state.revealedSlots + (seatIndex to nextRevealed),
            discardPile = state.discardPile + target,
            finalRoundTriggerSeat = if (startsFinalRound) seatIndex else state.finalRoundTriggerSeat,
            finalTurnsLeft = if (startsFinalRound) finalTurns else state.finalTurnsLeft,
            dealComplete = nextGrid.isEmpty() || (startsFinalRound && finalTurns == 0)
        )
    }

    fun scoreGolfDeal(state: GolfDealState): Map<Int, Int> =
        state.grids.mapValues { (seat, flat) ->
            if (flat.isEmpty()) return@mapValues 0
            // Lay the surviving cards back onto their original grid positions so snapped-out slots leave
            // the other columns intact; only complete columns can cancel.
            val cells = arrayOfNulls<Card>(state.rows * state.cols)
            state.gridPositions(seat).forEachIndexed { idx, pos -> if (pos in cells.indices && idx in flat.indices) cells[pos] = flat[idx] }
            val cancelCols = state.ruleset.boolRule("cancelMatchingColumns", true)
            (0 until state.cols).sumOf { c ->
                val column = (0 until state.rows).map { r -> cells[r * state.cols + c] }
                val present = column.filterNotNull()
                val complete = present.size == column.size
                if (cancelCols && complete && present.size >= 2 && present.map { it.rank }.toSet().size == 1) 0
                else present.sumOf { golfCardPoints(it, state.ruleset) }
            }
        }
}

data class GolfDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val rows: Int,
    val cols: Int,
    val grids: Map<Int, List<Card>>,
    val revealedSlots: Map<Int, Set<Int>>,
    val stock: List<Card>,
    val discardPile: List<Card>,
    val activeSeatIndex: Int,
    val dealComplete: Boolean = false,
    val finalRoundTriggerSeat: Int? = null,
    val finalTurnsLeft: Int = 0,
    /** Original grid position of each remaining card per seat, once a snap has removed a card (absent = unchanged grid). */
    val slotPositions: Map<Int, List<Int>> = emptyMap()
) {
    val isDealComplete: Boolean get() = dealComplete

    /** Original grid positions of [seat]'s remaining cards, in list order. */
    fun gridPositions(seat: Int): List<Int> = slotPositions[seat] ?: grids[seat].orEmpty().indices.toList()
}

class MemoryGridAiPlayer(private val tier: Int) {
    fun shouldTakeDiscardForGrid(discard: Card, knownHighestCard: Card?, ruleset: Ruleset): Boolean {
        val discPts = MemoryGridEngine.golfCardPoints(discard, ruleset)
        val highPts = knownHighestCard?.let { MemoryGridEngine.golfCardPoints(it, ruleset) } ?: 6
        return discPts < highPts - (if (tier >= 7) 1 else 2)
    }
}

object MemoryGridFamily : GameFamilyEngine {
    override val familyId: String = MemoryGridEngine.FAMILY_ID
    override val displayName: String = "Memory, Grid & Exchange"
    override val description: String = "Hidden table grids, memory peeks, blind swaps, and tight hand-exchange games chasing low scores or 31."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("cancelMatchingColumns", "Matching Columns = 0", "Columns with identical ranks cancel out to 0 points.", "true", listOf("true", "false")),
        HouseRuleSpec("redKingsNegativeOne", "Red Kings = -1", "Score Red Kings as -1 point (Cambio/Tamalou style).", "false", listOf("true", "false")),
        HouseRuleSpec("snapDiscardEnabled", "Out-of-Turn Snap Match", "Allow snapping a matching card onto the discard pile out of turn.", "true", listOf("true", "false"))
    )

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private fun memPreset(
        id: String, name: String, summary: String, deckId: String, minP: Int, maxP: Int, rec: Set<Int>,
        region: String, hr: Map<String, String>, obj: String, flow: String, score: String, related: Set<String>,
        extraRegions: Set<String> = emptySet()
    ) = PresetMetadata(
        id = id, familyId = familyId, displayName = name, summary = summary,
        minPlayers = minP, maxPlayers = maxP, recommendedPlayers = rec,
        playTempo = PlayTempo.TURN_BASED, supportedPlayModes = modes,
        defaultRuleset = Ruleset("preset-$id", familyId, id, name, deckId, houseRules = hr),
        tags = mapOf(
            CatalogFacets.FAMILY to setOf(familyId),
            CatalogFacets.PARTNERSHIP to setOf("Free-for-All"),
            CatalogFacets.DECK_SYSTEM to setOf(deckId),
            CatalogFacets.REGION to (setOf(region) + extraRegions),
            CatalogFacets.TEMPO to setOf("Turn-Based"),
            CatalogFacets.MECHANICS to setOf("Memory", "Card Passing"),
            CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
            CatalogFacets.COMPLEXITY to setOf("Easy"),
            CatalogFacets.SKILL_LUCK to setOf("Balanced"),
            CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
            CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"),
            CatalogFacets.RELATED_GAMES to related
        ),
        quickRules = QuickRules(obj, flow, score),
        houseRuleSpecs = familyHouseRuleSpecs
    )

    override val presets: List<PresetMetadata> = listOf(
        memPreset("golf-grid", "4 / 6 / 9-Card Golf", "Hidden table-grid memory game where matching columns cancel to zero and Kings equal zero.", DeckSystemIds.FRENCH_54_JOKERS, 2, 10, setOf(4), "North America", mapOf("gridRows" to "2", "gridCols" to "3", "cancelMatchingColumns" to "true"), "Finish 9 Deals with the lowest cumulative grid score.", "Flip 2 cards at start; each turn draw from stock/discard to replace a grid slot.", "Ace 1, 2 to 10 at face value, Jack and Queen 10, King 0, Joker -2; two equal cards in a column cancel to 0. The lowest total after nine holes wins.", setOf("cabo-cambio", "thirty-one")),
        memPreset("cabo-cambio", "Cambio / Tamalou", "4-card face-down memory duel with peek/swap action cards, out-of-turn matching snaps, and dramatic Call-Cambio finishes.", DeckSystemIds.FRENCH_54_JOKERS, 2, 8, setOf(4), "Global", mapOf("redKingsNegativeOne" to "true", "snapDiscardEnabled" to "true"), "Hold the lowest 4-card total when someone calls Cambio.", "7–8 peek own, 9–10 peek opponent, J–Q blind swap, K look-and-swap; snap matching discards!", "Red Kings = -1, Jokers = -2; failed Cambio call incurs a penalty.", setOf("golf-grid", "thirty-one")),
        memPreset("thirty-one", "31 (Scat / Blitz)", "Fast 3-card draw-and-discard game chasing 31 in one suit (or 30.5 for three-of-a-kind) with life tokens.", DeckSystemIds.FRENCH_52, 2, 9, setOf(4, 6), "Global", mapOf("lives" to "3"), "Avoid holding the lowest hand total when a Deal ends and protect your 3 lives.", "Draw 1, discard 1, or Knock to give everyone else one final turn.", "Your hand is worth its best suit (Ace 11, court cards 10) and three of a kind 30.5. The lowest hand loses a life, a knocker who is lowest loses two, and 31 costs everybody else one. A player without lives gets one last chance.", setOf("cuckoo", "golf-grid")),
        memPreset("cuckoo", "Cuckoo / Chase the Ace", "Single-card 3–16+ player European passing game: swap your lone card with the player on your left to avoid holding the lowest rank.", DeckSystemIds.FRENCH_52, 3, 16, setOf(6, 8, 12), "Western Europe", mapOf("lives" to "3"), "Don't hold the lowest single card when everyone flips!", "Keep your single card or swap with your neighbor (Kings block swaps).", "Lowest card loses a life token; last player standing wins.", setOf("thirty-one", "spoons")),
        memPreset("concentration-pairs", "Memory Pairs (Shinkei-Suijaku)", "Timeless 2–8 player face-down 52-card table-grid memory match with optional matching-color strictness and streak turns!", DeckSystemIds.FRENCH_52, 2, 8, setOf(2, 4), "Global", mapOf("sharedTableGrid" to "52", "gridRows" to "2", "gridCols" to "3", "matchColorRequired" to "false", "streakTurnOnMatch" to "true"), "Capture the most matching pairs from the face-down table grid!", "Flip 2 face-down cards; matching rank (and optional color) scores the pair and grants another turn.", "Player with the most captured pairs when the grid clears wins.", setOf("golf-grid", "cabo-cambio")),
        memPreset("trash-garbage", "Trash / Garbage (10-Card Flip Race)", "Quick family race to put the Ace to the Ten in order: draw, place, turn up the next card, and play on with a shorter row each time you finish.", DeckSystemIds.FRENCH_52, 2, 6, setOf(2, 4), "North America", mapOf("gridRows" to "2", "gridCols" to "5"), "Fill your row from the Ace to the Ten. Each time you do, your next row is one card shorter, and the first to finish a row of one wins the match.", "Draw a card and put it in its own place in the row. Take the card that lay there and place that one too, until you turn up a card you cannot use, which you throw away.", "No points are counted: filling a row takes one place off your next row. After the first row is filled, everybody else has one last turn.", setOf("golf-grid", "cabo-cambio")),
        memPreset("six-card-golf", "Six-Card Golf (2×3 Classic)", "Dedicated 2×3 6-card Golf tournament ruleset featuring 2 initial peeks, paired-column cancellations, and negative-2 Twos!", DeckSystemIds.FRENCH_52, 2, 6, setOf(2, 4), "North America", mapOf("gridRows" to "2", "gridCols" to "3", "cancelMatchingColumns" to "true", "twosNegativeTwo" to "true"), "Post the lowest 9-hole cumulative score across your 2×3 six-card grid!", "Flip 2 cards face-up; on each turn draw from stock/discard to swap a slot or flip a face-down card until one grid is completely face-up.", "2 = -2, K = 0, A = 1, 3–10 = face, J/Q = 10; any vertical pair cancels to 0 points!", setOf("golf-grid", "cabo-cambio")),
        memPreset("four-card-peek-swap", "Four-Card Peek & Swap", "Crisp 2–6 player 4-card hidden row memory game with peek, blind-swap, and double-draw power cards—race to knock with the lowest total!", DeckSystemIds.FRENCH_52, 2, 6, setOf(3, 4), "Global", mapOf("gridRows" to "1", "gridCols" to "4", "powerCardsEnabled" to "true"), "Finish each Deal with the lowest 4-card hidden row sum and call Knock when confident!", "Peek your two outer cards once; draw 1 each turn to swap into your row, discard, or activate power cards (Peek / Swap / Draw 2).", "Lowest sum wins the Deal; sum of all 4 cards adds to your cumulative score (lowest after 5 Deals wins!).", setOf("cabo-cambio", "golf-grid", "thirty-one")),
        memPreset("nine-card-golf", "Nine-Card Golf (3×3 Grid)", "Deep 2–6 player 3×3 nine-card Golf memory duel where complete vertical 3-of-a-kind columns cancel to zero and Jokers score -2!", DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(2, 4), "North America", mapOf("gridRows" to "3", "gridCols" to "3", "cancelMatchingColumns" to "true"), "Post the lowest 9-hole score across your 3×3 nine-card grid by building zero-point triple columns!", "Flip any 2 of your 9 cards face-up; each turn draw from stock/discard to swap into your 3×3 grid until one grid is all face-up.", "Joker=-2, K=0, A=1, 2–10=face, J/Q=10; any vertical column of 3 identical ranks cancels to 0!", setOf("six-card-golf", "golf-grid", "cabo-cambio")),
        memPreset("knock-thirty-one", "Knock Thirty-One (Three-Card Blitz)", "High-tempo 2–9 player 3-card single-suit exchange classic featuring instant 31 'Blitz!' freezes, 30.5 Trips, and last-player-standing tokens!", DeckSystemIds.FRENCH_52, 2, 9, setOf(4, 6), "North America", mapOf("lives" to "3", "blitzImmediateWin" to "true"), "Build the highest single-suit 3-card total (max 31!) and knock before rivals catch up!", "Draw 1 from stock or discard and discard 1—or Knock to trigger one last turn for everyone else (31 Blitz ends the Deal immediately!).", "A=11, K/Q/J=10, 2–10=face in one suit (3-of-a-kind = 30.5); lowest seat loses 1 life token (Knocker loses 2 if lowest!).", setOf("thirty-one", "schwimmen-blitz", "cuckoo")),
        memPreset("whisky-poker", "Whisky Poker (5-Card Widow Commerce)", "Lively 5-card Commerce cousin of Thirty-One: trade 1 card—or your ENTIRE 5-card Hand!—with a shared 5-card Widow to sculpt the strongest Poker hand before someone Knocks!", DeckSystemIds.FRENCH_52, 2, 7, setOf(4, 5), "North America", mapOf("handSize" to "5", "widowSize" to "5", "fullHandSwapAllowed" to "true"), "Assemble the strongest 5-card Poker hand through clever Widow swaps—and Knock before rivals complete their Flushes or Full Houses!", "Deal 5 cards each + 5-card face-down Widow (dealer peeks/swaps first, flipping the Widow face-up!); each turn swap 1 card, swap ALL 5 cards, Pass, or Knock!", "Everyone gets 1 last turn after a Knock; highest 5-card Poker hand sweeps the Deal pot!", setOf("thirty-one", "five-card-draw", "schwimmen-blitz")),
        // Batch 11 Low-Count Tag Boosters (Memory + 4+/6+ + Quick + Africa + 7+P)
        memPreset("fifty-one-commerce", "51 / Wǔshíyī (Five-Card Suit Exchange)", "Classic Fujian Chinese & Japanese 2–8 player 5-card Commerce exchange chasing a 51-point single-suit flush via a 5-card open center row!", DeckSystemIds.FRENCH_52, 2, 8, setOf(4, 6), "East Asia", mapOf("handSize" to "5", "centerRowSize" to "5", "targetSuitSum" to "51"), "Build the highest 5-card single-suit sum (max 51: A+K+Q+J+10!) by swapping smartly with the 5-card center row!", "Each turn swap 1 card (or all 5 cards!) between your 5-card Hand and the 5 face-up center cards—or call '51!' / Stop when holding a monster flush!", "A=11, K/Q/J/10=10, 2–9=face in your best suit; hitting exact 51 (A-K-Q-J-10 suited) wins immediately!", setOf("thirty-one", "whisky-poker", "schwimmen-blitz")),
        memPreset("screw-your-neighbor", "Screw Your Neighbor (1-Card Swap Survival)", "North America's fast, hilarious 3–12 player single-card passing survival game where Kings freeze trades and the lowest revealed card loses one of 4 life chips!", DeckSystemIds.FRENCH_52, 3, 12, setOf(6, 8, 10), "North America", mapOf("lives" to "4", "kingsBlockSwap" to "true"), "Avoid holding the lowest single card when everyone flips—protect your 4 life chips to be the last Seat standing!", "Receive 1 hidden card; Stick or force a trade with the neighbor to your left (Kings flip face-up and block swaps!); Dealer may swap with the Stock!", "Lowest revealed card(s) lose 1 life chip; last surviving player sweeps the Play-Chips pot!", setOf("cuckoo", "thirty-one", "knock-thirty-one"), extraRegions = setOf("Global")),
        memPreset("dam-cameroon", "Dam (Cameroonian 3-Quartet Exchange)", "Cameroon's beloved 2–4 player 54-card draw-and-exchange classic where wild Jokers help you assemble three complete 4-of-a-kind sets first!", DeckSystemIds.FRENCH_54_JOKERS, 2, 4, setOf(2, 4), "Africa", mapOf("handSize" to "10", "targetQuartets" to "3", "jokersWild" to "true"), "Be the first player to assemble three 4-of-a-kind sets (12 cards, using 2 wild Jokers!) to score +1 point toward a 12-point Match!", "Deal 10 cards each; play counter-clockwise—take the fresh discard + discard 1, OR draw from Stock and either discard 1 or declare 'not discarding' to grow your hand to 12 cards for three quartets!", "First to complete three 4-of-a-kind quartets scores +1 point; first to 12 points wins the Match!", setOf("whisky-poker", "thirty-one", "inter-cameroon"))
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
