package com.cardgames.app.data

// Platform-free preference types, shared with the web build (:web compiles this file).

enum class AppThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class TableFeltTheme(val defaultLabel: String) {
    EMERALD_FELT("Emerald Felt"),
    MIDNIGHT_NAVY("Midnight Navy"),
    BURGUNDY_PARLOR("Burgundy Parlor"),
    WARM_WALNUT("Warm Walnut")
}

enum class CardBackPattern(val defaultLabel: String) {
    CLASSIC_LATTICE("Classic Lattice"),
    ROYAL_TARTAN("Royal Tartan"),
    GEOMETRIC_DIAMOND("Geometric Diamond"),
    HANAFUDA_CREST("Hanafuda Crest")
}
