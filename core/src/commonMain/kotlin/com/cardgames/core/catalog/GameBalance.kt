package com.cardgames.core.catalog

import com.cardgames.core.deck.Card
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.engine.TableEngine
import com.cardgames.core.engine.TableEngineRouting
import com.cardgames.core.engine.TrucoTableSubEngine
import com.cardgames.core.families.BluffingSocialEngine
import com.cardgames.core.families.CompendiumEngine
import com.cardgames.core.families.FishingEngine
import com.cardgames.core.families.LayoutAddingEngine
import com.cardgames.core.families.MemoryGridEngine
import com.cardgames.core.families.PokerVyingEngine
import com.cardgames.core.families.RealTimeReflexEngine
import com.cardgames.core.families.RummyMeldingEngine
import com.cardgames.core.families.SheddingClimbingEngine
import com.cardgames.core.families.TrickTakingEngine
import com.cardgames.core.games.MatchRules
import com.cardgames.core.model.AdventurousHouseRules
import com.cardgames.core.model.HouseRuleFormatter
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.Ruleset

/**
 * The four things that decide who wins a game, each rated 0–10 on a game's Balance chart.
 *
 * - [LUCK]: how much the shuffle, draws and flips decide the result.
 * - [STRATEGY]: how much planning, card memory and good decisions decide it.
 * - [SPEED]: how much quick reactions decide it (real-time play or a short turn timer).
 * - [BLUFFING]: how much reading, fooling and pressuring other players decides it.
 */
enum class BalanceAxis(val key: String) {
    LUCK("luck"),
    STRATEGY("strategy"),
    SPEED("speed"),
    BLUFFING("bluffing");

    fun label(localeTag: String = "en"): String = GameplayLocalization.balance("axis_$key", localeTag)

    fun explanation(localeTag: String = "en"): String = GameplayLocalization.balance("axisHint_$key", localeTag)

    /** Catalog facet holding each game's standard-rules rating on this axis ("0".."10"), for Browse's range filters. */
    val facet: String get() = "balance.$key"

    companion object {
        fun fromKey(key: String): BalanceAxis? = entries.firstOrNull { it.key == key }

        /** Every axis's facet and value for [preset]; kept out of search text by the catalog index. */
        fun facetsFor(preset: PresetMetadata): Map<String, Set<String>> {
            val profile = GameBalanceCatalog.baseProfile(preset)
            return entries.associate { it.facet to setOf(profile[it].toString()) }
        }
    }
}

/** A game's 0–10 rating on each [BalanceAxis]. */
data class BalanceProfile(
    val luck: Int,
    val strategy: Int,
    val speed: Int,
    val bluffing: Int
) {
    operator fun get(axis: BalanceAxis): Int = when (axis) {
        BalanceAxis.LUCK -> luck
        BalanceAxis.STRATEGY -> strategy
        BalanceAxis.SPEED -> speed
        BalanceAxis.BLUFFING -> bluffing
    }

    operator fun plus(delta: BalanceDelta): BalanceProfile = BalanceProfile(
        luck = luck + delta.luck,
        strategy = strategy + delta.strategy,
        speed = speed + delta.speed,
        bluffing = bluffing + delta.bluffing
    )

    fun clamped(): BalanceProfile = BalanceProfile(
        luck.coerceIn(MIN, MAX), strategy.coerceIn(MIN, MAX), speed.coerceIn(MIN, MAX), bluffing.coerceIn(MIN, MAX)
    )

    /** Screen-reader sentence such as "Luck 6 of 10, Strategy 7 of 10, Speed 0 of 10, Bluffing 9 of 10". */
    fun describe(localeTag: String = "en"): String = BalanceAxis.entries.joinToString(
        GameplayLocalization.balance("listSeparator", localeTag)
    ) { axis -> GameplayLocalization.balance("axisValueFormat", localeTag, axis.label(localeTag), this[axis], MAX) }

    companion object {
        const val MIN = 0
        const val MAX = 10
    }
}

/** How much one house rule or table setting moves each axis. */
data class BalanceDelta(
    val luck: Int = 0,
    val strategy: Int = 0,
    val speed: Int = 0,
    val bluffing: Int = 0
) {
    operator fun get(axis: BalanceAxis): Int = when (axis) {
        BalanceAxis.LUCK -> luck
        BalanceAxis.STRATEGY -> strategy
        BalanceAxis.SPEED -> speed
        BalanceAxis.BLUFFING -> bluffing
    }

    operator fun plus(o: BalanceDelta) = BalanceDelta(luck + o.luck, strategy + o.strategy, speed + o.speed, bluffing + o.bluffing)
    operator fun minus(o: BalanceDelta) = BalanceDelta(luck - o.luck, strategy - o.strategy, speed - o.speed, bluffing - o.bluffing)
    val isZero: Boolean get() = luck == 0 && strategy == 0 && speed == 0 && bluffing == 0

    /** "Luck −2, Strategy +2" in the active language, listing only the axes that move. */
    fun describe(localeTag: String = "en"): String = BalanceAxis.entries.filter { this[it] != 0 }.joinToString(
        GameplayLocalization.balance("listSeparator", localeTag)
    ) { axis ->
        val v = this[axis]
        val signed = if (v > 0) "+$v" else "−${-v}"
        GameplayLocalization.balance("axisDeltaFormat", localeTag, axis.label(localeTag), GameplayLocalization.bidiIsolateLtr(signed, localeTag))
    }
}

