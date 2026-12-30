package com.cardgames.core.games

import com.cardgames.core.deck.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Works out the score of whole Deals from the cards that were played and compares it with the game's own. */
class ScoringRulesTest {
    private fun List<Trick>.wonBy(vararg seats: Int) = count { it.winner in seats }
    private fun List<Trick>.cardsOf(vararg seats: Int) = filter { it.winner in seats }.flatMap { t -> t.cards.map { it.second } }
    private fun number(opt: Opt) = opt.id.substringAfter(':').toInt()

    @Test
    fun plainTrickGamesMakePlayersFollowSuitAndLetTheHighestCardWin() {
        val games = mapOf("whist" to 4, "german-whist" to 2, "knockout-whist" to 4, "hokm" to 4, "omi-sri-lanka" to 4, "tarneeb" to 4, "kaiser" to 4,
            "oh-hell" to 5, "whist-solo" to 4, "napoleon-nap" to 5, "estimation-egypt" to 4, "sergeant-major-358" to 3)
        for ((id, n) in games) {
            var played = 0
            for (seed in 1..15) {
                val g = deal(id, n, seed)
                val pile = mutableListOf<Card>()
                val tricks = g.playOut(seed, bidder) { seat, menu, opt ->
                    if (!opt.id.startsWith("CARD")) return@playOut
                    val led = pile.firstOrNull()
                    if (led != null) {
                        val same = g.hands[seat].filter { it.suit == led.suit }
                        val may = menu.filter { it.id.startsWith("CARD") }.flatMap { it.cards }.toSet()
                        assertEquals("$id seed $seed after ${led.code}", same.ifEmpty { g.hands[seat] }.toSet(), may)
                    }
                    pile += opt.cards
                    if (pile.size == g.liveSeats.size) pile.clear()
                }
                for (t in tricks) assertEquals("$id seed $seed ${t.cards.map { it.second.code }} trumps ${t.trump}", winner(t.cards, t.trump) { it.rank }, t.winner)
                played += tricks.size
            }
            assertTrue("$id played $played tricks", played > 15)
        }
    }

    @Test
    fun callBreakMakesPlayersBeatTheTrickWhenTheyCan() {
        for (seed in 1..30) {
            val g = deal("call-break", 4, seed)
            val pile = mutableListOf<Pair<Int, Card>>()
            val calls = IntArray(4)
            val tricks = g.playOut(seed) { seat, menu, opt ->
                if (opt.id.startsWith("BID")) { calls[seat] = number(opt); return@playOut }
                if (pile.size == 4) pile.clear()
                val led = pile.firstOrNull()?.second?.suit
                if (led != null) {
                    val hand = g.hands[seat]
                    fun beating(from: List<Card>) = from.filter { c -> winner(pile + (seat to c), "SPADES") { it.rank } == seat }
                    val same = hand.filter { it.suit == led }
                    val spades = hand.filter { it.suit == "SPADES" }
                    val expected = when {
                        // Once somebody has trumped a side suit, no card of that suit can win.
                        same.isNotEmpty() -> beating(same).ifEmpty { same }
                        spades.isNotEmpty() -> beating(spades).ifEmpty { spades }
                        else -> hand
                    }
                    assertEquals("seed $seed ${pile.map { it.second.code }}", expected.map { it.code }.toSet(), menu.flatMap { it.cards }.map { it.code }.toSet())
                }
                pile += seat to opt.cards.single()
            }
            for (x in 0..3) {
                val won = tricks.wonBy(x)
                assertEquals("seed $seed called ${calls[x]}, won $won", if (won >= calls[x]) calls[x] * 10 + won - calls[x] else -calls[x] * 10, g.points[x])
            }
        }
    }

    @Test
    fun whistScoresEachTrickOverSix() {
        for (seed in 1..20) {
            val g = deal("whist", 4, seed)
            val tricks = g.playOut(seed)
            val north = tricks.wonBy(0, 2)
            assertEquals("seed $seed", listOf(maxOf(0, north - 6), maxOf(0, 7 - north)), g.points.take(2))
        }
    }

