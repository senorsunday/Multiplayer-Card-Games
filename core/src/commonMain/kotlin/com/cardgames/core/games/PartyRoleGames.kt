package com.cardgames.core.games

import com.cardgames.core.deck.Card
import kotlin.random.Random

/**
 * Raja, Mantri, Chor, Sipahi: everybody draws a role worth points. Raja and guard show themselves, the others tell the table
 * who they are, truthfully or not, and the guard has to find the thief.
 */
class RajaMantriGame(s: GameSetup) : TableGame(s) {
    private enum class Role(val worth: Int, val card: Pair<String, Int>) {
        RAJA(1000, "SPADES" to 13), MANTRI(800, "CLUBS" to 14), SIPAHI(500, "DIAMONDS" to 11), CHOR(0, "SPADES" to 11), RANI(900, "HEARTS" to 12), VILLAGER(300, "CLUBS" to 2)
    }

    private val cast = Role.entries.take(n)
    private val roles: List<Role>
    private val claims = arrayOfNulls<Role>(n)
    private val guesser: Role = if (rule("whoGuesses", "SIPAHI") == "MANTRI") Role.MANTRI else Role.SIPAHI
    private val finder: Int
    /** The Seats that have shown their role; the rest are suspects. */
    private val shown: Set<Int>
    private var asking = true

    init {
        val marks = s.deck.shuffled(s.rng).let { d -> cast.map { r -> d.first { it.suit == r.card.first && it.rank == r.card.second } } }.shuffled(s.rng)
        for (x in 0 until n) hands[x] += marks[x]
        roles = (0 until n).map { x -> cast.first { it.card == hands[x][0].suit to hands[x][0].rank } }
        finder = roles.indexOf(guesser)
        shown = setOf(roles.indexOf(Role.RAJA), finder)
        for (x in shown) log("showsRole", SeatRef(x), Msg("figure${roles[x].name}"))
        turn = nextSeat(finder) { it !in shown }
    }

    private val suspects get() = (0 until n).filter { it !in shown }

    override fun options(seat: Int): List<Opt> =
        if (asking) cast.filter { it != Role.RAJA && it != guesser }.map { Opt("SAY:${it.name}", Msg("sayRole", Msg("figure${it.name}")), strong = it == roles[seat]) } + Opt("QUIET", Msg("sayNothing"))
        else suspects.map { Opt("ACCUSE:$it", Msg("accuse", SeatRef(it))) }

    override fun apply(seat: Int, opt: Opt) {
        if (asking) {
            claims[seat] = opt.id.substringAfter(':', "").takeIf { it.isNotEmpty() }?.let { Role.valueOf(it) }
            claims[seat]?.let { log("claimsRole", SeatRef(seat), Msg("figure${it.name}")) } ?: log("keepsQuiet", SeatRef(seat))
            val done = nextSeat(seat) { it !in shown }
            if (done == nextSeat(finder) { it !in shown }) { asking = false; turn = finder } else turn = done
            return
        }
        val who = opt.id.substringAfter(':').toInt()
        val thief = roles.indexOf(Role.CHOR)
        for (x in 0 until n) points[x] = roles[x].worth
        log(if (who == thief) "findsThief" else "missesThief", SeatRef(seat), SeatRef(who), SeatRef(thief))
        // A wrong guess hands the finder's points to the thief.
        if (who != thief) { points[thief] = points[finder]; points[finder] = 0 }
        over = true
        if (rule("dealsPerMatch", 10).let { it > 0 && s.dealNumber >= it }) crownBest()
    }

    override val target: Int? get() = null
    override fun status(viewer: Int) = if (asking) Msg("roleClaimStatus", SeatRef(turn)) else Msg("findThiefStatus", SeatRef(turn))
    override fun rows(viewer: Int) = (0 until n).map { x ->
        val said = claims[x]
        SeatRow(x, if (x in shown) hands[x].toList() else emptyList(), if (x in shown) Msg("figure${roles[x].name}") else if (said != null) Msg("saysRole", Msg("figure${said.name}")) else null)
    }
    override fun table(viewer: Int) = emptyList<Card>()
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = hands[seat] to Msg("figure${roles[seat].name}")
    override fun choose(seat: Int, tier: Int, rng: Random): Opt {
        val o = options(seat)
        fun say(r: Role) = o.first { it.id == "SAY:${r.name}" }
        if (asking) {
            val honest = suspects.filter { claims[it] != null }.map { claims[it] }
            val innocent = cast.filter { it != Role.RAJA && it != guesser && it != Role.CHOR }
            // The thief borrows a role, sometimes one already claimed; the others now and then muddy the water.
            return if (roles[seat] == Role.CHOR) (if (rng.nextInt(8) == 0) say(Role.CHOR) else say(innocent.filter { it !in honest }.ifEmpty { innocent }.random(rng)))
            else if (rng.nextInt(6) == 0) o.random(rng) else say(roles[seat])
        }
        // Two Players with one claim are the likeliest place to look; an open confession is only half believed.
        return o.maxBy { a ->
            val x = a.id.substringAfter(':').toInt()
            val c = claims[x]
            (if (c == null) 0.8 else if (c == Role.CHOR) 0.5 else if (claims.count { it == c } > 1) 1.5 else 0.3) + rng.nextDouble() * 0.6
        }
    }
}

