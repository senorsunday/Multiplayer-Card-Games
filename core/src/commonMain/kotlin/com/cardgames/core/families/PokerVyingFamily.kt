package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*
import kotlin.random.Random

enum class PokerRankingSystem {
    STANDARD_HIGH,
    SHORT_DECK_6_PLUS,
    LOWBALL_A_TO_5,
    LOWBALL_2_TO_7,
    HI_LO_8_OR_BETTER,
    THREE_CARD_TEEN_PATTI,
    BADUGI
}

enum class BettingLimit { NO_LIMIT, POT_LIMIT, FIXED_LIMIT }

enum class HandCategory(val rankWeight: Int, val label: String) {
    HIGH_CARD(0, "High Card"),
    ONE_PAIR(1, "One Pair"),
    TWO_PAIR(2, "Two Pair"),
    THREE_OF_A_KIND(3, "Three of a Kind"),
    STRAIGHT(4, "Straight"),
    FLUSH(5, "Flush"),
    FULL_HOUSE(6, "Full House"),
    FOUR_OF_A_KIND(7, "Four of a Kind"),
    STRAIGHT_FLUSH(8, "Straight Flush"),
    FIVE_OF_A_KIND(9, "Five of a Kind")
}

data class EvaluatedHand(
    val category: HandCategory,
    val scoreVector: List<Int>,
    val description: String = category.label,
    val selectedCards: List<Card> = emptyList()
) : Comparable<EvaluatedHand> {
    override fun compareTo(other: EvaluatedHand): Int {
        val len = maxOf(scoreVector.size, other.scoreVector.size)
        for (i in 0 until len) {
            val a = scoreVector.getOrElse(i) { 0 }
            val b = other.scoreVector.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }
}

sealed class PokerAction {
    object Fold : PokerAction()
    object Check : PokerAction()
    object Call : PokerAction()
    data class BetOrRaise(val amount: Long) : PokerAction()
    object AllIn : PokerAction()
}

data class PokerSeatState(
    val seatIndex: Int,
    val holeCards: List<Card>,
    val upCards: List<Card> = emptyList(),
    val stack: Long,
    val committedThisStreet: Long = 0L,
    val totalCommitted: Long = 0L,
    val folded: Boolean = false,
    val allIn: Boolean = false
)

data class SidePot(val amount: Long, val eligibleSeats: Set<Int>)

data class PokerDealState(
    val ruleset: Ruleset,
    val seats: Map<Int, PokerSeatState>,
    val communityCards: List<Card>,
    val secondRunoutCommunityCards: List<Card> = emptyList(),
    val remainingDeck: List<Card>,
    val streetIndex: Int = 0,
    val currentBet: Long = 0L,
    val minRaise: Long = 0L,
    val activeSeatIndex: Int = 0,
    val actedSeatsThisStreet: Set<Int> = emptySet(),
    val raisesThisStreet: Int = 0,
    val inDrawPhase: Boolean = false,
    val drawSeatsCompleted: Set<Int> = emptySet(),
    val drawsRemaining: Int = 0,
    val dealComplete: Boolean = false,
    val dealerSeatIndex: Int = 0,
    val discardedMuck: List<Card> = emptyList()
) {
    val totalPot: Long get() = seats.values.sumOf { it.totalCommitted }
    val activeUnfoldedSeats: List<Int> get() = seats.values.filter { !it.folded }.map { it.seatIndex }.sorted()
}

data class BlackjackHandState(
    val cards: List<Card>,
    val wager: Long,
    val stood: Boolean = false,
    val doubled: Boolean = false,
    val surrendered: Boolean = false
)

data class TrucoDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val trickWinners: List<Int>,
    val trucoLevel: Int = 1, // 1=normal, 2=Truco, 3=Retruco, 4=Vale Cuatro
    val envidoClaimed: Boolean = false
)

/**
 * Parameterized Poker, Vying & Comparing Engine.
 * Supports Hold'em, Omaha (High/Hi-Lo), 5-Card Draw, 7-Card Stud, Short-Deck 6+, Teen Patti,
 * Badugi, Truco (Latin 40), and Blackjack (21) with virtual Play-Chips and Wild Cards.
 */
object PokerVyingEngine {
    const val FAMILY_ID = "poker-vying"

    fun effectiveExactHoleCards(ruleset: Ruleset): Int {
        val explicit = ruleset.intRule("exactHoleCards", 0)
        if (explicit > 0) return explicit
        if (ruleset.boolRule("mustUseExactlyTwoHoleCards", false) || ruleset.boolRule("mustUseTwoHoleCards", false)) {
            return 2
        }
        return 0
    }

    fun isHiLoRuleset(ruleset: Ruleset): Boolean =
        ruleset.stringRule("rankingSystem", "") == PokerRankingSystem.HI_LO_8_OR_BETTER.name ||
            ruleset.boolRule("splitPotHiLo", false) ||
            ruleset.boolRule("hiLoSplit", false)

    /** Whether hands are ranked in a way that knows wild cards: the high hands do, lowball, Badugi and three-card hands don't. */
    fun playsWildCards(ruleset: Ruleset): Boolean = ruleset.stringRule("rankingSystem", PokerRankingSystem.STANDARD_HIGH.name) in setOf(
        PokerRankingSystem.STANDARD_HIGH.name, PokerRankingSystem.SHORT_DECK_6_PLUS.name, PokerRankingSystem.HI_LO_8_OR_BETTER.name
    )

    /** The pack a Deal is played with. The usual one has no Jokers, so they come in when they are wild. */
    fun packFor(ruleset: Ruleset): String =
        if (ruleset.deckSystemId == DeckSystemIds.FRENCH_52 && ruleset.boolRule("jokersWild", false) && playsWildCards(ruleset)) DeckSystemIds.FRENCH_54_JOKERS
        else ruleset.deckSystemId

    fun isWildCard(card: Card, ruleset: Ruleset): Boolean {
        if (card.suit == "JOKER" && ruleset.boolRule("jokersWild", false)) return true
        if (card.rank == 2 && ruleset.boolRule("deucesWild", false)) return true
        if (card.rank == 11 && card.suit in setOf("SPADES", "HEARTS") && ruleset.boolRule("oneEyedJacksWild", false)) {
            return true
        }
        return false
    }

    /**
     * Evaluates the strongest 5-card hand from [holeCards] + [communityCards], honoring:
     *  - Omaha exact-hole-card constraint (`exactHoleCards = 2`)
     *  - Short-Deck 6+ ranking (Flush beats Full House; A-6-7-8-9 straight)
     *  - Wild Cards (Jokers, Deuces Wild, One-Eyed Jacks)
     *  - 3-Card Teen Patti & Badugi specialized evaluators
     */
    fun evaluateHand(
        holeCards: List<Card>,
        communityCards: List<Card>,
        ruleset: Ruleset
    ): EvaluatedHand {
        val ranking = PokerRankingSystem.valueOf(
            ruleset.stringRule("rankingSystem", PokerRankingSystem.STANDARD_HIGH.name)
        )
        return when (ranking) {
            PokerRankingSystem.THREE_CARD_TEEN_PATTI -> evaluateBestThreeCard(holeCards + communityCards)
            PokerRankingSystem.BADUGI -> evaluateBadugi(holeCards)
            PokerRankingSystem.LOWBALL_A_TO_5 -> evaluateLowball(holeCards + communityCards, aceLow = true)
            PokerRankingSystem.LOWBALL_2_TO_7 -> evaluateLowball(holeCards + communityCards, aceLow = false)
            else -> evaluateBestFiveCard(
                holeCards = holeCards,
                communityCards = communityCards,
                exactHoleCards = effectiveExactHoleCards(ruleset),
                shortDeck = (ranking == PokerRankingSystem.SHORT_DECK_6_PLUS),
                ruleset = ruleset
            )
        }
    }

    /**
     * Evaluates an 8-or-better qualifying Low hand for Omaha/Stud Hi-Lo Split.
     * Returns null if no 5-card unpaired hand with max rank <= 8 exists.
     */
    fun evaluateHiLoLowQualifier(holeCards: List<Card>, communityCards: List<Card>, exactHoleCards: Int = 0): EvaluatedHand? {
        val combos = generateFiveCardCombos(holeCards, communityCards, exactHoleCards)
        var bestLow: EvaluatedHand? = null
        for (five in combos) {
            val lowRanks = five.map { if (it.rank == 14) 1 else it.rank }
            if (lowRanks.toSet().size == 5 && lowRanks.max() <= 8) {
                val sortedDesc = lowRanks.sortedDescending()
                // Invert ranks so standard compareTo picks the LOWEST high card as strongest
                val score = sortedDesc.map { 15 - it }
                val ordered = five.sortedByDescending { if (it.rank == 14) 1 else it.rank }
                val cand = EvaluatedHand(HandCategory.HIGH_CARD, score, "Low ${sortedDesc.first()}-high", selectedCards = ordered)
                if (bestLow == null || cand > bestLow) bestLow = cand
            }
        }
        return bestLow
    }

    private fun evaluateBestFiveCard(
        holeCards: List<Card>,
        communityCards: List<Card>,
        exactHoleCards: Int,
        shortDeck: Boolean,
        ruleset: Ruleset
    ): EvaluatedHand {
        val combos = generateFiveCardCombos(holeCards, communityCards, exactHoleCards)
        require(combos.isNotEmpty()) { "Not enough cards to form a 5-card Poker hand" }
        return combos.maxOf { evalExactFive(it, shortDeck, ruleset) }
    }

    private fun generateFiveCardCombos(
        hole: List<Card>,
        board: List<Card>,
        exactHoleCards: Int
    ): List<List<Card>> {
        if (exactHoleCards > 0 && board.size >= 5 - exactHoleCards && hole.size >= exactHoleCards) {
            val holeCombos = combinations(hole, exactHoleCards)
            val boardCombos = combinations(board, 5 - exactHoleCards)
            val out = ArrayList<List<Card>>(holeCombos.size * boardCombos.size)
            for (h in holeCombos) for (b in boardCombos) out += (h + b)
            return out
        }
        val pool = hole + board
        return if (pool.size <= 5) listOf(pool) else combinations(pool, 5)
    }

    private fun orderFiveCards(five: List<Card>, straightHigh: Int?, shortDeck: Boolean): List<Card> {
        if (straightHigh != null) {
            val wheelAceLow = (!shortDeck && straightHigh == 5) || (shortDeck && straightHigh == 9)
            return if (wheelAceLow) {
                five.sortedByDescending { if (it.rank == 14) 1 else it.rank }
            } else {
                five.sortedByDescending { it.rank }
            }
        }
        val counts = five.groupingBy { it.rank }.eachCount()
        return five.sortedWith(compareByDescending<Card> { counts.getValue(it.rank) }.thenByDescending { it.rank })
    }

    private fun evalExactFive(five: List<Card>, shortDeck: Boolean, ruleset: Ruleset): EvaluatedHand {
        val wildCount = five.count { isWildCard(it, ruleset) }
        val naturals = five.filterNot { isWildCard(it, ruleset) }
        if (wildCount > 0) {
            return evalFiveWithWilds(five, naturals, wildCount, shortDeck)
        }

        val ranks = five.map { it.rank }.sortedDescending()
        val counts = ranks.groupingBy { it }.eachCount()
        val grouped = counts.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
        val isFlush = five.size >= 5 && five.map { it.suit }.toSet().size == 1
        val straightHigh = if (five.size >= 5) detectStraightHigh(ranks, shortDeck) else null
        val ordered = orderFiveCards(five, straightHigh, shortDeck)

        val flushWeight = if (shortDeck) 6 else 5
        val fullHouseWeight = if (shortDeck) 5 else 6
        val g0 = grouped.getOrNull(0)
        val g1 = grouped.getOrNull(1)
        val g2 = grouped.getOrNull(2)

        return when {
            isFlush && straightHigh != null -> EvaluatedHand(HandCategory.STRAIGHT_FLUSH, listOf(8, straightHigh), selectedCards = ordered)
            g0 != null && g0.value == 4 -> EvaluatedHand(HandCategory.FOUR_OF_A_KIND, listOf(7, g0.key, g1?.key ?: 0), selectedCards = ordered)
            g0 != null && g0.value == 3 && g1 != null && g1.value == 2 ->
                EvaluatedHand(HandCategory.FULL_HOUSE, listOf(fullHouseWeight, g0.key, g1.key), selectedCards = ordered)
            isFlush -> EvaluatedHand(HandCategory.FLUSH, listOf(flushWeight) + ranks, selectedCards = ordered)
            straightHigh != null -> EvaluatedHand(HandCategory.STRAIGHT, listOf(4, straightHigh), selectedCards = ordered)
            g0 != null && g0.value == 3 -> EvaluatedHand(HandCategory.THREE_OF_A_KIND, listOf(3, g0.key) + grouped.drop(1).map { it.key }, selectedCards = ordered)
            g0 != null && g0.value == 2 && g1 != null && g1.value == 2 ->
                EvaluatedHand(HandCategory.TWO_PAIR, listOf(2, g0.key, g1.key, g2?.key ?: 0), selectedCards = ordered)
            g0 != null && g0.value == 2 -> EvaluatedHand(HandCategory.ONE_PAIR, listOf(1, g0.key) + grouped.drop(1).map { it.key }, selectedCards = ordered)
            else -> EvaluatedHand(HandCategory.HIGH_CARD, listOf(0) + ranks, selectedCards = ordered)
        }
    }