    @Test
    fun tarneebScoresTheTricksOfAMadeBidAndDoublesABidOfThirteen() {
        var made = 0
        var failed = 0
        for (seed in 1..80) {
            val g = deal("tarneeb", 4, seed)
            var bid = 0
            var man = -1
            val tricks = g.playOut(seed, { o, r -> if (o.any { it.id == "BID:7" }) o.first { it.id == "BID:7" } else o.firstOrNull { it.id == "PASS" } ?: o.random(r) }) { seat, _, opt ->
                if (opt.id.startsWith("BID")) { bid = number(opt); man = seat }
            }
            val won = tricks.wonBy(man, (man + 2) % 4)
            val expected = when {
                won == 13 -> 16 to 0
                won >= bid -> won to 0
                else -> -bid to 13 - won
            }
            assertEquals("seed $seed bid $bid won $won", expected, g.points[man] to g.points[(man + 1) % 4])
            if (won >= bid) made++ else failed++
        }
        assertTrue("$made made, $failed failed", made > 5 && failed > 5)
    }

    @Test
    fun euchrePaysForThreeTricksAMarchAndPlayingAlone() {
        val seen = mutableSetOf<Int>()
        for (seed in 1..300) {
            val g = deal("euchre", 4, seed)
            var maker = -1
            var alone = false
            val lone: (List<Opt>, Random) -> Opt = { o, r -> o.filter { it.id.endsWith("ALONE") }.ifEmpty { o }.random(r) }
            val tricks = g.playOut(seed, if (seed % 2 == 0) lone else bidder) { seat, _, opt -> if (opt.id.startsWith("ORDER") || opt.id.startsWith("TRUMP")) { maker = seat; alone = opt.id.endsWith("ALONE") } }
            assertEquals(5, tricks.size)
            if (alone) assertTrue("the partner sits out", tricks.all { t -> t.cards.size == 3 && t.cards.none { it.first == (maker + 2) % 4 } })
            val won = tricks.wonBy(maker, (maker + 2) % 4)
            val ours = when { won < 3 -> 0; won < 5 -> 1; alone -> 4; else -> 2 }
            assertEquals("seed $seed won $won alone $alone", ours to (if (won < 3) 2 else 0), g.points[maker] to g.points[(maker + 1) % 4])
            seen += ours
        }
        assertEquals("every result came up", setOf(0, 1, 2, 4), seen)
    }

    @Test
    fun ohHellPaysOnlyForTheExactBid() {
        for (seed in 1..30) {
            val g = deal("oh-hell", 4, seed)
            val bids = IntArray(4)
            val tricks = g.playOut(seed) { seat, _, opt -> if (opt.id.startsWith("BID")) bids[seat] = number(opt) }
            for (x in 0..3) assertEquals("seed $seed", if (tricks.wonBy(x) == bids[x]) 10 + bids[x] else 0, g.points[x])
        }
    }

    @Test
    fun spadesScoresBidsBagsAndNil() {
        var nilMade = 0
        var nilBroken = 0
        for (seed in 1..150) {
            val g = deal("spades", 4, seed)
            val bids = IntArray(4)
            val tricks = g.playOut(seed, { o, r -> o.filter { it.id.startsWith("BID") }.take(5).ifEmpty { o }.random(r) }) { seat, _, opt -> if (opt.id.startsWith("BID")) bids[seat] = number(opt) }
            for (team in listOf(listOf(0, 2), listOf(1, 3))) {
                var score = 0
                var bags = 0
                for (x in team) if (bids[x] == 0) {
                    val won = tricks.wonBy(x)
                    if (won == 0) { score += 100; nilMade++ } else { score -= 100; bags += won; nilBroken++ }
                }
                val bid = team.sumOf { bids[it] }
                val won = team.filter { bids[it] > 0 }.sumOf { tricks.wonBy(it) }
                if (won >= bid) { score += bid * 10; bags += won - bid } else score -= bid * 10
                score += bags - if (bags >= 10) 100 else 0
                for (x in team) assertEquals("seed $seed bids ${bids.toList()} won ${(0..3).map { tricks.wonBy(it) }}", score, g.points[x])
            }
        }
        assertTrue("$nilMade nils made, $nilBroken broken", nilMade > 0 && nilBroken > 0)
    }

