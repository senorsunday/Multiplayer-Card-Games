package com.cardgames.core.catalog

import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.RummyMeldingEngine
import com.cardgames.core.families.SheddingClimbingEngine
import com.cardgames.core.families.TrickTakingEngine
import com.cardgames.core.games.BuiltRules
import com.cardgames.core.games.GameText
import com.cardgames.core.games.MatchRules
import com.cardgames.core.games.withOwnRules
import com.cardgames.core.model.HouseRuleFormatter
import com.cardgames.core.model.HouseRuleSpec
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.QuickRules
import com.cardgames.core.model.Ruleset
import com.cardgames.core.model.RulesetCodec
import com.cardgames.core.model.Seat
import com.cardgames.core.model.takeWhole
import kotlin.random.Random

/**
 * Lets Players put a game of their own together from rules the catalog games already play.
 *
 * A built game is a [Ruleset] on one of four hidden Presets, the [kinds]. Its parts are that Preset's House Rules, so
 * lobbies, Seat Views, AI Players, share codes, replays and paused Matches treat it like every other game. The kinds
 * are not part of the catalog: [FamilyRegistry.allPresets] leaves them out and [FamilyRegistry.getPreset] finds them.
 */
object GameBuilder {
    private const val SECTION = "builder"
    const val MAX_NAME_LENGTH = 40

    private val modes = setOf(PlayMode.SOLO_AI, PlayMode.PASS_AND_PLAY, PlayMode.NEARBY_P2P, PlayMode.LAN_TCP_P2P, PlayMode.WEBRTC_P2P)

    /** The catalog game each part is taken from, so the builder can name it. */
    private val sources: Map<String, Map<String, String>> = mapOf(
        BuiltRules.TRICKS to mapOf(
            "drawAfterTrick" to "briscola", "passCount" to "hearts", "partnersPlay" to "whist", "trumpMode" to "whist", "mustTrumpIn" to "belote",
            "mustBeatTrick" to "tute", "mustBreakTrump" to "spades", "aceTenPointOrder" to "schnapsen", "bowersEnabled" to "euchre",
            "trickPoints" to "skat", "lastTrickBonus" to "belote", "takeFewest" to "hearts", "exactBids" to "oh-hell"
        ),
        BuiltRules.MATCHING to mapOf(
            "wildRank" to "crazy-eights", "drawTwoRank" to "ocho-loco", "drawThreeRank" to "macau-polish", "skipRank" to "mau-mau", "turnRank" to "switch-last-card",
            "againRank" to "agonia-greek", "coverRank" to "sto-odyn-bridge", "marketRank" to "west-african-shapes", "swapRank" to "color-shift", "rotateRank" to "color-shift",
            "stackDrawPenalties" to "switch-last-card", "drawUntilPlayable" to "crazy-eights", "severalAtOnce" to "macau-polish", "lastCardCall" to "switch-last-card",
            "plainFinish" to "kenyan-kadi", "goingOut" to "mau-mau"
        ),
        BuiltRules.CLIMBING to mapOf(
            "twosHigh" to "president", "jokersStandIn" to "daifugo-tycoon", "suitsBreakTies" to "big-two", "shortestRun" to "tien-len", "pairRuns" to "dou-dizhu",
            "fullHouses" to "big-two", "fourBombs" to "dou-dizhu", "revolutionEnabled" to "daifugo-tycoon", "eightStopsTrick" to "daifugo-tycoon",
            "matchRankSkipsNext" to "scum-warlords", "passIsFinal" to "tien-len", "mustBeatIfAble" to "zheng-shangyou", "lowCardOpens" to "big-two", "climbScore" to "president"
        ),
        BuiltRules.RUMMY to mapOf(
            "wildRank" to "indian-rummy", "closeLimit" to "gin-rummy", "takeDiscards" to "gin-rummy", "layOffCards" to "gin-rummy", "closeBonus" to "gin-rummy",
            "undercut" to "gin-rummy", "rummyScore" to "chinchon"
        )
    )

