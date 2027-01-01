package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

enum class FlowerKind { KOI_KOI, GO_STOP, SAKURA }

/**
 * Hanafuda: a card from the hand and one from the stock each take a card of their month. Koi-Koi and Go-Stop let
 * whoever has scored stop or gamble on more; Sakura is played out and counted.
 */
class FlowerGame(s: GameSetup, private val kind: FlowerKind) : TableGame(s) {
    private enum class Step { PLAY, FLIP, DECIDE }

    private val koi = kind == FlowerKind.KOI_KOI
    private val go = kind == FlowerKind.GO_STOP
    private val sakura = kind == FlowerKind.SAKURA
    private val stock = s.deck.toMutableList()
    private val field = mutableListOf<Card>()
    private val won = List(n) { mutableListOf<Card>() }
    private var step = Step.PLAY
    /** The stock card waiting for a choice between two table cards. */
    private var flipped: Card? = null
    private val called = IntArray(n)
    private val lastScore = IntArray(n)
    private val shakes = IntArray(n)
    private val shaken = List(n) { mutableSetOf<Int>() }
    private val stacks = IntArray(n)
    private val stackOwner = mutableMapOf<Int, Int>()
    private val passes = IntArray(n)
    private val turns = IntArray(n)
    /** Sakura: whoever took a month's card with the lightning also gets the one left over. */
    private val struck = mutableMapOf<Int, Int>()
    private var nextFactor = 1
    private val factor = if (go) s.carry.toIntOrNull() ?: 1 else 1

    init {
        deal()
        // Four of a month on the table spoil the deal.
        if (spoiled()) reshuffle()
        turn = nextSeat(dealer)
        for (i in 1..n) {
            val x = (dealer + i) % n
            val m = hands[x].groupBy { it.rank }.values
            if (over || sakura) continue
            if (m.any { it.size == 4 } || koi && m.count { it.size == 2 } == 4) {
                log("dealtMonths", SeatRef(x), hands[x].sortedBy { it.rank })
                if (koi) points[x] = 6 else for (y in 0 until n) if (y != x) { points[y] -= 5 * factor; points[x] += 5 * factor }
                over = true
            }
        }
    }
    private fun deal() {
        val (h, f) = when { koi -> 8 to 8; go -> if (n == 2) 10 to 8 else 7 to 6; n == 2 -> 8 to 8; n == 3 -> 7 to 6; else -> 5 to 8 }
        dealFrom(stock, h)
        repeat(f) { field += stock.removeAt(stock.size - 1) }
    }
    private fun spoiled() = field.groupBy { it.rank }.values.any { it.size == 4 }
    private fun reshuffle() {
        do {
            for (h in hands) { stock += h; h.clear() }
            stock += field
            field.clear()
            stock.shuffle(s.rng)
            deal()
        } while (spoiled())
    }

    // ---- Flowers ----

    private fun tier(c: Card) = c.attributes["tier"]
    private fun kindOf(c: Card) = c.attributes["subtype"] ?: ""
    private fun lightning(c: Card) = kindOf(c) == "LIGHTNING"
    /** Korean double junk: the rain card, and one of the paulownia. */
    private fun junk(c: Card) = if (tier(c) != "CHAFF") 0 else if (lightning(c) || c.displayName == "Paulownia Chaff 1") 2 else 1
    private fun has(x: Int, vararg k: String) = k.all { w -> won[x].any { kindOf(it) == w } }
    private fun ribbons(x: Int, k: String, but: Int = 0) = won[x].count { tier(it) == "RIBBON" && kindOf(it) == k && it.rank != but }
    private fun count(x: Int, t: String) = won[x].count { tier(it) == t }