    /** Duplicate Bridge as printed on a scoring card; the first Deal is a board with nobody vulnerable. */
    private fun bridge(level: Int, strain: String, times: Int, won: Int): Int {
        val over = won - 6 - level
        if (over < 0) return -when (times) { 1 -> -over * 50; else -> listOf(0, 100, 300, 500, 800, 1100, 1400, 1700, 2000, 2300, 2600, 2900, 3200, 3500)[-over] * times / 2 }
        val trick = when (strain) { "CLUBS", "DIAMONDS" -> 20 * level; "NONE" -> 40 + 30 * (level - 1); else -> 30 * level } * times
        val extra = over * when (times) { 1 -> if (strain == "CLUBS" || strain == "DIAMONDS") 20 else 30; 2 -> 100; else -> 200 }
        val insult = when (times) { 1 -> 0; 2 -> 50; else -> 100 }
        val slam = when (level) { 6 -> 500; 7 -> 1000; else -> 0 }
        return trick + extra + insult + slam + if (trick >= 100) 300 else 50
    }

    @Test
    fun bridgeScoresContractsLikeADuplicateScoringCard() {
        assertEquals(420, bridge(4, "SPADES", 1, 10))
        assertEquals(400, bridge(3, "NONE", 1, 9))
        assertEquals(110, bridge(2, "HEARTS", 1, 8))
        assertEquals(-300, bridge(3, "CLUBS", 2, 7))
        val results = mutableSetOf<String>()
        for (seed in 1..300) {
            val g = deal("contract-bridge", 4, seed)
            var side = -1
            var bid = ""
            var times = 1
            var calls = 0
            val tricks = g.playOut(seed, { o, r ->
                val low = o.filter { it.id.startsWith("BID") }.take(4)
                val doubles = o.filter { it.id.endsWith("DOUBLE") }
                if (o.none { it.id == "PASS" }) o.random(r)
                else if (calls++ == 0) low.random(r)
                else if (doubles.isNotEmpty() && r.nextInt(3) == 0) doubles.random(r)
                else if (low.isNotEmpty() && r.nextInt(6) == 0) low.random(r)
                else o.first { it.id == "PASS" }
            }) { seat, _, opt ->
                when (opt.id.substringBefore(':')) {
                    "BID" -> { side = seat % 2; bid = opt.id.substringAfter(':'); times = 1 }
                    "DOUBLE" -> times = 2
                    "REDOUBLE" -> times = 4
                }
            }
            assertEquals(13, tricks.size)
            val won = tricks.wonBy(side, side + 2)
            val score = bridge(bid.take(1).toInt(), bid.drop(2), times, won)
            assertEquals("seed $seed $bid x$times won $won", maxOf(score, 0) to maxOf(-score, 0), g.points[side] to g.points[1 - side])
            results += "$times ${score > 0}"
        }
        assertEquals("made and failed, plain, doubled and redoubled", 6, results.size)
    }