    /** The kinds of game that can be built, each with the parts it is built from as its House Rules. */
    val kinds: List<PresetMetadata> by lazy {
        listOf(
            kind(BuiltRules.TRICKS, TrickTakingEngine.FAMILY_ID, "Custom Trick Game", "Play a card each; the best card takes the trick.", 2, 6, setOf(4, 3, 2),
                QuickRules("Score the most points from tricks, or the fewest if you choose so.", "Everybody plays one card and the best one takes the trick.", "Set by the rules you pick.")),
            kind(BuiltRules.MATCHING, SheddingClimbingEngine.FAMILY_ID, "Custom Matching Game", "Match the top card by suit or rank and get rid of your cards.", 2, 8, setOf(4, 3, 2),
                QuickRules("Be the first to get rid of your cards.", "Play a card that matches the top card's suit or rank, or draw.", "Set by the rules you pick.")),
            kind(BuiltRules.CLIMBING, SheddingClimbingEngine.FAMILY_ID, "Custom Climbing Game", "Beat the last play with a higher one, or pass.", 2, 8, setOf(4, 5, 3),
                QuickRules("Be the first to get rid of your cards.", "Beat the last play with a higher one of the same shape, or pass.", "Set by the rules you pick.")),
            kind(BuiltRules.RUMMY, RummyMeldingEngine.FAMILY_ID, "Custom Rummy", "Draw, throw a card and collect sets and runs.", 2, 6, setOf(3, 2, 4),
                QuickRules("Collect your hand into sets and runs before the others.", "Draw a card, then throw one or close.", "Set by the rules you pick."))
        )
    }

    private fun kind(id: String, familyId: String, name: String, summary: String, least: Int, most: Int, seats: Set<Int>, rules: QuickRules) = PresetMetadata(
        id = id, familyId = familyId, displayName = name, summary = summary, minPlayers = least, maxPlayers = most, recommendedPlayers = seats,
        playTempo = PlayTempo.TURN_BASED, supportedPlayModes = modes,
        defaultRuleset = Ruleset("preset-$id", familyId, id, name, DeckSystemIds.FRENCH_52),
        tags = mapOf(CatalogFacets.FAMILY to setOf(familyId), CatalogFacets.TEMPO to setOf("Turn-Based")),
        quickRules = rules, houseRuleSpecs = emptyList()
    ).withOwnRules()

    fun isBuilt(presetId: String): Boolean = presetId in BuiltRules.specs
    fun kind(presetId: String): PresetMetadata? = if (isBuilt(presetId)) kinds.first { it.id == presetId } else null

    /** The catalog game that plays the part [key] of [presetId]; null for plain settings such as the deck. */
    fun sourceOf(presetId: String, key: String): String? = sources[presetId]?.get(key)

    /** Parts shown together in the builder; [id] names the text of the heading. */
    class PartGroup(val id: String, val parts: List<HouseRuleSpec>)

    private val headings = listOf(
        "groupCards" to setOf(BuiltRules.DECK, BuiltRules.HAND, "drawAfterTrick", "passCount", "partnersPlay"),
        "groupTrumps" to setOf("trumpMode", "mustTrumpIn", "mustBreakTrump", "bowersEnabled"),
        "groupPowers" to BuiltRules.powerKeys.toSet(),
        "groupCombinations" to setOf("jokersStandIn", "suitsBreakTies", "shortestRun", "pairRuns", "fullHouses", "fourBombs", "meldKinds", "shortestMeld"),
        "groupScoring" to setOf("trickPoints", "lastTrickBonus", "takeFewest", "exactBids", "goingOut", "climbScore", "closeBonus", "undercut", "rummyScore", "matchTarget"),
        "groupMatch" to setOf(MatchRules.DEAL_LIMIT, MatchRules.GOLDEN_DEAL, MatchRules.MERCY)
    )

    /** The parts of [kind] in the order the builder shows them: the cards first, how the Match ends last. */
    fun groups(kind: PresetMetadata): List<PartGroup> {
        val byHeading = kind.houseRuleSpecs.groupBy { p -> headings.firstOrNull { p.key in it.second }?.first ?: "groupPlay" }
        return listOf("groupCards", "groupTrumps", "groupPowers", "groupCombinations", "groupPlay", "groupScoring", "groupMatch")
            .mapNotNull { id -> byHeading[id]?.let { PartGroup(id, it) } }
    }

    /** A new game of [kind] called [name], with the parts in [rules]. */
    fun create(kind: PresetMetadata, id: String, name: String, rules: Map<String, String> = emptyMap()): Ruleset =
        clean(kind.defaultRuleset.copy(id = id, displayName = name, houseRules = kind.defaultRuleset.houseRules + rules))!!

    /** [name] as a built game may be called, or null when nothing readable is left. */
    fun cleanName(name: String): String? = name.filter { !it.isISOControl() }.trim().takeWhole(MAX_NAME_LENGTH).trim().ifEmpty { null }

