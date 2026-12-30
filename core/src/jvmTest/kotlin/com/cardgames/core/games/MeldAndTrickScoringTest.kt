package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.deck.DeckSystems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Melds, trick points and stakes in trick games, worked out by hand from their rules. */
class MeldAndTrickScoringTest {
    @Test
    fun theBestRunInKalabriasBringsInAllItsHoldersRuns() {
        val g = deal("kalabrias", 2, 1)
        g.holds(0, "H7 H8 H9 S10 S11 S12 S13 C7 D9")
        g.holds(1, "D10 D11 D12 C14 C10 H14 H12 S7 S8")
        g.field("trumps").set(g, "CLUBS")
        g.call("meld")
        val worth = (g.field("meldOwner").get(g) as Map<*, *>).mapValues { (_, l) -> (l as List<*>).sumOf { it!!.field("worth").getInt(it) } }
        assertEquals("fifty for four Spades and twenty for three Hearts; the rival's run is worth nothing", mapOf<Any?, Int>(0 to 70), worth)
    }

    @Test
    fun reachingTheTargetInTheMiddleOfAKalabriasDealWinsAtOnce() {
        var early = 0
        for (seed in 1..60) for (players in listOf(2, 4)) {
            val g = deal("kalabrias", players, seed, mapOf("matchTarget" to "40"))
            g.playOut(seed, { o, r -> o.firstOrNull { it.id == "TAKE" } ?: o.random(r) })
            if (g.hands.all { it.isEmpty() }) continue
            early++
            val w = requireNotNull(g.champion)
            assertTrue("seed $seed: ${g.points.toList()}", g.points[w] >= 40)
        }
        assertTrue("$early Deals ended early", early > 20)
    }

    @Test
    fun acesAndTensSaveTheLoserFromTheRubicon() {
        fun result(brisques: String): Int {
            val g = deal("rubicon-bezique", 2, 1)
            (g.field("total").get(g) as IntArray).let { it[0] = 1400; it[1] = 950 }
            @Suppress("UNCHECKED_CAST") (g.field("captured").get(g) as List<MutableList<Card>>)[1] += cards(brisques)
            g.call("settle", 0)
            return g.points[0]
        }
        assertEquals("950 and five Tens make 1,000: the difference and 500", 1000, result("S10 H10 D10 C10 S10"))
        assertEquals("950 and four Tens stay short: both scores and 1,000", 3300, result("S10 H10 D10 C10"))
    }

    @Test
    fun aDoublePinochleMeldNeedsTwentyTrickPoints() {
        var lost = 0
        for (seed in 1..80) {
            val g = deal("double-deck-pinochle", 4, seed)
            var bid = 0
            var man = -1
            val tricks = g.playOut(seed, { o, r -> if (seed % 2 == 0) o.firstOrNull { it.id == "PASS" } ?: o.random(r) else o.random(r) }) { seat, _, opt ->
                if (opt.id.startsWith("BID:")) { man = seat; bid = opt.id.substringAfter(':').toInt() }
            }
            if (man < 0) { man = g.dealer; bid = 50 }
            val meld = g.field("meld").get(g) as IntArray
            for (t in listOf(listOf(0, 2), listOf(1, 3))) {
                val won = tricks.filter { it.winner in t }.flatMap { it.cards }.count { (_, c) -> c.rank in listOf(10, 13, 14) } + if (tricks.last().winner in t) 2 else 0
                val melds = t.sumOf { meld[it] }
                val total = if (won >= 20) won + melds else won
                assertEquals("seed $seed: $won in tricks, $melds melded, bid $bid", if (man in t && total < bid) -bid else total, g.points[t[0]])
                if (won in 1..19 && melds > 0) lost++
            }
        }
        assertTrue("$lost melds were lost", lost > 10)
    }

    @Test
    fun fortyFivePaysFiveForMostTricksAndTenForAll() {
        for (seed in 1..60) for (players in listOf(2, 4)) {
            val g = deal("forty-five", players, seed)
            val tricks = g.playOut(seed)
            val sides = if (players == 4) listOf(listOf(0, 2), listOf(1, 3)) else listOf(listOf(0), listOf(1))
            for (t in sides) {
                val won = tricks.count { it.winner in t }
                assertEquals("seed $seed, $won tricks", if (won == 5) 10 else if (won >= 3) 5 else 0, g.points[t[0]])
            }
        }
    }

    @Test
    fun leekhaPassesToTheRightInEveryDeal() {
        for (number in 1..3) {
            val g = deal("leekha-levant", 4, 1)
            val again = HeartsGame(GameSetup("leekha-levant", g.rules, 4, g.s.deck, 0, number, List(4) { 0 }, "", List(4) { 0L }, emptySet(), emptySet(), Random(1)), leekha = true)
            val gone = mutableMapOf<Int, List<Card>>()
            while (gone.size < 4) { val x = again.turn; val opt = again.match(x, again.hands[x].take(3)).ifEmpty { again.options(x) }.first(); gone[x] = opt.cards; again.apply(x, opt) }
            for ((x, c) in gone) assertTrue("Deal $number: Seat $x passes to Seat ${(x + 3) % 4}", again.hands[(x + 3) % 4].containsAll(c))
        }
    }

    @Test
    fun everybodyPutsOneIntoThePeepNapPool() {
        val g = deal("peep-nap", 4, 1)
        assertEquals(listOf(-1, -1, -1, -1), g.points.toList())
        assertEquals("4", g.carryOut())
    }

    // ---- Setting up a table ----

    private val packs = (0..2).map { DeckSystems.get(DeckSystemIds.FRENCH_54_JOKERS).buildSinglePack(it, 5000 + it * 100) }

    /** Cards from short names such as `S14 H5`; the same name again is the card from the next pack. X is a Joker. */
    private fun cards(names: String): MutableList<Card> {
        val suits = mapOf('S' to "SPADES", 'H' to "HEARTS", 'D' to "DIAMONDS", 'C' to "CLUBS", 'X' to "JOKER")
        val out = mutableListOf<Card>()
        for (name in names.split(" ").filter { it.isNotEmpty() })
            out += packs.flatten().first { it !in out && it.suit == suits.getValue(name[0]) && (name == "X" || it.rank == name.drop(1).toInt()) }
        return out
    }
    private fun TableGame.holds(seat: Int, names: String) { hands[seat].clear(); hands[seat] += cards(names) }

    private fun members(of: Any) = generateSequence<Class<*>>(of.javaClass) { it.superclass }
    private fun Any.field(name: String) = members(this).firstNotNullOf { k -> k.declaredFields.firstOrNull { it.name == name } }.apply { isAccessible = true }
    private fun Any.call(name: String, vararg args: Any?): Any? =
        members(this).firstNotNullOf { k -> k.declaredMethods.firstOrNull { it.name == name && it.parameterCount == args.size } }.apply { isAccessible = true }.invoke(this, *args)
}
