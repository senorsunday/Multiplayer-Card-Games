package com.cardgames.core.families

import com.cardgames.core.platform.toSortedLinkedMap
import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*

enum class MeldType { SET, RUN }

data class RummyMeld(val type: MeldType, val cards: List<Card>, val isPureNatural: Boolean)

data class RummyKnockResult(
    val knockerSeat: Int,
    val knockerDeadwood: Int,
    val defenderDeadwood: Int,
    val isGin: Boolean,
    val isUndercut: Boolean,
    val winnerSeat: Int,
    val pointsAwarded: Int
)

/**
 * Parameterized Rummy & Melding Family Engine.
 * Supports Gin Rummy, Classic/500 Rummy, Tonk, Canasta (108), Indian Rummy (Paplu),
 * Contract / Shanghai Rummy, and Mahjong-Card Rummy (136).
 */
object RummyMeldingEngine {
    const val FAMILY_ID = "rummy-melding"

    fun cardDeadwoodValue(card: Card): Int = when {
        card.suit == "JOKER" -> 0
        card.rank == 14 -> 1
        card.rank >= 10 -> 10
        else -> card.rank
    }

    fun isWild(card: Card, ruleset: Ruleset, cutWildRank: Int? = null): Boolean {
        if (card.suit == "JOKER" && ruleset.boolRule("jokersWild", true)) return true
        if (card.rank == 2 && (ruleset.boolRule("deucesWild", false) || ruleset.boolRule("twosWild", false))) return true
        if (cutWildRank != null && card.rank == cutWildRank) return true
        return false
    }

    private val CANASTA_PRESETS = setOf(
        "canasta", "buraco", "hand-and-foot", "samba-canasta", "bolivia-canasta", "tranca-brazil", "biriba-greek"
    )

    private fun isCanastaFamily(ruleset: Ruleset): Boolean =
        ruleset.presetId in CANASTA_PRESETS || ruleset.boolRule("allowSevenCardSets", false)

    /** Samba allows at most two wilds in a Canasta and only natural (wild-free) sequences. */
    private fun isSamba(ruleset: Ruleset): Boolean = ruleset.presetId == "samba-canasta"

    /** Largest legal set: 7 for Canasta-family melds, 5 for Zetema's five-suit pack, otherwise 4. */
    private fun maxSetSize(ruleset: Ruleset): Int = when {
        isCanastaFamily(ruleset) -> 7
        ruleset.boolRule("fiveCardZetemaScoring", false) -> 5
        else -> 4
    }

    fun isValidSet(cards: List<Card>, ruleset: Ruleset, cutWildRank: Int? = null): Boolean {
        val canasta = isCanastaFamily(ruleset)
        val maxSize = maxSetSize(ruleset)
        if (cards.size !in 3..maxSize) return false
        val wilds = cards.filter { isWild(it, ruleset, cutWildRank) }
        val naturals = cards.filterNot { isWild(it, ruleset, cutWildRank) }
        if (naturals.isEmpty()) {
            return canasta && ruleset.boolRule("wildCanastaAllowed", false) && cards.size == 7
        }
        val rank = naturals.first().rank
        if (naturals.any { it.rank != rank }) return false
        if (canasta) {
            if (naturals.size < 2 && wilds.isNotEmpty()) return false
            if (wilds.size > (if (isSamba(ruleset)) 2 else 3)) return false
            return true
        }
        val requireDistinctSuits = ruleset.boolRule("distinctSuitSets", true)
        return !requireDistinctSuits || naturals.map { it.suit }.toSet().size == naturals.size
    }

    /** Classic Canasta and Hand & Foot meld by rank only, unless a house rule adds sequences. */
    private val SETS_ONLY_PRESETS = setOf("canasta", "hand-and-foot")

    fun isValidRun(cards: List<Card>, ruleset: Ruleset, cutWildRank: Int? = null): Boolean {
        if (cards.size < 3) return false
        if (ruleset.presetId in SETS_ONLY_PRESETS && !ruleset.boolRule("sequencesAllowed", false)) return false
        val wildCount = cards.count { isWild(it, ruleset, cutWildRank) }
        val naturals = cards.filterNot { isWild(it, ruleset, cutWildRank) }
        if (naturals.isEmpty()) return false
        if (wildCount > 0 && isSamba(ruleset)) return false
        val suit = naturals.first().suit
        if (naturals.any { it.suit != suit }) return false
        // A run cannot span more than the 13 distinct ranks, however many wilds fill it.
        if (naturals.size + wildCount > 13) return false

        val aceHigh = ruleset.boolRule("aceHighRuns", true)
        val aceLow = ruleset.boolRule("aceLowRuns", true)
        val candidateRankSets = mutableListOf<List<Int>>()
        // The Ace flags only choose how an Ace may be read; Ace-free runs are always ordered naturally.
        if (naturals.none { it.rank == 14 }) {
            candidateRankSets += naturals.map { it.rank }.sorted()
        } else {
            if (aceHigh) candidateRankSets += naturals.map { it.rank }.sorted()
            if (aceLow) candidateRankSets += naturals.map { if (it.rank == 14) 1 else it.rank }.sorted()
        }

        for (ranks in candidateRankSets) {
            if (ranks.toSet().size != ranks.size) continue
            val gapsNeeded = (ranks.last() - ranks.first() + 1) - ranks.size
            if (gapsNeeded <= wildCount) return true
        }
        return false
    }

    fun validateIndianRummyDeclaration(melds: List<RummyMeld>, ruleset: Ruleset): Boolean {
        val requirePureSeq = ruleset.boolRule("requirePureSequence", true)
        if (!requirePureSeq) return melds.isNotEmpty()
        val pureRuns = melds.count { it.type == MeldType.RUN && it.isPureNatural }
        val totalRuns = melds.count { it.type == MeldType.RUN }
        return pureRuns >= 1 && totalRuns >= 2
    }

    fun evaluateGinKnock(
        knockerSeat: Int,
        defenderSeat: Int,
        knockerDeadwood: Int,
        defenderDeadwood: Int,
        ruleset: Ruleset,
        knockThreshold: Int = ruleset.intRule("knockThreshold", 10)
    ): RummyKnockResult {
        require(knockerDeadwood <= knockThreshold) { "Deadwood $knockerDeadwood exceeds knock threshold $knockThreshold" }
        val isGin = knockerDeadwood == 0
        val ginBonus = ruleset.intRule("ginBonus", 25)
        val undercutBonus = ruleset.intRule("undercutBonus", 25)

        return if (isGin) {
            RummyKnockResult(knockerSeat, 0, defenderDeadwood, isGin = true, isUndercut = false, winnerSeat = knockerSeat, pointsAwarded = defenderDeadwood + ginBonus)
        } else if (defenderDeadwood <= knockerDeadwood) {
            RummyKnockResult(knockerSeat, knockerDeadwood, defenderDeadwood, isGin = false, isUndercut = true, winnerSeat = defenderSeat, pointsAwarded = (knockerDeadwood - defenderDeadwood) + undercutBonus)
        } else {
            RummyKnockResult(knockerSeat, knockerDeadwood, defenderDeadwood, isGin = false, isUndercut = false, winnerSeat = knockerSeat, pointsAwarded = defenderDeadwood - knockerDeadwood)
        }
    }

    fun satisfiesContract(melds: List<RummyMeld>, requiredSets: Int, requiredRuns: Int): Boolean {
        val sets = melds.count { it.type == MeldType.SET }
        val runs = melds.count { it.type == MeldType.RUN }
        return sets >= requiredSets && runs >= requiredRuns
    }

    private fun cardSubsets(items: List<Card>, k: Int): List<List<Card>> {
        val out = mutableListOf<List<Card>>()
        fun walk(start: Int, acc: List<Card>) {
            if (acc.size == k) { out += acc; return }
            for (i in start until items.size) walk(i + 1, acc + items[i])
        }
        walk(0, emptyList())
        return out
    }

    private fun buildCandidateMelds(hand: List<Card>, ruleset: Ruleset): List<RummyMeld> {
        val wilds = hand.filter { isWild(it, ruleset) }
        val naturals = hand.filterNot { isWild(it, ruleset) }
        val candidates = mutableListOf<RummyMeld>()

        // 1. Candidate Sets (enumerate every 3-card subset of a 4-of-a-kind so a 4th card stays free for runs).
        // Canasta-family rules (or distinctSuitSets=false) allow repeated suits, so physical copies
        // from different packs stay eligible; otherwise one card per suit is considered.
        val canastaSets = isCanastaFamily(ruleset)
        val allowRepeatedSuits = canastaSets || !ruleset.boolRule("distinctSuitSets", true)
        val maxSetSize = maxSetSize(ruleset)
        for ((_, group) in naturals.groupBy { it.rank }) {
            val pool = (if (allowRepeatedSuits) group else group.distinctBy { it.suit }).take(8)
            for (size in minOf(maxSetSize, pool.size) downTo 3) {
                for (subset in cardSubsets(pool, size)) {
                    if (isValidSet(subset, ruleset)) candidates += RummyMeld(MeldType.SET, subset, isPureNatural = true)
                }
            }
        }

        // Wild-assisted sets: any natural subset of a rank plus 1+ wilds, checked by isValidSet.
        // A few physical wild IDs are enough for the disjoint search to place wilds in separate melds.
        val wildPool = wilds.take(4)
        if (wildPool.isNotEmpty()) {
            for ((_, group) in naturals.groupBy { it.rank }) {
                val pool = (if (allowRepeatedSuits) group else group.distinctBy { it.suit }).take(6)
                for (k in 1..minOf(pool.size, maxSetSize - 1)) {
                    for (w in 1..minOf(wildPool.size, maxSetSize - k)) {
                        if (k + w < 3) continue
                        for (nat in cardSubsets(pool, k)) {
                            for (ws in cardSubsets(wildPool, w)) {
                                val cw = nat + ws
                                if (isValidSet(cw, ruleset)) candidates += RummyMeld(MeldType.SET, cw, isPureNatural = false)
                            }
                        }
                    }
                }
            }
        }

        // 2. Candidate Runs (Ace-high and Ace-low, pure and wild-assisted). Each physical copy layer
        // of a rank yields its own run so duplicate-pack hands can form two identical sequences.
        val aceHigh = ruleset.boolRule("aceHighRuns", true)
        val aceLow = ruleset.boolRule("aceLowRuns", true)
        for ((_, suited) in naturals.groupBy { it.suit }) {
            val hasAce = suited.any { it.rank == 14 }
            val readings = mutableListOf<(Card) -> Int?>()
            if (aceHigh) readings += { c -> c.rank }
            if (aceLow && hasAce) readings += { c -> if (c.rank == 14) 1 else c.rank }
            if (!aceHigh && !(aceLow && hasAce)) readings += { c -> if (c.rank == 14) null else c.rank }
            for (reading in readings) {
                val byRank = suited.mapNotNull { c -> reading(c)?.let { it to c } }
                    .groupBy({ it.first }, { it.second }).toSortedLinkedMap()
                if (byRank.isEmpty()) continue
                val ranks = byRank.keys.toList()
                val layers = byRank.values.maxOf { it.size }.coerceAtMost(3)
                for (layer in 0 until layers) {
                    val ord = ranks.map { r -> val copies = byRank.getValue(r); r to copies[minOf(layer, copies.size - 1)] }
                    for (i in ord.indices) {
                        for (j in i until ord.size) {
                            val window = ord.subList(i, j + 1)
                            val span = window.last().first - window.first().first + 1
                            val gaps = span - window.size
                            if (span > 6) break
                            if (gaps == 0 && window.size >= 3) {
                                val runCards = window.map { it.second }
                                if (isValidRun(runCards, ruleset)) candidates += RummyMeld(MeldType.RUN, runCards, isPureNatural = true)
                            }
                            // Wild-assisted: fill the internal gaps, then extend past the window up to the longest run.
                            for (w in maxOf(gaps, 1)..minOf(wildPool.size, 6 - window.size)) {
                                if (window.size + w < 3 || window.size + w > 6) continue
                                for (ws in cardSubsets(wildPool, w)) {
                                    val runCards = window.map { it.second } + ws
                                    if (isValidRun(runCards, ruleset)) candidates += RummyMeld(MeldType.RUN, runCards, isPureNatural = false)
                                }
                            }
                        }
                    }
                }
            }
        }
        return candidates.distinctBy { it.type to it.cards.map { c -> c.id }.toSet() }
    }