    /**
     * [ruleset] reduced to what the builder can make, for games that arrive as share codes: unknown parts are dropped
     * and values no part offers go back to the default. Null when it isn't a built game.
     */
    fun clean(ruleset: Ruleset): Ruleset? {
        val kind = kind(ruleset.presetId) ?: return null
        return Ruleset(
            id = ruleset.id, familyId = kind.familyId, presetId = kind.id,
            displayName = cleanName(ruleset.displayName) ?: kind.displayName,
            deckSystemId = kind.defaultRuleset.deckSystemId, matchMode = ruleset.matchMode, ruleLockEnabled = ruleset.ruleLockEnabled, turnTimer = ruleset.turnTimer,
            houseRules = kind.houseRuleSpecs.associate { p -> p.key to (ruleset.houseRules[p.key]?.takeIf { it in p.allowedValues } ?: p.defaultValue) }
        )
    }

    /** Two ranks' powers that cannot be told apart at the table, or null when the parts fit together. */
    fun clash(ruleset: Ruleset): Pair<HouseRuleSpec, HouseRuleSpec>? {
        if (ruleset.presetId != BuiltRules.MATCHING) return null
        val used = kind(ruleset.presetId)!!.houseRuleSpecs.filter { it.key in BuiltRules.powerKeys && ruleset.intRule(it.key, 0) > 0 }
        for ((i, a) in used.withIndex()) for (b in used.drop(i + 1)) {
            if (ruleset.intRule(a.key, 0) != ruleset.intRule(b.key, 0)) continue
            // A wild card may also do something to the next Player, but one that needs covering names no suit.
            if (a.key != "wildRank" || b.key == "coverRank") return a to b
        }
        return null
    }

    /** What a table of [preset] is called: a built game goes by the name its maker gave it. */
    fun gameName(preset: PresetMetadata, ruleset: Ruleset, localeTag: String = "en"): String = gameName(preset.id, ruleset.displayName, preset.displayName, localeTag)
    fun gameName(presetId: String, rulesetName: String, fallback: String = presetId, localeTag: String = "en"): String =
        (if (isBuilt(presetId)) cleanName(rulesetName) else null) ?: CatalogLocalizationRegistry.resolvePreset(presetId, localeTag)?.displayName ?: fallback

    /** The name a built game was given, read from the [rulesetCode] it was saved with; null for catalog games. */
    fun savedName(presetId: String, rulesetCode: String): String? =
        if (!isBuilt(presetId)) null else runCatching { RulesetCodec.fromShareCode(rulesetCode) }.getOrNull()?.let { cleanName(it.displayName) }

    /** What came of adding a shared game. */
    sealed class Import {
        class Game(val ruleset: Ruleset) : Import()
        /** The code is for a game of the catalog, whose rules are changed in its lobby. */
        data object CatalogGame : Import()
        data object Unreadable : Import()
    }

    /** Reads the share code of a built game somebody sent; the copy is called [id] here, so it never replaces another game. */
    fun import(code: String, id: String): Import {
        val sent = runCatching { RulesetCodec.fromShareCode(code.trim()) }.getOrNull() ?: return Import.Unreadable
        return clean(sent.copy(id = id))?.let { Import.Game(it) } ?: Import.CatalogGame
    }

    fun text(key: String, localeTag: String = "en", vararg args: Any?): String =
        if (args.isEmpty()) GameplayLocalization.text(SECTION, key, localeTag) else GameplayLocalization.format(SECTION, key, localeTag, *args)

    /** Catalog-style text of a kind of game. */
    internal fun localized(presetId: String, localeTag: String): LocalizedPresetText? {
        val kind = kind(presetId) ?: return null
        fun of(key: String, english: String) = GameplayLocalization.text(SECTION, "$presetId.$key", localeTag, english)
        return LocalizedPresetText(
            displayName = of("name", kind.displayName), summary = of("summary", kind.summary), objective = of("objective", kind.quickRules.objective),
            turnFlow = of("turn", kind.quickRules.turnFlow), scoringSummary = GameplayLocalization.text(SECTION, "scoring", localeTag, kind.quickRules.scoringSummary),
            history = "", funFact = ""
        )
    }

    private val rankKeys = BuiltRules.powerKeys.toSet()
    private val offAtZero = rankKeys + setOf("passCount", "lastTrickBonus", "shortestRun", "closeBonus", "undercut")
    private val optionLabels: Map<String, String> = mapOf(
        "dealtCards/0" to "All", "trumpMode/CHOSEN" to "Chosen By A Player",
        "trickPoints/TRICKS" to "Every Trick", "trickPoints/CARDS" to "Card Points", "trickPoints/HEARTS" to "Hearts And The Queen",
        "goingOut/WINNER" to "Winner Takes The Points", "goingOut/OWN" to "Everybody Keeps Their Own", "goingOut/WIN" to "One Point Per Win",
        "rummyScore/WINNER" to "Winner Takes The Points", "rummyScore/OWN" to "Everybody Keeps Their Own", "rummyScore/WIN" to "One Point Per Win",
        "climbScore/PLACES" to "Every Place", "climbScore/WIN" to "One Point Per Win", "climbScore/LEFT" to "Cards Left Count Against You",
        "meldKinds/BOTH" to "Sets And Runs", "meldKinds/SETS" to "Only Sets", "meldKinds/RUNS" to "Only Runs"
    )

