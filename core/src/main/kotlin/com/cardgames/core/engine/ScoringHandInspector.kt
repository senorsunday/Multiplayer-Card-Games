package com.cardgames.core.engine

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.model.Ruleset

/**
 * Single detected scoring hand, meld, draw, or point combination within a visible set of cards.
 */
data class ScoringHandEntry(
    val title: String,
    val detail: String,
    val pointsLabel: String? = null,
    val cards: List<Card> = emptyList(),
    val highlighted: Boolean = false
)

/**
 * Result of tapping a visible card group on the table (face-up seat cards, board cards,
 * last trick, player hand, or deal-summary hands) to inspect all scoring hands present.
 */
data class ScoringHandInspection(
    val heading: String,
    val subtitle: String,
    val inspectedCards: List<Card>,
    val entries: List<ScoringHandEntry>
)

/**
 * Game-aware scoring hand inspector supporting Poker/Vying, Cribbage, Rummy/Melding,
 * Trick-Taking, Fishing/Hanafuda, Memory/Grid, Shedding/Climbing, and general card sets.
 */
object ScoringHandInspector {

    fun inspect(
        heading: String,
        cards: List<Card>,
        extraContextCards: List<Card> = emptyList(),
        preset: PresetMetadata,
        ruleset: Ruleset
    ): ScoringHandInspection {
        val visible = cards.distinctBy { it.id }
        val context = extraContextCards.filter { c -> visible.none { it.id == c.id } }

        if (visible.isEmpty()) {
            return ScoringHandInspection(
                heading = heading,
                subtitle = "No visible cards to inspect yet.",
                inspectedCards = emptyList(),
                entries = emptyList()
            )
        }

        val entries = when (preset.familyId) {
            PokerVyingEngine.FAMILY_ID -> inspectPoker(visible, context, preset, ruleset)
            LayoutAddingEngine.FAMILY_ID -> inspectLayoutAndCribbage(visible, context, preset)
            RummyMeldingEngine.FAMILY_ID -> inspectRummy(visible, ruleset)
            TrickTakingEngine.FAMILY_ID -> inspectTrickTaking(visible, preset, ruleset)
            FishingEngine.FAMILY_ID -> inspectFishing(visible, ruleset)
            MemoryGridEngine.FAMILY_ID -> inspectMemoryGrid(visible, preset, ruleset)
            else -> inspectGeneralCombinations(visible, prefix = null)
        }

        val subtitle = buildString {
            append("${visible.size} visible card${if (visible.size == 1) "" else "s"}")
            if (context.isNotEmpty()) {
                append(" • +${context.size} board/context card${if (context.size == 1) "" else "s"}")
            }
            append(" • ${preset.displayName}")
        }

        return ScoringHandInspection(
            heading = heading,
            subtitle = subtitle,
            inspectedCards = visible,
            entries = entries.ifEmpty {
                listOf(
                    ScoringHandEntry(
                        title = "No Scoring Combinations Yet",
                        detail = "High card: ${visible.maxByOrNull { it.rank }?.displayName ?: "None"}."
                    )
                )
            }
        )
    }

    /**
     * Compact 1–3 word live preview label for the in-game Hands chip (Issue #47),
     * e.g. "Two Pair", "Flush", "12 pts", "SET", or null when no notable combo exists yet.
     */
    fun quickSummaryBadge(
        cards: List<Card>,
        extraContextCards: List<Card> = emptyList(),
        preset: PresetMetadata,
        ruleset: Ruleset
    ): String? {
        if (cards.isEmpty()) return null
        val inspection = inspect(
            heading = "",
            cards = cards,
            extraContextCards = extraContextCards,
            preset = preset,
            ruleset = ruleset
        )
        val top = inspection.entries.firstOrNull { it.highlighted } ?: return null
        return top.pointsLabel?.takeIf { it.isNotBlank() } ?: top.title.substringBefore(":").take(16)
    }

