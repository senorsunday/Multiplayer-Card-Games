package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.protocol.ProtoReader
import com.cardgames.core.protocol.ProtoWriter
import com.cardgames.core.protocol.TableMessageProtobufCodec
import org.junit.Assert.*
import org.junit.Test

class ReviewRoundFiveFixesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun card(suit: String, rank: Int, id: Int, copy: Int = 0) =
        Card(id = id, deckSystemId = DeckSystemIds.FRENCH_52, copyIndex = copy, suit = suit, rank = rank, code = "${suit.first()}$rank", displayName = "$rank of $suit")

    @Test
    fun aLoanFromSeatZeroDecodesWhenProto3OmitsTheZeroLender() {
        // What a standard proto3 writer sends: lender_seat 0 is the default, so field 2 is left out.
        val bytes = ProtoWriter().apply {
            writeInt32(1, 1, writeDefault = true)
            writeInt64(3, 5L, writeDefault = true)
        }.toByteArray()
        val reader = TableMessageProtobufCodec.LoanReader()
        reader.read(ProtoReader(bytes))
        val loans = reader.build()
        assertEquals(5L, loans.peerByBorrowerLender[1 to 0])
        assertTrue(loans.bankBySeat.isEmpty())
    }

    @Test
    fun fiveOfAKindFromTwoDecksLosesToAWheelInRazz() {
        val razz = registry.getPreset("razz")!!.defaultRuleset
        val fiveTwos = listOf("SPADES", "HEARTS", "CLUBS", "DIAMONDS", "SPADES").mapIndexed { i, s -> card(s, 2, i, copy = i / 4) } +
            listOf(card("HEARTS", 13, 10), card("CLUBS", 12, 11))
        val wheel = listOf(card("SPADES", 14, 20), card("HEARTS", 2, 21), card("CLUBS", 3, 22), card("DIAMONDS", 4, 23),
            card("SPADES", 5, 24), card("HEARTS", 13, 25), card("CLUBS", 12, 26))
        val twos = PokerVyingEngine.evaluateHand(fiveTwos, emptyList(), razz)
        val best = PokerVyingEngine.evaluateHand(wheel, emptyList(), razz)
        assertTrue("the wheel must beat five twos", best > twos)
    }
}
