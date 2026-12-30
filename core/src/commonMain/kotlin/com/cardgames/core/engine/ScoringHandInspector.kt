package com.cardgames.core.engine

import com.cardgames.core.catalog.CardNames
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.games.TableGame
import com.cardgames.core.model.Ruleset
import com.cardgames.core.table.TableControls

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
 * Its texts are the catalog's `hands` section.
 */
object ScoringHandInspector {

    /** How a hand is made in games whose published Ruleset doesn't say, because the game itself always plays it so. */
    private val HAND_RULES = mapOf(
        "plo5-courchevel" to mapOf("exactHoleCards" to "2"),
        "sviten-special" to mapOf("exactHoleCards" to "2"),
        "manila-holdem" to mapOf("exactHoleCards" to "2", "rankingSystem" to "SHORT_DECK_6_PLUS")
    )

    fun inspect(
        heading: String,
        cards: List<Card>,
        extraContextCards: List<Card> = emptyList(),
        preset: PresetMetadata,
        ruleset: Ruleset,
        loc: String = "en"
    ): ScoringHandInspection {
        val visible = cards.filterNot { TableGame.isFaceDown(it) }.distinctBy { it.id }
        // Cards on the table that no hand can use, such as a discard pile or the dealer's own card, don't count.
        val context = if (!TableControls.forGame(preset, ruleset).sharesTableCards) emptyList()
        else extraContextCards.filter { c -> !TableGame.isFaceDown(c) && visible.none { it.id == c.id } }

        if (visible.isEmpty()) {
            return ScoringHandInspection(
                heading = heading,
                subtitle = hand("noCards", loc),
                inspectedCards = emptyList(),
                entries = emptyList()
            )
        }

        val entries = when (preset.familyId) {
            PokerVyingEngine.FAMILY_ID ->
                if (preset.id == "schwimmen-blitz") inspectThirtyOne(visible, ruleset, loc)
                else inspectPoker(visible, context, preset, ruleset.copy(houseRules = ruleset.houseRules + HAND_RULES[preset.id].orEmpty()), loc)
            LayoutAddingEngine.FAMILY_ID -> inspectLayoutAndCribbage(visible, context, preset, loc)
            RummyMeldingEngine.FAMILY_ID -> inspectRummy(visible, preset, ruleset, loc)
            TrickTakingEngine.FAMILY_ID -> inspectTrickTaking(visible, preset, ruleset, loc)
            FishingEngine.FAMILY_ID -> inspectFishing(visible, ruleset, preset, loc)
            MemoryGridEngine.FAMILY_ID ->
                if (preset.id == "whisky-poker") inspectPoker(visible, context, preset, ruleset, loc)
                else inspectMemoryGrid(visible, preset, ruleset, loc)
            // Every combination here is played from a full hand, so cards short of one mean nothing.
            else -> inspectGeneralCombinations(visible, loc).filter { it.highlighted }
        }

        val subtitle = buildString {
            append(hand("cardCount", loc, visible.size))
            if (context.isNotEmpty()) append(" • ").append(hand("tableCount", loc, context.size))
            append(" • ").append(CatalogLocalizationRegistry.resolvePreset(preset.id, loc)?.displayName ?: preset.displayName)
        }

        return ScoringHandInspection(
            heading = heading,
            subtitle = subtitle,
            inspectedCards = visible,
            entries = entries.ifEmpty {
                listOf(
                    ScoringHandEntry(
                        title = hand("nothingYet", loc),
                        detail = highCard(visible.maxBy { it.rank }, loc)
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
        ruleset: Ruleset,
        loc: String = "en"
    ): String? {
        if (cards.isEmpty()) return null
        val inspection = inspect(
            heading = "",
            cards = cards,
            extraContextCards = extraContextCards,
            preset = preset,
            ruleset = ruleset,
            loc = loc
        )
        val top = inspection.entries.firstOrNull { it.highlighted } ?: return null
        return top.pointsLabel?.takeIf { it.isNotBlank() } ?: top.title.substringBefore(":").take(16)
    }

    private fun inspectPoker(
        visible: List<Card>,
        board: List<Card>,
        preset: PresetMetadata,
        ruleset: Ruleset,
        loc: String
    ): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val combined = visible + board

        // Specialized comparing games inside PokerVying
        if (preset.id.contains("blackjack") || BlackjackTableSubEngine.isBlackjackPreset(preset.id)) {
            val total = BlackjackTableSubEngine.evaluateTotal(visible)
            out += ScoringHandEntry(
                title = when {
                    total.first > 21 -> hand("bust", loc, total.first)
                    total.first == 21 && visible.size == 2 -> hand("naturalBlackjack", loc)
                    total.second -> hand("soft", loc, total.first)
                    else -> hand("handTotal", loc, total.first)
                },
                detail = if (total.second) hand("softDetail", loc, total.first - 10) else hand("blackjackDetail", loc),
                pointsLabel = "${total.first}",
                cards = visible,
                highlighted = total.first <= 21
            )
            return out
        }

        if (preset.id == "baccarat" || preset.id == "chemin-de-fer") {
            val res = PokerVyingEngine.evaluateBaccaratHand(visible)
            out += ScoringHandEntry(
                title = hand(if (res.isNatural) "natural" else "baccaratTotal", loc, res.total),
                detail = hand("baccaratDetail", loc),
                pointsLabel = "${res.total}",
                cards = visible,
                highlighted = res.isNatural
            )
            return out
        }

        if (visible.firstOrNull()?.deckSystemId == DeckSystemIds.KABUFUDA_40) {
            val eval = PokerVyingEngine.evaluateOichoKabu(visible)
            out += ScoringHandEntry(
                title = when {
                    visible.size == 3 && visible.all { it.rank == visible.first().rank } -> hand("arashi", loc, visible.first().rank)
                    eval.moduloTotal == 9 -> "Kabu (9)"
                    eval.specialName != null -> "Shikuppin (4-9)"
                    else -> hand("kabuTotal", loc, eval.moduloTotal)
                },
                detail = hand("kabuDetail", loc),
                pointsLabel = "${eval.moduloTotal}",
                cards = visible,
                highlighted = eval.specialName != null || eval.moduloTotal >= 8
            )
            return out
        }

        if (preset.id.contains("truco")) {
            val envido = PokerVyingEngine.trucoEnvidoScore(visible)
            out += ScoringHandEntry(
                title = hand("envidoScore", loc, envido),
                detail = hand("envidoDetail", loc),
                pointsLabel = points(envido, loc),
                cards = visible,
                highlighted = envido >= 25
            )
            return out
        }

        // Wild cards active in this visible set
        val wilds = combined.filter { PokerVyingEngine.isWildCard(it, ruleset) }
        if (wilds.isNotEmpty()) {
            out += ScoringHandEntry(
                title = hand("wildCards", loc, wilds.size),
                detail = hand("wildDetail", loc),
                pointsLabel = hand("wildBadge", loc),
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
                out += ScoringHandEntry(
                    title = hand(if (board.isNotEmpty()) "bestWithBoard" else "bestHand", loc, pokerHandName(eval, ranking, loc)),
                    detail = hand(if (eval.category == HandCategory.HIGH_CARD && ranking.namesHighCards()) "noPairYet" else "strongest", loc),
                    pointsLabel = badge(eval.category.label, "poker${eval.category.name}", loc),
                    cards = eval.selectedCards,
                    highlighted = eval.category != HandCategory.HIGH_CARD
                )
            }
            if (ranking == PokerRankingSystem.HI_LO_8_OR_BETTER || ruleset.boolRule("splitPotHiLo", false) || ruleset.boolRule("hiLoSplit", false)) {
                val low = PokerVyingEngine.evaluateHiLoLowQualifier(
                    holeCards = visible,
                    communityCards = board,
                    exactHoleCards = PokerVyingEngine.effectiveExactHoleCards(ruleset)
                )
                out += if (low != null) {
                    ScoringHandEntry(
                        title = hand("lowQualifies", loc),
                        detail = hand("lowQualifiesDetail", loc) + " " + hand("lowHand", loc, CardNames.rank(low.selectedCards.first(), loc)),
                        pointsLabel = hand("lowBadge", loc),
                        cards = low.selectedCards,
                        highlighted = true
                    )
                } else {
                    ScoringHandEntry(
                        title = hand("noLow", loc),
                        detail = hand("noLowDetail", loc)
                    )
                }
            }
        }

        // Breakdown of every scoring combo & draw visible right now (especially helpful on 2–4 visible cards in Stud/Hold'em!)
        out += detectRankGroups(visible, loc)
        out += detectFlushOrDraw(visible, loc)
        out += detectStraightOrDraw(visible, shortDeck = ranking == PokerRankingSystem.SHORT_DECK_6_PLUS, loc)

        return out.distinctBy { it.title to it.cards.map { c -> c.id } }
    }

    private fun inspectLayoutAndCribbage(
        visible: List<Card>,
        context: List<Card>,
        preset: PresetMetadata,
        loc: String
    ): List<ScoringHandEntry> {
        if (!preset.id.contains("cribbage")) {
            return inspectGeneralCombinations(visible, loc)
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
                        title = hand("fifteen", loc),
                        detail = subset.joinToString(" + ") { CardNames.shortName(it, loc) } + " = 15",
                        pointsLabel = points("+2", loc),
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
                val (name, pts) = when (group.size) {
                    2 -> "pairOf" to 2
                    3 -> "pairRoyal" to 6
                    else -> "doublePairRoyal" to 12
                }
                totalPts += pts
                out += ScoringHandEntry(
                    title = hand(name, loc, CardNames.rank(group.first(), loc)),
                    detail = hand("cardsOfRank", loc, group.size, CardNames.rank(group.first(), loc)),
                    pointsLabel = points("+$pts", loc),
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
                val label = if (mult > 1) hand("runsOf", loc, mult, len) else hand("runOf", loc, len)
                out += ScoringHandEntry(
                    title = label,
                    detail = hand("ranksInRow", loc, runCards.joinToString(", ") { rankShort(it.rank) }),
                    pointsLabel = points("+$pts", loc),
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
                title = hand("cardFlush", loc, pts),
                detail = hand("cardsOfSuit", loc, pts, suitTitle(handPart.first().suit, loc)),
                pointsLabel = points("+$pts", loc),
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
                    title = hand("hisNobs", loc),
                    detail = hand("nobsDetail", loc, CardNames.shortName(nobs, loc), suitTitle(starter.suit, loc)),
                    pointsLabel = hand("onePoint", loc),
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
                    title = hand(if (preDiscard) "cribPreview" else "cribTotal", loc, totalPts),
                    detail = if (preDiscard) hand("cribPreviewDetail", loc, visible.size) else hand("combinationCount", loc, out.size),
                    pointsLabel = points(totalPts, loc),
                    highlighted = true
                )
            )
        }
        return out
    }

    private fun inspectRummy(visible: List<Card>, preset: PresetMetadata, ruleset: Ruleset, loc: String): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        // The game itself says what may be laid down and what a card left over costs, since every rummy differs.
        val layout = GameRegistry.layOut(preset, ruleset, visible) ?: return inspectGeneralCombinations(visible, loc)
        val usedIds = layout.melds.flatMap { m -> m.cards.map { it.id } }.toSet()

        for (meld in layout.melds) {
            // The rank or suit most cards of the meld share is what it is made of; the others stand in. A Seven that Hoola lets lie alone reads as its rank.
            if (!meld.run || meld.cards.size == 1) {
                val natural = meld.cards.groupBy { it.rank }.values.maxBy { it.size }.first()
                out += ScoringHandEntry(
                    title = hand("setOf", loc, CardNames.rank(natural, loc)),
                    detail = hand("cardsOfRank", loc, meld.cards.size, CardNames.rank(natural, loc)),
                    pointsLabel = hand("setBadge", loc),
                    cards = meld.cards,
                    highlighted = true
                )
            } else {
                val natSuit = meld.cards.groupBy { it.suit }.values.maxBy { it.size }.first().suit
                out += ScoringHandEntry(
                    title = hand("runSuit", loc, meld.cards.size, suitTitle(natSuit, loc)),
                    detail = meld.cards.joinToString(" – ") { rankShort(it.rank) },
                    pointsLabel = hand("runBadge", loc),
                    cards = meld.cards,
                    highlighted = true
                )
            }
        }

        val deadwoodPts = layout.points ?: return out
        val deadwoodCards = visible.filter { it.id !in usedIds }
        out += ScoringHandEntry(
            title = if (deadwoodPts == 0) hand("noDeadwood", loc) else hand("deadwood", loc, deadwoodPts),
            detail = if (deadwoodCards.isEmpty()) hand("allMelded", loc) else hand("unmatched", loc, deadwoodCards.size),
            pointsLabel = points(deadwoodPts, loc),
            cards = deadwoodCards,
            highlighted = deadwoodPts == 0
        )
        return out
    }

    private fun inspectTrickTaking(visible: List<Card>, preset: PresetMetadata, ruleset: Ruleset, loc: String): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val deckId = visible.first().deckSystemId

        when {
            preset.id.contains("hearts") -> {
                val hearts = visible.filter { it.suit == "HEARTS" }
                val qs = visible.filter { it.suit == "SPADES" && it.rank == 12 }
                val pts = hearts.size + qs.size * 13
                if (pts > 0) {
                    out += ScoringHandEntry(
                        title = hand("penalty", loc, pts),
                        detail = listOfNotNull(
                            hearts.takeIf { it.isNotEmpty() }?.let { "${suitTitle("HEARTS", loc)} ×${it.size}" },
                            qs.firstOrNull()?.let { "${CardNames.shortName(it, loc)} (${points(13, loc)})" }
                        ).joinToString(" + "),
                        pointsLabel = points(pts, loc),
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
                        title = hand("latinPoints", loc, total),
                        detail = LATIN_CARD_POINTS.joinToString(", ") { (rank, value) -> "${rank.toIntOrNull() ?: hand("rank_$rank", loc)} = $value" },
                        pointsLabel = points("+$total", loc),
                        cards = pointCards,
                        highlighted = true
                    )
                }
            }
            deckId == DeckSystemIds.TAROT_78 -> {
                val halfPts = visible.sumOf { TrickTakingEngine.tarotHalfPoints(it) }
                out += ScoringHandEntry(
                    title = hand("tarotPoints", loc, (halfPts / 2.0).toString()),
                    detail = hand("tarotDetail", loc),
                    pointsLabel = points(halfPts / 2.0, loc),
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
                    title = hand("marriage", loc, suitTitle(suit, loc)),
                    detail = hand("marriageDetail", loc, CardNames.shortName(king, loc), CardNames.shortName(queen, loc)),
                    // The 80-card pack counts in ones where the others count in tens.
                    pointsLabel = points(if (preset.id == "double-deck-pinochle") "2/4" else "20/40", loc),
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
                    title = highCard(highest, loc),
                    detail = hand("noSpecial", loc),
                    cards = listOf(highest)
                )
            }
        }
        return out
    }

    /** What the ranks of a Briscola pack count, by rank name or number. */
    private val LATIN_CARD_POINTS = listOf("ace" to 11, "3" to 10, "king" to 4, "knight" to 3, "knave" to 2)

    private val marriageGameMarkers = listOf("marriage", "cantes", "belote", "bezique", "pinochle")

    /** True when the preset's published rules award points for King + Queen marriages. */
    private fun scoresMarriages(preset: PresetMetadata): Boolean {
        val text = listOf(preset.id, preset.summary, preset.quickRules.objective, preset.quickRules.turnFlow, preset.quickRules.scoringSummary)
            .joinToString(" ").lowercase()
        return marriageGameMarkers.any { it in text }
    }

    private fun inspectFishing(visible: List<Card>, ruleset: Ruleset, preset: PresetMetadata, loc: String): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        if (visible.first().deckSystemId == DeckSystemIds.HANAFUDA_48) {
            val yakus = if (preset.id == "go-stop-hwatu") {
                FishingEngine.evaluateGoStopYaku(visible)
            } else {
                FishingEngine.evaluateHanafudaYaku(visible, ruleset)
            }
            for (y in yakus) {
                out += ScoringHandEntry(
                    title = yakuName(y.name, loc),
                    detail = hand("yakuDetail", loc),
                    pointsLabel = points("+${y.points}", loc),
                    highlighted = true
                )
            }
            val brights = visible.filter { it.attr("tier") == "BRIGHT" }
            if (brights.isNotEmpty()) {
                out += ScoringHandEntry(
                    title = hand("brightCards", loc, brights.size),
                    detail = hand("brightDetail", loc),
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
                title = hand("bonusCards", loc, specials.size),
                detail = hand("bonusDetail", loc),
                cards = specials,
                highlighted = true
            )
        }
        out += detectRankGroups(visible, loc)
        return out
    }

    private fun inspectMemoryGrid(visible: List<Card>, preset: PresetMetadata, ruleset: Ruleset, loc: String): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        if (preset.id in ThirtyOneSubEngine.PRESET_IDS || preset.id.contains("thirty-one") || preset.id == "blitz" || preset.id == "scat") {
            out += inspectThirtyOne(visible, ruleset, loc)
        } else {
            val rows = ruleset.intRule("gridRows", 2).coerceAtLeast(1)
            val cols = ruleset.intRule("gridCols", if (preset.id == "cabo-cambio") 2 else 3).coerceAtLeast(1)
            if (visible.size == rows * cols) {
                // A complete grid in slot order: score it row by row so matching columns cancel as at settlement.
                val gridPts = MemoryGridEngine.scoreGolfGrid(visible.chunked(cols), ruleset)
                out += ScoringHandEntry(
                    title = hand("gridScore", loc, gridPts),
                    detail = hand("gridDetail", loc),
                    pointsLabel = points(gridPts, loc),
                    cards = visible
                )
            } else {
                val subtotal = MemoryGridEngine.scoreGolfGrid(listOf(visible), ruleset)
                out += ScoringHandEntry(
                    title = hand("visibleTotal", loc, subtotal),
                    detail = hand("visibleDetail", loc),
                    pointsLabel = points(subtotal, loc),
                    cards = visible
                )
            }
        }
        out += detectRankGroups(visible, loc)
        return out
    }