    /** Scoring sets of [x] with what each is worth. */
    private fun sets(x: Int): List<Pair<String, Int>> = buildList {
        val b = count(x, "BRIGHT")
        val rain = has(x, "RAIN_MAN")
        fun put(key: String, k: Int) { if (k > 0) add(key to k) }
        if (koi) {
            if (b == 5) put("fiveBrights", 10) else if (b == 4) put(if (rain) "rainyFour" else "fourBrights", if (rain) 7 else 8) else if (b == 3 && !rain) put("threeBrights", 5)
            val a = count(x, "ANIMAL")
            if (has(x, "BOAR", "DEER", "BUTTERFLIES")) put("boarDeerButterfly", 5)
            put("animals", a - 4)
            if (ribbons(x, "POETRY") == 3) put("poetryRibbons", 5)
            if (ribbons(x, "BLUE") == 3) put("blueRibbons", 5)
            put("ribbons", count(x, "RIBBON") - 4)
            put("chaff", count(x, "CHAFF") - 9)
            if (rule("viewingYakuEnabled", true)) {
                if (has(x, "CURTAIN", "SAKE_CUP")) put("flowerViewing", 5)
                if (has(x, "MOON", "SAKE_CUP")) put("moonViewing", 5)
            }
        } else if (go) {
            put("brights", when { b == 5 -> 15; b == 4 -> 4; b == 3 -> if (rain) 2 else 3; else -> 0 })
            if (has(x, "WARBLER", "CUCKOO", "GEESE")) put("godori", 5)
            val a = count(x, "ANIMAL")
            val p = won[x].sumOf { junk(it) }
            // The sake cup is an animal or two junk, whichever is better.
            val cup = has(x, "SAKE_CUP") && maxOf(a - 5, 0) + maxOf(p - 7, 0) > maxOf(a - 4, 0) + maxOf(p - 9, 0)
            put("animals", a - 4 - if (cup) 1 else 0)
            if (ribbons(x, "POETRY") == 3) put("poetryRibbons", 3)
            if (ribbons(x, "BLUE") == 3) put("blueRibbons", 3)
            if (ribbons(x, "RED", but = 11) == 3) put("redRibbons", 3)
            put("ribbons", count(x, "RIBBON") - 4)
            put("chaff", p - 9 + if (cup) 2 else 0)
        } else {
            fun yaku(key: String, vararg k: String) { if (has(x, *k)) put(key, 50) }
            yaku("drinking", "CURTAIN", "MOON", "SAKE_CUP")
            yaku("poetryAnimals", "CRANE", "WARBLER", "CURTAIN")
            if (ribbons(x, "POETRY") == 3) put("poetryRibbons", 50)
            if (ribbons(x, "BLUE") == 3) put("blueRibbons", 50)
            yaku("blueAnimals", "BUTTERFLIES", "SAKE_CUP", "DEER")
            if (ribbons(x, "RED", but = 11) == 3) put("redRibbons", 50)
            yaku("redAnimals", "CUCKOO", "BRIDGE", "BOAR")
            yaku("boarDeerGeese", "BOAR", "DEER", "GEESE")
        }
    }
    private fun score(x: Int) = sets(x).sumOf { it.second }

    /** Sakura card points; the whole pack is worth 240. */
    private fun worth(c: Card): Int = when (tier(c)) {
        "BRIGHT" -> if (kindOf(c) == "RAIN_MAN") 5 else 20
        "RIBBON" -> 10
        "ANIMAL" -> 5
        else -> if (c.displayName == "Paulownia Chaff 1") 10 else 0
    }

    // ---- Play ----

    private fun matches(c: Card) = if (sakura && lightning(c)) field.toList() else field.filter { it.rank == c.rank }
    private fun label(c: Card, got: List<Card>) = Msg("captureCards", got)

    private fun picks(c: Card, id: String, cards: List<Card>): List<Opt> {
        val m = matches(c)
        return when {
            m.isEmpty() -> listOf(Opt("$id:", Msg("trailCard", c), cards, button = false))
            m.size == 1 || m.size == 3 && !(sakura && lightning(c)) -> listOf(Opt("$id:" + m.joinToString("+") { "${it.id}" }, label(c, m), cards, button = false))
            else -> m.map { Opt("$id:${it.id}", label(c, listOf(it)), cards, button = cards.isEmpty()) }
        }
    }

