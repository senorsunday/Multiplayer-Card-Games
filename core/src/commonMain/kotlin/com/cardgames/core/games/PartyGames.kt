package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Passing races: everyone passes a card left on each beat until somebody completes a set, then all race to
 * react and the last loses a letter (or gains a donkey mark).
 *  - Spoons / Pig: four of a kind. Spoons: only `n - 1` spoons are on the table.
 *  - Csapd le Csacsi: four cards of one suit, with lunges that may be fakes.
 */
class PassingRaceGame(s: GameSetup, private val suitSet: Boolean, private val word: String) : TableGame(s) {
    override val collecting get() = true
    private val letters = Lives(s, word.length)
    private val fakes = rule(if (suitSet) "fakeSlaps" else "bluffGrabAllowed", suitSet)
    private val deck = s.deck.toMutableList()
    private val discard = mutableListOf<Card>()
    private val passing = arrayOfNulls<Card>(n)
    /** Spoons draws from the stock one card at a time; Pig and Csacsi pass all together. */
    private val streaming = word == "SPOONS"
    private val order = mutableListOf<Int>()
    private var mover = -1
    private var real = false
    private var held = mutableListOf<Int>()

    init {
        if (!streaming) {
            // Exactly one full set per Player is in play.
            val seats = liveSeats.size
            val groups = if (suitSet) null else ranksIn(deck).shuffled(s.rng).take(seats)
            deck.clear()
            deck += if (groups != null) s.deck.filter { it.rank in groups } else suitPack(seats)
            deck.shuffle(s.rng)
        }
        dealFrom(deck, 4)
        turn = nextSeat(dealer)
        if (streaming) hands[turn] += deck.removeAt(deck.size - 1)
    }

    /** Four cards of one suit for every Player; from the fifth Player on, a suit supplies a second set. */
    private fun suitPack(seats: Int): List<Card> {
        val bySuit = s.deck.groupBy { it.suit }.values.toList()
        return (0 until seats).flatMap { i -> bySuit[i % bySuit.size].drop(i / bySuit.size * 4).take(4) }
    }

    override fun inPlay(seat: Int) = seat !in s.sittingOut && letters.alive(seat)
    private fun complete(x: Int) = (if (streaming) hands[x].groupBy { it.rank }.any { it.value.size >= 4 }
    else hands[x].size == 4 && (if (suitSet) hands[x].map { it.suit } else hands[x].map { it.rank }).distinct().size == 1)

    private val racing get() = mover >= 0
    override fun mayAct(seat: Int) = inPlay(seat) && if (racing) seat != mover && seat !in order && seat !in held
    else if (streaming) seat == turn || complete(seat) else passing[seat] == null
    override val playsAtOnce get() = true

    override fun options(seat: Int): List<Opt> = buildList {
        if (racing) {
            add(Opt("GRAB", Msg(grabKey), strong = true))
            if (fakes) add(Opt("HOLD", Msg("holdBack")))
            return@buildList
        }
        if (complete(seat)) add(Opt("GRAB", Msg(grabKey), strong = true))
        else if (fakes) add(Opt("FAKE", Msg("fakeGrab")))
        if (!streaming || seat == turn) hands[seat].forEach { add(Opt("PASS:${it.id}", Msg("passCard", it), listOf(it), button = false)) }
    }

    private val grabKey get() = if (streaming) "grabSpoon" else if (suitSet) "slapDown" else "touchNose"

    override fun apply(seat: Int, opt: Opt) {
        when {
            opt.id.startsWith("PASS") -> {
                val c = opt.cards.single()
                take(seat, listOf(c))
                if (streaming) stream(seat, c) else {
                    passing[seat] = c
                    turn = nextSeat(seat) { inPlay(it) && passing[it] == null }
                    if (liveSeats.all { passing[it] != null }) {
                        // Csacsi passes to the right, the others to the left.
                for (x in liveSeats) hands[nextSeat(x, if (suitSet) -1 else 1)] += passing[x]!!
                        passing.fill(null)
                        turn = nextSeat(dealer)
                    }
                }
            }
            opt.id == "HOLD" -> { held += seat; settle() }
            !racing -> {
                mover = seat
                real = opt.id == "GRAB"
                log(if (fakes) "lunges" else "grabsFirst", SeatRef(seat))
                settle()
            }
            else -> { order += seat; settle() }
        }
    }