    private fun inspectThirtyOne(visible: List<Card>, ruleset: Ruleset, loc: String): List<ScoringHandEntry> {
        val score = ThirtyOneSubEngine.evaluateHand(visible, ruleset)
        return listOf(ScoringHandEntry(
            title = hand("thirtyOne", loc, score.toString()),
            detail = hand("thirtyOneDetail", loc),
            pointsLabel = "$score",
            cards = visible,
            highlighted = score >= 28.0
        ))
    }

    private fun inspectGeneralCombinations(visible: List<Card>, loc: String): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        out += detectRankGroups(visible, loc)
        out += detectFlushOrDraw(visible, loc)
        out += detectStraightOrDraw(visible, shortDeck = false, loc)
        return out
    }

    private fun detectRankGroups(cards: List<Card>, loc: String): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        val groups = cards.groupBy { it.rank }.values.filter { it.size >= 2 }.sortedByDescending { it.size * 100 + it.first().rank }
        val pairs = groups.filter { it.size == 2 }
        if (pairs.size >= 2) {
            val topTwo = pairs.take(2).flatten()
            out += ScoringHandEntry(
                title = hand("twoPair", loc, CardNames.rank(pairs[0].first(), loc), CardNames.rank(pairs[1].first(), loc)),
                detail = hand("twoPairDetail", loc),
                pointsLabel = badge("2 PAIR", "pokerTWO_PAIR", loc),
                cards = topTwo,
                highlighted = true
            )
        }
        for (g in groups) {
            val rankLabel = CardNames.rank(g.first(), loc)
            val (title, badge) = when (g.size) {
                2 -> hand("pairOf", loc, rankLabel) to badge("PAIR", "pokerONE_PAIR", loc)
                3 -> hand("threeOf", loc, rankLabel) to badge("TRIPS", "pokerTHREE_OF_A_KIND", loc)
                4 -> hand("fourOf", loc, rankLabel) to badge("QUADS", "pokerFOUR_OF_A_KIND", loc)
                else -> hand("manyOf", loc, g.size, rankLabel) to "${g.size}×"
            }
            out += ScoringHandEntry(
                title = title,
                detail = hand("cardsOfRank", loc, g.size, rankLabel),
                pointsLabel = badge,
                cards = g,
                highlighted = true
            )
        }
        return out
    }

    private fun detectFlushOrDraw(cards: List<Card>, loc: String): List<ScoringHandEntry> {
        val out = mutableListOf<ScoringHandEntry>()
        for ((suit, group) in cards.groupBy { it.suit }) {
            if (group.size >= 5) {
                out += ScoringHandEntry(
                    title = hand("flush", loc, suitTitle(suit, loc)),
                    detail = hand("cardsOfSuit", loc, group.size, suitTitle(suit, loc)),
                    pointsLabel = badge("FLUSH", "pokerFLUSH", loc),
                    cards = group.sortedByDescending { it.rank }.take(5),
                    highlighted = true
                )
            } else if (group.size >= 3) {
                out += ScoringHandEntry(
                    title = hand("flushDraw", loc, group.size, suitTitle(suit, loc)),
                    detail = hand("flushNeeds", loc, 5 - group.size, suitTitle(suit, loc)),
                    pointsLabel = "${group.size}/5",
                    cards = group.sortedByDescending { it.rank },
                    highlighted = false
                )
            }
        }
        return out
    }

    private fun detectStraightOrDraw(cards: List<Card>, shortDeck: Boolean, loc: String): List<ScoringHandEntry> {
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
                title = hand("straight", loc, "${rankShort(bestRun.first().rank)}–${rankShort(bestRun.last().rank)}"),
                detail = hand("ranksInRow", loc, bestRun.joinToString(", ") { rankShort(it.rank) }),
                pointsLabel = badge("STRAIGHT", "pokerSTRAIGHT", loc),
                cards = bestRun.takeLast(5),
                highlighted = true
            )
        } else if (bestRun.size >= 3) {
            out += ScoringHandEntry(
                title = hand("sequence", loc, bestRun.size, "${rankShort(bestRun.first().rank)}–${rankShort(bestRun.last().rank)}"),
                detail = hand("straightNeeds", loc, 5 - bestRun.size),
                pointsLabel = "${bestRun.size}/5",
                cards = bestRun,
                highlighted = false
            )
        }
        return out
    }


    private fun cribbagePipValue(card: Card): Int = when {
        card.rank == 14 -> 1
        card.rank >= 10 -> 10
        else -> card.rank
    }

    private fun cribbageOrder(card: Card): Int = if (card.rank == 14) 1 else card.rank

    private fun rankShort(rank: Int): String = when (rank) {
        1, 14 -> "A"
        11 -> "J"
        12 -> "Q"
        13 -> "K"
        else -> rank.toString()
    }

    private fun suitTitle(suit: String, loc: String): String = GameplayLocalization.suitName(suit, loc)

    private fun hand(key: String, loc: String, vararg args: Any?): String =
        if (args.isEmpty()) GameplayLocalization.text("hands", key, loc) else GameplayLocalization.format("hands", key, loc, *args)

    private fun points(value: Any, loc: String): String = hand("points", loc, value.toString())

    private fun highCard(card: Card, loc: String): String =
        GameplayLocalization.format("games", "highCardOf", loc, CardNames.shortName(card, loc))

    private fun isEnglish(loc: String): Boolean = CatalogLocalizationRegistry.resolveEffectiveLocale(loc).code == "en"

    /** A badge that is [english] to English readers and the catalog's `games` text [key] to others. */
    private fun badge(english: String, key: String, loc: String): String =
        if (isEnglish(loc)) english else GameplayLocalization.text("games", key, loc)

    /** False for rankings where every hand is filed under [HandCategory.HIGH_CARD], paired or not. */
    private fun PokerRankingSystem.namesHighCards(): Boolean =
        this != PokerRankingSystem.BADUGI && !name.startsWith("LOWBALL")

    private fun pokerHandName(eval: EvaluatedHand, ranking: PokerRankingSystem, loc: String): String = when {
        ranking == PokerRankingSystem.BADUGI -> GameplayLocalization.format("events", "badugiFormat", loc, eval.scoreVector.first())
        isEnglish(loc) -> eval.description
        ranking == PokerRankingSystem.THREE_CARD_TEEN_PATTI ->
            GameplayLocalization.text("games", THREE_CARD_HANDS[eval.category] ?: "threeHigh", loc)
        !ranking.namesHighCards() -> hand("lowball", loc)
        else -> GameplayLocalization.text("games", "poker${eval.category.name}", loc)
    }

    private val THREE_CARD_HANDS = mapOf(
        HandCategory.THREE_OF_A_KIND to "threePrial",
        HandCategory.STRAIGHT_FLUSH to "threeRunningFlush",
        HandCategory.STRAIGHT to "threeRun",
        HandCategory.FLUSH to "threeColour",
        HandCategory.ONE_PAIR to "threePair"
    )

    private fun yakuName(english: String, loc: String): String {
        if (isEnglish(loc)) return english
        val key = YAKU_KEYS[english] ?: return english
        return if (key.startsWith("flower_")) GameplayLocalization.text("games", key, loc) else hand(key, loc)
    }

    /** The catalog's names for the Yaku of [FishingEngine], which are English with the native name after them. */
    private val YAKU_KEYS = mapOf(
        "Five Brights (Gokō)" to "flower_fiveBrights",
        "Four Brights (Shikō)" to "flower_fourBrights",
        "Rainy Four Brights (Ame-Shikō)" to "flower_rainyFour",
        "Three Brights (Sankō)" to "flower_threeBrights",
        "Boar-Deer-Butterflies (Inoshikachō)" to "flower_boarDeerButterfly",
        "Poetry Ribbons (Akatan)" to "flower_poetryRibbons",
        "Blue Ribbons (Aotan)" to "flower_blueRibbons",
        "Cherry Blossom Viewing (Hanami-zake)" to "flower_flowerViewing",
        "Moon Viewing (Tsukimi-zake)" to "flower_moonViewing",
        "Animals (Tane)" to "flower_animals",
        "Ribbons (Tanzaku)" to "flower_ribbons",
        "Chaff (Kasu)" to "flower_chaff",
        "Five Brights (Ogwang)" to "flower_fiveBrights",
        "Four Brights (Sagwang)" to "flower_fourBrights",
        "Rainy Three Brights (Bigwang)" to "rainyThree",
        "Three Brights (Samgwang)" to "flower_threeBrights",
        "Godori (Five Birds)" to "flower_godori",
        "Hongdan (Red Poetry Ribbons)" to "flower_poetryRibbons",
        "Cheongdan (Blue Ribbons)" to "flower_blueRibbons",
        "Chodan (Grass Ribbons)" to "grassRibbons",
        "Yeol (Animals)" to "flower_animals",
        "Tti (Ribbons)" to "flower_ribbons",
        "Pi (Junk)" to "flower_chaff"
    )
}