    private fun evalFiveWithWilds(five: List<Card>, naturals: List<Card>, wildCount: Int, shortDeck: Boolean): EvaluatedHand {
        val natRanks = naturals.map { it.rank }.sortedDescending()
        val counts = natRanks.groupingBy { it }.eachCount()
        val grouped = counts.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
        val maxSame = (grouped.firstOrNull()?.value ?: 0) + wildCount
        val topRank = grouped.firstOrNull()?.key ?: 14
        val sameSuit = naturals.map { it.suit }.toSet().size <= 1
        val wilds = five.filter { it !in naturals }
        val ordered = naturals.sortedWith(compareByDescending<Card> { counts.getValue(it.rank) }.thenByDescending { it.rank }) + wilds

        if (maxSame >= 5) return EvaluatedHand(HandCategory.FIVE_OF_A_KIND, listOf(9, topRank), selectedCards = ordered)

        // Check straight flush with wilds
        if (sameSuit) {
            val sfHigh = bestWildStraightHigh(natRanks, wildCount, shortDeck)
            if (sfHigh != null) return EvaluatedHand(HandCategory.STRAIGHT_FLUSH, listOf(8, sfHigh), selectedCards = ordered)
        }
        if (maxSame == 4) {
            val kicker = grouped.drop(1).firstOrNull()?.key ?: 14
            return EvaluatedHand(HandCategory.FOUR_OF_A_KIND, listOf(7, topRank, kicker), selectedCards = ordered)
        }
        val flushWeight = if (shortDeck) 6 else 5
        val fullHouseWeight = if (shortDeck) 5 else 6

        val canFullHouse = grouped.size <= 2 && maxSame >= 3
        if (canFullHouse && !shortDeck) {
            val secondRank = grouped.getOrNull(1)?.key ?: 13
            return EvaluatedHand(HandCategory.FULL_HOUSE, listOf(fullHouseWeight, topRank, secondRank), selectedCards = ordered)
        }
        if (sameSuit) {
            val filled = (natRanks + List(wildCount) { 14 }).sortedDescending()
            return EvaluatedHand(HandCategory.FLUSH, listOf(flushWeight) + filled, selectedCards = ordered)
        }
        if (canFullHouse && shortDeck) {
            val secondRank = grouped.getOrNull(1)?.key ?: 13
            return EvaluatedHand(HandCategory.FULL_HOUSE, listOf(fullHouseWeight, topRank, secondRank), selectedCards = ordered)
        }
        val stHigh = bestWildStraightHigh(natRanks, wildCount, shortDeck)
        if (stHigh != null) return EvaluatedHand(HandCategory.STRAIGHT, listOf(4, stHigh), selectedCards = ordered)
        if (maxSame == 3) {
            return EvaluatedHand(HandCategory.THREE_OF_A_KIND, listOf(3, topRank) + grouped.drop(1).map { it.key }, selectedCards = ordered)
        }
        return EvaluatedHand(HandCategory.ONE_PAIR, listOf(1, topRank) + grouped.drop(1).map { it.key }, selectedCards = ordered)
    }

    private fun detectStraightHigh(sortedDesc: List<Int>, shortDeck: Boolean): Int? {
        if (sortedDesc.toSet().size != 5) return null
        if (sortedDesc.first() - sortedDesc.last() == 4) return sortedDesc.first()
        if (!shortDeck && sortedDesc == listOf(14, 5, 4, 3, 2)) return 5
        if (shortDeck && sortedDesc == listOf(14, 9, 8, 7, 6)) return 9
        return null
    }

    private fun bestWildStraightHigh(natRanks: List<Int>, wildCount: Int, shortDeck: Boolean): Int? {
        if (natRanks.toSet().size != natRanks.size) return null
        val candidates = mutableListOf<List<Int>>()
        val minStart = if (shortDeck) 6 else 2
        for (high in 14 downTo (minStart + 4)) {
            candidates += ((high - 4)..high).toList()
        }
        candidates += if (shortDeck) listOf(14, 6, 7, 8, 9) else listOf(14, 2, 3, 4, 5)
        for (window in candidates) {
            if (natRanks.all { it in window } && window.size - natRanks.size <= wildCount) {
                return if (window == listOf(14, 2, 3, 4, 5)) 5
                else if (window == listOf(14, 6, 7, 8, 9)) 9
                else window.max()
            }
        }
        return null
    }

    // Teen Patti ranking applied as a house rule to a game that deals more (or fewer) than 3 cards:
    // the best 3-card combination counts; with fewer than 3 cards only Pair / High Card are possible.
    private fun evaluateBestThreeCard(cards: List<Card>): EvaluatedHand {
        if (cards.size == 3) return evaluateThreeCard(cards)
        if (cards.size < 3) {
            val ordered = cards.sortedByDescending { it.rank }
            val ranks = ordered.map { it.rank }
            return if (ranks.size == 2 && ranks[0] == ranks[1]) {
                EvaluatedHand(HandCategory.ONE_PAIR, listOf(1, ranks[0]), "Pair", selectedCards = ordered)
            } else {
                EvaluatedHand(HandCategory.HIGH_CARD, listOf(0) + ranks, "High Card", selectedCards = ordered)
            }
        }
        var best: EvaluatedHand? = null
        for (i in 0 until cards.size - 2) for (j in i + 1 until cards.size - 1) for (k in j + 1 until cards.size) {
            val eval = evaluateThreeCard(listOf(cards[i], cards[j], cards[k]))
            if (best == null || eval > best) best = eval
        }
        return best!!
    }

    // Teen Patti / 3-Card Brag: Trail (Trips) > Pure Sequence (SF) > Sequence (Straight) > Color (Flush) > Pair > High
    private fun evaluateThreeCard(cards: List<Card>): EvaluatedHand {
        require(cards.size == 3) { "Teen Patti requires 3 cards" }
        val ordered = cards.sortedByDescending { it.rank }
        val ranks = ordered.map { it.rank }
        val sameSuit = cards.map { it.suit }.toSet().size == 1
        val isTrips = ranks.toSet().size == 1
        val isStraight = (ranks[0] - ranks[1] == 1 && ranks[1] - ranks[2] == 1) || ranks == listOf(14, 3, 2)
        // A-2-3 ranks just below A-K-Q and above K-Q-J in Teen Patti: key 15 for A-K-Q, 14 for A-2-3, else the top card.
        val straightKey = when {
            ranks == listOf(14, 3, 2) -> 14
            ranks[0] == 14 -> 15
            else -> ranks[0]
        }
        val counts = ranks.groupingBy { it }.eachCount()
        val pairOrdered = cards.sortedWith(compareByDescending<Card> { counts.getValue(it.rank) }.thenByDescending { it.rank })
        return when {
            isTrips -> EvaluatedHand(HandCategory.THREE_OF_A_KIND, listOf(5, ranks[0]), "Trail", selectedCards = ordered)
            sameSuit && isStraight -> EvaluatedHand(HandCategory.STRAIGHT_FLUSH, listOf(4, straightKey), "Pure Sequence", selectedCards = ordered)
            isStraight -> EvaluatedHand(HandCategory.STRAIGHT, listOf(3, straightKey), "Sequence", selectedCards = ordered)
            sameSuit -> EvaluatedHand(HandCategory.FLUSH, listOf(2) + ranks, "Color", selectedCards = ordered)
            counts.values.any { it == 2 } -> {
                val pairRank = counts.entries.first { it.value == 2 }.key
                val kicker = counts.entries.first { it.value == 1 }.key
                EvaluatedHand(HandCategory.ONE_PAIR, listOf(1, pairRank, kicker), "Pair", selectedCards = pairOrdered)
            }
            else -> EvaluatedHand(HandCategory.HIGH_CARD, listOf(0) + ranks, "High Card", selectedCards = ordered)
        }
    }

    // Badugi: largest subset of distinct suits & distinct ranks; Ace is low (1), lower ranks win
    private fun evaluateBadugi(cards: List<Card>): EvaluatedHand {
        var bestCount = 0
        var bestRanksDesc = listOf(14, 14, 14, 14)
        var bestSubset: List<Card> = emptyList()
        val n = cards.size
        for (mask in 1 until (1 shl n)) {
            val subset = (0 until n).filter { (mask and (1 shl it)) != 0 }.map { cards[it] }
            val mappedRanks = subset.map { if (it.rank == 14) 1 else it.rank }
            if (subset.map { it.suit }.toSet().size == subset.size && mappedRanks.toSet().size == subset.size) {
                val desc = mappedRanks.sortedDescending()
                if (subset.size > bestCount || (subset.size == bestCount && compareListsLex(desc, bestRanksDesc) < 0)) {
                    bestCount = subset.size
                    bestRanksDesc = desc
                    bestSubset = subset.sortedByDescending { if (it.rank == 14) 1 else it.rank }
                }
            }
        }
        val inverted = bestRanksDesc.map { 15 - it }
        return EvaluatedHand(HandCategory.HIGH_CARD, listOf(bestCount) + inverted, "$bestCount-Card Badugi", selectedCards = bestSubset)
    }

    /**
     * Best low hand from [cards] (every five-card subset when more are held). Ace-to-Five ignores straights and
     * flushes and plays the Ace low; Deuce-to-Seven counts them against the hand and plays the Ace high.
     * The returned vector inverts the "lower wins" order so the usual higher-is-better comparison applies.
     */
    private fun evaluateLowball(cards: List<Card>, aceLow: Boolean): EvaluatedHand {
        fun lowVector(five: List<Card>): List<Int> = if (aceLow) {
            val ranks = five.map { if (it.rank == 14) 1 else it.rank }
            val grouped = ranks.groupingBy { it }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
            val category = when {
                grouped[0].value >= 5 -> 9 // five of a kind, only with more than one deck: the worst low
                grouped[0].value == 4 -> 7
                grouped[0].value == 3 && grouped.getOrNull(1)?.value == 2 -> 6
                grouped[0].value == 3 -> 3
                grouped[0].value == 2 && grouped.getOrNull(1)?.value == 2 -> 2
                grouped[0].value == 2 -> 1
                else -> 0
            }
            listOf(category) + grouped.flatMap { (r, c) -> List(c) { r } }
        } else if (five.size == 5) {
            evaluateDeuceToSevenLow(five)
        } else {
            listOf(0) + five.map { it.rank }.sortedDescending()
        }
        val candidates = if (cards.size <= 5) listOf(cards) else fiveCardSubsets(cards)
        val bestPair = candidates.map { it to lowVector(it) }
            .minWithOrNull { a, b -> compareListsLex(a.second, b.second) }
        val bestCards = bestPair?.first?.sortedByDescending { if (aceLow && it.rank == 14) 1 else it.rank }.orEmpty()
        val best = bestPair?.second ?: listOf(0)
        return EvaluatedHand(HandCategory.HIGH_CARD, best.map { 15 - it }, "Lowball", selectedCards = bestCards)
    }

    private fun fiveCardSubsets(cards: List<Card>): List<List<Card>> {
        val out = mutableListOf<List<Card>>()
        fun pick(start: Int, chosen: List<Card>) {
            if (chosen.size == 5) { out += chosen; return }
            for (i in start until cards.size) pick(i + 1, chosen + cards[i])
        }
        pick(0, emptyList())
        return out
    }

