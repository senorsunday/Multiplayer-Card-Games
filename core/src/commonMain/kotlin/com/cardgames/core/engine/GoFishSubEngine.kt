package com.cardgames.core.engine

import com.cardgames.core.deck.Card
import com.cardgames.core.model.Ruleset

/**
 * One Deal of Go Fish.
 *
 * [books] holds the ranks each seat has laid down. [askedBy] remembers, per rank, the last seat
 * that asked for it out loud, which every player heard; the AI uses it the way a person would.
 * [pendingRank] is set between choosing a rank and choosing whom to ask, at tables of 3 or more.
 */
/**
 * Structured outcome of the last Go Fish action, used by UI and log formatters to render
 * localized messages instead of parsing English strings.
 */
sealed class GoFishEvent {
    data class HandedCards(
        val targetSeat: Int,
        val askerSeat: Int,
        val count: Int,
        val rank: Int,
        val bookedRanks: List<Int>,
        val nextSeat: Int?,
        val asksAgain: Boolean
    ) : GoFishEvent()

    data class Fished(
        val askerSeat: Int,
        val targetSeat: Int?,
        val wantedRank: Int?,
        val drawnRank: Int?,
        val stockEmpty: Boolean,
        val luckyDraw: Boolean,
        val goesAgain: Boolean,
        val bookedRanks: List<Int>
    ) : GoFishEvent()
}

data class GoFishDealState(
    val seatCount: Int,
    val hands: Map<Int, List<Card>>,
    val stock: List<Card>,
    val books: Map<Int, List<Int>>,
    val activeSeatIndex: Int,
    val bookSize: Int,
    val noBluff: Boolean,
    /** How many cards of each rank the deck holds. */
    val deckRankCounts: Map<Int, Int>,
    val pendingRank: Int? = null,
    val askedBy: Map<Int, Int> = emptyMap(),
    val lastNote: String = "",
    val lastEvent: GoFishEvent? = null
) {
    val isDealComplete: Boolean
        // With the stock gone, a lone seat holding cards has no one left to ask, and once no rank
        // left in hand has enough cards for a book (a short deck) no ask can change the score.
        get() = stock.isEmpty() && (hands.values.count { it.isNotEmpty() } <= 1 || !anyBookStillPossible())

    private fun anyBookStillPossible(): Boolean =
        hands.values.flatten().groupingBy { it.rank }.eachCount().values.any { it >= bookSize }

    fun bookCount(seat: Int): Int = books[seat]?.size ?: 0
}

/**
 * Go Fish: ask an opponent for a rank; they hand over every card of it and you ask again, or you
 * "Go Fish" from the stock. Books are laid down as soon as they form.
 *
 * House rules:
 *  - `goFishNoBluff` (default on): you may only ask for a rank you hold. Off lets you ask for any
 *    rank still in play, so an ask can be a bluff.
 *  - `goFishTwoCardBooks` (default off): a book is a pair instead of all four of a rank.
 */
object GoFishSubEngine {
    val PRESET_IDS = setOf("go-fish")
    const val NO_BLUFF_RULE = "goFishNoBluff"
    const val TWO_CARD_BOOKS_RULE = "goFishTwoCardBooks"

    fun rankLabel(rank: Int): String = when (rank) {
        1, 14 -> "A"
        11 -> "J"
        12 -> "Q"
        13 -> "K"
        else -> rank.toString()
    }

    fun createDeal(ruleset: Ruleset, seatCount: Int, shuffledCards: List<Card>): GoFishDealState {
        val handSize = ruleset.intRule("initialHandSize", if (seatCount <= 3) 7 else 5)
            .coerceAtMost(shuffledCards.size / seatCount)
        val hands = (0 until seatCount).associateWith { s ->
            (0 until handSize).map { shuffledCards[it * seatCount + s] }
        }
        val stock = shuffledCards.drop(handSize * seatCount)
        val rankCounts = shuffledCards.groupingBy { it.rank }.eachCount()
        // Jokers can never book, so they must not shrink the book size of the ordinary ranks.
        val bookableCounts = shuffledCards.filter { it.suit != "JOKER" }.groupingBy { it.rank }.eachCount()
        var st = GoFishDealState(
            seatCount = seatCount,
            hands = hands,
            stock = stock,
            books = (0 until seatCount).associateWith { emptyList() },
            activeSeatIndex = 0,
            bookSize = bookSizeFor(ruleset, bookableCounts),
            noBluff = ruleset.boolRule(NO_BLUFF_RULE, true),
            deckRankCounts = rankCounts
        )
        for (s in 0 until seatCount) st = layDownBooks(st, s)
        return startTurn(st, 0)
    }

    /**
     * Four of a kind, or a pair with the two-card house rule. A deck with fewer suits than that
     * (say two suits) plays with books as big as each rank's count, but never smaller than a pair.
     */
    fun bookSizeFor(ruleset: Ruleset, rankCounts: Map<Int, Int>): Int {
        val wanted = if (ruleset.boolRule(TWO_CARD_BOOKS_RULE, false)) 2 else 4
        val fewest = rankCounts.values.minOrNull() ?: wanted
        return wanted.coerceAtMost(maxOf(2, fewest))
    }