    /**
     * Finds the optimal disjoint meld partition minimizing unmatched deadwood, honoring:
     *  - Sets (3–4 of a kind, with every 3-card subset of a 4-of-a-kind explored) and Runs (Ace-high & Ace-low)
     *  - Wild cards (Jokers / Deuces when enabled)
     *  - Exact backtracking search on standard hands (<= 15 cards) so Sets vs Runs never greedily block Gin.
     */
    fun extractOptimalMelds(hand: List<Card>, ruleset: Ruleset): Pair<List<RummyMeld>, Int> {
        if (hand.isEmpty()) return emptyList<RummyMeld>() to 0
        val uniqueCandidates = buildCandidateMelds(hand, ruleset)
        val totalHandDw = hand.sumOf { cardDeadwoodValue(it) }
        if (uniqueCandidates.isEmpty()) return emptyList<RummyMeld>() to totalHandDw

        val candIdSets = uniqueCandidates.map { it.cards.map { c -> c.id }.toSet() }
        val candSavedDw = uniqueCandidates.map { it.cards.sumOf { c -> cardDeadwoodValue(c) } }
        var bestSaved = 0
        var bestSelection = emptyList<RummyMeld>()
        var nodesVisited = 0
        val maxNodes = 4_000

        fun dfs(idx: Int, usedIds: MutableSet<Int>, currentSaved: Int, chosen: MutableList<RummyMeld>) {
            if (++nodesVisited > maxNodes) return
            if (currentSaved > bestSaved || (currentSaved == bestSaved && chosen.size > bestSelection.size)) {
                bestSaved = currentSaved
                bestSelection = chosen.toList()
            }
            if (bestSaved == totalHandDw || idx >= uniqueCandidates.size) return
            for (i in idx until uniqueCandidates.size) {
                val ids = candIdSets[i]
                if (ids.none { it in usedIds }) {
                    usedIds.addAll(ids)
                    chosen += uniqueCandidates[i]
                    dfs(i + 1, usedIds, currentSaved + candSavedDw[i], chosen)
                    chosen.removeAt(chosen.size - 1)
                    usedIds.removeAll(ids)
                }
            }
        }
        dfs(0, mutableSetOf(), 0, mutableListOf())
        // The candidate search caps wilds and run length to stay fast; any wild it left over is
        // added to a chosen meld that stays valid with it, so a fully meldable hand reads as such.
        val used = bestSelection.flatMap { m -> m.cards.map { it.id } }.toMutableSet()
        val leftoverWilds = hand.filter { it.id !in used && isWild(it, ruleset) }
        if (leftoverWilds.isEmpty() || bestSelection.isEmpty()) return bestSelection to (totalHandDw - bestSaved).coerceAtLeast(0)
        val extended = bestSelection.toMutableList()
        var savedExtra = 0
        for (wild in leftoverWilds) {
            // Prefer a meld that already holds a wild: turning the only pure run impure could cost an
            // Indian Rummy declaration that placing the wild elsewhere keeps.
            val target = extended.indices.sortedBy { if (extended[it].isPureNatural) 1 else 0 }.firstOrNull { i ->
                val grown = extended[i].cards + wild
                if (extended[i].type == MeldType.RUN) isValidRun(grown, ruleset) else isValidSet(grown, ruleset)
            } ?: continue
            extended[target] = extended[target].copy(cards = extended[target].cards + wild, isPureNatural = false)
            savedExtra += cardDeadwoodValue(wild)
        }
        return extended to (totalHandDw - bestSaved - savedExtra).coerceAtLeast(0)
    }

    /** A set of disjoint melds holding every card of [hand], or null when there's none. */
    internal fun fullCoverMelds(hand: List<Card>, ruleset: Ruleset): List<RummyMeld>? {
        val candidates = buildCandidateMelds(hand, ruleset)
        val idSets = candidates.map { m -> m.cards.map { it.id }.toSet() }
        val all = hand.map { it.id }.toSet()
        var nodes = 0
        fun dfs(used: Set<Int>, chosen: List<RummyMeld>): List<RummyMeld>? {
            if (used == all) return chosen
            if (++nodes > 4_000) return null
            // Every cover holds the lowest uncovered card, so only melds with it need trying.
            val next = hand.first { it.id !in used }.id
            for (i in candidates.indices) {
                val ids = idSets[i]
                if (next in ids && ids.none { it in used }) dfs(used + ids, chosen + candidates[i])?.let { return it }
            }
            return null
        }
        return dfs(emptySet(), emptyList())
    }

    /**
     * Searches specifically for a disjoint meld partition of [hand] (combined with [existingTableMelds])
     * whose unmatched deadwood is <= [maxDeadwood] AND satisfies Indian Rummy's sequence rules
     * (at least 1 pure natural sequence and 2 total sequences).
     * With [requireAllCardsMelded] (the default, as Indian Rummy requires for any declaration or knock),
     * every card ID must sit in a selected meld, so a zero-point Joker cannot be left over.
     */
    fun findValidIndianRummyDeclaration(
        hand: List<Card>,
        ruleset: Ruleset,
        existingTableMelds: List<RummyMeld> = emptyList(),
        maxDeadwood: Int = 0,
        requireAllCardsMelded: Boolean = true
    ): Pair<List<RummyMeld>, Int>? {
        if (hand.isEmpty()) {
            return if (validateIndianRummyDeclaration(existingTableMelds, ruleset)) emptyList<RummyMeld>() to 0 else null
        }
        // Prefer runs first so sequence-satisfying partitions are discovered early
        val uniqueCandidates = buildCandidateMelds(hand, ruleset).sortedByDescending {
            when {
                it.type == MeldType.RUN && it.isPureNatural -> 2
                it.type == MeldType.RUN -> 1
                else -> 0
            }
        }
        val totalHandDw = hand.sumOf { cardDeadwoodValue(it) }
        val candIdSets = uniqueCandidates.map { it.cards.map { c -> c.id }.toSet() }
        val candSavedDw = uniqueCandidates.map { it.cards.sumOf { c -> cardDeadwoodValue(c) } }
        var best: Pair<List<RummyMeld>, Int>? = null
        var nodesVisited = 0
        val maxNodes = 8_000
        val handIdCount = hand.map { it.id }.toSet().size

        fun dfs(idx: Int, usedIds: MutableSet<Int>, currentSaved: Int, chosen: MutableList<RummyMeld>) {
            if (++nodesVisited > maxNodes) return
            val remainingDw = (totalHandDw - currentSaved).coerceAtLeast(0)
            val coverageOk = !requireAllCardsMelded || usedIds.size == handIdCount
            if (coverageOk && remainingDw <= maxDeadwood &&
                validateIndianRummyDeclaration(chosen + existingTableMelds, ruleset) &&
                (best == null || remainingDw < best!!.second)
            ) {
                best = chosen.toList() to remainingDw
            }
            if (best?.second == 0 || idx >= uniqueCandidates.size) return
            for (i in idx until uniqueCandidates.size) {
                val ids = candIdSets[i]
                if (ids.none { it in usedIds }) {
                    usedIds.addAll(ids)
                    chosen += uniqueCandidates[i]
                    dfs(i + 1, usedIds, currentSaved + candSavedDw[i], chosen)
                    chosen.removeAt(chosen.size - 1)
                    usedIds.removeAll(ids)
                }
            }
        }
        dfs(0, mutableSetOf(), 0, mutableListOf())
        return best
    }

