package com.cardgames.core.engine

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.families.*
import com.cardgames.core.games.GameRegistry
import com.cardgames.core.model.Ruleset

/** The rules engine a table runs. Several catalog presets can share one engine, configured by their rulesets. */
enum class TableEngine {
    TRICK, POKER, BLACKJACK, TRUCO, MATCHING, CLIMBING, DURAK, FISHING, RATSCREW, SPEED, WAR,
    RUMMY, CHEAT, GO_FISH, GOLF, THIRTY_ONE, CUCKOO, CRIBBAGE, SEVENS, NINETY_NINE, COMPENDIUM,
    /** The preset's own [com.cardgames.core.games.TableGame]. */
    GAME
}

/**
 * Single source of truth for which engine runs a preset. The table controller, deck sizing,
 * lobby rules check and tutorials all route through here, so a preset never runs one engine
 * at the table and is described as another elsewhere.
 */
object TableEngineRouting {

    fun engineFor(preset: PresetMetadata, ruleset: Ruleset = preset.defaultRuleset): TableEngine {
        val id = preset.id
        if (GameRegistry.has(id)) return TableEngine.GAME
        return when (ruleset.familyId) {
            PokerVyingEngine.FAMILY_ID -> when {
                BlackjackTableSubEngine.isBlackjackPreset(id) -> TableEngine.BLACKJACK
                TrucoTableSubEngine.isTrucoPreset(id) -> TableEngine.TRUCO
                else -> TableEngine.POKER
            }
            SheddingClimbingEngine.FAMILY_ID -> {
                val mode = ruleset.stringRule("mode", SheddingMode.MATCHING_SHEDDING.name)
                when {
                    mode == SheddingMode.ATTACK_DEFEND_DURAK.name || id.contains("durak") -> TableEngine.DURAK
                    mode == SheddingMode.COMBO_CLIMBING.name -> TableEngine.CLIMBING
                    else -> TableEngine.MATCHING
                }
            }
            FishingEngine.FAMILY_ID -> TableEngine.FISHING
            RealTimeReflexEngine.FAMILY_ID -> when (id) {
                in SpeedSubEngine.PRESET_IDS -> TableEngine.SPEED
                in WarSubEngine.PRESET_IDS -> TableEngine.WAR
                else -> TableEngine.RATSCREW
            }
            RummyMeldingEngine.FAMILY_ID -> TableEngine.RUMMY
            BluffingSocialEngine.FAMILY_ID -> if (id in GoFishSubEngine.PRESET_IDS) TableEngine.GO_FISH else TableEngine.CHEAT
            MemoryGridEngine.FAMILY_ID -> when (id) {
                in ThirtyOneSubEngine.PRESET_IDS -> TableEngine.THIRTY_ONE
                in CuckooSubEngine.PRESET_IDS -> TableEngine.CUCKOO
                else -> TableEngine.GOLF
            }
            LayoutAddingEngine.FAMILY_ID -> when (id) {
                in CribbageSubEngine.PRESET_IDS -> TableEngine.CRIBBAGE
                in SevensSubEngine.PRESET_IDS -> TableEngine.SEVENS
                else -> TableEngine.NINETY_NINE
            }
            CompendiumEngine.FAMILY_ID -> TableEngine.COMPENDIUM
            else -> TableEngine.TRICK
        }
    }
}