    private fun inspectPoker(
        visible: List<Card>,
        board: List<Card>,
        preset: PresetMetadata,
        ruleset: Ruleset
    ): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val combined = visible + board

        // Specialized comparing games inside PokerVying
        if (preset.id.contains("blackjack") || preset.id == "pontoon" || preset.id == "spanish-21" || preset.id == "ochko") {
            val total = evaluateBlackjackTotal(visible)
            out += ScoringHandEntry(
                title = when {
                    total.first > 21 -> "Bust (${total.first})"
                    total.first == 21 && visible.size == 2 -> "Natural Blackjack (21)"
                    total.second -> "Soft ${total.first}"
                    else -> "Hand Total: ${total.first}"
                },
                detail = if (total.second) "Ace counts as 11 (or ${total.first - 10} hard)." else "Combined 21-game card value.",
                pointsLabel = "${total.first}",
                cards = visible,
                highlighted = total.first <= 21
            )
            return out
        }

        if (preset.id == "baccarat" || preset.id == "chemin-de-fer") {
            val res = PokerVyingEngine.evaluateBaccaratHand(visible)
            out += ScoringHandEntry(
                title = if (res.isNatural) "Natural ${res.total}" else "Baccarat Total: ${res.total}",
                detail = "Points modulo 10 (face cards & 10s = 0, Aces = 1).",
                pointsLabel = "${res.total}",
                cards = visible,
                highlighted = res.isNatural
            )
            return out
        }

        if (visible.firstOrNull()?.deckSystemId == DeckSystemIds.KABUFUDA_40) {
            val eval = PokerVyingEngine.evaluateOichoKabu(visible)
            out += ScoringHandEntry(
                title = eval.specialName ?: "Oicho-Kabu Total: ${eval.moduloTotal}",
                detail = "Oicho-Kabu score (modulo 10; 9 is Kabu).",
                pointsLabel = "${eval.moduloTotal}",
                cards = visible,
                highlighted = eval.specialName != null || eval.moduloTotal >= 8
            )
            return out
        }

        if (preset.id.contains("truco")) {
            val envido = PokerVyingEngine.trucoEnvidoScore(visible)
            out += ScoringHandEntry(
                title = "Envido Score: $envido",
                detail = "Two same-suit cards add 20 + pip values (face cards = 0).",
                pointsLabel = "$envido pts",
                cards = visible,
                highlighted = envido >= 25
            )
            return out
        }

        // Wild cards active in this visible set
        val wilds = combined.filter { PokerVyingEngine.isWildCard(it, ruleset) }
        if (wilds.isNotEmpty()) {
            out += ScoringHandEntry(
                title = "Wild Card${if (wilds.size > 1) "s" else ""} Active",
                detail = "Can substitute for any rank & suit under current house rules.",
                pointsLabel = "WILD",
                cards = wilds,
                highlighted = true
            )
        }