    override fun options(seat: Int): List<Opt> = when (step) {
        Step.FLIP -> picks(flipped!!, "FLIP", emptyList())
        Step.DECIDE -> listOf(Opt("STOP", Msg("stopWith", if (koi) worthNow(seat) else score(seat)), strong = true), Opt("GO", Msg(if (koi) "callKoiKoi" else "callGo")))
        Step.PLAY -> buildList {
            for (c in hands[seat]) addAll(picks(c, "PLAY:${c.id}", listOf(c)))
            if (go) {
                for ((m, g) in hands[seat].groupBy { it.rank }) if (g.size == 3) {
                    if (m !in shaken[seat] && field.any { it.rank == m }) add(Opt("BOMB:$m", Msg("playBomb", g), g, button = true))
                    if (m !in shaken[seat] && field.none { it.rank == m }) add(Opt("SHAKE:$m", Msg("showThree", g)))
                }
                if (passes[seat] > 0) add(Opt("SKIP", Msg("skipHandCard")))
            }
            if (isEmpty()) add(Opt("SKIP", Msg("skipHandCard"), strong = true))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "PLAY" -> {
                val c = opt.cards.single()
                take(seat, opt.cards)
                val got = p[2].split("+").mapNotNull { it.toIntOrNull() }.map { id -> field.first { it.id == id } }
                turns[seat]++
                log("playsCard", SeatRef(seat), c)
                if (go) goTurn(seat, c, got) else {
                    capture(seat, c, got)
                    flip(seat)
                }
            }
            "FLIP" -> {
                val c = flipped!!
                capture(seat, c, p[1].split("+").mapNotNull { it.toIntOrNull() }.map { id -> field.first { it.id == id } })
                flipped = null
                endTurn(seat)
            }
            "BOMB" -> {
                take(seat, opt.cards)
                turns[seat]++
                val f = field.first { it.rank == p[1].toInt() }
                log("bombs", SeatRef(seat), opt.cards)
                shakes[seat]++
                passes[seat] = 2
                field.remove(f)
                won[seat] += opt.cards + f
                steal(seat, 1)
                flip(seat)
            }
            "SHAKE" -> { shaken[seat] += p[1].toInt(); shakes[seat]++; log("shakes", SeatRef(seat), hands[seat].filter { it.rank == p[1].toInt() }) }
            "SKIP" -> { if (passes[seat] > 0) passes[seat]--; turns[seat]++; log("skipsHandCard", SeatRef(seat)); flip(seat) }
            "STOP" -> settle(seat)
            "GO" -> {
                called[seat]++
                lastScore[seat] = score(seat)
                log(if (koi) "callsKoiKoi" else "callsGo", SeatRef(seat), called[seat])
                pass(seat)
            }
        }
    }

    private fun capture(x: Int, c: Card, got: List<Card>) {
        if (got.isEmpty()) { field += c; return }
        field.removeAll(got)
        won[x] += got + c
        log("captures", SeatRef(x), c, got)
        if (sakura && lightning(c) && got[0].rank != c.rank) struck[got[0].rank] = x
        if (go && got.size == 3) stackTaken(x, c.rank)
    }

    private fun flip(x: Int) {
        if (stock.isEmpty()) return endTurn(x)
        val c = stock.removeAt(stock.size - 1)
        log("turnsUpCard", c)
        flipped = c
        val o = picks(c, "FLIP", emptyList())
        if (o.size == 1) { capture(x, c, o[0].id.substringAfter(':').split("+").mapNotNull { it.toIntOrNull() }.map { id -> field.first { it.id == id } }); flipped = null; endTurn(x) } else step = Step.FLIP
    }

    /** Korean play: nothing is taken until the stock card has been turned, which may spoil or double the catch. */
    private fun goTurn(x: Int, c: Card, got: List<Card>) {
        val f = stock.lastOrNull()
        if (f == null || f.rank != c.rank) {
            capture(x, c, got)
            flip(x)
        } else {
            stock.removeAt(stock.size - 1)
            log("turnsUpCard", f)
            val same = field.filter { it.rank == c.rank }
            field.removeAll(same)
            if (same.size == 1) {
                // Three of a month stick together until the fourth turns up.
                field += same + c + f
                stackOwner[c.rank] = x
                stacks[x]++
                log("stacks", SeatRef(x))
                if (turns[x] == 1) for (y in 0 until n) if (y != x) { points[y] -= 3 * factor; points[x] += 3 * factor }
                if (stacks[x] == 3) { log("threeStacks", SeatRef(x)); for (y in 0 until n) if (y != x) { points[y] -= 5 * factor; points[x] += 5 * factor }; over = true; return }
            } else {
                won[x] += same + c + f
                log("captures", SeatRef(x), c, same + f)
                if (hands[x].isNotEmpty() || turn != dealer) steal(x, 1)
            }
            endTurn(x)
        }
    }

    private fun stackTaken(x: Int, m: Int) = steal(x, if (stackOwner.remove(m) == x) 2 else 1)

