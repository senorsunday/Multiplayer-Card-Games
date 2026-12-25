package com.cardgames.core.games

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.HouseRuleSpec

/** House rules offered by games that play their own rules. One key keeps one meaning across games. */
internal object GameRules {
    fun flag(key: String, on: Boolean, label: String, description: String) =
        HouseRuleSpec(key, label, description, on.toString(), listOf("true", "false"))

    fun pick(key: String, default: Any, options: List<Any>, label: String, description: String) =
        HouseRuleSpec(key, label, description, default.toString(), options.map { it.toString() })

    /** Points that end the Match; 0 plays on until the Players stop. */
    fun target(default: Int, vararg options: Int) =
        pick("matchTarget", default, options.toList(), "Match Target", "Total score that ends the Match. 0 plays on until you stop.")

    fun lives(default: Int, vararg options: Int) =
        pick("lives", default, options.toList(), "Lives", "How many losses each Player can take before being knocked out.")
}

/** Swaps in the house rules of a preset's own game, and makes their defaults part of its ruleset. */
internal fun PresetMetadata.withOwnRules(): PresetMetadata {
    val spec = GameRegistry.spec(id) ?: return this
    val keep = houseRuleSpecs.filter { it.key in spec.keeps }
    val specs = spec.houseRules + keep
    return copy(
        houseRuleSpecs = specs,
        defaultRuleset = defaultRuleset.copy(
            startingPlayChips = if (spec.chips) defaultRuleset.startingPlayChips else 0L,
            houseRules = defaultRuleset.houseRules - spec.drops + spec.houseRules.associate { it.key to it.defaultValue }
        )
    )
}