    fun estimateDeadwood(hand: List<Card>, ruleset: Ruleset): Int =
        extractOptimalMelds(hand, ruleset).second

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): RummyDealState {
        require(seatCount >= 1) { "seatCount must be >= 1" }
        val handSize = ruleset.intRule(
            "initialHandSize",
            when (ruleset.presetId) {
                "gin-rummy" -> 10
                "tonk" -> 5
                "indian-rummy", "mahjong-card-rummy" -> 13
                else -> 7
            }
        )
        require(handSize >= 1) { "initialHandSize must be >= 1" }
        val required = seatCount * handSize + 1
        require(shuffledCards.size >= required) {
            "Insufficient cards (${shuffledCards.size}) for $seatCount seats × $handSize cards + starter (need $required)"
        }
        var cursor = 0
        val hands = linkedMapOf<Int, List<Card>>()
        for (s in 0 until seatCount) {
            hands[s] = shuffledCards.subList(cursor, cursor + handSize).toList()
            cursor += handSize
        }
        val firstDiscard = shuffledCards.getOrNull(cursor)
        val stock = if (firstDiscard != null) shuffledCards.drop(cursor + 1) else emptyList()
        val dealt = RummyDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            hands = hands,
            stock = stock,
            discardPile = listOfNotNull(firstDiscard),
            activeSeatIndex = 0,
            hasDrawnThisTurn = false,
            openingUpcard = firstDiscard
        )
        // Tonk: a dealt hand totalling 49 or 50 wins immediately (first such seat in turn order).
        val tonkAutoWin = ruleset.intRule("tonkAutoWin", 0)
        if (ruleset.presetId == "tonk" && tonkAutoWin > 0) {
            val autoWinner = (0 until seatCount).firstOrNull { seat ->
                hands.getValue(seat).sumOf { cardDeadwoodValue(it) } in tonkAutoWin..50
            }
            if (autoWinner != null) {
                return dealt.copy(
                    winnerSeat = autoWinner,
                    dealScores = computeGoingOutScores(dealt, autoWinner, isGin = false),
                    dealComplete = true
                )
            }
        }
        return dealt
    }

    /**
     * Deadwood a knock may carry: Oklahoma Gin's opening upcard sets it (Ace = 0 / Gin only, 2–9 face
     * value, 10–K = 10); other presets use `knockThreshold`.
     */
    fun knockLimit(state: RummyDealState): Int {
        val upcard = state.openingUpcard
        if (upcard != null && state.ruleset.boolRule("upcardSetsKnockLimit", false)) {
            return if (upcard.rank == 14) 0 else cardDeadwoodValue(upcard)
        }
        return state.ruleset.intRule("knockThreshold", 10)
    }

    /** Oklahoma Gin doubles every award when the opening upcard is a spade. */
    private fun upcardScoreMultiplier(state: RummyDealState): Int =
        if (state.ruleset.boolRule("spadeUpcardDoublesScore", false) && state.openingUpcard?.suit == "SPADES") 2 else 1

    private fun applyUpcardMultiplier(state: RummyDealState, scores: Map<Int, Int>): Map<Int, Int> {
        val mult = upcardScoreMultiplier(state)
        return if (mult == 1) scores else scores.mapValues { it.value * mult }
    }

    /** Canasta-style games that draw two stock cards per turn. */
    private val DRAW_TWO_PRESETS = setOf("canasta", "hand-and-foot", "samba-canasta", "bolivia-canasta")

    fun stockDrawCount(ruleset: Ruleset): Int =
        ruleset.intRule("stockDrawCount", if (ruleset.presetId in DRAW_TWO_PRESETS) 2 else 1).coerceAtLeast(1)

    fun drawFromStock(state: RummyDealState, seatIndex: Int): RummyDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex && !state.hasDrawnThisTurn)
        if (state.stock.isEmpty()) {
            val (winner, scores) = resolveStockExhaustedOutcome(state)
            return state.copy(winnerSeat = winner, dealScores = scores, dealComplete = true)
        }
        val drawn = state.stock.take(stockDrawCount(state.ruleset))
        return state.copy(
            hands = state.hands + (seatIndex to (state.hands.getValue(seatIndex) + drawn)),
            stock = state.stock.drop(drawn.size),
            hasDrawnThisTurn = true,
            consecutiveDiscardDraws = 0
        )
    }

    fun drawFromDiscard(state: RummyDealState, seatIndex: Int): RummyDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex && !state.hasDrawnThisTurn && state.discardPile.isNotEmpty())
        val top = state.discardPile.last()
        if (isCanastaFamily(state.ruleset) && state.ruleset.boolRule("frozenPileEnabled", false)) {
            // A wild on the pile freezes it: only a natural pair matching the top card may take it.
            require(!isWild(top, state.ruleset)) { "A wild card cannot be taken from the discard pile." }
            if (state.discardPile.any { isWild(it, state.ruleset) }) {
                val naturalMatches = state.hands.getValue(seatIndex).count { it.rank == top.rank && !isWild(it, state.ruleset) }
                require(naturalMatches >= 2) { "The discard pile is frozen: you need a natural pair matching ${top.displayName}." }
            }
        }
        // Canasta takes the whole discard pile; other rummies take only the top card.
        val taken = if (isCanastaFamily(state.ruleset)) state.discardPile else listOf(top)
        return state.copy(
            hands = state.hands + (seatIndex to (state.hands.getValue(seatIndex) + taken)),
            discardPile = state.discardPile.dropLast(taken.size),
            hasDrawnThisTurn = true,
            consecutiveDiscardDraws = state.consecutiveDiscardDraws + 1
        )
    }

    fun discardCard(state: RummyDealState, seatIndex: Int, card: Card): RummyDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex && state.hasDrawnThisTurn)
        val hand = state.hands.getValue(seatIndex)
        require(card in hand) { "Card ${card.code} not in Seat $seatIndex hand" }
        val remaining = hand - card
        val updatedHands = state.hands + (seatIndex to remaining)
        val seatTableMelds = state.tableMelds.filter { it.first == seatIndex }.map { it.second }
        val requirePure = state.ruleset.boolRule("requirePureSequence", false)
        val deadwood: Int
        val wentOut: Boolean
        if (requirePure) {
            val validDecl = findValidIndianRummyDeclaration(remaining, state.ruleset, seatTableMelds, maxDeadwood = 0)
            deadwood = validDecl?.second ?: extractOptimalMelds(remaining, state.ruleset).second
            wentOut = validDecl != null
        } else {
            deadwood = extractOptimalMelds(remaining, state.ruleset).second
            wentOut = remaining.isEmpty() || deadwood == 0
        }
        // Where melds go on the table, a fully meldable hand goes out by laying those melds down,
        // so scoring sees them on the table rather than as cards left in hand. Gin stays concealed.
        val wantsLayDown = wentOut && !requirePure && remaining.isNotEmpty() && supportsTableMelds(state.ruleset)
        // Zero deadwood isn't full coverage (a lone Joker scores nothing but sits in no meld), so only
        // clear the hand when the melds hold every card left in it.
        // The deadwood search can pick a smaller natural run over an equal-deadwood run holding a Joker,
        // so look for a partition that covers every card instead.
        val exitCandidates = if (wantsLayDown) {
            fullCoverMelds(remaining, state.ruleset) ?: extractOptimalMelds(remaining, state.ruleset).first
        } else emptyList()
        val layDownOnExit = exitCandidates.isNotEmpty() &&
            exitCandidates.flatMap { it.cards }.map { it.id }.toSet() == remaining.map { it.id }.toSet()
        val exitMelds = if (layDownOnExit) exitCandidates else emptyList()
        val nextStateBase = state.copy(
            hands = if (layDownOnExit) state.hands + (seatIndex to emptyList()) else updatedHands,
            tableMelds = if (layDownOnExit) state.tableMelds + exitMelds.map { seatIndex to it } else state.tableMelds,
            discardPile = state.discardPile + card,
            activeSeatIndex = (seatIndex + 1) % state.seatCount,
            hasDrawnThisTurn = false
        )
        val goesOut = wentOut && (!wantsLayDown || layDownOnExit)
        return when {
            goesOut -> {
                val scores = computeGoingOutScores(nextStateBase, seatIndex, isGin = deadwood == 0 && !supportsTableMelds(state.ruleset))
                nextStateBase.copy(winnerSeat = seatIndex, dealScores = scores, dealComplete = true)
            }
            state.stock.isEmpty() -> {
                val (winner, scores) = resolveStockExhaustedOutcome(nextStateBase)
                nextStateBase.copy(winnerSeat = winner, dealScores = scores, dealComplete = true)
            }
            else -> nextStateBase
        }
    }

    /** Gin variants keep every meld concealed until the hand ends. */
    private val CONCEALED_GIN_PRESETS = setOf("gin-rummy", "oklahoma-gin", "hollywood-gin")

    fun supportsTableMelds(ruleset: Ruleset): Boolean =
        ruleset.presetId !in CONCEALED_GIN_PRESETS && ruleset.boolRule("tableMeldingAllowed", true) &&
            // Close-all-at-once games (Remigio, Konkan) never expose partial melds; the hand closes on the final discard.
            !ruleset.boolRule("closeHandAllAtOnce", false)

    fun meldCards(state: RummyDealState, seatIndex: Int, cards: List<Card>): RummyDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex && state.hasDrawnThisTurn)
        require(supportsTableMelds(state.ruleset)) { "Table melding is disabled by House Rules" }
        require(cards.size >= 3) { "A meld requires at least 3 cards." }
        val hand = state.hands.getValue(seatIndex)
        require(cards.map { it.id }.toSet().size == cards.size) { "A meld cannot repeat the same card." }
        require(cards.all { c -> hand.any { it.id == c.id } }) { "All melded cards must be in your hand." }
        // Resolve to the stored hand cards so the meld holds exactly what leaves the hand.
        @Suppress("NAME_SHADOWING")
        val cards = cards.map { c -> hand.first { it.id == c.id } }
        val openingMinimum = state.ruleset.intRule("openingMeldPoints", 0)
        val isOpening = openingMinimum > 0 && state.tableMelds.none { it.first == seatIndex }
        val singleType = when {
            isValidSet(cards, state.ruleset) -> MeldType.SET
            isValidRun(cards, state.ruleset) -> MeldType.RUN
            else -> null
        }
        val newMelds: List<RummyMeld> = if (singleType != null) {
            val sortedCards = if (singleType == MeldType.RUN) cards.sortedBy { it.rank } else cards
            listOf(RummyMeld(type = singleType, cards = sortedCards, isPureNatural = cards.none { isWild(it, state.ruleset) }))
        } else {
            // An opening may lay several melds at once, provided every selected card is used.
            val partition = if (isOpening) extractOptimalMelds(cards, state.ruleset).first else emptyList()
            val coveredIds = partition.flatMap { m -> m.cards.map { it.id } }
            require(partition.isNotEmpty() && coveredIds.size == cards.size && coveredIds.toSet() == cards.map { it.id }.toSet()) {
                "Selected cards do not form a valid Set or Run."
            }
            partition
        }
        if (isOpening) {
            val openingPoints = newMelds.sumOf { openingMeldValue(it, state.ruleset) }
            require(openingPoints >= openingMinimum) {
                "Opening melds total $openingPoints points; at least $openingMinimum are required to open."
            }
        }
        val remaining = hand.filter { c -> cards.none { it.id == c.id } }
        val nextTableMelds = state.tableMelds + newMelds.map { seatIndex to it }
        val wentOut = remaining.isEmpty()
        if (wentOut && state.ruleset.boolRule("requirePureSequence", false)) {
            val seatMelds = nextTableMelds.filter { it.first == seatIndex }.map { it.second }
            require(validateIndianRummyDeclaration(seatMelds, state.ruleset)) {
                "Cannot go out without at least 1 pure natural sequence and 2 total sequences"
            }
        }
        val nextState = state.copy(
            hands = state.hands + (seatIndex to remaining),
            tableMelds = nextTableMelds
        )
        return if (wentOut) {
            nextState.copy(
                winnerSeat = seatIndex,
                dealScores = computeGoingOutScores(nextState, seatIndex, isGin = false),
                dealComplete = true
            )
        } else {
            nextState
        }
    }

    /** Point value of a meld for opening minimums (Scala 40): Ace 11 (1 when low), courts 10, pips face value. */
    fun openingMeldValue(meld: RummyMeld, ruleset: Ruleset): Int {
        fun rankValue(r: Int): Int = when {
            r == 1 -> 1
            r == 14 -> 11
            r >= 10 -> 10
            else -> r
        }
        val naturals = meld.cards.filterNot { isWild(it, ruleset) }
        if (naturals.isEmpty()) return 0
        if (meld.type == MeldType.SET) return rankValue(naturals.first().rank) * meld.cards.size
        val aceLow = naturals.any { it.rank == 14 } && naturals.any { it.rank in 2..5 }
        val ranks = naturals.map { if (it.rank == 14 && aceLow) 1 else it.rank }.sorted()
        var lo = ranks.first()
        var hi = ranks.last()
        var spare = meld.cards.size - (hi - lo + 1)
        while (spare > 0 && hi < 14) { hi++; spare-- }
        while (spare > 0 && lo > 1) { lo--; spare-- }
        return (lo..hi).sumOf { rankValue(it) }
    }

    fun findLayOffTargets(state: RummyDealState, seatIndex: Int): List<Pair<Card, Int>> {
        if (state.tableMelds.isEmpty() || !supportsTableMelds(state.ruleset)) return emptyList()
        val hand = state.hands[seatIndex].orEmpty()
        val results = mutableListOf<Pair<Card, Int>>()
        for (card in hand) {
            for ((meldIdx, pair) in state.tableMelds.withIndex()) {
                val meld = pair.second
                val candidate = meld.cards + card
                val valid = when (meld.type) {
                    MeldType.SET -> isValidSet(candidate, state.ruleset)
                    MeldType.RUN -> isValidRun(candidate, state.ruleset)
                }
                if (valid) {
                    results += card to meldIdx
                    break
                }
            }
        }
        return results
    }

    fun layOffCard(state: RummyDealState, seatIndex: Int, card: Card, meldIndex: Int): RummyDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex && state.hasDrawnThisTurn)
        require(supportsTableMelds(state.ruleset)) { "Table melding is disabled by House Rules" }
        require(meldIndex in state.tableMelds.indices) { "Invalid meld index" }
        val hand = state.hands.getValue(seatIndex)
        require(hand.any { it.id == card.id }) { "Card not in hand" }
        val (ownerSeat, meld) = state.tableMelds[meldIndex]
        val candidate = if (meld.type == MeldType.RUN) (meld.cards + card).sortedBy { it.rank } else meld.cards + card
        val valid = when (meld.type) {
            MeldType.SET -> isValidSet(candidate, state.ruleset)
            MeldType.RUN -> isValidRun(candidate, state.ruleset)
        }
        require(valid) { "${card.displayName} cannot be laid off onto that meld." }
        val updatedMelds = state.tableMelds.toMutableList()
        val pureNatural = candidate.none { isWild(it, state.ruleset) }
        updatedMelds[meldIndex] = ownerSeat to meld.copy(cards = candidate, isPureNatural = pureNatural)
        val remaining = hand.filter { it.id != card.id }
        val wentOut = remaining.isEmpty()
        if (wentOut && state.ruleset.boolRule("requirePureSequence", false)) {
            val seatMelds = updatedMelds.filter { it.first == seatIndex }.map { it.second }
            require(validateIndianRummyDeclaration(seatMelds, state.ruleset)) {
                "Cannot go out without at least 1 pure natural sequence and 2 total sequences"
            }
        }
        val nextState = state.copy(
            hands = state.hands + (seatIndex to remaining),
            tableMelds = updatedMelds,
            layOffContributors = if (ownerSeat != seatIndex) state.layOffContributors + (card.id to seatIndex) else state.layOffContributors
        )
        return if (wentOut) {
            nextState.copy(
                winnerSeat = seatIndex,
                dealScores = computeGoingOutScores(nextState, seatIndex, isGin = false),
                dealComplete = true
            )
        } else {
            nextState
        }
    }

    fun findFirstMeldInHand(hand: List<Card>, ruleset: Ruleset): List<Card>? =
        extractOptimalMelds(hand, ruleset).first.firstOrNull()?.cards

    fun knockDeal(state: RummyDealState, seatIndex: Int): RummyDealState {
        require(!state.isDealComplete && seatIndex == state.activeSeatIndex)
        val hand = state.hands.getValue(seatIndex)
        val threshold = knockLimit(state)
        val knockerDw: Int
        if (state.ruleset.boolRule("requirePureSequence", false)) {
            val seatTableMelds = state.tableMelds.filter { it.first == seatIndex }.map { it.second }
            val decl = findValidIndianRummyDeclaration(hand, state.ruleset, seatTableMelds, maxDeadwood = threshold)
                ?: throw IllegalArgumentException(
                    "Declaration requires every card melded, with at least 1 pure natural sequence and 2 total sequences"
                )
            knockerDw = decl.second
        } else {
            knockerDw = extractOptimalMelds(hand, state.ruleset).second
            require(knockerDw <= threshold) { "Deadwood $knockerDw exceeds knock limit $threshold" }
        }
        val deadwoods = state.hands.mapValues { (_, h) -> estimateDeadwood(h, state.ruleset) }
        val opponents = deadwoods.filterKeys { it != seatIndex }
        val bestOpponentEntry = opponents.minByOrNull { it.value }
        if (bestOpponentEntry == null) {
            return state.copy(
                knockerSeat = seatIndex,
                winnerSeat = seatIndex,
                dealScores = mapOf(seatIndex to state.ruleset.intRule("ginBonus", 25)),
                dealComplete = true
            )
        }
        if (state.seatCount == 2) {
            val res = evaluateGinKnock(
                knockerSeat = seatIndex,
                defenderSeat = bestOpponentEntry.key,
                knockerDeadwood = knockerDw,
                defenderDeadwood = bestOpponentEntry.value,
                ruleset = state.ruleset,
                knockThreshold = threshold
            )
            val scores = applyUpcardMultiplier(state, (0 until state.seatCount).associateWith { s ->
                if (s == res.winnerSeat) res.pointsAwarded else 0
            })
            return state.copy(
                knockerSeat = seatIndex,
                winnerSeat = res.winnerSeat,
                dealScores = scores,
                dealComplete = true
            )
        }
        // Multi-player knock: ties with knocker count as Undercut unless knocker has Gin (0 deadwood)
        val ginBonus = state.ruleset.intRule("ginBonus", 25)
        val undercutBonus = state.ruleset.intRule("undercutBonus", 25)
        val isGin = knockerDw == 0
        val undercutBy = if (!isGin && bestOpponentEntry.value <= knockerDw) bestOpponentEntry.key else null
        return if (undercutBy != null) {
            val pts = (knockerDw - bestOpponentEntry.value) + undercutBonus
            val scores = (0 until state.seatCount).associateWith { s -> if (s == undercutBy) pts else 0 }
            state.copy(knockerSeat = seatIndex, winnerSeat = undercutBy, dealScores = scores, dealComplete = true)
        } else {
            val totalOppDiff = opponents.values.sumOf { (it - knockerDw).coerceAtLeast(0) }
            val pts = totalOppDiff + if (isGin) ginBonus else 0
            val scores = (0 until state.seatCount).associateWith { s -> if (s == seatIndex) pts else 0 }
            state.copy(knockerSeat = seatIndex, winnerSeat = seatIndex, dealScores = scores, dealComplete = true)
        }
    }

    /** Rummy 500 card values: Ace 15 (1 when used low in A-2-3), courts and Tens 10, pips face value. */
    private fun rummy500CardValue(card: Card, inLowRun: Boolean = false): Int = when {
        card.suit == "JOKER" -> 15
        card.rank == 14 -> if (inLowRun) 1 else 15
        card.rank >= 10 -> 10
        else -> card.rank
    }

    /** Rummy 500: each seat scores the cards it melded or laid off, minus the cards left in its hand. */
    private fun rummy500NetScores(state: RummyDealState): Map<Int, Int> {
        val melded = (0 until state.seatCount).associateWith { 0 }.toMutableMap()
        for ((owner, meld) in state.tableMelds) {
            val lowRun = meld.type == MeldType.RUN && meld.cards.any { it.rank == 2 }
            for (c in meld.cards) {
                val seat = state.layOffContributors[c.id] ?: owner
                melded[seat] = (melded[seat] ?: 0) + rummy500CardValue(c, lowRun)
            }
        }
        return (0 until state.seatCount).associateWith { s ->
            melded.getValue(s) - state.hands[s].orEmpty().sumOf { rummy500CardValue(it) }
        }
    }

    private fun computeGoingOutScores(state: RummyDealState, winnerSeat: Int, isGin: Boolean): Map<Int, Int> {
        if (state.ruleset.presetId == "classic-rummy-500") return rummy500NetScores(state)
        if (state.ruleset.presetId == "indian-rummy") {
            // Indian Rummy: the declarer scores 0 and each loser takes their own unmatched points, capped at 80.
            return (0 until state.seatCount).associateWith { s ->
                if (s == winnerSeat) 0 else -minOf(80, estimateDeadwood(state.hands[s].orEmpty(), state.ruleset))
            }
        }
        val oppDeadwood = state.hands.filterKeys { it != winnerSeat }.values.sumOf { estimateDeadwood(it, state.ruleset) }
        val ginBonus = if (isGin) state.ruleset.intRule("ginBonus", 25) else 0
        val tableMeldPts = if (supportsTableMelds(state.ruleset)) {
            state.tableMelds.filter { it.first == winnerSeat }.sumOf { (_, m) -> m.cards.sumOf { cardDeadwoodValue(it) } }
        } else 0
        val totalPts = (oppDeadwood + ginBonus + tableMeldPts).coerceAtLeast(1)
        return applyUpcardMultiplier(state, (0 until state.seatCount).associateWith { s -> if (s == winnerSeat) totalPts else 0 })
    }

    private fun resolveStockExhaustedOutcome(state: RummyDealState): Pair<Int?, Map<Int, Int>> {
        if (state.ruleset.presetId == "classic-rummy-500") return null to rummy500NetScores(state)
        val deadwoods = state.hands.mapValues { (_, h) -> estimateDeadwood(h, state.ruleset) }
        val minDw = deadwoods.values.minOrNull() ?: return null to (0 until state.seatCount).associateWith { 0 }
        val leaders = deadwoods.filterValues { it == minDw }.keys.sorted()
        if (leaders.size != 1) {
            // Exact tie on stock exhaustion: draw deal (0 pts each)
            return null to (0 until state.seatCount).associateWith { 0 }
        }
        val winner = leaders.single()
        val diffPts = deadwoods.filterKeys { it != winner }.values.sumOf { (it - minDw).coerceAtLeast(0) }
        val scores = (0 until state.seatCount).associateWith { s -> if (s == winner) diffPts else 0 }
        return winner to scores
    }

    fun scoreDeal(state: RummyDealState): Map<Int, Int> {
        if (state.dealScores.isNotEmpty()) return state.dealScores
        val winner = state.winnerSeat ?: return resolveStockExhaustedOutcome(state).second
        return computeGoingOutScores(state, winner, isGin = estimateDeadwood(state.hands[winner].orEmpty(), state.ruleset) == 0 && !supportsTableMelds(state.ruleset))
    }
}

