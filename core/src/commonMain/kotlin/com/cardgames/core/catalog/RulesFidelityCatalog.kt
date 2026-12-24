package com.cardgames.core.catalog

/**
 * How closely a preset's default settings follow the game's standard rules.
 *
 * Most presets run an engine built for their own rules. Some still run a related game's engine
 * until their own is built (for example Old Maid currently plays Cheat's claim-and-challenge rules).
 * Those are [SIMPLIFIED]: the lobby and catalog say which game's rules they play instead, so nobody
 * sits down expecting the real game.
 */
enum class RulesFidelity { STANDARD, SIMPLIFIED }

data class RulesFidelityInfo(
    val fidelity: RulesFidelity,
    /** Preset whose rules this one actually plays, when [fidelity] is [RulesFidelity.SIMPLIFIED]. */
    val playsLikePresetId: String? = null
)

object RulesFidelityCatalog {

    /**
     * Presets that run another game's engine, keyed to the preset whose rules they play.
     * Found by the rules review of December 2026: each one either falls through to a family's
     * default engine or relies on house-rule keys no engine reads.
     */
    private val STAND_INS: Map<String, String> = buildMap {
        // Bluffing & Social: everything without its own engine plays Cheat.
        listOf(
            "liars-deck", "court-intrigue", "royal-courier", "kemps", "old-maid-babanuki",
            "liars-poker-escalation", "bhabhi-thulla", "quartets", "verish-ne-verish",
            "authors-literature", "mentiroso", "pattern-prophet", "gops-goofspiel",
            "haggle-sackson", "csapd-le-csacsi", "aluette-signals"
        ).forEach { put(it, "cheat") }
        // Real-Time & Reflex: foundation races, passing and trading games play Egyptian Ratscrew.
        listOf(
            "nertz", "spoons", "commodity-pit", "lightning-deck-race", "four-of-a-kind-dash",
            "pig-race", "racing-demon", "spy-swap-quartets"
        ).forEach { put(it, "egyptian-ratscrew") }
        put("spit", "speed")
        put("california-speed", "speed")
        // Memory & Grid.
        listOf("cabo-cambio", "concentration-pairs", "trash-garbage", "four-card-peek-swap", "dam-cameroon")
            .forEach { put(it, "golf-grid") }
        put("whisky-poker", "thirty-one")
        put("fifty-one-commerce", "thirty-one")
        // Layout & Adding.
        listOf("kings-in-the-corner", "spite-and-malice", "russian-bank-crapette", "clockwork-race", "pishe-pasha")
            .forEach { put(it, "ninety-nine") }
        listOf("pope-joan-stops", "play-or-pay", "snip-snap-snorem").forEach { put(it, "sevens") }
        // Compendium: rummy compendiums currently deal Barbu's trick contracts.
        listOf("telefunken", "loba-carioca", "canadian-salad", "coiffeur-jass", "custom-medley").forEach { put(it, "barbu") }
        // Poker & Vying: banking, comparing and wild-card games fall back to plain poker betting.
        listOf(
            "oicho-kabu", "mus", "baccarat-punto-banco", "red-dog-acey-deucey", "in-between-yablon",
            "andar-bahar", "guts-poker", "island-stud", "schwimmen-blitz", "le-truc"
        ).forEach { put(it, "five-card-draw") }
        listOf(
            "chinese-poker", "anaconda-poker", "bull-poker", "follow-the-queen", "baseball-poker",
            "iron-cross-poker", "cincinnati-liz", "sviten-special"
        ).forEach { put(it, "texas-holdem") }
        put("ochko-twenty-one", "blackjack")
        // Shedding & Climbing.
        listOf("page-one", "go-boom", "mao", "palace-castle", "yaniv", "skitgubbe")
            .forEach { put(it, "crazy-eights") }
        put("dhumbal-jhyap", "big-two")
        put("swoop", "big-two")
        // Fishing: building and stealing games play Scopa-style captures with no builds.
        listOf("casino", "royal-casino", "cassino-build", "casino-south-africa", "elewenjewe", "casita-robada", "totit")
            .forEach { put(it, "scopa") }
        // Rummy: contract, progressive and special-meld rummies play plain Rummy.
        listOf(
            "contract-rummy", "kalooki", "continental-rummy", "three-thirteen", "five-star-rummy",
            "michigan-rummy", "machiavelli-rummy", "seven-bridge", "hoola-korean", "khanhoo",
            "zetema", "tong-its", "marriage-nepali", "pife-cacheta", "kowah"
        ).forEach { put(it, "classic-rummy-500") }
        // Trick-Taking: games whose defining rule (marriages, personal trumps, avoidance, drawing) is not built yet.
        listOf(
            "marjapussi", "tysiac-1000", "tysiacha-lviv", "calypso", "cucumber-agurk", "reverse-hearts",
            "rolling-stone", "linger-longer", "mate-capellen", "polish-bezique", "rubicon-bezique",
            "booray-bourre", "california-jack", "shasta-sam", "toepen", "sheng-ji", "preferans", "ombre", "mighty"
        ).forEach { put(it, "whist") }
    }.filterKeys { !com.cardgames.core.games.GameRegistry.has(it) }

    fun forPreset(presetId: String): RulesFidelityInfo =
        STAND_INS[presetId]?.let { RulesFidelityInfo(RulesFidelity.SIMPLIFIED, it) }
            ?: RulesFidelityInfo(RulesFidelity.STANDARD)

    fun isSimplified(presetId: String): Boolean = presetId in STAND_INS

    val simplifiedPresetIds: Set<String> get() = STAND_INS.keys

    /**
     * Localized one-line notice for a simplified preset, naming the game whose rules it plays, or null
     * when the preset plays its own standard rules.
     */
    fun notice(presetId: String, localeTag: String = "en", playsLikeName: (String) -> String): String? {
        val target = STAND_INS[presetId] ?: return null
        return GameplayLocalization.format("ruleAdvice", "simplifiedRulesFormat", localeTag, playsLikeName(target))
    }
}