    private fun stream(seat: Int, c: Card) {
        val next = nextSeat(seat)
        // The dealer feeds the line from the stock; the last Player's pass goes to the waste.
        if (next == nextSeat(dealer)) discard += c else hands[next] += c
        turn = next
        if (next == nextSeat(dealer)) {
            if (deck.isEmpty()) {
                deck += discard
                discard.clear()
                deck.shuffle(s.rng)
            }
            hands[next] += deck.removeAt(deck.size - 1)
        }
    }

    private fun settle() {
        val waiting = liveSeats.filter { it != mover && it !in order && it !in held }
        if (!real && fakes) {
            // Reacting to a fake costs a letter.
            if (waiting.isNotEmpty()) { turn = pace(waiting); return }
            val fooled = order.toList()
            log("wasFake", SeatRef(mover))
            order.clear()
            held.clear()
            mover = -1
            if (fooled.isNotEmpty()) lose(fooled) else resume()
            return
        }
        val losers = held.toList()
        if (losers.isEmpty() && waiting.size == 1) return lose(waiting)
        if (waiting.isEmpty()) return lose(listOf(losers.last()))
        turn = pace(waiting)
    }

    /** The table clock runs on the AIs still to react, so a Player who dawdles is beaten to it. */
    private fun pace(waiting: List<Int>): Int = waiting.filter { it in s.ai }.ifEmpty { waiting }.let { it[s.rng.nextInt(it.size)] }

    private fun resume() {
        turn = if (streaming) liveSeats.first { hands[it].size > 4 } else liveSeats.first { passing[it] == null }
    }

    private fun lose(seats: List<Int>) {
        for (x in seats) {
            letters.left[x]--
            points[x] = -1
            log("getsLetter", SeatRef(x), word.take(word.length - letters.left[x]))
            if (!letters.alive(x)) log("isOut", SeatRef(x))
        }
        champion = letters.survivor
        over = true
    }

    override fun carryOut() = letters.encode()
    override val unit get() = "pts"
    override fun status(viewer: Int) = if (racing) Msg(if (fakes) "lungeStatus" else "raceStatus", SeatRef(mover))
    else if (!streaming && passing[viewer] != null) Msg("waitingForPasses") else Msg(if (suitSet) "collectSuit" else "collectRank")

    override fun rows(viewer: Int) = (0 until n).map {
        SeatRow(it, emptyList(), Msg("lettersNote", word.take(word.length - letters.left[it]).ifEmpty { "–" }))
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double = when (opt.id) {
        "GRAB" -> if (!fakes || !racing) 100.0 else 0.3 + order.size * 0.4
        "HOLD" -> 0.5
        "FAKE" -> -1.5
        else -> opt.cards[0].let { c -> -hands[seat].count { if (suitSet) it.suit == c.suit else it.rank == c.rank }.toDouble() }
    }
}

/**
 * Kemps: swap with the four cards on the table until someone holds four of a kind, then signal your partner,
 * who calls Kemps. Signals are open to everyone, but only partners know which one of the four is theirs.
 */
class KempsGame(s: GameSetup) : TableGame(s) {
    private val pairs = n / 2
    override val teams = List(pairs) { p -> (0 until n).filter { it % pairs == p } }
    private val deck = s.deck.toMutableList()
    private val pool = mutableListOf<Card>()
    private var passes = 0
    /** Each side's agreed signal, kept for the Match so rivals can work it out. */
    private val codes = s.carry.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == pairs } ?: List(pairs) { s.rng.nextInt(4) }
    private val lastSignal = IntArray(n) { -1 }

    init {
        dealFrom(deck, 4)
        repeat(4) { pool += deck.removeAt(deck.size - 1) }
        turn = nextSeat(dealer)
    }

    private fun quad(x: Int) = hands[x].map { it.rank }.distinct().size == 1
    private fun side(x: Int) = teams[x % pairs]

