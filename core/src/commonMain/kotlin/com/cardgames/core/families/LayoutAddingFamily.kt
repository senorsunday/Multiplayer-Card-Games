package com.cardgames.core.families

import com.cardgames.core.catalog.CatalogFacets
import com.cardgames.core.catalog.GameFamilyEngine
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.*

/**
 * Parameterized Layout, Connecting & Adding Family Engine.
 * Covers Cribbage (with exact 15s/pairs/runs/flush/nobs + Muggins), Sevens / Fan Tan, and 99.
 */
object LayoutAddingEngine {
    const val FAMILY_ID = "layout-adding"

    fun cribbageCardVal(card: Card): Int = when {
        card.rank == 14 -> 1
        card.rank >= 10 -> 10
        else -> card.rank
    }

    fun cribbageRankOrder(card: Card): Int = if (card.rank == 14) 1 else card.rank

    /**
     * Exact Cribbage hand & crib scorer: 15s (2 pts each), pairs (2 pts each),
     * runs (length × multiplicity), flush (4 or 5 pts), and His Nobs (Jack of starter suit = 1 pt).
     */
    fun scoreCribbageHand(hand4: List<Card>, starter: Card, isCrib: Boolean = false): Int {
        require(hand4.size == 4) { "Cribbage hand must contain 4 cards" }
        val all5 = hand4 + starter
        var pts = 0

        // 1. All subsets summing to 15 (2 pts each)
        for (mask in 1 until (1 shl 5)) {
            var sum = 0
            for (i in 0 until 5) if ((mask and (1 shl i)) != 0) sum += cribbageCardVal(all5[i])
            if (sum == 15) pts += 2
        }

        // 2. Pairs (2 pts per distinct pair)
        for (i in 0 until 5) {
            for (j in i + 1 until 5) {
                if (cribbageRankOrder(all5[i]) == cribbageRankOrder(all5[j])) pts += 2
            }
        }

        // 3. Longest runs of length >= 3 (with multiplicity for duplicate ranks)
        val counts = all5.groupingBy { cribbageRankOrder(it) }.eachCount()
        val distinctRanks = counts.keys.sorted()
        var bestRunLen = 0
        var runPoints = 0
        var idx = 0
        while (idx < distinctRanks.size) {
            var end = idx
            while (end + 1 < distinctRanks.size && distinctRanks[end + 1] == distinctRanks[end] + 1) end++
            val len = end - idx + 1
            if (len >= 3) {
                var mult = 1
                for (k in idx..end) mult *= counts.getValue(distinctRanks[k])
                if (len > bestRunLen) {
                    bestRunLen = len
                    runPoints = len * mult
                } else if (len == bestRunLen) {
                    runPoints += len * mult
                }
            }
            idx = end + 1
        }
        pts += runPoints

        // 4. Flush (4 pts in hand if 4 match; 5 pts if starter also matches; crib requires all 5)
        val handSameSuit = hand4.map { it.suit }.toSet().size == 1
        if (handSameSuit) {
            if (starter.suit == hand4.first().suit) pts += 5
            else if (!isCrib) pts += 4
        }

        // 5. His Nobs (Jack in hand matching starter's suit = 1 pt)
        if (hand4.any { it.rank == 11 && it.suit == starter.suit }) pts += 1

        return pts
    }

    /**
     * Target match score for Cribbage (`61` for short board, `121` for full board).
     */
    fun cribbageTargetScore(ruleset: Ruleset): Int = ruleset.intRule("cribbageTarget", 121)

    /**
     * Returns the Cribbage Match win multiplier (`4` for Double-Skunk, `2` for Skunk, `1` for normal win),
     * respecting the `skunkScoringEnabled` and `cribbageTarget` house rules.
     */
    fun cribbageSkunkMultiplier(winnerScore: Int, loserScore: Int, ruleset: Ruleset): Int {
        val target = cribbageTargetScore(ruleset)
        if (winnerScore < target) return 0
        if (!ruleset.boolRule("skunkScoringEnabled", true)) return 1
        return if (target >= 121) {
            when {
                loserScore < 61 -> 4 // Double-Skunk
                loserScore < 91 -> 2 // Skunk
                else -> 1
            }
        } else {
            if (loserScore < 31) 2 else 1
        }
    }

