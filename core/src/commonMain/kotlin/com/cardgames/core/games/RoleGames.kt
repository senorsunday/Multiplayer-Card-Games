package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Court Intrigue: two hidden roles each and a purse of tokens. Claim any role's action, block with a claimed
 * role, or challenge a claim; whoever is wrong loses an influence. The last Seat with influence wins.
 */
class CourtIntrigueGame(s: GameSetup) : TableGame(s) {
    private enum class Act(val role: String?, val cost: Int, val targeted: Boolean, val blockers: List<String>) {
        INCOME(null, 0, false, emptyList()),
        FOREIGN_AID(null, 0, false, listOf("TREASURER")),
        COUP(null, 7, true, emptyList()),
        TAX("TREASURER", 0, false, emptyList()),
        ASSASSINATE("ASSASSIN", 3, true, listOf("WARDEN")),
        STEAL("CAPTAIN", 0, true, listOf("CAPTAIN", "ENVOY")),
        EXCHANGE("ENVOY", 0, false, emptyList())
    }

    private enum class Step { ACT, REPLY, BLOCK_REPLY, LOSE, EXCHANGE }

    private val deck = s.deck.toMutableList()
    private val tokens = IntArray(n) { rule("startingTokens", 2) }
    private val forced = rule("forcedCoupTokens", 10)
    private val shown = List(n) { mutableListOf<Card>() }
    private var step = Step.ACT
    private var actor = 0
    private var act = Act.INCOME
    private var aim = -1
    private var blocker = -1
    private var blockRole = ""
    private val waiting = mutableListOf<Int>()
    private var afterLoss: () -> Unit = {}

    init {
        dealFrom(deck, 2)
        // Head to head, the first Player starts one token behind.
        actor = nextSeat(dealer)
        if (n == 2) tokens[actor] = maxOf(0, tokens[actor] - 1)
        turn = actor
    }

    private fun alive(x: Int) = hands[x].isNotEmpty()
    private fun role(c: Card) = c.attr("role")!!
    private fun roleMsg(r: String) = Msg("role_$r")
    private fun has(x: Int, r: String) = hands[x].any { role(it) == r }