    override fun options(seat: Int): List<Opt> = buildList {
        for (h in hands[seat]) for (t in pool) add(Opt("SWAP:${h.id}:${t.id}", Msg("swapFor", h, t), listOf(h), button = false))
        for (g in 0..3) add(Opt("SIGNAL:$g", Msg("gesture$g")))
        add(Opt("KEMPS", Msg("callKemps"), strong = true))
        for (p in 0 until pairs) if (p != seat % pairs) add(Opt("STOP:$p", Msg("stopKemps", teams[p].map { SeatRef(it) })))
        add(Opt("PASS", Msg("pass")))
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "SWAP" -> {
                val h = hands[seat].first { it.id == p[1].toInt() }
                val t = pool.first { it.id == p[2].toInt() }
                hands[seat][hands[seat].indexOf(h)] = t
                pool[pool.indexOf(t)] = h
                passes = 0
                log("swapsFor", SeatRef(seat), t, h)
            }
            "SIGNAL" -> {
                lastSignal[seat] = p[1].toInt()
                log("makesGesture", SeatRef(seat), Msg("gesture${p[1]}"))
            }
            "KEMPS" -> {
                // It must be a partner who holds the four, not the caller.
                val ok = side(seat).any { it != seat && quad(it) }
                log(if (ok) "kempsRight" else "kempsWrong", SeatRef(seat))
                finish(seat % pairs, if (ok) 1 else -1)
                return
            }
            "STOP" -> {
                val t = p[1].toInt()
                val ok = teams[t].any { quad(it) }
                log(if (ok) "stopRight" else "stopWrong", SeatRef(seat), teams[t].map { SeatRef(it) })
                if (ok) finish(seat % pairs, 1) else finish(seat % pairs, -rule("stopKempsPenalty", 1))
                return
            }
            else -> passes++
        }
        turn = nextSeat(seat)
        if (passes >= n) {
            // Nobody wants these four: they are cleared for new ones.
            passes = 0
            if (deck.size < 4) {
                log("deckRanOut")
                over = true
                return
            }
            pool.clear()
            repeat(4) { pool += deck.removeAt(deck.size - 1) }
            log("newPool")
        }
    }

    private fun finish(team: Int, pts: Int) {
        for (x in teams[team]) points[x] = pts
        over = true
    }

    override fun carryOut() = codes.joinToString(",")
    override val target: Int? get() = rule("matchTarget", 5)
    override fun table(viewer: Int) = pool.toList()
    override fun status(viewer: Int) = Msg("kempsStatus", SeatRef(turn), Msg("gesture${codes[viewer % pairs]}"))
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), if (lastSignal[it] < 0) Msg("noSignalYet") else Msg("gesture${lastSignal[it]}")) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        fun count(cs: List<Card>) = cs.groupBy { it.rank }.maxOf { it.value.size }
        return when (p[0]) {
            "KEMPS" -> if (side(seat).any { it != seat && lastSignal[it] == codes[seat % pairs] }) 50.0 else -50.0
            // Most gestures are bluffs, and stopping a side for nothing loses the Deal, so only now and then.
            "STOP" -> if (teams[p[1].toInt()].any { lastSignal[it] >= 0 } && rng.nextInt(40) == 0) 8.0 else -50.0
            "SIGNAL" -> if (quad(seat)) (if (p[1].toInt() == codes[seat % pairs] && lastSignal[seat] != codes[seat % pairs]) 40.0 else -9.0) else -3.0
            "SWAP" -> if (quad(seat)) -20.0 else {
                val h = hands[seat].first { it.id == p[1].toInt() }
                val t = pool.first { it.id == p[2].toInt() }
                val gain = count(hands[seat] - h + t) - count(hands[seat])
                if (gain > 0) 5.0 + gain else -2.0
            }
            else -> 0.0
        }
    }
}

/**
 * Aluette: no trumps and no following suit. The four Luettes and four Doubles outrank every Ace; the side of
 * the Player with the most tricks scores the Deal. Partners signal their high cards, and rivals may notice.
 */
class AluetteGame(s: GameSetup) : TableGame(s) {
    override val teams = listOf(listOf(0, 2), listOf(1, 3))
    private val trick = mutableListOf<Pair<Int, Card>>()
    private val won = IntArray(n)
    /** The trick at which each Seat reached its count, which settles ties. */
    private val reached = IntArray(n)
    private var played = 0
    private var streakSeat = -1
    private var streak = 0
    private val seenBy = List(n) { mutableListOf<Msg>() }
    private var signalled = BooleanArray(n)