/** One active house rule or table setting that moved the chart away from the game's standard rules. */
data class BalanceChange(
    val id: String,
    val label: String,
    val delta: BalanceDelta
)

/** A game's standard Balance and the Balance under the table's current rules. */
data class AdjustedBalance(
    val base: BalanceProfile,
    val adjusted: BalanceProfile,
    val changes: List<BalanceChange>
) {
    val isAdjusted: Boolean get() = adjusted != base

    /** Full screen-reader description of the chart, including what changed it. */
    fun describe(localeTag: String = "en"): String {
        val head = GameplayLocalization.balance("chartDescriptionFormat", localeTag, adjusted.describe(localeTag))
        if (!isAdjusted) return head
        return head + " " + GameplayLocalization.balance("standardRulesFormat", localeTag, base.describe(localeTag))
    }
}

/**
 * Standard Balance ratings for every Preset: a per-family baseline nudged by the game's difficulty,
 * with hand-set ratings for games that differ clearly from their family (War, Blackjack, Bridge, ...).
 */
object GameBalanceCatalog {

    private val familyBaseline: Map<String, BalanceProfile> = mapOf(
        TrickTakingEngine.FAMILY_ID to BalanceProfile(4, 6, 0, 1),
        PokerVyingEngine.FAMILY_ID to BalanceProfile(6, 6, 0, 8),
        SheddingClimbingEngine.FAMILY_ID to BalanceProfile(6, 4, 0, 0),
        RummyMeldingEngine.FAMILY_ID to BalanceProfile(5, 6, 0, 0),
        FishingEngine.FAMILY_ID to BalanceProfile(5, 5, 0, 0),
        RealTimeReflexEngine.FAMILY_ID to BalanceProfile(4, 2, 9, 0),
        BluffingSocialEngine.FAMILY_ID to BalanceProfile(3, 4, 0, 8),
        MemoryGridEngine.FAMILY_ID to BalanceProfile(5, 5, 0, 0),
        LayoutAddingEngine.FAMILY_ID to BalanceProfile(5, 5, 0, 0),
        CompendiumEngine.FAMILY_ID to BalanceProfile(4, 7, 0, 1)
    )