data class RummyDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val stock: List<Card>,
    val discardPile: List<Card>,
    val activeSeatIndex: Int,
    val hasDrawnThisTurn: Boolean,
    val winnerSeat: Int? = null,
    val dealComplete: Boolean = false,
    val consecutiveDiscardDraws: Int = 0,
    val tableMelds: List<Pair<Int, RummyMeld>> = emptyList(),
    val knockerSeat: Int? = null,
    val dealScores: Map<Int, Int> = emptyMap(),
    /** The deal's opening upcard (first discard), kept for Oklahoma Gin's knock limit and spade doubling. */
    val openingUpcard: Card? = null,
    /** Card id -> seat that laid it off onto another seat's meld (Rummy 500 credits the contributor). */
    val layOffContributors: Map<Int, Int> = emptyMap()
) {
    val isDealComplete: Boolean get() = dealComplete
}

class RummyAiPlayer(private val tier: Int) {
    fun shouldDrawDiscard(topDiscard: Card, hand: List<Card>, ruleset: Ruleset): Boolean {
        if (tier <= 2) return false
        if (RummyMeldingEngine.isWild(topDiscard, ruleset)) return true
        val sameRankCount = hand.count { it.rank == topDiscard.rank }
        val adjacentSameSuit = hand.count { it.suit == topDiscard.suit && kotlin.math.abs(it.rank - topDiscard.rank) == 1 }
        if (sameRankCount >= 2 || adjacentSameSuit >= 2) return true
        if (tier >= 8) {
            // Also take topDiscard if it completes a 3-card run (e.g., 5-6 + 7 or 5-7 + 6)
            val sameSuitRanks = hand.filter { it.suit == topDiscard.suit }.map { it.rank }.toSet()
            val r = topDiscard.rank
            val completesRun = ((r - 2) in sameSuitRanks && (r - 1) in sameSuitRanks) ||
                ((r - 1) in sameSuitRanks && (r + 1) in sameSuitRanks) ||
                ((r + 1) in sameSuitRanks && (r + 2) in sameSuitRanks)
            if (completesRun) return true
        }
        return false
    }