    override fun options(seat: Int): List<Opt> = when (step) {
        Step.ACT -> buildList {
            val rich = tokens[seat] >= forced
            for (a in Act.entries) {
                if (tokens[seat] < a.cost || (rich && a != Act.COUP)) continue
                if (a.targeted) {
                    for (x in 0 until n) if (x != seat && alive(x) && !(a == Act.STEAL && tokens[x] == 0)) add(Opt("${a.name}:$x", Msg("court_${a.name}_on", SeatRef(x))))
                } else add(Opt(a.name, Msg("court_${a.name}")))
            }
        }
        Step.REPLY -> buildList {
            add(Opt("ALLOW", Msg("allow")))
            if (act.role != null && !onlyBlock) add(Opt("CHALLENGE", Msg("challenge"), strong = true))
            if (!act.targeted || seat == aim) for (b in act.blockers) add(Opt("BLOCK:$b", Msg("blockAs", roleMsg(b))))
        }
        Step.BLOCK_REPLY -> listOf(Opt("ALLOW", Msg("allow")), Opt("CHALLENGE", Msg("challenge"), strong = true))
        Step.LOSE -> hands[seat].map { Opt("LOSE:${it.id}", Msg("giveUp", roleMsg(role(it))), listOf(it), button = true) }
        Step.EXCHANGE -> hands[seat].map { Opt("RETURN:${it.id}", Msg("putBack", roleMsg(role(it))), listOf(it), button = true) }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (step) {
            Step.ACT -> {
                act = Act.valueOf(p[0])
                aim = p.getOrNull(1)?.toInt() ?: -1
                tokens[seat] -= act.cost
                if (aim >= 0) log("courtDeclares_${act.name}", SeatRef(seat), SeatRef(aim)) else log("courtDeclares_${act.name}", SeatRef(seat))
                if (act.role == null && act.blockers.isEmpty()) return resolve()
                ask(Step.REPLY, seat)
            }
            Step.REPLY -> when (p[0]) {
                "ALLOW" -> nextReply { resolve() }
                "CHALLENGE" -> contest(seat, actor, act.role!!,
                    // A disproved action fails and its cost is returned.
                    caught = { tokens[actor] += act.cost; endTurn() },
                    proved = {
                        // The target may still block a proven action, but not challenge it again.
                        if (act.targeted && act.blockers.isNotEmpty() && alive(aim)) {
                            waiting.clear()
                            step = Step.REPLY
                            turn = aim
                            onlyBlock = true
                        } else resolve()
                    })
                else -> {
                    blocker = seat
                    blockRole = p[1]
                    onlyBlock = false
                    log("courtBlocks", SeatRef(seat), roleMsg(blockRole))
                    ask(Step.BLOCK_REPLY, seat)
                }
            }
            Step.BLOCK_REPLY -> when (p[0]) {
                "ALLOW" -> nextReply { endTurn() }
                else -> contest(seat, blocker, blockRole, caught = { resolve() }, proved = { endTurn() })
            }
            Step.LOSE -> {
                val c = hands[seat].first { it.id == p[1].toInt() }
                take(seat, listOf(c))
                shown[seat] += c
                log("courtLoses", SeatRef(seat), roleMsg(role(c)))
                if (!alive(seat)) log("isOut", SeatRef(seat))
                if (!checkEnd()) afterLoss()
            }
            Step.EXCHANGE -> {
                val c = hands[seat].first { it.id == p[1].toInt() }
                take(seat, listOf(c))
                deck += c
                if (hands[seat].size == 2 - shown[seat].size) {
                    deck.shuffle(s.rng)
                    endTurn()
                }
            }
        }
    }

    /** After a proven claim the target may still block, but not challenge again. */
    private var onlyBlock = false
    private var turnsTaken = 0

    override fun match(seat: Int, cards: List<Card>) = options(seat).filter { it.cards == cards }

    private fun ask(next: Step, claimant: Int) {
        step = next
        waiting.clear()
        var x = claimant
        repeat(n - 1) {
            x = (x + 1) % n
            if (alive(x)) waiting += x
        }
        turn = waiting.removeAt(0)
    }

    private fun nextReply(done: () -> Unit) {
        if (onlyBlock) {
            onlyBlock = false
            return done()
        }
        if (waiting.isEmpty()) done() else turn = waiting.removeAt(0)
    }

    private fun contest(challenger: Int, claimant: Int, r: String, caught: () -> Unit, proved: () -> Unit) {
        val proof = hands[claimant].firstOrNull { role(it) == r }
        if (proof == null) {
            log("courtCaught", SeatRef(challenger), SeatRef(claimant), roleMsg(r))
            lose(claimant, caught)
        } else {
            log("courtProved", SeatRef(claimant), roleMsg(r), SeatRef(challenger))
            // The proven card goes back for a fresh one.
            hands[claimant].remove(proof)
            deck += proof
            deck.shuffle(s.rng)
            hands[claimant] += deck.removeAt(deck.size - 1)
            lose(challenger, proved)
        }
    }

    private fun lose(x: Int, then: () -> Unit) {
        if (!alive(x)) return then()
        step = Step.LOSE
        turn = x
        afterLoss = then
    }

    private fun resolve() {
        when (act) {
            Act.INCOME -> tokens[actor] += 1
            Act.FOREIGN_AID -> tokens[actor] += 2
            Act.TAX -> tokens[actor] += 3
            Act.COUP, Act.ASSASSINATE -> return lose(aim) { endTurn() }
            Act.STEAL -> {
                val k = minOf(2, tokens[aim])
                tokens[aim] -= k
                tokens[actor] += k
            }
            Act.EXCHANGE -> {
                repeat(minOf(2, deck.size)) { hands[actor] += deck.removeAt(deck.size - 1) }
                step = Step.EXCHANGE
                turn = actor
                return
            }
        }
        endTurn()
    }