    /** Every opponent hands over junk, ordinary junk first. */
    private fun steal(x: Int, k: Int) {
        for (y in 0 until n) if (y != x) repeat(k) {
            val j = won[y].filter { junk(it) > 0 }.minByOrNull { junk(it) } ?: return@repeat
            won[y].remove(j)
            won[x] += j
            log("stealsJunk", SeatRef(x), SeatRef(y))
        }
    }

    private fun endTurn(x: Int) {
        step = Step.PLAY
        if (go && field.isEmpty() && hands.any { it.isNotEmpty() }) { log("clearsTable", SeatRef(x)); steal(x, 1) }
        val need = if (koi) 1 else rule(if (n == 2) "goScoreTwo" else "goScoreThree", if (n == 2) 7 else 3)
        if (!sakura && score(x) >= need && score(x) > lastScore[x]) {
            log("hasSets", SeatRef(x), sets(x).map { Msg("flower_" + it.first) }, score(x))
            // With no cards left there is nothing more to gamble for.
            if (hands[x].isEmpty()) return settle(x)
            step = Step.DECIDE
            return
        }
        pass(x)
    }

    private fun pass(x: Int) {
        step = Step.PLAY
        turn = nextSeat(x)
        if (hands.any { it.isNotEmpty() }) return
        if (sakura) return count()
        // Nobody stopped in time.
        over = true
        log("noScore")
        if (go) nextFactor = minOf(factor * 2, 16)
        finishMatch()
    }

    /** How often the yaku of [x] count at Koi-Koi: twice from seven points on, and twice after somebody else called. */
    private fun koiTimes(x: Int) =
        (if (score(x) >= 7 && rule("doubleAtSevenPoints", true)) 2 else 1) * if ((0 until n).any { it != x && called[it] > 0 }) 2 else 1

    private fun worthNow(x: Int): Int = score(x) * koiTimes(x)

    private fun settle(x: Int) {
        over = true
        if (koi) { points[x] = counted(x, score(x), koiTimes(x)); log("winsHandFor", listOf(SeatRef(x)), points[x]); return finishMatch() }
        val base = score(x) + minOf(called[x], 2)
        var times = factor
        repeat(shakes[x]) { times *= 2 }
        repeat(maxOf(called[x] - 2, 0)) { times *= 2 }
        val brights = count(x, "BRIGHT") >= 3
        val junkWin = won[x].sumOf { junk(it) } >= 10
        if (count(x, "ANIMAL") >= 7) times *= 2
        counted(x, base, times)
        val due = IntArray(n)
        for (y in 0 until n) if (y != x) {
            var k = base * times
            if (brights && count(y, "BRIGHT") == 0) { k *= 2; log("brightPenalty", SeatRef(y)) }
            val pj = won[y].sumOf { junk(it) }
            if (junkWin && pj < 5) { k *= 2; log("junkPenalty", SeatRef(y)) }
            due[y] = k
        }
        // Having called Go and lost, a Player pays for everybody.
        val rash = (0 until n).filter { it != x && called[it] > 0 }
        if (n > 2 && rash.size == 1) { val all = due.sum(); due.fill(0); due[rash[0]] = all; log("goPenalty", SeatRef(rash[0])) }
        for (y in 0 until n) { points[y] -= due[y]; points[x] += due[y] }
        log("winsHandFor", listOf(SeatRef(x)), due.sum())
        finishMatch()
    }

    private fun count() {
        for (c in field.toList()) struck[c.rank]?.let { won[it] += c; field.remove(c) }
        over = true
        val sets = (0 until n).map { sets(it) }
        for (x in 0 until n) {
            points[x] = won[x].sumOf { worth(it) } - (0 until n).filter { it != x }.sumOf { y -> sets[y].sumOf { it.second } }
            if (sets[x].isNotEmpty()) log("hasSets", SeatRef(x), sets[x].map { Msg("flower_" + it.first) }, sets[x].sumOf { it.second })
        }
        finishMatch()
    }

    private fun finishMatch() {
        if (!go && s.dealNumber >= rule("roundsPerMatch", if (koi) 12 else 6)) crownBest()
    }