    private fun compareListsLex(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            if (a[i] != b[i]) return a[i].compareTo(b[i])
        }
        return a.size.compareTo(b.size)
    }

    private fun <T> combinations(items: List<T>, k: Int): List<List<T>> {
        val res = mutableListOf<List<T>>()
        fun dfs(start: Int, acc: MutableList<T>) {
            if (acc.size == k) {
                res += acc.toList()
                return
            }
            for (i in start until items.size) {
                acc += items[i]
                dfs(i + 1, acc)
                acc.removeAt(acc.size - 1)
            }
        }
        dfs(0, mutableListOf())
        return res
    }

    // --- Play-Chips Betting, Side Pots & Deal Progression ---

    private fun parseBoardSchedule(ruleset: Ruleset): List<Int> =
        ruleset.stringRule("communitySchedule", "3,1,1")
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it > 0 }

    /** Whether a hand under [ruleset] deals shared board cards (Hold'em, Omaha), the only kind Run It Twice can rerun. */
    fun usesCommunityBoard(ruleset: Ruleset): Boolean =
        parseBoardSchedule(ruleset).isNotEmpty() && !isStudRuleset(ruleset)

    fun isStudRuleset(ruleset: Ruleset): Boolean =
        ruleset.intRule("upCardsPerSeat", 0) > 0 && parseBoardSchedule(ruleset).isEmpty()

    fun isDrawPokerRuleset(ruleset: Ruleset): Boolean =
        !isStudRuleset(ruleset) &&
            parseBoardSchedule(ruleset).isEmpty() &&
            (ruleset.intRule("maxDiscards", 0) > 0 || ruleset.presetId in setOf("five-card-draw", "badugi", "deuce-to-seven-triple-draw"))

    fun maxDrawDiscards(ruleset: Ruleset): Int = when {
        ruleset.intRule("maxDiscards", 0) > 0 -> ruleset.intRule("maxDiscards", 3)
        ruleset.presetId == "badugi" -> 4
        else -> 3
    }

    fun createPokerDeal(
        ruleset: Ruleset,
        seatStacks: Map<Int, Long>,
        shuffledCards: List<Card>,
        dealerSeatIndex: Int = 0
    ): PokerDealState {
        val orderedSeats = seatStacks.keys.sorted()
        require(orderedSeats.size >= 2) { "Poker requires at least 2 Seats" }
        val targetHoleCount = ruleset.intRule("holeCardsPerSeat", 2)
        val targetUpCount = ruleset.intRule("upCardsPerSeat", 0)
        val isStud = isStudRuleset(ruleset)
        val initialHoleCount = if (isStud) minOf(targetHoleCount, 2) else targetHoleCount
        val initialUpCount = if (isStud && targetUpCount > 0) 1 else 0

        val customStartingBet = ruleset.houseRules["startingBet"]?.toLongOrNull()?.takeIf { it > 0L }
        val baseAnte = ruleset.intRule("ante", 0).toLong()
        val hasExplicitBlinds = ruleset.houseRules.containsKey("smallBlind") || ruleset.houseRules.containsKey("bigBlind")
        val ante = when {
            customStartingBet != null && baseAnte > 0L -> maxOf(1L, customStartingBet / 2L)
            else -> baseAnte
        }
        val smallBlind = when {
            isStud && !hasExplicitBlinds -> 0L
            customStartingBet != null -> maxOf(1L, customStartingBet / 2L)
            else -> ruleset.intRule("smallBlind", 5).toLong()
        }
        val bigBlind = when {
            isStud && !hasExplicitBlinds -> 0L
            customStartingBet != null -> customStartingBet
            else -> ruleset.intRule("bigBlind", 10).toLong()
        }
        val straddle = !isStud && ruleset.boolRule("straddleEnabled", false)

        var cursor = 0
        val seatStates = linkedMapOf<Int, PokerSeatState>()
        for (s in orderedSeats) {
            val hole = shuffledCards.subList(cursor, cursor + initialHoleCount).toList()
            cursor += initialHoleCount
            val up = if (initialUpCount > 0) {
                shuffledCards.subList(cursor, cursor + initialUpCount).toList().also { cursor += initialUpCount }
            } else {
                emptyList()
            }
            val initialStack = seatStacks.getValue(s)
            val paidAnte = minOf(ante, initialStack)
            seatStates[s] = PokerSeatState(
                seatIndex = s,
                holeCards = hole,
                upCards = up,
                stack = initialStack - paidAnte,
                totalCommitted = paidAnte,
                allIn = (initialStack - paidAnte == 0L)
            )
        }

        // Heads-up the dealer posts the small blind and speaks first before the flop.
        val sbOffset = if (orderedSeats.size == 2 && !isStud) 0 else 1
        val sbSeat = orderedSeats[(orderedSeats.indexOf(dealerSeatIndex).coerceAtLeast(0) + sbOffset) % orderedSeats.size]
        val bbSeat = orderedSeats[(orderedSeats.indexOf(sbSeat) + 1) % orderedSeats.size]
        var curBet = 0L

        fun postBlind(seatIdx: Int, amount: Long) {
            val st = seatStates.getValue(seatIdx)
            val paid = minOf(amount, st.stack)
            seatStates[seatIdx] = st.copy(
                stack = st.stack - paid,
                committedThisStreet = st.committedThisStreet + paid,
                totalCommitted = st.totalCommitted + paid,
                allIn = (st.stack - paid == 0L)
            )
            curBet = maxOf(curBet, st.committedThisStreet + paid)
        }

        var firstToAct: Int
        val minRaise: Long
        if (isStud && !hasExplicitBlinds) {
            // Stud bring-in: lowest door card posts bring-in (or highest for Razz)
            val isLowball = ruleset.stringRule("rankingSystem", "").contains("LOWBALL")
            // The Ace is low in Razz; between equal ranks clubs are lowest, then diamonds, hearts and spades.
            val bringInSeat = orderedSeats.minByOrNull { s ->
                val card = seatStates.getValue(s).upCards.firstOrNull()
                val rank = card?.rank?.let { if (isLowball && it == 14) 1 else it } ?: 0
                val door = rank * 4 + listOf("CLUBS", "DIAMONDS", "HEARTS", "SPADES").indexOf(card?.suit).coerceAtLeast(0)
                if (isLowball) -door else door
            } ?: sbSeat
            val bringInAmount = if (customStartingBet != null) {
                maxOf(1L, customStartingBet / 2L)
            } else {
                maxOf(ante, 2L)
            }
            postBlind(bringInSeat, bringInAmount)
            firstToAct = orderedSeats[(orderedSeats.indexOf(bringInSeat) + 1) % orderedSeats.size]
            // The first raise completes the bring-in to a full bet.
            minRaise = maxOf(effectiveStartingBet(ruleset) - bringInAmount, 1L)
        } else if (ruleset.boolRule("buttonAnte", false)) {
            // Short-deck: no blinds. On top of everybody's ante the button puts in a second one that counts as a bet.
            val button = orderedSeats.indexOf(dealerSeatIndex).coerceAtLeast(0)
            postBlind(orderedSeats[button], ante)
            firstToAct = orderedSeats[(button + 1) % orderedSeats.size]
            if (straddle && orderedSeats.size >= 3) {
                postBlind(firstToAct, ante * 2)
                firstToAct = orderedSeats[(button + 2) % orderedSeats.size]
            }
            minRaise = effectiveStartingBet(ruleset)
        } else {
            if (smallBlind > 0) postBlind(sbSeat, smallBlind)
            if (bigBlind > 0) postBlind(bbSeat, bigBlind)
            firstToAct = orderedSeats[(orderedSeats.indexOf(bbSeat) + 1) % orderedSeats.size]
            if (straddle && orderedSeats.size >= 3) {
                postBlind(firstToAct, bigBlind * 2)
                firstToAct = orderedSeats[(orderedSeats.indexOf(firstToAct) + 1) % orderedSeats.size]
            }
            minRaise = maxOf(bigBlind, 1L)
        }

        // A seat whose forced bet took its whole stack cannot act: open with the next seat that still can.
        run {
            val start = orderedSeats.indexOf(firstToAct).coerceAtLeast(0)
            orderedSeats.indices.map { orderedSeats[(start + it) % orderedSeats.size] }
                .firstOrNull { !seatStates.getValue(it).allIn }
                ?.let { firstToAct = it }
        }

        val defaultDraws = if (ruleset.presetId == "badugi" || ruleset.presetId.contains("triple-draw")) 3 else 1
        val initialDraws = if (isDrawPokerRuleset(ruleset)) {
            ruleset.intRule("drawRounds", defaultDraws).coerceAtLeast(1)
        } else 0

        return PokerDealState(
            ruleset = ruleset,
            seats = seatStates,
            communityCards = emptyList(),
            remainingDeck = shuffledCards.drop(cursor),
            streetIndex = 0,
            currentBet = curBet,
            minRaise = minRaise,
            activeSeatIndex = firstToAct,
            drawsRemaining = initialDraws,
            dealerSeatIndex = dealerSeatIndex
        )
    }

    fun effectiveStartingBet(ruleset: Ruleset): Long {
        ruleset.houseRules["startingBet"]?.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        val isStud = isStudRuleset(ruleset)
        val hasExplicitBlinds = ruleset.houseRules.containsKey("smallBlind") || ruleset.houseRules.containsKey("bigBlind")
        return if (isStud && !hasExplicitBlinds) {
            val ante = ruleset.intRule("ante", 0).toLong()
            maxOf(maxOf(ante, 2L) * 2L, 4L)
        } else {
            ruleset.intRule("bigBlind", 10).toLong().coerceAtLeast(1L)
        }
    }

    /**
     * What a bet has to be worth on [streetIndex]: the big blind (or the stud bet), doubled on the later streets
     * of Fixed-Limit games.
     */
    fun streetBet(ruleset: Ruleset, streetIndex: Int): Long {
        val small = effectiveStartingBet(ruleset)
        if (ruleset.stringRule("bettingLimit", BettingLimit.NO_LIMIT.name) != BettingLimit.FIXED_LIMIT.name) return small
        val singleDraw = isDrawPokerRuleset(ruleset) &&
            ruleset.intRule("drawRounds", if (ruleset.presetId == "badugi" || ruleset.presetId.contains("triple-draw")) 3 else 1) == 1
        return if (streetIndex >= (if (singleDraw) 1 else 2)) small * 2L else small
    }

    fun maxRaisesPerStreet(ruleset: Ruleset): Int {
        val limit = runCatching {
            BettingLimit.valueOf(ruleset.stringRule("bettingLimit", BettingLimit.NO_LIMIT.name))
        }.getOrDefault(BettingLimit.NO_LIMIT)
        return when (limit) {
            BettingLimit.FIXED_LIMIT -> 3
            BettingLimit.POT_LIMIT -> 6
            BettingLimit.NO_LIMIT -> 12
        }
    }

    private fun firstSeatClockwiseFromDealer(
        seats: Map<Int, PokerSeatState>,
        dealerSeatIndex: Int,
        predicate: (PokerSeatState) -> Boolean
    ): Int? {
        val ordered = seats.keys.sorted()
        if (ordered.isEmpty()) return null
        val dealerPos = ordered.indexOf(dealerSeatIndex).let { if (it >= 0) it else 0 }
        for (offset in 1..ordered.size) {
            val seatIdx = ordered[(dealerPos + offset) % ordered.size]
            if (predicate(seats.getValue(seatIdx))) return seatIdx
        }
        return null
    }

    /**
     * Evaluates visible Stud up-cards (1..4 cards) for 4th–7th street betting order:
     * Quads > Trips > Two Pair > One Pair > High Card (inverted with Ace-low for Razz/Lowball).
     */
    private fun studBoardOrderKey(upCards: List<Card>, isLowball: Boolean): List<Int> {
        if (upCards.isEmpty()) return listOf(0)
        val ranks = upCards.map { if (isLowball && it.rank == 14) 1 else it.rank }.sortedDescending()
        val counts = ranks.groupingBy { it }.eachCount()
        val grouped = counts.entries.sortedWith(
            compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key }
        )
        val cat = when {
            grouped[0].value == 4 -> 4
            grouped[0].value == 3 -> 3
            grouped[0].value == 2 && (grouped.getOrNull(1)?.value ?: 0) == 2 -> 2
            grouped[0].value == 2 -> 1
            else -> 0
        }
        val key = listOf(cat) + grouped.map { it.key }
        return if (isLowball) key.map { -it } else key
    }

    private fun compareLex(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            if (a[i] != b[i]) return a[i].compareTo(b[i])
        }
        return a.size.compareTo(b.size)
    }

    /**
     * A full raise resets [PokerDealState.actedSeatsThisStreet]; a short all-in does not. A seat that
     * already acted and now faces only such a short all-in may call or fold, but not re-raise.
     */
    fun isBettingClosedFor(state: PokerDealState, seatIndex: Int, toCall: Long): Boolean =
        toCall > 0L && seatIndex in state.actedSeatsThisStreet

    fun applyAction(state: PokerDealState, seatIndex: Int, action: PokerAction): PokerDealState {
        require(!state.dealComplete) { "Deal is already complete" }
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        val seat = state.seats.getValue(seatIndex)
        require(!seat.folded && !seat.allIn) { "Seat $seatIndex cannot act" }

        val updatedSeats = state.seats.toMutableMap()
        var currentBet = state.currentBet
        var minRaise = state.minRaise
        var acted = state.actedSeatsThisStreet + seatIndex
        var raisesThisStreet = state.raisesThisStreet

        when (action) {
            PokerAction.Fold -> {
                updatedSeats[seatIndex] = seat.copy(folded = true)
            }
            PokerAction.Check -> {
                require(seat.committedThisStreet == currentBet) { "Cannot check facing a bet" }
            }
            PokerAction.Call -> {
                val toCall = minOf(currentBet - seat.committedThisStreet, seat.stack)
                updatedSeats[seatIndex] = seat.copy(
                    stack = seat.stack - toCall,
                    committedThisStreet = seat.committedThisStreet + toCall,
                    totalCommitted = seat.totalCommitted + toCall,
                    allIn = (seat.stack - toCall == 0L)
                )
            }
            is PokerAction.BetOrRaise -> {
                val limit = BettingLimit.valueOf(state.ruleset.stringRule("bettingLimit", BettingLimit.NO_LIMIT.name))
                val toCall = (currentBet - seat.committedThisStreet).coerceAtLeast(0L)
                val cap = maxRaisesPerStreet(state.ruleset)
                if (raisesThisStreet >= cap || isBettingClosedFor(state, seatIndex, toCall)) {
                    // Street raise cap reached (standard 4-bet limit in Fixed-Limit / Stud), or a short
                    // all-in left the betting closed for this seat -> resolve as Call
                    val paidCall = minOf(toCall, seat.stack)
                    updatedSeats[seatIndex] = seat.copy(
                        stack = seat.stack - paidCall,
                        committedThisStreet = seat.committedThisStreet + paidCall,
                        totalCommitted = seat.totalCommitted + paidCall,
                        allIn = (seat.stack - paidCall == 0L)
                    )
                } else {
                    val maxAllowed = when (limit) {
                        BettingLimit.NO_LIMIT -> seat.stack
                        BettingLimit.POT_LIMIT -> minOf(seat.stack, toCall + state.totalPot + toCall)
                        BettingLimit.FIXED_LIMIT -> minOf(seat.stack, toCall + minRaise)
                    }
                    val paid = action.amount.coerceIn(minOf(toCall + minRaise, seat.stack), maxAllowed)
                    val newCommit = seat.committedThisStreet + paid
                    if (newCommit > currentBet) {
                        val raiseDelta = newCommit - currentBet
                        if (raiseDelta >= minRaise || currentBet == 0L) {
                            minRaise = if (limit == BettingLimit.FIXED_LIMIT) streetBet(state.ruleset, state.streetIndex) else maxOf(minRaise, raiseDelta)
                            acted = setOf(seatIndex)
                            raisesThisStreet += 1
                        }
                        currentBet = newCommit
                    }
                    updatedSeats[seatIndex] = seat.copy(
                        stack = seat.stack - paid,
                        committedThisStreet = newCommit,
                        totalCommitted = seat.totalCommitted + paid,
                        allIn = (seat.stack - paid == 0L)
                    )
                }
            }
            PokerAction.AllIn -> {
                val limit = BettingLimit.valueOf(state.ruleset.stringRule("bettingLimit", BettingLimit.NO_LIMIT.name))
                val toCall = (currentBet - seat.committedThisStreet).coerceAtLeast(0L)
                val cap = maxRaisesPerStreet(state.ruleset)
                val maxAllowed = when {
                    raisesThisStreet >= cap || isBettingClosedFor(state, seatIndex, toCall) -> minOf(seat.stack, toCall)
                    limit == BettingLimit.FIXED_LIMIT -> minOf(seat.stack, toCall + minRaise)
                    limit == BettingLimit.POT_LIMIT -> minOf(seat.stack, toCall + state.totalPot + toCall)
                    else -> seat.stack
                }
                val paid = minOf(seat.stack, maxAllowed)
                val newCommit = seat.committedThisStreet + paid
                if (newCommit > currentBet) {
                    val raiseDelta = newCommit - currentBet
                    // Short all-in below minRaise does NOT re-open betting for already-acted players
                    if (raiseDelta >= minRaise || currentBet == 0L) {
                        minRaise = if (limit == BettingLimit.FIXED_LIMIT) streetBet(state.ruleset, state.streetIndex) else maxOf(minRaise, raiseDelta)
                        acted = setOf(seatIndex)
                        raisesThisStreet += 1
                    }
                    currentBet = newCommit
                }
                updatedSeats[seatIndex] = seat.copy(
                    stack = seat.stack - paid,
                    committedThisStreet = newCommit,
                    totalCommitted = seat.totalCommitted + paid,
                    allIn = (seat.stack - paid == 0L)
                )
            }
        }

        val unfolded = updatedSeats.values.filter { !it.folded }
        if (unfolded.size == 1) {
            return state.copy(
                seats = updatedSeats,
                currentBet = currentBet,
                minRaise = minRaise,
                raisesThisStreet = raisesThisStreet,
                dealComplete = true
            )
        }

        val canStillAct = unfolded.filter { !it.allIn }
        val streetSettled = canStillAct.all { it.seatIndex in acted && it.committedThisStreet == currentBet }
        if (streetSettled) {
            return advanceStreet(
                state.copy(
                    seats = updatedSeats,
                    currentBet = currentBet,
                    minRaise = minRaise,
                    raisesThisStreet = raisesThisStreet
                )
            )
        }

        val ordered = updatedSeats.keys.sorted()
        val next = ordered.indices
            .map { ordered[(ordered.indexOf(seatIndex) + 1 + it) % ordered.size] }
            .first { val s = updatedSeats.getValue(it); !s.folded && !s.allIn }

        return state.copy(
            seats = updatedSeats,
            currentBet = currentBet,
            minRaise = minRaise,
            activeSeatIndex = next,
            actedSeatsThisStreet = acted,
            raisesThisStreet = raisesThisStreet
        )
    }

    /**
     * Applies a Draw Poker discard & replacement turn (0..maxDrawDiscards cards) for [seatIndex].
     * Recycles and shuffles the discarded muck deterministically if the deck runs low so no hand
     * ever finishes short. Once all unfolded seats have drawn or stood pat, opens the next street.
     */
    fun applyDrawDiscard(state: PokerDealState, seatIndex: Int, discardIds: Set<Int>): PokerDealState {
        require(!state.dealComplete) { "Deal is already complete" }
        require(state.inDrawPhase) { "Not currently in a Draw/Discard phase" }
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn to draw" }
        val seat = state.seats.getValue(seatIndex)
        require(!seat.folded) { "Folded seat cannot draw" }

        val maxDiscards = maxDrawDiscards(state.ruleset)
        val actualDiscards = seat.holeCards.filter { it.id in discardIds }.take(maxDiscards)
        val kept = seat.holeCards.filter { c -> actualDiscards.none { it.id == c.id } }

        var deck = state.remainingDeck
        var muck = state.discardedMuck
        if (deck.size < actualDiscards.size && muck.isNotEmpty()) {
            val seed = muck.fold(17L) { acc, c -> acc * 31L + c.id } + state.streetIndex * 997L + seatIndex
            deck = deck + muck.shuffled(Random(seed))
            muck = emptyList()
        }
        val drawCount = minOf(actualDiscards.size, deck.size)
        val replacements = deck.take(drawCount)
        val nextDeck = deck.drop(drawCount)
        val nextMuck = muck + actualDiscards

        val updatedSeats = state.seats.toMutableMap()
        updatedSeats[seatIndex] = seat.copy(holeCards = kept + replacements)
        val completed = state.drawSeatsCompleted + seatIndex

        val unfolded = updatedSeats.values.filter { !it.folded }.map { it.seatIndex }.sorted()
        val remainingDrawers = unfolded.filter { it !in completed }
        if (remainingDrawers.isNotEmpty()) {
            val nextDrawer = unfolded.indices
                .map { unfolded[(unfolded.indexOf(seatIndex) + 1 + it) % unfolded.size] }
                .first { it !in completed }
            return state.copy(
                seats = updatedSeats,
                remainingDeck = nextDeck,
                discardedMuck = nextMuck,
                drawSeatsCompleted = completed,
                activeSeatIndex = nextDrawer
            )
        }

        // All unfolded seats finished drawing -> start next betting street clockwise from dealer
        val resetSeats = updatedSeats.mapValues { (_, s) -> s.copy(committedThisStreet = 0L) }
        val canBet = resetSeats.values.filter { !it.folded && !it.allIn }
        val firstAfterDealer = firstSeatClockwiseFromDealer(resetSeats, state.dealerSeatIndex) { !it.folded && !it.allIn }
        val nextDrawsRemaining = (state.drawsRemaining - 1).coerceAtLeast(0)
        val postDrawState = state.copy(
            seats = resetSeats,
            remainingDeck = nextDeck,
            discardedMuck = nextMuck,
            inDrawPhase = false,
            drawSeatsCompleted = emptySet(),
            drawsRemaining = nextDrawsRemaining,
            streetIndex = state.streetIndex + 1,
            currentBet = 0L,
            minRaise = streetBet(state.ruleset, state.streetIndex + 1),
            actedSeatsThisStreet = emptySet(),
            raisesThisStreet = 0,
            activeSeatIndex = firstAfterDealer ?: state.activeSeatIndex
        )
        return if (canBet.size <= 1) advanceStreet(postDrawState) else postDrawState
    }

    private fun advanceStreet(state: PokerDealState): PokerDealState {
        // Draw Poker progression (5-Card Draw, Badugi, Triple Draw)
        if (state.drawsRemaining > 0 && !isStudRuleset(state.ruleset) && parseBoardSchedule(state.ruleset).isEmpty()) {
            val resetSeats = state.seats.mapValues { (_, s) -> s.copy(committedThisStreet = 0L) }
            val unfolded = resetSeats.values.filter { !it.folded }
            if (unfolded.size <= 1) return state.copy(seats = resetSeats, dealComplete = true, raisesThisStreet = 0)
            val firstDrawer = firstSeatClockwiseFromDealer(resetSeats, state.dealerSeatIndex) { !it.folded }
                ?: unfolded.minBy { it.seatIndex }.seatIndex
            return state.copy(
                seats = resetSeats,
                inDrawPhase = true,
                drawSeatsCompleted = emptySet(),
                currentBet = 0L,
                actedSeatsThisStreet = emptySet(),
                raisesThisStreet = 0,
                activeSeatIndex = firstDrawer
            )
        }

        // Stud poker progression (5-Card Stud, 7-Card Stud, 7-Card Stud Hi-Lo, Razz — Issue #41)
        if (isStudRuleset(state.ruleset)) {
            val targetUp = state.ruleset.intRule("upCardsPerSeat", 4)
            val lowStud = state.ruleset.stringRule("rankingSystem", "").contains("LOWBALL")
            val targetHole = state.ruleset.intRule("holeCardsPerSeat", 1)
            val activeUnfolded = state.seats.values.filter { !it.folded }
            val needMoreUp = activeUnfolded.any { it.upCards.size < targetUp }
            val needFinalHole = !needMoreUp && state.communityCards.isEmpty() && activeUnfolded.any { it.holeCards.size < targetHole }
            if (!needMoreUp && !needFinalHole) {
                return state.copy(dealComplete = true, raisesThisStreet = 0)
            }

            // Skip the burn whenever it would leave too few cards to finish every remaining street.
            val cardsStillNeeded = activeUnfolded.sumOf {
                (targetUp - it.upCards.size).coerceAtLeast(0) + (targetHole - it.holeCards.size).coerceAtLeast(0)
            }
            val burn = if (state.ruleset.boolRule("burnCards", true) && state.remainingDeck.size > cardsStillNeeded) 1 else 0
            var deck = state.remainingDeck.drop(burn)
            // A street that can't give every live seat its card is not dealt at all: the hand goes to
            // showdown with equal card counts instead of settling some seats a card short.
            val seatsNeedingCard = activeUnfolded.count {
                (needMoreUp && it.upCards.size < targetUp) || (needFinalHole && it.holeCards.size < targetHole)
            }
            if (deck.size < seatsNeedingCard && needFinalHole && deck.isNotEmpty()) {
                // Too few cards for a last one each: a single card goes face up in the middle for everybody.
                val reset = state.seats.mapValues { (_, s) -> s.copy(committedThisStreet = 0L) }
                val canBet = reset.values.filter { !it.folded && !it.allIn }
                val shared = state.copy(
                    seats = reset,
                    communityCards = listOf(deck.first()),
                    remainingDeck = deck.drop(1),
                    streetIndex = state.streetIndex + 1,
                    currentBet = 0L,
                    minRaise = streetBet(state.ruleset, state.streetIndex + 1),
                    actedSeatsThisStreet = emptySet(),
                    raisesThisStreet = 0,
                    activeSeatIndex = canBet.maxWithOrNull { a, b ->
                        compareLex(studBoardOrderKey(a.upCards, lowStud), studBoardOrderKey(b.upCards, lowStud))
                    }?.seatIndex ?: state.activeSeatIndex
                )
                return if (canBet.size <= 1) shared.copy(dealComplete = true) else shared
            }
            if (deck.size < seatsNeedingCard) {
                return state.copy(
                    seats = state.seats.mapValues { (_, s) -> s.copy(committedThisStreet = 0L) },
                    dealComplete = true,
                    raisesThisStreet = 0
                )
            }
            val updatedSeats = state.seats.toMutableMap()
            for (seatIdx in state.seats.keys.sorted()) {
                val seat = updatedSeats.getValue(seatIdx)
                val resetSeat = seat.copy(committedThisStreet = 0L)
                if (seat.folded || deck.isEmpty()) {
                    updatedSeats[seatIdx] = resetSeat
                    continue
                }
                val dealt = deck.first()
                deck = deck.drop(1)
                updatedSeats[seatIdx] = if (needMoreUp && seat.upCards.size < targetUp) {
                    resetSeat.copy(upCards = seat.upCards + dealt)
                } else if (needFinalHole && seat.holeCards.size < targetHole) {
                    resetSeat.copy(holeCards = seat.holeCards + dealt)
                } else {
                    resetSeat
                }
            }

            val canBetSeats = updatedSeats.values.filter { !it.folded && !it.allIn }
            val isLowball = state.ruleset.stringRule("rankingSystem", "").contains("LOWBALL")
            val firstActive = canBetSeats.maxWithOrNull { a, b ->
                compareLex(studBoardOrderKey(a.upCards, isLowball), studBoardOrderKey(b.upCards, isLowball))
            }?.seatIndex

            val nextState = state.copy(
                seats = updatedSeats,
                remainingDeck = deck,
                streetIndex = state.streetIndex + 1,
                currentBet = 0L,
                minRaise = streetBet(state.ruleset, state.streetIndex + 1),
                actedSeatsThisStreet = emptySet(),
                raisesThisStreet = 0,
                activeSeatIndex = firstActive ?: state.activeSeatIndex,
                dealComplete = false
            )
            // If fewer than 2 players can bet (all-in runout), deal remaining stud streets straight to showdown
            return if (canBetSeats.size <= 1) advanceStreet(nextState) else nextState
        }

        val boardSchedule = parseBoardSchedule(state.ruleset)
        if (state.streetIndex >= boardSchedule.size) {
            return state.copy(dealComplete = true, raisesThisStreet = 0)
        }

        val burn = if (state.ruleset.boolRule("burnCards", true)) 1 else 0
        var deck = state.remainingDeck
        val remainingBoardNeeded = boardSchedule.sum() - state.communityCards.size
        val runItTwice = state.ruleset.boolRule("runItTwice", false) &&
            state.seats.values.filter { !it.folded }.count { !it.allIn } <= 1 &&
            remainingBoardNeeded > 0 &&
            deck.size >= 2 * (burn + remainingBoardNeeded)

        if (runItTwice) {
            val run1 = state.communityCards + deck.drop(burn).take(remainingBoardNeeded)
            deck = deck.drop(burn + remainingBoardNeeded)
            val run2 = state.communityCards + deck.drop(burn).take(remainingBoardNeeded)
            return state.copy(
                communityCards = run1,
                secondRunoutCommunityCards = run2,
                remainingDeck = deck.drop(burn + remainingBoardNeeded),
                streetIndex = boardSchedule.size,
                raisesThisStreet = 0,
                dealComplete = true
            )
        }

        val drawCount = boardSchedule[state.streetIndex]
        val newBoardCards = deck.drop(burn).take(drawCount)
        val resetSeats = state.seats.mapValues { (_, s) -> s.copy(committedThisStreet = 0L) }
        val firstActive = firstSeatClockwiseFromDealer(resetSeats, state.dealerSeatIndex) { !it.folded && !it.allIn }

        val nextState = state.copy(
            seats = resetSeats,
            communityCards = state.communityCards + newBoardCards,
            remainingDeck = deck.drop(burn + drawCount),
            streetIndex = state.streetIndex + 1,
            currentBet = 0L,
            minRaise = streetBet(state.ruleset, state.streetIndex + 1),
            actedSeatsThisStreet = emptySet(),
            raisesThisStreet = 0,
            activeSeatIndex = firstActive ?: state.activeSeatIndex,
            dealComplete = (firstActive == null && state.streetIndex + 1 >= boardSchedule.size)
        )
        return if (resetSeats.values.count { !it.folded && !it.allIn } <= 1 && !nextState.dealComplete) {
            advanceStreet(nextState)
        } else {
            nextState
        }
    }

    /**
     * Computes exact main pot and side pots for multi-way all-in scenarios, conserving 100% of dead
     * chips even when a folded player had the highest commitment.
     */
    fun computeSidePots(seats: Map<Int, PokerSeatState>): List<SidePot> {
        val positiveLevels = seats.values.map { it.totalCommitted }.filter { it > 0 }.distinct().sorted()
        val pots = mutableListOf<SidePot>()
        var prevLevel = 0L
        var orphanDeadChips = 0L
        for (level in positiveLevels) {
            val contributors = seats.values.filter { it.totalCommitted >= level }
            val potAmount = (level - prevLevel) * contributors.size
            val eligible = contributors.filter { !it.folded }.map { it.seatIndex }.toSet()
            if (potAmount > 0) {
                if (eligible.isEmpty()) {
                    // Folded player committed more than any remaining live player: dead money stays in pot
                    orphanDeadChips += potAmount
                } else if (pots.isNotEmpty() && pots.last().eligibleSeats == eligible) {
                    val last = pots.removeAt(pots.size - 1)
                    pots += SidePot(last.amount + potAmount, eligible)
                } else {
                    pots += SidePot(potAmount, eligible)
                }
            }
            prevLevel = level
        }
        if (orphanDeadChips > 0L) {
            if (pots.isNotEmpty()) {
                val last = pots.removeAt(pots.size - 1)
                pots += SidePot(last.amount + orphanDeadChips, last.eligibleSeats)
            } else {
                val unfolded = seats.values.filter { !it.folded }.map { it.seatIndex }.toSet()
                if (unfolded.isNotEmpty()) pots += SidePot(orphanDeadChips, unfolded)
            }
        }
        return pots
    }

    /**
     * Settles all pots (including Hi-Lo Split & Run-It-Twice double runout) without ever inspecting folded hands.
     */
    fun settlePots(state: PokerDealState): Map<Int, Long> {
        val payouts = state.seats.keys.associateWith { 0L }.toMutableMap()
        val unfolded = state.activeUnfoldedSeats
        if (unfolded.size == 1) {
            payouts[unfolded.first()] = state.totalPot
            return payouts
        }

        val pots = computeSidePots(state.seats)
        val boards = if (state.secondRunoutCommunityCards.isNotEmpty()) {
            listOf(state.communityCards, state.secondRunoutCommunityCards)
        } else {
            listOf(state.communityCards)
        }
        val isHiLo = isHiLoRuleset(state.ruleset)
        val exactHole = effectiveExactHoleCards(state.ruleset)

        for (pot in pots) {
            val perBoardPot = pot.amount / boards.size
            var remainder = pot.amount % boards.size
            for (board in boards) {
                val boardSlice = perBoardPot + if (remainder > 0) { remainder--; 1L } else 0L
                val highEvals = pot.eligibleSeats.associateWith { seatIdx ->
                    val s = state.seats.getValue(seatIdx)
                    evaluateHand(s.holeCards + s.upCards, board, state.ruleset)
                }
                val lowEvals = if (isHiLo) {
                    pot.eligibleSeats.mapNotNull { seatIdx ->
                        val s = state.seats.getValue(seatIdx)
                        evaluateHiLoLowQualifier(s.holeCards + s.upCards, board, exactHole)?.let { seatIdx to it }
                    }.toMap()
                } else emptyMap()

                val highShare = if (lowEvals.isNotEmpty()) (boardSlice + 1) / 2 else boardSlice
                val lowShare = boardSlice - highShare

                distributeShare(payouts, highEvals, highShare)
                if (lowShare > 0 && lowEvals.isNotEmpty()) {
                    distributeShare(payouts, lowEvals, lowShare)
                }
            }
        }
        return payouts
    }

    private fun distributeShare(payouts: MutableMap<Int, Long>, evals: Map<Int, EvaluatedHand>, amount: Long) {
        val best = evals.values.maxOrNull() ?: return
        val winners = evals.filterValues { it.compareTo(best) == 0 }.keys.sorted()
        val each = amount / winners.size
        var rem = amount % winners.size
        for (w in winners) {
            payouts[w] = payouts.getValue(w) + each + if (rem > 0) { rem--; 1L } else 0L
        }
    }

    // --- Blackjack (21) Helpers ---

    fun blackjackTotal(cards: List<Card>): Pair<Int, Boolean> {
        var total = 0
        var aces = 0
        for (c in cards) {
            when {
                c.rank == 14 -> { total += 11; aces++ }
                c.rank >= 10 -> total += 10
                else -> total += c.rank
            }
        }
        while (total > 21 && aces > 0) {
            total -= 10
            aces--
        }
        return total to (aces > 0)
    }

    fun settleBlackjackPayout(playerHand: BlackjackHandState, dealerCards: List<Card>, ruleset: Ruleset): Long {
        if (playerHand.surrendered) return -(playerHand.wager / 2)
        val (pTotal, _) = blackjackTotal(playerHand.cards)
        val (dTotal, _) = blackjackTotal(dealerCards)
        val pNatural = playerHand.cards.size == 2 && pTotal == 21
        val dNatural = dealerCards.size == 2 && dTotal == 21
        return when {
            pTotal > 21 -> -playerHand.wager
            pNatural && !dNatural -> {
                if (ruleset.stringRule("blackjackPayout", "3:2") == "6:5") (playerHand.wager * 6) / 5
                else (playerHand.wager * 3) / 2
            }
            dNatural && !pNatural -> -playerHand.wager
            dTotal > 21 || pTotal > dTotal -> playerHand.wager
            pTotal == dTotal -> 0L
            else -> -playerHand.wager
        }
    }

    // --- Argentine Truco (Latin 40) Helpers ---

    fun trucoCardHierarchy(card: Card): Int = when {
        card.suit == "SWORDS" && card.rank == 1 -> 14 // Ancho de Espadas
        card.suit == "BATONS" && card.rank == 1 -> 13 // Ancho de Bastos
        card.suit == "SWORDS" && card.rank == 7 -> 12 // Siete de Espadas
        card.suit == "COINS" && card.rank == 7 -> 11  // Siete de Oros
        card.rank == 3 -> 10
        card.rank == 2 -> 9
        card.rank == 1 -> 8 // False Aces (Coins / Cups)
        card.rank == 10 -> 7 // King
        card.rank == 9 -> 6  // Knight
        card.rank == 8 -> 5  // Knave
        card.rank == 7 -> 4
        else -> card.rank - 3
    }

    fun trucoEnvidoScore(hand: List<Card>): Int {
        fun envidoVal(c: Card) = if (c.rank >= 8) 0 else c.rank
        val bySuit = hand.groupBy { it.suit }
        val maxSameSuit = bySuit.values.filter { it.size >= 2 }.maxOfOrNull { suited ->
            val topTwo = suited.map { envidoVal(it) }.sortedDescending().take(2)
            20 + topTwo.sum()
        }
        return maxSameSuit ?: hand.maxOf { envidoVal(it) }
    }

    // --- Oicho-Kabu (Japanese 40-Card Kabufuda) ---

    data class OichoKabuEval(val moduloTotal: Int, val specialName: String?, val strength: Int)

    fun evaluateOichoKabu(cards: List<Card>): OichoKabuEval {
        val ranks = cards.map { it.rank }.sorted()
        if (cards.size == 3 && ranks.toSet().size == 1) {
            return OichoKabuEval(ranks.sum() % 10, "Arashi (Triple ${ranks.first()})", 100 + ranks.first())
        }
        if (cards.size == 2 && ranks == listOf(4, 9)) {
            return OichoKabuEval(3, "Shikuppin / 4-9 Special", 50)
        }
        val mod = ranks.sum() % 10
        val label = if (mod == 9) "Kabu (9)" else null
        return OichoKabuEval(mod, label, mod)
    }

    // --- Chinese Poker (13-Card / Pusoy) 3-Row Partition Validator ---

    fun isValidChinesePokerSplit(front3: List<Card>, middle5: List<Card>, back5: List<Card>, ruleset: Ruleset): Boolean {
        if (front3.size != 3 || middle5.size != 5 || back5.size != 5) return false
        val backEval = evaluateHand(back5, emptyList(), ruleset)
        val midEval = evaluateHand(middle5, emptyList(), ruleset)
        if (backEval < midEval) return false
        val frontRanks = front3.map { it.rank }.sortedDescending()
        val frontCounts = frontRanks.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
        val frontOrdered = front3.sortedByDescending { it.rank }
        val frontEval = when {
            frontCounts[0].value == 3 -> EvaluatedHand(HandCategory.THREE_OF_A_KIND, listOf(3, frontCounts[0].key), selectedCards = frontOrdered)
            frontCounts[0].value == 2 -> EvaluatedHand(HandCategory.ONE_PAIR, listOf(1, frontCounts[0].key, frontCounts[1].key), selectedCards = frontOrdered)
            else -> EvaluatedHand(HandCategory.HIGH_CARD, listOf(0) + frontRanks, selectedCards = frontOrdered)
        }
        return midEval >= frontEval
    }

    /**
     * Razz (Ace-to-Five California Lowball): Aces are 1, straights and flushes do NOT hurt.
     * Returns the lowest 5-card rank vector (smaller lexicographical list wins; e.g. [5,4,3,2,1] is the Wheel).
     */
    fun evaluateAceToFiveLow(cards: List<Card>): List<Int> {
        require(cards.size >= 5) { "Razz lowball requires at least 5 cards" }
        val normalized = cards.map { if (it.rank == 14) 1 else it.rank }
        val distinctSorted = normalized.distinct().sorted()
        if (distinctSorted.size >= 5) {
            // Lowest 5 distinct ranks, returned high-to-low for standard lowball comparison (e.g. 7-5-4-2-A -> [7,5,4,2,1])
            return distinctSorted.take(5).reversed()
        }
        // Paired fallback: penalized by prefixing 99 so any unpaired low beats any paired hand
        return listOf(99) + normalized.sorted().take(5).reversed()
    }

    data class BaccaratHandResult(val total: Int, val isNatural: Boolean)

    /** Baccarat (Punto Banco / Chemin de Fer): 10/J/Q/K = 0, Ace = 1, modulo 10; 2-card 8 or 9 is a Natural. */
    fun evaluateBaccaratHand(cards: List<Card>): BaccaratHandResult {
        val raw = cards.sumOf { card ->
            val v: Int = when {
                card.rank == 14 -> 1
                card.rank >= 10 -> 0
                else -> card.rank
            }
            v
        }
        val total = raw % 10
        return BaccaratHandResult(total = total, isNatural = cards.size == 2 && total >= 8)
    }

    /**
     * Deuce-to-Seven (Kansas City) Lowball: Aces are ALWAYS high (14), and straights/flushes hurt!
     * Lower returned vector wins; best possible hand is offsuit 7-5-4-3-2 -> [0, 7, 5, 4, 3, 2].
     */
    fun evaluateDeuceToSevenLow(fiveCards: List<Card>): List<Int> {
        require(fiveCards.size == 5) { "2-7 Lowball evaluates exactly 5 cards" }
        val ranksDesc = fiveCards.map { it.rank }.sortedDescending()
        val counts = ranksDesc.groupingBy { it }.eachCount()
        val grouped = counts.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
        val isFlush = fiveCards.map { it.suit }.toSet().size == 1
        // In 2-7, Aces are strictly 14 (high), so A-2-3-4-5 is NOT a straight; consecutive ranks 2-3-4-5-6 through T-J-Q-K-A ARE straights!
        val isStraight = grouped.size == 5 && (ranksDesc.first() - ranksDesc.last() == 4)
        val categoryWeight = when {
            grouped[0].value >= 5 -> 9 // five of a kind, only with more than one deck: the worst low
            isFlush && isStraight -> 8
            grouped[0].value == 4 -> 7
            grouped[0].value == 3 && grouped[1].value == 2 -> 6
            isFlush -> 5
            isStraight -> 4
            grouped[0].value == 3 -> 3
            grouped[0].value == 2 && grouped[1].value == 2 -> 2
            grouped[0].value == 2 -> 1
            else -> 0
        }
        return listOf(categoryWeight) + grouped.flatMap { (r, c) -> List(c) { r } }
    }

    /**
     * Red Dog (Acey-Deucey): returns payout multiplier (11 = triple tie, 5/4/2/1 = hit by spread, 0 = push, -1 = miss).
     */
    fun evaluateRedDogSpread(post1: Card, post2: Card, thirdCard: Card): Int {
        val lo = minOf(post1.rank, post2.rank)
        val hi = maxOf(post1.rank, post2.rank)
        val spread = hi - lo - 1
        if (lo == hi) return if (thirdCard.rank == lo) 11 else 0 // pair posts: 11:1 on triple, else push
        if (spread == 0) return 0 // consecutive posts always push
        if (thirdCard.rank !in (lo + 1) until hi) return -1
        return when (spread) {
            1 -> 5
            2 -> 4
            3 -> 2
            else -> 1
        }
    }
}

