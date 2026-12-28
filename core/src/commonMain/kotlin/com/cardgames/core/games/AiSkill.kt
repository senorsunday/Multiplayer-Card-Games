package com.cardgames.core.games

import kotlin.random.Random

/**
 * What an AI Player's skill level means, the same in every game: a better Player lets their attention slip less often.
 *
 * Skill can't be noise on [TableGame.value], because every game rates moves on a scale of its own: noise that drowns one
 * game's ratings changes nothing in another. How often an AI slips needs no scale.
 */
object AiSkill {
    const val LOWEST = 1
    const val HIGHEST = 10
    val LEVELS = LOWEST..HIGHEST

    /** Chance in a hundred, by level, of a turn played without thinking. */
    private val slipPercent = intArrayOf(75, 60, 48, 37, 28, 20, 13, 7, 3, 0)

    fun slips(tier: Int, rng: Random): Boolean {
        val chance = slipPercent[tier.coerceIn(LEVELS) - LOWEST]
        return chance > 0 && rng.nextInt(100) < chance
    }
}