    /**
     * Evaluates Cribbage Muggins: if `mugginsEnabled` is true and a player under-claims their hand,
     * returns the missed points the opponent may claim; otherwise returns 0.
     */
    fun evaluateCribbageMuggins(claimedPoints: Int, actualPoints: Int, ruleset: Ruleset): Int {
        if (!ruleset.boolRule("mugginsEnabled", false)) return 0
        return (actualPoints - claimedPoints).coerceAtLeast(0)
    }

    /**
     * Sevens / Fan Tan: validates whether [card] extends an existing suit layout or opens the anchor rank.
     */
    fun isLegalSevensPlay(card: Card, layoutBySuit: Map<String, IntRange>, ruleset: Ruleset): Boolean {
        val anchor = ruleset.intRule("anchorRank", 7)
        val rank = sevensLayoutRank(card, ruleset)
        val range = layoutBySuit[card.suit] ?: return rank == anchor
        return rank == range.first - 1 || rank == range.last + 1
    }

    /**
     * Rank of [card] on a Sevens / Fan Tan row. French decks encode Ace as 14, but these rows run
     * Ace (low) to King, so Ace is placed below the 2 unless the preset builds Ace-high (Devyatka).
     */
    fun sevensLayoutRank(card: Card, ruleset: Ruleset): Int =
        if (card.rank == 14 && !ruleset.boolRule("aceHighLayout", false)) 1 else card.rank

    /** Whether playing [card] in 99 lets a human player choose between two values (10: ±10, Ace: +1/+11). */
    fun hasNinetyNineValueChoice(card: Card): Boolean = card.rank == 10 || card.rank == 14

    /**
     * 99 adding game: computes next running total after playing [card] (with customizable special card rules).
     */
    fun nextNinetyNineTotal(currentTotal: Int, card: Card, ruleset: Ruleset, chooseHighOption: Boolean = false): Int {
        val ceiling = ruleset.intRule("bustCeiling", 99)
        return when (card.rank) {
            4 -> currentTotal // Reverse / hold 0
            9 -> currentTotal // Pass / hold 0
            10 -> if (chooseHighOption) currentTotal + 10 else (currentTotal - 10).coerceAtLeast(0)
            13 -> ceiling // King jumps directly to 99
            14 -> if (chooseHighOption) currentTotal + 11 else currentTotal + 1
            11, 12 -> currentTotal + 10
            else -> currentTotal + card.rank
        }
    }