    @Test
    fun skatCountsMatadorsAndLosesDoubleWhenTheDeclarerFails() {
        val jacks = listOf("DIAMONDS", "HEARTS", "SPADES", "CLUBS")
        val order = listOf(7, 8, 9, 12, 13, 10, 14)
        val pips = mapOf(14 to 11, 10 to 10, 13 to 4, 12 to 3, 11 to 2)
        val games = mutableSetOf<String>()
        var overbid = 0
        for (seed in 1..400) {
            val g = deal("skat", 3, seed)
            val dealt = g.hands.map { it.toList() }
            val skat = g.s.deck - dealt.flatten().toSet()
            var said = 0
            var man = -1
            var hand = false
            var game = listOf("")
            var buried = skat
            var ladder = 0
            val tricks = g.playOut(seed, { o, r -> if (o.any { it.id == "SAY" || it.id == "HOLD" } && ladder++ > seed % 8) o.first { it.id == "PASS" } else if (o.any { it.id == "SAY" }) o.first { it.id == "SAY" } else o.random(r) }) { seat, _, opt ->
                when (opt.id.substringBefore(':')) {
                    "SAY", "HOLD" -> said = opt.label.args[0] as Int
                    "LOOK" -> man = seat
                    "HAND" -> { man = seat; hand = true }
                    "BURY" -> buried = opt.cards
                    "GAME" -> game = opt.id.split(":").drop(1)
                }
            }
            if (man < 0) { assertTrue(tricks.isEmpty()); continue }
            val name = game[0]
            val special = game.getOrNull(1)
            fun trump(c: Card) = name != "NULL" && (c.rank == 11 || c.suit == name)
            fun strength(c: Card) = if (name == "NULL") c.rank else if (c.rank == 11) 20 + jacks.indexOf(c.suit) else order.indexOf(c.rank)
            for (t in tricks) assertEquals("seed $seed $name ${t.cards.map { it.second.code }}", winner(t.cards, "T", { if (trump(it)) "T" else it.suit }, ::strength), t.winner)
            val won = tricks.wonBy(man)
            val expected = if (name == "NULL") {
                val value = when { hand && special == "OPEN" -> 59; special == "OPEN" -> 46; hand -> 35; else -> 23 }
                if (value < said) { overbid++; -2 * said } else if (won == 0) value else -2 * value
            } else {
                assertEquals(10, tricks.size)
                val points = (tricks.cardsOf(man) + buried).sumOf { pips[it.rank] ?: 0 }
                val own = dealt[man] + skat
                val trumps = g.s.deck.filter(::trump).sortedByDescending(::strength)
                val matadors = trumps.takeWhile { (it in own) == (trumps[0] in own) }.size
                val announced = when (special) { null -> 0; "1" -> 1; else -> 2 }
                var times = matadors + 1 + announced
                if (hand) times++
                if (special == "3") times++
                if (points >= 90 || points <= 30) times++
                if (won == 10 || won == 0) times++
                val base = mapOf("DIAMONDS" to 9, "HEARTS" to 10, "SPADES" to 11, "CLUBS" to 12, "GRAND" to 24).getValue(name)
                val made = points > 60 && (announced < 1 || points >= 90) && (announced < 2 || won == 10)
                if (times * base < said) { overbid++; -2 * base * ((said + base - 1) / base) } else if (made) times * base else -2 * times * base
            }
            assertEquals("seed $seed $game bid $said", listOf(expected, 0, 0), listOf(g.points[man], g.points[(man + 1) % 3], g.points[(man + 2) % 3]))
            games += name
        }
        assertEquals("every kind of game was played", 6, games.size)
        assertTrue("$overbid games were overbid", overbid > 0)
    }

    @Test
    fun suecaSharesOut120PointsAndPaysExtraForNinetyOne() {
        val worth = mapOf(1 to 11, 7 to 10, 10 to 4, 9 to 3, 8 to 2)
        val rank = listOf(2, 3, 4, 5, 6, 8, 9, 10, 7, 1)
        for (seed in 1..60) {
            val g = deal("sueca", 4, seed)
            val tricks = g.playOut(seed)
            for (t in tricks) assertEquals(winner(t.cards, t.trump) { rank.indexOf(it.rank) }, t.winner)
            val (us, them) = listOf(0, 1).map { x -> tricks.cardsOf(x, x + 2).sumOf { worth[it.rank] ?: 0 } }
            assertEquals(120, us + them)
            fun games(points: Int, won: Int) = when { won == 10 -> 4; points >= 91 -> 2; points > 60 -> 1; else -> 0 }
            assertEquals("seed $seed $us-$them", listOf(games(us, tricks.wonBy(0, 2)), games(them, tricks.wonBy(1, 3))), g.points.take(2))
        }
    }