    /** Games whose balance is clearly unlike the rest of their family. Luck, Strategy, Speed, Bluffing. */
    private val curated: Map<String, BalanceProfile> = mapOf(
        // Trick-taking
        "contract-bridge" to BalanceProfile(2, 9, 0, 1),
        "skat" to BalanceProfile(3, 8, 0, 1),
        "schafkopf" to BalanceProfile(3, 8, 0, 1),
        "doppelkopf" to BalanceProfile(3, 8, 0, 1),
        "sheng-ji" to BalanceProfile(3, 8, 0, 1),
        "preferans" to BalanceProfile(3, 8, 0, 1),
        "french-tarot" to BalanceProfile(3, 8, 0, 1),
        "spades" to BalanceProfile(4, 7, 0, 1),
        "hearts" to BalanceProfile(4, 6, 0, 0),
        "euchre" to BalanceProfile(5, 6, 0, 1),
        "oh-hell" to BalanceProfile(4, 7, 0, 1),
        "whist" to BalanceProfile(4, 6, 0, 0),
        "briscola" to BalanceProfile(5, 5, 0, 2),
        "knockout-whist" to BalanceProfile(6, 4, 0, 0),
        "toepen" to BalanceProfile(5, 4, 0, 6),
        "booray-bourre" to BalanceProfile(5, 5, 0, 4),
        // Poker & vying
        "texas-holdem" to BalanceProfile(6, 7, 0, 9),
        "omaha" to BalanceProfile(6, 7, 0, 8),
        "chinese-poker" to BalanceProfile(5, 7, 0, 2),
        "blackjack" to BalanceProfile(7, 4, 0, 0),
        "baccarat-punto-banco" to BalanceProfile(10, 0, 0, 0),
        "andar-bahar" to BalanceProfile(10, 0, 0, 0),
        "red-dog-acey-deucey" to BalanceProfile(8, 2, 0, 1),
        "in-between-yablon" to BalanceProfile(8, 2, 0, 1),
        "oicho-kabu" to BalanceProfile(8, 2, 0, 1),
        "ochko-twenty-one" to BalanceProfile(7, 3, 0, 1),
        "teen-patti" to BalanceProfile(7, 4, 0, 8),
        "three-card-brag" to BalanceProfile(7, 4, 0, 8),
        "seka-three-card" to BalanceProfile(7, 4, 0, 8),
        "guts-poker" to BalanceProfile(7, 3, 0, 8),
        "truco" to BalanceProfile(5, 6, 0, 9),
        "le-truc" to BalanceProfile(5, 6, 0, 9),
        "mus" to BalanceProfile(4, 6, 0, 9),
        "follow-the-queen" to BalanceProfile(8, 4, 0, 6),
        "baseball-poker" to BalanceProfile(8, 4, 0, 6),
        "island-stud" to BalanceProfile(7, 3, 0, 4),
        "schwimmen-blitz" to BalanceProfile(6, 4, 0, 3),
        // Shedding & climbing
        "big-two" to BalanceProfile(4, 7, 0, 1),
        "pusoy-dos" to BalanceProfile(4, 7, 0, 1),
        "capsa-banting" to BalanceProfile(4, 7, 0, 1),
        "tien-len" to BalanceProfile(4, 7, 0, 1),
        "dou-dizhu" to BalanceProfile(4, 7, 0, 1),
        "guan-dan" to BalanceProfile(3, 8, 0, 1),
        "durak" to BalanceProfile(4, 6, 0, 1),
        "perevodnoy-durak-kyiv" to BalanceProfile(4, 6, 0, 1),
        "president" to BalanceProfile(6, 4, 0, 0),
        "scum-warlords" to BalanceProfile(6, 4, 0, 0),
        "crazy-eights" to BalanceProfile(6, 3, 0, 0),
        "mao" to BalanceProfile(4, 4, 0, 4),
        "yaniv" to BalanceProfile(5, 5, 0, 2),
        "go-boom" to BalanceProfile(7, 2, 0, 0),
        // Fishing & capturing
        "casino" to BalanceProfile(3, 7, 0, 0),
        "cassino-build" to BalanceProfile(3, 7, 0, 0),
        "royal-casino" to BalanceProfile(3, 7, 0, 0),
        "scopone" to BalanceProfile(3, 7, 0, 1),
        "pisti" to BalanceProfile(6, 4, 0, 0),
        "hanafuda-koi-koi" to BalanceProfile(5, 5, 0, 3),
        "go-stop-hwatu" to BalanceProfile(5, 5, 0, 3),
        // Real-time & reflex
        "war-battle" to BalanceProfile(10, 0, 0, 0),
        "beggar-my-neighbor" to BalanceProfile(10, 0, 0, 0),
        "pianytsia-ukrainian" to BalanceProfile(10, 0, 0, 0),
        "rang-milanti" to BalanceProfile(7, 1, 6, 0),
        "money-floos" to BalanceProfile(6, 1, 7, 0),
        "egyptian-ratscrew" to BalanceProfile(4, 2, 9, 0),
        "nertz" to BalanceProfile(3, 5, 9, 0),
        "racing-demon" to BalanceProfile(3, 5, 9, 0),
        "lightning-deck-race" to BalanceProfile(3, 5, 9, 0),
        "speed" to BalanceProfile(3, 4, 10, 0),
        "california-speed" to BalanceProfile(3, 3, 10, 0),
        "spit" to BalanceProfile(3, 4, 10, 0),
        "snap" to BalanceProfile(4, 1, 10, 0),
        "slapjack" to BalanceProfile(4, 1, 10, 0),
        "spoons" to BalanceProfile(4, 2, 8, 1),
        "commodity-pit" to BalanceProfile(3, 3, 8, 2),
        "four-of-a-kind-dash" to BalanceProfile(4, 3, 8, 1),
        "pig-race" to BalanceProfile(5, 2, 8, 0),
        "spy-swap-quartets" to BalanceProfile(3, 4, 7, 1),
        // Bluffing, deduction & social
        "cheat" to BalanceProfile(3, 4, 0, 9),
        "liars-deck" to BalanceProfile(3, 4, 0, 9),
        "verish-ne-verish" to BalanceProfile(3, 4, 0, 9),
        "mentiroso" to BalanceProfile(3, 4, 0, 9),
        "liars-poker-escalation" to BalanceProfile(4, 4, 0, 9),
        "court-intrigue" to BalanceProfile(3, 5, 0, 9),
        "royal-courier" to BalanceProfile(4, 5, 0, 6),
        "kemps" to BalanceProfile(3, 4, 0, 8),
        "old-maid-babanuki" to BalanceProfile(8, 1, 0, 3),
        "csapd-le-csacsi" to BalanceProfile(7, 2, 0, 3),
        "bhabhi-thulla" to BalanceProfile(5, 5, 0, 1),
        "go-fish" to BalanceProfile(5, 4, 0, 2),
        "quartets" to BalanceProfile(4, 5, 0, 2),
        "authors-literature" to BalanceProfile(4, 6, 0, 2),
        "pattern-prophet" to BalanceProfile(2, 8, 0, 2),
        "gops-goofspiel" to BalanceProfile(2, 7, 0, 4),
        "haggle-sackson" to BalanceProfile(2, 6, 0, 6),
        "aluette-signals" to BalanceProfile(3, 6, 0, 7),
        // Memory & exchange
        "concentration-pairs" to BalanceProfile(2, 7, 0, 0),
        "screw-your-neighbor" to BalanceProfile(8, 2, 0, 3),
        "cuckoo" to BalanceProfile(8, 2, 0, 2),
        "thirty-one" to BalanceProfile(6, 4, 0, 1),
        "knock-thirty-one" to BalanceProfile(6, 4, 0, 2),
        "whisky-poker" to BalanceProfile(6, 4, 0, 2),
        // Layout & adding
        "cribbage" to BalanceProfile(5, 6, 0, 0),
        "cribbage-three-hand" to BalanceProfile(5, 6, 0, 0),
        "russian-bank-crapette" to BalanceProfile(3, 7, 0, 0),
        "spite-and-malice" to BalanceProfile(5, 6, 0, 0),
        "snip-snap-snorem" to BalanceProfile(7, 2, 0, 0),
        "ninety-nine" to BalanceProfile(5, 4, 0, 1),
        // Compendium, memory, layout, social and reflex games unlike the rest of their family
        "poker-squares" to BalanceProfile(4, 7, 0, 0),
        "cribbage-squares" to BalanceProfile(4, 7, 0, 0),
        "commerce" to BalanceProfile(6, 5, 0, 1),
        "my-ship-sails" to BalanceProfile(8, 2, 0, 0),
        "stop-the-bus" to BalanceProfile(6, 5, 0, 2),
        "yellow-dwarf" to BalanceProfile(7, 4, 0, 0),
        "poch" to BalanceProfile(6, 4, 0, 5),
        "noddy" to BalanceProfile(7, 4, 0, 0),
        "raja-mantri" to BalanceProfile(6, 2, 0, 8),
        "irish-snap" to BalanceProfile(3, 1, 9, 0),
        "kitti" to BalanceProfile(7, 5, 0, 0)
    )