    private fun checkEnd(): Boolean {
        val left = (0 until n).filter { alive(it) }
        if (left.size > 1) return false
        points[left.single()] = 1
        over = true
        return true
    }

    private fun endTurn() {
        if (checkEnd()) return
        turnsTaken++
        onlyBlock = false
        actor = nextSeat(actor) { alive(it) }
        turn = actor
        step = Step.ACT
    }

    override val unit get() = "wins"
    override fun status(viewer: Int) = when (step) {
        Step.ACT -> Msg("courtTurn", SeatRef(turn))
        Step.REPLY -> Msg("courtReply", SeatRef(turn), SeatRef(actor), Msg("court_${act.name}"))
        Step.BLOCK_REPLY -> Msg("courtBlockReply", SeatRef(turn), SeatRef(blocker), roleMsg(blockRole))
        Step.LOSE -> Msg("courtLoseStatus", SeatRef(turn))
        Step.EXCHANGE -> Msg("courtExchangeStatus", SeatRef(turn))
    }

    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, shown[it], Msg("tokensAndCards", tokens[it], hands[it].size)) }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        fun claimWorth(r: String?) = if (r == null || has(seat, r)) 1.0 else -0.9 - seen(seat, r) * 0.8
        return when (p[0]) {
            "ALLOW" -> 0.6
            "CHALLENGE" -> {
                val r = if (step == Step.REPLY) act.role!! else blockRole
                val at = if (step == Step.REPLY && act == Act.ASSASSINATE && seat == aim) 0.5 else 0.0
                seen(seat, r) * 0.9 - 1.1 + at
            }
            "BLOCK" -> if (has(seat, p[1])) 3.0 else if (act == Act.ASSASSINATE) 0.7 - seen(seat, p[1]) * 0.5 else -0.3 - seen(seat, p[1]) * 0.5
            "LOSE", "RETURN" -> when (role(opt.cards[0])) {
                "TREASURER" -> 0.0
                "CAPTAIN" -> 0.3
                "ASSASSIN" -> 0.4
                "WARDEN" -> 0.6
                else -> 0.8
            } + if (hands[seat].count { role(it) == role(opt.cards[0]) } > 1) 1.0 else 0.0
            else -> {
                val a = Act.valueOf(p[0])
                val threat = p.getOrNull(1)?.toInt()?.let { tokens[it] * 0.12 + hands[it].size * 0.1 } ?: 0.0
                when (a) {
                    Act.COUP -> 4.0
                    Act.ASSASSINATE -> 2.4
                    Act.TAX -> 1.8
                    Act.STEAL -> 1.4
                    Act.EXCHANGE -> 0.4
                    Act.FOREIGN_AID -> 1.1
                    // The longer it drags on, the more an unblockable token is worth.
                    Act.INCOME -> 0.8 + turnsTaken * 0.03
                } + threat + (if (a.role != null) claimWorth(a.role) - 0.6 else 0.0)
            }
        }
    }

    /** Copies of [r] this Seat can account for: its own and those turned up. */
    private fun seen(seat: Int, r: String) = hands[seat].count { role(it) == r } + shown.sumOf { h -> h.count { role(it) == r } }

    override fun timeoutChoice(seat: Int, rng: Random) =
        options(seat).let { o -> o.firstOrNull { it.id == "ALLOW" || it.id == "INCOME" } ?: choose(seat, 10, rng) }
}

/**
 * Royal Courier: hold one card, draw one, play one for its effect. A round goes to the last Seat in, or to the
 * highest Courier when the deck runs out. Seals needed: 7 with two Players, 5 with three, otherwise 4.
 */