    init {
        dealFrom(s.deck.toMutableList(), 9)
        turn = nextSeat(dealer)
    }

    private fun strength(c: Card): Int {
        val i = LUETTES.indexOf(c.suit to c.rank)
        if (i >= 0) return 100 - i
        return if (c.rank == 1) 50 else c.rank
    }

    override fun options(seat: Int): List<Opt> = buildList {
        hands[seat].forEach { add(Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false)) }
        if (rule("secretSignalsAllowed", true) && !signalled[seat]) {
            // A signal may be a bluff, so every one is on offer.
            for (i in LUETTES.indices) add(Opt("SIGNAL:$i", Msg("signalCard", Msg("luette$i"))))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id.startsWith("SIGNAL")) {
            signalled[seat] = true
            val m = Msg("signalSeen", SeatRef(seat), Msg("luette${opt.id.substringAfter(':')}"))
            for (x in 0 until n) if (x == (seat + 2) % 4 || (x % 2 != seat % 2 && s.rng.nextInt(4) == 0)) seenBy[x] += m
            return
        }
        val c = opt.cards.single()
        take(seat, listOf(c))
        trick += seat to c
        turn = nextSeat(seat)
        if (trick.size < 4) return
        val best = trick.maxOf { strength(it.second) }
        val tops = trick.filter { strength(it.second) == best }
        played++
        if (tops.size > 1) {
            // A spoiled trick counts for nobody and the same Player leads again.
            log("trickSpoiled")
            turn = trick[0].first
        } else {
            val w = tops.single().first
            won[w]++
            reached[w] = played
            streak = if (streakSeat == w) streak + 1 else 1
            streakSeat = w
            log("winsTrick", SeatRef(w), tops.single().second)
            turn = w
        }
        finishTrick(trick.toList(), tops.singleOrNull()?.first)
        trick.clear()
        signalled = BooleanArray(n)
        if (played == 9) {
            val top = won.max()
            val w = (0 until n).filter { won[it] == top }.minBy { reached[it] }
            // Mordienne: a Player who trailed all Deal and swept the last tricks scores double.
            val mordienne = rule("mordienne", true) && streakSeat == w && streak == won[w] && won[w] >= 3 && tricksInARowAtEnd()
            for (x in teams[w % 2]) points[x] = if (mordienne) 2 else 1
            log(if (mordienne) "mordienne" else "mostTricks", SeatRef(w), won[w])
            over = true
        }
    }

    private fun tricksInARowAtEnd() = reached[streakSeat] == 9

    override val target: Int? get() = rule("matchTargetPoints", 5)
    override fun table(viewer: Int) = trick.map { it.second }
    override fun status(viewer: Int) = seenBy[viewer].lastOrNull()?.let { Msg("trickNoAndNote", played + 1, SeatRef(turn), it) } ?: Msg("trickNo", played + 1, SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("tricksNote", won[it])) }
    override fun reveal(seat: Int) = emptyList<Card>() to Msg("tricksNote", won[seat])

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        if (opt.id.startsWith("SIGNAL")) {
            val i = opt.id.substringAfter(':').toInt()
            return if (hands[seat].any { LUETTES[i] == it.suit to it.rank } && played < 2) 60.0 - i else -60.0
        }
        val me = strength(opt.cards[0])
        val best = trick.maxByOrNull { strength(it.second) }
        val top = best?.let { strength(it.second) } ?: 0
        return when {
            best == null -> if (me in 10..60) me * 0.1 else -me * 0.02
            best.first % 2 == seat % 2 && top >= 11 -> -me * 0.1
            me > top -> 20 - me * 0.1
            else -> -me * 0.1
        }
    }

    private companion object {
        val LUETTES = listOf(
            "COINS" to 3, "CUPS" to 3, "COINS" to 2, "CUPS" to 2,
            "CUPS" to 9, "COINS" to 9, "BATONS" to 2, "SWORDS" to 2
        )
    }
}

/**
 * Pattern Prophet (Eleusis): the Dealer picks a secret law; Scientists play to the Mainline and learn only whether
 * each card fits. A Scientist sure of the law may turn Prophet and call the verdicts, at their own risk.
 */
