package com.cardgames.core.games

import com.cardgames.core.deck.Card
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import kotlin.random.Random

// Shared by the tests that check games against rules written out a second time.

private val registry = DefaultFamilyRegistry.create()

/** The first Deal of [id], dealt from [seed], with [rules] on top of the default house rules. */
internal fun deal(id: String, players: Int, seed: Int, rules: Map<String, String> = emptyMap()): TableGame {
    val preset = requireNotNull(registry.getPreset(id)) { id }
    val ruleset = preset.defaultRuleset.copy(houseRules = preset.defaultRuleset.houseRules + rules)
    val seats = (0 until players).map { Seat(it, "p$it", "P$it", isAi = true) }
    val hub = TableMatchController("real-$id", preset, ruleset, PlayMode.SOLO_AI, seats, Random(seed))
    return TableMatchController::class.java.getDeclaredField("game").apply { isAccessible = true }.get(hub) as TableGame
}

/** Every table size [id] can be dealt for by its own rules. */
internal fun tableSizes(id: String): IntRange = registry.getPreset(id)!!.let { it.minPlayers.coerceAtLeast(2)..it.maxPlayers }

internal class Trick(val cards: List<Pair<Int, Card>>, val winner: Int, val trump: String?)

/** Plays the Deal out, handing each move to [watch] before it is made, and returns the tricks played. */
internal fun TableGame.playOut(seed: Int, pick: (List<Opt>, Random) -> Opt = { o, r -> o.random(r) }, watch: (Int, List<Opt>, Opt) -> Unit = { _, _, _ -> }): List<Trick> {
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
internal val bidder: (List<Opt>, Random) -> Opt = { o, r -> (o.filter { it.id != "PASS" }.take(3).ifEmpty { o }).random(r) }

internal fun winner(cards: List<Pair<Int, Card>>, trump: String?, suitOf: (Card) -> String = { it.suit }, power: (Card) -> Int): Int {
    val led = suitOf(cards.first().second)
    return cards.maxBy { (_, c) -> (if (trump != null && suitOf(c) == trump) 1000 else if (suitOf(c) == led) 500 else 0) + power(c) }.first
}