    fun createNinetyNineDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): NinetyNineDealState {
        require(seatCount >= 1) { "seatCount must be >= 1" }
        require(shuffledCards.size >= seatCount * 3) {
            "Insufficient cards (${shuffledCards.size}) to deal 3 cards to $seatCount seats in 99"
        }
        var cursor = 0
        val hands = linkedMapOf<Int, List<Card>>()
        for (s in 0 until seatCount) {
            hands[s] = shuffledCards.subList(cursor, cursor + 3).toList()
            cursor += 3
        }
        val lives = ruleset.intRule("lives", 3)
        return NinetyNineDealState(
            ruleset = ruleset,
            seatCount = seatCount,
            hands = hands,
            stock = shuffledCards.drop(cursor),
            discardPile = emptyList(),
            runningTotal = 0,
            lives = (0 until seatCount).associateWith { lives },
            activeSeatIndex = 0
        )
    }

    fun playNinetyNineCard(
        state: NinetyNineDealState,
        seatIndex: Int,
        card: Card,
        chooseHighOption: Boolean? = null
    ): NinetyNineDealState {
        require(state.winnerSeat == null && seatIndex == state.activeSeatIndex)
        val hand = state.hands.getValue(seatIndex)
        require(card in hand)
        val ceiling = state.ruleset.intRule("bustCeiling", 99)
        val effectiveHigh = chooseHighOption ?: when (card.rank) {
            10 -> state.runningTotal < 10 // avoid wasting -10 below 10
            14 -> state.runningTotal + 11 <= ceiling && state.runningTotal < ceiling - 15
            else -> false
        }
        val nextTotal = nextNinetyNineTotal(state.runningTotal, card, state.ruleset, effectiveHigh)
        val nextDir = if (card.rank == 4) -state.direction else state.direction

        var stock = state.stock
        var discard = state.discardPile + card
        if (stock.isEmpty() && discard.size > 1) {
            val recycled = discard.dropLast(1)
            val seed = recycled.fold(23L) { acc, c -> acc * 31L + c.id } + seatIndex
            stock = recycled.shuffled(kotlin.random.Random(seed))
            discard = listOf(discard.last())
        }
        val drawCard = stock.firstOrNull()?.also { stock = stock.drop(1) }
        val newHand = (hand - card) + listOfNotNull(drawCard)

        val lives = state.lives.toMutableMap()
        val finalTotal = if (nextTotal > ceiling) {
            lives[seatIndex] = (lives.getValue(seatIndex) - 1).coerceAtLeast(0)
            0 // Reset count after bust
        } else nextTotal

        val alive = lives.filterValues { it > 0 }.keys.sorted()
        val winner = alive.singleOrNull()
        val nextSeat = if (winner != null) winner else {
            var cand = (seatIndex + nextDir).mod(state.seatCount)
            var guard = 0
            while ((lives[cand] ?: 0) <= 0 && guard++ < state.seatCount) {
                cand = (cand + nextDir).mod(state.seatCount)
            }
            cand
        }
        return state.copy(
            hands = state.hands + (seatIndex to newHand),
            stock = stock,
            discardPile = discard,
            runningTotal = finalTotal,
            lives = lives,
            direction = nextDir,
            activeSeatIndex = nextSeat,
            winnerSeat = winner
        )
    }
}

data class NinetyNineDealState(
    val ruleset: Ruleset,
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val stock: List<Card>,
    val discardPile: List<Card>,
    val runningTotal: Int,
    val lives: Map<Int, Int>,
    val direction: Int = 1,
    val activeSeatIndex: Int = 0,
    val winnerSeat: Int? = null
)

class LayoutAddingAiPlayer(private val tier: Int) {
    fun chooseNinetyNineCard(hand: List<Card>, currentTotal: Int, ruleset: Ruleset): Card {
        val ceiling = ruleset.intRule("bustCeiling", 99)
        val safe = hand.filter { LayoutAddingEngine.nextNinetyNineTotal(currentTotal, it, ruleset) <= ceiling }
        if (safe.isEmpty()) return hand.first()
        return if (tier >= 6) {
            // Save protective cards (4, 9, 10, K) for when total is high
            safe.minByOrNull { if (it.rank in setOf(4, 9, 10, 13)) 100 else it.rank } ?: safe.first()
        } else {
            safe.first()
        }
    }
}

object LayoutAddingFamily : GameFamilyEngine {
    override val familyId: String = LayoutAddingEngine.FAMILY_ID
    override val displayName: String = "Layout, Connecting & Adding"
    override val description: String = "Pegging, domino-style card layouts, and running-total adding games including Cribbage, Sevens, and 99."