    /** English names of the builder's options, which the House Rule bundles translate by their text. */
    val optionTexts: Set<String> get() = optionLabels.values.toSet()

    /** The label of a builder option that isn't a plain number or an On/Off, translated by [translate]. */
    internal fun optionLabel(key: String, value: String, localeTag: String, translate: (String) -> String): String? = when {
        key == BuiltRules.DECK -> GameplayLocalization.deckSwapLabel(value, localeTag, value)
        value == "0" && key in offAtZero -> GameplayLocalization.ui("timerOff", localeTag)
        key in rankKeys -> value.toIntOrNull()?.let { GameText.rankLabel(it) }
        else -> optionLabels["$key/$value"]?.let(translate)
    }

    /** The parts of [ruleset] in its Players' words: each one's name, its setting and what it means. */
    class PartText(val key: String, val title: String, val value: String, val description: String, val changed: Boolean)
    fun describe(ruleset: Ruleset, localeTag: String = "en"): List<PartText> = kind(ruleset.presetId)?.houseRuleSpecs.orEmpty().map { p ->
        val value = ruleset.houseRules[p.key]?.takeIf { it in p.allowedValues } ?: p.defaultValue
        PartText(p.key, HouseRuleFormatter.formatRuleTitle(p, localeTag), HouseRuleFormatter.formatOptionLabel(p, value, localeTag), HouseRuleFormatter.formatRuleDescription(p, localeTag), value != p.defaultValue)
    }.filter { it.changed || it.key !in setOf(MatchRules.DEAL_LIMIT, MatchRules.GOLDEN_DEAL, MatchRules.MERCY) }
}

/**
 * Plays a built game with nothing but AI Players, to show its maker that the parts work together. The work comes in
 * small [step]s, so a screen can stay responsive on one thread.
 */
class BuiltGameCheck(private val ruleset: Ruleset, private val seatCount: Int, val deals: Int = 12, private val seed: Long = 20_261_225L) {
    /** What went wrong. */
    enum class Problem {
        /** The table can't be dealt or an AI Player had no move. */
        BROKEN,
        /** A Deal went on and on. */
        ENDLESS,
        /** Most Deals ended without anybody scoring. */
        POINTLESS
    }

    private val kind = requireNotNull(GameBuilder.kind(ruleset.presetId)) { "Not a built game" }
    private var table: TableMatchController? = null
    private var movesThisDeal = 0
    private var scoreless = 0

    var dealsDone = 0
        private set
    var moves = 0
        private set
    var problem: Problem? = null
        private set
    val finished: Boolean get() = problem != null || dealsDone >= deals
    val movesPerDeal: Int get() = if (dealsDone == 0) 0 else moves / dealsDone

    /** Makes up to [count] moves; false once the check has [finished]. */
    fun step(count: Int = 20): Boolean {
        try {
            repeat(count) { if (!finished) move() }
        } catch (e: Exception) {
            problem = Problem.BROKEN
        }
        return !finished
    }

    private fun move() {
        val t = table ?: seat().also { table = it; movesThisDeal = 0 }
        if (!t.isDealComplete()) {
            if (!t.stepAiTurnIfNeeded()) { problem = Problem.BROKEN; return }
            moves++
            if (++movesThisDeal > MOST_MOVES) problem = Problem.ENDLESS
            return
        }
        val view = t.snapshot()
        if (view.lastDealSummary?.rows.orEmpty().map { it.dealDelta }.distinct().size < 2) scoreless++
        dealsDone++
        movesThisDeal = 0
        // The second Deal of a Match may start from what the first one left behind.
        if (dealsDone % 3 == 0 || view.matchWinnerHeadline != null) table = null else t.triggerAction(0, "NEXT_DEAL")
        if (dealsDone >= deals && scoreless * 2 > deals) problem = Problem.POINTLESS
    }

    private fun seat() = TableMatchController(
        matchId = "builder-check", preset = kind, ruleset = ruleset, playMode = PlayMode.SOLO_AI,
        seats = (0 until seatCount).map { Seat(it, "check-$it", "Player ${it + 1}", isAi = true) },
        rng = Random(seed + dealsDone), autoStartFirstDeal = true, explicitInitialSeed = seed + dealsDone
    )

    private companion object { const val MOST_MOVES = 3000 }
}
