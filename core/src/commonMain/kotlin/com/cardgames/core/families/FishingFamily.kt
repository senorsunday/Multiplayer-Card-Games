package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*
import kotlin.random.Random

data class YakuMatch(val name: String, val points: Int)

data class FishingDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val tablePool: List<Card>,
    val stock: List<Card>,
    val captured: Map<Int, List<Card>>,
    val sweeps: Map<Int, Int>,
    val activeSeatIndex: Int,
    val koiKoiCalls: Map<Int, Int>,
    val lastYakuPoints: Map<Int, Int>,
    val awaitingKoiKoiDecisionForSeat: Int? = null,
    val dealEndedBySeat: Int? = null,
    val lastCapturerSeat: Int? = null,
    /** Hand cards played so far this deal (all seats). */
    val turnsTaken: Int = 0,
    /** The card the previous turn trailed onto the table, if that turn did not capture. */
    val lastTrailedCard: Card? = null
) {
    val isDealComplete: Boolean
        get() = dealEndedBySeat != null ||
            (hands.values.all { it.isEmpty() } && (stock.isEmpty() || ruleset.deckSystemId == DeckSystemIds.HANAFUDA_48))
}

/**
 * Parameterized Fishing & Capturing Engine.
 * Showcases non-52 world decks: Hanafuda 48 (Koi-Koi) and Latin 40 (Scopa).
 */
object FishingEngine {
    const val FAMILY_ID = "fishing-capturing"