class PokerVyingAiPlayer(private val tier: Int, private val rng: Random = Random.Default) {
    fun chooseAction(state: PokerDealState, seatIndex: Int): PokerAction {
        val seat = state.seats.getValue(seatIndex)
        val toCall = (state.currentBet - seat.committedThisStreet).coerceAtLeast(0L)
        if (tier <= 2) {
            return if (toCall == 0L) PokerAction.Check else if (rng.nextFloat() < 0.7f) PokerAction.Call else PokerAction.Fold
        }

        val strength = estimateStrength(seat.holeCards + seat.upCards, state.communityCards, state.ruleset)
        val potOdds = if (toCall <= 0L) 0.0 else toCall.toDouble() / (state.totalPot + toCall).coerceAtLeast(1L)
        val spr = seat.stack.toDouble() / state.totalPot.coerceAtLeast(1L).toDouble()
        val bluffChance = if (tier >= 7) 0.14 else 0.03
        val streetCap = PokerVyingEngine.maxRaisesPerStreet(state.ruleset)
        val aiRaiseLimit = minOf(streetCap, if (strength >= 0.85) 2 else 1)
        val canRaise = state.raisesThisStreet < aiRaiseLimit && seat.stack > toCall

        if (tier >= 8) {
            // High-tier discipline: never call unprofitable large bets with weak hands; value-size by SPR
            val valueThreshold = if (spr <= 2.5) 0.68 else 0.74
            val callMargin = if (toCall > state.totalPot / 2) 0.05 else 0.0
            return when {
                canRaise && (strength >= valueThreshold || (toCall == 0L && rng.nextDouble() < bluffChance)) -> {
                    val multiplier = if (strength >= 0.85 && spr <= 3.0) 3 else 2
                    val raiseAmt = minOf(seat.stack, toCall + state.minRaise * multiplier)
                    if (raiseAmt <= toCall) if (toCall == 0L) PokerAction.Check else PokerAction.Call
                    else PokerAction.BetOrRaise(raiseAmt)
                }
                toCall == 0L -> PokerAction.Check
                strength >= potOdds + callMargin -> PokerAction.Call
                else -> PokerAction.Fold
            }
        }

        return when {
            canRaise && (strength >= 0.72 || (toCall == 0L && rng.nextDouble() < bluffChance)) -> {
                val raiseAmt = minOf(seat.stack, toCall + state.minRaise)
                if (raiseAmt <= toCall) if (toCall == 0L) PokerAction.Check else PokerAction.Call
                else PokerAction.BetOrRaise(raiseAmt)
            }
            toCall == 0L -> PokerAction.Check
            strength >= potOdds || state.raisesThisStreet >= aiRaiseLimit -> PokerAction.Call
            else -> PokerAction.Fold
        }
    }