    fun chooseDiscard(hand: List<Card>, ruleset: Ruleset, recentDiscards: List<Card> = emptyList()): Card {
        val candidates = hand.filterNot { RummyMeldingEngine.isWild(it, ruleset) }
        if (candidates.isEmpty()) return hand.first()
        if (tier < 8) {
            return candidates.maxByOrNull { RummyMeldingEngine.cardDeadwoodValue(it) } ?: candidates.first()
        }
        // High-tier Rummy discipline: preserve completed melds & strong pair/sequence synergy,
        // shedding isolated high deadwood first.
        val recentSet = recentDiscards.takeLast(6)
        return candidates.maxByOrNull { card ->
            val others = hand.filter { it.id != card.id }
            val sameRankMates = others.count { it.rank == card.rank }
            val sameSuitRanks = others.filter { it.suit == card.suit }.map { it.rank }.toSet()
            val r = card.rank
            val inRun = ((r - 2) in sameSuitRanks && (r - 1) in sameSuitRanks) ||
                ((r - 1) in sameSuitRanks && (r + 1) in sameSuitRanks) ||
                ((r + 1) in sameSuitRanks && (r + 2) in sameSuitRanks)
            val inSet = sameRankMates >= 2
            val adj1 = others.count { it.suit == card.suit && kotlin.math.abs(it.rank - r) == 1 }
            val adj2 = others.count { it.suit == card.suit && kotlin.math.abs(it.rank - r) == 2 }
            val safeNearRecent = if (recentSet.any { it.rank == r || (it.suit == card.suit && kotlin.math.abs(it.rank - r) == 1) }) 4 else 0

            val meldLockPenalty = (if (inSet) 200 else 0) + (if (inRun) 200 else 0)
            val partialSynergyPenalty = sameRankMates * 22 + adj1 * 18 + adj2 * 6
            val deadwoodReward = RummyMeldingEngine.cardDeadwoodValue(card) * 3
            deadwoodReward + safeNearRecent - meldLockPenalty - partialSynergyPenalty
        } ?: candidates.first()
    }
}