class RoyalCourierGame(s: GameSetup) : TableGame(s) {
    private val deck = s.deck.toMutableList()
    private val aside: Card
    private val faceUp: List<Card>
    private val out = BooleanArray(n)
    private val shielded = BooleanArray(n)
    private val played = List(n) { mutableListOf<Card>() }
    /** What each Seat knows for sure about others' cards. */
    private val known = List(n) { HashMap<Int, Card>() }
    private var draft: Card? = null
    private var draftTarget = -1

    init {
        aside = deck.removeAt(deck.size - 1)
        faceUp = if (n == 2) List(3) { deck.removeAt(deck.size - 1) } else emptyList()
        for (i in 1..n) hands[(dealer + i) % n] += deck.removeAt(deck.size - 1)
        turn = nextSeat(dealer)
        draw()
    }

    private fun draw() {
        shielded[turn] = false
        hands[turn] += deck.removeAt(deck.size - 1)
    }

    private fun role(c: Card) = c.attr("role")!!
    private fun roleMsg(rank: Int) = Msg("courier_$rank")
    private fun targets(seat: Int) = (0 until n).filter { it != seat && !out[it] && !shielded[it] }

    override fun options(seat: Int): List<Opt> {
        val d = draft
        if (d != null) {
            if (d.rank == 1 && draftTarget >= 0) return (2..8).map { Opt("GUESS:$it", Msg("guessRole", roleMsg(it))) }
            val who = targets(seat) + if (d.rank == 5) listOf(seat) else emptyList()
            return who.map { Opt("AT:$it", Msg("target", SeatRef(it))) }
        }
        // The Chancellor may not stay in hand beside the Envoy or the Regent.
        val must = hands[seat].firstOrNull { it.rank == 7 }?.takeIf { hands[seat].any { c -> c.rank == 5 || c.rank == 6 } }
        return hands[seat].filter { must == null || it == must }.map { Opt("PLAY:${it.id}", Msg("playRole", roleMsg(it.rank)), listOf(it), button = true) }
    }

    override fun apply(seat: Int, opt: Opt) {
        val p = opt.id.split(":")
        when (p[0]) {
            "PLAY" -> {
                val c = opt.cards.single()
                take(seat, listOf(c))
                played[seat] += c
                forget(seat, c)
                log("courierPlays", SeatRef(seat), roleMsg(c.rank))
                when (c.rank) {
                    4 -> { shielded[seat] = true; endTurn() }
                    7 -> endTurn()
                    8 -> { eliminate(seat); endTurn() }
                    else -> if (c.rank != 5 && targets(seat).isEmpty()) {
                        log("noTarget")
                        endTurn()
                    } else draft = c
                }
            }
            "AT" -> {
                draftTarget = p[1].toInt()
                if (draft!!.rank != 1) {
                    effect(seat, draftTarget)
                    endTurn()
                }
            }
            "GUESS" -> {
                val x = draftTarget
                val g = p[1].toInt()
                val hit = hands[x][0].rank == g
                log(if (hit) "guessRight" else "guessWrong", SeatRef(seat), SeatRef(x), roleMsg(g))
                if (hit) eliminate(x)
                endTurn()
            }
        }
    }

    private fun effect(seat: Int, x: Int) {
        when (draft!!.rank) {
            2 -> {
                known[seat][x] = hands[x][0]
                log("courierLooks", SeatRef(seat), SeatRef(x))
            }
            3 -> {
                val a = hands[seat][0].rank
                val b = hands[x][0].rank
                known[seat][x] = hands[x][0]
                known[x][seat] = hands[seat][0]
                if (a == b) log("duelTied", SeatRef(seat), SeatRef(x))
                else (if (a < b) seat else x).let { log("duelLost", SeatRef(it)); eliminate(it) }
            }
            5 -> {
                val c = hands[x].removeAt(0)
                played[x] += c
                forget(x, c)
                log("courierDiscards", SeatRef(x), roleMsg(c.rank))
                if (c.rank == 8) eliminate(x) else hands[x] += if (deck.isNotEmpty()) deck.removeAt(deck.size - 1) else aside
            }
            6 -> {
                val a = hands[seat].removeAt(0)
                val b = hands[x].removeAt(0)
                hands[seat] += b
                hands[x] += a
                for (k in known) { k.remove(seat); k.remove(x) }
                known[seat][x] = a
                known[x][seat] = b
                log("courierSwaps", SeatRef(seat), SeatRef(x))
            }
        }
    }

