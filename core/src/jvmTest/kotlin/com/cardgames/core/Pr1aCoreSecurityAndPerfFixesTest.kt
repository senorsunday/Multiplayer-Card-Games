package com.cardgames.core

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckScaler
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import org.junit.Assert.*
import org.junit.Test

class Pr1aCoreSecurityAndPerfFixesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun card(suit: String, rank: Int, id: Int, copyIndex: Int = 0) = Card(
        id = id,
        deckSystemId = DeckSystemIds.FRENCH_52,
        copyIndex = copyIndex,
        suit = suit,
        rank = rank,
        code = "${suit.first()}$rank",
        displayName = "$rank of $suit"
    )

    @Test
    fun rulesetCodecRejectsOutOfRangeLegacyDeckCopies() {
        val base = registry.getPreset("spades")!!.defaultRuleset
        val crafted = base.withHouseRule("deckCopies", "10000000")
        val shareCode = RulesetCodec.toShareCode(crafted)
        try {
            RulesetCodec.fromShareCode(shareCode)
            fail("Expected out-of-range hr.deckCopies to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("deckCopies"))
        }

        val valid = base.withHouseRule("deckCopies", "2")
        val decoded = RulesetCodec.fromShareCode(RulesetCodec.toShareCode(valid))
        assertEquals("2", decoded.houseRules["deckCopies"])
    }

    @Test
    fun rummyDeadwoodDoesNotCrashWhenBothAceFlagsOffAndAceAloneInSuit() {
        val base = registry.getPreset("gin-rummy")!!.defaultRuleset
            .withHouseRule("aceHighRuns", "false")
            .withHouseRule("aceLowRuns", "false")
        val hand = listOf(
            card("HEARTS", 14, 1), // lone Ace in Hearts -> removed from run rank map
            card("SPADES", 5, 2),
            card("SPADES", 6, 3),
            card("SPADES", 7, 4)
        )
        val (melds, deadwood) = RummyMeldingEngine.extractOptimalMelds(hand, base)
        assertEquals(1, melds.size)
        assertEquals(RummyMeldingEngine.cardDeadwoodValue(hand.first()), deadwood)
    }

    @Test
    fun climbingFiveCardSearchIsFastOnThreePackHandAndFindsHigherCategories() {
        val bigTwo = registry.getPreset("big-two")!!.defaultRuleset
        val threePacks = DeckScaler.buildScaledDeck(DeckSystemIds.FRENCH_52, seatCount = 2, cardsPerSeat = 78, explicitCopies = 3).cards
        // Build a 78-card hand (half of a 3-pack deck) guaranteed to contain a Flush/Full House
        val bigHand = threePacks.take(78)
        // A flush, so the search can't stop at the plain straight lookup and must run the structured one.
        val prevStraight = SheddingClimbingEngine.classifyCombo(
            listOf(
                card("HEARTS", 3, 901),
                card("HEARTS", 5, 902),
                card("HEARTS", 7, 903),
                card("HEARTS", 9, 904),
                card("HEARTS", 11, 905)
            ),
            bigTwo,
            revolution = false
        )!!
        assertEquals(ComboKind.FLUSH, prevStraight.kind)
        val state = ClimbingDealState(
            ruleset = bigTwo,
            seatCount = 2,
            hands = mapOf(0 to bigHand, 1 to threePacks.drop(78)),
            activeSeatIndex = 0,
            lastPlay = prevStraight,
            lastPlaySeat = 1
        )
        val startMs = System.currentTimeMillis()
        val response = SheddingClimbingEngine.findFirstLegalClimbingResponse(state, 0)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertNotNull("Expected a beating 5-card response", response)
        assertEquals(5, response!!.size)
        val combo = SheddingClimbingEngine.classifyCombo(response, bigTwo, revolution = false)!!
        assertTrue(SheddingClimbingEngine.canBeatClimbingPlay(combo, prevStraight, bigTwo))
        assertEquals("a higher flush is the cheapest answer to a flush", ComboKind.FLUSH, combo.kind)
        assertTrue("Structured 5-card search took too long: ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun climbingFlushSearchSkipsRepeatedRanksThatWouldMakeAFourPlusOne() {
        val bigTwo = registry.getPreset("big-two")!!.defaultRuleset
        val prev = SheddingClimbingEngine.classifyCombo(
            listOf(card("HEARTS", 3, 901), card("HEARTS", 3, 902, 1), card("HEARTS", 4, 903),
                card("HEARTS", 4, 904, 1), card("HEARTS", 5, 905)),
            bigTwo,
            revolution = false
        )!!
        assertEquals(ComboKind.FLUSH, prev.kind)
        val hand = (0 until 5).map { card("DIAMONDS", 3, 10 + it, it) } +
            listOf(card("DIAMONDS", 4, 20), card("DIAMONDS", 6, 21))
        val state = ClimbingDealState(
            ruleset = bigTwo, seatCount = 2, hands = mapOf(0 to hand, 1 to emptyList()),
            activeSeatIndex = 0, lastPlay = prev, lastPlaySeat = 1
        )
        val response = SheddingClimbingEngine.findFirstLegalClimbingResponse(state, 0)!!
        assertEquals(response.toString(), ComboKind.FLUSH, SheddingClimbingEngine.classifyCombo(response, bigTwo, false)!!.kind)
    }

    @Test
    fun botNameSanitizerRunsInLinearTimeOnManyRepeatedPrefixes() {
        val hostile = "BOT: ".repeat(5_000) + "Alice"
        val startMs = System.currentTimeMillis()
        val sanitized = BotIdentityCatalog.sanitizeHumanName(hostile)
        val elapsedMs = System.currentTimeMillis() - startMs
        assertEquals("Alice", sanitized)
        assertTrue("Sanitizer took too long: ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun qrDecoderBoundsVerticalFinderScanOnStripedFrame() {
        val w = 640
        val h = 480
        // Alternating vertical stripes with 1:1:3:1:1 horizontal pattern across every row
        val pattern = intArrayOf(0, 255, 0, 0, 0, 255, 0)
        val lum = ByteArray(w * h) { idx ->
            val x = idx % w
            pattern[x % pattern.size].toByte()
        }
        val startMs = System.currentTimeMillis()
        val decoded = QrCodeDecoder.decodeGrayscale(lum, w, h)
        val elapsedMs = System.currentTimeMillis() - startMs
        assertNull(decoded)
        assertTrue("Striped-frame QR scan took too long: ${elapsedMs}ms", elapsedMs < 1_000L)
    }
}