    private fun lowRank(c: Card, ruleset: Ruleset): Int =
        if (c.rank == 14 && ruleset.stringRule("rankingSystem", "") == PokerRankingSystem.LOWBALL_A_TO_5.name) 1 else c.rank

    /** How good a lowball hand looks: judged by its fifth-lowest rank, or by the lows it has while cards are still to come. */
    private fun lowStrength(cards: List<Card>, ruleset: Ruleset): Double {
        val lows = cards.map { lowRank(it, ruleset) }.distinct().sorted().take(5)
        val made = lows.size == 5
        val worst = if (made) lows.last() else lows.count { it <= 8 } + 14 - cards.size.coerceAtMost(5)
        return if (made) (1.0 - (worst - 5) * 0.11).coerceIn(0.12, 0.95) else ((worst - 9) * 0.16).coerceIn(0.1, 0.8)
    }

    private fun estimateStrength(hole: List<Card>, board: List<Card>, ruleset: Ruleset): Double {
        if (ruleset.stringRule("rankingSystem", "").startsWith("LOWBALL")) return lowStrength(hole + board, ruleset)
        if (hole.size + board.size >= 5) {
            val eval = PokerVyingEngine.evaluateHand(hole, board, ruleset)
            var base = (eval.category.rankWeight.toDouble() + 1.0) / 10.0
            // Add realistic semi-bluff draw equity on flop/turn (before river)
            if (tier >= 8 && board.size in 3..4 && eval.category.rankWeight < HandCategory.STRAIGHT.rankWeight) {
                val combined = hole + board
                val hasFlushDraw = combined.groupingBy { it.suit }.eachCount().values.any { it == 4 }
                val uniqueRanks = combined.map { it.rank }.distinct().sorted()
                val hasOpenEndedStraight = uniqueRanks.windowed(4).any { w -> w[3] - w[0] == 3 }
                if (hasFlushDraw) base = maxOf(base, 0.42)
                if (hasOpenEndedStraight) base = maxOf(base, 0.38)
            }
            return base.coerceIn(0.05, 0.99)
        }
        val highCard = hole.maxOfOrNull { it.rank } ?: 7
        val paired = hole.map { it.rank }.toSet().size < hole.size
        val suited = hole.map { it.suit }.toSet().size == 1
        return ((highCard - 2) / 20.0 + (if (paired) 0.35 else 0.0) + (if (suited) 0.1 else 0.0)).coerceIn(0.1, 0.95)
    }