/**
 * Irish Snap: cards are flipped to a running count from Ace to King. When card and count agree everybody slaps, and the last
 * hand down takes the pile; so does a hand that comes down for nothing.
 */
class IrishSnapGame(s: GameSetup) : TableGame(s) {
    private val pile = mutableListOf<Card>()
    private var count = 0
    private var mover: Int
    private var racing = false
    private val order = mutableListOf<Int>()
    private var flips = 0

    init { dealAll(s.deck.toMutableList()); mover = dealer; turn = dealer }

    private val match get() = pile.isNotEmpty() && low(pile.last()) == count
    private fun after(x: Int) = nextSeat(x) { hands[it].isNotEmpty() }

    override fun mayAct(seat: Int) = if (racing) seat !in order else seat == mover || pile.isNotEmpty()
    /** Only while hands race down: a slap for one card mustn't land on the next. */
    override val playsAtOnce get() = racing

    override fun options(seat: Int): List<Opt> = when {
        racing -> listOf(Opt("SLAP", Msg("slapDown"), strong = true))
        seat == mover -> listOf(Opt("FLIP", Msg("flipCalling", RankRef(count % 13 + 1)), strong = true)) + if (pile.isNotEmpty()) listOf(Opt("SLAP", Msg("slapDown"))) else emptyList()
        else -> listOf(Opt("SLAP", Msg("slapDown")))
    }

    override fun apply(seat: Int, opt: Opt) {
        if (opt.id == "FLIP") {
            val c = hands[seat].removeAt(0)
            pile += c
            count = count % 13 + 1
            flips++
            log("callsRank", SeatRef(seat), RankRef(count), c)
            mover = after(seat)
            val holders = (0 until n).filter { hands[it].isNotEmpty() }
            if (match) { racing = true; order.clear(); turn = pace() } else if (holders.size <= 1) lose(holders.firstOrNull() ?: seat) else turn = mover
            return
        }
        if (!racing) { log("slapsWrong", SeatRef(seat), pile.size); return pickUp(seat) }
        order += seat
        val waiting = (0 until n).filter { it !in order }
        if (waiting.size > 1) { turn = pace(); return }
        racing = false
        log("slapsLast", SeatRef(waiting[0]), pile.size)
        pickUp(waiting[0])
    }

    /** The table clock runs on the AIs still to react, so a Player who dawdles is beaten to it. */
    private fun pace(): Int = (0 until n).filter { it !in order }.let { w -> w.filter { it in s.ai }.ifEmpty { w } }.let { it[s.rng.nextInt(it.size)] }

    /** The pile goes under the loser's own cards and the count starts again to their left. */
    private fun pickUp(x: Int) {
        hands[x] += pile
        pile.clear()
        count = 0
        val holders = (0 until n).filter { hands[it].isNotEmpty() }
        if (holders.size == 1) return lose(x)
        // Luck can keep a pile going round for a very long time; then the biggest pile loses.
        if (flips > 400) return lose(holders.maxBy { hands[it].size })
        mover = after(x)
        turn = mover
    }

    private fun lose(x: Int) {
        log("losesRound", SeatRef(x))
        points[x] = 1
        over = true
    }

    override val lowerWins get() = true
    override val target: Int? get() = rule("matchTarget", 3).takeIf { it > 0 }
    /** Nobody may look at their own cards. */
    override fun handView(viewer: Int) = hands[viewer].take(1).mapIndexed { i, c -> faceDown(i, c) }
    override fun table(viewer: Int) = pile.takeLast(1)
    override fun status(viewer: Int) = if (racing) Msg("snapNow") else Msg("snapStatus", SeatRef(turn), RankRef(count % 13 + 1), pile.size)
    override fun rows(viewer: Int) = (0 until n).map { SeatRow(it, emptyList(), Msg("cardCount", hands[it].size)) }
    override fun reveal(seat: Int): Pair<List<Card>, Msg?> = emptyList<Card>() to Msg("cardCount", hands[seat].size)
    override fun choose(seat: Int, tier: Int, rng: Random): Opt = options(seat).first()
}

internal val partyRoleGames: Map<String, GameSpec> = mapOf(
    "raja-mantri" to GameSpec(houseRules = listOf(
        GameRules.pick("dealsPerMatch", 10, listOf(5, 10, 20, 0), "Deals per Match", "Deals before the Match ends. 0 plays on until you stop."),
        GameRules.pick("whoGuesses", "SIPAHI", listOf("SIPAHI", "MANTRI"), "Who Finds the Thief", "The role that shows itself and has to name the thief."))) { RajaMantriGame(it) },
    "irish-snap" to GameSpec(houseRules = listOf(GameRules.target(1, 1, 3, 5, 0))) { IrishSnapGame(it) }
)