        // Full evaluated Poker hand on combined cards (when >= 5 cards, or Teen Patti 3-card, or Badugi)
        val ranking = runCatching {
            PokerRankingSystem.valueOf(ruleset.stringRule("rankingSystem", PokerRankingSystem.STANDARD_HIGH.name))
        }.getOrDefault(PokerRankingSystem.STANDARD_HIGH)
        val minEvalSize = when (ranking) {
            PokerRankingSystem.THREE_CARD_TEEN_PATTI -> 3
            PokerRankingSystem.BADUGI -> 1
            else -> 5
        }
        if (combined.size >= minEvalSize) {
            val eval = runCatching {
                if (board.isNotEmpty()) PokerVyingEngine.evaluateHand(visible, board, ruleset)
                else PokerVyingEngine.evaluateHand(visible, emptyList(), ruleset)
            }.getOrNull()
            if (eval != null) {
                val scope = if (board.isNotEmpty()) "Best Hand (Cards + Board)" else "Best Poker Hand"
                out += ScoringHandEntry(
                    title = "$scope: ${eval.description}",
                    detail = if (eval.category == HandCategory.HIGH_CARD) {
                        "No pair or better yet — plays as ${eval.description}."
                    } else {
                        "Current strongest ranked poker hand formed."
                    },
                    pointsLabel = eval.category.label,
                    cards = bestHighlightingCards(combined, eval.category),
                    highlighted = eval.category != HandCategory.HIGH_CARD
                )
            }
            if (ranking == PokerRankingSystem.HI_LO_8_OR_BETTER || ruleset.boolRule("splitPotHiLo", false) || ruleset.boolRule("hiLoSplit", false)) {
                val low = PokerVyingEngine.evaluateHiLoLowQualifier(
                    holeCards = visible,
                    communityCards = board,
                    exactHoleCards = ruleset.intRule("exactHoleCards", 0)
                )
                out += if (low != null) {
                    ScoringHandEntry(
                        title = "8-or-Better Low Qualifier",
                        detail = "Qualifies to split the Low half of the pot (${low.description}).",
                        pointsLabel = "LOW",
                        highlighted = true
                    )
                } else {
                    ScoringHandEntry(
                        title = "No 8-or-Better Low",
                        detail = "Needs 5 unpaired cards of rank 8 or lower (Ace counts low)."
                    )
                }
            }
        }

        // Breakdown of every scoring combo & draw visible right now (especially helpful on 2–4 visible cards in Stud/Hold'em!)
        out += detectRankGroups(visible)
        out += detectFlushOrDraw(visible)
        out += detectStraightOrDraw(visible, shortDeck = ranking == PokerRankingSystem.SHORT_DECK_6_PLUS)