    /**
     * Selects up to `maxDrawDiscards` weak cards to discard during Draw Poker / Badugi draw phases.
     */
    fun chooseDrawDiscards(state: PokerDealState, seatIndex: Int): List<Card> {
        val seat = state.seats.getValue(seatIndex)
        val hand = seat.holeCards
        val maxDiscards = PokerVyingEngine.maxDrawDiscards(state.ruleset)
        if (hand.isEmpty() || maxDiscards <= 0) return emptyList()

        // Badugi: discard duplicate suits or duplicate ranks, keeping lowest unique-suit cards
        if (state.ruleset.stringRule("rankingSystem", "") == PokerRankingSystem.BADUGI.name) {
            val kept = mutableListOf<Card>()
            val usedSuits = mutableSetOf<String>()
            val usedRanks = mutableSetOf<Int>()
            val sortedLow = hand.sortedBy { if (it.rank == 14) 1 else it.rank }
            for (c in sortedLow) {
                val r = if (c.rank == 14) 1 else c.rank
                if (c.suit !in usedSuits && r !in usedRanks) {
                    kept += c; usedSuits += c.suit; usedRanks += r
                }
            }
            return hand.filter { c -> kept.none { it.id == c.id } }.take(maxDiscards)
        }

        // Lowball: keep one of each low rank and draw to the rest.
        if (state.ruleset.stringRule("rankingSystem", "").startsWith("LOWBALL")) {
            val kept = hand.distinctBy { it.rank }.filter { lowRank(it, state.ruleset) <= 8 }
            return (hand - kept.toSet()).sortedByDescending { lowRank(it, state.ruleset) }.take(maxDiscards)
        }

        // Standard 5-Card Draw: stand pat on Straight or better; keep paired/trips/quads cards; otherwise keep Ace/King
        val eval = PokerVyingEngine.evaluateHand(hand, emptyList(), state.ruleset)
        if (eval.category.rankWeight >= HandCategory.STRAIGHT.rankWeight) return emptyList()
        val rankCounts = hand.groupingBy { it.rank }.eachCount()
        val pairedCards = hand.filter { (rankCounts[it.rank] ?: 0) >= 2 }
        if (pairedCards.isNotEmpty()) {
            return hand.filter { c -> pairedCards.none { it.id == c.id } }
                .sortedBy { it.rank }
                .take(maxDiscards)
        }
        // Check 4-card flush draw
        val flushSuit = hand.groupBy { it.suit }.entries.firstOrNull { it.value.size == 4 }?.key
        if (flushSuit != null) {
            return hand.filter { it.suit != flushSuit }.take(1)
        }
        // Keep highest 2 cards, discard lowest up to maxDiscards
        return hand.sortedBy { it.rank }.take(minOf(maxDiscards, (hand.size - 2).coerceAtLeast(0)))
    }
}