class PatternProphetGame(s: GameSetup) : TableGame(s) {
    private val stock = s.deck.toMutableList()
    private val main = mutableListOf<Card>()
    private val side = mutableListOf<Card>()
    private var law = -1
    private var prophet = -1
    private var prophetAt = 0
    private var prophetGood = 0
    private var prophetCaught = 0
    private val fallen = BooleanArray(n)
    private var plays = 0
    private var pending: Pair<Int, Card>? = null

    init {
        for (x in 0 until n) if (x != dealer) repeat(minOf(14, (stock.size - 12) / (n - 1))) { hands[x] += stock.removeAt(stock.size - 1) }
        main += stock.removeAt(stock.size - 1)
        turn = dealer
    }

    private fun ok(c: Card) = LAWS[law](main, c)
    private fun scientist(x: Int) = x != dealer && x != prophet

    override fun options(seat: Int): List<Opt> = when {
        law < 0 -> LAWS.indices.map { Opt("LAW:$it", Msg("law$it")) }
        pending != null -> listOf(Opt("SAY:1", Msg("sayFits")), Opt("SAY:0", Msg("sayBreaks")))
        else -> buildList {
            hands[seat].forEach { add(Opt("PLAY:${it.id}", Msg("playCard", it), listOf(it), button = false)) }
            add(Opt("NONE", Msg("noPlayFits")))
            if (prophet < 0 && !fallen[seat] && plays >= n && (0 until n).count { scientist(it) } > 1) add(Opt("PROPHET", Msg("becomeProphet"), strong = true))
        }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "LAW" -> { law = p[1].toInt(); log("lawChosen", SeatRef(seat)); turn = nextSeat(seat) { scientist(it) } }
            "PROPHET" -> {
                prophet = seat
                prophetAt = plays
                prophetGood = 0
                prophetCaught = 0
                log("becomesProphet", SeatRef(seat))
                advance(seat)
            }
            "NONE" -> {
                val fits = hands[seat].firstOrNull { ok(it) }
                if (fits == null) {
                    // Right: the hand is thrown in for one four cards smaller.
                    val size = (hands[seat].size - 4).coerceAtLeast(0)
                    log("noPlayRight", SeatRef(seat))
                    stock.addAll(0, hands[seat])
                    hands[seat].clear()
                    repeat(minOf(size, stock.size)) { hands[seat] += stock.removeAt(stock.size - 1) }
                } else {
                    log("noPlayWrong", SeatRef(seat), fits)
                    take(seat, listOf(fits))
                    main += fits
                    penalty(seat, 5)
                }
                plays++
                advance(seat)
            }
            "PLAY" -> {
                val c = opt.cards.single()
                take(seat, listOf(c))
                pending = seat to c
                if (prophet >= 0) turn = prophet else judge(null)
            }
            "SAY" -> judge(p[1] == "1")
        }
    }

    private fun judge(said: Boolean?) {
        val (seat, c) = pending!!
        pending = null
        val fits = ok(c)
        plays++
        if (fits) main += c else side += c
        log(if (fits) "cardFits" else "cardBreaks", SeatRef(seat), c)
        if (said != null && said != fits) {
            // An overthrown Prophet draws five and can't try again; the Player who exposed them pays nothing.
            log("prophetFalls", SeatRef(prophet))
            fallen[prophet] = true
            penalty(prophet, 5)
            prophet = -1
        } else {
            if (said != null) if (fits) prophetGood++ else prophetCaught++
            if (!fits) penalty(seat, rule("wrongCardPenalty", 2))
        }
        advance(seat)
    }

    private fun penalty(x: Int, k: Int) = repeat(minOf(k, stock.size)) { hands[x] += stock.removeAt(stock.size - 1) }

    private fun advance(from: Int) {
        if ((0 until n).any { it != dealer && hands[it].isEmpty() } || stock.isEmpty() || plays >= 40 + n * 5) return finish()
        turn = nextSeat(from) { scientist(it) }
    }

    private fun finish() {
        log("lawWas", Msg("law$law"))
        val players = (0 until n).filter { it != dealer }
        val most = players.maxOf { hands[it].size }
        for (x in players) points[x] = most - hands[x].size + (if (hands[x].isEmpty()) 4 else 0)
        if (prophet >= 0) points[prophet] += prophetGood + 2 * prophetCaught
        // The Dealer matches the best score, capped by twice the cards played before the true Prophet appeared.
        val best = players.maxOf { points[it] }
        points[dealer] = if (prophet >= 0) minOf(best, 2 * prophetAt) else best
        over = true
    }

    override val target: Int? get() = null
    override fun table(viewer: Int) = main.takeLast(12)
    override fun status(viewer: Int) = when {
        law < 0 -> Msg("dealerPicksLaw", SeatRef(dealer))
        viewer == dealer -> Msg("lawStatus", Msg("law$law"), SeatRef(turn))
        pending != null -> Msg("prophetJudges", SeatRef(prophet), pending!!.second)
        else -> Msg("scienceStatus", SeatRef(turn), main.size, side.size)
    }

    override fun rows(viewer: Int) = (0 until n).map {
        SeatRow(it, if (it == dealer) side.takeLast(8) else emptyList(), when (it) {
            dealer -> if (law < 0) null else Msg(if (side.isEmpty()) "knowsLaw" else "rejectedNote")
            prophet -> Msg("prophetNote")
            else -> Msg("cardCount", hands[it].size)
        })
    }

    /** Laws still consistent with everything on the table. */
    private fun possible(): List<Int> = LAWS.indices.filter { l -> (1 until main.size).all { LAWS[l](main.subList(0, it), main[it]) } }

    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        val opts = options(seat)
        if (law < 0) return opts[rng.nextInt(opts.size)]
        val laws = possible().ifEmpty { LAWS.indices.toList() }
        pending?.let { (_, c) ->
            val yes = laws.count { LAWS[it](main, c) } * 2 >= laws.size
            return opts[if (yes) 0 else 1]
        }
        if (tier >= 5 && laws.size == 1 && main.size >= 8) opts.firstOrNull { it.id == "PROPHET" }?.let { return it }
        val plays = opts.filter { it.cards.isNotEmpty() }
        val best = plays.maxByOrNull { o -> laws.count { LAWS[it](main, o.cards[0]) } + rng.nextDouble() } ?: return opts.first()
        if (laws.size == 1 && laws.none { LAWS[it](main, best.cards[0]) }) return opts.first { it.id == "NONE" }
        return best
    }

    private companion object {
        fun red(c: Card) = c.suit == "HEARTS" || c.suit == "DIAMONDS"
        fun v(c: Card) = if (c.rank == 14) 1 else c.rank

        /** Each law judges [Card] against the Mainline so far. */
        val LAWS: List<(List<Card>, Card) -> Boolean> = listOf(
            { m, c -> red(c) != red(m.last()) },
            { m, c -> if (red(m.last())) v(c) >= v(m.last()) else v(c) <= v(m.last()) },
            { m, c -> c.suit != m.last().suit },
            { m, c -> v(c) % 2 != v(m.last()) % 2 },
            { m, c -> if (v(m.last()) % 2 == 0) red(c) else !red(c) },
            { m, c -> c.suit == m.last().suit || v(c) == v(m.last()) },
            { m, c -> kotlin.math.abs(v(c) - v(m.last())).let { it in 1..4 || it >= 9 } },
            { m, c -> if (v(m.last()) <= 7) v(c) > 7 else v(c) <= 7 },
            { m, c -> if (m.size % 2 == 1) !red(c) else red(c) },
            { m, c -> if (m.last().suit == "SPADES" || m.last().suit == "CLUBS") v(c) % 2 == 1 else v(c) % 2 == 0 },
            { m, c -> m.size < 2 || red(c) == red(m[m.size - 2]) },
            { m, c -> (v(c) + v(m.last())) % 3 != 0 }
        )
    }
}