    /** Whether [presetId] has a hand-set rating rather than the family baseline. */
    fun isCurated(presetId: String): Boolean = presetId in curated

    /** The Balance of [preset] under its standard rules. */
    fun baseProfile(preset: PresetMetadata): BalanceProfile {
        curated[preset.id]?.let { return it }
        val family = familyBaseline[preset.familyId] ?: BalanceProfile(5, 5, 0, 0)
        val tempoSpeed = when (preset.playTempo) {
            PlayTempo.REAL_TIME_REFLEX -> maxOf(family.speed, 8)
            PlayTempo.SIMULTANEOUS -> maxOf(family.speed, 3)
            PlayTempo.TURN_BASED -> family.speed
        }
        val difficulty = when (preset.difficultyLevel) {
            DifficultyLevel.EASY -> BalanceDelta(luck = 1, strategy = -1)
            DifficultyLevel.MEDIUM -> BalanceDelta()
            DifficultyLevel.HARD -> BalanceDelta(luck = -1, strategy = 1)
            DifficultyLevel.EXPERT -> BalanceDelta(luck = -1, strategy = 2)
        }
        return (family.copy(speed = tempoSpeed) + difficulty).clamped()
    }
}

/** How much the Open Hands house rule changes a game. */
enum class OpenHandsImpact(val key: String, val delta: (BalanceProfile) -> BalanceDelta) {
    MINOR("minor", { BalanceDelta(luck = -1, strategy = 1, bluffing = -it.bluffing) }),
    MAJOR("major", { BalanceDelta(luck = -2, strategy = 2, bluffing = -it.bluffing) }),
    BREAKS("breaks", { BalanceDelta(luck = -3, strategy = -2, bluffing = -it.bluffing) });

    fun description(localeTag: String = "en"): String = GameplayLocalization.balance("openHandsSubtitle_$key", localeTag)
}

/**
 * The house rules this feature adds to tilt a game toward or away from luck. Both work in any family
 * where every player holds a private hand of standard cards.
 */
object BalanceHouseRules {
    /** Everyone plays with their hand face up: no hidden cards, so skill decides more and bluffing ends. */
    const val OPEN_HANDS = "openHands"

    /** Redeal (automatically, before anyone plays) when any hand has no Ace, picture card or Joker. */
    const val WEAK_HAND_REDEAL = "weakHandRedeal"

    /** Turn Timer choices offered in the lobby, in seconds (0 = off). */
    val TURN_TIMER_CHOICES: List<Int> = listOf(0, 10, 15, 30, 60)

    private val privateHandFamilies = setOf(
        TrickTakingEngine.FAMILY_ID,
        SheddingClimbingEngine.FAMILY_ID,
        RummyMeldingEngine.FAMILY_ID,
        FishingEngine.FAMILY_ID,
        LayoutAddingEngine.FAMILY_ID,
        CompendiumEngine.FAMILY_ID
    )

    /**
     * Decks where "Ace or picture card" has a clear meaning, with the lowest picture-card rank in each
     * (Aces are rank 14 in French-style packs and rank 1 in Latin packs; Jokers rank above the Ace).
     * Packs made mostly of high cards (24-card, Pinochle) and decks without Aces (Hanafuda, the
     * 108-card action deck, ...) are left out.
     */
    private val pictureRankByDeck: Map<String, Int> = mapOf(
        DeckSystemIds.FRENCH_52 to 11,
        DeckSystemIds.FRENCH_54_JOKERS to 11,
        DeckSystemIds.STRIPPED_32 to 11,
        DeckSystemIds.STRIPPED_36 to 11,
        DeckSystemIds.SWISS_36 to 11,
        DeckSystemIds.FIVE_SUIT_65 to 11,
        DeckSystemIds.LATIN_40 to 8,
        DeckSystemIds.LATIN_48 to 10
    )
    private val latinDecks = setOf(DeckSystemIds.LATIN_40, DeckSystemIds.LATIN_48)

