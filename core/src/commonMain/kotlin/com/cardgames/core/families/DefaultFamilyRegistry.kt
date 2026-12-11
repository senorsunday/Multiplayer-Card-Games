package com.cardgames.core.families

import com.cardgames.core.catalog.FamilyRegistry

/**
 * Seeds the open FamilyRegistry with all 10 mechanical Game Families.
 */
object DefaultFamilyRegistry {
    fun create(): FamilyRegistry = FamilyRegistry().apply {
        register(TrickTakingFamily)
        register(PokerVyingFamily)
        register(SheddingClimbingFamily)
        register(RummyMeldingFamily)
        register(FishingFamily)
        register(RealTimeReflexFamily)
        register(BluffingSocialFamily)
        register(MemoryGridFamily)
        register(LayoutAddingFamily)
        register(CompendiumFamily)
    }
}
