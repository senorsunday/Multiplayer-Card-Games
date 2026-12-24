package com.cardgames.core.games

import com.cardgames.core.model.Seat
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.deck.Card
import com.cardgames.core.model.PlayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Referees whole Deals of the best-known games against rules written out a second time here, so a game that
 * drifts back towards a neighbour's rules fails. Moves are drawn at random from what the game allows, which
 * reaches positions no sensible Player would.
 */
class RealRulesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun deal(id: String, players: Int, seed: Int, rules: Map<String, String> = emptyMap()): TableGame {
        val preset = requireNotNull(registry.getPreset(id)) { id }
        val ruleset = preset.defaultRuleset.copy(houseRules = preset.defaultRuleset.houseRules + rules)
        val seats = (0 until players).map { Seat(it, "p$it", "P$it", isAi = true) }
        val hub = TableMatchController("real-$id", preset, ruleset, PlayMode.SOLO_AI, seats, Random(seed))
        return TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }.get(hub) as TableGame
    }

    private class Trick(val cards: List<Pair<Int, Card>>, val winner: Int, val trump: String?)

    /** Plays the Deal out, handing each move to [watch] before it is made, and returns the tricks played. */
    private fun TableGame.playOut(seed: Int, pick: (List<Opt>, Random) -> Opt = { o, r -> o.random(r) }, watch: (Int, List<Opt>, Opt) -> Unit = { _, _, _ -> }): List<Trick> {
        val rng = Random(seed * 31)
        val out = mutableListOf<Trick>()
        var moves = 0
        while (!over) {
            check(moves++ < 3000) { "The Deal never ends" }
            val seat = turn
            val menu = options(seat)
            val opt = pick(menu, rng)
            watch(seat, menu, opt)
            val before = finishedTricks
            val trumpNow = trump
            apply(seat, opt)
            if (finishedTricks > before) out += Trick(finishedTrick, requireNotNull(finishedTrickWinner), trump ?: trumpNow)
        }
        return out
    }

    /** Never passes a whole auction out, so that there is something to play. */
    private val bidder: (List<Opt>, Random) -> Opt = { o, r -> (o.filter { it.id != "PASS" }.take(3).ifEmpty { o }).random(r) }

    private fun winner(cards: List<Pair<Int, Card>>, trump: String?, suitOf: (Card) -> String = { it.suit }, power: (Card) -> Int): Int {
        val led = suitOf(cards.first().second)
        return cards.maxBy { (_, c) -> (if (trump != null && suitOf(c) == trump) 1000 else if (suitOf(c) == led) 500 else 0) + power(c) }.first
    }

    private val black = setOf("CLUBS", "SPADES")

    @Test
    fun euchreRanksTheTwoBowersAboveTheAceOfTrumps() {
        var bowers = 0
        for (seed in 1..60) for (t in deal("euchre", 4, seed).playOut(seed, bidder)) {
            val trump = t.trump!!
            fun left(c: Card) = c.rank == 11 && c.suit != trump && (c.suit in black) == (trump in black)
            val expected = winner(t.cards, trump, { if (left(it)) trump else it.suit }) { if (it.rank == 11 && it.suit == trump) 40 else if (left(it)) 39 else it.rank }
            assertEquals("seed $seed ${t.cards.map { it.second.code }} trumps $trump", expected, t.winner)
            if (t.cards.any { left(it.second) }) bowers++
        }
        assertTrue("the left bower came up", bowers > 20)
    }

    @Test
    fun heartsOpensWithTheTwoOfClubsAndSharesOutTwentySixPoints() {
        for (seed in 1..40) {
            var plays = 0
            var broken = false
            val g = deal("hearts", 4, seed)
            val tricks = g.playOut(seed) { seat, menu, opt ->
                if (!opt.id.startsWith("CARD")) return@playOut
                val hand = g.hands[seat]
                val c = opt.cards.single()
                if (plays == 0) assertEquals("C2", c.code)
                if (plays in 1..3 && hand.any { it.suit != "HEARTS" && it.code != "SQ" })
                    assertTrue("seed $seed: no points on the first trick", menu.none { o -> o.cards.any { it.suit == "HEARTS" || it.code == "SQ" } })
                if (plays % 4 == 0 && plays > 0 && !broken && hand.any { it.suit != "HEARTS" })
                    assertTrue("seed $seed: hearts led before they were broken", menu.none { o -> o.cards.any { it.suit == "HEARTS" } })
                if (c.suit == "HEARTS") broken = true
                plays++
            }
            assertEquals(13, tricks.size)
            val taken = IntArray(4)
            for (t in tricks) taken[t.winner] += t.cards.sumOf { (_, c) -> (if (c.suit == "HEARTS") 1 else 0) + if (c.code == "SQ") 13 else 0 }
            assertEquals(26, taken.sum())
            if (26 !in taken) assertEquals("seed $seed", taken.toList(), g.points.toList())
        }
    }

    @Test
    fun spadesAreAlwaysTrumpsAndMayNotBeLedUntilBroken() {
        for (seed in 1..40) {
            var plays = 0
            var broken = false
            val g = deal("spades", 4, seed)
            val tricks = g.playOut(seed) { seat, menu, opt ->
                if (!opt.id.startsWith("CARD")) return@playOut
                if (plays % 4 == 0 && !broken && g.hands[seat].any { it.suit != "SPADES" })
                    assertTrue(menu.none { o -> o.cards.any { it.suit == "SPADES" } })
                if (opt.cards.single().suit == "SPADES") broken = true
                plays++
            }
            for (t in tricks) assertEquals(winner(t.cards, "SPADES") { it.rank }, t.winner)
        }
    }

    @Test
    fun beloteRanksJackAndNineHighInTrumpsAndCounts162Points() {
        val plain = listOf(7, 8, 9, 11, 12, 13, 10, 14)
        val trumps = listOf(7, 8, 12, 13, 10, 14, 9, 11)
        var played = 0
        for (seed in 1..40) {
            val tricks = deal("belote", 4, seed).playOut(seed, bidder)
            if (tricks.isEmpty()) continue
            played++
            assertEquals(8, tricks.size)
            for (t in tricks) assertEquals("seed $seed ${t.cards.map { it.second.code }}", winner(t.cards, t.trump) { (if (it.suit == t.trump) trumps else plain).indexOf(it.rank) }, t.winner)
            fun pip(c: Card, trump: String?) = when (c.rank) { 14 -> 11; 10 -> 10; 13 -> 4; 12 -> 3; 11 -> if (c.suit == trump) 20 else 2; 9 -> if (c.suit == trump) 14 else 0; else -> 0 }
            assertEquals("with ten for the last trick", 162, 10 + tricks.sumOf { t -> t.cards.sumOf { pip(it.second, t.trump) } })
        }
        assertTrue(played > 20)
    }

    @Test
    fun ohHellDealerMayNotMakeTheBidsAddUp() {
        for (seed in 1..40) {
            val g = deal("oh-hell", 4, seed)
            val size = g.hands[0].size
            val bids = mutableListOf<Int>()
            g.playOut(seed) { _, menu, opt ->
                if (!opt.id.startsWith("BID:")) return@playOut
                if (bids.size == 3) assertFalse("seed $seed", menu.any { it.id == "BID:${size - bids.sum()}" })
                bids += opt.id.substringAfter(':').toInt()
            }
            assertEquals(4, bids.size)
        }
    }

    @Test
    fun bigTwoOpensWithTheThreeOfDiamondsAndTwosBeatEverySingle() {
        for (seed in 1..30) {
            val g = deal("big-two", 4, seed)
            var first = true
            var onTable: Card? = null
            var passes = 0
            val suits = listOf("DIAMONDS", "CLUBS", "HEARTS", "SPADES")
            fun fine(c: Card) = (if (c.rank == 2) 15 else c.rank) * 4 + suits.indexOf(c.suit)
            g.playOut(seed) { _, _, opt ->
                if (first) assertTrue("seed $seed", opt.cards.any { it.code == "D3" })
                first = false
                if (opt.cards.isEmpty()) { if (++passes == 3) onTable = null; return@playOut }
                passes = 0
                val low = onTable
                if (low != null && opt.cards.size == 1) assertTrue("${opt.cards.single().code} over ${low.code}", fine(opt.cards.single()) > fine(low))
                onTable = opt.cards.singleOrNull()
            }
        }
    }

    @Test
    fun frenchTarotNeverLetsTheExcuseWin() {
        var excused = 0
        for (seed in 1..30) {
            val tricks = deal("french-tarot", 4, seed).playOut(seed, bidder)
            for (t in tricks) {
                fun excuse(c: Card) = c.suit != "TRUMPS" && c.suit != "TRUMP" && c.suit !in setOf("CLUBS", "SPADES", "HEARTS", "DIAMONDS")
                if (t.cards.none { excuse(it.second) }) continue
                excused++
                assertFalse("the Excuse never wins a trick", excuse(t.cards.first { it.first == t.winner }.second))
            }
        }
        assertTrue("the Excuse was played $excused times", excused > 10)
    }

    @Test
    fun contractBridgeIsPlayedInThirteenTricksWithTheBidSuitAsTrumps() {
        for (seed in 1..20) for (t in deal("contract-bridge", 4, seed).playOut(seed, { o, r ->
            val bids = o.filter { it.id.startsWith("BID") }
            if (bids.isNotEmpty() && r.nextInt(3) > 0) bids.first() else o.firstOrNull { it.id == "PASS" } ?: o.random(r)
        })) assertEquals(winner(t.cards, t.trump) { it.rank }, t.winner)
    }

    @Test
    fun briscolaLetsPlayersThrowAnythingWhileTressetteMakesThemFollow() {
        var freeThrow = false
        for (seed in 1..10) {
            val g = deal("briscola", 2, seed)
            g.playOut(seed) { seat, menu, _ -> assertEquals("any card may be played", g.hands[seat].size, menu.size); freeThrow = true }
        }
        assertTrue(freeThrow)
        for (seed in 1..10) {
            val g = deal("tressette", 4, seed)
            var led: String? = null
            var plays = 0
            g.playOut(seed) { seat, menu, opt ->
                val cards = menu.flatMap { it.cards }
                if (opt.cards.size != 1) return@playOut
                if (plays % 4 == 0) led = null
                led?.let { l -> if (g.hands[seat].any { it.suit == l }) assertTrue("must follow $l", cards.all { it.suit == l }) }
                if (led == null) led = opt.cards.single().suit
                plays++
            }
        }
    }

    private fun value(c: Card) = if (c.rank == 14) 1 else minOf(c.rank, 10)

    /** The least a hand can count once its sets and runs are laid aside. */
    private fun deadwood(hand: List<Card>): Int {
        if (hand.isEmpty()) return 0
        fun low(c: Card) = if (c.rank == 14) 1 else c.rank
        val c = hand.minBy { low(it) }
        val rest = hand - c
        var best = value(c) + deadwood(rest)
        val same = rest.filter { it.rank == c.rank }
        val sets = (if (same.size == 3) listOf(same) + same.map { same - it } else if (same.size == 2) listOf(same) else emptyList())
        for (m in sets) best = minOf(best, deadwood(rest - m.toSet()))
        val run = mutableListOf<Card>()
        while (true) {
            run += rest.firstOrNull { it.suit == c.suit && low(it) == low(c) + run.size + 1 } ?: break
            if (run.size >= 2) best = minOf(best, deadwood(rest - run.toSet()))
        }
        return best
    }

    @Test
    fun ginKnocksOnlyWithTenOrLess() {
        var knocks = 0
        for (seed in 1..20) {
            val g = deal("gin-rummy", 2, seed)
            g.playOut(seed, { o, r -> o.firstOrNull { it.id.startsWith("CLOSE") } ?: g.choose(g.turn, 10, r) }) { seat, menu, _ ->
                val hand = g.hands[seat].toList()
                if (hand.size != 11 || menu.none { it.id.startsWith("CLOSE") }) return@playOut
                assertTrue("seed $seed ${hand.map { it.code }}", hand.minOf { deadwood(hand - it) } <= 10)
                knocks++
            }
        }
        assertTrue("$knocks knocks", knocks > 5)
    }

    @Test
    fun everyGameDealsItsOwnHandSize() {
        // Games that shared one engine keep their own hand sizes.
        val handSizes = listOf(
            Triple("euchre", 4, 5), Triple("hearts", 4, 13), Triple("spades", 4, 13), Triple("contract-bridge", 4, 13), Triple("skat", 3, 10),
            Triple("belote", 4, 5), Triple("briscola", 2, 3), Triple("french-tarot", 4, 18), Triple("gin-rummy", 2, 10), Triple("scopa", 2, 3),
            Triple("durak", 2, 6), Triple("president", 4, 13), Triple("big-two", 4, 13), Triple("tonk", 3, 5), Triple("crazy-eights", 4, 5), Triple("pinochle", 4, 12)
        )
        val wrong = handSizes.mapNotNull { (id, n, size) ->
            val dealt = (1..5).map { deal(id, n, it).hands.map { h -> h.size } }
            if (dealt.all { d -> d.all { it == size } }) null else "$id $dealt, expected $size"
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