    /** Ranks [seat] may ask for right now. */
    fun askableRanks(st: GoFishDealState, seat: Int): List<Int> {
        val hand = st.hands[seat].orEmpty()
        if (hand.isEmpty()) return emptyList()
        return if (st.noBluff) {
            hand.map { it.rank }.distinct().sorted()
        } else {
            // Any rank that still has cards outside the books, held or not.
            val booked = st.books.values.flatten().groupingBy { it }.eachCount()
            st.deckRankCounts.keys.sorted().filter { (booked[it] ?: 0) * st.bookSize < st.deckRankCounts.getValue(it) }
        }
    }

    /** Opponents [seat] may ask: everyone else who still holds cards. */
    fun askableSeats(st: GoFishDealState, seat: Int): List<Int> =
        (0 until st.seatCount).filter { it != seat && st.hands[it].orEmpty().isNotEmpty() }

    /** Picks the rank to ask for. At a two-seat table the ask happens at once. */
    fun chooseRank(st: GoFishDealState, seat: Int, rank: Int, seatName: (Int) -> String): GoFishDealState {
        require(!st.isDealComplete && seat == st.activeSeatIndex) { "Not your turn" }
        require(rank in askableRanks(st, seat)) {
            if (st.noBluff) "You can only ask for a rank you hold" else "That rank is already booked"
        }
        val targets = askableSeats(st, seat)
        if (targets.size == 1) return ask(st, seat, targets.single(), rank, seatName)
        return st.copy(pendingRank = rank)
    }

    fun cancelRank(st: GoFishDealState, seat: Int): GoFishDealState {
        require(seat == st.activeSeatIndex) { "Not your turn" }
        return st.copy(pendingRank = null)
    }

    /** The seat with no one to ask (everyone else is out of cards) simply fishes. */
    fun fishWithoutAsking(st: GoFishDealState, seat: Int, seatName: (Int) -> String): GoFishDealState {
        require(!st.isDealComplete && seat == st.activeSeatIndex) { "Not your turn" }
        require(askableSeats(st, seat).isEmpty()) { "Ask someone first" }
        return fish(st, seat, targetSeat = null, wantedRank = null, prefix = "${seatName(seat)} has no one to ask", seatName = seatName)
    }

    fun ask(st: GoFishDealState, seat: Int, target: Int, rank: Int, seatName: (Int) -> String): GoFishDealState {
        require(!st.isDealComplete && seat == st.activeSeatIndex) { "Not your turn" }
        require(target in askableSeats(st, seat)) { "You can't ask that seat" }
        require(rank in askableRanks(st, seat)) {
            if (st.noBluff) "You can only ask for a rank you hold" else "That rank is already booked"
        }
        val label = rankLabel(rank)
        val asked = st.copy(pendingRank = null, askedBy = st.askedBy + (rank to seat))
        val given = asked.hands.getValue(target).filter { it.rank == rank }
        if (given.isEmpty()) {
            return fish(asked, seat, targetSeat = target, wantedRank = rank, prefix = "${seatName(target)} says Go Fish! (no ${label}s)", seatName = seatName)
        }
        val moved = asked.copy(
            hands = asked.hands +
                (target to asked.hands.getValue(target) - given.toSet()) +
                (seat to asked.hands.getValue(seat) + given)
        )
        val booked = layDownBooks(moved, seat)
        val addedBooks = booked.books.getValue(seat).drop(moved.books.getValue(seat).size)
        val note = "${seatName(target)} hands ${seatName(seat)} ${given.size}× $label" +
            bookNote(moved, booked, seat, seatName) + "."
        // A seat that runs dry mid-turn refills from the stock, or its turn ends.
        val resolved = if (booked.hands.getValue(seat).isEmpty()) startTurn(booked, seat) else booked
        // Name whoever actually plays next, which is only the asker if it still holds cards.
        val turnNote = when {
            resolved.isDealComplete -> ""
            resolved.activeSeatIndex == seat -> " ${seatName(seat)} asks again."
            else -> " ${seatName(resolved.activeSeatIndex)} is up."
        }
        val event = GoFishEvent.HandedCards(
            targetSeat = target,
            askerSeat = seat,
            count = given.size,
            rank = rank,
            bookedRanks = addedBooks,
            nextSeat = if (resolved.isDealComplete) null else resolved.activeSeatIndex,
            asksAgain = !resolved.isDealComplete && resolved.activeSeatIndex == seat
        )
        return resolved.copy(lastNote = note + turnNote, lastEvent = event)
    }