    /**
     * Open Hands is offered in every game with a hand to show, as a teaching aid; [openHandsImpact] says
     * how far it changes each game, and the lobby describes it accordingly.
     */
    fun supportsOpenHands(preset: PresetMetadata): Boolean {
        val engine = TableEngineRouting.engineFor(preset)
        if (engine in NO_HAND_ENGINES || preset.id in NO_HAND_PRESETS) return false
        // In plain Golf nobody knows their own face-down cards and flipped ones are already public,
        // so there is nothing to open. Cambio-style peeks are private, so those can be shown.
        if (engine == TableEngine.GOLF) return preset.id in MemoryGridEngine.PRIVATE_PEEK_PRESET_IDS
        return true
    }

    /** War and Egyptian Ratscrew play from face-down stacks with no hand to show. */
    private val NO_HAND_ENGINES = setOf(TableEngine.WAR, TableEngine.RATSCREW)

    /**
     * Games with their own rules and nothing private to show: face-down stacks, shared deals the
     * Players only bet on, and grids whose hidden cards nobody has seen.
     */
    private val NO_HAND_PRESETS = setOf(
        "war-battle", "beggar-my-neighbor", "rang-milanti", "money-floos", "pianytsia-ukrainian", "clockwork-race",
        "baccarat-punto-banco", "red-dog-acey-deucey", "in-between-yablon", "andar-bahar",
        "golf-grid", "six-card-golf", "nine-card-golf", "concentration-pairs", "trash-garbage"
    )

    /**
     * How much showing every hand changes [preset], which sets its lobby description and chart effect:
     * - [OpenHandsImpact.BREAKS]: hidden cards are the game (Poker, Cheat, Go Fish, memory grids,
     *   Blackjack's hole card, single-card Cuckoo), so it only works as a way to teach.
     * - [OpenHandsImpact.MINOR]: hands barely matter to the result (Speed's race, 99's running total).
     * - [OpenHandsImpact.MAJOR]: everything else, where it removes guessing and card counting.
     */
    fun openHandsImpact(preset: PresetMetadata): OpenHandsImpact {
        val engine = TableEngineRouting.engineFor(preset)
        return when {
            engine in BREAKS_ENGINES || engine == TableEngine.GAME && preset.familyId in HIDDEN_CARD_FAMILIES ||
                GameBalanceCatalog.baseProfile(preset).bluffing >= 5 -> OpenHandsImpact.BREAKS
            engine in MINOR_ENGINES || preset.playTempo != PlayTempo.TURN_BASED -> OpenHandsImpact.MINOR
            else -> OpenHandsImpact.MAJOR
        }
    }

    private val HIDDEN_CARD_FAMILIES = setOf(PokerVyingEngine.FAMILY_ID, MemoryGridEngine.FAMILY_ID)
    private val BREAKS_ENGINES = setOf(
        TableEngine.POKER, TableEngine.BLACKJACK, TableEngine.TRUCO, TableEngine.CHEAT,
        TableEngine.GO_FISH, TableEngine.GOLF, TableEngine.CUCKOO
    )
    private val MINOR_ENGINES = setOf(TableEngine.SPEED, TableEngine.NINETY_NINE)

    /**
     * The redeal needs ranked cards and hands dealt at the start of the deal (Compendium games deal only
     * once the contract is chosen, so they're left out).
     */
    fun supportsWeakHandRedeal(preset: PresetMetadata, ruleset: Ruleset = preset.defaultRuleset): Boolean =
        preset.familyId in privateHandFamilies && preset.familyId != CompendiumEngine.FAMILY_ID &&
            ruleset.deckSystemId in pictureRankByDeck

    fun supportsTurnTimer(preset: PresetMetadata): Boolean = preset.playTempo == PlayTempo.TURN_BASED

    fun openHands(preset: PresetMetadata, ruleset: Ruleset): Boolean =
        supportsOpenHands(preset) && ruleset.boolRule(OPEN_HANDS, false)

    fun weakHandRedeal(preset: PresetMetadata, ruleset: Ruleset): Boolean =
        supportsWeakHandRedeal(preset, ruleset) && ruleset.boolRule(WEAK_HAND_REDEAL, false)

    /** An Ace, picture card or Joker, judged by the card's own deck. False for decks without that idea. */
    fun isHighCard(card: Card): Boolean {
        val pictureFrom = pictureRankByDeck[card.deckSystemId] ?: return false
        return card.rank >= pictureFrom || (card.rank == 1 && card.deckSystemId in latinDecks)
    }

    /** True when the redeal rule would throw this hand back in. */
    fun isWeakHand(hand: List<Card>): Boolean = hand.isNotEmpty() && hand.none { isHighCard(it) }
}

/**
 * Works out how a table's house rules, Turn Timer and deck choices move a game's Balance away from
 * its standard rules, the same way [GameTimeEstimator] adjusts its play time.
 */
object GameBalanceEstimator {