    override fun carryOut() = if (go) "$nextFactor" else ""
    override val target: Int? get() = if (go) rule("matchTarget", 50).takeIf { it > 0 } else null
    override fun table(viewer: Int) = field.sortedBy { it.rank } + listOfNotNull(flipped)
    override fun piles(viewer: Int) = listOfNotNull(flipped?.let { CardPile(listOf(it), Msg("pileTurnedUp")) })
    override fun status(viewer: Int) = when (step) {
        Step.FLIP -> Msg("chooseMatch", SeatRef(turn), flipped!!)
        Step.DECIDE -> Msg("decidesStatus", SeatRef(turn), score(turn))
        else -> Msg("stockStatus", SeatRef(turn), stock.size)
    }
    override fun rows(viewer: Int) = (0 until n).map { x -> SeatRow(x, won[x].sortedWith(compareBy({ listOf("BRIGHT", "ANIMAL", "RIBBON", "CHAFF").indexOf(tier(it)) }, { it.rank })), if (sakura) Msg("handPoints", won[x].sumOf { worth(it) }) else Msg("setsNote", score(x), called[x])) }
    override val handOrder get() = HandOrder.FIXED
    override fun handView(viewer: Int) = hands[viewer].sortedBy { it.rank }
    override fun reveal(seat: Int) = won[seat] to Msg("handPoints", if (sakura) won[seat].sumOf { worth(it) } else score(seat))

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        fun good(c: Card): Double = (if (sakura) worth(c) / 5.0 else when (tier(c)) { "BRIGHT" -> 5.0; "ANIMAL" -> 2.0; "RIBBON" -> 2.0; else -> junk(c) * 0.8 }) + (if (!sakura && kindOf(c) == "SAKE_CUP" && koi) 2.5 else 0.0) + 0.3
        return when (p[0]) {
            "PLAY", "FLIP" -> {
                val c = opt.cards.firstOrNull() ?: flipped!!
                val got = p.last().split("+").mapNotNull { it.toIntOrNull() }.map { id -> field.first { it.id == id } }
                if (got.isEmpty()) -good(c) + (if (hands[seat].count { it.rank == c.rank } > 1) 1.0 else 0.0) else {
                    val before = sets(seat).size
                    won[seat] += got + c
                    val more = sets(seat).size - before
                    repeat(got.size + 1) { won[seat].removeAt(won[seat].size - 1) }
                    good(c) + got.sumOf { good(it) } + more * 4 + (if (got.size == 3) 3 else 0) - (if (sakura && lightning(c)) 1 else 0)
                }
            }
            "BOMB" -> 14.0
            "SHAKE" -> 20.0
            "STOP" -> 1.0
            "GO" -> { val left = hands[seat].size; val rival = (0 until n).filter { it != seat }.maxOf { score(it) }; if (left >= 4 && rival < 2 && worthNow(seat) < 7) 1.4 else 0.2 }
            else -> if (hands[seat].all { c -> field.none { it.rank == c.rank } }) 0.5 else -2.0
        }
    }
}

private val flowerKeys = setOf("initialHandSize", "initialTableSize", "scopaSweepBonus", "viewingYakuEnabled", "doubleAtSevenPoints")
internal val flowerGames: Map<String, GameSpec> = mapOf(
    "hanafuda-koi-koi" to GameSpec(drops = flowerKeys, houseRules = listOf(
        GameRules.flag("viewingYakuEnabled", true, "Viewing Yaku", "The Sake Cup scores five with the Moon and with the Cherry Curtain."),
        GameRules.flag("doubleAtSevenPoints", true, "Seven Or More Doubles", "A hand worth seven points or more pays double."),
        GameRules.pick("roundsPerMatch", 12, listOf(3, 6, 12), "Rounds", "Deals in a Match."))) { FlowerGame(it, FlowerKind.KOI_KOI) },
    "go-stop-hwatu" to GameSpec(drops = flowerKeys, houseRules = listOf(
        GameRules.pick("goScoreThree", 3, listOf(3, 5), "Points To Stop With Three", "Points needed before you may stop when three play."),
        GameRules.pick("goScoreTwo", 7, listOf(5, 7), "Points To Stop With Two", "Points needed before you may stop when two play."),
        GameRules.target(50, 0, 30, 50, 100))) { FlowerGame(it, FlowerKind.GO_STOP) },
    "sakura-hanafuda" to GameSpec(drops = flowerKeys, houseRules = listOf(GameRules.pick("roundsPerMatch", 6, listOf(3, 6, 12), "Rounds", "Deals in a Match."))) { FlowerGame(it, FlowerKind.SAKURA) }
)