    private fun forget(seat: Int, c: Card) {
        for (k in known) if (k[seat] == c) k.remove(seat)
    }

    private fun eliminate(x: Int) {
        out[x] = true
        played[x] += hands[x]
        hands[x].clear()
        log("isOut", SeatRef(x))
    }

    private fun endTurn() {
        draft = null
        draftTarget = -1
        val left = (0 until n).filter { !out[it] }
        if (left.size == 1 || deck.isEmpty()) {
            val best = left.maxOf { hands[it][0].rank }
            val tied = left.filter { hands[it][0].rank == best }
            // Equal Couriers compare the total of the cards they discarded.
            val top = tied.maxOf { x -> played[x].sumOf { it.rank } }
            for (w in tied.filter { x -> played[x].sumOf { it.rank } == top }) {
                points[w] = 1
                log("winsSeal", SeatRef(w))
            }
            over = true
            return
        }
        turn = nextSeat(turn) { !out[it] }
        draw()
    }

    override val target: Int
        get() = rule("tokensToWin", 0).takeIf { it > 0 } ?: when (n) { 2 -> 7; 3 -> 5; else -> 4 }

    override fun table(viewer: Int) = faceUp
    override fun status(viewer: Int): Msg {
        val seen = known[viewer].entries.firstOrNull { !out[it.key] }
        return if (seen != null) Msg("courierKnows", SeatRef(turn), deck.size, SeatRef(seen.key), roleMsg(seen.value.rank))
        else Msg("courierTurn", SeatRef(turn), deck.size)
    }

    override fun rows(viewer: Int) = (0 until n).map {
        SeatRow(it, played[it], Msg(if (out[it]) "outNote" else if (shielded[it]) "shieldedNote" else "inNote"))
    }

    override fun value(seat: Int, opt: Opt, rng: Random): Double {
        val p = opt.id.split(":")
        return when (p[0]) {
            "GUESS" -> {
                val g = p[1].toInt()
                known[seat][draftTarget]?.let { return if (it.rank == g) 50.0 else -5.0 }
                val gone = (played.flatten() + faceUp + hands[seat]).count { it.rank == g }
                (s.deck.count { it.rank == g } - gone).toDouble()
            }
            "AT" -> {
                val x = p[1].toInt()
                if (x == seat) return -3.0
                val k = known[seat][x]
                when (draft!!.rank) {
                    3 -> if (k == null) 0.0 else if (k.rank < hands[seat][0].rank) 9.0 else -9.0
                    5 -> if (k?.rank == 8) 20.0 else 0.5
                    else -> if (k != null) 2.0 else 0.0
                } + s.scores.getOrElse(x) { 0 } * 0.3
            }
            else -> {
                val c = opt.cards[0]
                val keep = hands[seat].first { it != c }
                when (c.rank) {
                    8 -> -50.0
                    3 -> if (keep.rank >= 5) 3.0 else -2.0
                    6 -> if (keep.rank <= 3) 1.0 else -2.0
                    1 -> if (known[seat].any { !out[it.key] && it.value.rank > 1 }) 12.0 else 2.0
                    4 -> 2.2
                    2 -> 2.0
                    5 -> if (keep.rank == 8) -1.0 else 1.0
                    else -> 0.0
                }
            }
        }
    }
}