    private fun fish(
        st: GoFishDealState,
        seat: Int,
        targetSeat: Int?,
        wantedRank: Int?,
        prefix: String,
        seatName: (Int) -> String
    ): GoFishDealState {
        if (st.stock.isEmpty()) {
            val event = GoFishEvent.Fished(
                askerSeat = seat,
                targetSeat = targetSeat,
                wantedRank = wantedRank,
                drawnRank = null,
                stockEmpty = true,
                luckyDraw = false,
                goesAgain = false,
                bookedRanks = emptyList()
            )
            return startTurn(st.copy(lastNote = "$prefix. The stock is empty.", lastEvent = event), next(st, seat))
        }
        val drawn = st.stock.first()
        val drew = st.copy(stock = st.stock.drop(1), hands = st.hands + (seat to st.hands.getValue(seat) + drawn))
        val booked = layDownBooks(drew, seat)
        val addedBooks = booked.books.getValue(seat).drop(drew.books.getValue(seat).size)
        val luck = wantedRank != null && drawn.rank == wantedRank
        val resolved = if (luck && booked.hands.getValue(seat).isNotEmpty()) booked
        else if (luck) startTurn(booked, seat)
        else startTurn(booked, next(booked, seat))
        // "Goes again" only when the lucky seat really keeps the turn (not when the deal just ended).
        val goesAgain = luck && !resolved.isDealComplete && resolved.activeSeatIndex == seat
        val note = "$prefix ${seatName(seat)} fishes" +
            (if (luck) " the ${rankLabel(drawn.rank)} they asked for" + (if (goesAgain) " and goes again" else "") else "") +
            bookNote(drew, booked, seat, seatName) + "."
        val event = GoFishEvent.Fished(
            askerSeat = seat,
            targetSeat = targetSeat,
            wantedRank = wantedRank,
            drawnRank = drawn.rank,
            stockEmpty = false,
            luckyDraw = luck,
            goesAgain = goesAgain,
            bookedRanks = addedBooks
        )
        return resolved.copy(lastNote = note, lastEvent = event)
    }

    private fun next(st: GoFishDealState, seat: Int): Int = (seat + 1) % st.seatCount

    /**
     * Hands the turn to [seat], or the next seat that can play: an empty hand draws one card from
     * the stock, and a seat with an empty hand and an empty stock sits out.
     */
    private fun startTurn(st: GoFishDealState, seat: Int): GoFishDealState {
        var cur = st
        var s = seat
        repeat(cur.seatCount) {
            if (cur.isDealComplete) return cur.copy(activeSeatIndex = s, pendingRank = null)
            val hand = cur.hands.getValue(s)
            if (hand.isNotEmpty()) return cur.copy(activeSeatIndex = s, pendingRank = null)
            if (cur.stock.isNotEmpty()) {
                val drawn = cur.stock.first()
                cur = layDownBooks(cur.copy(stock = cur.stock.drop(1), hands = cur.hands + (s to listOf(drawn))), s)
                if (cur.hands.getValue(s).isNotEmpty()) return cur.copy(activeSeatIndex = s, pendingRank = null)
            }
            s = next(cur, s)
        }
        return cur.copy(activeSeatIndex = s, pendingRank = null)
    }

    private fun layDownBooks(st: GoFishDealState, seat: Int): GoFishDealState {
        var hand = st.hands.getValue(seat)
        val newBooks = mutableListOf<Int>()
        for ((rank, cards) in hand.groupBy { it.rank }) {
            val sets = cards.size / st.bookSize
            if (sets == 0) continue
            val drop = cards.take(sets * st.bookSize).toSet()
            hand = hand.filterNot { it in drop }
            repeat(sets) { newBooks += rank }
        }
        if (newBooks.isEmpty()) return st
        return st.copy(
            hands = st.hands + (seat to hand),
            books = st.books + (seat to st.books.getValue(seat) + newBooks)
        )
    }

    private fun bookNote(before: GoFishDealState, after: GoFishDealState, seat: Int, seatName: (Int) -> String): String {
        val added = after.books.getValue(seat).drop(before.books.getValue(seat).size)
        if (added.isEmpty()) return ""
        return " and books ${added.joinToString(", ") { rankLabel(it) + "s" }}"
    }

    /** Books per seat. */
    fun scoreDeal(st: GoFishDealState): Map<Int, Int> =
        (0 until st.seatCount).associateWith { st.bookCount(it) }

    /**
     * AI ask: the rank it holds most of, preferably one someone else asked for (they must hold it),
     * from that seat; otherwise a random opponent. Low tiers forget what they heard.
     */
    fun chooseAiAsk(st: GoFishDealState, seat: Int, tier: Int, random: kotlin.random.Random): Pair<Int, Int>? {
        val targets = askableSeats(st, seat)
        if (targets.isEmpty()) return null
        val hand = st.hands.getValue(seat)
        val held = hand.groupBy { it.rank }.mapValues { it.value.size }
        val ranks = askableRanks(st, seat).filter { it in held }.ifEmpty { askableRanks(st, seat) }
        if (ranks.isEmpty()) return null
        if (tier >= 3) {
            val remembered = ranks
                .mapNotNull { r -> st.askedBy[r]?.takeIf { it in targets }?.let { r to it } }
                .maxByOrNull { held[it.first] ?: 0 }
            if (remembered != null) return remembered
        }
        val rank = ranks.shuffled(random).maxBy { held[it] ?: 0 }
        return rank to targets[random.nextInt(targets.size)]
    }
}