    fun estimate(
        preset: PresetMetadata,
        ruleset: Ruleset = preset.defaultRuleset,
        localeTag: String = "en"
    ): AdjustedBalance {
        val base = GameBalanceCatalog.baseProfile(preset)
        val standard = contributions(preset, preset.defaultRuleset, base, localeTag)
        val active = contributions(preset, ruleset, base, localeTag)
        // With every hand face up there is nothing left to bluff about, whatever else the rules add,
        // so only Open Hands itself moves Bluffing (to 0) and the change list says the same.
        val openHands = BalanceHouseRules.openHands(preset, ruleset)
        val changes = (active.keys + standard.keys).mapNotNull { id ->
            val a = active[id]
            val s = standard[id]
            var delta = (a?.delta ?: BalanceDelta()) - (s?.delta ?: BalanceDelta())
            if (openHands && id != BalanceHouseRules.OPEN_HANDS) delta = delta.copy(bluffing = 0)
            if (delta.isZero) null else BalanceChange(id, (a ?: s)!!.label, delta)
        }
        var adjusted = base
        for (c in changes) adjusted += c.delta
        if (openHands) adjusted = adjusted.copy(bluffing = 0)
        return AdjustedBalance(base, adjusted.clamped(), changes)
    }

    private fun MutableMap<String, BalanceChange>.add(id: String, label: String, delta: BalanceDelta) {
        if (!delta.isZero) put(id, BalanceChange(id, label, delta))
    }