    /**
     * Sakura's hand/table layout per player count, chosen so the stock runs out exactly as the
     * last hand card is played (2p: 10+8, 3p: 7+6, 4p: 5+8 from 48 cards).
     */
    private fun sakuraLayout(seatCount: Int): Pair<Int, Int>? = when (seatCount) {
        2 -> 10 to 8
        3 -> 7 to 6
        4 -> 5 to 8
        else -> null
    }

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): FishingDealState {
        val isHanafuda = ruleset.deckSystemId == DeckSystemIds.HANAFUDA_48
        val sakura = if (ruleset.presetId == "sakura-hanafuda" && isHanafuda) sakuraLayout(seatCount) else null
        val rawHandSize = sakura?.first ?: ruleset.intRule("initialHandSize", if (isHanafuda) 8 else 3)
        val rawTableSize = sakura?.second ?: ruleset.intRule("initialTableSize", if (isHanafuda) 8 else 4)
        val tableSize = rawTableSize.coerceIn(0, (shuffledCards.size - seatCount).coerceAtLeast(0))
        val handSize = rawHandSize.coerceIn(1, ((shuffledCards.size - tableSize) / seatCount).coerceAtLeast(1))

        var cursor = 0
        val hands = linkedMapOf<Int, MutableList<Card>>()
        for (s in 0 until seatCount) {
            hands[s] = shuffledCards.subList(cursor, cursor + handSize).toMutableList()
            cursor += handSize
        }
        val tablePool = shuffledCards.subList(cursor, cursor + tableSize).toList()
        cursor += tableSize
        val stock = shuffledCards.subList(cursor, shuffledCards.size).toList()

        return FishingDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            hands = hands,
            tablePool = tablePool,
            stock = stock,
            captured = (0 until seatCount).associateWith { emptyList() },
            sweeps = (0 until seatCount).associateWith { seat -> handDeclarationPoints(ruleset, hands.getValue(seat)) },
            activeSeatIndex = 0,
            koiKoiCalls = (0 until seatCount).associateWith { 0 },
            lastYakuPoints = (0 until seatCount).associateWith { 0 }
        )
    }

    /**
     * Evaluates authentic Japanese Hanafuda Koi-Koi Yaku with configurable House Rules
     * (Moon Viewing and Cherry Blossom Viewing toggles).
     */
    fun evaluateHanafudaYaku(capturedCards: List<Card>, ruleset: Ruleset): List<YakuMatch> {
        val yaku = mutableListOf<YakuMatch>()
        val brights = capturedCards.filter { it.attr("tier") == "BRIGHT" }
        val animals = capturedCards.filter { it.attr("tier") == "ANIMAL" }
        val ribbons = capturedCards.filter { it.attr("tier") == "RIBBON" }
        val chaff = capturedCards.filter { it.attr("tier") == "CHAFF" }
        val subtypes = capturedCards.mapNotNull { it.attr("subtype") }.toSet()

        val hasRainMan = "RAIN_MAN" in subtypes
        when {
            brights.size >= 5 -> yaku += YakuMatch("Five Brights (Gokō)", 10)
            brights.size == 4 && !hasRainMan -> yaku += YakuMatch("Four Brights (Shikō)", 8)
            brights.size == 4 && hasRainMan -> yaku += YakuMatch("Rainy Four Brights (Ame-Shikō)", 7)
            brights.size == 3 && !hasRainMan -> yaku += YakuMatch("Three Brights (Sankō)", 5)
        }

        if (setOf("BOAR", "DEER", "BUTTERFLIES").all { it in subtypes }) {
            yaku += YakuMatch("Boar-Deer-Butterflies (Inoshikachō)", 5)
        }

        val poetryCount = ribbons.count { it.attr("subtype") == "POETRY" }
        val blueCount = ribbons.count { it.attr("subtype") == "BLUE" }
        if (poetryCount >= 3) yaku += YakuMatch("Poetry Ribbons (Akatan)", 5)
        if (blueCount >= 3) yaku += YakuMatch("Blue Ribbons (Aotan)", 5)

        if (ruleset.boolRule("viewingYakuEnabled", true)) {
            if ("CURTAIN" in subtypes && "SAKE_CUP" in subtypes) {
                yaku += YakuMatch("Cherry Blossom Viewing (Hanami-zake)", 5)
            }
            if ("MOON" in subtypes && "SAKE_CUP" in subtypes) {
                yaku += YakuMatch("Moon Viewing (Tsukimi-zake)", 5)
            }
        }

        if (animals.size >= 5) yaku += YakuMatch("Animals (Tane)", 1 + (animals.size - 5))
        if (ribbons.size >= 5) yaku += YakuMatch("Ribbons (Tanzaku)", 1 + (ribbons.size - 5))
        if (chaff.size >= 10) yaku += YakuMatch("Chaff (Kasu)", 1 + (chaff.size - 10))

        return yaku
    }

    /**
     * Ronda declarations scored from a freshly dealt hand: Tringa (three of a rank) = 5, Ronda (a pair) = 1.
     * Other presets declare nothing.
     */
    fun handDeclarationPoints(ruleset: Ruleset, hand: List<Card>): Int {
        if (ruleset.presetId != "ronda") return 0
        val maxSameRank = hand.groupingBy { it.rank }.eachCount().values.maxOrNull() ?: 0
        return when {
            maxSameRank >= 3 -> 5
            maxSameRank == 2 -> 1
            else -> 0
        }
    }

    /** Go-Stop needs 7 points with two players and 3 with three before Go or Stop is offered. */
    fun goStopMinimumPoints(seatCount: Int): Int = if (seatCount <= 2) 7 else 3

    /**
     * Korean Go-Stop (Hwatu) scoring combinations: Gwang (brights), Godori (three birds), the three
     * 3-ribbon sets (Hongdan, Cheongdan, Chodan), and Yeol/Tti/Pi counts.
     */
    fun evaluateGoStopYaku(capturedCards: List<Card>): List<YakuMatch> {
        val yaku = mutableListOf<YakuMatch>()
        val brights = capturedCards.filter { it.attr("tier") == "BRIGHT" }
        val animals = capturedCards.filter { it.attr("tier") == "ANIMAL" }
        val ribbons = capturedCards.filter { it.attr("tier") == "RIBBON" }
        val chaff = capturedCards.filter { it.attr("tier") == "CHAFF" }
        val subtypes = capturedCards.mapNotNull { it.attr("subtype") }.toSet()

        val hasRainBright = brights.any { it.attr("subtype") == "RAIN_MAN" }
        when {
            brights.size >= 5 -> yaku += YakuMatch("Five Brights (Ogwang)", 15)
            brights.size == 4 -> yaku += YakuMatch("Four Brights (Sagwang)", 4)
            brights.size == 3 && hasRainBright -> yaku += YakuMatch("Rainy Three Brights (Bigwang)", 2)
            brights.size == 3 -> yaku += YakuMatch("Three Brights (Samgwang)", 3)
        }
        if (setOf("WARBLER", "CUCKOO", "GEESE").all { it in subtypes }) {
            yaku += YakuMatch("Godori (Five Birds)", 5)
        }
        if (ribbons.count { it.attr("subtype") == "POETRY" } >= 3) yaku += YakuMatch("Hongdan (Red Poetry Ribbons)", 3)
        if (ribbons.count { it.attr("subtype") == "BLUE" } >= 3) yaku += YakuMatch("Cheongdan (Blue Ribbons)", 3)
        if (ribbons.count { it.rank in setOf(4, 5, 7) } >= 3) yaku += YakuMatch("Chodan (Grass Ribbons)", 3)

        // The Willow lightning card and one Paulownia card are double junk (Ssangpi).
        val junk = chaff.size + chaff.count { it.attr("subtype") == "LIGHTNING" || it.displayName == "Paulownia Chaff 1" }
        // The sake cup is an animal or two junk, whichever is better.
        val cup = "SAKE_CUP" in subtypes && maxOf(animals.size - 5, 0) + maxOf(junk - 7, 0) > maxOf(animals.size - 4, 0) + maxOf(junk - 9, 0)
        val beasts = animals.size - if (cup) 1 else 0
        val pi = junk + if (cup) 2 else 0
        if (beasts >= 5) yaku += YakuMatch("Yeol (Animals)", beasts - 4)
        if (ribbons.size >= 5) yaku += YakuMatch("Tti (Ribbons)", 1 + (ribbons.size - 5))
        if (pi >= 10) yaku += YakuMatch("Pi (Junk)", pi - 9)
        return yaku
    }

    /** Tablanette numeric values: J=12, Q=13, K=14, and an Ace counts as 1 or 11. */
    fun tablanetteCaptureValues(card: Card): List<Int> = when (card.rank) {
        14, 1 -> listOf(1, 11)
        11 -> listOf(12)
        12 -> listOf(13)
        13 -> listOf(14)
        else -> listOf(card.rank)
    }

    /** Royal Casino numeric values: J=11, Q=12, K=13, and an Ace counts as 1 or 14. */
    fun royalCasinoCaptureValues(card: Card): List<Int> = when (card.rank) {
        14, 1 -> listOf(1, 14)
        else -> listOf(card.rank)
    }

    /**
     * Finds every table subset (a single card or a sum) equal to one of [playedCard]'s values, where each
     * card may count as any of the values [valuesOf] gives it.
     */
    fun findValuedCaptureOptions(playedCard: Card, tablePool: List<Card>, valuesOf: (Card) -> List<Int>): List<List<Card>> {
        val found = LinkedHashMap<Set<Int>, List<Card>>()
        for (target in valuesOf(playedCard).distinct()) {
            fun backtrack(startIdx: Int, remaining: Int, acc: MutableList<Card>) {
                if (remaining == 0 && acc.isNotEmpty()) {
                    found.getOrPut(acc.map { it.id }.toSet()) { acc.toList() }
                    return
                }
                if (remaining <= 0) return
                for (i in startIdx until tablePool.size) {
                    val c = tablePool[i]
                    for (v in valuesOf(c).distinct()) {
                        if (v <= remaining) {
                            acc += c
                            backtrack(i + 1, remaining - v, acc)
                            acc.removeAt(acc.size - 1)
                        }
                    }
                }
            }
            backtrack(0, target, mutableListOf())
        }
        return found.values.toList()
    }

    /**
     * Finds valid Scopa capture subsets on the table for [playedCard] (exact rank match takes priority over sums).
     */
    fun findScopaCaptureOptions(playedCard: Card, tablePool: List<Card>): List<List<Card>> {
        val exact = tablePool.filter { it.rank == playedCard.rank }.map { listOf(it) }
        if (exact.isNotEmpty()) return exact

        val sums = mutableListOf<List<Card>>()
        fun backtrack(startIdx: Int, remaining: Int, acc: MutableList<Card>) {
            if (remaining == 0 && acc.size >= 2) {
                sums += acc.toList()
                return
            }
            if (remaining <= 0 || startIdx >= tablePool.size) return
            for (i in startIdx until tablePool.size) {
                val c = tablePool[i]
                if (c.rank <= remaining) {
                    acc += c
                    backtrack(i + 1, remaining - c.rank, acc)
                    acc.removeAt(acc.size - 1)
                }
            }
        }
        backtrack(0, playedCard.rank, mutableListOf())
        return sums
    }

    /**
     * Casino (Cassino): validates building a table pile to [targetRank] using [handCard] + [tableCards],
     * requiring the player to hold another card of [targetRank] in hand to capture it on a future turn.
     */
    fun canCasinoBuild(handCard: Card, tableCards: List<Card>, remainingHand: List<Card>, targetRank: Int): Boolean {
        if (tableCards.isEmpty() || targetRank !in 2..10) return false
        val sum = handCard.rank + tableCards.sumOf { it.rank }
        return sum == targetRank && remainingHand.any { it.id != handCard.id && it.rank == targetRank }
    }

    /**
     * Basra (Middle East): Jacks and the 7 of Diamonds sweep the entire table pool!
     */
    fun isBasraUniversalSweeper(card: Card): Boolean =
        card.rank == 11 || (card.suit == "DIAMONDS" && card.rank == 7)

    /**
     * Escoba (Spain / Latin America): finds every subset of table cards that sums with [playedCard] to exact 15!
     */
    fun findEscobaSum15Captures(playedCard: Card, tablePool: List<Card>): List<List<Card>> {
        val needed = 15 - playedCard.rank
        if (needed <= 0) return emptyList()
        val res = mutableListOf<List<Card>>()
        fun dfs(startIdx: Int, rem: Int, acc: MutableList<Card>) {
            if (rem == 0 && acc.isNotEmpty()) {
                res += acc.toList()
                return
            }
            if (rem <= 0 || startIdx >= tablePool.size) return
            for (i in startIdx until tablePool.size) {
                val c = tablePool[i]
                if (c.rank <= rem) {
                    acc += c
                    dfs(i + 1, rem - c.rank, acc)
                    acc.removeAt(acc.size - 1)
                }
            }
        }
        dfs(0, needed, mutableListOf())
        return res
    }

    /**
     * Returns every distinct legal table-capture subset for playing [handCard] in the current [state].
     * Returns an empty list when no capture is possible or the capture is automatic/deterministic
     * (such as Pişti, Basra sweepers, Ace sweeps, Ronda chains, or Hanafuda 3-of-a-month sweeps).
     */
    fun legalCaptureOptions(state: FishingDealState, seatIndex: Int, handCard: Card): List<List<Card>> {
        val pool = state.tablePool
        if (pool.isEmpty()) return emptyList()
        val isHanafuda = state.ruleset.deckSystemId == DeckSystemIds.HANAFUDA_48
        if (isHanafuda) {
            val handMatches = pool.filter { it.rank == handCard.rank }
            return when {
                handMatches.size >= 3 -> listOf(handMatches)
                handMatches.isNotEmpty() -> handMatches.map { listOf(it) }
                else -> emptyList()
            }
        }
        val presetId = state.ruleset.presetId
        val targetSum = state.ruleset.intRule("captureTargetSum", 0)
        val aceSweeps = state.ruleset.boolRule("aceSweepsTable", false)
        if (presetId == "pisti") return emptyList()
        if (presetId == "basra" && isBasraUniversalSweeper(handCard)) return emptyList()
        if (aceSweeps && (handCard.rank == 1 || handCard.rank == 14)) return emptyList()
        if (presetId == "ronda") return emptyList()
        if (presetId == "casita-robada") {
            val hasRivalBundle = state.ruleset.boolRule("stealOpponentBundle", true) &&
                (1 until state.seatCount).any { off ->
                    val other = (seatIndex + off) % state.seatCount
                    state.captured[other]?.lastOrNull()?.rank == handCard.rank
                }
            if (hasRivalBundle) return emptyList()
            return pool.filter { it.rank == handCard.rank }.map { listOf(it) }
        }
        if (handCard.suit == "JOKER" &&
            ((presetId == "elewenjewe" && state.ruleset.boolRule("ipalemoJokerSweep", true)) ||
                (presetId == "zwickern" && state.ruleset.boolRule("jokersWildCapture", true)))
        ) {
            return if (presetId == "elewenjewe") listOf(pool.toList()) else pool.map { listOf(it) }
        }
        val raw = when {
            presetId == "escoba" || targetSum == 15 -> findEscobaSum15Captures(handCard, pool)
            presetId == "pasur" || targetSum == 11 -> findPasurCaptures(handCard, pool)
            presetId == "tablanette" -> findValuedCaptureOptions(handCard, pool, ::tablanetteCaptureValues)
            presetId == "royal-casino" -> findValuedCaptureOptions(handCard, pool, ::royalCasinoCaptureValues)
            presetId == "totit" && state.turnsTaken < state.seatCount ->
                pool.filter { it.rank == handCard.rank && it.suit == handCard.suit }.map { listOf(it) }
            else -> findScopaCaptureOptions(handCard, pool)
        }
        val unique = LinkedHashMap<Set<Int>, List<Card>>()
        for (opt in raw) {
            unique.getOrPut(opt.map { it.id }.toSet()) { opt }
        }
        return unique.values.toList()
    }

    fun playTurn(
        state: FishingDealState,
        seatIndex: Int,
        handCard: Card,
        chosenTableCapture: List<Card> = emptyList()
    ): FishingDealState {
        require(!state.isDealComplete) { "Deal is already complete" }
        require(state.awaitingKoiKoiDecisionForSeat == null) { "Must resolve Koi-Koi decision first" }
        require(seatIndex == state.activeSeatIndex) { "Not Seat $seatIndex's turn" }
        val hand = state.hands.getValue(seatIndex)
        require(handCard in hand) { "Card ${handCard.code} not in Seat $seatIndex hand" }

        val updatedHands = state.hands.toMutableMap()
        updatedHands[seatIndex] = hand - handCard
        val pool = state.tablePool.toMutableList()
        val captured = state.captured.toMutableMap()
        val seatCaptured = captured.getValue(seatIndex).toMutableList()
        val sweeps = state.sweeps.toMutableMap()
        var stock = state.stock
        var lastCapturer = state.lastCapturerSeat

        val isHanafuda = state.ruleset.deckSystemId == DeckSystemIds.HANAFUDA_48
        if (isHanafuda) {
            // Step 1: match handCard by month against table pool (3 matching cards on table -> capture ALL 3!)
            val handMatches = pool.filter { it.rank == handCard.rank }
            if (handMatches.size >= 3) {
                pool.removeAll(handMatches.toSet())
                seatCaptured += handCard
                seatCaptured.addAll(handMatches)
                lastCapturer = seatIndex
            } else if (handMatches.isNotEmpty()) {
                val target = if (chosenTableCapture.size == 1 && chosenTableCapture.first() in handMatches) {
                    chosenTableCapture.first()
                } else {
                    handMatches.first()
                }
                pool.remove(target)
                seatCaptured += handCard
                seatCaptured += target
                lastCapturer = seatIndex
            } else {
                pool += handCard
            }
            // Step 2: flip top card from stock and match by month (3 matching -> capture all 3!)
            if (stock.isNotEmpty()) {
                val flipped = stock.first()
                stock = stock.drop(1)
                val flipMatches = pool.filter { it.rank == flipped.rank }
                if (flipMatches.size >= 3) {
                    pool.removeAll(flipMatches.toSet())
                    seatCaptured += flipped
                    seatCaptured.addAll(flipMatches)
                    lastCapturer = seatIndex
                } else if (flipMatches.isNotEmpty()) {
                    val target = flipMatches.first()
                    pool.remove(target)
                    seatCaptured += flipped
                    seatCaptured += target
                    lastCapturer = seatIndex
                } else {
                    pool += flipped
                }
            }
            captured[seatIndex] = seatCaptured
            val isSakura = state.ruleset.presetId == "sakura-hanafuda"
            val isGoStop = state.ruleset.presetId == "go-stop-hwatu"
            val yakuPts = if (isGoStop) {
                evaluateGoStopYaku(seatCaptured).sumOf { it.points }
            } else {
                evaluateHanafudaYaku(seatCaptured, state.ruleset).sumOf { it.points }
            }
            val prevPts = state.lastYakuPoints.getValue(seatIndex)
            val updatedYakuPts = state.lastYakuPoints + (seatIndex to yakuPts)
            // Go-Stop only offers Go/Stop (or a win) once the seat reaches the table's minimum score.
            val reachedMinimum = !isGoStop || yakuPts >= goStopMinimumPoints(state.seatCount)

            // Sakura plays all cards without early Koi-Koi stop; Koi-Koi / Go-Stop offer push-your-luck stop
            val canKoiKoi = !isSakura && reachedMinimum && yakuPts > prevPts && updatedHands.getValue(seatIndex).isNotEmpty()
            val autoWin = !isSakura && reachedMinimum && yakuPts > prevPts && !canKoiKoi
            return state.copy(
                hands = updatedHands,
                tablePool = pool,
                stock = stock,
                captured = captured,
                lastYakuPoints = updatedYakuPts,
                lastCapturerSeat = lastCapturer,
                awaitingKoiKoiDecisionForSeat = if (canKoiKoi) seatIndex else null,
                dealEndedBySeat = if (autoWin) seatIndex else null,
                turnsTaken = state.turnsTaken + 1,
                activeSeatIndex = if (canKoiKoi || autoWin) seatIndex else (seatIndex + 1) % state.seatCount
            )
        } else {
            val presetId = state.ruleset.presetId
            val targetSum = state.ruleset.intRule("captureTargetSum", 0)
            val aceSweeps = state.ruleset.boolRule("aceSweepsTable", false)
            // Variant-authentic capture rules: Pisti, Basra, Scopa d'Assi, Ronda, Escoba (sum=15), Pasur (sum=11), or Scopa
            if (presetId == "pisti") {
                val pistiPts = evaluatePistiCapture(handCard, pool)
                if (pistiPts > 0) {
                    seatCaptured += handCard
                    seatCaptured.addAll(pool)
                    pool.clear()
                    lastCapturer = seatIndex
                    if (pistiPts >= 10) {
                        sweeps[seatIndex] = sweeps.getValue(seatIndex) + pistiPts
                    }
                } else {
                    pool += handCard
                }
            } else if (presetId == "basra" && isBasraUniversalSweeper(handCard) && pool.isNotEmpty()) {
                // Jack Basra: a Jack taking a lone Jack scores its own bonus (ordinary Jack sweeps do not).
                val jackBasra = handCard.rank == 11 && pool.size == 1 && pool.first().rank == 11
                // 7♦ taking a lone 7 is an ordinary Basra, exactly as any 7 matching that card would be.
                val sevenBasra = handCard.rank == 7 && pool.size == 1 && pool.first().rank == 7
                val lastPlay = updatedHands.values.all { it.isEmpty() } && stock.isEmpty()
                if (jackBasra && !lastPlay) {
                    sweeps[seatIndex] = sweeps.getValue(seatIndex) + state.ruleset.intRule("jackBasraBonus", 20)
                } else if (sevenBasra && !lastPlay) {
                    sweeps[seatIndex] = sweeps.getValue(seatIndex) + state.ruleset.intRule("scopaSweepBonus", 1)
                }
                seatCaptured += handCard
                seatCaptured.addAll(pool)
                pool.clear()
                lastCapturer = seatIndex
            } else if (aceSweeps && (handCard.rank == 1 || handCard.rank == 14)) {
                if (pool.isNotEmpty()) {
                    val soleAce = pool.size == 1 && (pool.first().rank == 1 || pool.first().rank == 14)
                    seatCaptured += handCard
                    seatCaptured.addAll(pool)
                    pool.clear()
                    lastCapturer = seatIndex
                    if (soleAce && !(updatedHands.values.all { it.isEmpty() } && stock.isEmpty())) {
                        sweeps[seatIndex] = sweeps.getValue(seatIndex) + state.ruleset.intRule("scopaSweepBonus", 1)
                    }
                } else {
                    pool += handCard
                }
            } else if (presetId == "ronda") {
                val match = pool.firstOrNull { it.rank == handCard.rank }
                if (match != null) {
                    val taken = mutableListOf(match)
                    var nextRank = handCard.rank + 1
                    while (true) {
                        val chain = pool.firstOrNull { it.rank == nextRank && it !in taken } ?: break
                        taken += chain
                        nextRank++
                    }
                    pool.removeAll(taken.toSet())
                    seatCaptured += handCard
                    seatCaptured.addAll(taken)
                    lastCapturer = seatIndex
                    if (pool.isEmpty() && !(updatedHands.values.all { it.isEmpty() } && stock.isEmpty())) {
                        sweeps[seatIndex] = sweeps.getValue(seatIndex) + state.ruleset.intRule("scopaSweepBonus", 1)
                    }
                } else {
                    pool += handCard
                }
            } else if (presetId == "casita-robada") {
                // Stealing Bundles: match a center card, or the top card of a rival's bundle to take that whole bundle.
                val wantsCenter = chosenTableCapture.isNotEmpty() &&
                    chosenTableCapture.all { it in pool && it.rank == handCard.rank }
                val rivalSeat = if (state.ruleset.boolRule("stealOpponentBundle", true)) {
                    (1 until state.seatCount).map { (seatIndex + it) % state.seatCount }
                        .firstOrNull { captured.getValue(it).lastOrNull()?.rank == handCard.rank }
                } else {
                    null
                }
                val centerMatch = pool.firstOrNull { it.rank == handCard.rank }
                when {
                    rivalSeat != null && !wantsCenter -> {
                        seatCaptured.addAll(captured.getValue(rivalSeat))
                        captured[rivalSeat] = emptyList()
                        seatCaptured += handCard
                        lastCapturer = seatIndex
                    }
                    centerMatch != null -> {
                        val taken = if (wantsCenter) chosenTableCapture.distinct() else listOf(centerMatch)
                        pool.removeAll(taken.toSet())
                        seatCaptured.addAll(taken)
                        seatCaptured += handCard
                        lastCapturer = seatIndex
                    }
                    else -> pool += handCard
                }
            } else if (handCard.suit == "JOKER" && pool.isNotEmpty() &&
                ((presetId == "elewenjewe" && state.ruleset.boolRule("ipalemoJokerSweep", true)) ||
                    (presetId == "zwickern" && state.ruleset.boolRule("jokersWildCapture", true)))
            ) {
                // Eléwénjewé "Ipalemo": a Joker sweeps the whole table. Zwickern: a wild Joker takes any one table card.
                val taken = if (presetId == "elewenjewe") {
                    pool.toList()
                } else {
                    listOf(chosenTableCapture.singleOrNull()?.takeIf { it in pool } ?: pool.maxBy { it.rank })
                }
                pool.removeAll(taken.toSet())
                seatCaptured += handCard
                seatCaptured.addAll(taken)
                lastCapturer = seatIndex
                if (pool.isEmpty() && !(updatedHands.values.all { it.isEmpty() } && stock.isEmpty())) {
                    sweeps[seatIndex] = sweeps.getValue(seatIndex) + state.ruleset.intRule("scopaSweepBonus", 1)
                }
            } else {
                val options = when {
                    presetId == "escoba" || targetSum == 15 -> findEscobaSum15Captures(handCard, pool)
                    presetId == "pasur" || targetSum == 11 -> findPasurCaptures(handCard, pool)
                    presetId == "tablanette" -> findValuedCaptureOptions(handCard, pool, ::tablanetteCaptureValues)
                    presetId == "royal-casino" -> findValuedCaptureOptions(handCard, pool, ::royalCasinoCaptureValues)
                    // Totit's opening round: only an identical (rank and suit) card may be captured.
                    presetId == "totit" && state.turnsTaken < state.seatCount ->
                        pool.filter { it.rank == handCard.rank && it.suit == handCard.suit }.map { listOf(it) }
                    else -> findScopaCaptureOptions(handCard, pool)
                }
                if (options.isNotEmpty()) {
                    // Move the cards of the validated option itself, so a selection that repeats a
                    // card ID cannot duplicate it into the captured pile.
                    val chosen = options.firstOrNull {
                        chosenTableCapture.isNotEmpty() && it.size == chosenTableCapture.size && it.toSet() == chosenTableCapture.toSet()
                    } ?: options.maxBy { it.size }
                    pool.removeAll(chosen.toSet())
                    seatCaptured += handCard
                    seatCaptured.addAll(chosen)
                    lastCapturer = seatIndex
                    // Cuarenta Caída: capturing the card the previous player just trailed.
                    val trailed = state.lastTrailedCard
                    if (presetId == "cuarenta-ecuador" && trailed != null && trailed in chosen) {
                        sweeps[seatIndex] = sweeps.getValue(seatIndex) + state.ruleset.intRule("caidaBonus", 2)
                    }
                    if (pool.isEmpty() && !(updatedHands.values.all { it.isEmpty() } && stock.isEmpty())) {
                        sweeps[seatIndex] = sweeps.getValue(seatIndex) + state.ruleset.intRule("scopaSweepBonus", 1)
                    }
                } else {
                    pool += handCard
                }
            }
            captured[seatIndex] = seatCaptured
            val trailedCard = handCard.takeIf { it in pool }

            // Deal next wave evenly across all seats when all hands empty and stock remains
            if (updatedHands.values.all { it.isEmpty() } && stock.isNotEmpty()) {
                val perWave = state.ruleset.intRule("initialHandSize", 3).coerceAtLeast(1)
                val evenPerSeat = minOf(perWave, stock.size / state.seatCount)
                if (evenPerSeat > 0) {
                    var cursor = 0
                    for (s in 0 until state.seatCount) {
                        val end = cursor + evenPerSeat
                        updatedHands[s] = stock.subList(cursor, end).toMutableList()
                        cursor = end
                        val declared = handDeclarationPoints(state.ruleset, updatedHands.getValue(s))
                        if (declared > 0) sweeps[s] = sweeps.getValue(s) + declared
                    }
                    stock = stock.drop(cursor)
                } else {
                    // Fewer leftover cards than seats (e.g. non-divisible deck swap): sweep them cleanly
                    if (lastCapturer != null) {
                        captured[lastCapturer] = captured.getValue(lastCapturer) + stock
                    } else {
                        pool.addAll(stock)
                    }
                    stock = emptyList()
                }
            }

            // Remaining table cards at Deal end go to last capturer
            if (updatedHands.values.all { it.isEmpty() } && stock.isEmpty() && pool.isNotEmpty() && lastCapturer != null) {
                captured[lastCapturer] = captured.getValue(lastCapturer) + pool
                pool.clear()
            }

            val nextSeat = (1..state.seatCount)
                .map { (seatIndex + it) % state.seatCount }
                .firstOrNull { updatedHands[it].orEmpty().isNotEmpty() }
                ?: ((seatIndex + 1) % state.seatCount)

            return state.copy(
                hands = updatedHands,
                tablePool = pool,
                stock = stock,
                captured = captured,
                sweeps = sweeps,
                lastCapturerSeat = lastCapturer,
                activeSeatIndex = nextSeat,
                turnsTaken = state.turnsTaken + 1,
                lastTrailedCard = trailedCard
            )
        }
    }

    fun decideKoiKoi(state: FishingDealState, seatIndex: Int, continuePlaying: Boolean): FishingDealState {
        require(state.awaitingKoiKoiDecisionForSeat == seatIndex) { "No Koi-Koi decision pending for Seat $seatIndex" }
        return if (continuePlaying) {
            val updatedCalls = state.koiKoiCalls + (seatIndex to (state.koiKoiCalls.getValue(seatIndex) + 1))
            state.copy(
                koiKoiCalls = updatedCalls,
                awaitingKoiKoiDecisionForSeat = null,
                activeSeatIndex = (seatIndex + 1) % state.seatCount
            )
        } else {
            state.copy(
                awaitingKoiKoiDecisionForSeat = null,
                dealEndedBySeat = seatIndex
            )
        }
    }

    private fun primieraValue(rank: Int): Int = when (rank) {
        7 -> 21
        6 -> 18
        1, 14 -> 16
        5 -> 15
        4 -> 14
        3 -> 13
        2 -> 12
        else -> 10
    }

    private fun scoreSakuraSeat(capturedCards: List<Card>): Int {
        var pts = 0
        for (c in capturedCards) {
            pts += when (c.attr("tier")) {
                "BRIGHT" -> 20
                "ANIMAL" -> 10
                "RIBBON" -> 5
                else -> 0
            }
        }
        val subtypes = capturedCards.mapNotNull { it.attr("subtype") }.toSet()
        val ribbons = capturedCards.filter { it.attr("tier") == "RIBBON" }
        val brights = capturedCards.filter { it.attr("tier") == "BRIGHT" }
        if (ribbons.count { it.attr("subtype") == "POETRY" } >= 3) pts += 50
        if (ribbons.count { it.attr("subtype") == "BLUE" } >= 3) pts += 50
        if (setOf("BOAR", "DEER", "BUTTERFLIES").all { it in subtypes }) pts += 50
        if (brights.size >= 3) pts += 50
        return pts
    }

    fun scoreDeal(state: FishingDealState): Map<Int, Int> {
        val isHanafuda = state.ruleset.deckSystemId == DeckSystemIds.HANAFUDA_48
        if (isHanafuda) {
            if (state.ruleset.presetId == "sakura-hanafuda") {
                return (0 until state.seatCount).associateWith { seat ->
                    scoreSakuraSeat(state.captured[seat].orEmpty())
                }
            }
            val winner = state.dealEndedBySeat ?: return (0 until state.seatCount).associateWith { 0 }
            val isGoStop = state.ruleset.presetId == "go-stop-hwatu"
            var pts = if (isGoStop) {
                evaluateGoStopYaku(state.captured.getValue(winner)).sumOf { it.points }
            } else {
                evaluateHanafudaYaku(state.captured.getValue(winner), state.ruleset).sumOf { it.points }
            }
            // Koi-Koi's 7+ doubling; Go-Stop uses its own Go multipliers instead.
            if (!isGoStop && state.ruleset.boolRule("doubleAtSevenPoints", true) && pts >= 7) {
                pts *= 2
            }
            // Go-Stop: the winner's own Go calls add +1 each for the first two, then double per Go from the third.
            if (isGoStop) {
                val winnerGos = state.koiKoiCalls[winner] ?: 0
                pts += minOf(winnerGos, 2)
                if (winnerGos >= 3) pts *= 1 shl (winnerGos - 2).coerceAtMost(10)
            }
            // Opponent called Koi-Koi and got caught -> 2× multiplier!
            val opponentCalledKoiKoi = state.koiKoiCalls.any { (seat, count) -> seat != winner && count > 0 }
            if (opponentCalledKoiKoi) pts *= 2
            return (0 until state.seatCount).associateWith { seat -> if (seat == winner) pts else 0 }
        }
        when (state.ruleset.presetId) {
            // Eléwénjewé scores 1 per captured card; Stealing Bundles is won by the largest bundle.
            "elewenjewe", "casita-robada" ->
                return (0 until state.seatCount).associateWith { state.captured[it].orEmpty().size }
            // Totit: 1 point per identical (rank and suit) pair in the captured pile.
            "totit" -> return (0 until state.seatCount).associateWith { seat ->
                state.captured[seat].orEmpty().groupingBy { it.rank to it.suit }.eachCount().values.sumOf { it / 2 }
            }
        }
        if (state.ruleset.deckSystemId == DeckSystemIds.LATIN_40 || state.ruleset.deckSystemId == DeckSystemIds.LATIN_48) {
            // Authentic Latin Scopa / Escoba scoring: Sweeps + Most Cards (1) + Most Coins (1) + Settebello 7 Coins (1) + Primiera/Most Sevens (1)
            val scores = (0 until state.seatCount).associateWith { state.sweeps.getValue(it) }.toMutableMap()
            val cardCounts = state.captured.mapValues { it.value.size }
            if (state.ruleset.presetId == "ronda") {
                // Ronda scores Missa sweeps plus 1 point for every captured card above 20, not Scopa categories.
                for ((seat, count) in cardCounts) scores[seat] = scores.getValue(seat) + maxOf(0, count - 20)
                return scores
            }
            // Scopone partners pool their captures for every majority; the team's point goes to seat 0 or 1.
            val teamPiles = if (state.ruleset.presetId == "scopone" && state.seatCount == 4) {
                mapOf(
                    0 to state.captured[0].orEmpty() + state.captured[2].orEmpty(),
                    1 to state.captured[1].orEmpty() + state.captured[3].orEmpty()
                )
            } else {
                state.captured
            }
            val pileCounts = teamPiles.mapValues { it.value.size }
            val maxCards = pileCounts.values.maxOrNull() ?: 0
            if (pileCounts.values.count { it == maxCards } == 1) {
                val w = pileCounts.entries.first { it.value == maxCards }.key
                scores[w] = scores.getValue(w) + 1
            }
            val coinCounts = teamPiles.mapValues { (_, list) -> list.count { it.suit == "COINS" } }
            val maxCoins = coinCounts.values.maxOrNull() ?: 0
            if (coinCounts.values.count { it == maxCoins } == 1) {
                val w = coinCounts.entries.first { it.value == maxCoins }.key
                scores[w] = scores.getValue(w) + 1
            }
            for ((seat, list) in state.captured) {
                if (list.any { it.suit == "COINS" && it.rank == 7 }) {
                    scores[seat] = scores.getValue(seat) + 1 // Settebello
                }
            }
            if (state.ruleset.presetId == "escoba" || state.ruleset.presetId == "chkobba-tunisian") {
                // Escoba and Chkobba (Bermila) score Most Sevens instead of Primiera.
                val sevenCounts = state.captured.mapValues { (_, list) -> list.count { it.rank == 7 } }
                val maxSevens = sevenCounts.values.maxOrNull() ?: 0
                if (maxSevens > 0 && sevenCounts.values.count { it == maxSevens } == 1) {
                    val w = sevenCounts.entries.first { it.value == maxSevens }.key
                    scores[w] = scores.getValue(w) + 1
                }
            } else {
                // Primiera: requires >= 1 card in each of the 4 Latin suits; highest sum of best card per suit wins +1
                val latinSuits = listOf("COINS", "CUPS", "SWORDS", "BATONS")
                val primieraScores = teamPiles.mapValues { (_, list) ->
                    val bySuit = list.groupBy { it.suit }
                    if (latinSuits.all { bySuit[it]?.isNotEmpty() == true }) {
                        latinSuits.sumOf { s -> bySuit.getValue(s).maxOf { primieraValue(it.rank) } }
                    } else -1
                }
                val maxPrim = primieraScores.values.maxOrNull() ?: -1
                if (maxPrim > 0 && primieraScores.values.count { it == maxPrim } == 1) {
                    val w = primieraScores.entries.first { it.value == maxPrim }.key
                    scores[w] = scores.getValue(w) + 1
                }
            }
            return scores
        } else {
            // French-52 Fishing games (Casino, Basra, Pasur, Pişti): Sweeps/Pişti + Most Cards + Most Spades/7+ Clubs + Bonus Cards
            val scores = (0 until state.seatCount).associateWith { state.sweeps.getValue(it) }.toMutableMap()
            val isPisti = state.ruleset.presetId == "pisti"
            val isPasur = state.ruleset.presetId == "pasur"
            val isTablanette = state.ruleset.presetId == "tablanette"
            if (!isPasur) {
                val cardCounts = state.captured.mapValues { it.value.size }
                val maxCards = cardCounts.values.maxOrNull() ?: 0
                if (cardCounts.values.count { it == maxCards } == 1) {
                    val w = cardCounts.entries.first { it.value == maxCards }.key
                    // Basra awards 30 for the card majority; Casino and Pişti award 3.
                    scores[w] = scores.getValue(w) + if (state.ruleset.presetId == "basra") 30 else 3
                }
            }
            if (isPasur) {
                val clubCounts = state.captured.mapValues { (_, list) -> list.count { it.suit == "CLUBS" } }
                val maxClubs = clubCounts.values.maxOrNull() ?: 0
                if (maxClubs >= 7 && clubCounts.values.count { it == maxClubs } == 1) {
                    val w = clubCounts.entries.first { it.value == maxClubs }.key
                    scores[w] = scores.getValue(w) + 7
                }
            } else if (isTablanette) {
                // Tablanette has no spade award.
            } else if (!isPisti && state.ruleset.boolRule("spadePointEach", false)) {
                // Spade Cassino: every captured spade scores a point.
                for ((seat, list) in state.captured) {
                    scores[seat] = scores.getValue(seat) + list.count { it.suit == "SPADES" }
                }
            } else if (!isPisti) {
                val spadeCounts = state.captured.mapValues { (_, list) -> list.count { it.suit == "SPADES" } }
                val maxSpades = spadeCounts.values.maxOrNull() ?: 0
                if (maxSpades > 0 && spadeCounts.values.count { it == maxSpades } == 1) {
                    val w = spadeCounts.entries.first { it.value == maxSpades }.key
                    scores[w] = scores.getValue(w) + 1
                }
            }
            for ((seat, list) in state.captured) {
                var cardPts = 0
                for (c in list) {
                    cardPts += when {
                        isTablanette -> when {
                            c.suit == "DIAMONDS" && c.rank == 10 -> 2
                            c.suit == "CLUBS" && c.rank == 2 -> 1
                            c.rank == 1 || c.rank in 10..14 -> 1
                            else -> 0
                        }
                        c.suit == "DIAMONDS" && c.rank == 10 -> if (isPisti || isPasur) 3 else 2 // Big Casino / 10♦
                        c.suit == "CLUBS" && c.rank == 2 && (isPisti || isPasur) -> 2
                        c.suit == "SPADES" && c.rank == 2 && !isPisti && !isPasur -> 1 // Little Casino
                        c.rank == 14 || c.rank == 1 -> 1
                        (isPisti || isPasur) && c.rank == 11 -> 1
                        else -> 0
                    }
                }
                scores[seat] = scores.getValue(seat) + cardPts
            }
            return scores
        }
    }

    /**
     * Persian Pasur (Chahar-Barg): Jacks sweep all non-K/Q cards; Kings/Queens pair by rank;
     * Ace (1) through 10 capture table subsets summing with the played card to 11!
     */
    fun findPasurCaptures(played: Card, tablePool: List<Card>): List<List<Card>> {
        if (played.rank == 11) {
            val sweepable = tablePool.filter { it.rank !in setOf(12, 13) }
            return if (sweepable.isNotEmpty()) listOf(sweepable) else emptyList()
        }
        if (played.rank == 12 || played.rank == 13) {
            return tablePool.filter { it.rank == played.rank }.map { listOf(it) }
        }
        val playedVal = if (played.rank == 14) 1 else played.rank
        val needed = 11 - playedVal
        val numericPool = tablePool.filter { it.rank !in setOf(11, 12, 13) }
        val results = mutableListOf<List<Card>>()
        fun backtrack(idx: Int, remaining: Int, acc: MutableList<Card>) {
            if (remaining == 0 && acc.isNotEmpty()) {
                results += acc.toList()
                return
            }
            if (remaining < 0 || idx >= numericPool.size) return
            val c = numericPool[idx]
            val v = if (c.rank == 14) 1 else c.rank
            acc += c
            backtrack(idx + 1, remaining - v, acc)
            acc.removeAt(acc.lastIndex)
            backtrack(idx + 1, remaining, acc)
        }
        backtrack(0, needed, mutableListOf())
        return results
    }

    /**
     * Turkish Pişti: matching the single card on the table scores a 10-pt Pişti (20 pts for Double-Jack Pişti!).
     * Returns bonus/capture code: 20 = Double-Jack Pişti, 10 = Pişti, 1 = normal match or Jack sweep, 0 = no capture.
     */
    fun evaluatePistiCapture(played: Card, tablePile: List<Card>): Int {
        if (tablePile.isEmpty()) return 0
        val top = tablePile.last()
        if (tablePile.size == 1 && played.rank == top.rank) {
            return if (played.rank == 11) 20 else 10
        }
        if (played.rank == top.rank || played.rank == 11) return 1
        return 0
    }
}