/**
 * Haggle: ten colour cards and two scraps of the scoring rules each. Trade cards and rules until the clock runs
 * out, then every hand is scored by the full rule sheet. Colours: ♦ orange, ♠ blue, ♥ red, ♣ yellow, Jokers white.
 */
class HaggleGame(s: GameSetup) : TableGame(s) {
    private val clues = List(n) { mutableSetOf<Int>() }
    private val rounds = rule("haggleRounds", 6)
    private var turns = 0
    private var proposer = 0
    private var offer: Offer? = null
    private var give: List<Card> = emptyList()

    /** [give] for [k] cards of [want], or a rule for a rule when [clue] is set. */
    private class Offer(val to: Int, val give: List<Card>, val want: String, val clue: Int)

    init {
        dealFrom(s.deck.toMutableList(), 10)
        // Each scrap is dealt twice at a full table, so rules can be cross-checked.
        val scraps = List(n * 2) { it % RULES }.shuffled(s.rng)
        for (i in 0 until n) clues[i] += scraps.drop(i * 2).take(2)
        proposer = nextSeat(dealer)
        turn = proposer
    }

    private fun suitMsg(q: String): Any = if (q == "JOKER") Msg("whiteJokers") else SuitRef(q)

    override fun options(seat: Int): List<Opt> {
        val o = offer
        if (o != null) {
            val pay = hands[seat].filter { it.suit == o.want }.take(o.give.size)
            return buildList {
                if (o.clue >= 0) for (c in clues[seat]) add(Opt("CLUE:$c", Msg("answerWithRule", Msg("haggle$c"))))
                else if (pay.size == o.give.size) add(Opt("ACCEPT", Msg("acceptTrade"), strong = true))
                add(Opt("REFUSE", Msg("refuseTrade")))
            }
        }
        if (give.isNotEmpty()) return buildList {
            for (x in 0 until n) if (x != seat) for (q in COLOURS) if (q != give[0].suit) add(Opt("OFFER:$x:$q", Msg("offerTo", give.size, SeatRef(x), suitMsg(q))))
            add(Opt("BACK", Msg("back")))
        }
        return buildList {
            for (c in hands[seat]) add(pick(listOf(c)))
            for (x in 0 until n) if (x != seat) for (c in clues[seat]) add(Opt("SHOW:$x:$c", Msg("offerRule", SeatRef(x), Msg("haggle$c"))))
            add(Opt("PASS", Msg("pass")))
        }
    }