        return out.distinctBy { it.title to it.cards.map { c -> c.id } }
    }

    private fun inspectLayoutAndCribbage(
        visible: List<Card>,
        context: List<Card>,
        preset: PresetMetadata
    ): List<ScoringHandEntry> {
        if (!preset.id.contains("cribbage")) {
            return inspectGeneralCombinations(visible, prefix = null)
        }
        val out = mutableListOf<ScoringHandEntry>()
        // Only the starter (the first table card) joins the hand: pegged cards on the table are not part of the show.
        val all = (visible + context.take(1)).take(8)
        var totalPts = 0

        // 1. All Fifteens (2 pts each)
        val n = all.size
        if (n <= 10) {
            for (mask in 1 until (1 shl n)) {
                var sum = 0
                val subset = mutableListOf<Card>()
                for (i in 0 until n) {
                    if ((mask and (1 shl i)) != 0) {
                        sum += cribbagePipValue(all[i])
                        subset += all[i]
                    }
                }
                if (sum == 15) {
                    totalPts += 2
                    out += ScoringHandEntry(
                        title = "Fifteen for 2",
                        detail = subset.joinToString(" + ") { it.displayName } + " = 15",
                        pointsLabel = "+2 pts",
                        cards = subset,
                        highlighted = true
                    )
                }
            }
        }

        // 2. Pairs / Pair Royal / Double Pair Royal
        val byRank = all.groupBy { cribbageOrder(it) }
        for ((_, group) in byRank) {
            if (group.size >= 2) {
                val (label, pts) = when (group.size) {
                    2 -> "Pair" to 2
                    3 -> "Pair Royal (Trips)" to 6
                    else -> "Double Pair Royal (Quads)" to 12
                }
                totalPts += pts
                out += ScoringHandEntry(
                    title = "$label of ${rankName(group.first().rank)}s",
                    detail = "${group.size} matching ranks.",
                    pointsLabel = "+$pts pts",
                    cards = group,
                    highlighted = true
                )
            }
        }

        // 3. Runs (3+ consecutive ranks with multiplicity)
        val counts = all.groupingBy { cribbageOrder(it) }.eachCount()
        val distinct = counts.keys.sorted()
        var idx = 0
        while (idx < distinct.size) {
            var end = idx
            while (end + 1 < distinct.size && distinct[end + 1] == distinct[end] + 1) end++
            val len = end - idx + 1
            if (len >= 3) {
                var mult = 1
                val runRanks = (idx..end).map { distinct[it] }.toSet()
                for (k in idx..end) mult *= counts.getValue(distinct[k])
                val pts = len * mult
                totalPts += pts
                val runCards = all.filter { cribbageOrder(it) in runRanks }.sortedBy { cribbageOrder(it) }
                val label = if (mult > 1) "${mult}× Run of $len" else "Run of $len"
                out += ScoringHandEntry(
                    title = label,
                    detail = "Consecutive sequence (${runCards.joinToString(", ") { rankShort(it.rank) }}).",
                    pointsLabel = "+$pts pts",
                    cards = runCards,
                    highlighted = true
                )
            }
            idx = end + 1
        }

        // 4. Flush (4+ same suit)
        val handPart = visible
        if (handPart.size >= 4 && handPart.map { it.suit }.toSet().size == 1) {
            val starterMatches = context.firstOrNull()?.suit == handPart.first().suit
            val pts = if (starterMatches) 5 else 4
            totalPts += pts
            out += ScoringHandEntry(
                title = if (starterMatches) "5-Card Flush" else "4-Card Flush",
                detail = "All ${if (starterMatches) 5 else 4} cards share suit ${suitTitle(handPart.first().suit)}.",
                pointsLabel = "+$pts pts",
                cards = if (starterMatches) handPart + context.take(1) else handPart,
                highlighted = true
            )
        }

        // 5. His Nobs (Jack matching starter suit)
        val starter = context.firstOrNull()
        if (starter != null) {
            val nobs = handPart.firstOrNull { it.rank == 11 && it.suit == starter.suit }
            if (nobs != null) {
                totalPts += 1
                out += ScoringHandEntry(
                    title = "His Nobs",
                    detail = "${nobs.displayName} matches the starter card's suit (${suitTitle(starter.suit)}).",
                    pointsLabel = "+1 pt",
                    cards = listOf(nobs, starter),
                    highlighted = true
                )
            }
        }

        if (out.isNotEmpty()) {
            // Before the crib discard the hand still holds 5–6 cards, so the sum is only a preview of what it could score.
            val preDiscard = visible.size > 4
            out.add(
                0,
                ScoringHandEntry(
                    title = if (preDiscard) "Pre-Discard Preview: $totalPts pts" else "Total Cribbage Score: $totalPts pts",
                    detail = if (preDiscard) {
                        "Counts all ${visible.size} cards; the show scores only the 4 you keep plus the starter."
                    } else {
                        "Combined points from ${out.size} scoring combination${if (out.size == 1) "" else "s"}."
                    },
                    pointsLabel = if (preDiscard) "Preview $totalPts" else "$totalPts pts",
                    highlighted = true
                )
            )
        }
        return out
    }

    private fun inspectRummy(visible: List<Card>, ruleset: Ruleset): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val (optimalMelds, deadwoodPts) = RummyMeldingEngine.extractOptimalMelds(visible, ruleset)
        val usedIds = optimalMelds.flatMap { m -> m.cards.map { it.id } }.toSet()

        for (meld in optimalMelds) {
            if (meld.type == MeldType.SET) {
                val natRank = meld.cards.firstOrNull { !RummyMeldingEngine.isWild(it, ruleset) }?.rank ?: meld.cards.first().rank
                out += ScoringHandEntry(
                    title = "Set of ${rankName(natRank)}s",
                    detail = "${meld.cards.size}-card matching rank meld.",
                    pointsLabel = "SET",
                    cards = meld.cards,
                    highlighted = true
                )
            } else {
                val natSuit = meld.cards.firstOrNull { !RummyMeldingEngine.isWild(it, ruleset) }?.suit ?: meld.cards.first().suit
                out += ScoringHandEntry(
                    title = "Run of ${meld.cards.size} (${suitTitle(natSuit)})",
                    detail = meld.cards.joinToString(" – ") { rankShort(it.rank) },
                    pointsLabel = "RUN",
                    cards = meld.cards,
                    highlighted = true
                )
            }
        }

        val deadwoodCards = visible.filter { it.id !in usedIds }
        out += ScoringHandEntry(
            title = if (deadwoodPts == 0) "Zero Deadwood (Gin!)" else "Unmatched Deadwood: $deadwoodPts pts",
            detail = if (deadwoodCards.isEmpty()) "All visible cards are melded." else "${deadwoodCards.size} unmatched card${if (deadwoodCards.size == 1) "" else "s"}.",
            pointsLabel = "$deadwoodPts dw",
            cards = deadwoodCards,
            highlighted = deadwoodPts == 0
        )
        return out
    }

    private fun inspectTrickTaking(visible: List<Card>, preset: PresetMetadata, ruleset: Ruleset): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val deckId = visible.first().deckSystemId

        when {
            preset.id.contains("hearts") -> {
                val hearts = visible.filter { it.suit == "HEARTS" }
                val qs = visible.filter { it.suit == "SPADES" && it.rank == 12 }
                val pts = hearts.size + qs.size * 13
                if (pts > 0) {
                    out += ScoringHandEntry(
                        title = "Penalty Cards: $pts pts",
                        detail = buildString {
                            if (hearts.isNotEmpty()) append("${hearts.size} Heart${if (hearts.size > 1) "s" else ""} (${hearts.size} pt)")
                            if (hearts.isNotEmpty() && qs.isNotEmpty()) append(" + ")
                            if (qs.isNotEmpty()) append("Queen of Spades (13 pts)")
                        },
                        pointsLabel = "$pts pts",
                        cards = hearts + qs,
                        highlighted = true
                    )
                }
            }
            deckId == DeckSystemIds.LATIN_40 &&
                ruleset.stringRule("scoringMode", "") == ScoringMode.CARD_POINTS_BRISCOLA.name -> {
                val pointCards = visible.filter { TrickTakingEngine.briscolaCardPoints(it) > 0 }
                val total = pointCards.sumOf { TrickTakingEngine.briscolaCardPoints(it) }
                if (total > 0) {
                    out += ScoringHandEntry(
                        title = "Latin Point Cards: $total pts",
                        detail = "Ace=11, 3=10, King=4, Knight=3, Knave=2.",
                        pointsLabel = "+$total pts",
                        cards = pointCards,
                        highlighted = true
                    )
                }
            }
            deckId == DeckSystemIds.TAROT_78 -> {
                val halfPts = visible.sumOf { TrickTakingEngine.tarotHalfPoints(it) }
                out += ScoringHandEntry(
                    title = "Tarot Card Points: ${halfPts / 2.0} pts",
                    detail = "Oudlers (Excuse, 1, 21) = 4.5 pts; Kings = 4.5; Queens = 3.5; Knights = 2.5; Jacks = 1.5.",
                    pointsLabel = "${halfPts / 2.0} pts",
                    cards = visible,
                    highlighted = halfPts >= 9
                )
            }
        }

        // Marriages (K + Q of same suit — Belote, Pinochle, Bezique, Sixty-Six, Schnapsen), only in games that score them
        for ((suit, group) in if (scoresMarriages(preset)) visible.groupBy { it.suit } else emptyMap()) {
            val king = group.firstOrNull { it.rank == 13 }
            val queen = group.firstOrNull { it.rank == 12 }
            if (king != null && queen != null) {
                out += ScoringHandEntry(
                    title = "Marriage in ${suitTitle(suit)}",
                    detail = "King + Queen of ${suitTitle(suit)} (20 pts plain / 40 pts trump in marriage games).",
                    pointsLabel = "20/40 pts",
                    cards = listOf(king, queen),
                    highlighted = true
                )
            }
        }

        // Also show highest card & any pairs/runs if nothing family-specific triggered
        if (out.isEmpty()) {
            val highest = visible.maxByOrNull { it.rank }
            if (highest != null) {
                out += ScoringHandEntry(
                    title = "Highest Card: ${highest.displayName}",
                    detail = "No special point cards or marriages in this set.",
                    cards = listOf(highest)
                )
            }
        }
        return out
    }

    private val marriageGameMarkers = listOf("marriage", "cantes", "belote", "bezique", "pinochle")

    /** True when the preset's published rules award points for King + Queen marriages. */
    private fun scoresMarriages(preset: PresetMetadata): Boolean {
        val text = listOf(preset.id, preset.summary, preset.quickRules.objective, preset.quickRules.turnFlow, preset.quickRules.scoringSummary)
            .joinToString(" ").lowercase()
        return marriageGameMarkers.any { it in text }
    }

    private fun inspectFishing(visible: List<Card>, ruleset: Ruleset): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        if (visible.first().deckSystemId == DeckSystemIds.HANAFUDA_48) {
            val yakus = FishingEngine.evaluateHanafudaYaku(visible, ruleset)
            for (y in yakus) {
                out += ScoringHandEntry(
                    title = y.name,
                    detail = "Hanafuda Yaku scoring set.",
                    pointsLabel = "+${y.points} pts",
                    highlighted = true
                )
            }
            val brights = visible.filter { it.attr("tier") == "BRIGHT" }
            if (brights.isNotEmpty()) {
                out += ScoringHandEntry(
                    title = "Bright Cards (${brights.size})",
                    detail = "3+ Brights form high-scoring Hanafuda Yaku.",
                    cards = brights,
                    highlighted = brights.size >= 3
                )
            }
            return out
        }

        val specials = visible.filter {
            (it.suit == "DIAMONDS" || it.suit == "COINS") && (it.rank == 7 || it.rank == 10) ||
                (it.suit == "SPADES" && it.rank == 2) ||
                it.rank == 14 || it.rank == 1
        }
        if (specials.isNotEmpty()) {
            out += ScoringHandEntry(
                title = "Bonus / Scoring Cards (${specials.size})",
                detail = "Aces, 7 of Diamonds/Coins (Settebello), 10♦ (Big Cassino), and 2♠ (Little Cassino).",
                cards = specials,
                highlighted = true
            )
        }
        out += detectRankGroups(visible)
        return out
    }

    private fun inspectMemoryGrid(visible: List<Card>, preset: PresetMetadata, ruleset: Ruleset): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        if (preset.id in ThirtyOneSubEngine.PRESET_IDS || preset.id.contains("thirty-one") || preset.id == "blitz" || preset.id == "scat") {
            val score = ThirtyOneSubEngine.evaluateHand(visible, ruleset)
            out += ScoringHandEntry(
                title = "Thirty-One Hand Score: $score",
                detail = "Best single-suit total (Ace=11, Face=10; three of a kind = 30.5).",
                pointsLabel = "$score",
                cards = visible,
                highlighted = score >= 28.0
            )
        } else {
            val rows = ruleset.intRule("gridRows", 2).coerceAtLeast(1)
            val cols = ruleset.intRule("gridCols", if (preset.id == "cabo-cambio") 2 else 3).coerceAtLeast(1)
            if (visible.size == rows * cols) {
                // A complete grid in slot order: score it row by row so matching columns cancel as at settlement.
                val gridPts = MemoryGridEngine.scoreGolfGrid(visible.chunked(cols), ruleset)
                out += ScoringHandEntry(
                    title = "Grid Score: $gridPts pts",
                    detail = "Lower score wins in Golf card games; matching columns cancel when enabled.",
                    pointsLabel = "$gridPts pts",
                    cards = visible
                )
            } else {
                val subtotal = MemoryGridEngine.scoreGolfGrid(listOf(visible), ruleset)
                out += ScoringHandEntry(
                    title = "Visible Cards Subtotal: $subtotal pts",
                    detail = "Partial grid: column cancellations apply only once the whole grid is known. Lower score wins in Golf card games.",
                    pointsLabel = "$subtotal pts",
                    cards = visible
                )
            }
        }
        out += detectRankGroups(visible)
        return out
    }

    private fun inspectGeneralCombinations(visible: List<Card>, prefix: String?): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        out += detectRankGroups(visible)
        out += detectFlushOrDraw(visible)
        out += detectStraightOrDraw(visible, shortDeck = false)
        if (prefix != null && out.isNotEmpty()) {
            return out.map { it.copy(title = "$prefix: ${it.title}") }
        }
        return out
    }

    private fun detectRankGroups(cards: List<Card>): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val groups = cards.groupBy { it.rank }.values.filter { it.size >= 2 }.sortedByDescending { it.size * 100 + it.first().rank }
        val pairs = groups.filter { it.size == 2 }
        if (pairs.size >= 2) {
            val topTwo = pairs.take(2).flatten()
            out += ScoringHandEntry(
                title = "Two Pair (${rankName(pairs[0].first().rank)}s & ${rankName(pairs[1].first().rank)}s)",
                detail = "Two distinct pairs among visible cards.",
                pointsLabel = "2 PAIR",
                cards = topTwo,
                highlighted = true
            )
        }
        for (g in groups) {
            val rankLabel = rankName(g.first().rank)
            val (title, badge) = when (g.size) {
                2 -> "Pair of ${rankLabel}s" to "PAIR"
                3 -> "Three of a Kind (${rankLabel}s)" to "TRIPS"
                4 -> "Four of a Kind (${rankLabel}s)" to "QUADS"
                else -> "${g.size} of a Kind (${rankLabel}s)" to "${g.size}×"
            }
            out += ScoringHandEntry(
                title = title,
                detail = "${g.size} cards of rank $rankLabel.",
                pointsLabel = badge,
                cards = g,
                highlighted = true
            )
        }
        return out
    }

    private fun detectFlushOrDraw(cards: List<Card>): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        for ((suit, group) in cards.groupBy { it.suit }) {
            if (group.size >= 5) {
                out += ScoringHandEntry(
                    title = "Flush (${suitTitle(suit)})",
                    detail = "${group.size} cards of ${suitTitle(suit)}.",
                    pointsLabel = "FLUSH",
                    cards = group.sortedByDescending { it.rank }.take(5),
                    highlighted = true
                )
            } else if (group.size >= 3) {
                out += ScoringHandEntry(
                    title = "${group.size}-Card Flush Draw (${suitTitle(suit)})",
                    detail = "${5 - group.size} more ${suitTitle(suit)} needed for a 5-card Flush.",
                    pointsLabel = "${group.size}/5 SUIT",
                    cards = group.sortedByDescending { it.rank },
                    highlighted = false
                )
            }
        }
        return out
    }

    private fun detectStraightOrDraw(cards: List<Card>, shortDeck: Boolean): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val uniqueByRank = cards.distinctBy { it.rank }.sortedBy { it.rank }
        if (uniqueByRank.size < 3) return out

        // Include Ace-low wheel copy if Ace (14) is present
        val withWheel = if (uniqueByRank.any { it.rank == 14 }) {
            val ace = uniqueByRank.first { it.rank == 14 }
            val lowAceRank = if (shortDeck) 5 else 1
            listOf(ace to lowAceRank) + uniqueByRank.map { it to it.rank }
        } else {
            uniqueByRank.map { it to it.rank }
        }

        var bestRun: List<Card> = emptyList()
        var i = 0
        while (i < withWheel.size) {
            var j = i
            while (j + 1 < withWheel.size && withWheel[j + 1].second == withWheel[j].second + 1) j++
            val run = withWheel.subList(i, j + 1).map { it.first }
            if (run.size > bestRun.size) bestRun = run
            i = j + 1
        }

        if (bestRun.size >= 5) {
            out += ScoringHandEntry(
                title = "Straight (${rankShort(bestRun.first().rank)}–${rankShort(bestRun.last().rank)})",
                detail = "${bestRun.size} consecutive ranks.",
                pointsLabel = "STRAIGHT",
                cards = bestRun.takeLast(5),
                highlighted = true
            )
        } else if (bestRun.size >= 3) {
            out += ScoringHandEntry(
                title = "${bestRun.size}-Card Sequence (${rankShort(bestRun.first().rank)}–${rankShort(bestRun.last().rank)})",
                detail = "Consecutive run of ${bestRun.size} cards (${5 - bestRun.size} away from a 5-card Straight).",
                pointsLabel = "${bestRun.size} RUN",
                cards = bestRun,
                highlighted = false
            )
        }
        return out
    }

    private fun bestHighlightingCards(cards: List<Card>, category: HandCategory): List<Card> = when (category) {
        HandCategory.HIGH_CARD -> listOfNotNull(cards.maxByOrNull { it.rank })
        HandCategory.ONE_PAIR, HandCategory.THREE_OF_A_KIND, HandCategory.FOUR_OF_A_KIND ->
            cards.groupBy { it.rank }.values.maxByOrNull { it.size * 100 + it.first().rank }.orEmpty()
        HandCategory.TWO_PAIR ->
            cards.groupBy { it.rank }.values.filter { it.size >= 2 }.sortedByDescending { it.first().rank }.take(2).flatten()
        HandCategory.FLUSH ->
            cards.groupBy { it.suit }.values.maxByOrNull { it.size }.orEmpty().sortedByDescending { it.rank }.take(5)
        HandCategory.STRAIGHT ->
            bestStraightCards(cards) ?: cards.sortedByDescending { it.rank }.take(5)
        HandCategory.STRAIGHT_FLUSH ->
            cards.groupBy { it.suit }.values.mapNotNull { bestStraightCards(it) }
                .maxByOrNull { run -> run.maxOf { it.rank } }
                ?: cards.sortedByDescending { it.rank }.take(5)
        HandCategory.FULL_HOUSE -> {
            val groups = cards.groupBy { it.rank }.values.sortedByDescending { it.size * 100 + it.first().rank }
            val trips = groups.firstOrNull { it.size >= 3 }.orEmpty().take(3)
            val pair = groups.filter { it !== groups.firstOrNull { g -> g.size >= 3 } && it.size >= 2 }
                .maxByOrNull { it.first().rank }.orEmpty().take(2)
            (trips + pair).ifEmpty { cards.sortedByDescending { it.rank }.take(5) }
        }
        else -> cards.sortedByDescending { it.rank }.take(5)
    }

    /** One card per rank of the highest five-rank run in [cards] (Ace plays high or low), or null when none exists. */
    private fun bestStraightCards(cards: List<Card>): List<Card>? {
        val byRank = cards.groupBy { it.rank }
        for (high in 14 downTo 5) {
            val ranks = (high - 4..high).map { if (it == 1) 14 else it }
            if (ranks.all { it in byRank }) return ranks.reversed().map { byRank.getValue(it).first() }
        }
        return null
    }

    private fun evaluateBlackjackTotal(cards: List<Card>): Pair<Int, Boolean> {
        var total = 0
        var aces = 0
        for (c in cards) {
            when {
                c.rank == 14 || c.rank == 1 -> { total += 11; aces++ }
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

    private fun cribbagePipValue(card: Card): Int = when {
        card.rank == 14 -> 1
        card.rank >= 10 -> 10
        else -> card.rank
    }

    private fun cribbageOrder(card: Card): Int = if (card.rank == 14) 1 else card.rank

    private fun rankName(rank: Int): String = when (rank) {
        1, 14 -> "Ace"
        11 -> "Jack"
        12 -> "Queen"
        13 -> "King"
        else -> rank.toString()
    }

    private fun rankShort(rank: Int): String = when (rank) {
        1, 14 -> "A"
        11 -> "J"
        12 -> "Q"
        13 -> "K"
        else -> rank.toString()
    }

    private fun suitTitle(suit: String): String =
        suit.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}