class FishingAiPlayer(private val tier: Int, private val rng: Random = Random.Default) {
    fun chooseCard(state: FishingDealState, seatIndex: Int): Card {
        val hand = state.hands.getValue(seatIndex)
        require(hand.isNotEmpty())
        if (tier <= 2) return hand[rng.nextInt(hand.size)]

        val isHanafuda = state.ruleset.deckSystemId == DeckSystemIds.HANAFUDA_48
        if (isHanafuda) {
            // Prefer matching a Bright/Animal/Ribbon on the table
            val capturing = hand.filter { card -> state.tablePool.any { it.rank == card.rank } }
            if (capturing.isNotEmpty()) {
                return capturing.maxBy { card ->
                    val tierBonus = when (state.tablePool.first { it.rank == card.rank }.attr("tier")) {
                        "BRIGHT" -> 4
                        "ANIMAL" -> 3
                        "RIBBON" -> 2
                        else -> 1
                    }
                    tierBonus
                }
            }
            return hand.first()
        } else {
            // Scopa: prefer a Sweep, then capturing 7 of Coins, then capturing the most cards
            val sweepCard = hand.firstOrNull { card ->
                FishingEngine.findScopaCaptureOptions(card, state.tablePool).any { it.size == state.tablePool.size }
            }
            if (sweepCard != null) return sweepCard
            val capturing = hand.filter { FishingEngine.findScopaCaptureOptions(it, state.tablePool).isNotEmpty() }
            return capturing.maxByOrNull { c ->
                FishingEngine.findScopaCaptureOptions(c, state.tablePool).maxOf { it.size }
            } ?: hand.minBy { it.rank }
        }
    }