object RummyMeldingFamily : GameFamilyEngine {
    override val familyId: String = RummyMeldingEngine.FAMILY_ID
    override val displayName: String = "Rummy & Melding"
    override val description: String = "Draw-and-discard set and run games from Gin Rummy and Canasta to Indian Rummy, Contract Rummy, and Mahjong-Card Rummy."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("knockThreshold", "Knock Deadwood Limit", "Maximum unmatched deadwood allowed to Knock.", "10", listOf("0", "5", "10")),
        HouseRuleSpec("ginBonus", "Gin Bonus", "Extra points for going out with 0 deadwood.", "25", listOf("20", "25", "31")),
        HouseRuleSpec("undercutBonus", "Undercut Bonus", "Bonus points when defender ties or beats knocker's deadwood.", "25", listOf("10", "20", "25")),
        HouseRuleSpec("jokersWild", "Jokers Wild", "Allow Jokers to substitute in sets and runs.", "true", listOf("true", "false")),
        HouseRuleSpec("deucesWild", "Deuces Wild", "Treat Twos as wild cards (Canasta style).", "false", listOf("true", "false")),
        HouseRuleSpec("requirePureSequence", "Pure Sequence Required", "Require at least 1 natural run without wilds (Indian Rummy).", "false", listOf("true", "false"))
    )

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private fun rummyPreset(
        id: String, name: String, summary: String, deckId: String, minP: Int, maxP: Int, rec: Set<Int>,
        region: String, partnership: Set<String>, hr: Map<String, String>, obj: String, flow: String, score: String, related: Set<String>
    ) = PresetMetadata(
        id = id, familyId = familyId, displayName = name, summary = summary,
        minPlayers = minP, maxPlayers = maxP, recommendedPlayers = rec,
        playTempo = PlayTempo.TURN_BASED, supportedPlayModes = modes,
        defaultRuleset = Ruleset("preset-$id", familyId, id, name, deckId, houseRules = hr),
        tags = mapOf(
            CatalogFacets.FAMILY to setOf(familyId),
            CatalogFacets.PARTNERSHIP to partnership,
            CatalogFacets.DECK_SYSTEM to setOf(deckId),
            CatalogFacets.REGION to setOf(region),
            CatalogFacets.TEMPO to setOf("Turn-Based"),
            CatalogFacets.MECHANICS to setOf("Melding", "Wild Cards"),
            CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"),
            CatalogFacets.COMPLEXITY to setOf("Medium"),
            CatalogFacets.SKILL_LUCK to setOf("High Strategy"),
            CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
            CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Color-Independent"),
            CatalogFacets.RELATED_GAMES to related
        ),
        quickRules = QuickRules(obj, flow, score),
        houseRuleSpecs = familyHouseRuleSpecs
    )

    override val presets: List<PresetMetadata> = listOf(
        rummyPreset("gin-rummy", "Gin Rummy", "Classic 2-player 10-card draw-and-discard duel with Knocking, Gin, and Undercuts.", DeckSystemIds.FRENCH_52, 2, 2, setOf(2), "North America", setOf("Free-for-All"), mapOf("knockThreshold" to "10", "ginBonus" to "25", "undercutBonus" to "25", "jokersWild" to "false"), "Reach 100 points first by minimizing deadwood and Knocking or going Gin.", "Draw from stock or discard, form sets/runs privately, discard 1 card.", "Difference in deadwood +25 for Gin; defender gets +25 on Undercut.", setOf("classic-rummy-500", "tonk")),
        rummyPreset("classic-rummy-500", "Classic Rummy & Rummy 500", "Table-melding Rummy with deep discard-pile pickup and layoffs onto any meld.", DeckSystemIds.FRENCH_52, 2, 6, setOf(3, 4), "Global", setOf("Free-for-All"), mapOf("deepDiscardPick" to "true", "layoffsEnabled" to "true"), "Score 500 points first from melded cards and layoffs.", "Draw top card or deep-pick discard pile (must meld picked card), lay melds, discard 1.", "Melded cards add points; leftover Hand cards subtract when someone goes out.", setOf("gin-rummy", "canasta", "contract-rummy")),
        rummyPreset("tonk", "Tonk", "Fast five-card rummy for stakes: go out, drop with the lowest hand, or be dealt a tonk.", DeckSystemIds.FRENCH_52, 2, 5, setOf(2, 4), "North America", setOf("Free-for-All"), mapOf("initialHandSize" to "5", "tonkAutoWin" to "49"), "Win stakes from every opponent by going out or by being lowest when somebody drops.", "At the start of your turn you may drop. Otherwise draw, lay down spreads of three or more, add cards to spreads on the table and throw a card.", "The winner gets 1 stake from each opponent, 2 for a tonk. If you drop and are not alone at the bottom, the winner gets a second stake from you.", setOf("gin-rummy", "classic-rummy-500")),
        rummyPreset("canasta", "Canasta", "South American 108-card double-deck partnership Rummy chasing 7-card Canastas with wild Twos and Frozen Piles.", DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(4), "Latin America", setOf("Fixed Partnerships", "Free-for-All"), mapOf("deucesWild" to "true", "jokersWild" to "true", "frozenPileEnabled" to "true"), "Score 5,000 Partnership points by melding sets of 7 (Canastas).", "Draw 2, meld sets (meeting initial meld minimum), discard 1; wilds freeze the discard pile.", "Natural Canasta = +500, Mixed Canasta = +300, Red Threes = +100 each.", setOf("classic-rummy-500", "contract-rummy")),
        rummyPreset("indian-rummy", "Indian Rummy (Paplu)", "13-card multi-deck Rummy featuring a cut-card dynamic wild Joker and mandatory Pure Sequence.", DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(4, 6), "South Asia", setOf("Free-for-All"), mapOf("requirePureSequence" to "true", "dynamicCutWild" to "true", "jokersWild" to "true"), "Arrange all 13 cards into valid sequences (including 1 pure natural run) and sets.", "Draw and discard; a cut card makes all matching-rank cards wild for the Deal.", "Winner scores 0; losers take unmatched deadwood points (capped at 80).", setOf("gin-rummy", "contract-rummy")),
        rummyPreset("contract-rummy", "Contract / Shanghai Rummy", "Multi-Deal progressive Rummy where every round demands a harder fixed combination of sets and runs.", DeckSystemIds.FRENCH_54_JOKERS, 3, 8, setOf(4, 6), "Global", setOf("Free-for-All"), mapOf("jokersWild" to "true", "progressiveContracts" to "true"), "Complete each round's required Contract and finish with the lowest cumulative deadwood.", "Round 1: 2 sets -> Round 2: set+run -> ... -> Round 7: 3 runs.", "Cards left in hand score penalty points when a player goes out.", setOf("classic-rummy-500", "canasta")),
        rummyPreset("mahjong-card-rummy", "Mahjong-Card Rummy", "136-card Bamboo/Characters/Circles + Winds & Dragons melding game inspired by traditional East Asian draw-and-meld play.", DeckSystemIds.MAHJONG_CARD_136, 2, 4, setOf(4), "East Asia", setOf("Free-for-All"), mapOf("distinctSuitSets" to "false", "jokersWild" to "false"), "Complete 4 melds (pungs/chows) plus 1 pair before your opponents.", "Draw from stock or claim a discard to complete a meld, then discard 1.", "Score base hand + pure-suit, dragon, and wind meld bonuses.", setOf("gin-rummy", "indian-rummy")),
        rummyPreset("chinchon", "Chinchón (Conga)", "Iconic Spanish & Argentine 40-card Latin-deck 7-card Rummy where a 7-card same-suit straight wins the whole Match immediately!", DeckSystemIds.LATIN_40, 2, 6, setOf(4), "Mediterranean", setOf("Free-for-All"), mapOf("initialHandSize" to "7", "knockThreshold" to "5", "jokersWild" to "false"), "Minimize deadwood across 7 cards, close the Deal at ≤5, or hit a 7-card Chinchón straight!", "Draw from stock or discard, organize sets/runs privately, discard 1 (or close face-down).", "Chinchón wins outright; closing with 0 deadwood scores -10; exceeding 100 eliminates.", setOf("gin-rummy", "escoba")),
        rummyPreset("buraco", "Buraco", "Brazil & Italy's wildly popular 108-card Canasta/Rummy hybrid with 11-card Morto reserve pots and clean/dirty 7-card Canastras!", DeckSystemIds.FRENCH_54_JOKERS, 2, 4, setOf(4), "Latin America", setOf("Fixed Partnerships", "Free-for-All"), mapOf("deucesWild" to "true", "jokersWild" to "true", "initialHandSize" to "11"), "Reach 3,000 points by building 7-card Canastras and picking up your 11-card Morto pot!", "Draw 1 or take the entire discard pile, meld runs/sets, empty your hand to grab a Morto.", "Clean Canastra = +200, Dirty Canastra = +100, Going Out = +100, unused Morto = -100.", setOf("canasta", "classic-rummy-500")),
        rummyPreset("kalooki", "Kalooki", "Caribbean & British multi-deck Contract Rummy featuring progressive set/run lay-downs and strict no-wild-overload rules.", DeckSystemIds.FRENCH_54_JOKERS, 3, 6, setOf(4, 5), "Latin America", setOf("Free-for-All"), mapOf("jokersWild" to "true", "initialHandSize" to "9", "progressiveContracts" to "true"), "Complete each round's contract (e.g. 3-3, 3-4, 4-4) and shed all cards for 0 penalty points.", "Nine Deals ask for more and more: three sets; two sets and a run; a set and two runs; three runs; four sets; and so on up to four runs. Draw, lay down the contract, add to any meld on the table and throw a card.", "Going out in one turn (Super Kalooki) doubles opponents' penalties.", setOf("contract-rummy", "canasta")),
        rummyPreset("five-star-rummy", "Five-Star Progressive Rummy", "Original 5-suit (Spades, Hearts, Diamonds, Clubs, Stars) progressive 11-Deal Rummy where each Deal's card count (3→K) is wild!", DeckSystemIds.FIVE_SUIT_65, 2, 7, setOf(4, 5), "North America", setOf("Free-for-All"), mapOf("jokersWild" to "true", "dynamicRoundWild" to "true", "initialHandSize" to "3"), "Finish all 11 progressive Deals (3 cards up to 13 cards) with the lowest cumulative deadwood!", "Draw 1, meld all cards into 3+ sets or same-suit runs (current Deal's rank is wild), discard 1.", "Remaining unmatched cards score face value (wilds = 20 pts) after someone goes out.", setOf("contract-rummy", "classic-rummy-500")),
        rummyPreset("michigan-rummy", "Michigan Rummy (Boodle)", "Family game in three acts: chips on the pay cards, a poker hand for its own pot, and then a run of Stops until somebody is out of cards.", DeckSystemIds.FRENCH_52, 3, 9, setOf(5, 6), "North America", setOf("Free-for-All"), mapOf("jokersWild" to "false", "potPayCards" to "true"), "Win the most chips from the pay cards, the poker pot and the kitty.", "The dealer may swap their hand for the spare one. Everyone decides whether to stake two on their best poker hand. Then the lowest card of a suit is led and whoever holds the next one plays it, until the run stops and a different suit is led.", "The 10, Jack, Queen, King and Ace of Hearts, King and Queen of Hearts together, and 8-9-10 of one suit win their pots. First out takes the kitty and a chip for each card left in every other hand.", setOf("sevens", "pope-joan-stops", "classic-rummy-500")),
        rummyPreset("scala-40", "Scala 40", "Italy's beloved double-deck 13-card Rummy classic demanding a 40-point opening meld and allowing live Joker swaps!", DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(4), "Mediterranean", setOf("Free-for-All"), mapOf("jokersWild" to "true", "initialHandSize" to "13", "openingMeldPoints" to "40"), "Open with 40+ points of sets/runs, empty your Hand, and avoid crossing 101 penalty points.", "Draw 1 from stock or discard, lay 40+ pts to open, swap real cards for table Jokers, discard 1.", "Going out on a single turn without prior melds ('Scala 40 in Mano') doubles rivals' penalties!", setOf("canasta", "buraco", "indian-rummy")),
        rummyPreset("hand-and-foot", "Hand & Foot", "Beloved American multi-deck Canasta evolution where each player empties an 11-card Hand AND an 11-card Foot to build Clean & Dirty Books!", DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(4), "North America", setOf("Fixed Partnerships", "Free-for-All"), mapOf("deucesWild" to "true", "jokersWild" to "true", "initialHandSize" to "11", "deckCopies" to "5"), "Outscore rivals across 4 progressive-minimum Deals (50/90/120/150) by building 7-card Books!", "Draw two cards or take up to seven from the pile, lay down sets and throw one card. Your first melds need 50 points in Deal 1, then 90, 120 and 150. When your hand is empty you pick up your foot.", "Clean canasta 500, mixed 300, going out 100, and the cards you melded. Cards left in hand or foot count against you, a red Three 300. After four Deals the highest total wins.", setOf("canasta", "buraco")),
        rummyPreset("continental-rummy", "Continental / May I? Rummy", "Classic 3–8 player progressive 7-Deal Contract Rummy featuring out-of-turn 'May I?' discard grabs (+1 penalty stock card)!", DeckSystemIds.FRENCH_54_JOKERS, 3, 8, setOf(4, 6), "Global", setOf("Free-for-All"), mapOf("jokersWild" to "true", "initialHandSize" to "11", "progressiveContracts" to "true", "mayIClaimsEnabled" to "true"), "Complete all 7 escalating Set/Run contracts with the lowest cumulative deadwood score!", "Draw 1 or call 'May I?' out of turn to claim a rejected discard (taking 1 extra stock card).", "Winner scores 0; rivals score leftover deadwood (Jokers = 50, Aces = 20, face = 10).", setOf("contract-rummy", "kalooki")),
        rummyPreset("conquian", "Conquián", "Mexico & Texas's historic 19th-century 40-card Latin-deck ancestor of ALL Rummy games—a tight 2-player forced-melding race to 11 cards!", DeckSystemIds.LATIN_40, 2, 2, setOf(2), "Latin America", setOf("Free-for-All"), mapOf("initialHandSize" to "10", "jokersWild" to "false", "forcedMeldOnDiscard" to "true"), "Be the first player to meld 11 cards (3+ sets and same-suit runs) out of a 40-card Latin pack!", "Flip top stock card; meld it or pass it—if you can force your rival to meld a discard, they MUST take it!", "First to complete 11 melded cards wins the Deal (ties carry over to the next pot!).", setOf("chinchon", "gin-rummy")),
        rummyPreset("samba-canasta", "Samba (Triple-Deck Canasta)", "1950s South American 3-deck (162-card) partnership Canasta supercharged with 7-card natural suit runs ('Sambas') worth 1,500 points!", DeckSystemIds.FRENCH_54_JOKERS, 4, 4, setOf(4), "Latin America", setOf("Fixed Partnerships"), mapOf("deckCopies" to "3", "initialHandSize" to "15", "jokersWild" to "true", "deucesWild" to "true", "sequencesAllowed" to "true"), "Reach 10,000 points first by building 7-card Red/Black Canastas and 1,500-point natural Sambas!", "Draw 2 cards per turn (discard 1); form rank melds OR 3+ natural suit sequences—only 2 wilds max per Canasta.", "Samba (7-card natural run) = +1,500, Red Canasta = +500, Black Canasta = +300, plus card & Red-Three bonuses!", setOf("canasta", "hand-and-foot", "buraco")),
        rummyPreset("oklahoma-gin", "Oklahoma Gin", "Sharp 2-player Gin Rummy variant where the initial upcard sets the Deal's knock threshold—and a Spade upcard doubles EVERY point!", DeckSystemIds.FRENCH_52, 2, 2, setOf(2), "North America", setOf("Free-for-All"), mapOf("initialHandSize" to "10", "upcardSetsKnockLimit" to "true", "spadeUpcardDoublesScore" to "true"), "Reach 150 points first while adapting to each Deal's dynamic knock ceiling (Ace upcard = Gin Only!)!", "Flip 1 upcard: its value (A=0 Gin-only, 2–9=face, 10–K=10) sets the max Knock deadwood; Spades double Deal points!", "Standard Gin (+25), Undercut (+25), and deadwood difference—doubled automatically whenever the upcard is a Spade!", setOf("gin-rummy", "classic-rummy-500")),
        rummyPreset("machiavelli-rummy", "Machiavelli (Italian Table-Split Rummy)", "Italy's beloved double-deck (104-card) puzzle-rummy where you can freely split, shift, and rearrange existing table melds to empty your Hand!", DeckSystemIds.FRENCH_52, 2, 5, setOf(3, 4), "Mediterranean", setOf("Free-for-All"), mapOf("deckCopies" to "2", "initialHandSize" to "15", "tableMeldRearrangement" to "true"), "Empty your Hand first by creating sets/runs and cleverly rearranging any valid melds already on the table!", "On your turn either meld/rearrange table cards (leaving all table groups valid 3+ sets or runs) or draw 1 card.", "First player to shed their final card wins the Deal; rivals count remaining card values as penalties.", setOf("scala-40", "buraco", "contract-rummy")),
        rummyPreset("hollywood-gin", "Hollywood Gin (3-Game Scorecard)", "1940s Hollywood club Gin Rummy where each winning Deal cascades simultaneously across THREE parallel 100-point games!", DeckSystemIds.FRENCH_52, 2, 2, setOf(2), "North America", setOf("Free-for-All"), mapOf("initialHandSize" to "10", "hollywoodThreeColumnScoring" to "true"), "Win all three staggered 100-point columns by stringing together hot Gin & Knock streaks!", "Standard 10-card Gin Rummy play: your 1st win scores in Game 1; 2nd win scores in Games 1 & 2; 3rd+ wins score in ALL THREE games at once!", "Each completed 100-point column awards +100 Game Bonus (+200 Shutout) + 25 pts per winning box!", setOf("gin-rummy", "oklahoma-gin")),
        rummyPreset("remigio-spanish", "Remigio (Spanish Double-Deck Rummy)", "Spain's classic 108-card 10-card Rummy where players aim to lay down their ENTIRE Hand at once (including the dazzling 10-card single-suit Chinchón)!", DeckSystemIds.FRENCH_54_JOKERS, 2, 6, setOf(4), "Mediterranean", setOf("Free-for-All"), mapOf("deckCopies" to "2", "initialHandSize" to "10", "jokersWild" to "true", "closeHandAllAtOnce" to "true"), "Close the Deal by melding all 10 cards in a single turn (or with ≤5 deadwood) and stay below the elimination limit!", "Draw 1 from stock/discard and discard 1 until your whole 10-card Hand forms valid 3+ sets and same-suit runs—then lay down to Close!", "Closing with 0 deadwood scores -10; closing with a 10-card pure run ('Remigio/Chinchón') wins the Match instantly!", setOf("chinchon", "scala-40", "gin-rummy")),
        rummyPreset("bolivia-canasta", "Bolivia (Triple-Deck Wild Canasta)", "South America's supercharged 162-card 3-deck Canasta featuring Escalera suit runs AND legendary 2,500-point Pure Wild-Card 'Bolivia' Canastas!", DeckSystemIds.FRENCH_54_JOKERS, 4, 4, setOf(4), "Latin America", setOf("Fixed Partnerships"), mapOf("deckCopies" to "3", "initialHandSize" to "15", "jokersWild" to "true", "deucesWild" to "true", "wildCanastaAllowed" to "true"), "Reach 15,000 points first by forging Escalera sequences, Red/Black Canastas, and 2,500-point Wild-Card Bolivias!", "Draw 2, discard 1; meld rank sets, 3+ natural suit Escaleras, OR pure 7-card wild melds (2s & Jokers = Bolivia!).", "Bolivia (7 wilds) = +2,500, Escalera (7 natural run) = +1,500, Red Canasta = +500, Black Canasta = +300!", setOf("samba-canasta", "canasta", "hand-and-foot")),
        rummyPreset("marriage-nepali", "Nepali Marriage (21-Card Rummy)", "Nepal & North India's legendary 156-card triple-deck 21-card Rummy featuring dynamic Tiplu/Poplu/Jhiplu wildcards and high-scoring 'Maal' treasure cards!", DeckSystemIds.FRENCH_52, 2, 5, setOf(4), "South Asia", setOf("Free-for-All"), mapOf("deckCopies" to "3", "initialHandSize" to "21", "tipluWildcardIndicator" to "true"), "Show 3 pure sequences first to peek the secret Tiplu wildcard, collect Maal treasures, and declare all 21 cards!", "Draw 1, discard 1; once you lay 3 pure runs ('Seen'), the hidden Tiplu card reveals all wildcards & Maal scoring cards (Poplu/Jhiplu/Marriage)!", "Winner collects Maal points + 3/10-point game fees from Seen/Unseen opponents!", setOf("indian-rummy", "mahjong-card-rummy", "canasta")),
        rummyPreset("hand-rummy-levant", "Hand / Konkan (Levantine 14-Card Rummy)", "Jordan, Lebanon, Syria & Palestine's beloved 108-card 14-card Rummy where players aim to finish in a single sweeping 'Hand' (or 2× Color Hand)!", DeckSystemIds.FRENCH_54_JOKERS, 2, 4, setOf(4), "Middle East", setOf("Free-for-All", "Fixed Partnerships"), mapOf("deckCopies" to "2", "initialHandSize" to "14", "jokersWild" to "true", "closeHandAllAtOnce" to "true"), "Lay down all 14 cards in one clean 'Hand' (sets & runs) and keep your penalty score lowest across 5 Deals!", "Draw 1 from Stock or Discard, discard 1; never lay partial melds—close all 14 cards at once (finishing on a Joker or Color Hand doubles rivals' penalties!).", "Normal Finish = -30, Joker/Color Hand = -60 (rivals pay 2× deadwood!); lowest total wins!", setOf("remigio-spanish", "indian-rummy", "scala-40")),
        rummyPreset("tranca-brazil", "Tranca (Brazilian Lock-Pile Canasta)", "Brazil's hugely popular 104-card 2v2 Rummy cousin of Buraco where Black Threes 'lock' ('trancar') the discard pile and Red Threes add +100!", DeckSystemIds.FRENCH_52, 2, 4, setOf(4), "Latin America", setOf("Fixed Partnerships", "Free-for-All"), mapOf("deckCopies" to "2", "initialHandSize" to "11", "deucesWild" to "true", "blackThreeLocksDiscard" to "true"), "Reach 3,000 points first by building Clean (+200) and Dirty (+100) Canastas while locking rivals out of the discard pile!", "Draw 1 (or sweep the ENTIRE discard pile if its top card melds into your hand—unless locked by a Black Three!); empty Hand to claim your 11-card Morto!", "Clean Canasta = +200, Dirty = +100, Red Three = +100, Going Out = +100, plus card values!", setOf("buraco", "canasta", "hand-and-foot")),
        rummyPreset("pife-cacheta", "Cacheta / Pife (Brazilian 9-Card Rummy)", "Brazil's beloved 104-card 9-card Rummy with a flipped 'Vira' wildcard indicator (the next card up in its suit is wild!) racing to 3 crisp melds!", DeckSystemIds.FRENCH_52, 2, 8, setOf(4, 5), "Latin America", setOf("Free-for-All"), mapOf("deckCopies" to "2", "initialHandSize" to "9", "viraWildcardIndicator" to "true"), "Complete three valid 3-card sets/runs (9 cards total!) first and call 'Bati!' before anyone else!", "Flip 1 Vira card (the next card up in the same suit becomes Wild!); draw 1 and discard 1 until all 9 cards form 3 clean melds!", "Winner escapes intact; every other player loses 1 life token (last survivor wins the pot!).", setOf("tonk", "tranca-brazil", "chinchon")),
        rummyPreset("arlington-rummy", "Arlington (No-Discard 7-Hand Rummy)", "Distinctive 105-card (2 decks + 1 Joker) 13-card Rummy with NO discard pile, wild 2s/Joker stealing from rivals' melds, and escalating 7-hand bonuses!", DeckSystemIds.FRENCH_54_JOKERS, 2, 4, setOf(4), "North America", setOf("Fixed Partnerships", "Free-for-All"), mapOf("deckCopies" to "2", "initialHandSize" to "13", "deucesWild" to "true", "jokersWild" to "true", "noDiscardPile" to "true"), "Score the most cumulative points across 7 hands by melding sets/runs and stealing opponent wilds!", "Draw 1 from the Stock (there is NO discard pile!); meld cards to the table or swap a natural card to steal any 2 or Joker used as a wild in an opponent's meld!", "Going out is worth 100 in each of the first three Deals, then 200, 300, 400 and 500. Everyone adds the cards they melded and takes off those left in hand.", setOf("canasta", "classic-rummy-500", "hand-and-foot")),
        rummyPreset("knock-rummy", "Knock Rummy (Poker Rum)", "Classic early-20th-century precursor to Gin Rummy where ANY player may Knock on ANY turn regardless of deadwood—with zero table melding!", DeckSystemIds.FRENCH_52, 2, 6, setOf(3, 4), "North America", setOf("Free-for-All"), mapOf("knockThreshold" to "99", "tableMeldingAllowed" to "false", "jokersWild" to "false"), "Catch opponents off-guard with a low deadwood Knock—or go Rum (0 deadwood) for a massive bonus!", "Draw from Stock or Discard and discard 1; keep all melds secret in Hand and Knock before discarding whenever you think you hold the lowest deadwood!", "Lowest deadwood wins the difference from every opponent (+25 for Going Rum; ties or lower rival hand undercuts the Knocker for +10 penalty!).", setOf("gin-rummy", "classic-rummy-500", "queen-city-rum")),
        rummyPreset("queen-city-rum", "Queen City Rum (Cincinnati Rummy)", "Classic Cincinnati Rummy where you may ONLY meld when Going Rummy all at once—and collect the value of YOUR OWN melded Hand from every opponent!", DeckSystemIds.FRENCH_52, 2, 6, setOf(4), "North America", setOf("Free-for-All"), mapOf("initialHandSize" to "7", "closeHandAllAtOnce" to "true", "winnerScoresOwnHand" to "true"), "Build a high-value 7- or 8-card fully melded Hand in secret, Go Rummy in one sweep, and collect your OWN hand's points from every rival!", "Draw from Stock or Discard and discard 1; no partial table melding allowed—hold high Face/10 melds to maximize your payout when you go out!", "Winner collects the full point value of their OWN melded Hand from every opponent (so high-card melds beat low-card melds!).", setOf("classic-rummy-500", "knock-rummy", "gin-rummy")),
        rummyPreset("tong-its", "Tong-Its (Filipino 12-Card Rummy)", "The Philippines' iconic 3-player 12-card Knock-Rummy sensation featuring concealed 4-of-a-kind 'Secret Sets', 'Tongit!' sweeps, 'Draw' challenges, and 'Sunog' burned penalties!", DeckSystemIds.FRENCH_52, 3, 3, setOf(3), "East Asia", setOf("Free-for-All"), mapOf("initialHandSize" to "12", "secretFourOfAKindBonus" to "true", "sunogBurnPenalty" to "true"), "Win by emptying all 12 cards ('Tongit!'), winning a 'Draw' low-hand challenge, or holding the lowest deadwood when Stock runs out—and NEVER stay 'Sunog' (unopened)!", "Draw 1 (or grab discard to meld immediately), expose sets/runs (sets of 4 may stay face-down for +3 bonus!), lay off, discard 1—or call 'Draw!' at start of turn!", "Win = +1 chip (+3 for Tongit or challenged Draw), +1 per Ace, +3 per Secret Quartet, +1 extra from any 'Sunog' (unopened) opponent!", setOf("tonk", "gin-rummy", "knock-rummy")),
        rummyPreset("three-thirteen", "Three Thirteen (Progressive 11-Round Wild Rummy)", "North America's beloved 11-Deal progressive Rummy climbing from 3 cards to 13 cards where each Deal's card count (3, 4, 5, ..., Kings!) becomes that round's Wild Card!", DeckSystemIds.FRENCH_52, 2, 6, setOf(4), "North America", setOf("Free-for-All"), mapOf("initialHandSize" to "3", "dynamicRoundWild" to "true", "progressiveRounds" to "11"), "Finish all 11 Deals (3s wild → Kings wild!) with the single lowest cumulative deadwood total!", "Each round deal N cards (N = 3..13) and make all cards of rank N Wild! Draw 1, discard 1 until someone melds their whole hand—giving everyone else 1 final turn!", "Winner scores 0; rivals score unmatched card values (A=1, 2–10=face, J/Q/K=10)!", setOf("five-star-rummy", "contract-rummy", "classic-rummy-500")),
        rummyPreset("seven-bridge", "Seven Bridge (Japanese Mahjong-Style Rummy)", "Japan's classic 7-card Rummy blending Mahjong-inspired 'Chî' & 'Pon' discard claims with solo-meldable Sevens that double leftover hand scores!", DeckSystemIds.FRENCH_52, 2, 5, setOf(3), "East Asia", setOf("Free-for-All"), mapOf("initialHandSize" to "7", "sevensMeldAlone" to "true", "chiPonDiscardClaims" to "true"), "Empty your 7-card Hand (always ending with a final discard!) and reach 200 points first—doubling your score if you go out all at once!", "Draw 1 from Stock (or claim the top discard via Chî/Pon to lay a new meld immediately!); any 7 can be melded ALL ALONE to anchor a suit sequence!", "Winner collects opponents' leftover points (A=1, 2–10=face, J/Q/K=10; optional 2× multiplier per unplayed 7!).", setOf("hoola-korean", "mahjong-card-rummy", "classic-rummy-500")),
        rummyPreset("hoola-korean", "Hoola (Korean 7-Card Rummy)", "South Korea's lightning-fast 7-card cousin of Seven Bridge featuring solo-meldable Sevens, 'Thank You!' discard grabs, 'Stop!' low-count calls, and instant Four-Sevens sweeps!", DeckSystemIds.FRENCH_52, 2, 5, setOf(3, 4), "East Asia", setOf("Free-for-All"), mapOf("initialHandSize" to "7", "sevensMeldAlone" to "true", "fourSevensInstantWin" to "true"), "Go out ('Hoola!'), claim Four Sevens immediately, or call 'Stop!' with the lowest hand total!", "Draw 1 or call 'Thank You!' to immediately meld a discard; any 7 melds solo and unlocks laying off adjacent 6s/8s!", "Going Hoola in one turn doubles every opponent's penalty; failing to meld a single card ('No Meld') doubles your loss!", setOf("seven-bridge", "tong-its", "tonk")),
        rummyPreset("biriba-greek", "Biriba (Greek Bonus-Suit Buraco)", "Greece & Cyprus's cherished 108-card 2v2 Buraco classic featuring two 11-card 'Biribakia' reserve pots, a flipped 'Kózi' bonus suit, and 13-card Full Biribas!", DeckSystemIds.FRENCH_54_JOKERS, 2, 4, setOf(4), "Mediterranean", setOf("Fixed Partnerships", "Free-for-All"), mapOf("deckCopies" to "2", "initialHandSize" to "11", "deucesWild" to "true", "jokersWild" to "true", "koziBonusSuit" to "true"), "Reach 3,050+ points by claiming your team's 11-card Biribaki and building Clean, Dirty, and Kózi-suit 7+ card Biribas!", "Flip 1 card to reveal the Deal's 'Kózi' bonus suit (worth extra Biriba points!); draw 1 or scoop the discard pile, empty your hand for a Biribaki, and go out!", "Going out 100, a clean biriba 200, a mixed one 100 and a full thirteen-card run 500, all doubled in the Kozi suit. A side that never took its Biribaki loses 100. 3,050 points win.", setOf("buraco", "tranca-brazil", "canasta")),
        rummyPreset("khanhoo", "Khanhoo / Kanhu (Classic Chinese Rummy Ancestor)", "One of the oldest rummies, played with a special pack of low cards, the court cards of Spades and a Joker: meld for points, claim discards out of turn and be the first to go out.", DeckSystemIds.MAHJONG_CARD_136, 2, 5, setOf(3, 4), "East Asia", setOf("Free-for-All"), mapOf("initialHandSize" to "15", "distinctSuitSets" to "false", "jokersWild" to "false", "khanhooBonuses" to "true"), "Reach 50 points with melds and by going out.", "Draw a card or claim the discard for a meld that uses it, lay down melds and throw a card. A player further round may take the discard before you with a more valuable meld.", "Runs of a suit and three Aces 1, a mixed triplet 2, three court cards of Spades 3, a court card of Spades with its own pair 4, Khanhoo 5, double court 10, double triplet 10, double Khanhoo 15. Going out adds 5.", setOf("mahjong-card-rummy", "kowah", "conquian")),
        rummyPreset("kowah", "Kowah (Javanese Checki Rummy)", "Featured in Sid Sackson's Card Games Around the World: Indonesia's suspenseful 8-card multi-deck Rummy where declaring 'Checki!' forces rivals to reveal every Stock draw!", DeckSystemIds.FRENCH_52, 2, 6, setOf(4), "East Asia", setOf("Free-for-All"), mapOf("deckCopies" to "2", "initialHandSize" to "8", "checkiOpenDraws" to "true"), "Form two 3-of-a-kind sets + one exact identical pair, declare 'Checki!', and snatch the winning 3rd exact copy from any draw or discard!", "Draw 1 from Stock or Discard and discard 1; once you hold 2 triplets + 1 identical rank-and-suit pair, expose the pair ('Checki!')—every rival's Stock draw is now revealed and claimable!", "Win by claiming a rival's Stock draw = 1×, claiming a discard = 2×, or self-drawing your winning 3rd card = 3×!", setOf("khanhoo", "totit", "mahjong-card-rummy")),
        rummyPreset("zetema", "Zetema (Victorian 65-Card Tableau Melding)", "1871 English masterpiece revived in Sid Sackson's A Gamut of Games & praised by David Parlett: a 65-card pack, 13-rank open Tableau, 5-card Zetemas, and 150-point multi-Marriage bursts!", DeckSystemIds.FIVE_SUIT_65, 2, 6, setOf(2, 4), "Western Europe", setOf("Free-for-All", "Fixed Partnerships"), mapOf("initialHandSize" to "6", "thirteenRankTableau" to "true", "fiveCardZetemaScoring" to "true"), "Race to 300 points (200 in 4–6 player partnerships) by scoring Flushes, Sequences, multi-Marriages, and 5-of-a-kind Zetemas!", "Refill Hand to 6 cards from Stock, optionally declare 1 meld (or multiple K+Q Marriages pulling Kings/Queens straight off the open Tableau!), then discard 1 card onto its matching rank pile!", "5-card Zetema (5th copy of a rank!) = 5–50 pts (Jacks=20, A/5=15); Marriages cascade 10 → 30 → 60 → 100 → 150 pts!", setOf("bezique", "polish-bezique", "five-star-rummy"))
    ).map { it.withOwnRules() }
}