    /** What each setting contributes under [ruleset]; the difference from the standard rules is what moves the chart. */
    private fun contributions(
        preset: PresetMetadata,
        ruleset: Ruleset,
        base: BalanceProfile,
        loc: String
    ): Map<String, BalanceChange> {
        val out = linkedMapOf<String, BalanceChange>()
        val specs = preset.houseRuleSpecs.associateBy { it.key }
        fun title(key: String, fallbackKey: String): String =
            specs[key]?.let { HouseRuleFormatter.formatRuleTitle(it, loc) }
                ?: if (fallbackKey == "wildCards") GameplayLocalization.time("wildCards", loc)
                else HouseRuleFormatter.formatRuleKeyTitle(key, key, loc)
        fun has(key: String) = key in specs || key in ruleset.houseRules || key in preset.defaultRuleset.houseRules
        fun on(key: String) = has(key) && ruleset.boolRule(key, specs[key]?.defaultValue?.toBooleanStrictOrNull() ?: false)
        fun intOf(key: String, fallback: Int) = ruleset.intRule(key, specs[key]?.defaultValue?.toIntOrNull() ?: fallback)
        fun textOf(key: String, fallback: String) = ruleset.stringRule(key, specs[key]?.defaultValue ?: fallback)

        // Turn Timer: the shorter the clock, the more quick thinking matters and the less deep planning can.
        if (BalanceHouseRules.supportsTurnTimer(preset) && ruleset.turnTimer.enabled) {
            val sec = ruleset.turnTimer.secondsPerTurn
            val delta = when {
                sec <= 10 -> BalanceDelta(speed = 5, strategy = -2)
                sec <= 15 -> BalanceDelta(speed = 4, strategy = -1)
                sec <= 30 -> BalanceDelta(speed = 2)
                sec <= 60 -> BalanceDelta(speed = 1)
                else -> BalanceDelta()
            }
            out.add("turnTimer", GameplayLocalization.balance("turnTimerFormat", loc, sec), delta)
        }

        // New rules from this feature.
        if (BalanceHouseRules.openHands(preset, ruleset)) {
            out.add(BalanceHouseRules.OPEN_HANDS, GameplayLocalization.balance("openHandsTitle", loc),
                BalanceHouseRules.openHandsImpact(preset).delta(base))
        }
        if (BalanceHouseRules.weakHandRedeal(preset, ruleset)) {
            out.add(BalanceHouseRules.WEAK_HAND_REDEAL, GameplayLocalization.balance("weakHandRedealTitle", loc),
                BalanceDelta(luck = -1))
        }

        // More decks: harder to count cards, more freak hands.
        val copies = ruleset.deckCopiesOverride ?: ruleset.houseRules["deckCopies"]?.toIntOrNull() ?: 1
        if (copies > 1) {
            out.add("deckCopies", GameplayLocalization.time("multiDecksFormat", loc, copies),
                BalanceDelta(luck = copies - 1, strategy = -(copies - 1)))
        }
        if (ruleset.deckSystemId == DeckSystemIds.FRENCH_54_JOKERS || ruleset.deckSystemId == DeckSystemIds.FIVE_SUIT_65) {
            out.add("deckType", GameplayLocalization.deckSwapLabel(ruleset.deckSystemId, loc), BalanceDelta(luck = 1))
        }
        val customSuits = AdventurousHouseRules.parseCustomSuits(ruleset).size
        val standardSuits = AdventurousHouseRules.defaultSuitsForDeck(ruleset.deckSystemId).size.takeIf { it > 0 } ?: 4
        if (customSuits > standardSuits) {
            out.add("customSuits", GameplayLocalization.time("customSuitsFormat", loc, customSuits), BalanceDelta(luck = 1))
        }

        // Wild cards turn weak hands strong at random.
        for (key in listOf("deucesWild", "jokersWild", "oneEyedJacksWild")) {
            if (on(key)) out.add(key, title(key, "wildCards"), BalanceDelta(luck = 1, strategy = -1))
        }
        // Hand swaps and rotations hand your planning to someone else.
        for (key in listOf("sevenSwapHands", "zeroRotateHands")) {
            if (on(key)) out.add(key, title(key, key), BalanceDelta(luck = 2, strategy = -1))
        }
        if (on("stackDrawPenalties")) out.add("stackDrawPenalties", title("stackDrawPenalties", "stackDrawPenalties"), BalanceDelta(luck = 1))
        // A second runout needs community cards still to come.
        if (on("runItTwice") &&
            TableEngineRouting.engineFor(preset, ruleset) == TableEngine.POKER && PokerVyingEngine.usesCommunityBoard(ruleset)) out.add("runItTwice", title("runItTwice", "runItTwice"), BalanceDelta(luck = -1))
        if (on("straddleEnabled")) out.add("straddleEnabled", title("straddleEnabled", "straddleEnabled"), BalanceDelta(bluffing = 1))

        // Out-of-turn plays reward whoever is fastest.
        for (key in listOf("jumpInEnabled", "snapDiscardEnabled")) {
            if (on(key)) out.add(key, title(key, key), BalanceDelta(speed = 3))
        }
        // Each extra slap pattern is one more thing to spot in time.
        val slaps = listOf("slapDoubles", "slapSandwich", "slapTopBottom", "slapTens", "slapMarriage").count { on(it) }
        if (slaps > 0) out.add("slapPatterns", GameplayLocalization.balance("slapPatternsFormat", loc, slaps),
            BalanceDelta(speed = (slaps + 1) / 2, strategy = slaps / 3))
        // Burning more cards for a wrong slap makes guessing costly.
        if (has("falseSlapBurn") && intOf("falseSlapBurn", 1) >= 2) {
            out.add("falseSlapBurn", title("falseSlapBurn", "falseSlapBurn"), BalanceDelta(strategy = 1))
        }

        // Rules that add decisions.
        for (key in listOf("revolutionEnabled", "durakPassingEnabled", "requirePureSequence", "mugginsEnabled", "screwTheDealer")) {
            if (on(key)) out.add(key, title(key, key), BalanceDelta(strategy = 1))
        }
        if (has("mustFollowSuit") && !ruleset.boolRule("mustFollowSuit", true)) {
            out.add("mustFollowSuit", title("mustFollowSuit", "mustFollowSuit"), BalanceDelta(luck = 1, strategy = -1))
        }
        if (on("doublingEnabled")) out.add("doublingEnabled", title("doublingEnabled", "doublingEnabled"), BalanceDelta(strategy = 1, bluffing = 1))

        // Betting structure: bigger possible bets make bluffs bite harder.
        if (has("bettingLimit")) {
            val bluff = when (ruleset.stringRule("bettingLimit", specs["bettingLimit"]?.defaultValue ?: "NO_LIMIT")) {
                "NO_LIMIT" -> 1
                "FIXED_LIMIT" -> -1
                else -> 0
            }
            out.add("bettingLimit", title("bettingLimit", "bettingLimit"), BalanceDelta(bluffing = bluff))
        }
        // Bluffing games: a harsher penalty for being caught raises the stakes of every claim.
        if (on("challengePenaltyWholePile")) out.add("challengePenaltyWholePile", title("challengePenaltyWholePile", "challengePenaltyWholePile"), BalanceDelta(bluffing = 1))
        if (has("maxCardsPerClaim")) {
            val n = ruleset.intRule("maxCardsPerClaim", specs["maxCardsPerClaim"]?.defaultValue?.toIntOrNull() ?: 4)
            out.add("maxCardsPerClaim", title("maxCardsPerClaim", "maxCardsPerClaim"), BalanceDelta(bluffing = if (n >= 4) 1 else 0))
        }

        // Trick-taking: how trumps are chosen and what limits the lead.
        if (has("trumpMode")) {
            val delta = when (textOf("trumpMode", "FIXED")) {
                "TURNED_UP" -> BalanceDelta(luck = 1)
                "NO_TRUMP" -> BalanceDelta(luck = -1, strategy = 1)
                else -> BalanceDelta()
            }
            out.add("trumpMode", title("trumpMode", "trumpMode"), delta)
        }
        // Holding trumps back until they're broken adds planning. Missing means off, as in the engine.
        // It only bites when there is a trump suit, or in Hearts, where it gates leading hearts.
        val heartsScoring = ruleset.stringRule("scoringMode", "") == "HEARTS_AVOIDANCE"
        if (has("mustBreakTrump") && ruleset.boolRule("mustBreakTrump", false) &&
            (heartsScoring || textOf("trumpMode", "FIXED") != "NO_TRUMP")
        ) {
            out.add("mustBreakTrump", title("mustBreakTrump", "mustBreakTrump"), BalanceDelta(strategy = 1))
        }
        // Bowers make two more cards top trumps, so whoever is dealt them gains a lot. No trump, no bowers.
        if (on("bowersEnabled") && textOf("trumpMode", "FIXED") != "NO_TRUMP") out.add("bowersEnabled", title("bowersEnabled", "bowersEnabled"), BalanceDelta(luck = 1))
        // Shooting the moon costs only the shooter, so a failed try is less risky.
        if (has("shootTheMoonMode") && textOf("shootTheMoonMode", "ADD_OTHERS") == "SUBTRACT_SELF") {
            out.add("shootTheMoonMode", title("shootTheMoonMode", "shootTheMoonMode"), BalanceDelta(strategy = 1))
        }

        // Poker: split pots and lowball reward reading the whole board.
        if (has("rankingSystem")) {
            val delta = when (textOf("rankingSystem", "STANDARD_HIGH")) {
                "HI_LO_8_OR_BETTER" -> BalanceDelta(strategy = 1)
                "THREE_CARD_TEEN_PATTI" -> BalanceDelta(luck = 1, strategy = -1)
                else -> BalanceDelta()
            }
            out.add("rankingSystem", title("rankingSystem", "rankingSystem"), delta)
        }
        // Being knocked out for good makes every bet count.
        // Only tables that keep chips between deals (Poker or Blackjack with a starting stack above 0) can knock anyone out.
        if (has("bankruptcyMode") && textOf("bankruptcyMode", "UNLIMITED_REBUY") == "ELIMINATE" &&
            ruleset.familyId == PokerVyingEngine.FAMILY_ID && !TrucoTableSubEngine.isTrucoPreset(preset.id) &&
            ruleset.startingPlayChips > 0L
        ) {
            out.add("bankruptcyMode", title("bankruptcyMode", "bankruptcyMode"), BalanceDelta(strategy = 1, bluffing = 1))
        }

        // Rummy: a lower knock limit means waiting on the right draw.
        if (has("knockThreshold")) {
            val knock = intOf("knockThreshold", 10)
            out.add("knockThreshold", title("knockThreshold", "knockThreshold"), BalanceDelta(luck = if (knock < 10) 1 else 0))
        }

        // Fishing: bigger sweep and yaku bonuses make a lucky capture swing the score.
        if (has("scopaSweepBonus") && intOf("scopaSweepBonus", 1) >= 2) {
            out.add("scopaSweepBonus", title("scopaSweepBonus", "scopaSweepBonus"), BalanceDelta(luck = 1))
        }
        // Koi-Koi's doubling; Go-Stop scores without it.
        if (has("doubleAtSevenPoints") && preset.id != "go-stop-hwatu" && !ruleset.boolRule("doubleAtSevenPoints", true)) {
            out.add("doubleAtSevenPoints", title("doubleAtSevenPoints", "doubleAtSevenPoints"), BalanceDelta(luck = -1))
        }

        // Golf: a minus card is one more lucky draw.
        if (on("redKingsNegativeOne")) out.add("redKingsNegativeOne", title("redKingsNegativeOne", "redKingsNegativeOne"), BalanceDelta(luck = 1))
        if (has("cancelMatchingColumns") && !ruleset.boolRule("cancelMatchingColumns", true)) {
            out.add("cancelMatchingColumns", title("cancelMatchingColumns", "cancelMatchingColumns"), BalanceDelta(strategy = -1))
        }

        // Compendium: a dealer who picks the contract can pick to suit the hand.
        if (has("dealerChoosesContract") && !ruleset.boolRule("dealerChoosesContract", true)) {
            out.add("dealerChoosesContract", title("dealerChoosesContract", "dealerChoosesContract"), BalanceDelta(luck = 1, strategy = -1))
        }

        // Go Fish: allowing lies turns asking into bluffing.
        if (has("goFishNoBluff") && !ruleset.boolRule("goFishNoBluff", true)) {
            out.add("goFishNoBluff", title("goFishNoBluff", "goFishNoBluff"), BalanceDelta(bluffing = 3))
        }

        // Match rules: doubled and cut-short Matches hang on fewer Deals, and help for the last seat undoes a lead.
        if (intOf(MatchRules.GOLDEN_DEAL, 0) > 0) out.add(MatchRules.GOLDEN_DEAL, title(MatchRules.GOLDEN_DEAL, MatchRules.GOLDEN_DEAL), BalanceDelta(luck = 1))
        if (intOf(MatchRules.DEAL_LIMIT, 0) in 1..4) out.add(MatchRules.DEAL_LIMIT, title(MatchRules.DEAL_LIMIT, MatchRules.DEAL_LIMIT), BalanceDelta(luck = 1))
        if (on(MatchRules.CATCH_UP)) out.add(MatchRules.CATCH_UP, title(MatchRules.CATCH_UP, MatchRules.CATCH_UP), BalanceDelta(luck = 1, strategy = -1))

        // Seeing the kitty first is worth planning for; a card nobody has looked at is not.
        if (on("openKitty")) out.add("openKitty", title("openKitty", "openKitty"), BalanceDelta(strategy = 1))
        if (on("blindPlay")) out.add("blindPlay", title("blindPlay", "blindPlay"), BalanceDelta(luck = 1))
        // Penalties that must be thrown leave no choice of when or on whom.
        if (on("dumpPenalties")) out.add("dumpPenalties", title("dumpPenalties", "dumpPenalties"), BalanceDelta(strategy = -1))

        // Shorter matches leave more to a single lucky deal.
        if (has("cribbageTarget")) {
            val target = ruleset.intRule("cribbageTarget", 121)
            out.add("cribbageTarget", title("cribbageTarget", "cribbageTarget"), BalanceDelta(luck = if (target < 121) 1 else 0))
        }
        return out
    }
}