    fun shouldCallKoiKoi(state: FishingDealState, seatIndex: Int): Boolean {
        val currentPts = state.lastYakuPoints.getValue(seatIndex)
        val remaining = state.hands.getValue(seatIndex).size
        return tier >= 5 && currentPts <= 3 && remaining >= 3
    }
}

object FishingFamily : GameFamilyEngine {
    override val familyId: String = FishingEngine.FAMILY_ID
    override val displayName: String = "Fishing & Capturing"
    override val description: String = "Match cards against a face-up table pool to capture scoring sets across Hanafuda 48, Latin 40, and 52-card decks."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("viewingYakuEnabled", "Moon & Cherry Viewing Yaku", "Enable 5-pt Hanami-zake and Tsukimi-zake in Koi-Koi.", "true", listOf("true", "false")),
        HouseRuleSpec("doubleAtSevenPoints", "7+ Points Double", "Double Koi-Koi Deal score when base Yaku reaches 7+ points.", "true", listOf("true", "false")),
        HouseRuleSpec("scopaSweepBonus", "Scopa Sweep Bonus", "Points awarded for clearing the entire table pool in Scopa.", "1", listOf("1", "2"))
    )

    private val turnBasedModes = setOf(
        PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P
    )

    override val presets: List<PresetMetadata> = listOf(
        PresetMetadata(
            id = "hanafuda-koi-koi",
            familyId = familyId,
            displayName = "Hanafuda Koi-Koi",
            summary = "Iconic Japanese 48-card flower-deck fishing game with Yaku sets and push-your-luck Koi-Koi doubling.",
            minPlayers = 2,
            maxPlayers = 2,
            recommendedPlayers = setOf(2),
            playTempo = PlayTempo.TURN_BASED,
            supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset(
                id = "preset-koi-koi",
                familyId = familyId,
                presetId = "hanafuda-koi-koi",
                displayName = "Hanafuda Koi-Koi",
                deckSystemId = DeckSystemIds.HANAFUDA_48,
                houseRules = mapOf(
                    "viewingYakuEnabled" to "true",
                    "doubleAtSevenPoints" to "true"
                )
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.HANAFUDA_48),
                CatalogFacets.REGION to setOf("East Asia"),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Push-Your-Luck", "Melding"),
                CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
                CatalogFacets.COMPLEXITY to setOf("Medium"),
                CatalogFacets.SKILL_LUCK to setOf("Balanced"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "One-Handed Friendly"),
                CatalogFacets.RELATED_GAMES to setOf("scopa")
            ),
            quickRules = QuickRules(
                objective = "Capture flower cards by matching Months to form Yaku, then decide whether to Stop or call Koi-Koi!",
                turnFlow = "Play 1 card from Hand to match a Month on the table, then flip 1 card from the stock to match again.",
                scoringSummary = "Brights (5–10 pts), Inoshikachō (5), Ribbons/Viewing (5), Animals/Ribbons/Chaff; 7+ pts doubles."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "scopa",
            familyId = familyId,
            displayName = "Scopa",
            summary = "Classic Italian 40-card Latin-deck sum-capturing game featuring table Sweeps and the Settebello.",
            minPlayers = 2,
            maxPlayers = 4,
            recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED,
            supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset(
                id = "preset-scopa",
                familyId = familyId,
                presetId = "scopa",
                displayName = "Scopa",
                deckSystemId = DeckSystemIds.LATIN_40,
                houseRules = mapOf("scopaSweepBonus" to "1")
            ),
            tags = mapOf(
                CatalogFacets.FAMILY to setOf(familyId),
                CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"),
                CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40),
                CatalogFacets.REGION to setOf("Mediterranean"),
                CatalogFacets.TEMPO to setOf("Turn-Based"),
                CatalogFacets.MECHANICS to setOf("Table Building"),
                CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"),
                CatalogFacets.COMPLEXITY to setOf("Easy"),
                CatalogFacets.SKILL_LUCK to setOf("Balanced"),
                CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
                CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"),
                CatalogFacets.RELATED_GAMES to setOf("hanafuda-koi-koi", "briscola")
            ),
            quickRules = QuickRules(
                objective = "Capture cards by exact rank or summing table cards, earning Sweeps (Scopa) and category points.",
                turnFlow = "Play 1 card from Hand to capture matching rank or sum; clearing the table earns a Scopa Sweep!",
                scoringSummary = "One point each for most cards, most Coins, the 7 of Coins and the best Primiera, and one for each Scopa."
            ),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "go-stop-hwatu",
            familyId = familyId,
            displayName = "Go-Stop (Hwatu)",
            summary = "Korea's thrilling 2–3 player Hanafuda fishing game with escalating Go multipliers and Shake bonuses.",
            minPlayers = 2, maxPlayers = 3, recommendedPlayers = setOf(3),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-go-stop", familyId, "go-stop-hwatu", "Go-Stop (Hwatu)", DeckSystemIds.HANAFUDA_48, houseRules = mapOf("initialHandSize" to "7", "initialTableSize" to "6", "viewingYakuEnabled" to "false")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.HANAFUDA_48), CatalogFacets.REGION to setOf("East Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Push-Your-Luck", "Melding"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("hanafuda-koi-koi")),
            quickRules = QuickRules("Reach 3+ points (3p) or 7+ points (2p) in flower sets, then call Go to multiply or Stop to bank.", "Match a month card from Hand then flip from stock; 3rd+ Go doubles points exponentially.", "Brights, Godori (3 birds), Ribbons, and Junk (Pi) score with Go & Bak multipliers."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "scopone",
            familyId = familyId,
            displayName = "Scopone",
            summary = "Strategic 4-player 2v2 Italian Latin-40 variant where the entire deck is dealt upfront with zero luck of the draw.",
            minPlayers = 4, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-scopone", familyId, "scopone", "Scopone", DeckSystemIds.LATIN_40, houseRules = mapOf("initialHandSize" to "9", "initialTableSize" to "4", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("scopa", "briscola")),
            quickRules = QuickRules("Outscore the opposing Partnership across Sweeps, Most Cards, Most Coins, Settebello, and Primiera.", "Nine cards each are dealt at once, four lie on the table, and nothing is left to draw, so you can count every card.", "One point each for most cards, most Coins, the 7 of Coins and the best Primiera, and one for each Scopa."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "casino",
            familyId = familyId,
            displayName = "Casino (Cassino)",
            summary = "Classic 52-card fishing game introducing table Builds—stacking sums on the table to capture on your next turn.",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-casino", familyId, "casino", "Casino (Cassino)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "buildingEnabled" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Western Europe", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("scopa", "basra")),
            quickRules = QuickRules("Capture scoring cards and reach 21 points first across multiple Deals.", "Capture by rank or sum, or Build a sum pile you hold the matching rank to claim next turn.", "Most Cards (3), Big Casino 10♦ (2), Most Spades (1), Little Casino 2♠ (1), each Ace (1)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "basra",
            familyId = familyId,
            displayName = "Basra",
            summary = "Fast Middle Eastern 52-card fishing game where Jacks and 7♦ sweep the table and single-card Basras earn +10!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-basra", familyId, "basra", "Basra", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "scopaSweepBonus" to "10")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("scopa", "casino")),
            quickRules = QuickRules("Be first to 101 points with Basras, scoring cards and the larger pile.", "Match single or summed cards; Jacks and 7♦ collect every card on the table!", "Most cards 30, 10 of Diamonds 3, 2 of Clubs 2, each Ace and Jack 1, and 10 for each Basra."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "escoba", familyId = familyId, displayName = "Escoba (Broom of 15)",
            summary = "Classic Spanish & Argentine 40-card Latin fishing game where every capture must sum with table cards to exact 15!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-escoba", familyId, "escoba", "Escoba (Broom of 15)", DeckSystemIds.LATIN_40, houseRules = mapOf("captureTargetSum" to "15", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean", "Latin America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("scopa", "truco")),
            quickRules = QuickRules("Reach 15 points first by sweeping Escobas and winning Coins, Sevens, and the 7 of Coins (El Guindis).", "Play 1 card from Hand to combine with table cards summing to exactly 15.", "Escoba sweep = 1 pt; Most Cards, Most Coins, Most Sevens, and 7 of Coins = 1 pt each."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sakura-hanafuda", familyId = familyId, displayName = "Sakura (Hawaiian Hanafuda)",
            summary = "Beloved 2–4 player Hawaiian 48-card Hanafuda fishing game featuring distinct Sakura Yaku sets and direct card point values.",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 3, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-sakura", familyId, "sakura-hanafuda", "Sakura (Hawaiian Hanafuda)", DeckSystemIds.HANAFUDA_48, houseRules = mapOf("initialHandSize" to "7", "initialTableSize" to "6", "viewingYakuEnabled" to "false")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.HANAFUDA_48), CatalogFacets.REGION to setOf("North America", "East Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Melding"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("hanafuda-koi-koi", "go-stop-hwatu")),
            quickRules = QuickRules("Score the highest total from captured card point values plus 50-point Yaku bonuses!", "Match month cards from Hand and stock; play continues until all cards are played (no stop).", "Brights 20, ribbons 10 and animals 5. Each yaku you complete takes 50 points from every opponent."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "royal-casino", familyId = familyId, displayName = "Royal Casino",
            summary = "Strategic face-card-numeric Casino variant where Jacks=11, Queens=12, Kings=13, and Aces=1 or 14 unlock high-value builds!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-royal-casino", familyId, "royal-casino", "Royal Casino", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "royalNumericValues" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Global"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("casino", "scopa")),
            quickRules = QuickRules("Reach 21 points first by building and capturing Big Casino (10♦), Little Casino (2♠), Aces, Most Cards, and Most Spades.", "Build up to 14 with face cards (J=11, Q=12, K=13, A=1/14) and capture matching sums!", "Most Cards=3, Big Casino=2, Most Spades/Little Casino/each Ace=1 (11 pts/Deal)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "pasur", familyId = familyId, displayName = "Pasur (Chahar-Barg / 11s)",
            summary = "Iran's beloved 52-card fishing game capturing sums of 11, sweeping with Jacks, and chasing the 7-Clubs & 5-point Sur bonuses!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-pasur", familyId, "pasur", "Pasur (Chahar-Barg / 11s)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "captureTargetSum" to "11", "scopaSweepBonus" to "5")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("basra", "escoba", "casino")),
            quickRules = QuickRules("Reach 62 points first by capturing sums of 11, collecting 7+ Clubs, and scoring 5-point Sur sweeps!", "Pair K/Q directly, sweep non-K/Q cards with any Jack, or sum Ace(1)–10 cards to exactly 11.", "7+ Clubs = 7 pts, 10♦ = 3, 2♣ = 2, each Ace & Jack = 1 (20 pts/Deal) + 5 pts per Sur!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "ronda", familyId = familyId, displayName = "Ronda (Moroccan Fishing)",
            summary = "Morocco's iconic national 40-card Latin-deck fishing game with in-hand Ronda pairs, Tringa triples, Missa sweeps, and instant Esté chains!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-ronda", familyId, "ronda", "Ronda (Moroccan Fishing)", DeckSystemIds.LATIN_40, houseRules = mapOf("initialHandSize" to "3", "initialTableSize" to "4", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Africa", "Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("scopa", "escoba", "basra")),
            quickRules = QuickRules("Reach 41 points first by declaring Ronda/Tringa, chaining Esté captures, and sweeping Missas!", "Match a table card's rank to scoop it PLUS every consecutive higher rank on the table!", "Ronda (pair)=1, Tringa (triple)=5, Missa (sweep)=1, immediate Esté match=+1 (+5 on triple chain!), cards >20=+1 each."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "pisti", familyId = familyId, displayName = "Pişti (Turkish Fishing)",
            summary = "Turkey's fast-paced 52-card stack-capturing classic where matching a lone table card scores a 10-pt Pişti (or 20-pt Double-Jack Pişti)!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-pisti", familyId, "pisti", "Pişti (Turkish Fishing)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "scopaSweepBonus" to "10")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Middle East", "Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("basra", "pasur", "casino")),
            quickRules = QuickRules("Reach 101 points first by snagging 10-point Piştis, 10♦ (+3), 2♣ (+2), Aces, Jacks, and card majority (+3)!", "Play onto a single center pile; match the top rank (or drop any Jack) to capture the entire stack!", "Pişti = +10 (Double-Jack Pişti = +20), 10♦ = +3, 2♣ = +2, each Ace/Jack = +1, Most Cards = +3."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "scopa-d-assi", familyId = familyId, displayName = "Scopa d'Assi (Ace-Sweep Scopa)",
            summary = "Italy's lively 40-card Latin-deck Scopa variant ('Asso Piglia Tutto') where playing any Ace sweeps the entire table!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-scopa-assi", familyId, "scopa-d-assi", "Scopa d'Assi (Ace-Sweep Scopa)", DeckSystemIds.LATIN_40, houseRules = mapOf("initialHandSize" to "3", "initialTableSize" to "4", "aceSweepsTable" to "true", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("scopa", "scopone", "escoba")),
            quickRules = QuickRules("Reach 11 points first via Cards, Coins, Settebello (7 of Coins), Primera, and Scopas—using Aces as dramatic table sweepers!", "Capture matching ranks or exact sums; dropping an Ace sweeps EVERY card on the table (without scoring a bonus Scopa unless another Ace was alone).", "1 pt each for Most Cards, Most Coins, 7 of Coins, Primera, plus +1 per non-Ace Scopa sweep."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "tablanette", familyId = familyId, displayName = "Tablanette (Balkan Fishing)",
            summary = "Serbia & the Balkans' crisp 52-card fishing classic where Aces act as 1 or 11, multi-sum captures shine, and clearing the board scores a Tabla!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-tablanette", familyId, "tablanette", "Tablanette (Balkan Fishing)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "6", "initialTableSize" to "4", "aceValueOneOrEleven" to "true", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Central/Eastern Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("casino", "scopa", "pisti")),
            quickRules = QuickRules("Reach 101 points first by capturing 10s, court cards, Aces, 2♣, 10♦ (+2), Card Majority (+3), and Table Sweeps (Tablas)!", "6 cards dealt per wave; capture any single card or sum equal to your card (J=12, Q=13, K=14, A=1 or 11).", "10♦ = +2, all other 10/J/Q/K/A and 2♣ = +1 each, Most Cards = +3, each Tabla sweep = +1."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "cassino-build", familyId = familyId, displayName = "Spade Cassino (61-Point Race)",
            summary = "Razor-sharp 52-card Casino variant where EVERY single Spade captured scores +1 point (13 Spade points!) in a 61-point pegging race!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-spade-cassino", familyId, "cassino-build", "Spade Cassino (61-Point Race)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "spadePointEach" to "true", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("North America", "Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("casino", "royal-casino", "cribbage")),
            quickRules = QuickRules("Score points live mid-Deal (cribbage-style!) and cross 61 points first by hunting all 13 Spades plus Big/Little Casino!", "Standard Casino capturing & building—except every Spade captured scores +1 immediately (A♠, J♠ & 2♠ count 2 pts each!).", "24 base points per Deal: 13 Spades + Big Casino (10♦=2) + Little Casino (2♠=1 extra) + J♠ (1 extra) + 4 Aces + Most Cards (3) + Sweeps!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "zwickern", familyId = familyId, displayName = "Zwickern (North German Joker Fishing)",
            summary = "North German fishing game with Jokers worth 15, 20 and 25, cards that count high or low, and piles built up or down.",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-zwickern", familyId, "zwickern", "Zwickern (North German Joker Fishing)", DeckSystemIds.FRENCH_54_JOKERS, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "jokersWildCapture" to "true", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_54_JOKERS), CatalogFacets.REGION to setOf("Western Europe"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building", "Wild Cards"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("casino", "tablanette", "scopa")),
            quickRules = QuickRules("Reach 50 points first by capturing scoring cards and clearing the table.", "Take cards that add up to a value of your card, build a pile up or down to a value you hold, or lay your card down. Clearing the table is a Zwick.", "Zwick 1, most cards 3, 10 of Diamonds 3, 10 of Spades, 2 of Spades and each Ace 1. The Jokers score 5, 6 and 7; with six Jokers they score 5 to 20."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "chkobba-tunisian", familyId = familyId, displayName = "Chkobba (Tunisian National Fishing)",
            summary = "Tunisia's passionate national 40-card Latin-deck fishing classic racing to 11 or 21 points via Haya (7♦), Bermila (Sevens/Sixes), Dinari, and Chkobbas!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-chkobba", familyId, "chkobba-tunisian", "Chkobba (Tunisian National Fishing)", DeckSystemIds.LATIN_40, houseRules = mapOf("initialHandSize" to "3", "initialTableSize" to "4", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All", "Fixed Partnerships"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Africa", "Mediterranean"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10m)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "One-Handed Friendly"), CatalogFacets.RELATED_GAMES to setOf("scopa", "ronda", "basra")),
            quickRules = QuickRules("Reach 21 points first by winning Carta (Most Cards), Dinari (Most Diamonds/Coins), Bermila (Most 7s), El Haya (7♦), and Chkobba sweeps!", "3 cards dealt per wave (4 initial table cards); match a single rank FIRST if present, or capture any exact sum (Q=8, J=9, K=10)!", "1 pt each for Carta, Dinari, Bermila, and El Haya (7♦) + 1 pt per Chkobba sweep (clearing the table)."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "sweep-seep", familyId = familyId, displayName = "Seep / Sweep (North Indian & Pakistani)",
            summary = "Punjab, North India & Pakistan's strategic 52-card fishing masterpiece with 9–13 'Houses' (Builds), 100-point deck scoring, and 50-point Sweeps!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-seep", familyId, "sweep-seep", "Seep / Sweep (North Indian & Pakistani)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "12", "initialTableSize" to "4", "scopaSweepBonus" to "50")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("South Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("casino", "cassino-build", "pasur")),
            quickRules = QuickRules("Build fortified 9–13 'Houses', scoop the 100 card points (all 13 Spades + 10♦=6 + 3 Aces), and score massive 50-point Sweeps ('Seeps')!", "Bidder names a House value (9–13) off their first 4 cards before everyone gets 12 cards; capture Houses or build/cement them with J=11, Q=12, K=13!", "Spades = face value (A=1..K=13 = 91 pts) + 3 other Aces (3) + 10♦ (6) = 100 pts, plus +50 pts per Seep sweep!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "casino-south-africa", familyId = familyId, displayName = "South African Casino (Big Build)",
            summary = "The South African way to fish: ten cards at once, no picture cards, and big builds that partners and rivals fight over.",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-casino-sa", familyId, "casino-south-africa", "South African Casino (Big Build)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "compoundBuildsEnabled" to "true", "scopaSweepBonus" to "1")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Africa"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("casino", "sweep-seep", "klawerjas-sa")),
            quickRules = QuickRules("Reach 21 points before the other side.", "Capture cards of the same rank or groups that add up to your card, build a total you hold the card for, or leave a card on the table. Builds may be raised until they are doubled.", "Most cards 2, most Spades 1, 10 of Diamonds 2, 2 of Spades 1 and each Ace 1. Equal piles share the two points for cards."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "cuarenta-ecuador", familyId = familyId, displayName = "Cuarenta (Ecuadorian National 40-Card)",
            summary = "Ecuador's beloved national 40-card 2v2 capturing & sequence-chaining classic racing to 40 points via 'Caída' (+2), 'Limpia' (+2), and 'Ronda'!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-cuarenta", familyId, "cuarenta-ecuador", "Cuarenta (Ecuadorian National 40-Card)", DeckSystemIds.LATIN_40, houseRules = mapOf("initialHandSize" to "5", "initialTableSize" to "0", "scopaSweepBonus" to "2")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Fixed Partnerships", "Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.LATIN_40), CatalogFacets.REGION to setOf("Latin America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"), CatalogFacets.COMPLEXITY to setOf("Medium"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("ronda", "escoba", "scopa")),
            quickRules = QuickRules("Be the first team to reach 40 points ('Cuarenta!')—from 38 points on a Limpia no longer scores, so only a Caída or the card count can carry you home!", "5 cards dealt per wave onto an empty table; capture matching rank OR sum—AND sweep every consecutive ascending card above it (e.g., match 4 and also scoop 5-6-7)!", "Caída 2, Limpia 2, Ronda (three of a kind in your hand) 4. The side with more cards scores 6 for 20 cards and 2 more for every two after that, or just 2 when nobody has 20."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "totit", familyId = familyId, displayName = "Totit (Javanese Identical-Pair Fishing)",
            summary = "Javanese fishing game in which only pairs of truly identical cards score.",
            minPlayers = 2, maxPlayers = 6, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-totit", familyId, "totit", "Totit (Javanese Identical-Pair Fishing)", DeckSystemIds.FRENCH_52, deckCopiesOverride = 2, houseRules = mapOf("initialHandSize" to "7", "initialTableSize" to "18", "identicalPairScoringOnly" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("East Asia"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building", "Memory"), CatalogFacets.SESSION_LENGTH to setOf("Short (10–20 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Balanced"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes"), CatalogFacets.RELATED_GAMES to setOf("kowah", "sampen", "scopa")),
            quickRules = QuickRules("Collect the most identical pairs. When everyone has dealt once, the best total wins.", "Play a card and take one card of the same rank from the table, or leave your card there. On your first turn only the very same card, rank and suit, may be taken.", "One point for every two identical cards among those you won."),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "elewenjewe", familyId = familyId, displayName = "Eléwénjewé (Nigerian Yorùbá Scoop Fishing)",
            summary = "Nigeria's centuries-old Yorùbá fishing classic: scoop equal cards or strict distinct-rank sums, lock protected 'Esun' builds, and unleash 'Ipalemo' Joker sweeps across four rounds!",
            minPlayers = 2, maxPlayers = 5, recommendedPlayers = setOf(2, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-elewenjewe", familyId, "elewenjewe", "Eléwénjewé (Nigerian Yorùbá Scoop Fishing)", DeckSystemIds.FRENCH_54_JOKERS, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "esunBuildsEnabled" to "true", "ipalemoJokerSweep" to "true", "isiwoPeekOwnPile" to "false")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_54_JOKERS), CatalogFacets.REGION to setOf("Africa"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building", "Wild Cards", "Memory"), CatalogFacets.SESSION_LENGTH to setOf("Medium (20–30 min)"), CatalogFacets.COMPLEXITY to setOf("Hard"), CatalogFacets.SKILL_LUCK to setOf("High Strategy"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"), CatalogFacets.RELATED_GAMES to setOf("casino-south-africa", "casino", "scopa")),
            quickRules = QuickRules("Scoop more cards than anybody else over four rounds.", "Deal 4 cards each per wave; scoop equal cards or distinct-rank sums (A=1..10; K/Q/J match rank only), lock protected 'Esun' builds, or drop a Joker ('Ipalemo!') to sweep the whole palette!", "1 point per captured card; most total cards scooped across all rounds wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        ),
        PresetMetadata(
            id = "casita-robada", familyId = familyId, displayName = "Stealing Bundles (Casita Robada / Rubamazzo)",
            summary = "Beloved global children's fishing classic (Argentina's Casita Robada & Italy's Rubamazzo): match table cards—or match the TOP card of a rival's stack to STEAL THEIR ENTIRE BUNDLE!",
            minPlayers = 2, maxPlayers = 4, recommendedPlayers = setOf(2, 3, 4),
            playTempo = PlayTempo.TURN_BASED, supportedPlayModes = turnBasedModes,
            defaultRuleset = Ruleset("preset-casita-robada", familyId, "casita-robada", "Stealing Bundles (Casita Robada / Rubamazzo)", DeckSystemIds.FRENCH_52, houseRules = mapOf("initialHandSize" to "4", "initialTableSize" to "4", "stealOpponentBundle" to "true")),
            tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.PARTNERSHIP to setOf("Free-for-All"), CatalogFacets.DECK_SYSTEM to setOf(DeckSystemIds.FRENCH_52), CatalogFacets.REGION to setOf("Latin America", "Mediterranean", "North America"), CatalogFacets.TEMPO to setOf("Turn-Based"), CatalogFacets.MECHANICS to setOf("Table Building"), CatalogFacets.SESSION_LENGTH to setOf("Quick (<10 min)"), CatalogFacets.COMPLEXITY to setOf("Easy"), CatalogFacets.SKILL_LUCK to setOf("Light / Party"), CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"), CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size", "Color-Independent"), CatalogFacets.RELATED_GAMES to setOf("scopa", "ronda", "chkobba-tunisian")),
            quickRules = QuickRules("Build the tallest face-up Bundle by capturing matching ranks from the center AND stealing opponents' entire stacks!", "Deal 4 cards each per wave + 4 center cards; match a center card to add to your face-up Bundle, OR match the top rank of a rival's Bundle to steal their WHOLE pile!", "Player holding the most cards in their Bundle after the final wave wins!"),
            houseRuleSpecs = familyHouseRuleSpecs
        )
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