object PokerVyingFamily : GameFamilyEngine {
    override val familyId: String = PokerVyingEngine.FAMILY_ID
    override val displayName: String = "Poker & Vying / Comparing"
    override val description: String = "Betting, bluffing, and hand-comparison games using virtual Play-Chips across 52-card, Short-Deck 36, and Latin 40 packs."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("bettingLimit", "Betting Structure", "No-Limit, Pot-Limit, or Fixed-Limit wagering.", "NO_LIMIT", listOf("NO_LIMIT", "POT_LIMIT", "FIXED_LIMIT")),
        HouseRuleSpec("rankingSystem", "Hand Ranking", "Standard High, Short-Deck 6+, Lowball, Hi-Lo Split, Teen Patti, or Badugi.", "STANDARD_HIGH", PokerRankingSystem.entries.map { it.name }),
        HouseRuleSpec("bankruptcyMode", "Bankruptcy & Borrowing", "Choose elimination on bust, Bank loans, player-to-player loans, or free rebuys.", "UNLIMITED_REBUY", listOf("ELIMINATE", "BANK_LOAN", "PEER_OR_BANK_LOAN", "UNLIMITED_REBUY")),
        HouseRuleSpec("straddleEnabled", "Under-the-Gun Straddle", "Seat left of the Big Blind automatically posts a 2x blind straddle (3+ players).", "false", listOf("true", "false")),
        HouseRuleSpec("runItTwice", "Run It Twice", "Deal two remaining boards when all-in and split the pot.", "false", listOf("true", "false")),
        HouseRuleSpec("deucesWild", "Deuces Wild", "All Twos act as wild cards.", "false", listOf("true", "false")),
        HouseRuleSpec("jokersWild", "Jokers Wild", "Include wild Jokers.", "false", listOf("true", "false")),
        HouseRuleSpec("oneEyedJacksWild", "One-Eyed Jacks Wild", "Jack of Spades and Jack of Hearts act as wilds.", "false", listOf("true", "false")),
        HouseRuleSpec("blackjackPayout", "Blackjack Natural Payout", "Natural 21 payout ratio (3:2 vs 6:5).", "3:2", listOf("3:2", "6:5"))
    )

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private fun pokerPreset(
        id: String,
        name: String,
        summary: String,
        deckId: String,
        minP: Int,
        maxP: Int,
        rec: Set<Int>,
        region: String,
        houseRules: Map<String, String>,
        objective: String,
        turnFlow: String,
        scoring: String,
        related: Set<String>
    ): PresetMetadata = PresetMetadata(
        id = id,
        familyId = familyId,
        displayName = name,
        summary = summary,
        minPlayers = minP,
        maxPlayers = maxP,
        recommendedPlayers = rec,
        playTempo = PlayTempo.TURN_BASED,
        supportedPlayModes = modes,
        defaultRuleset = Ruleset(
            id = "preset-$id",
            familyId = familyId,
            presetId = id,
            displayName = name,
            deckSystemId = deckId,
            matchMode = MatchMode.DROP_IN,
            ruleLockEnabled = false,
            startingPlayChips = 1000L,
            houseRules = houseRules
        ),
        tags = mapOf(
            CatalogFacets.FAMILY to setOf(familyId),
            CatalogFacets.PARTNERSHIP to setOf("Free-for-All"),
            CatalogFacets.DECK_SYSTEM to setOf(deckId),
            CatalogFacets.REGION to setOf(region),
            CatalogFacets.TEMPO to setOf("Turn-Based"),
            CatalogFacets.MECHANICS to setOf("Betting Chips", "Bluffing"),
            CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"),
            CatalogFacets.COMPLEXITY to setOf("Medium"),
            CatalogFacets.SKILL_LUCK to setOf("High Strategy"),
            CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
            CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"),
            CatalogFacets.RELATED_GAMES to related
        ),
        quickRules = QuickRules(objective, turnFlow, scoring),
        houseRuleSpecs = familyHouseRuleSpecs
    )

    override val presets: List<PresetMetadata> = listOf(
        pokerPreset(
            id = "texas-holdem", name = "Texas Hold'em",
            summary = "Two private hole cards and five shared community cards across four streets of Play-Chips betting.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 10, rec = setOf(6, 8), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "2", "communitySchedule" to "3,1,1", "bettingLimit" to "NO_LIMIT", "rankingSystem" to "STANDARD_HIGH"),
            objective = "Win Play-Chips pots by making the best 5-card hand or forcing all opponents to fold.",
            turnFlow = "Post blinds, bet Pre-Flop, Flop (3), Turn (1), River (1), then Showdown.",
            scoring = "Best 5-card Poker hand wins the pot; folded hands stay permanently hidden.",
            related = setOf("omaha", "short-deck-6-plus", "five-card-draw")
        ),
        pokerPreset(
            id = "omaha", name = "Omaha (High & Hi-Lo)",
            summary = "Four private hole cards where every player must use exactly two hole cards plus three community cards.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 9, rec = setOf(6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "4", "exactHoleCards" to "2", "communitySchedule" to "3,1,1", "bettingLimit" to "POT_LIMIT", "rankingSystem" to "STANDARD_HIGH"),
            objective = "Combine exactly 2 of your 4 hole cards with 3 board cards (optionally splitting pot Hi-Lo).",
            turnFlow = "Same 4 betting streets as Hold'em under Pot-Limit or No-Limit wagering.",
            scoring = "Best exact 2+3 hand wins (or splits 50/50 with an 8-or-better Low when Hi-Lo is enabled).",
            related = setOf("texas-holdem", "short-deck-6-plus")
        ),
        pokerPreset(
            id = "five-card-draw", name = "5-Card Draw",
            summary = "Classic draw poker with one replacement phase and optional Deuces Wild or Jokers Wild.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 6, rec = setOf(4, 5), region = "Global",
            houseRules = mapOf("holeCardsPerSeat" to "5", "communitySchedule" to "", "maxDiscards" to "3", "bettingLimit" to "NO_LIMIT"),
            objective = "Build the strongest 5-card hand via betting and a single draw/discard replacement round.",
            turnFlow = "Deal 5 private cards, bet, discard up to 3 cards to draw replacements, bet again, Showdown.",
            scoring = "Standard Poker rankings (with optional Five-of-a-Kind when Wild Cards are enabled).",
            related = setOf("texas-holdem", "badugi")
        ),
        pokerPreset(
            id = "seven-card-stud", name = "7-Card Stud",
            summary = "No community board: each player receives 3 private down cards and 4 visible up cards.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 8, rec = setOf(6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "3", "upCardsPerSeat" to "4", "communitySchedule" to "", "bettingLimit" to "FIXED_LIMIT", "ante" to "2"),
            objective = "Make the best 5-card hand out of 7 personal cards while reading opponents' visible up cards.",
            turnFlow = "2 down + 1 up, then 3 more up streets and 1 final down card with betting on each street.",
            scoring = "Standard High or Hi-Lo Split 8-or-better.",
            related = setOf("texas-holdem", "omaha")
        ),
        pokerPreset(
            id = "short-deck-6-plus", name = "Short-Deck 6+ Hold'em",
            summary = "Action-packed 36-card Hold'em (6–A) where Flushes beat Full Houses and A-6-7-8-9 is a straight.",
            deckId = DeckSystemIds.STRIPPED_36, minP = 2, maxP = 9, rec = setOf(6), region = "East Asia",
            houseRules = mapOf("holeCardsPerSeat" to "2", "communitySchedule" to "3,1,1", "rankingSystem" to "SHORT_DECK_6_PLUS", "ante" to "5", "buttonAnte" to "true"),
            objective = "Win Play-Chips pots under accelerated 36-card odds where Flushes outrank Full Houses.",
            turnFlow = "Button-ante Hold'em streets (Flop, Turn, River) with 2s–5s removed.",
            scoring = "Flush > Full House; A-6-7-8-9 is the lowest straight.",
            related = setOf("texas-holdem", "omaha")
        ),
        pokerPreset(
            id = "teen-patti", name = "Teen Patti / 3-Card Brag",
            summary = "Beloved South Asian & British 3-card vying game with blind/seen betting and Trails.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 12, rec = setOf(4, 6), region = "South Asia",
            houseRules = mapOf("holeCardsPerSeat" to "3", "communitySchedule" to "", "rankingSystem" to "THREE_CARD_TEEN_PATTI", "ante" to "5"),
            objective = "Hold the highest 3-card hand (Trail > Pure Sequence > Sequence > Color > Pair) or bluff opponents out.",
            turnFlow = "Ante in, bet blind or seen around the table until 2 remain for Showdown.",
            scoring = "Three-of-a-Kind (Trail) is highest; A-2-3 is the second-highest Sequence.",
            related = setOf("texas-holdem", "truco")
        ),
        pokerPreset(
            id = "badugi", name = "Badugi",
            summary = "Korean 4-card triple-draw lowball where you chase four low cards of four distinct suits.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 8, rec = setOf(4, 6), region = "East Asia",
            houseRules = mapOf("holeCardsPerSeat" to "4", "communitySchedule" to "", "rankingSystem" to "BADUGI", "bettingLimit" to "FIXED_LIMIT"),
            objective = "Make the lowest 4-card rainbow hand with all distinct suits and ranks (A-2-3-4 is best).",
            turnFlow = "Deal 4 cards with 3 draw rounds and 4 betting rounds.",
            scoring = "Any 4-card Badugi beats any 3-card hand; Ace is always low.",
            related = setOf("five-card-draw", "texas-holdem")
        ),
        pokerPreset(
            id = "truco", name = "Truco",
            summary = "Electric Argentine/South American 40-card Latin vying & trick-taking bluffing game.",
            deckId = DeckSystemIds.LATIN_40, minP = 2, maxP = 6, rec = setOf(2, 4), region = "Latin America",
            houseRules = mapOf("holeCardsPerSeat" to "3", "envidoEnabled" to "true", "florEnabled" to "false"),
            objective = "Win best-of-3 card clashes and Envido side-challenges to reach 30 points first.",
            turnFlow = "Call Envido on Round 1; escalate Truco (2) -> Retruco (3) -> Vale Cuatro (4) during play.",
            scoring = "Ace of Swords > Ace of Batons > 7 of Swords > 7 of Coins > 3s > 2s.",
            related = setOf("teen-patti", "briscola")
        ),
        pokerPreset(
            id = "blackjack", name = "Blackjack (21)",
            summary = "Classic comparing & banking game chasing 21 with configurable soft-17, payout, and rotating player-banker.",
            deckId = DeckSystemIds.FRENCH_52, minP = 1, maxP = 10, rec = setOf(2, 4), region = "Global",
            houseRules = mapOf("blackjackPayout" to "3:2", "dealerHitsSoft17" to "false", "surrenderEnabled" to "true", "rotatingPlayerBanker" to "false"),
            objective = "Beat the Banker's total without exceeding 21.",
            turnFlow = "Wager Play-Chips, then Hit, Stand, Double Down, Split pairs, or Surrender.",
            scoring = "Natural 21 pays 3:2 (or 6:5 House Rule); regular win pays 1:1; ties push.",
            related = setOf("texas-holdem", "oicho-kabu")
        ),
        pokerPreset(
            id = "oicho-kabu", name = "Oicho-Kabu",
            summary = "Traditional Japanese 40-card Kabufuda banking/comparing game chasing final digit 9 (Kabu) and triple-card Arashi.",
            deckId = DeckSystemIds.KABUFUDA_40, minP = 2, maxP = 6, rec = setOf(3, 4), region = "East Asia",
            houseRules = mapOf("holeCardsPerSeat" to "2", "arashiEnabled" to "true"),
            objective = "Beat the Banker by getting your card sum's last digit closest to 9 (Kabu).",
            turnFlow = "Place Play-Chips on table fields, receive 2 cards, optionally draw a 3rd card, then compare mod-10 totals.",
            scoring = "9 (Kabu) beats 8 down to 0 (Buta); triple matching ranks (Arashi) pay 3×.",
            related = setOf("blackjack", "hanafuda-koi-koi")
        ),
        pokerPreset(
            id = "mus", name = "Mus",
            summary = "Basque & Spanish 40-card 2v2 vying classic with 4 simultaneous betting clashes (Grande, Chica, Pares, Juego) and legal partner winks!",
            deckId = DeckSystemIds.LATIN_40, minP = 4, maxP = 4, rec = setOf(4), region = "Mediterranean",
            houseRules = mapOf("holeCardsPerSeat" to "4", "eightKingsMode" to "true"),
            objective = "Win 40 Amarrakos (points) across Grande (high), Chica (low), Pares (pairs), and Juego (31+ sum).",
            turnFlow = "Vote 'Mus' to discard/redraw, then bet Play-Chips/stones across all 4 phases before a single Showdown.",
            scoring = "Unanswered bets win 1 pt; called Ordago bets win the entire game!",
            related = setOf("truco", "teen-patti")
        ),
        pokerPreset(
            id = "chinese-poker", name = "Chinese Poker (13-Card / Pusoy)",
            summary = "Strategic 2–4 player partition Poker splitting 13 cards into Back (5), Middle (5), and Front (3) hands without fouling.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 4, rec = setOf(4), region = "East Asia",
            houseRules = mapOf("holeCardsPerSeat" to "13", "scoopBonusEnabled" to "true", "royaltiesEnabled" to "true"),
            objective = "Arrange 13 cards so Back ≥ Middle ≥ Front and beat each opponent across as many rows as possible.",
            turnFlow = "Simultaneously set all 3 rows face-down (Commit-Reveal), then compare row by row.",
            scoring = "+1 pt per row won, double for a 3-row Scoop, plus Royalty bonuses for big hands.",
            related = setOf("big-two", "texas-holdem")
        ),
        pokerPreset(
            id = "crazy-pineapple", name = "Pineapple & Crazy Pineapple",
            summary = "3-hole-card Texas Hold'em where every player discards 1 hole card pre-flop (Pineapple) or post-flop (Crazy Pineapple).",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 9, rec = setOf(6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "3", "communitySchedule" to "3,1,1", "discardAfterFlop" to "true", "bettingLimit" to "NO_LIMIT"),
            objective = "Use your extra 3rd starting card to craft stronger flops, then discard down to 2 hole cards.",
            turnFlow = "Deal 3 hole cards, bet Pre-Flop, deal Flop, discard 1 hole card, then play Turn and River.",
            scoring = "Standard Texas Hold'em hand rankings (or Hi-Lo Split House Rule).",
            related = setOf("texas-holdem", "omaha")
        ),
        pokerPreset(
            id = "razz", name = "Razz (7-Card Stud Low)",
            summary = "Classic Ace-to-Five lowball 7-Card Stud where straights and flushes never hurt and A-2-3-4-5 (the Wheel) is unbeatable.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 8, rec = setOf(6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "3", "upCardsPerSeat" to "4", "communitySchedule" to "", "rankingSystem" to "LOWBALL_A_TO_5", "bettingLimit" to "FIXED_LIMIT", "ante" to "2"),
            objective = "Make the lowest 5-card unpaired hand out of 7 personal cards (A-2-3-4-5 is the nuts).",
            turnFlow = "Highest up-card posts bring-in; lowest visible board leads betting across 5 streets.",
            scoring = "Lowest top card wins (e.g., 7-5-4-2-A beats 8-4-3-2-A); straights and flushes ignored.",
            related = setOf("seven-card-stud", "badugi")
        ),
        pokerPreset(
            id = "baccarat-punto-banco", name = "Baccarat (Punto Banco)",
            summary = "Glamorous 2–14 player Play-Chips comparing classic chasing a Natural 8 or 9 modulo 10, with everyone betting against the house.",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 14, rec = setOf(4, 6, 8), region = "Western Europe",
            houseRules = mapOf("holeCardsPerSeat" to "2", "rotatingPlayerBanker" to "false", "deckCopies" to "6"),
            objective = "Hold (or back) the two- or three-card hand whose sum modulo 10 is closest to 9.",
            turnFlow = "Wager Play-Chips on Player, Banker, or Tie; 2-card 8 or 9 wins immediately as a Natural.",
            scoring = "10/J/Q/K=0, A=1, 2–9=face value (mod 10); Player pays 1:1, Banker pays 1:1 less 5% commission (rounded up), Tie pays 8:1.",
            related = setOf("blackjack", "oicho-kabu")
        ),
        pokerPreset(
            id = "schwimmen-blitz", name = "Schwimmen (Knack / Blitz)",
            summary = "German & Austrian 32-card 3-card vying & table-exchange classic chasing 31 (Blitz) or three Aces (Feuer = 33)!",
            deckId = DeckSystemIds.STRIPPED_32, minP = 2, maxP = 9, rec = setOf(4, 6), region = "Central/Eastern Europe",
            houseRules = mapOf("holeCardsPerSeat" to "3", "lives" to "3"),
            objective = "Protect your 3 lives (plus 'swimming' on 0 lives!) by avoiding the lowest single-suit 3-card total.",
            turnFlow = "Swap 1 or all 3 cards with the shared 3-card table pool, Pass, or Knock to trigger the final round.",
            scoring = "A=11, face=10, 7–10=face; 31 = instant Blitz win, 3-of-a-kind = 30.5, triple Aces = 33 (Feuer)!",
            related = setOf("thirty-one", "oicho-kabu")
        ),
        pokerPreset(
            id = "plo5-courchevel", name = "5-Card Omaha (PLO5) & Courchevel",
            summary = "High-voltage 5-hole-card Pot-Limit Omaha (with optional Courchevel face-up Flop card dealt before Pre-Flop betting!).",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 8, rec = setOf(6), region = "Western Europe",
            houseRules = mapOf("holeCardsPerSeat" to "5", "exactHoleCards" to "2", "communitySchedule" to "3,1,1", "bettingLimit" to "POT_LIMIT", "courchevelSpitCard" to "true"),
            objective = "Combine exactly 2 of your 5 hole cards with 3 board cards to scoop massive Pot-Limit pots.",
            turnFlow = "In Courchevel, the first Flop card is revealed pre-flop; 4 Pot-Limit betting streets follow.",
            scoring = "Standard Poker rankings (or Hi-Lo Split 8-or-better House Rule).",
            related = setOf("omaha", "texas-holdem", "crazy-pineapple")
        ),
        pokerPreset(
            id = "deuce-to-seven-triple-draw", name = "2-7 Triple Draw Lowball",
            summary = "High-skill Kansas City Lowball with 3 draw rounds where Aces are high, straights/flushes hurt, and 7-5-4-3-2 offsuit is unbeatable!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 6, rec = setOf(4, 6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "5", "communitySchedule" to "", "drawRounds" to "3", "rankingSystem" to "LOWBALL_2_TO_7", "bettingLimit" to "FIXED_LIMIT"),
            objective = "Construct the lowest 5-card non-straight, non-flush, unpaired hand (7-5-4-3-2 is the nuts).",
            turnFlow = "Deal 5 private cards; play 4 betting streets separated by 3 discard-and-draw replacement phases.",
            scoring = "Worst high-hand wins! Aces are always high, so 7-5-4-3-2 offsuit beats 7-6-4-3-2 and A-2-3-4-5.",
            related = setOf("razz", "badugi", "five-card-draw")
        ),
        pokerPreset(
            id = "five-card-stud", name = "5-Card Stud",
            summary = "Vintage 2–10 player classic Poker dealing 1 private hole card and 4 visible up cards for pure board-reading tension!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 10, rec = setOf(6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "1", "upCardsPerSeat" to "4", "communitySchedule" to "", "bettingLimit" to "FIXED_LIMIT", "ante" to "2"),
            objective = "Read every opponent's 4 visible up cards and win the pot with the best 5-card hand or sharpest bluff.",
            turnFlow = "1 down + 1 up, then 3 more face-up cards with a betting street after each card.",
            scoring = "Standard 5-card Poker rankings (no extra cards—every card counts!).",
            related = setOf("seven-card-stud", "razz", "five-card-draw")
        ),
        pokerPreset(
            id = "seka-three-card", name = "Seka (3-Card Vying)",
            summary = "Central Asia & Eastern Europe's electric 36-card 3-card vying classic with dark/blind raises, Svara ties, and 33-pt triple Aces!",
            deckId = DeckSystemIds.STRIPPED_36, minP = 2, maxP = 10, rec = setOf(4, 6), region = "Central/Eastern Europe",
            houseRules = mapOf("holeCardsPerSeat" to "3", "communitySchedule" to "", "svaraSplitTie" to "true", "ante" to "5"),
            objective = "Hold the highest same-suit point total (or three-of-a-kind) and win the Play-Chips pot!",
            turnFlow = "Ante in; raise blind ('in the dark') or seen around the table until Showdown (ties trigger a Svara showdown!).",
            scoring = "Ace 11, court cards and Tens 10, the rest at face value, added up in one suit; two Aces 22 and three Aces 33. Level hands go on to a Svara, which players who had folded may buy into.",
            related = setOf("teen-patti", "schwimmen-blitz")
        ),
        pokerPreset(
            id = "red-dog-acey-deucey", name = "Red Dog (Acey-Deucey)",
            summary = "Crisp 2–12 player Play-Chips spread-betting classic wagering whether the 3rd card lands strictly between your two revealed posts!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 12, rec = setOf(4, 6, 8), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "2", "ante" to "5"),
            objective = "Call the spread right and double up when the 3rd card falls between your two post cards!",
            turnFlow = "Two posts are dealt face-up; you may double your bet before the 3rd card falls (5:1 for 1-card spread, 4:1 for 2, 2:1 for 3, 1:1 for wider ones).",
            scoring = "Consecutive posts push; matching posts pay 11:1 on a triple; landing outside loses the wager.",
            related = setOf("blackjack", "baccarat-punto-banco")
        ),
        pokerPreset(
            id = "omaha-hi-lo", name = "Omaha Hi-Lo (Eight-or-Better)",
            summary = "Classic 4-hole-card split-pot community Poker where the best High hand and best 8-or-Low hand split the pot—or Scoop both halves!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 9, rec = setOf(6, 8), region = "North America",
            houseRules = mapOf(
                "holeCardsPerSeat" to "4",
                "exactHoleCards" to "2",
                "communitySchedule" to "3,1,1",
                "bettingLimit" to "POT_LIMIT",
                "rankingSystem" to "HI_LO_8_OR_BETTER"
            ),
            objective = "Scoop the entire pot by building BOTH the best 5-card High hand and a qualifying 8-or-lower Low hand (A-2-3-4-5 best)!",
            turnFlow = "Deal 4 hole cards and 5 community cards (Flop, Turn, River); you MUST use exactly 2 hole cards + 3 board cards for each half.",
            scoring = "Best High takes 50% and best qualifying 8-or-Better Low takes 50% (if no Low qualifies, High scoops 100%).",
            related = setOf("omaha", "plo5-courchevel", "texas-holdem")
        ),
        pokerPreset(
            id = "three-card-brag", name = "Three-Card Brag",
            summary = "16th-century British 3-card vying ancestor of Poker and Teen Patti where a Prial of Threes (3-3-3) beats even three Aces!",
            deckId = DeckSystemIds.FRENCH_52, minP = 3, maxP = 8, rec = setOf(4, 6), region = "Western Europe",
            houseRules = mapOf("holeCardsPerSeat" to "3", "ante" to "5", "blindBettingHalf" to "true"),
            objective = "Win the Play-Chips pot by holding the highest 3-card Brag hand—or bluffing rivals into folding!",
            turnFlow = "Deal 3 face-down cards; bet Blind (half stake) or Seen until two players remain and one pays 2× to See.",
            scoring = "Hand ranks: Prial (3-3-3 top, then A-A-A), Running Flush (A-2-3 top), Run, Flush, Pair, High Card.",
            related = setOf("teen-patti", "seka-three-card", "five-card-draw")
        ),
        pokerPreset(
            id = "guts-poker", name = "Guts (Drop-or-Hold Showdown)",
            summary = "Electrifying 2–10 player simultaneous Hold-or-Drop 2/3-card showdown where every player who stays in and loses must match the pot!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 10, rec = setOf(5, 7), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "2", "ante" to "5", "simultaneousHoldDrop" to "true"),
            objective = "Hold your nerve on strong hands, win the pot uncontested or at showdown, and avoid paying the pot-matching loser penalty!",
            turnFlow = "Everyone antes and receives 2 (or 3) cards, then simultaneously declares HOLD or DROP.",
            scoring = "Lone holder wins the pot; if 2+ hold, best hand wins the pot and EVERY losing holder matches the full pot for the next Deal!",
            related = setOf("red-dog-acey-deucey", "three-card-brag", "five-card-draw")
        ),
        pokerPreset(
            id = "seven-card-stud-hi-lo", name = "Seven-Card Stud Hi-Lo (8-or-Better)",
            summary = "Classic 7-card H.O.R.S.E. split-pot Stud poker with 4 face-up board cards per seat where High and 8-or-Lower Low split the pot!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 8, rec = setOf(6, 7), region = "North America",
            houseRules = mapOf(
                "holeCardsPerSeat" to "3",
                "upCardsPerSeat" to "4",
                "communitySchedule" to "",
                "bettingLimit" to "FIXED_LIMIT",
                "ante" to "5",
                "rankingSystem" to "HI_LO_8_OR_BETTER"
            ),
            objective = "Read opponents' 4 exposed upcards across 5 betting streets and Scoop BOTH High and qualifying 8-or-Better Low halves!",
            turnFlow = "Deal 2 down + 1 up (Bring-In), then 4th, 5th, 6th face-up streets and 7th down—betting on every street.",
            scoring = "Best 5-of-7 High takes 50% and best unpaired 8-or-lower Low (A-2-3-4-5 best) takes 50% (High scoops if no Low qualifies).",
            related = setOf("seven-card-stud", "omaha-hi-lo", "razz")
        ),
        pokerPreset(
            id = "island-stud", name = "Island Five-Card Stud (vs. Dealer)",
            summary = "Fast-paced 5-card Play-Chips showdown where players peek all 5 cards and decide whether to Fold or Raise 2× against a qualifying A-K Dealer!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 7, rec = setOf(4, 6), region = "Latin America",
            houseRules = mapOf("holeCardsPerSeat" to "5", "ante" to "10", "dealerQualifiesAceKing" to "true"),
            objective = "Beat the Dealer's 5-card Poker hand for big bonus payouts (Flush 5:1, Full House 7:1, Quads 20:1, Royal Flush 100:1)!",
            turnFlow = "Post Ante, receive 5 cards (Dealer exposes 1 card), then either Fold or Raise 2× Ante to showdown.",
            scoring = "If Dealer holds less than Ace-King, Ante pays 1:1 and Raise pushes; if Dealer qualifies and loses, Raise pays full bonus ladder!",
            related = setOf("blackjack", "five-card-stud", "red-dog-acey-deucey")
        ),
        pokerPreset(
            id = "in-between-yablon", name = "In-Between (Yablon / Maverick)",
            summary = "High-energy 2–10 player 52-card pot-betting game where you bet up to the entire Play-Chips pot that the 3rd card falls between your two posts!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 10, rec = setOf(5, 7), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "2", "ante" to "5", "postHitDoublePenalty" to "true"),
            objective = "Call wide spreads confidently, sweep the shared Play-Chips pot, and NEVER hit a post for a painful double-bet penalty!",
            turnFlow = "Receive 2 face-up post cards (choose Ace high or low), wager up to the full pot, and flip the 3rd card.",
            scoring = "Strictly between = win your wager from the pot; outside = pay the pot; hitting a post = pay DOUBLE your wager into the pot!",
            related = setOf("red-dog-acey-deucey", "guts-poker", "blackjack")
        ),
        pokerPreset(
            id = "bouillotte", name = "Bouillotte (18th-Century French Vying)",
            summary = "Revolutionary France's legendary 20-card vying classic (A, K, Q, 9, 8) famous for its community 'Retourne' card and supreme 4-of-a-kind Brélan Carré!",
            deckId = DeckSystemIds.STRIPPED_24, minP = 3, maxP = 5, rec = setOf(4, 5), region = "Western Europe",
            houseRules = mapOf("holeCardsPerSeat" to "3", "communityCards" to "1", "ante" to "5"),
            objective = "Win the Play-Chips pot by combining your 3 hole cards with the face-up Retourne card for a Brélan Carré (4-of-a-kind) or Simple Brélan!",
            turnFlow = "Deal 3 cards each + 1 face-up Retourne card; bet, raise, or fold in classic vying rounds (table-stakes all-in permitted!).",
            scoring = "Brélan Carré (your three of a kind matched by the Retourne) > Simple Brélan (3-of-a-kind in hand) > the highest card in the suit with the most points among everybody's cards (A=11, K/Q=10, pip=face).",
            related = setOf("three-card-brag", "five-card-draw", "seka-three-card")
        ),
        pokerPreset(
            id = "andar-bahar", name = "Andar Bahar (Katti / Mangatha)",
            summary = "South India's iconic 52-card Play-Chips prediction showdown: pick Inside (Andar) or Outside (Bahar) before cards deal alternating until the Joker rank matches!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 10, rec = setOf(4, 6), region = "South Asia",
            houseRules = mapOf("holeCardsPerSeat" to "1", "ante" to "5", "alternatingMatchDeal" to "true"),
            objective = "Predict whether the matching rank of the center 'Joker' card will land on the Andar (Inside) or Bahar (Outside) pile first!",
            turnFlow = "Flip 1 center card face-up, place Play-Chips wagers on Andar or Bahar, then deal alternating left and right until a matching rank lands!",
            scoring = "The winning side pays even money, or nine tenths if it was dealt to first. A black middle card starts with Andar, a red one with Bahar.",
            related = setOf("red-dog-acey-deucey", "in-between-yablon", "teen-patti")
        ),
        pokerPreset(
            id = "manila-holdem", name = "Manila Hold 'Em (32-Card Stripped Hold'em)",
            summary = "Australia & Bicycle's thrilling 32-card (7–A) community Hold'em where players MUST use both hole cards, 5 betting rounds unfold card-by-card, and Flush beats Full House!",
            deckId = DeckSystemIds.STRIPPED_32, minP = 2, maxP = 8, rec = setOf(6), region = "Global",
            houseRules = mapOf("holeCardsPerSeat" to "2", "communityCards" to "5", "mustUseTwoHoleCards" to "true", "flushBeatsFullHouse" to "true", "ante" to "5"),
            objective = "Make the strongest 5-card hand using BOTH hole cards + 3 of the 5 community cards in a high-action 32-card stripped deck!",
            turnFlow = "Receive 2 hole cards + 1 face-up center card; bet across 5 streets as each remaining community card flips one at a time!",
            scoring = "Because 2–6 are removed, Flush BEATS Full House (and A-7-8-9-10 is NOT a straight!).",
            related = setOf("short-deck-6-plus", "texas-holdem", "omaha")
        ),
        pokerPreset(
            id = "cincinnati-liz", name = "Cincinnati Liz (Wild-Center 5+5 Poker)",
            summary = "Classic American home-game community Poker dealing 5 private cards + 5 face-down center cards revealed one by one—with the MIDDLE board card WILD!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 7, rec = setOf(5, 6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "5", "communityCards" to "5", "middleCommunityWild" to "true", "ante" to "5"),
            objective = "Build an explosive 5-card showdown hand (up to Five-of-a-Kind!) combining your 5 hole cards with the 5 community cards and the Wild center card!",
            turnFlow = "Deal 5 cards each + 5 face-down board cards; flip 1 board card per betting round—the 3rd (middle) board card makes its rank WILD for everyone!",
            scoring = "Five-of-a-Kind beats Straight Flush; best 5-card combination from your 10 available cards sweeps the pot!",
            related = setOf("texas-holdem", "omaha", "five-card-draw")
        ),
        pokerPreset(
            id = "anaconda-poker", name = "Anaconda (Pass the Trash)",
            summary = "Legendary 7-card passing & roll-your-own Stud Poker: pass 3 left, pass 2 left, pass 1 left, discard 2, then flip your 5-card hand face up one tense street at a time!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 7, rec = setOf(5, 6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "7", "passSequence" to "3-2-1", "rollYourOwnShowdown" to "true", "ante" to "5"),
            objective = "Sculpt a monster 5-card hand across 3 passing rounds, then orchestrate your card reveal order to trap opponents on every betting street!",
            turnFlow = "Receive 7 cards; bet, pass 3 left, bet, pass 2 left, bet, pass 1 left, discard 2, then arrange your 5 cards and flip them 1-by-1 with betting after each!",
            scoring = "Best 5-card Poker hand (or High-Low split by house rule!) sweeps the multi-street pot!",
            related = setOf("seven-card-stud", "five-card-draw", "bull-poker")
        ),
        pokerPreset(
            id = "bull-poker", name = "Bull Poker (High-Low Roll-Your-Own Stud)",
            summary = "Bicycle's dramatic 7-card High-Low Stud variant: lock 3 down cards in secret order, draw 4 up cards, then slowly flip your 3 down cards one betting round at a time!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 7, rec = setOf(5, 6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "7", "hiLoSplit" to "true", "orderedDownCardReveal" to "true", "ante" to "5"),
            objective = "Scoop both High and Low halves of the pot by locking your 3 hole cards in deceptive order before 4 up-cards and 3 dramatic down-card reveals!",
            turnFlow = "Receive 3 face-down cards and lock their order permanently; bet across 4 face-up card streets, then flip Down Card #1 (bet), #2 (bet), and #3 (showdown)!",
            scoring = "Best 5-of-7 High hand and lowest 5-of-7 Low hand split the pot 50/50 (or High scoops!).",
            related = setOf("seven-card-stud-hi-lo", "anaconda-poker", "seven-card-stud")
        ),
        pokerPreset(
            id = "sviten-special", name = "Sviten Special / Drawmaha (Celestial Poker)",
            summary = "Sweden & French Canada's cult-favorite split-pot Poker mashup: 5 hole cards + 5-card community board + post-flop Draw—splitting the pot between Best 5-Card Draw AND Best Omaha hand!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 6, rec = setOf(5, 6), region = "Western Europe",
            houseRules = mapOf("holeCardsPerSeat" to "5", "communityCards" to "5", "postFlopDraw" to "true", "splitDrawAndOmaha" to "true", "ante" to "5"),
            objective = "Scoop BOTH halves of the pot by simultaneously sculpting a killer 5-card hand in your fingers AND a 2-hole + 3-board Omaha monster!",
            turnFlow = "Receive 5 hole cards, bet pre-flop, see a 3-card Flop, bet, discard/draw 0–5 cards (1-card draws may peek face-up and reject once!), then bet Turn and River!",
            scoring = "50% of the pot goes to the best 5-card hand held in-hand, and 50% goes to the best Omaha hand (using exactly 2 hole + 3 board cards)!",
            related = setOf("omaha", "five-card-draw", "plo5-courchevel")
        ),
        pokerPreset(
            id = "follow-the-queen", name = "Follow the Queen (Dynamic-Wild Stud)",
            summary = "America's iconic Dealer's Choice 7-Card Stud variant where every face-up Queen makes the NEXT face-up card's rank WILD—constantly shifting the wild card mid-Deal!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 7, rec = setOf(5, 6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "7", "followTheQueenWild" to "true", "ante" to "5"),
            objective = "Adapt faster than the table as wild ranks appear, vanish, and mutate every time a face-up Queen hits the board!",
            turnFlow = "Standard 7-Card Stud (2 down, 4 up, 1 down): whenever any Queen is dealt face up, the VERY NEXT face-up card dealt makes all cards of its rank (plus Queens!) wild—until another Queen flips!",
            scoring = "Best 5-of-7 Poker hand (including Five-of-a-Kind!) wins the pot; if the very last up-card is a Queen, zero cards are wild!",
            related = setOf("seven-card-stud", "baseball-poker", "cincinnati-liz")
        ),
        pokerPreset(
            id = "baseball-poker", name = "Baseball Poker (3s & 9s Wild + 4s Extra Card)",
            summary = "Classic American home-game 7-Card Stud where 3s ('3 strikes') and 9s ('9 innings') are WILD, a face-up 3 buys the pot, and every face-up 4 ('4 balls = walk') earns a bonus card!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 7, rec = setOf(5, 6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "7", "threesAndNinesWild" to "true", "faceUpFourExtraCard" to "true", "ante" to "5"),
            objective = "Leverage wild 3s & 9s and bonus cards from face-up 4s to hammer out Quads, Straight Flushes, and Five-of-a-Kind!",
            turnFlow = "7-Card Stud with baseball twists: 3s & 9s are wild (a face-up 3 requires matching the pot or folding!), and any face-up 4 immediately awards an extra card!",
            scoring = "Five-of-a-Kind > Straight Flush > Quads > Full House; best 5-card hand sweeps the pot!",
            related = setOf("follow-the-queen", "seven-card-stud", "cincinnati-liz")
        ),
        pokerPreset(
            id = "iron-cross-poker", name = "Iron Cross (Cross-Board Community Poker)",
            summary = "Pagat's favorite structured community-board Poker: 5 board cards deal in a '+' cross—build your 5-card hand along EITHER the horizontal row OR vertical column sharing the center pivot!",
            deckId = DeckSystemIds.FRENCH_52, minP = 2, maxP = 7, rec = setOf(5, 6), region = "North America",
            houseRules = mapOf("holeCardsPerSeat" to "4", "communityCards" to "5", "crossBoardLines" to "true", "ante" to "5"),
            objective = "Read both intersecting 3-card board lines (horizontal & vertical) and pick the single strongest 5-card hand using 2 hole cards + 1 full cross line!",
            turnFlow = "Deal 4 hole cards each + 5 face-down cards in a '+' cross; reveal the 4 outer arms with betting rounds, then reveal the pivotal center card last!",
            scoring = "Players must use cards from ONLY ONE arm (horizontal OR vertical, both sharing the center card!); optional wild center or High-Low split!",
            related = setOf("omaha", "cincinnati-liz", "texas-holdem")
        ),
        pokerPreset(
            id = "le-truc", name = "Le Truc (French 3-Trick Vying Duel)",
            summary = "Revived by Sid Sackson in A Gamut of Games! Classic French 32-card Piquet-deck ancestor of Truco with inverted 7 > 8 > A > K > Q > J > 10 > 9 ranks, spoilt ties, and 'Mon reste!' all-ins!",
            deckId = DeckSystemIds.STRIPPED_32, minP = 2, maxP = 4, rec = setOf(2, 4), region = "Western Europe",
            houseRules = mapOf("holeCardsPerSeat" to "3", "communitySchedule" to "", "invertedSevenEightHigh" to "true", "monResteAllIn" to "true"),
            objective = "Be the first player (or 2v2 partnership) to reach 12 points by winning best-of-3 no-trump clashes—or bluffing rivals into conceding escalating raises!",
            turnFlow = "Deal 3 cards each from a 32-card Piquet pack (7 > 8 > A > K > Q > J > 10 > 9, suits equal!); before playing any trick, challenge 'Two more?' (+2 stakes!) or 'Mon reste!' (all-in to 12!).",
            scoring = "Base Deal = 1 pt (raises go 1 → 2 → 4 → 6...); tied tricks are 'spoilt' (favoring the Trick 1 winner!); conceding surrenders current stakes!",
            related = setOf("truco", "bouillotte", "three-card-brag")
        ),
        // Batch 12: Ukrainian Traditional Classics
        pokerPreset(
            id = "ochko-twenty-one", name = "Ochko (Ukrainian 36-Card Twenty-One)",
            summary = "Ukraine & Eastern Europe's iconic 36-card banking cousin of Blackjack where court cards score Ace-Ten points (Jack=2, Queen=3, King=4, Ace=11) and Two Aces ('Zolote Ochko') win instantly!",
            deckId = DeckSystemIds.STRIPPED_36, minP = 2, maxP = 7, rec = setOf(4, 5), region = "Central/Eastern Europe",
            houseRules = mapOf("holeCardsPerSeat" to "2", "targetTotal" to "21", "ochkoCourtValues" to "true", "twoAcesGoldenPoint" to "true", "ante" to "5"),
            objective = "Beat the Banker's hand by drawing as close to 21 as possible without busting—or land the legendary Two-Ace 'Golden Point' (Zolote Ochko)!",
            turnFlow = "36-card pack (6–A): players wager against the rotating Banker and draw cards one by one (Hit / Stand). Card values are 6–10 = face value, Jack = 2, Queen = 3, King = 4, Ace = 11!",
            scoring = "Two Aces ('Zolote Ochko') wins immediately over everything! Otherwise closest total ≤ 21 beats the Banker (Banker wins ties in classic rules, or push); busting over 21 forfeits your stake!",
            related = setOf("blackjack", "baccarat-punto-banco", "seka-three-card")
        )
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