    override val familyHouseRuleSpecs: List<HouseRuleSpec> = listOf(
        HouseRuleSpec("cribbageTarget", "Cribbage Target Score", "Play to 61 (short) or 121 (full board).", "121", listOf("61", "121")),
        HouseRuleSpec("mugginsEnabled", "Cribbage Muggins", "Allow opponents to claim missed hand points.", "false", listOf("true", "false")),
        HouseRuleSpec("skunkScoringEnabled", "Cribbage Skunk / Double-Skunk", "121-point game: 2× win if the opponent finishes under 91 (4× under 61). 61-point game: 2× under 31.", "true", listOf("true", "false")),
        HouseRuleSpec("anchorRank", "Sevens Anchor Rank", "Starting rank that opens each suit row.", "7", listOf("6", "7", "8")),
        HouseRuleSpec("bustCeiling", "99 Bust Ceiling", "Maximum running total before busting.", "99", listOf("99", "100"))
    )

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    private fun layoutPreset(
        id: String, name: String, summary: String, minP: Int, maxP: Int, rec: Set<Int>,
        region: String, partnership: Set<String>, hr: Map<String, String>, obj: String, flow: String, score: String, related: Set<String>,
        deckId: String = DeckSystemIds.FRENCH_52,
        extraRegions: Set<String> = emptySet()
    ) = PresetMetadata(
        id = id, familyId = familyId, displayName = name, summary = summary,
        minPlayers = minP, maxPlayers = maxP, recommendedPlayers = rec,
        playTempo = PlayTempo.TURN_BASED, supportedPlayModes = modes,
        defaultRuleset = Ruleset("preset-$id", familyId, id, name, deckId, houseRules = hr),
        tags = mapOf(
            CatalogFacets.FAMILY to setOf(familyId),
            CatalogFacets.PARTNERSHIP to partnership,
            CatalogFacets.DECK_SYSTEM to setOf(deckId),
            CatalogFacets.REGION to (setOf(region) + extraRegions),
            CatalogFacets.TEMPO to setOf("Turn-Based"),
            CatalogFacets.MECHANICS to setOf("Melding", "Table Building"),
            CatalogFacets.SESSION_LENGTH to setOf("Medium (15-30m)"),
            CatalogFacets.COMPLEXITY to setOf("Medium"),
            CatalogFacets.SKILL_LUCK to setOf("High Strategy"),
            CatalogFacets.LANGUAGE_INDEPENDENCE to setOf("Pure Symbols"),
            CatalogFacets.ACCESSIBILITY to setOf("No Fast Reflexes", "Small Hand Size"),
            CatalogFacets.RELATED_GAMES to related
        ),
        quickRules = QuickRules(obj, flow, score),
        houseRuleSpecs = familyHouseRuleSpecs
    )