    private fun pick(cards: List<Card>) = Opt("PICK", Msg("offerCards"), cards, button = false)

    override fun pickSizes(seat: Int, listed: List<Opt>): Set<Int> = if (offer == null && give.isEmpty()) (1..4).toSet() else super.pickSizes(seat, listed)
    override fun match(seat: Int, cards: List<Card>) =
        if (offer != null || give.isNotEmpty() || cards.size > 4 || !hands[seat].containsAll(cards)) emptyList() else listOf(pick(cards))

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "PICK" -> give = opt.cards
            "BACK" -> give = emptyList()
            "OFFER" -> {
                offer = Offer(p[1].toInt(), give, p[2], -1)
                log("offersTrade", SeatRef(seat), SeatRef(p[1].toInt()), give, suitMsg(p[2]))
                give = emptyList()
                turn = p[1].toInt()
            }
            "SHOW" -> {
                offer = Offer(p[1].toInt(), emptyList(), "", p[2].toInt())
                log("offersRule", SeatRef(seat), SeatRef(p[1].toInt()))
                turn = p[1].toInt()
            }
            "CLUE" -> {
                clues[seat] += offer!!.clue
                clues[proposer] += p[1].toInt()
                log("rulesSwapped", SeatRef(proposer), SeatRef(seat))
                next()
            }
            "ACCEPT" -> {
                val o = offer!!
                val pay = hands[seat].filter { it.suit == o.want }.take(o.give.size)
                hands[seat].removeAll(pay)
                hands[proposer].removeAll(o.give)
                hands[seat] += o.give
                hands[proposer] += pay
                log("tradeDone", SeatRef(proposer), SeatRef(seat))
                next()
            }
            "REFUSE" -> { log("tradeRefused", SeatRef(seat)); next() }
            else -> next()
        }
    }

    private fun next() {
        offer = null
        proposer = nextSeat(proposer)
        turn = proposer
        if (++turns >= rounds * n) finish()
    }

    private fun count(x: Int, q: String) = hands[x].count { it.suit == q }

    private fun finish() {
        val total = IntArray(n)
        for (x in 0 until n) {
            // Rule 12: cards beyond thirteen are lost at random.
            while (hands[x].size > 13) hands[x].removeAt(s.rng.nextInt(hands[x].size))
        }
        for (x in 0 until n) total[x] = handScore(x, (0 until RULES).toSet())
        // Rule 4: five blues cost every rival ten, unless they hold three reds for each such set.
        for (x in 0 until n) for (y in 0 until n) if (x != y) {
            val sets = count(x, BLUE) / 5
            total[y] -= 10 * (sets - count(y, RED) / 3).coerceAtLeast(0)
        }
        // Rule 6: the most yellows earn that number squared; ties go to the next highest.
        soleMost(YELLOW)?.let { total[it] += count(it, YELLOW) * count(it, YELLOW) }
        // Rule 7: the most reds count double unless tied.
        val reds = (0 until n).maxOf { count(it, RED) }
        (0 until n).filter { count(it, RED) == reds }.singleOrNull()?.let { total[it] += 3 * reds }
        // Rule 8: seven or more of one colour knock a hand out.
        for (x in 0 until n) if (COLOURS.any { count(x, it) >= 7 }) total[x] = 0
        for (x in 0 until n) points[x] = total[x]
        for (r in 0 until RULES) log("haggleReveal", Msg("haggle$r"))
        over = true
    }

    private fun soleMost(q: String): Int? =
        (0 until n).groupBy { count(it, q) }.filter { it.key > 0 && it.value.size == 1 }.maxByOrNull { it.key }?.value?.single()

    /** What a hand is worth on its own under the rules in [known]. */
    private fun handScore(x: Int, known: Set<Int>): Int {
        val c = COLOURS.associateWith { count(x, it) }
        val blue = c.getValue(BLUE)
        // Rule 2: oranges only count up to the number of blues.
        val orange = c.getValue(ORANGE).let { if (2 in known) minOf(it, blue) else it }
        // Rule 1: more than three whites and none of them count.
        val white = c.getValue(WHITE).let { if (1 in known && it > 3) 0 else it }
        var t = orange * 4 + white * 5 + c.getValue(RED) * 3 + blue * 2 + c.getValue(YELLOW)
        // Rule 9: each set of all five colours adds ten.
        if (9 in known) t += 10 * c.values.min()
        // Rule 10: a pyramid of 4, 3, 2 and 1 with nothing else doubles the hand.
        if (10 in known && c.values.sorted() == listOf(0, 1, 2, 3, 4)) t *= 2
        return t
    }

    override val target: Int? get() = null
    override fun status(viewer: Int): Msg {
        val o = offer
        return if (o != null && o.to == viewer && o.clue < 0) Msg("tradeStatus", SeatRef(proposer), o.give, o.give.size, suitMsg(o.want))
        else if (o != null && o.clue >= 0) Msg("ruleTradeStatus", SeatRef(proposer), SeatRef(o.to))
        else Msg("haggleStatus", SeatRef(turn), (rounds * n - turns + n - 1) / n)
    }

    override fun rows(viewer: Int) = listOf(SeatRow(viewer, emptyList(), Msg("knownRules", clues[viewer].sorted().map { Msg("haggle$it") })))

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        val worth = mapOf(ORANGE to 4, WHITE to 5, RED to 3, BLUE to 2, YELLOW to 1)
        return when (p[0]) {
            "ACCEPT" -> offer!!.let { o -> (worth.getValue(o.give[0].suit) - worth.getValue(o.want)) * o.give.size + if (count(seat, o.want) > 4) 2.0 else 0.4 }
            "REFUSE" -> 0.5
            "CLUE" -> 2.0 + rng.nextDouble()
            "OFFER" -> -worth.getValue(give[0].suit) * 0.1 + worth.getValue(p[2]) * 0.4 + (if (count(seat, p[2]) >= 5) -5 else 0) + rng.nextDouble()
            "BACK" -> -9.0
            "SHOW" -> if (clues[seat].size < 6) 1.2 + rng.nextDouble() else -1.0
            "PICK" -> 1.0 + count(seat, opt.cards[0].suit) * 0.2 + rng.nextDouble()
            else -> 0.0
        }
    }

    private companion object {
        const val RULES = 13
        const val ORANGE = "DIAMONDS"
        const val BLUE = "SPADES"
        const val RED = "HEARTS"
        const val YELLOW = "CLUBS"
        const val WHITE = "JOKER"
        val COLOURS = listOf(ORANGE, BLUE, RED, YELLOW, WHITE)
    }
}