    @Test
    fun tressetteCountsThirdsOfAPointAndTheLastTrick() {
        val rank = listOf(4, 5, 6, 7, 8, 9, 10, 1, 2, 3)
        for (seed in 1..40) {
            val g = deal("tressette", 4, seed, mapOf("declarations" to "false"))
            val tricks = g.playOut(seed)
            for (t in tricks) assertEquals(winner(t.cards, null) { rank.indexOf(it.rank) }, t.winner)
            for (x in 0..1) {
                val won = tricks.cardsOf(x, x + 2)
                val thirds = won.count { it.rank == 1 } * 3 + won.count { it.rank in setOf(2, 3, 8, 9, 10) }
                assertEquals("seed $seed", thirds / 3 + if (tricks.last().winner % 2 == x) 1 else 0, g.points[x])
            }
            assertEquals("eleven points in a Deal", 11, g.points[0] + g.points[1])
        }
    }

    @Test
    fun casinoSharesOutElevenPoints() {
        for (seed in 1..60) {
            // Without the point for clearing the table, which is a house rule of its own.
            val g = deal("casino", 2, seed, mapOf("scopaSweepBonus" to "0"))
            g.playOut(seed)
            val piles = (0..1).map { g.reveal(it).first }
            assertEquals("every card is captured in the end", 52, piles.sumOf { it.size })
            val expected = (0..1).map { x ->
                val mine = piles[x]
                val his = piles[1 - x]
                fun spades(p: List<Card>) = p.count { it.suit == "SPADES" }
                (if (mine.size > his.size) 3 else 0) + (if (spades(mine) > spades(his)) 1 else 0) +
                    mine.count { it.rank == 14 } + (if (mine.any { it.code == "S2" }) 1 else 0) + if (mine.any { it.suit == "DIAMONDS" && it.rank == 10 }) 2 else 0
            }
            assertEquals("seed $seed", expected, g.points.toList())
        }
    }

    @Test
    fun crazyEightsPaysTheWinnerForTheCardsLeftWithTheOthers() {
        for (seed in 1..40) {
            val g = deal("crazy-eights", 3, seed)
            g.playOut(seed)
            fun worth(c: Card): Int = when (c.rank) { 8 -> 50; 11, 12, 13 -> 10; 14 -> 1; else -> c.rank }
            val left = g.hands.map { h -> h.sumOf { worth(it) } }
            val best = left.indexOf(left.min())
            assertEquals("seed $seed ${left}", left.sum() - left[best], g.points[best])
            assertEquals("only the winner scores", g.points[best], g.points.sum())
        }
    }

    @Test
    fun gopsAwardsEachPrizeToTheHighestLoneBid() {
        fun worth(c: Card) = if (c.rank == 14) 1 else c.rank
        for (seed in 1..40) {
            val g = deal("gops-goofspiel", 3, seed)
            val score = IntArray(3)
            val bids = mutableMapOf<Int, Int>()
            g.playOut(seed) { seat, _, opt ->
                bids[seat] = worth(opt.cards.single())
                if (bids.size < 3) return@playOut
                val alone = bids.filterValues { v -> bids.values.count { it == v } == 1 }.maxByOrNull { it.value }
                // A prize nobody wins stays on the table, so it is part of the next one.
                if (alone != null) score[alone.key] += g.table(0).sumOf { worth(it) }
                bids.clear()
            }
            assertEquals("seed $seed", score.toList(), g.points.toList())
        }
    }

    @Test
    fun oldMaidLeavesOnePlayerWithTheJoker() {
        for (seed in 1..30) {
            val g = deal("old-maid-babanuki", 4, seed)
            g.playOut(seed)
            val loser = g.hands.indexOfFirst { it.isNotEmpty() }
            assertEquals(listOf("JOKER"), g.hands.flatten().map { it.suit })
            assertEquals((0..3).map { if (it == loser) -1 else 0 }, g.points.toList())
        }
    }