    override val presets: List<PresetMetadata> = listOf(
        layoutPreset("cribbage", "Cribbage", "Beloved 2–4 player pegging and hand-combination classic with 15s, runs, pairs, crib, Skunk bonuses, and optional Muggins.", 2, 4, setOf(2, 4), "Western Europe", setOf("Free-for-All", "Fixed Partnerships"), mapOf("cribbageTarget" to "121", "mugginsEnabled" to "false", "skunkScoringEnabled" to "true"), "Peg to 121 points first (or 61 in Short Game) via play-to-31 pegging and hand/crib scoring.", "Discard 2 cards to the crib (1 each at a 4-player table), peg alternating up to 31, then score hands with the starter cut card.", "15s=2, pairs=2, runs=length, flush=4/5, His Nobs=1; under 91 is a Skunk (2×) and under 61 is a Double Skunk (4×)!", setOf("gin-rummy", "sevens")),
        layoutPreset("sevens", "Sevens / Fan Tan", "Domino-style suit-connecting shedding game building up and down from the 7s.", 3, 8, setOf(4, 5), "Global", setOf("Free-for-All"), mapOf("anchorRank" to "7"), "Empty your Hand first by connecting cards adjacent to each suit's table sequence.", "Play a 7 to start a suit, or extend an open suit by ±1; pass if unable.", "The others score a penalty point for every card they still hold. The match ends at 50 and the lowest total wins.", setOf("barbu", "crazy-eights")),
        layoutPreset("ninety-nine", "99", "Crisp 2–10+ player adding survival game where special cards reverse, hold, subtract 10, or jump straight to 99.", 2, 10, setOf(4, 6), "Global", setOf("Free-for-All"), mapOf("bustCeiling" to "99", "lives" to "3"), "Force opponents to push the shared running total over 99.", "Play 1 card, draw 1 replacement; 4 reverses, 9 holds, 10 is ±10, K=99, A=1/11.", "Exceeding 99 loses a token; last player with tokens wins.", setOf("thirty-one", "cuckoo")),
        layoutPreset("kings-in-the-corner", "Kings in the Corner", "Solitaire-inspired 2–6 player cross-layout shedding game where Kings unlock the four diagonal corner piles.", 2, 6, setOf(3, 4), "North America", setOf("Free-for-All"), mapOf("initialHandSize" to "7"), "Empty your Hand first by building alternating-color descending piles around the center stock.", "Draw 1 card, move whole piles or play cards onto alternating-color stacks, open corners with Kings.", "First player out scores 1 pt per leftover opponent card (10 pts per King).", setOf("sevens", "spite-and-malice")),
        layoutPreset("spite-and-malice", "Spite & Malice (Cat & Mouse)", "Turn-based competitive double-deck patience duel racing to empty your personal 20-card Payoff stack onto shared Ace-to-Queen center piles.", 2, 4, setOf(2), "Global", setOf("Free-for-All"), mapOf("payoffStackSize" to "20", "kingsAreWild" to "true"), "Be the first player to play all 20 cards from your personal Payoff stack onto shared center piles!", "Refill Hand to 5, play Aces through Queens onto shared center piles (Kings are wild), discard to 4 side piles.", "First to empty their Payoff stack wins the Match.", setOf("nertz", "kings-in-the-corner")),
        layoutPreset("pope-joan-stops", "Pope Joan / Newmarket (Stops)", "Victorian parlour game with a board of eight pools: run cards upwards in a suit, sweep pools with trump honours and hunt the Pope, the 9 of Diamonds.", 3, 8, setOf(4, 6), "Western Europe", setOf("Free-for-All"), mapOf("anchorRank" to "2", "nineOfDiamondsWild" to "true"), "Collect more chips than anybody else by winning pools and going out first.", "Lead the lowest card you hold in any suit. Whoever holds the next card of the suit has to play it, and so on until nobody can, which stops the run. The player of the last card leads again.", "Pools go to whoever plays the Ace, King, Queen or Jack of trumps or the 9 of Diamonds. King and Queen from one hand win Matrimony, Queen and Jack win Intrigue. First out takes the Game pool and one chip for every card left in the other hands.", setOf("sevens", "michigan-rummy", "kings-in-the-corner")),
        layoutPreset("russian-bank-crapette", "Russian Bank (Crapette)", "Legendary 2-player double-deck strategic solitaire duel where you race to empty your Reserve AND load unwanted cards onto your rival's piles!", 2, 2, setOf(2), "Western Europe", setOf("Free-for-All"), mapOf("deckCopies" to "2", "reserveSize" to "12"), "Be first to clear your 12-card Reserve, personal Stock, and Waste onto the 8 shared Ace-to-King center foundations!", "Build alternating-color descending tableau rows, move cards onto center foundations, or load ±1 same-suit cards onto your rival's piles!", "Winner scores 30 bonus pts + 2 pts per opponent Reserve card + 1 pt per Stock/Waste card.", setOf("spite-and-malice", "kings-in-the-corner")),
        layoutPreset("fan-tan-parliament", "Fan Tan (Parliament / Play-or-Pay)", "Classic 19th-century Anglo-American 3–8 player Play-Chips layout game building from Sevens with chip fines on every pass—and 5× penalties for holding back a 7!", 3, 8, setOf(4, 6), "North America", setOf("Free-for-All"), mapOf("anchorRank" to "7", "passChipFine" to "1", "sevenPassFine" to "5"), "Empty your Hand first to sweep the Play-Chips pot while trapping rivals into costly Pass fines!", "Start each suit on its 7, then extend up to K or down to A; if unable to play, pay 1 Play-Chip to the pot (5 chips if you held a playable 7!).", "Winner takes the entire accumulated pot plus 1 Play-Chip for every card left in opponents' Hands!", setOf("sevens", "pope-joan-stops")),
        layoutPreset("clockwork-race", "Clockwork Race (13-Hour Tableau)", "The clock patience as a race: turn a card, send it to its hour, turn the next one there, and keep going as long as the clock lets you.", 2, 4, setOf(2, 4), "Global", setOf("Free-for-All"), mapOf("anchorRank" to "1", "clockPositions" to "12"), "Reach 100 points by turning up the most cards and completing hours.", "Pick an hour, turn its top card and put it at its own hour. Then turn the top card of that hour, and so on. A King goes to the middle and ends your turn, and so does an hour that has run out of face-down cards.", "One point for each card you send to its hour and five more when you turn up the fourth card of an hour. The Deal ends with the fourth King.", setOf("kings-in-the-corner", "spite-and-malice")),
        layoutPreset("cribbage-three-hand", "Three-Hand Cribbage (Cutthroat 121)", "Classic 3-player 52-card Cribbage dealing 5 cards each plus 1 mystery card straight into the Dealer's Crib in a sharp 3-way race to 121!", 3, 3, setOf(3), "Western Europe", setOf("Free-for-All"), mapOf("cribbageTarget" to "121", "initialHandSize" to "5", "blindCardToCrib" to "true"), "Peg your way to 121 points first across 3-way Pegging (to 31), Hand Shows, and rotating Dealer Cribs!", "Each player discards 1 card (plus 1 blind deck card) to form the 4-card Crib, then cuts a Starter and pegs to 31!", "15s (+2), Pairs (+2), Runs (+1/card), Flushes (+4/5), His Nobs (+1), and Go/31 pegs—first to 121 wins!", setOf("cribbage", "ninety-nine")),
        layoutPreset("satte-pe-satta", "Satte Pe Satta (Indian Seven on Seven)", "India's universally loved 3–8 player 52-card layout-shedding family classic opening strictly with the 7 of Hearts (7♥) and chaining up to K and down to A!", 3, 8, setOf(4, 6), "South Asia", setOf("Free-for-All"), mapOf("anchorRank" to "7", "starterCard" to "7_HEARTS"), "Empty your Hand first while strategically holding back middle connectors to trap rivals into Passing!", "Holder of 7♥ opens Turn 1; stack other 7s or extend any open suit ±1 rank (8→K upward, 6→A downward), or Pass when stuck!", "The first out scores nothing and the others count the cards they hold. The match ends at 50 and the lowest total wins.", setOf("sevens", "fan-tan-parliament")),
        layoutPreset("play-or-pay", "Play or Pay (Continuous Wrap Stops)", "Brisk North American family Stops classic where players build continuous wrap-around suit sequences (J→Q→K→A→2!)—paying 1 chip to the pot every time they can't play!", 3, 8, setOf(4, 6), "North America", setOf("Free-for-All"), mapOf("wrapSuitSequence" to "true", "passChipFine" to "1"), "Be the first player to empty your Hand and sweep the entire Play-Chips pot!", "Lead any card; players must play the next higher card in that suit wrapping K→A→2 until all 13 cards of that suit are down (the 13th-card player starts the next suit!), or pay 1 chip to Pass!", "First player out wins the whole Play-Chips pot!", setOf("fan-tan-parliament", "snip-snap-snorem", "pope-joan-stops")),
        layoutPreset("snip-snap-snorem", "Snip Snap Snorem", "Classic Victorian & North American family Stops game where leading any rank triggers a rapid chain of the other three matching suits ('Snip! Snap! Snorem!')—or pay 1 chip to Pass!", 3, 8, setOf(4, 6), "Western Europe", setOf("Free-for-All"), mapOf("matchRankQuartet" to "true", "passChipFine" to "1"), "Empty your Hand first to sweep the Play-Chips pot by timing which ranks you lead!", "Lead any card; in clockwise order, players must play the matching rank ('Snip!', 'Snap!', 'Snorem!') or pay 1 chip to Pass. Whoever drops the 4th card leads any new rank!", "First player to shed all cards takes the entire Play-Chips pot!", setOf("play-or-pay", "fan-tan-parliament", "sevens")),
        // Batch 11 Low-Count Tag Boosters (Layout + Middle East + Latin America/Med + 6+ + 7+P)
        layoutPreset("pishe-pasha", "Pishe Pasha (Competitive Foundation Duel)", "Storied Persian-Jewish & North American 2-player competitive patience duel: race your 26-card Stock onto shared Ace-to-King foundations while offloading ±1 cards onto your rival's discard pile!", 2, 2, setOf(2), "Middle East", setOf("Free-for-All"), mapOf("anchorRank" to "1", "offloadOnOpponentPile" to "true"), "Be the first player to empty both your 26-card face-down Stock and face-up Discard pile!", "Flip cards one by one: play mandatory A→K foundation cards, optionally offload ±1 rank onto your rival's discard pile, or discard to end your turn (opponents can call 'Stop!' on missed foundation plays!).", "Winner scores +1 point for every card remaining in the defeated rival's Stock and Discard piles!", setOf("russian-bank-crapette", "spite-and-malice", "kings-in-the-corner"), extraRegions = setOf("North America")),
        layoutPreset("cinquillo-spanish", "Cinquillo (Spanish & Latin 40-Card Fives)", "Spain & Latin America's iconic 40-card Spanish-deck domino layout opening strictly with the Five of Coins (5♦) and chaining up to King and down to Ace!", 2, 8, setOf(4, 5), "Latin America", setOf("Free-for-All"), mapOf("anchorRank" to "5", "starterCard" to "5_DIAMONDS", "passChipFine" to "1"), "Be the first player to lay down every card in your Hand while trapping rivals into costly Passes!", "Holder of 5 of Coins (5♦) opens Turn 1; each turn lay another 5 or extend an open suit ±1 rank (6→King up, 4→Ace down), or Pass if blocked!", "First player to empty their Hand sweeps the Play-Chips pot (plus 1 chip per remaining opponent card!).", setOf("sevens", "satte-pe-satta", "fan-tan-parliament"), deckId = DeckSystemIds.LATIN_40, extraRegions = setOf("Mediterranean")),
        // Batch 12: Ukrainian Traditional Classics
        layoutPreset("devyatka-ukrainian-nine", "Devyatka (Ukrainian 36-Card Nine)", "Ukraine's classic 36-card domino layout game: open the center row strictly on the Nine of Diamonds (9♦), build each suit up to Ace and down to Six, and trap rivals into paying pass chips!", 2, 6, setOf(4), "Central/Eastern Europe", setOf("Free-for-All"), mapOf("anchorRank" to "9", "starterCard" to "9_DIAMONDS", "passChipFine" to "1", "aceHighLayout" to "true"), "Empty your Hand first to sweep the Play-Chips pot by timing when you unlock 8s and 10s in each suit!", "Deal all 36 cards (6–A); holder of 9♦ opens the table. On your turn play another 9 to start a new suit row or extend an open suit ±1 (10→J→Q→K→A upward, 8→7→6 downward), or pay 1 chip to Pass!", "First player to shed all cards wins the entire pot (plus optional 1 chip per leftover opponent card)!", setOf("sevens", "fan-tan-parliament", "cinquillo-spanish"), deckId = DeckSystemIds.STRIPPED_36)
    ).plus(MoreGamesPresets.of(familyId)).map { it.withOwnRules() }
}