    @Test
    fun baccaratFollowsTheDrawingTableAndPaysTheRightSide() {
        fun worth(c: Card): Int = if (c.rank == 14) 1 else if (c.rank >= 10) 0 else c.rank
        fun total(c: List<Card>) = c.sumOf { worth(it) } % 10
        // Rows are the bank's total, columns the Player's third card.
        val bankDraws = mapOf(0 to "0123456789", 1 to "0123456789", 2 to "0123456789", 3 to "012345679", 4 to "234567", 5 to "4567", 6 to "67", 7 to "")
        var thirds = 0
        for (seed in 1..400) {
            val g = deal("baccarat-punto-banco", 3, seed, mapOf("rotatingPlayerBanker" to "false"))
            val stake = IntArray(3)
            val side = Array(3) { "" }
            g.playOut(seed) { seat, _, opt -> if (opt.id.startsWith("STAKE")) stake[seat] = number(opt) else side[seat] = opt.id.substringAfter(':') }
            val dealt = g.s.deck.reversed()
            val player = mutableListOf(dealt[0], dealt[2])
            val bank = mutableListOf(dealt[1], dealt[3])
            var next = 4
            if (total(player) < 8 && total(bank) < 8) {
                val third = if (total(player) <= 5) dealt[next++].also { player += it } else null
                val draws = if (third == null) total(bank) <= 5 else bankDraws.getValue(total(bank)).contains('0' + total(listOf(third)))
                if (draws) { bank += dealt[next]; thirds++ }
            }
            assertEquals("seed $seed", (player + bank).map { it.id }, g.table(0).map { it.id })
            val result = total(player).compareTo(total(bank))
            for (x in 0..2) {
                val expected = when {
                    side[x] == "TIE" -> if (result == 0) stake[x] * 8 else -stake[x]
                    result == 0 -> 0
                    (side[x] == "PLAYER") != (result > 0) -> -stake[x]
                    // Five per cent commission, rounded up to a whole Play-Chip.
                    side[x] == "BANKER" -> stake[x] - (stake[x] + 19) / 20
                    else -> stake[x]
                }
                assertEquals("seed $seed ${side[x]} ${total(player)}-${total(bank)}", expected, g.points[x])
            }
        }
        assertTrue("the bank drew $thirds times", thirds > 50)
    }

    @Test
    fun scopaCountsCardsCoinsTheSevenOfCoinsPrimieraAndSweeps() {
        val prime = mapOf(7 to 21, 6 to 18, 1 to 16, 5 to 15, 4 to 14, 3 to 13, 2 to 12)
        for (seed in 1..60) {
            val g = deal("scopa", 2, seed)
            val sweeps = IntArray(2)
            val piles = List(2) { mutableListOf<Card>() }
            var last = -1
            var before = emptyList<Card>()
            var mover = -1
            var card: Card? = null
            /** Works out from the table whether the latest card captured anything. */
            fun settle() {
                val c = card ?: return
                val now = g.table(0)
                if (c in now) return
                piles[mover] += before - now.toSet() + c
                last = mover
                if (now.isEmpty()) sweeps[mover]++
            }
            g.playOut(seed) { seat, _, opt -> settle(); before = g.table(0); mover = seat; card = opt.cards.single() }
            // The very last card can take, but never scores a sweep; whatever stays goes to the last to capture.
            val lastTakes = before.any { it.rank == card!!.rank } || sumGroups(before, card!!.rank) { listOf(it.rank) }.isNotEmpty()
            if (lastTakes) last = mover
            piles[last] += before + card!!
            assertEquals(40, piles.sumOf { it.size })
            fun most(f: (List<Card>) -> Int) = piles.map(f).let { (a, b) -> if (a > b) 0 else if (b > a) 1 else -1 }
            val score = IntArray(2) { sweeps[it] }
            for (w in listOf(most { it.size }, most { p -> p.count { it.suit == "COINS" } }, piles.indexOfFirst { p -> p.any { it.suit == "COINS" && it.rank == 7 } },
                most { p -> p.groupBy { it.suit }.values.takeIf { it.size == 4 }?.sumOf { s -> s.maxOf { prime[it.rank] ?: 10 } } ?: 0 })) if (w >= 0) score[w]++
            assertEquals("seed $seed", score.toList(), g.points.toList())
        }
    }
}
